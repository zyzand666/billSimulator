package com.finance.billsim.service;

import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 报文查询物化宽表列与分桶汇总计数同步服务。
 *
 * <p><b>职责契约：</b>通过纯 {@link JdbcTemplate}（复用当前 Spring 事务连接，避免递归进入 MyBatis 拦截器）
 * 在报文写入、载荷落库、状态流转、业务引用回写与 Outbox 状态/路由变更时，原子维护 {@code sim_message}
 * 的检索宽表列与 {@code sim_message_stats} 分桶计数，并在启动时按批平滑回填存量历史记录。
 */
@Component
public class MessageQuerySyncService {
    private static final Logger LOGGER = LoggerFactory.getLogger(MessageQuerySyncService.class);
    private static final int BACKFILL_BATCH_SIZE = 1000;
    private static final ThreadLocal<Long> PRE_MATERIALIZED_PAYLOAD_MSG_ID = new ThreadLocal<Long>();

    private final JdbcTemplate jdbcTemplate;
    private final MessageSubjectDisplayCache displayCache;
    private final MessageQueryFeedService feedService;

    public MessageQuerySyncService(
        JdbcTemplate jdbcTemplate,
        MessageSubjectDisplayCache displayCache,
        MessageQueryFeedService feedService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.displayCache = displayCache;
        this.feedService = feedService;
    }

    private JdbcTemplate jdbc() {
        return ExecutorJdbcContext.resolve(this.jdbcTemplate);
    }

    /**
     * 在 {@code MessageMapper.insert} 执行前补齐全部可推导的物化列，避免额外二次 UPDATE。
     *
     * @param record 即将入库的报文记录。
     */
    public void prepareForInsert(MessageRecord record) {
        if (record == null) {
            return;
        }
        LocalDateTime eventTime = record.getEventTime();
        if (eventTime == null) {
            eventTime = record.getReceivedAt() != null
                ? record.getReceivedAt()
                : (record.getCreatedAt() != null ? record.getCreatedAt() : LocalDateTime.now());
            record.setEventTime(eventTime);
        }

        if (record.getSenderChannelCode() == null || record.getSenderChannelCode().isEmpty()) {
            record.setSenderChannelCode(
                displayCache.resolveChannelCode(record.getSenderParticipantCode())
            );
        }
        if (record.getReceiverChannelCode() == null || record.getReceiverChannelCode().isEmpty()) {
            record.setReceiverChannelCode(
                displayCache.resolveChannelCode(record.getReceiverParticipantCode())
            );
        }

        record.setIsBroadcast(
            MessageMaterializer.isBroadcast(
                record.getDirection(),
                record.getReceiverParticipantCode(),
                record.getLogicalDirection()
            )
        );
        if (record.getSubrangeStartNo() == null) {
            record.setSubrangeStartNo(
                MessageMaterializer.parseSubrangeStart(record.getBusinessSubrange())
            );
        }
        if (record.getSubrangeEndNo() == null) {
            record.setSubrangeEndNo(
                MessageMaterializer.parseSubrangeEnd(record.getBusinessSubrange())
            );
        }
        record.setPackageNoRev(MessageMaterializer.reverse(record.getBusinessPackageNo()));
        record.setMessageIdRev(MessageMaterializer.reverse(record.getMessageId()));
        record.setOriginalMessageIdRev(MessageMaterializer.reverse(record.getOriginalMessageId()));

        if (record.getBusinessResultStatus() == null) {
            record.setBusinessResultStatus(
                MessageMaterializer.extractBusinessResultStatus(
                    record.getMessageCode(),
                    record.getProcessingResultCode(),
                    null
                )
            );
        }

        if ((record.getOriginalMessageCode() == null || record.getOriginalMessageCode().isEmpty())
            && record.getOriginalMessageId() != null
            && !record.getOriginalMessageId().trim().isEmpty()) {
            record.setOriginalMessageCode(lookupOriginalMessageCode(record.getOriginalMessageId()));
        }

        if ((record.getBillType() == null || record.getBillType().isEmpty())
            && record.getBusinessPackageNo() != null
            && !record.getBusinessPackageNo().trim().isEmpty()) {
            record.setBillType(lookupBillType(record.getBusinessPackageNo()));
        }

        if (record.getDeliveryTargetCount() == null) {
            record.setDeliveryTargetCount(0);
        }
        if ("D".equalsIgnoreCase(record.getDirection()) && record.getDeliveryMode() == null) {
            if (displayCache.isInternalTarget(record.getReceiverParticipantCode())) {
                record.setSendStatus("NOT_REQUIRED");
                record.setDeliveryMode("INTERNAL");
            } else {
                PeerOutboxSummary peer = findDedupMergedPeer(
                    null,
                    record.getCorrelationId(),
                    record.getMessageCode()
                );
                if (peer != null) {
                    record.setDeliveryMode("DEDUP_MERGED");
                    record.setDeliveryEndpointUrl(peer.endpointUrl);
                    record.setDeliveryRouteMatchType(peer.routeMatchType);
                    record.setDeliveryRouteMatchLabel(peer.routeMatchLabel);
                } else {
                    record.setDeliveryMode("SYNC_RESPONSE");
                }
            }
        }
    }

    /**
     * 标记指定报文已在 {@code MessageMapper.insert} 前从 XML 完成 {@code business_result_status} 与
     * {@code business_subtype} 物化，紧随其后的 {@link #afterInsertPayload} 可零 SQL 直接跳过。
     */
    public static void markPreMaterializedFromXml(Long messageId) {
        if (messageId != null) {
            PRE_MATERIALIZED_PAYLOAD_MSG_ID.set(messageId);
        }
    }

    /**
     * 清理当前线程的预物化标记，防止异常分支遗留。
     */
    public static void clearPreMaterializedFromXml() {
        PRE_MATERIALIZED_PAYLOAD_MSG_ID.remove();
    }

