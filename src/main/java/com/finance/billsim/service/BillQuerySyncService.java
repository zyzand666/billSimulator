package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.EndorsementRecord;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 票据查询物化宽表列、回头票快照与 16 槽分桶统计同步服务。
 *
 * <p><b>职责契约：</b>
 * <ul>
 *   <li>通过纯 {@link JdbcTemplate}（复用当前 Spring 事务连接，避免递归进入 MyBatis 拦截器）
 *       在票据新增、更新、删除及背书签收时，原子维护 {@code sim_bill.package_no_rev}、
 *       回头票物化字段与 {@code sim_bill_stats} 分桶汇总表；</li>
 *   <li>启动时幂等补齐 V71 DDL（兼容禁用 Flyway 的达梦 DM8 存量实例），平滑回填存量反转包号、
 *       回头票诊断快照并校验重建 {@code sim_bill_stats}。</li>
 * </ul>
 */
@Component
public class BillQuerySyncService {
    private static final Logger LOGGER = LoggerFactory.getLogger(BillQuerySyncService.class);
    private static final int BACKFILL_BATCH_SIZE = 1000;

    private final JdbcTemplate jdbcTemplate;
    private final BillSubjectDisplayCache displayCache;
    private final BillQueryFeedService feedService;

    public BillQuerySyncService(
        JdbcTemplate jdbcTemplate,
        BillSubjectDisplayCache displayCache,
        BillQueryFeedService feedService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.displayCache = displayCache;
        this.feedService = feedService;
    }

    private JdbcTemplate jdbc() {
        return ExecutorJdbcContext.resolve(this.jdbcTemplate);
    }

    /**
     * 在 {@code BusinessMapper.insertBill} 执行前补齐物化列默认值，避免二次 UPDATE。
     */
    public void prepareForInsert(BillRecord record) {
        if (record == null) {
            return;
        }
        if (record.getPackageNoRev() == null && record.getPackageNo() != null) {
            record.setPackageNoRev(MessageMaterializer.reverse(record.getPackageNo()));
        }
        if (record.getBackEndorsed() == null) {
            record.setBackEndorsed(Boolean.FALSE);
        }
        if (record.getCurrentlyBackEndorsed() == null) {
            record.setCurrentlyBackEndorsed(Boolean.FALSE);
        }
        if (record.getBackEndorseType() == null || record.getBackEndorseType().isEmpty()) {
            record.setBackEndorseType(BackEndorsementDetectionService.TYPE_NONE);
        }
        if (record.getBackEndorseCount() == null) {
            record.setBackEndorseCount(0);
        }
    }

    /**
     * 在 {@code BusinessMapper.insertBill} 完成后累加分桶统计、同步拆票子票血缘回头状态并推送水位线。
     */
    public void afterInsert(BillRecord record) {
        if (record == null || record.getId() == null) {
            return;
        }
        BillStatRow row = new BillStatRow(
            record.getId().longValue(),
            record.getPackageNo(),
            record.getBillStatus(),
            record.getCirculationFlag(),
            toIntFlag(record.getFrozenFlag()),
            toIntFlag(record.getStopPaymentFlag()),
            toIntFlag(record.getOverdueFlag()),
            toIntFlag(record.getSettledFlag()),
            Boolean.TRUE.equals(record.getBackEndorsed()) ? 1 : 0,
            record.getCurrentHolderParticipantCode(),
            record.getCurrentHolderParticipantIdentifier()
        );
        applyStatDelta(row, +1L);
        // 若为拆票生成的子票，继承父票血缘上的回头背书状态。
        if (record.getParentBillId() != null && notBlank(record.getPackageNo())) {
            syncBackEndorsementByPackageNo(record.getPackageNo(), true);
        }
        feedService.onBillInserted(record.getId());
    }

