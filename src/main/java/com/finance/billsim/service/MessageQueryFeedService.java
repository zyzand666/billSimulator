package com.finance.billsim.service;

import com.finance.billsim.catalog.MessageCatalogService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 报文查询水位线、报文号字典缓存与汇总统计服务。
 *
 * <p><b>职责契约：</b>
 * <ul>
 *   <li>维护内存级 {@code feedVersion} 与 {@code latestMessageId}，供前端轻量探测变化，消灭空闲期每 2 秒数据库轮询风暴；</li>
 *   <li>缓存全部已知 {@code message_code} 集合，彻底消除每次分页都执行 {@code SELECT DISTINCT message_code FROM sim_message}；</li>
 *   <li>基于 16 槽分桶汇总表 {@code sim_message_stats} 提供毫秒级 {@code /api/dashboard} 与报文总数读取，附带短 TTL 内存缓存防突发并发击穿。</li>
 * </ul>
 */
@Component
public class MessageQueryFeedService {
    public static final String STAT_TOTAL = "TOTAL";
    public static final int BUCKET_COUNT = 16;
    static final Object TX_PENDING_STATS_KEY = new Object();
    private static final Object TX_AFTER_COMMIT_KEY = new Object();
    private static final long DASHBOARD_CACHE_TTL_MS = 3_000L;

    private final JdbcTemplate jdbcTemplate;
    private final MessageCatalogService messageCatalogService;

    private final AtomicLong feedVersion = new AtomicLong(1L);
    private final AtomicLong latestMessageId = new AtomicLong(-1L);
    private final AtomicBoolean messageCodesLoaded = new AtomicBoolean(false);
    private final ConcurrentSkipListSet<String> observedMessageCodes =
        new ConcurrentSkipListSet<String>();

    private volatile DashboardSnapshot cachedDashboard;

    public MessageQueryFeedService(
        JdbcTemplate jdbcTemplate,
        MessageCatalogService messageCatalogService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.messageCatalogService = messageCatalogService;
        if (messageCatalogService != null) {
            observedMessageCodes.addAll(messageCatalogService.all().keySet());
        }
    }

    /**
     * 记录一条新入库报文，递增全局水位线版本号并缓存其报文编号。
     *
     * @param id 新报文主键。
     * @param messageCode 报文编号。
     */
    public void onMessageInserted(Long id, String messageCode) {
        if (messageCode != null && !messageCode.trim().isEmpty()) {
            observedMessageCodes.add(messageCode.trim());
        }
        if (id != null && id.longValue() > 0L) {
            latestMessageId.accumulateAndGet(id.longValue(), Math::max);
        }
        bumpVersionAndInvalidateDashboard();
    }

    /**
     * 当报文状态、引用或 Outbox 投递状态发生变更时递增水位线并失效汇总缓存。
     */
    public void onMessageMutated() {
        bumpVersionAndInvalidateDashboard();
    }

    /**
     * 立即失效仪表盘汇总缓存。
     */
    public void invalidateDashboardCache() {
        this.cachedDashboard = null;
    }

    /**
     * 返回零数据库查询的轻量水位线快照，供前端自动刷新按需触发列表拉取。
     *
     * @return 包含 {@code version}、{@code latestMessageId} 与 {@code total} 的快照。
     */
    public Map<String, Object> getWatermark() {
        long latestId = latestMessageId.get();
        if (latestId < 0L) {
            latestId = loadMaxMessageId();
            latestMessageId.compareAndSet(-1L, latestId);
        }
        DashboardSnapshot dashboard = loadDashboardSnapshot();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("version", feedVersion.get());
        out.put("latestMessageId", latestMessageId.get());
        out.put("total", dashboard.total);
        return out;
    }

    /**
     * 返回全部可选报文号（静态目录 + 库中已出现过的报文号），常驻内存零 DB 扫描。
     *
     * @return 排序后的报文编号集合。
     */
    public Set<String> getAllMessageCodes() {
        ensureMessageCodesSeeded();
        return new TreeSet<String>(observedMessageCodes);
    }

    /**
     * 返回 `/api/dashboard` 兼容格式的报文总量与按处理状态分布（读 16 槽汇总表 + 3s 短缓存）。
     *
     * @return 包含 {@code total} 与 {@code statusCounts} 的结果映射。
     */
    public Map<String, Object> getDashboardStats() {
        DashboardSnapshot snapshot = loadDashboardSnapshot();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("total", snapshot.total);
        result.put("statusCounts", snapshot.statusCounts);
        return result;
    }

    /**
     * 返回当前报文总数（供分页无筛选 fast-path 与侧栏汇总复用）。
     *
     * @return 报文总条数。
     */
    public long getTotalMessageCount() {
        return loadDashboardSnapshot().total;
    }

    private void bumpVersionAndInvalidateDashboard() {
        feedVersion.incrementAndGet();
        this.cachedDashboard = null;
        TransactionalStatsBuffer.registerAfterCommitOnce(
            TX_AFTER_COMMIT_KEY,
            () -> {
                feedVersion.incrementAndGet();
                cachedDashboard = null;
            }
        );
    }