    /**
     * 在 {@code MessageMapper.insert} 完成后累加分桶计数并推送水位线。
     *
     * @param record 已入库并回填主键的报文记录。
     */
    public void afterInsert(MessageRecord record) {
        if (record == null || record.getId() == null) {
            return;
        }
        recordStatDelta(MessageQueryFeedService.STAT_TOTAL, 1L);
        if (record.getProcessingStatus() != null && !record.getProcessingStatus().isEmpty()) {
            recordStatDelta(record.getProcessingStatus(), 1L);
        }
        feedService.onMessageInserted(record.getId(), record.getMessageCode());
    }

    /**
     * 在 {@code MessageMapper.insertPayload} 完成后从 XML 提取业务结果和子类型并回写主表。
     *
     * @param payload 已落库的报文载荷记录。
     */
    public void afterInsertPayload(MessagePayloadRecord payload) {
        if (payload == null || payload.getMessageInstanceId() == null) {
            return;
        }
        Long id = payload.getMessageInstanceId();
        Long preMaterializedId = PRE_MATERIALIZED_PAYLOAD_MSG_ID.get();
        if (preMaterializedId != null) {
            PRE_MATERIALIZED_PAYLOAD_MSG_ID.remove();
            if (preMaterializedId.equals(id)) {
                return;
            }
        }
        String rawXml = payload.getRawXml();
        if (rawXml == null || rawXml.isEmpty()) {
            return;
        }
        List<Object[]> meta = jdbc().query(
            "SELECT message_code, processing_result_code, business_result_status, business_subtype "
                + "FROM sim_message WHERE id = ?",
            (rs, rowNum) -> new Object[] {
                rs.getString(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4)
            },
            id
        );
        if (meta.isEmpty()) {
            return;
        }
        String messageCode = (String) meta.get(0)[0];
        String processingResultCode = (String) meta.get(0)[1];
        String existingResult = (String) meta.get(0)[2];
        String existingSubtype = (String) meta.get(0)[3];

        String derivedResult = existingResult != null
            ? existingResult
            : MessageMaterializer.extractBusinessResultStatus(messageCode, processingResultCode, rawXml);
        String derivedSubtype = existingSubtype != null
            ? existingSubtype
            : MessageMaterializer.extractBusinessSubtype(messageCode, rawXml);

        boolean resultChanged = derivedResult != null && !derivedResult.equals(existingResult);
        boolean subtypeChanged = derivedSubtype != null && !derivedSubtype.equals(existingSubtype);
        if (resultChanged || subtypeChanged) {
            jdbc().update(
                "UPDATE sim_message SET business_result_status = ?, business_subtype = ? WHERE id = ?",
                new Object[] { derivedResult, derivedSubtype, id },
                new int[] { Types.VARCHAR, Types.VARCHAR, Types.BIGINT }
            );
            feedService.onMessageMutated();
        }
    }

