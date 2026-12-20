package com.finance.billsim.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 票据查询水位线与 16 槽分桶汇总统计服务。
 *
 * <p><b>职责契约：</b>
 * <ul>
 *   <li>维护内存级 {@code feedVersion} 与 {@code latestBillId}，供前端 {@code /api/bills/watermark}
 *       零数据库探测变化，消灭空闲期每 2 秒全量轮询风暴；</li>
 *   <li>基于 16 槽分桶汇总表 {@code sim_bill_stats} 提供毫秒级快捷芯片统计（总数、可流通、回头票、
 *       冻结、止付、逾期、已结清）及全量 {@code bill_status} 分布，彻底消除全表扫描与双嵌套 EXISTS。</li>
 * </ul>
 */
@Component
public class BillQueryFeedService {
    public static final String STAT_TOTAL = "TOTAL";
    public static final String STAT_CIRCULABLE = "CIRCULABLE";
    public static final String STAT_FROZEN = "FROZEN";
    public static final String STAT_STOP_PAYMENT = "STOP_PAYMENT";
    public static final String STAT_OVERDUE = "OVERDUE";
    public static final String STAT_SETTLED = "SETTLED";
    public static final String STAT_BACK_ENDORSED = "BACK_ENDORSED";
    public static final String STAT_STATUS_PREFIX = "STATUS:";
    public static final int BUCKET_COUNT = 16;
    static final Object TX_PENDING_STATS_KEY = new Object();
    private static final Object TX_AFTER_COMMIT_KEY = new Object();

    private static final long STATS_CACHE_TTL_MS = 3_000L;

    private final JdbcTemplate jdbcTemplate;
    private final AtomicLong feedVersion = new AtomicLong(1L);
    private final AtomicLong latestBillId = new AtomicLong(-1L);
    private volatile StatsSnapshot cachedStats;

    public BillQueryFeedService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 记录新票据入库，递增水位线并失效汇总缓存。
     */
    public void onBillInserted(Long id) {
        if (id != null && id.longValue() > 0L) {
            latestBillId.accumulateAndGet(id.longValue(), Math::max);
        }
        bumpVersionAndInvalidateStats();
    }

    /**
     * 记录票据状态、限制标记或回头票标记发生变更，递增水位线并失效汇总缓存。
     */
    public void onBillMutated() {
        bumpVersionAndInvalidateStats();
    }

    /**
     * 立即失效汇总统计缓存。
     */
    public void invalidateStatsCache() {
        this.cachedStats = null;
    }

    /**
     * 返回当前水位线版本号。
     */
    public long getCurrentFeedVersion() {
        return feedVersion.get();
    }

    /**
     * 返回零数据库热路径探测水位线快照，供前端自动刷新按需触发列表拉取。
     */
    public Map<String, Object> getWatermark() {
        long latestId = latestBillId.get();
        if (latestId < 0L) {
            latestId = loadMaxBillId();
            latestBillId.compareAndSet(-1L, latestId);
        }
        StatsSnapshot stats = loadStatsSnapshot();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("version", feedVersion.get());
        out.put("latestBillId", latestBillId.get());
        out.put("total", stats.total);
        return out;
    }

    /**
     * 读取快捷芯片汇总、状态分布与单维度统计快照（读 16 槽汇总表 + 3s 短缓存）。
     */
    public StatsSnapshot getStatsSnapshot() {
        return loadStatsSnapshot();
    }

    /**
     * 按单一 {@code stat_key} 返回 O(1) 精确总数；无对应维度或无法命中时返回 -1。
     */
    public long getSingleStatCount(String statKey) {
        if (statKey == null || statKey.isEmpty()) {
            return -1L;
        }
        StatsSnapshot snapshot = loadStatsSnapshot();
        if (!snapshot.fromStatsTable) {
            return -1L;
        }
        Long val = snapshot.totalsByKey.get(statKey);
        return val == null ? 0L : val.longValue();
    }

    private void bumpVersionAndInvalidateStats() {
        feedVersion.incrementAndGet();
        this.cachedStats = null;
        TransactionalStatsBuffer.registerAfterCommitOnce(
            TX_AFTER_COMMIT_KEY,
            () -> {
                feedVersion.incrementAndGet();
                cachedStats = null;
            }
        );
    }