    /**
     * 读取单张票据更新/删除前的统计快照。
     */
    public BillStatRow readSnapshotById(Long id) {
        if (id == null) {
            return null;
        }
        List<BillStatRow> rows = jdbc().query(
            "SELECT id, package_no, bill_status, circulation_flag, frozen_flag, stop_payment_flag, "
                + "overdue_flag, settled_flag, back_endorsed_flag, "
                + "current_holder_participant_code, current_holder_participant_identifier "
                + "FROM sim_bill WHERE id = ?",
            (rs, rowNum) -> mapStatRow(rs),
            id
        );
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 读取整包票据更新前的统计快照列表。
     */
    public List<BillStatRow> readSnapshotsByPackageNo(String packageNo) {
        if (!notBlank(packageNo)) {
            return java.util.Collections.emptyList();
        }
        return jdbc().query(
            "SELECT id, package_no, bill_status, circulation_flag, frozen_flag, stop_payment_flag, "
                + "overdue_flag, settled_flag, back_endorsed_flag, "
                + "current_holder_participant_code, current_holder_participant_identifier "
                + "FROM sim_bill WHERE package_no = ?",
            (rs, rowNum) -> mapStatRow(rs),
            packageNo.trim()
        );
    }

    /**
     * 单票 UPDATE 完成后，对比前后快照并原子更新分桶统计、回头票当前持票状态及水位线。
     */
    public void afterBillUpdatedById(Long id, BillStatRow oldRow) {
        if (id == null) {
            return;
        }
        BillStatRow newRow = readSnapshotById(id);
        if (oldRow != null && newRow != null) {
            applyDiff(oldRow, newRow);
            boolean holderChanged = !Objects.equals(oldRow.holderCode, newRow.holderCode)
                || !Objects.equals(oldRow.holderIdentifier, newRow.holderIdentifier);
            if (holderChanged && (oldRow.backEndorsedFlag == 1 || newRow.backEndorsedFlag == 1)
                && notBlank(newRow.packageNo)) {
                syncBackEndorsementByPackageNo(newRow.packageNo, true);
            }
        }
        feedService.onBillMutated();
    }

    /**
     * 按包号批量 UPDATE 完成后，逐张对比前后快照并更新分桶统计及水位线。
     */
    public void afterBillsUpdatedByPackageNo(String packageNo, List<BillStatRow> oldRows) {
        if (!notBlank(packageNo)) {
            return;
        }
        List<BillStatRow> newRows = readSnapshotsByPackageNo(packageNo);
        Map<Long, BillStatRow> oldById = new HashMap<Long, BillStatRow>();
        if (oldRows != null) {
            for (BillStatRow r : oldRows) {
                oldById.put(r.id, r);
            }
        }
        for (BillStatRow newRow : newRows) {
            BillStatRow oldRow = oldById.get(newRow.id);
            if (oldRow != null) {
                applyDiff(oldRow, newRow);
            }
        }
        feedService.onBillMutated();
    }

    /**
     * 单票 DELETE 完成后扣减分桶统计并推进水位线。
     */
    public void afterBillDeleted(BillStatRow oldRow) {
        if (oldRow != null) {
            applyStatDelta(oldRow, -1L);
        }
        feedService.onBillMutated();
    }

    /**
     * 根据背书主键查找票据包号并重算整包回头票物化字段。
     */
    public void syncBackEndorsementByEndorsementId(Long endorsementId) {
        if (endorsementId == null) {
            return;
        }
        List<String> pkgs = jdbc().query(
            "SELECT package_no FROM sim_endorsement WHERE id = ?",
            (rs, rowNum) -> rs.getString(1),
            endorsementId
        );
        if (!pkgs.isEmpty() && notBlank(pkgs.get(0))) {
            syncBackEndorsementByPackageNo(pkgs.get(0), true);
            feedService.onBillMutated();
        }
    }

    /**
     * 重算指定 30 位票据包下全部子票的回头票物化诊断字段，并同步 {@code BACK_ENDORSED} 分桶计数。
     *
     * @param packageNo 30 位票据包号。
     * @param adjustStats 为 true 时同步调整 {@code sim_bill_stats} 中 {@code BACK_ENDORSED} 计数。
     * @return 本次更新的票据条数。
     */
    public int syncBackEndorsementByPackageNo(String packageNo, boolean adjustStats) {
        if (!notBlank(packageNo)) {
            return 0;
        }
        String safePkg = packageNo.trim();
        List<BillRecord> pkgBills = loadPackageBillsForBackEndorse(safePkg);
        if (pkgBills.isEmpty()) {
            return 0;
        }
        List<EndorsementRecord> endorsements = loadPackageEndorsements(safePkg);
        Map<String, String> nameIndex = displayCache.getFlatPartyNameIndex();

        int updatedCount = 0;
        for (BillRecord bill : pkgBills) {
            BackEndorsementDetectionService.BackEndorsementReport report =
                BackEndorsementDetectionService.analyzeInPackageStatic(
                    bill,
                    pkgBills,
                    endorsements,
                    nameIndex
                );
            int newBackFlag = report.backEndorsed ? 1 : 0;
            int newCurrFlag = report.currentlyBackEndorsed ? 1 : 0;
            String newType = report.backEndorsed ? report.primaryType : BackEndorsementDetectionService.TYPE_NONE;
            String newLabel = report.backEndorsed ? truncate(report.primaryLabel, 120) : null;
            int newCount = report.backEndorsed ? report.backEndorsementCount : 0;
            String newLoop = report.backEndorsed ? truncate(report.loopSummary, 400) : null;
            String newNotice = report.backEndorsed ? truncate(report.legalNotice, 500) : null;

            int oldBackFlag = Boolean.TRUE.equals(bill.getBackEndorsed()) ? 1 : 0;
            int oldCurrFlag = Boolean.TRUE.equals(bill.getCurrentlyBackEndorsed()) ? 1 : 0;
            int oldCount = bill.getBackEndorseCount() == null ? 0 : bill.getBackEndorseCount().intValue();

            boolean changed = oldBackFlag != newBackFlag
                || oldCurrFlag != newCurrFlag
                || oldCount != newCount
                || !Objects.equals(bill.getBackEndorseType(), newType)
                || !Objects.equals(bill.getBackEndorseLabel(), newLabel)
                || !Objects.equals(bill.getBackEndorseLoopSummary(), newLoop)
                || !Objects.equals(bill.getBackEndorseLegalNotice(), newNotice);

            if (!changed) {
                continue;
            }
            jdbc().update(
                "UPDATE sim_bill "
                    + "SET back_endorsed_flag = ?, currently_back_endorsed_flag = ?, "
                    + "    back_endorse_type = ?, back_endorse_label = ?, back_endorse_count = ?, "
                    + "    back_endorse_loop_summary = ?, back_endorse_legal_notice = ? "
                    + "WHERE id = ?",
                new Object[] {
                    newBackFlag,
                    newCurrFlag,
                    newType,
                    newLabel,
                    newCount,
                    newLoop,
                    newNotice,
                    bill.getId()
                },
                new int[] {
                    Types.SMALLINT,
                    Types.SMALLINT,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.INTEGER,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.BIGINT
                }
            );
            updatedCount++;
            if (adjustStats && oldBackFlag != newBackFlag) {
                recordStatDelta(
                    BillQueryFeedService.STAT_BACK_ENDORSED,
                    newBackFlag - oldBackFlag
                );
            }
        }
        if (updatedCount > 0 && adjustStats) {
            feedService.onBillMutated();
        }
        return updatedCount;
    }

    /**
     * 启动后幂等检查 V71 DDL、按批回填存量反转包号与回头票物化列，并初始化 {@code sim_bill_stats}。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void backfillOnStartup() {
        try {
            ensureV71SchemaIfNeeded();
            int backfilled = backfillMaterializedColumns();
            rebuildStatsIfNeeded();
            if (backfilled > 0) {
                LOGGER.info("启动期完成 {} 条存量票据物化列回填", backfilled);
            }
        } catch (RuntimeException error) {
            LOGGER.warn("启动期票据查询宽表回填遇到非致命异常: {}", error.getMessage());
        }
    }

    /**
     * 幂等检查 V71 物化列、{@code sim_bill_stats} 表与复合索引是否就绪；
     * 若运行在禁用 Flyway 的存量 DM8 库上则自动补齐 DDL。
     */
    public void ensureV71SchemaIfNeeded() {
        if (isColumnPresent("sim_bill", "package_no_rev")
            && isColumnPresent("sim_bill", "back_endorse_legal_notice")
            && isTablePresent("sim_bill_stats")) {
            return;
        }
        boolean isDameng = isDamengDatabase();
        String charUnit = isDameng ? " CHAR" : "";
        LOGGER.info("检测到当前库尚未应用 V71 票据查询性能架构 DDL（dameng={}），开始幂等自动补齐...", isDameng);

        String[][] columns = new String[][] {
            { "package_no_rev", "VARCHAR(30" + charUnit + ")" },
            { "back_endorsed_flag", "SMALLINT NOT NULL DEFAULT 0" },
            { "currently_back_endorsed_flag", "SMALLINT NOT NULL DEFAULT 0" },
            { "back_endorse_type", "VARCHAR(32" + charUnit + ")" },
            { "back_endorse_label", "VARCHAR(120" + charUnit + ")" },
            { "back_endorse_count", "INTEGER NOT NULL DEFAULT 0" },
            { "back_endorse_loop_summary", "VARCHAR(400" + charUnit + ")" },
            { "back_endorse_legal_notice", "VARCHAR(500" + charUnit + ")" }
        };
        for (String[] col : columns) {
            if (!isColumnPresent("sim_bill", col[0])) {
                executeDdlQuietly(
                    "ALTER TABLE sim_bill ADD COLUMN " + col[0] + " " + col[1]
                );
            }
        }

        if (!isTablePresent("sim_bill_stats")) {
            String storage = isDameng ? " STORAGE(USING LONG ROW)" : "";
            executeDdlQuietly(
                "CREATE TABLE sim_bill_stats ("
                    + "stat_key VARCHAR(64" + charUnit + ") NOT NULL, "
                    + "bucket_id INTEGER NOT NULL, "
                    + "stat_count BIGINT NOT NULL DEFAULT 0, "
                    + "updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "PRIMARY KEY (stat_key, bucket_id)"
                    + ")" + storage
            );
        }

        String[] indexes = new String[] {
            "CREATE INDEX idx_sim_bill_pkg_cr ON sim_bill (package_no, created_at, id)",
            "CREATE INDEX idx_sim_bill_pkg_rev_cr ON sim_bill (package_no_rev, created_at, id)",
            "CREATE INDEX idx_sim_bill_status_cr ON sim_bill (bill_status, created_at, id)",
            "CREATE INDEX idx_sim_bill_due_cr ON sim_bill (due_date, created_at, id)",
            "CREATE INDEX idx_sim_bill_frozen_cr ON sim_bill (frozen_flag, created_at, id)",
            "CREATE INDEX idx_sim_bill_stop_cr ON sim_bill (stop_payment_flag, created_at, id)",
            "CREATE INDEX idx_sim_bill_back_end_cr ON sim_bill (back_endorsed_flag, created_at, id)",
            "CREATE INDEX idx_sim_bill_drawer_cr ON sim_bill (drawer_channel_code, drawer_participant_identifier, created_at, id)",
            "CREATE INDEX idx_sim_bill_acceptor_cr ON sim_bill (acceptor_channel_code, acceptor_participant_identifier, created_at, id)",
            "CREATE INDEX idx_sim_bill_holder_cr ON sim_bill (current_holder_channel_code, current_holder_participant_identifier, created_at, id)",
            "CREATE INDEX idx_sim_bill_holder_code_cr ON sim_bill (current_holder_channel_code, current_holder_participant_code, created_at, id)"
        };
        for (String idxSql : indexes) {
            executeDdlQuietly(idxSql);
        }
        LOGGER.info("V71 票据查询性能架构 DDL 幂等补齐完成");
    }

    /**
     * 批量回填存量票据的 {@code package_no_rev} 与回头票物化诊断字段。
     */
    public int backfillMaterializedColumns() {
        int totalUpdated = 0;

        // 1. 按批回填反转票据包号 package_no_rev（无循环全表锁）
        while (true) {
            List<Object[]> batch = jdbc().query(
                "SELECT id, package_no FROM sim_bill "
                    + "WHERE package_no IS NOT NULL AND package_no_rev IS NULL "
                    + "ORDER BY id FETCH FIRST " + BACKFILL_BATCH_SIZE + " ROWS ONLY",
                (rs, rowNum) -> new Object[] {
                    MessageMaterializer.reverse(rs.getString(2)),
                    rs.getLong(1)
                }
            );
            if (batch.isEmpty()) {
                break;
            }
            jdbcTemplate.batchUpdate(
                "UPDATE sim_bill SET package_no_rev = ? WHERE id = ?",
                batch,
                new int[] { Types.VARCHAR, Types.BIGINT }
            );
            totalUpdated += batch.size();
            if (batch.size() < BACKFILL_BATCH_SIZE) {
                break;
            }
        }

        // 2. 仅对实际存在已签收背书的票据包回填回头票物化字段（百万无背书票据零扫描开销）
        Long uninitializedBackType = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_bill WHERE back_endorse_type IS NULL",
            Long.class
        );
        if (uninitializedBackType != null && uninitializedBackType.longValue() > 0L) {
            jdbc().update(
                "UPDATE sim_bill SET back_endorse_type = 'NONE' WHERE back_endorse_type IS NULL"
            );
            boolean statsAlreadyPopulated = hasStatsRows();
            List<String> endorsedPackages = jdbcTemplate.queryForList(
                "SELECT DISTINCT package_no FROM sim_endorsement WHERE application_status = 'ACCEPTED'",
                String.class
            );
            if (endorsedPackages != null) {
                for (String pkg : endorsedPackages) {
                    if (notBlank(pkg)) {
                        totalUpdated += syncBackEndorsementByPackageNo(pkg, statsAlreadyPopulated);
                    }
                }
            }
        }

        return totalUpdated;
    }