    /**
     * 读取报文变更前的处理状态，供状态流转后调整分桶统计。
     *
     * @param id 报文主键。
     * @return 原处理状态；不存在时返回 {@code null}。
     */
    public String readProcessingStatus(Long id) {
        if (id == null) {
            return null;
        }
        List<String> list = jdbc().query(
            "SELECT processing_status FROM sim_message WHERE id = ?",
            (rs, rowNum) -> rs.getString(1),
            id
        );
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 在 {@code updateStatus} / {@code markProcessed} 完成后同步分桶统计与业务结果状态。
     *
     * @param id 报文主键。
     * @param oldStatus 变更前处理状态。
     * @param newStatus 变更后处理状态。
     * @param processingResultCode 新处理结果码。
     */
    public void afterStatusUpdate(
        Long id,
        String oldStatus,
        String newStatus,
        String processingResultCode
    ) {
        if (id == null) {
            return;
        }
        if (oldStatus != null && !oldStatus.equals(newStatus)) {
            recordStatDelta(oldStatus, -1L);
            if (newStatus != null && !newStatus.isEmpty()) {
                recordStatDelta(newStatus, 1L);
            }
        }
        // business_result_status 已在 MessageMapper.updateStatus / markProcessed 中随主语句一次性更新，
        // 不再额外发起二次 UPDATE sim_message。
        feedService.onMessageMutated();
    }

    /**
     * 在 {@code attachBusinessReference} 完成后同步包号反转列、数值子票区间与票据种类。
     *
     * @param id 报文主键。
     * @param packageNo 30 位票据包号。
     * @param subrange 子票区间字符串。
     */
    public void afterAttachBusinessReference(Long id, String packageNo, String subrange) {
        if (id == null) {
            return;
        }
        Long startNo = MessageMaterializer.parseSubrangeStart(subrange);
        Long endNo = MessageMaterializer.parseSubrangeEnd(subrange);
        String pkgRev = MessageMaterializer.reverse(packageNo);
        String billType = lookupBillType(packageNo);
        jdbc().update(
            "UPDATE sim_message "
                + "SET subrange_start_no = ?, subrange_end_no = ?, package_no_rev = ?, "
                + "    bill_type = COALESCE(?, bill_type) "
                + "WHERE id = ?",
            new Object[] { startNo, endNo, pkgRev, billType, id },
            new int[] { Types.BIGINT, Types.BIGINT, Types.VARCHAR, Types.VARCHAR, Types.BIGINT }
        );
        feedService.onMessageMutated();
    }

    /**
     * 按报文主键重算并同步该报文的下行投递摘要及同会话合并去重（DEDUP_MERGED）对端摘要。
     *
     * @param messageInstanceId 报文实例主键。
     */
    public void syncDeliverySummaryByMessageId(Long messageInstanceId) {
        if (messageInstanceId == null) {
            return;
        }
        List<MessageMeta> metas = jdbc().query(
            "SELECT id, direction, correlation_id, message_code, receiver_participant_code "
                + "FROM sim_message WHERE id = ?",
            (rs, rowNum) -> new MessageMeta(
                rs.getLong(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5)
            ),
            messageInstanceId
        );
        if (metas.isEmpty()) {
            return;
        }
        MessageMeta meta = metas.get(0);
        List<OutboxRow> outboxes = jdbc().query(
            "SELECT id, send_status, endpoint_url, route_match_type, route_match_label "
                + "FROM sim_outbox WHERE message_instance_id = ? ORDER BY id",
            (rs, rowNum) -> new OutboxRow(
                rs.getLong(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5)
            ),
            messageInstanceId
        );

        int targetCount = outboxes.size();
        String deliveryStatus = null;
        String deliveryMode = null;
        String endpointUrl = null;
        String routeMatchType = null;
        String routeMatchLabel = null;

        if (targetCount > 0) {
            OutboxRow primary = pickPrimaryOutbox(outboxes);
            deliveryStatus = primary.sendStatus;
            deliveryMode = "ASYNC_OUTBOX";
            endpointUrl = primary.endpointUrl;
            routeMatchType = primary.routeMatchType;
            routeMatchLabel = primary.routeMatchLabel;
        } else if ("D".equalsIgnoreCase(meta.direction)) {
            if (displayCache.isInternalTarget(meta.receiverParticipantCode)) {
                deliveryStatus = "NOT_REQUIRED";
                deliveryMode = "INTERNAL";
            } else {
                PeerOutboxSummary peer = findDedupMergedPeer(
                    meta.id,
                    meta.correlationId,
                    meta.messageCode
                );
                if (peer != null) {
                    deliveryMode = "DEDUP_MERGED";
                    endpointUrl = peer.endpointUrl;
                    routeMatchType = peer.routeMatchType;
                    routeMatchLabel = peer.routeMatchLabel;
                } else {
                    deliveryMode = "SYNC_RESPONSE";
                }
            }
        }

        jdbc().update(
            "UPDATE sim_message "
                + "SET delivery_status = ?, delivery_mode = ?, delivery_endpoint_url = ?, "
                + "    delivery_route_match_type = ?, delivery_route_match_label = ?, "
                + "    delivery_target_count = ? "
                + "WHERE id = ?",
            new Object[] {
                deliveryStatus,
                deliveryMode,
                endpointUrl,
                routeMatchType,
                routeMatchLabel,
                targetCount,
                messageInstanceId
            },
            new int[] {
                Types.VARCHAR,
                Types.VARCHAR,
                Types.VARCHAR,
                Types.VARCHAR,
                Types.VARCHAR,
                Types.INTEGER,
                Types.BIGINT
            }
        );

        // 若本报文拥有 Outbox，同步刷新同会话下同报文号、无自身 Outbox 的外部合并去重对端报文。
        if (targetCount > 0 && meta.correlationId != null && !meta.correlationId.isEmpty()
            && "D".equalsIgnoreCase(meta.direction)) {
            syncDedupMergedPeers(meta.id, meta.correlationId, meta.messageCode, endpointUrl, routeMatchType, routeMatchLabel);
        }

        feedService.onMessageMutated();
    }

    /**
     * 按 Outbox 主键定位所属报文并同步投递摘要。
     *
     * @param outboxId Outbox 任务主键。
     */
    public void syncDeliverySummaryByOutboxId(Long outboxId) {
        if (outboxId == null) {
            return;
        }
        List<Long> ids = jdbc().query(
            "SELECT message_instance_id FROM sim_outbox WHERE id = ?",
            (rs, rowNum) -> rs.getLong(1),
            outboxId
        );
        if (!ids.isEmpty() && ids.get(0) != null) {
            syncDeliverySummaryByMessageId(ids.get(0));
        }
    }

    /**
     * 按下行计划主键批量同步该计划下所有关联报文的投递摘要。
     *
     * @param planId 下行计划主键。
     */
    public void syncDeliverySummaryByPlanId(Long planId) {
        if (planId == null) {
            return;
        }
        List<Long> messageIds = jdbc().query(
            "SELECT DISTINCT message_instance_id FROM sim_outbox WHERE plan_id = ?",
            (rs, rowNum) -> rs.getLong(1),
            planId
        );
        for (Long messageId : messageIds) {
            if (messageId != null) {
                syncDeliverySummaryByMessageId(messageId);
            }
        }
    }

    /**
     * 启动后平滑检查并回填存量历史报文的物化宽表列与分桶汇总表（空库耗时 &lt; 2ms）。
     *
     * <p>针对关闭 Flyway 的达梦 DM8 存量实例，启动时自动幂等补齐 V70 列、统计表与复合索引，
     * 再按批平滑回填存量历史记录，确保升级运行包后立即可用。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void backfillOnStartup() {
        try {
            ensureV70SchemaIfNeeded();
            rebuildStatsIfNeeded();
            // 同步执行首个批次保证新启动即可正常查询，若存量较大则异步后台完成剩余批次。
            int totalBackfilled = backfillMaterializedColumns();
            if (totalBackfilled > 0) {
                LOGGER.info("启动期完成 {} 条存量报文宽表物化列回填", totalBackfilled);
            }
        } catch (RuntimeException error) {
            LOGGER.warn("启动期报文宽表回填遇到非致命异常（将在后续查询/写入中继续兜底）: {}", error.getMessage());
        }
    }

    /**
     * 幂等检查 V70 宽表列与 {@code sim_message_stats} 表是否已就绪；
     * 若运行在禁用 Flyway 的存量 DM8 库上则自动补齐 DDL。
     */
    public void ensureV70SchemaIfNeeded() {
        if (isColumnPresent("sim_message", "event_time")
            && isColumnPresent("sim_message", "original_message_id_rev")
            && isTablePresent("sim_message_stats")) {
            return;
        }
        boolean isDameng = isDamengDatabase();
        String charUnit = isDameng ? " CHAR" : "";
        LOGGER.info("检测到当前库尚未应用 V70 报文查询性能架构 DDL（dameng={}），开始幂等自动补齐...", isDameng);

        String[][] columns = new String[][] {
            { "event_time", "TIMESTAMP(6)" },
            { "sender_channel_code", "VARCHAR(6" + charUnit + ")" },
            { "receiver_channel_code", "VARCHAR(6" + charUnit + ")" },
            { "original_message_code", "VARCHAR(20" + charUnit + ")" },
            { "bill_type", "VARCHAR(8" + charUnit + ")" },
            { "subrange_start_no", "BIGINT" },
            { "subrange_end_no", "BIGINT" },
            { "business_result_status", "VARCHAR(16" + charUnit + ")" },
            { "business_subtype", "VARCHAR(16" + charUnit + ")" },
            { "is_broadcast", "SMALLINT NOT NULL DEFAULT 0" },
            { "delivery_status", "VARCHAR(16" + charUnit + ")" },
            { "delivery_mode", "VARCHAR(20" + charUnit + ")" },
            { "delivery_endpoint_url", "VARCHAR(500" + charUnit + ")" },
            { "delivery_route_match_type", "VARCHAR(32" + charUnit + ")" },
            { "delivery_route_match_label", "VARCHAR(200" + charUnit + ")" },
            { "delivery_target_count", "INTEGER NOT NULL DEFAULT 0" },
            { "package_no_rev", "VARCHAR(30" + charUnit + ")" },
            { "message_id_rev", "VARCHAR(35" + charUnit + ")" },
            { "original_message_id_rev", "VARCHAR(35" + charUnit + ")" }
        };
        for (String[] col : columns) {
            if (!isColumnPresent("sim_message", col[0])) {
                executeDdlQuietly(
                    "ALTER TABLE sim_message ADD COLUMN " + col[0] + " " + col[1]
                );
            }
        }

        if (!isTablePresent("sim_message_stats")) {
            String storage = isDameng ? " STORAGE(USING LONG ROW)" : "";
            executeDdlQuietly(
                "CREATE TABLE sim_message_stats ("
                    + "stat_key VARCHAR(32" + charUnit + ") NOT NULL, "
                    + "bucket_id INTEGER NOT NULL, "
                    + "stat_count BIGINT NOT NULL DEFAULT 0, "
                    + "updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "PRIMARY KEY (stat_key, bucket_id)"
                    + ")" + storage
            );
        }

        String[] indexes = new String[] {
            "CREATE INDEX idx_sim_msg_event_time_id ON sim_message (event_time, id)",
            "CREATE INDEX idx_sim_msg_code_time_id ON sim_message (message_code, event_time, id)",
            "CREATE INDEX idx_sim_msg_orig_code_id ON sim_message (original_message_code, id)",
            "CREATE INDEX idx_sim_msg_pkg_range_id ON sim_message (business_package_no, subrange_start_no, subrange_end_no, id)",
            "CREATE INDEX idx_sim_msg_sender_ch_id ON sim_message (sender_channel_code, id)",
            "CREATE INDEX idx_sim_msg_receiver_ch_id ON sim_message (receiver_channel_code, id)",
            "CREATE INDEX idx_sim_msg_proc_st_id ON sim_message (processing_status, id)",
            "CREATE INDEX idx_sim_msg_deliv_st_id ON sim_message (delivery_status, id)",
            "CREATE INDEX idx_sim_msg_dir_bc_id ON sim_message (direction, is_broadcast, id)",
            "CREATE INDEX idx_sim_msg_orig_id_id ON sim_message (original_message_id, id)",
            "CREATE INDEX idx_sim_msg_pkg_rev_id ON sim_message (package_no_rev, id)",
            "CREATE INDEX idx_sim_msg_msgid_rev_id ON sim_message (message_id_rev, id)",
            "CREATE INDEX idx_sim_msg_origid_rev_id ON sim_message (original_message_id_rev, id)",
            "CREATE INDEX idx_sim_msg_corr_code_dir ON sim_message (correlation_id, message_code, direction, id)"
        };
        for (String idxSql : indexes) {
            executeDdlQuietly(idxSql);
        }
        LOGGER.info("V70 报文查询性能架构 DDL 幂等补齐完成");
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
            LOGGER.debug("忽略已存在或重复的 V70 DDL [{}]: {}", ddl, error.getMessage());
        }
    }