    private long loadMaxBillId() {
        try {
            Long maxId = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(id), 0) FROM sim_bill",
                Long.class
            );
            return maxId == null ? 0L : maxId.longValue();
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    private StatsSnapshot loadStatsSnapshot() {
        // 若正处于活跃事务中，绕过进程内缓存以读取当前事务内最新未提交增量（例如集成测试事务）。
        boolean inTransaction = TransactionSynchronizationManager.isActualTransactionActive();
        long now = System.currentTimeMillis();
        if (!inTransaction) {
            StatsSnapshot current = this.cachedStats;
            if (current != null && (now - current.loadedAtMs) < STATS_CACHE_TTL_MS) {
                return current;
            }
        }
        synchronized (this) {
            if (!inTransaction) {
                StatsSnapshot current = this.cachedStats;
                if (current != null && (now - current.loadedAtMs) < STATS_CACHE_TTL_MS) {
                    return current;
                }
            }
            StatsSnapshot fresh = queryFromSummaryTable(now);
            if (!inTransaction) {
                this.cachedStats = fresh;
            }
            return fresh;
        }
    }

    private StatsSnapshot queryFromSummaryTable(long loadedAtMs) {
        Map<String, Long> totalsByKey = new LinkedHashMap<String, Long>();
        try {
            jdbcTemplate.query(
                "SELECT stat_key, SUM(stat_count) AS total_cnt "
                    + "FROM sim_bill_stats GROUP BY stat_key",
                rs -> {
                    String key = rs.getString("stat_key");
                    long cnt = rs.getLong("total_cnt");
                    if (key != null) {
                        totalsByKey.put(key, Math.max(cnt, 0L));
                    }
                }
            );
        } catch (RuntimeException ignored) {
            return fallbackFullStats(loadedAtMs);
        }

        if (totalsByKey.isEmpty()) {
            long actualTotal = queryDirectBillCount();
            if (actualTotal == 0L) {
                return buildSnapshot(loadedAtMs, true, Collections.<String, Long>emptyMap());
            }
            return fallbackFullStats(loadedAtMs);
        }

        Map<String, Long> pending = TransactionalStatsBuffer.currentPending(TX_PENDING_STATS_KEY);
        if (!pending.isEmpty()) {
            for (Map.Entry<String, Long> entry : pending.entrySet()) {
                long existing = totalsByKey.containsKey(entry.getKey()) ? totalsByKey.get(entry.getKey()) : 0L;
                totalsByKey.put(entry.getKey(), Math.max(existing + entry.getValue(), 0L));
            }
        }

        return buildSnapshot(loadedAtMs, true, totalsByKey);
    }