    /**
     * 当 {@code sim_bill_stats} 为空且主表非空时重建分桶汇总表。
     */
    public void rebuildStatsIfNeeded() {
        if (hasStatsRows()) {
            return;
        }
        Long billRows = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill", Long.class);
        if (billRows == null || billRows.longValue() == 0L) {
            return;
        }
        rebuildStats();
    }

    /**
     * 全量重算 {@code sim_bill_stats} 汇总表（单次全表聚合，零 EXISTS 子查询）。
     */
    public void rebuildStats() {
        TransactionalStatsBuffer.clearCurrent(BillQueryFeedService.TX_PENDING_STATS_KEY);
        jdbc().update("DELETE FROM sim_bill_stats");
        jdbc().query(
            "SELECT COUNT(*) AS total, "
                + "COALESCE(SUM(CASE WHEN circulation_flag = '可流通' THEN 1 ELSE 0 END), 0) AS circ_cnt, "
                + "COALESCE(SUM(CASE WHEN frozen_flag = 1 THEN 1 ELSE 0 END), 0) AS frozen_cnt, "
                + "COALESCE(SUM(CASE WHEN stop_payment_flag = 1 THEN 1 ELSE 0 END), 0) AS stop_cnt, "
                + "COALESCE(SUM(CASE WHEN overdue_flag = 1 THEN 1 ELSE 0 END), 0) AS overdue_cnt, "
                + "COALESCE(SUM(CASE WHEN settled_flag = 1 THEN 1 ELSE 0 END), 0) AS settled_cnt, "
                + "COALESCE(SUM(CASE WHEN back_endorsed_flag = 1 THEN 1 ELSE 0 END), 0) AS back_cnt "
                + "FROM sim_bill",
            rs -> {
                long total = rs.getLong("total");
                if (total > 0L) {
                    insertBucketZero(BillQueryFeedService.STAT_TOTAL, total);
                    insertBucketZero(BillQueryFeedService.STAT_CIRCULABLE, rs.getLong("circ_cnt"));
                    insertBucketZero(BillQueryFeedService.STAT_FROZEN, rs.getLong("frozen_cnt"));
                    insertBucketZero(BillQueryFeedService.STAT_STOP_PAYMENT, rs.getLong("stop_cnt"));
                    insertBucketZero(BillQueryFeedService.STAT_OVERDUE, rs.getLong("overdue_cnt"));
                    insertBucketZero(BillQueryFeedService.STAT_SETTLED, rs.getLong("settled_cnt"));
                    insertBucketZero(BillQueryFeedService.STAT_BACK_ENDORSED, rs.getLong("back_cnt"));
                }
            }
        );
        jdbc().query(
            "SELECT bill_status, COUNT(*) AS cnt FROM sim_bill GROUP BY bill_status",
            rs -> {
                String status = rs.getString("bill_status");
                long cnt = rs.getLong("cnt");
                if (status != null && !status.isEmpty() && cnt > 0L) {
                    insertBucketZero(BillQueryFeedService.STAT_STATUS_PREFIX + status, cnt);
                }
            }
        );
        feedService.invalidateStatsCache();
        feedService.onBillMutated();
    }