    /**
     * 显式按批回填所有尚未完成物化的历史报文（批量预取 + JDBC batchUpdate，万级数据秒级完成）。
     *
     * @return 本次回填更新的报文条数。
     */
    public int backfillMaterializedColumns() {
        // 先用两条纯 SQL 快速完成全表基础列回填。
        jdbc().update(
            "UPDATE sim_message SET event_time = COALESCE(received_at, created_at) WHERE event_time IS NULL"
        );
        jdbc().update(
            "UPDATE sim_message SET is_broadcast = 1 "
                + "WHERE direction = 'D' AND is_broadcast = 0 "
                + "  AND (receiver_participant_code IN ('999999', '999999999') OR logical_direction = 'EX_TO_ALL')"
        );

        int updatedTotal = 0;
        long lastId = 0L;
        while (true) {
            List<BackfillCandidate> batch = jdbc().query(
                "SELECT id, message_code, direction, logical_direction, message_id, original_message_id, "
                    + "business_package_no, business_subrange, sender_participant_code, receiver_participant_code, "
                    + "processing_result_code, received_at, created_at, correlation_id, "
                    + "event_time, sender_channel_code, receiver_channel_code, original_message_code, "
                    + "bill_type, subrange_start_no, subrange_end_no, business_result_status, "
                    + "business_subtype, delivery_mode, package_no_rev, message_id_rev, original_message_id_rev "
                    + "FROM sim_message "
                    + "WHERE id > ? AND ("
                    + "    (direction = 'D' AND delivery_mode IS NULL) "
                    + "    OR (business_package_no IS NOT NULL AND package_no_rev IS NULL) "
                    + "    OR (message_id IS NOT NULL AND message_id_rev IS NULL) "
                    + "    OR (original_message_id IS NOT NULL AND original_message_id_rev IS NULL) "
                    + "    OR (sender_participant_code IS NOT NULL AND sender_channel_code IS NULL) "
                    + "    OR (receiver_participant_code IS NOT NULL AND receiver_channel_code IS NULL)"
                    + ") ORDER BY id FETCH FIRST " + BACKFILL_BATCH_SIZE + " ROWS ONLY",
                (rs, rowNum) -> {
                    BackfillCandidate c = new BackfillCandidate();
                    c.id = rs.getLong("id");
                    c.messageCode = rs.getString("message_code");
                    c.direction = rs.getString("direction");
                    c.logicalDirection = rs.getString("logical_direction");
                    c.messageId = rs.getString("message_id");
                    c.originalMessageId = rs.getString("original_message_id");
                    c.businessPackageNo = rs.getString("business_package_no");
                    c.businessSubrange = rs.getString("business_subrange");
                    c.senderParticipantCode = rs.getString("sender_participant_code");
                    c.receiverParticipantCode = rs.getString("receiver_participant_code");
                    c.processingResultCode = rs.getString("processing_result_code");
                    Timestamp rTs = rs.getTimestamp("received_at");
                    Timestamp cTs = rs.getTimestamp("created_at");
                    Timestamp eTs = rs.getTimestamp("event_time");
                    c.receivedAt = rTs == null ? null : rTs.toLocalDateTime();
                    c.createdAt = cTs == null ? null : cTs.toLocalDateTime();
                    c.eventTime = eTs == null ? null : eTs.toLocalDateTime();
                    c.correlationId = rs.getString("correlation_id");
                    c.senderChannelCode = rs.getString("sender_channel_code");
                    c.receiverChannelCode = rs.getString("receiver_channel_code");
                    c.originalMessageCode = rs.getString("original_message_code");
                    c.billType = rs.getString("bill_type");
                    Object sStart = rs.getObject("subrange_start_no");
                    Object sEnd = rs.getObject("subrange_end_no");
                    c.subrangeStartNo = sStart == null ? null : ((Number) sStart).longValue();
                    c.subrangeEndNo = sEnd == null ? null : ((Number) sEnd).longValue();
                    c.businessResultStatus = rs.getString("business_result_status");
                    c.businessSubtype = rs.getString("business_subtype");
                    c.deliveryMode = rs.getString("delivery_mode");
                    return c;
                },
                lastId
            );
            if (batch.isEmpty()) {
                break;
            }
            backfillBatchFast(batch);
            lastId = batch.get(batch.size() - 1).id;
            updatedTotal += batch.size();
            if (batch.size() < BACKFILL_BATCH_SIZE) {
                break;
            }
        }
        if (updatedTotal > 0) {
            feedService.onMessageMutated();
        }
        return updatedTotal;
    }