    private void ensureMessageCodesSeeded() {
        if (messageCodesLoaded.compareAndSet(false, true)) {
            try {
                List<String> dbCodes = jdbcTemplate.queryForList(
                    "SELECT DISTINCT message_code FROM sim_message",
                    String.class
                );
                if (dbCodes != null) {
                    for (String code : dbCodes) {
                        if (code != null && !code.trim().isEmpty()) {
                            observedMessageCodes.add(code.trim());
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                messageCodesLoaded.set(false);
            }
        }
    }

    private long loadMaxMessageId() {
        try {
            Long maxId = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(id), 0) FROM sim_message",
                Long.class
            );
            return maxId == null ? 0L : maxId.longValue();
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    private DashboardSnapshot loadDashboardSnapshot() {
        boolean inTransaction = TransactionSynchronizationManager.isActualTransactionActive();
        long now = System.currentTimeMillis();
        if (!inTransaction) {
            DashboardSnapshot current = this.cachedDashboard;
            if (current != null && (now - current.loadedAtMs) < DASHBOARD_CACHE_TTL_MS) {
                return current;
            }
        }
        synchronized (this) {
            if (!inTransaction) {
                DashboardSnapshot current = this.cachedDashboard;
                if (current != null && (now - current.loadedAtMs) < DASHBOARD_CACHE_TTL_MS) {
                    return current;
                }
            }
            DashboardSnapshot fresh = queryStatsFromSummaryTable(now);
            if (!inTransaction) {
                this.cachedDashboard = fresh;
            }
            return fresh;
        }
    }

    private DashboardSnapshot queryStatsFromSummaryTable(long loadedAtMs) {
        Map<String, Long> totalsByKey = new LinkedHashMap<String, Long>();
        try {
            jdbcTemplate.query(
                "SELECT stat_key, SUM(stat_count) AS total_cnt "
                    + "FROM sim_message_stats GROUP BY stat_key ORDER BY stat_key",
                rs -> {
                    String key = rs.getString("stat_key");
                    long cnt = rs.getLong("total_cnt");
                    if (key != null) {
                        totalsByKey.put(key, cnt);
                    }
                }
            );
        } catch (RuntimeException ignored) {
            return fallbackFullCount(loadedAtMs);
        }

        if (totalsByKey.isEmpty()) {
            // 若汇总表尚无行（例如刚升级或测试库清表后直接插入），直接读取主表（已包含当前事务未提交写入）。
            long actualTotal = queryDirectMessageCount();
            if (actualTotal == 0L) {
                return new DashboardSnapshot(loadedAtMs, 0L, Collections.<Map<String, Object>>emptyList());
            }
            return fallbackFullCount(loadedAtMs);
        }

        Map<String, Long> pending = TransactionalStatsBuffer.currentPending(TX_PENDING_STATS_KEY);
        if (!pending.isEmpty()) {
            for (Map.Entry<String, Long> entry : pending.entrySet()) {
                long existing = totalsByKey.containsKey(entry.getKey()) ? totalsByKey.get(entry.getKey()) : 0L;
                totalsByKey.put(entry.getKey(), existing + entry.getValue());
            }
        }

        long total = totalsByKey.containsKey(STAT_TOTAL) ? Math.max(totalsByKey.get(STAT_TOTAL), 0L) : 0L;
        List<Map<String, Object>> statusCounts = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, Long> entry : totalsByKey.entrySet()) {
            if (STAT_TOTAL.equals(entry.getKey())) {
                continue;
            }
            long value = entry.getValue() == null ? 0L : entry.getValue().longValue();
            if (value <= 0L) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("status_name", entry.getKey());
            row.put("status_count", value);
            statusCounts.add(row);
        }
        return new DashboardSnapshot(
            loadedAtMs,
            total,
            Collections.unmodifiableList(statusCounts)
        );
    }

    private long queryDirectMessageCount() {
        try {
            Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_message", Long.class);
            return total == null ? 0L : total.longValue();
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    private DashboardSnapshot fallbackFullCount(long loadedAtMs) {
        long total = queryDirectMessageCount();
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        try {
            jdbcTemplate.query(
                "SELECT processing_status AS status_name, COUNT(*) AS status_count "
                    + "FROM sim_message GROUP BY processing_status ORDER BY processing_status",
                rs -> {
                    Map<String, Object> row = new LinkedHashMap<String, Object>();
                    row.put("status_name", rs.getString("status_name"));
                    row.put("status_count", rs.getLong("status_count"));
                    rows.add(row);
                }
            );
        } catch (RuntimeException ignored) {
            // 降级空列表
        }
        return new DashboardSnapshot(loadedAtMs, total, Collections.unmodifiableList(rows));
    }

    private static final class DashboardSnapshot {
        final long loadedAtMs;
        final long total;
        final List<Map<String, Object>> statusCounts;

        DashboardSnapshot(
            long loadedAtMs,
            long total,
            List<Map<String, Object>> statusCounts
        ) {
            this.loadedAtMs = loadedAtMs;
            this.total = total;
            this.statusCounts = statusCounts;
        }
    }
}