    private void insertBucketZero(String statKey, long count) {
        if (count <= 0L) {
            return;
        }
        jdbc().update(
            "INSERT INTO sim_bill_stats (stat_key, bucket_id, stat_count, updated_at) "
                + "VALUES (?, 0, ?, CURRENT_TIMESTAMP)",
            statKey,
            count
        );
    }

    private boolean hasStatsRows() {
        Long cnt = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill_stats", Long.class);
        return cnt != null && cnt.longValue() > 0L;
    }

    private void applyStatDelta(BillStatRow row, long delta) {
        recordStatDelta(BillQueryFeedService.STAT_TOTAL, delta);
        if (notBlank(row.billStatus)) {
            recordStatDelta(BillQueryFeedService.STAT_STATUS_PREFIX + row.billStatus, delta);
        }
        if ("可流通".equals(row.circulationFlag)) {
            recordStatDelta(BillQueryFeedService.STAT_CIRCULABLE, delta);
        }
        if (row.frozenFlag == 1) {
            recordStatDelta(BillQueryFeedService.STAT_FROZEN, delta);
        }
        if (row.stopPaymentFlag == 1) {
            recordStatDelta(BillQueryFeedService.STAT_STOP_PAYMENT, delta);
        }
        if (row.overdueFlag == 1) {
            recordStatDelta(BillQueryFeedService.STAT_OVERDUE, delta);
        }
        if (row.settledFlag == 1) {
            recordStatDelta(BillQueryFeedService.STAT_SETTLED, delta);
        }
        if (row.backEndorsedFlag == 1) {
            recordStatDelta(BillQueryFeedService.STAT_BACK_ENDORSED, delta);
        }
    }