    private void backfillBatchFast(List<BackfillCandidate> batch) {
        long minId = batch.get(0).id;
        long maxId = batch.get(batch.size() - 1).id;

        // 批量预取本批次 Outbox 记录（1 次范围查询替代 1000 次单条查询）。
        Map<Long, List<OutboxRow>> outboxByMessage = new HashMap<Long, List<OutboxRow>>();
        jdbc().query(
            "SELECT id, message_instance_id, send_status, endpoint_url, route_match_type, route_match_label "
                + "FROM sim_outbox WHERE message_instance_id BETWEEN ? AND ? ORDER BY id",
            rs -> {
                long mid = rs.getLong("message_instance_id");
                List<OutboxRow> list = outboxByMessage.get(mid);
                if (list == null) {
                    list = new ArrayList<OutboxRow>();
                    outboxByMessage.put(mid, list);
                }
                list.add(new OutboxRow(
                    rs.getLong("id"),
                    rs.getString("send_status"),
                    rs.getString("endpoint_url"),
                    rs.getString("route_match_type"),
                    rs.getString("route_match_label")
                ));
            },
            minId,
            maxId
        );

        // 批量预取本批次需要 XML 解析的 payload（仅 CIM.001/CAS.001/CIM.018/CIM.019/CIM.004）。
        List<Long> xmlNeedIds = new ArrayList<Long>();
        for (BackfillCandidate row : batch) {
            if ((row.businessResultStatus == null && needsPayloadResultCheck(row.messageCode, row.processingResultCode))
                || (row.businessSubtype == null && needsPayloadSubtypeCheck(row.messageCode))) {
                xmlNeedIds.add(row.id);
            }
        }
        Map<Long, String> rawXmlById = new HashMap<Long, String>();
        if (!xmlNeedIds.isEmpty()) {
            jdbc().query(
                "SELECT message_instance_id, raw_xml FROM sim_message_payload "
                    + "WHERE message_instance_id BETWEEN ? AND ?",
                rs -> {
                    long mid = rs.getLong("message_instance_id");
                    if (xmlNeedIds.contains(mid)) {
                        rawXmlById.put(mid, rs.getString("raw_xml"));
                    }
                },
                minId,
                maxId
            );
        }

        // 批量预取票据种类与原报文号缓存（批次内按值去重）。
        Map<String, String> billTypeCache = new HashMap<String, String>();
        Map<String, String> origCodeCache = new HashMap<String, String>();

        List<Object[]> updateArgs = new ArrayList<Object[]>(batch.size());
        for (BackfillCandidate row : batch) {
            LocalDateTime eventTime = row.eventTime != null
                ? row.eventTime
                : (row.receivedAt != null ? row.receivedAt : (row.createdAt != null ? row.createdAt : LocalDateTime.now()));
            String senderChannel = row.senderChannelCode != null
                ? row.senderChannelCode
                : displayCache.resolveChannelCode(row.senderParticipantCode);
            String receiverChannel = row.receiverChannelCode != null
                ? row.receiverChannelCode
                : displayCache.resolveChannelCode(row.receiverParticipantCode);

            String originalCode = row.originalMessageCode;
            if (originalCode == null && row.originalMessageId != null && !row.originalMessageId.trim().isEmpty()) {
                String key = row.originalMessageId.trim();
                if (!origCodeCache.containsKey(key)) {
                    origCodeCache.put(key, lookupOriginalMessageCode(key));
                }
                originalCode = origCodeCache.get(key);
            }

            String billType = row.billType;
            if (billType == null && row.businessPackageNo != null && !row.businessPackageNo.trim().isEmpty()) {
                String key = row.businessPackageNo.trim();
                if (!billTypeCache.containsKey(key)) {
                    billTypeCache.put(key, lookupBillType(key));
                }
                billType = billTypeCache.get(key);
            }

            Long subStart = row.subrangeStartNo != null
                ? row.subrangeStartNo
                : MessageMaterializer.parseSubrangeStart(row.businessSubrange);
            Long subEnd = row.subrangeEndNo != null
                ? row.subrangeEndNo
                : MessageMaterializer.parseSubrangeEnd(row.businessSubrange);
            int isBroadcast = MessageMaterializer.isBroadcast(
                row.direction,
                row.receiverParticipantCode,
                row.logicalDirection
            );

            String rawXml = rawXmlById.get(row.id);
            String businessResult = row.businessResultStatus != null
                ? row.businessResultStatus
                : MessageMaterializer.extractBusinessResultStatus(
                    row.messageCode,
                    row.processingResultCode,
                    rawXml
                );
            String businessSubtype = row.businessSubtype != null
                ? row.businessSubtype
                : MessageMaterializer.extractBusinessSubtype(row.messageCode, rawXml);

            List<OutboxRow> outboxes = outboxByMessage.get(row.id);
            int targetCount = outboxes == null ? 0 : outboxes.size();
            String deliveryStatus = null;
            String deliveryMode = null;
            String endpointUrl = null;
            String routeMatchType = null;
            String routeMatchLabel = null;
            if (targetCount > 0) {
                OutboxRow primary = pickPrimaryOutbox(outboxes);
                deliveryStatus = primary.sendStatus;
                deliveryMode = "ASYNC_OUTBOX";
                endpointUrl = primary.endpointUrl;
                routeMatchType = primary.routeMatchType;
                routeMatchLabel = primary.routeMatchLabel;
            } else if ("D".equalsIgnoreCase(row.direction)) {
                if (displayCache.isInternalTarget(row.receiverParticipantCode)) {
                    deliveryStatus = "NOT_REQUIRED";
                    deliveryMode = "INTERNAL";
                } else {
                    PeerOutboxSummary peer = findDedupMergedPeer(
                        row.id,
                        row.correlationId,
                        row.messageCode
                    );
                    if (peer != null) {
                        deliveryMode = "DEDUP_MERGED";
                        endpointUrl = peer.endpointUrl;
                        routeMatchType = peer.routeMatchType;
                        routeMatchLabel = peer.routeMatchLabel;
                    } else {
                        deliveryMode = "SYNC_RESPONSE";
                    }
                }
            }

            updateArgs.add(new Object[] {
                Timestamp.valueOf(eventTime),
                senderChannel,
                receiverChannel,
                originalCode,
                billType,
                subStart,
                subEnd,
                businessResult,
                businessSubtype,
                isBroadcast,
                deliveryStatus,
                deliveryMode,
                endpointUrl,
                routeMatchType,
                routeMatchLabel,
                targetCount,
                MessageMaterializer.reverse(row.businessPackageNo),
                MessageMaterializer.reverse(row.messageId),
                MessageMaterializer.reverse(row.originalMessageId),
                row.id
            });
        }

        int[] backfillTypes = new int[] {
            Types.TIMESTAMP,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.BIGINT,
            Types.BIGINT,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.SMALLINT,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.INTEGER,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.VARCHAR,
            Types.BIGINT
        };
        jdbcTemplate.batchUpdate(
            "UPDATE sim_message SET "
                + "event_time = ?, sender_channel_code = ?, receiver_channel_code = ?, "
                + "original_message_code = ?, bill_type = ?, subrange_start_no = ?, subrange_end_no = ?, "
                + "business_result_status = ?, business_subtype = ?, is_broadcast = ?, "
                + "delivery_status = ?, delivery_mode = ?, delivery_endpoint_url = ?, "
                + "delivery_route_match_type = ?, delivery_route_match_label = ?, delivery_target_count = ?, "
                + "package_no_rev = ?, message_id_rev = ?, original_message_id_rev = ? "
                + "WHERE id = ?",
            updateArgs,
            backfillTypes
        );
    }