    private long queryDirectBillCount() {
        try {
            Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill", Long.class);
            return total == null ? 0L : total.longValue();
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    private StatsSnapshot fallbackFullStats(long loadedAtMs) {
        Map<String, Long> totalsByKey = new LinkedHashMap<String, Long>();
        try {
            jdbcTemplate.query(
                "SELECT COUNT(*) AS total, "
                    + "COALESCE(SUM(CASE WHEN circulation_flag = '可流通' THEN 1 ELSE 0 END), 0) AS in_circulation_count, "
                    + "COALESCE(SUM(CASE WHEN frozen_flag = 1 THEN 1 ELSE 0 END), 0) AS frozen_count, "
                    + "COALESCE(SUM(CASE WHEN stop_payment_flag = 1 THEN 1 ELSE 0 END), 0) AS stop_payment_count, "
                    + "COALESCE(SUM(CASE WHEN overdue_flag = 1 THEN 1 ELSE 0 END), 0) AS overdue_count, "
                    + "COALESCE(SUM(CASE WHEN settled_flag = 1 THEN 1 ELSE 0 END), 0) AS settled_count, "
                    + "COALESCE(SUM(CASE WHEN back_endorsed_flag = 1 THEN 1 ELSE 0 END), 0) AS back_endorsed_count "
                    + "FROM sim_bill",
                rs -> {
                    totalsByKey.put(STAT_TOTAL, rs.getLong("total"));
                    totalsByKey.put(STAT_CIRCULABLE, rs.getLong("in_circulation_count"));
                    totalsByKey.put(STAT_FROZEN, rs.getLong("frozen_count"));
                    totalsByKey.put(STAT_STOP_PAYMENT, rs.getLong("stop_payment_count"));
                    totalsByKey.put(STAT_OVERDUE, rs.getLong("overdue_count"));
                    totalsByKey.put(STAT_SETTLED, rs.getLong("settled_count"));
                    totalsByKey.put(STAT_BACK_ENDORSED, rs.getLong("back_endorsed_count"));
                }
            );
            jdbcTemplate.query(
                "SELECT bill_status, COUNT(*) AS status_count FROM sim_bill GROUP BY bill_status",
                rs -> {
                    String status = rs.getString("bill_status");
                    if (status != null && !status.isEmpty()) {
                        totalsByKey.put(STAT_STATUS_PREFIX + status, rs.getLong("status_count"));
                    }
                }
            );
        } catch (RuntimeException ignored) {
            // 降级空统计
        }
        return buildSnapshot(loadedAtMs, false, totalsByKey);
    }

    private static StatsSnapshot buildSnapshot(
        long loadedAtMs,
        boolean fromStatsTable,
        Map<String, Long> totalsByKey
    ) {
        long total = valueOf(totalsByKey, STAT_TOTAL);
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("total", total);
        summary.put("in_circulation_count", valueOf(totalsByKey, STAT_CIRCULABLE));
        summary.put("frozen_count", valueOf(totalsByKey, STAT_FROZEN));
        summary.put("stop_payment_count", valueOf(totalsByKey, STAT_STOP_PAYMENT));
        summary.put("overdue_count", valueOf(totalsByKey, STAT_OVERDUE));
        summary.put("settled_count", valueOf(totalsByKey, STAT_SETTLED));
        summary.put("back_endorsed_count", valueOf(totalsByKey, STAT_BACK_ENDORSED));

        List<Map<String, Object>> statusCounts = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, Long> entry : totalsByKey.entrySet()) {
            if (!entry.getKey().startsWith(STAT_STATUS_PREFIX)) {
                continue;
            }
            long count = entry.getValue() == null ? 0L : entry.getValue().longValue();
            if (count <= 0L) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("bill_status", entry.getKey().substring(STAT_STATUS_PREFIX.length()));
            row.put("status_count", count);
            statusCounts.add(row);
        }
        Collections.sort(statusCounts, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                long ca = ((Number) a.get("status_count")).longValue();
                long cb = ((Number) b.get("status_count")).longValue();
                int cmp = Long.compare(cb, ca);
                if (cmp != 0) {
                    return cmp;
                }
                return String.valueOf(a.get("bill_status")).compareTo(String.valueOf(b.get("bill_status")));
            }
        });

        return new StatsSnapshot(
            loadedAtMs,
            fromStatsTable,
            total,
            Collections.unmodifiableMap(new LinkedHashMap<String, Long>(totalsByKey)),
            Collections.unmodifiableMap(summary),
            Collections.unmodifiableList(statusCounts)
        );
    }

    private static long valueOf(Map<String, Long> map, String key) {
        Long v = map.get(key);
        return v == null ? 0L : Math.max(v.longValue(), 0L);
    }

    public static final class StatsSnapshot {
        public final long loadedAtMs;
        public final boolean fromStatsTable;
        public final long total;
        public final Map<String, Long> totalsByKey;
        public final Map<String, Object> summary;
        public final List<Map<String, Object>> statusCounts;

        StatsSnapshot(
            long loadedAtMs,
            boolean fromStatsTable,
            long total,
            Map<String, Long> totalsByKey,
            Map<String, Object> summary,
            List<Map<String, Object>> statusCounts
        ) {
            this.loadedAtMs = loadedAtMs;
            this.fromStatsTable = fromStatsTable;
            this.total = total;
            this.totalsByKey = totalsByKey;
            this.summary = summary;
            this.statusCounts = statusCounts;
        }
    }
}