    private void applyDiff(BillStatRow oldRow, BillStatRow newRow) {
        if (!Objects.equals(oldRow.billStatus, newRow.billStatus)) {
            if (notBlank(oldRow.billStatus)) {
                recordStatDelta(BillQueryFeedService.STAT_STATUS_PREFIX + oldRow.billStatus, -1L);
            }
            if (notBlank(newRow.billStatus)) {
                recordStatDelta(BillQueryFeedService.STAT_STATUS_PREFIX + newRow.billStatus, +1L);
            }
        }
        int oldCirc = "可流通".equals(oldRow.circulationFlag) ? 1 : 0;
        int newCirc = "可流通".equals(newRow.circulationFlag) ? 1 : 0;
        if (oldCirc != newCirc) {
            recordStatDelta(BillQueryFeedService.STAT_CIRCULABLE, newCirc - oldCirc);
        }
        if (oldRow.frozenFlag != newRow.frozenFlag) {
            recordStatDelta(BillQueryFeedService.STAT_FROZEN, newRow.frozenFlag - oldRow.frozenFlag);
        }
        if (oldRow.stopPaymentFlag != newRow.stopPaymentFlag) {
            recordStatDelta(
                BillQueryFeedService.STAT_STOP_PAYMENT,
                newRow.stopPaymentFlag - oldRow.stopPaymentFlag
            );
        }
        if (oldRow.overdueFlag != newRow.overdueFlag) {
            recordStatDelta(BillQueryFeedService.STAT_OVERDUE, newRow.overdueFlag - oldRow.overdueFlag);
        }
        if (oldRow.settledFlag != newRow.settledFlag) {
            recordStatDelta(BillQueryFeedService.STAT_SETTLED, newRow.settledFlag - oldRow.settledFlag);
        }
        if (oldRow.backEndorsedFlag != newRow.backEndorsedFlag) {
            recordStatDelta(
                BillQueryFeedService.STAT_BACK_ENDORSED,
                newRow.backEndorsedFlag - oldRow.backEndorsedFlag
            );
        }
    }