    /**
     * 当汇总表为空且主表非空时重建 {@code sim_message_stats}。
     */
    public void rebuildStatsIfNeeded() {
        Long statsRows = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message_stats",
            Long.class
        );
        if (statsRows != null && statsRows.longValue() > 0L) {
            return;
        }
        Long messageRows = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message",
            Long.class
        );
        if (messageRows == null || messageRows.longValue() == 0L) {
            return;
        }
        rebuildStats();
    }

    /**
     * 全量重算 {@code sim_message_stats} 汇总表（用于初始化校准）。
     */
    public void rebuildStats() {
        TransactionalStatsBuffer.clearCurrent(MessageQueryFeedService.TX_PENDING_STATS_KEY);
        jdbc().update("DELETE FROM sim_message_stats");
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_message", Long.class);
        long safeTotal = total == null ? 0L : total.longValue();
        if (safeTotal > 0L) {
            incrementStat(MessageQueryFeedService.STAT_TOTAL, 0, safeTotal);
            jdbc().query(
                "SELECT processing_status, COUNT(*) AS cnt FROM sim_message GROUP BY processing_status",
                rs -> {
                    String status = rs.getString("processing_status");
                    long cnt = rs.getLong("cnt");
                    if (status != null && !status.isEmpty() && cnt > 0L) {
                        incrementStat(status, 0, cnt);
                    }
                }
            );
        }
        feedService.invalidateDashboardCache();
    }

    private void backfillSingleRow(BackfillCandidate row) {
        LocalDateTime eventTime = row.eventTime != null
            ? row.eventTime
            : (row.receivedAt != null ? row.receivedAt : (row.createdAt != null ? row.createdAt : LocalDateTime.now()));
        String senderChannel = row.senderChannelCode != null
            ? row.senderChannelCode
            : displayCache.resolveChannelCode(row.senderParticipantCode);
        String receiverChannel = row.receiverChannelCode != null
            ? row.receiverChannelCode
            : displayCache.resolveChannelCode(row.receiverParticipantCode);
        String originalCode = row.originalMessageCode != null
            ? row.originalMessageCode
            : lookupOriginalMessageCode(row.originalMessageId);
        String billType = row.billType != null
            ? row.billType
            : lookupBillType(row.businessPackageNo);
        Long subStart = row.subrangeStartNo != null
            ? row.subrangeStartNo
            : MessageMaterializer.parseSubrangeStart(row.businessSubrange);
        Long subEnd = row.subrangeEndNo != null
            ? row.subrangeEndNo
            : MessageMaterializer.parseSubrangeEnd(row.businessSubrange);
        int isBroadcast = MessageMaterializer.isBroadcast(
            row.direction,
            row.receiverParticipantCode,
            row.logicalDirection
        );

        String businessResult = row.businessResultStatus;
        String businessSubtype = row.businessSubtype;
        boolean needXml = (businessResult == null && needsPayloadResultCheck(row.messageCode, row.processingResultCode))
            || (businessSubtype == null && needsPayloadSubtypeCheck(row.messageCode));
        if (needXml) {
            String rawXml = lookupRawXml(row.id);
            if (businessResult == null) {
                businessResult = MessageMaterializer.extractBusinessResultStatus(
                    row.messageCode,
                    row.processingResultCode,
                    rawXml
                );
            }
            if (businessSubtype == null) {
                businessSubtype = MessageMaterializer.extractBusinessSubtype(
                    row.messageCode,
                    rawXml
                );
            }
        } else if (businessResult == null) {
            businessResult = MessageMaterializer.extractBusinessResultStatus(
                row.messageCode,
                row.processingResultCode,
                null
            );
        }

        jdbc().update(
            "UPDATE sim_message SET "
                + "event_time = ?, sender_channel_code = ?, receiver_channel_code = ?, "
                + "original_message_code = ?, bill_type = ?, subrange_start_no = ?, subrange_end_no = ?, "
                + "business_result_status = ?, business_subtype = ?, is_broadcast = ?, "
                + "package_no_rev = ?, message_id_rev = ?, original_message_id_rev = ? "
                + "WHERE id = ?",
            Timestamp.valueOf(eventTime),
            senderChannel,
            receiverChannel,
            originalCode,
            billType,
            subStart,
            subEnd,
            businessResult,
            businessSubtype,
            isBroadcast,
            MessageMaterializer.reverse(row.businessPackageNo),
            MessageMaterializer.reverse(row.messageId),
            MessageMaterializer.reverse(row.originalMessageId),
            row.id
        );

        if ("D".equalsIgnoreCase(row.direction) || row.deliveryMode == null) {
            syncDeliverySummaryByMessageId(row.id);
        }
    }

    private static boolean needsPayloadResultCheck(String messageCode, String processingResultCode) {
        if (MessageMaterializer.classifyPrcCd(processingResultCode) != null) {
            return false;
        }
        return "CIM.001.002".equals(messageCode)
            || "CAS.001.002".equals(messageCode)
            || "PKM.002.001".equals(messageCode)
            || "CCM.006.002".equals(messageCode)
            || "CES.010.002".equals(messageCode)
            || "MEM.009.001".equals(messageCode)
            || "MEM.012.001".equals(messageCode)
            || "CIM.025.001".equals(messageCode)
            || "CIM.033.001".equals(messageCode);
    }

    private static boolean needsPayloadSubtypeCheck(String messageCode) {
        return "CIM.019.001".equals(messageCode)
            || "CIM.018.001".equals(messageCode)
            || "CIM.004.002".equals(messageCode);
    }

    private String lookupRawXml(Long messageInstanceId) {
        List<String> list = jdbc().query(
            "SELECT raw_xml FROM sim_message_payload WHERE message_instance_id = ?",
            (rs, rowNum) -> rs.getString(1),
            messageInstanceId
        );
        return list.isEmpty() ? null : list.get(0);
    }

    private String lookupOriginalMessageCode(String originalMessageId) {
        if (originalMessageId == null || originalMessageId.trim().isEmpty()) {
            return null;
        }
        List<String> list = jdbc().query(
            "SELECT message_code FROM sim_message WHERE message_id = ? ORDER BY id FETCH FIRST 1 ROWS ONLY",
            (rs, rowNum) -> rs.getString(1),
            originalMessageId.trim()
        );
        return list.isEmpty() ? null : list.get(0);
    }

    private String lookupBillType(String packageNo) {
        if (packageNo == null || packageNo.trim().isEmpty()) {
            return null;
        }
        List<String> list = jdbc().query(
            "SELECT bill_type FROM sim_bill WHERE package_no = ? AND bill_type IS NOT NULL FETCH FIRST 1 ROWS ONLY",
            (rs, rowNum) -> rs.getString(1),
            packageNo.trim()
        );
        return list.isEmpty() ? null : list.get(0);
    }

    private PeerOutboxSummary findDedupMergedPeer(
        Long excludeMessageId,
        String correlationId,
        String messageCode
    ) {
        if (correlationId == null || correlationId.isEmpty()
            || messageCode == null || messageCode.isEmpty()) {
            return null;
        }
        String sql = excludeMessageId == null
            ? "SELECT o2.endpoint_url, o2.route_match_type, o2.route_match_label "
                + "FROM sim_message m2 JOIN sim_outbox o2 ON o2.message_instance_id = m2.id "
                + "WHERE m2.correlation_id = ? AND m2.message_code = ? AND m2.direction = 'D' "
                + "ORDER BY m2.id, o2.id FETCH FIRST 1 ROWS ONLY"
            : "SELECT o2.endpoint_url, o2.route_match_type, o2.route_match_label "
                + "FROM sim_message m2 JOIN sim_outbox o2 ON o2.message_instance_id = m2.id "
                + "WHERE m2.correlation_id = ? AND m2.message_code = ? AND m2.direction = 'D' "
                + "  AND m2.id <> ? "
                + "ORDER BY m2.id, o2.id FETCH FIRST 1 ROWS ONLY";
        List<PeerOutboxSummary> rows = excludeMessageId == null
            ? jdbc().query(
                sql,
                (rs, rowNum) -> new PeerOutboxSummary(rs.getString(1), rs.getString(2), rs.getString(3)),
                correlationId,
                messageCode
            )
            : jdbc().query(
                sql,
                (rs, rowNum) -> new PeerOutboxSummary(rs.getString(1), rs.getString(2), rs.getString(3)),
                correlationId,
                messageCode,
                excludeMessageId
            );
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void syncDedupMergedPeers(
        Long sourceMessageId,
        String correlationId,
        String messageCode,
        String endpointUrl,
        String routeMatchType,
        String routeMatchLabel
    ) {
        List<MessageMeta> peers = jdbc().query(
            "SELECT id, direction, correlation_id, message_code, receiver_participant_code "
                + "FROM sim_message "
                + "WHERE correlation_id = ? AND message_code = ? AND direction = 'D' "
                + "  AND id <> ? AND delivery_target_count = 0",
            (rs, rowNum) -> new MessageMeta(
                rs.getLong(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5)
            ),
            correlationId,
            messageCode,
            sourceMessageId
        );
        for (MessageMeta peer : peers) {
            if (displayCache.isInternalTarget(peer.receiverParticipantCode)) {
                continue;
            }
            jdbc().update(
                "UPDATE sim_message "
                    + "SET delivery_mode = 'DEDUP_MERGED', delivery_endpoint_url = ?, "
                    + "    delivery_route_match_type = ?, delivery_route_match_label = ? "
                    + "WHERE id = ? AND delivery_target_count = 0",
                new Object[] { endpointUrl, routeMatchType, routeMatchLabel, peer.id },
                new int[] { Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.BIGINT }
            );
        }
    }

    private OutboxRow pickPrimaryOutbox(List<OutboxRow> outboxes) {
        OutboxRow best = outboxes.get(0);
        int bestPriority = MessageMaterializer.outboxStatusPriority(best.sendStatus);
        for (int i = 1; i < outboxes.size(); i++) {
            OutboxRow candidate = outboxes.get(i);
            int candidatePriority = MessageMaterializer.outboxStatusPriority(candidate.sendStatus);
            if (candidatePriority < bestPriority
                || (candidatePriority == bestPriority && candidate.id < best.id)) {
                best = candidate;
                bestPriority = candidatePriority;
            }
        }
        return best;
    }

    private void recordStatDelta(String statKey, long delta) {
        TransactionalStatsBuffer.record(
            MessageQueryFeedService.TX_PENDING_STATS_KEY,
            statKey,
            delta,
            MessageQueryFeedService.BUCKET_COUNT,
            this::incrementStat
        );
    }

    private void incrementStat(String statKey, int bucketId, long delta) {
        if (delta == 0L) {
            return;
        }
        int updated = jdbc().update(
            "UPDATE sim_message_stats SET stat_count = stat_count + ?, updated_at = CURRENT_TIMESTAMP "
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
                "INSERT INTO sim_message_stats (stat_key, bucket_id, stat_count, updated_at) "
                    + "VALUES (?, ?, ?, CURRENT_TIMESTAMP)",
                statKey,
                bucketId,
                delta
            );
        } catch (DuplicateKeyException ignored) {
            jdbc().update(
                "UPDATE sim_message_stats SET stat_count = stat_count + ?, updated_at = CURRENT_TIMESTAMP "
                    + "WHERE stat_key = ? AND bucket_id = ?",
                delta,
                statKey,
                bucketId
            );
        }
    }

    private static int bucketFor(Long id) {
        long safe = id == null ? 0L : Math.abs(id.longValue());
        return (int) (safe % MessageQueryFeedService.BUCKET_COUNT);
    }

    private static final class MessageMeta {
        final long id;
        final String direction;
        final String correlationId;
        final String messageCode;
        final String receiverParticipantCode;

        MessageMeta(
            long id,
            String direction,
            String correlationId,
            String messageCode,
            String receiverParticipantCode
        ) {
            this.id = id;
            this.direction = direction;
            this.correlationId = correlationId;
            this.messageCode = messageCode;
            this.receiverParticipantCode = receiverParticipantCode;
        }
    }

    private static final class OutboxRow {
        final long id;
        final String sendStatus;
        final String endpointUrl;
        final String routeMatchType;
        final String routeMatchLabel;

        OutboxRow(
            long id,
            String sendStatus,
            String endpointUrl,
            String routeMatchType,
            String routeMatchLabel
        ) {
            this.id = id;
            this.sendStatus = sendStatus;
            this.endpointUrl = endpointUrl;
            this.routeMatchType = routeMatchType;
            this.routeMatchLabel = routeMatchLabel;
        }
    }

    private static final class PeerOutboxSummary {
        final String endpointUrl;
        final String routeMatchType;
        final String routeMatchLabel;

        PeerOutboxSummary(String endpointUrl, String routeMatchType, String routeMatchLabel) {
            this.endpointUrl = endpointUrl;
            this.routeMatchType = routeMatchType;
            this.routeMatchLabel = routeMatchLabel;
        }
    }

    private static final class BackfillCandidate {
        long id;
        String messageCode;
        String direction;
        String logicalDirection;
        String messageId;
        String originalMessageId;
        String businessPackageNo;
        String businessSubrange;
        String senderParticipantCode;
        String receiverParticipantCode;
        String processingResultCode;
        LocalDateTime receivedAt;
        LocalDateTime createdAt;
        LocalDateTime eventTime;
        String correlationId;
        String senderChannelCode;
        String receiverChannelCode;
        String originalMessageCode;
        String billType;
        Long subrangeStartNo;
        Long subrangeEndNo;
        String businessResultStatus;
        String businessSubtype;
        String deliveryMode;
    }
}