    private void recordStatDelta(String statKey, long delta) {
        TransactionalStatsBuffer.record(
            BillQueryFeedService.TX_PENDING_STATS_KEY,
            statKey,
            delta,
            BillQueryFeedService.BUCKET_COUNT,
            this::incrementStat
        );
    }

    private void incrementStat(String statKey, int bucketId, long delta) {
        if (delta == 0L) {
            return;
        }
        int updated = jdbc().update(
            "UPDATE sim_bill_stats SET stat_count = stat_count + ?, updated_at = CURRENT_TIMESTAMP "
                + "WHERE stat_key = ? AND bucket_id = ?",
            delta,
            statKey,
            bucketId
        );
        if (updated > 0) {
            return;
        }
        try {
            jdbc().update(
                "INSERT INTO sim_bill_stats (stat_key, bucket_id, stat_count, updated_at) "
                    + "VALUES (?, ?, ?, CURRENT_TIMESTAMP)",
                statKey,
                bucketId,
                delta
            );
        } catch (DuplicateKeyException ignored) {
            jdbc().update(
                "UPDATE sim_bill_stats SET stat_count = stat_count + ?, updated_at = CURRENT_TIMESTAMP "
                    + "WHERE stat_key = ? AND bucket_id = ?",
                delta,
                statKey,
                bucketId
            );
        }
    }

    private List<BillRecord> loadPackageBillsForBackEndorse(String packageNo) {
        return jdbc().query(
            "SELECT id, package_no, parent_bill_id, split_business_case_id, "
                + "drawer_participant_code, drawer_participant_identifier, drawer_channel_code, "
                + "acceptor_participant_code, acceptor_participant_identifier, acceptor_channel_code, "
                + "payee_participant_code, payee_participant_identifier, payee_channel_code, "
                + "current_holder_participant_code, current_holder_participant_identifier, current_holder_channel_code, "
                + "back_endorsed_flag, currently_back_endorsed_flag, back_endorse_type, "
                + "back_endorse_label, back_endorse_count, back_endorse_loop_summary, back_endorse_legal_notice "
                + "FROM sim_bill WHERE package_no = ? ORDER BY id",
            (rs, rowNum) -> {
                BillRecord b = new BillRecord();
                b.setId(rs.getLong("id"));
                b.setPackageNo(rs.getString("package_no"));
                long pid = rs.getLong("parent_bill_id");
                b.setParentBillId(rs.wasNull() ? null : pid);
                long scid = rs.getLong("split_business_case_id");
                b.setSplitBusinessCaseId(rs.wasNull() ? null : scid);
                b.setDrawerParticipantCode(rs.getString("drawer_participant_code"));
                b.setDrawerParticipantIdentifier(rs.getString("drawer_participant_identifier"));
                b.setDrawerChannelCode(rs.getString("drawer_channel_code"));
                b.setAcceptorParticipantCode(rs.getString("acceptor_participant_code"));
                b.setAcceptorParticipantIdentifier(rs.getString("acceptor_participant_identifier"));
                b.setAcceptorChannelCode(rs.getString("acceptor_channel_code"));
                b.setPayeeParticipantCode(rs.getString("payee_participant_code"));
                b.setPayeeParticipantIdentifier(rs.getString("payee_participant_identifier"));
                b.setPayeeChannelCode(rs.getString("payee_channel_code"));
                b.setCurrentHolderParticipantCode(rs.getString("current_holder_participant_code"));
                b.setCurrentHolderParticipantIdentifier(rs.getString("current_holder_participant_identifier"));
                b.setCurrentHolderChannelCode(rs.getString("current_holder_channel_code"));
                b.setBackEndorsed(rs.getInt("back_endorsed_flag") == 1);
                b.setCurrentlyBackEndorsed(rs.getInt("currently_back_endorsed_flag") == 1);
                b.setBackEndorseType(rs.getString("back_endorse_type"));
                b.setBackEndorseLabel(rs.getString("back_endorse_label"));
                b.setBackEndorseCount(rs.getInt("back_endorse_count"));
                b.setBackEndorseLoopSummary(rs.getString("back_endorse_loop_summary"));
                b.setBackEndorseLegalNotice(rs.getString("back_endorse_legal_notice"));
                return b;
            },
            packageNo
        );
    }

    private List<EndorsementRecord> loadPackageEndorsements(String packageNo) {
        return jdbc().query(
            "SELECT id, business_case_id, bill_id, package_no, endorsement_amount, "
                + "endorser_participant_code, endorser_participant_identifier, "
                + "endorsee_participant_code, endorsee_participant_identifier, "
                + "application_status, behavior_seq "
                + "FROM sim_endorsement "
                + "WHERE package_no = ? AND application_status = 'ACCEPTED' "
                + "ORDER BY id",
            (rs, rowNum) -> {
                EndorsementRecord e = new EndorsementRecord();
                e.setId(rs.getLong("id"));
                long cid = rs.getLong("business_case_id");
                e.setBusinessCaseId(rs.wasNull() ? null : cid);
                long bid = rs.getLong("bill_id");
                e.setBillId(rs.wasNull() ? null : bid);
                e.setPackageNo(rs.getString("package_no"));
                e.setEndorsementAmount(rs.getBigDecimal("endorsement_amount"));
                e.setEndorserParticipantCode(rs.getString("endorser_participant_code"));
                e.setEndorserParticipantIdentifier(rs.getString("endorser_participant_identifier"));
                e.setEndorseeParticipantCode(rs.getString("endorsee_participant_code"));
                e.setEndorseeParticipantIdentifier(rs.getString("endorsee_participant_identifier"));
                e.setApplicationStatus(rs.getString("application_status"));
                e.setBehaviorSeq(rs.getString("behavior_seq"));
                return e;
            },
            packageNo
        );
    }

    private static BillStatRow mapStatRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new BillStatRow(
            rs.getLong("id"),
            rs.getString("package_no"),
            rs.getString("bill_status"),
            rs.getString("circulation_flag"),
            rs.getInt("frozen_flag") == 1 ? 1 : 0,
            rs.getInt("stop_payment_flag") == 1 ? 1 : 0,
            rs.getInt("overdue_flag") == 1 ? 1 : 0,
            rs.getInt("settled_flag") == 1 ? 1 : 0,
            rs.getInt("back_endorsed_flag") == 1 ? 1 : 0,
            rs.getString("current_holder_participant_code"),
            rs.getString("current_holder_participant_identifier")
        );
    }

    private boolean isDamengDatabase() {
        Boolean result = jdbcTemplate.execute((ConnectionCallback<Boolean>) (Connection conn) -> {
            DatabaseMetaData meta = conn.getMetaData();
            String product = meta == null ? "" : String.valueOf(meta.getDatabaseProductName());
            return product.toUpperCase(Locale.ROOT).contains("DM");
        });
        return Boolean.TRUE.equals(result);
    }

    private boolean isColumnPresent(String tableName, String columnName) {
        try {
            jdbc().query(
                "SELECT " + columnName + " FROM " + tableName + " WHERE 1 = 0",
                rs -> { }
            );
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private boolean isTablePresent(String tableName) {
        try {
            jdbc().query(
                "SELECT 1 FROM " + tableName + " WHERE 1 = 0",
                rs -> { }
            );
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void executeDdlQuietly(String ddl) {
        try {
            jdbcTemplate.execute(ddl);
        } catch (RuntimeException error) {
            LOGGER.debug("忽略已存在或重复的 V71 DDL [{}]: {}", ddl, error.getMessage());
        }
    }

    private static int bucketFor(Long id) {
        long safe = id == null ? 0L : Math.abs(id.longValue());
        return (int) (safe % BillQueryFeedService.BUCKET_COUNT);
    }

    private static int toIntFlag(Integer flag) {
        return flag != null && flag.intValue() == 1 ? 1 : 0;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }

    public static final class BillStatRow {
        final long id;
        final String packageNo;
        final String billStatus;
        final String circulationFlag;
        final int frozenFlag;
        final int stopPaymentFlag;
        final int overdueFlag;
        final int settledFlag;
        final int backEndorsedFlag;
        final String holderCode;
        final String holderIdentifier;

        BillStatRow(
            long id,
            String packageNo,
            String billStatus,
            String circulationFlag,
            int frozenFlag,
            int stopPaymentFlag,
            int overdueFlag,
            int settledFlag,
            int backEndorsedFlag,
            String holderCode,
            String holderIdentifier
        ) {
            this.id = id;
            this.packageNo = packageNo;
            this.billStatus = billStatus;
            this.circulationFlag = circulationFlag;
            this.frozenFlag = frozenFlag;
            this.stopPaymentFlag = stopPaymentFlag;
            this.overdueFlag = overdueFlag;
            this.settledFlag = settledFlag;
            this.backEndorsedFlag = backEndorsedFlag;
            this.holderCode = holderCode;
            this.holderIdentifier = holderIdentifier;
        }
    }
}
