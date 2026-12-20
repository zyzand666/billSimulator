package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.DownlinkTaskRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import com.finance.billsim.service.DownlinkManagementService;
import com.finance.billsim.service.OutboxService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-downlink;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class DownlinkManagementIntegrationTest {
    private static final String PARTICIPANT_A = "100000001";

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private OutboxMapper outboxMapper;

    @Autowired
    private DownlinkMapper downlinkMapper;

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private DownlinkManagementService downlinkService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void skipsHttpOutboxForInternalSimulatedTarget() {
        MessageRecord message = insertMessage("downlink-internal");
        message.setReceiverParticipantCode("200000001");

        OutboxRecord result = outboxService.enqueueToA(message, 1);

        assertThat(result.getTargetKind()).isEqualTo("INTERNAL_SIMULATION");
        assertThat(result.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(result.getId()).isNull();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE target_participant_code = '200000001'",
            Integer.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_downlink_plan WHERE target_participant_code = '200000001'",
            Integer.class
        )).isZero();
    }

    @Test
    void honorsDelayAndDependencyBeforeSending() {
        MessageRecord firstMessage = insertMessage("downlink-first");
        LocalDateTime now = LocalDateTime.now();
        OutboxRecord first = outboxService.enqueueToA(
            firstMessage,
            1,
            now.plusDays(1),
            null,
            "CONFIRMATION",
            10,
            "DELAYED"
        );
        MessageRecord secondMessage = insertMessage("downlink-second");
        secondMessage.setRootMessageId(firstMessage.getId());
        secondMessage.setCorrelationId(firstMessage.getCorrelationId());
        updateConversation(secondMessage, firstMessage);
        OutboxRecord second = outboxService.enqueueToA(
            secondMessage,
            2,
            now,
            first.getId(),
            "FORWARD",
            20,
            "DELAYED"
        );

        assertThat(first.getPlanId()).isEqualTo(second.getPlanId());
        assertThat(outboxMapper.findDue(now.plusHours(1), 100))
            .extracting(OutboxRecord::getId)
            .doesNotContain(first.getId(), second.getId());
        assertThat(outboxMapper.findDue(now.plusDays(2), 100))
            .extracting(OutboxRecord::getId)
            .contains(first.getId())
            .doesNotContain(second.getId());

        outboxMapper.markSent(first.getId(), now);

        assertThat(outboxMapper.findDue(now.plusDays(2), 100))
            .extracting(OutboxRecord::getId)
            .contains(second.getId());
    }

    @Test
    void recoversExpiredClaimAndRejectsSecondClaimBeforeLeaseExpiry() {
        OutboxRecord task = outboxService.enqueueToA(insertMessage("downlink-lease"), 1);
        LocalDateTime now = LocalDateTime.now();

        assertThat(outboxMapper.claim(task.getId(), "worker-one", now.plusMinutes(1), now))
            .isEqualTo(1);
        assertThat(outboxMapper.claim(task.getId(), "worker-two", now.plusMinutes(2), now))
            .isEqualTo(0);
        assertThat(outboxMapper.countOwnedClaim(
            task.getId(),
            "worker-one",
            now.plusSeconds(30)
        )).isEqualTo(1);
        assertThat(outboxMapper.findDue(now, 100))
            .extracting(OutboxRecord::getId)
            .doesNotContain(task.getId());

        assertThat(outboxMapper.claim(
            task.getId(),
            "worker-three",
            now.plusMinutes(3),
            now.plusMinutes(2)
        )).isEqualTo(1);
        assertThat(outboxMapper.countOwnedClaim(
            task.getId(),
            "worker-one",
            now.plusMinutes(2)
        )).isEqualTo(0);
        assertThat(outboxMapper.countOwnedClaim(
            task.getId(),
            "worker-three",
            now.plusMinutes(2)
        )).isEqualTo(1);
    }

    @Test
    void reschedulesAndCancelsTaskWithAuditHistory() {
        OutboxRecord task = outboxService.enqueueToA(insertMessage("downlink-change"), 1);
        LocalDateTime newTime = LocalDateTime.now().plusHours(3);

        DownlinkTaskRecord rescheduled = downlinkService.reschedule(
            task.getId(),
            newTime,
            "联调窗口调整"
        );
        DownlinkTaskRecord canceled = downlinkService.cancelTask(
            task.getId(),
            "测试完成前取消"
        );

        assertThat(rescheduled.getLastRescheduleReason()).isEqualTo("联调窗口调整");
        assertThat(canceled.getSendStatus()).isEqualTo("CANCELED");
        assertThat(canceled.getCancelReason()).isEqualTo("测试完成前取消");
        assertThat(downlinkMapper.findActions(task.getId()))
            .extracting(action -> action.getActionType())
            .containsExactly("CANCEL", "RESCHEDULE");
        assertThat(downlinkMapper.findPlanById(canceled.getPlanId()).getPlanStatus())
            .isEqualTo("CANCELED");
    }

    @Test
    void requeuesFailedTaskForManualResendWithAuditHistory() {
        OutboxRecord task = outboxService.enqueueToA(insertMessage("downlink-resend"), 1);
        LocalDateTime failedAt = LocalDateTime.now();
        outboxMapper.markRetry(
            task.getId(),
            5,
            failedAt.plusMinutes(1),
            "HTTP_503",
            "下游接口未返回 HTTP 2xx",
            failedAt.minusSeconds(1)
        );
        outboxMapper.markFailed(
            task.getId(),
            "HTTP_503",
            "下游接口未返回 HTTP 2xx",
            failedAt
        );
        downlinkMapper.refreshPlanStatus(task.getPlanId(), failedAt);

        DownlinkTaskRecord failed = downlinkMapper.findTaskById(task.getId());
        assertThat(failed.getRetryCount()).isEqualTo(5);
        assertThat(failed.getNextRetryAt()).isNull();

        DownlinkTaskRecord pending = downlinkService.resendFailed(
            task.getId(),
            "接口恢复后人工重发"
        );

        assertThat(pending.getSendStatus()).isEqualTo("PENDING");
        assertThat(pending.getRetryCount()).isZero();
        assertThat(pending.getLastRescheduleReason()).isEqualTo("接口恢复后人工重发");
        assertThat(pending.getScheduledAt()).isNotNull();
        assertThat(downlinkMapper.findActions(task.getId()))
            .extracting(action -> action.getActionType())
            .containsExactly("RESEND");
        assertThat(downlinkMapper.findPlanById(task.getPlanId()).getPlanStatus())
            .isEqualTo("ACTIVE");
    }

    @Test
    void bulkRequeuesAllFailedTasksWithAuditHistory() {
        List<Long> taskIds = new java.util.ArrayList<Long>();
        for (int i = 0; i < 3; i++) {
            OutboxRecord task = outboxService.enqueueToA(
                insertMessage("downlink-bulk-" + i),
                1
            );
            outboxMapper.markFailed(
                task.getId(),
                "HTTP_503",
                "批量重发测试失败",
                LocalDateTime.now()
            );
            taskIds.add(task.getId());
        }

        Map<String, Object> result = downlinkService.resendAllFailed("批量恢复", 10);

        assertThat(((Number) result.get("resent")).intValue()).isEqualTo(3);
        assertThat(((Number) result.get("skipped")).intValue()).isZero();
        for (Long taskId : taskIds) {
            assertThat(downlinkMapper.findTaskById(taskId).getSendStatus())
                .isEqualTo("PENDING");
            assertThat(downlinkMapper.findActions(taskId))
                .extracting(action -> action.getActionType())
                .containsExactly("RESEND_BATCH");
        }
    }

    @Test
    void messageQueryShowsFailedAndRequeuedDownlinkStatus() {
        MessageRecord message = insertMessage("downlink-message-status");
        OutboxRecord task = outboxService.enqueueToA(message, 1);

        outboxMapper.markFailed(
            task.getId(),
            "HTTP_500",
            "下游接口未返回 HTTP 2xx",
            LocalDateTime.now()
        );

        assertThat(messageMapper.findById(message.getId()).getSendStatus())
            .isEqualTo("FAILED");

        downlinkService.resendFailed(task.getId(), "下游恢复后人工重发");

        assertThat(messageMapper.findById(message.getId()).getSendStatus())
            .isEqualTo("PENDING");
    }

    /**
     * 校验下行任务详情能读取投递尝试记录及其入库时间。
     *
     * <p>实现要点：先写入一条投递尝试，再通过管理服务读取详情，确保
     * `sim_delivery_attempt.created_at` 能映射到 `DeliveryAttemptRecord.createdAt`，
     * 防止详情接口因结果映射缺少属性而整体 500。
     */
    @Test
    void detailReturnsDeliveryAttemptsWithCreationTimestamp() {
        OutboxRecord task = outboxService.enqueueToA(insertMessage("downlink-detail"), 1);
        LocalDateTime startedAt = LocalDateTime.now();
        DeliveryAttemptRecord attempt = new DeliveryAttemptRecord();
        attempt.setOutboxId(task.getId());
        attempt.setAttemptNo(1);
        attempt.setStartedAt(startedAt);
        attempt.setFinishedAt(startedAt.plusSeconds(1));
        attempt.setResultStatus("FAILED");
        attempt.setHttpStatus(503);
        attempt.setErrorCode("HTTP_503");
        attempt.setErrorMessage("下游接口未返回 HTTP 2xx");
        attempt.setDurationMs(25L);
        outboxMapper.insertDeliveryAttempt(attempt);

        Map<String, Object> detail = downlinkService.detail(task.getId());

        DownlinkTaskRecord detailTask = (DownlinkTaskRecord) detail.get("task");
        assertThat(detailTask).isNotNull();
        assertThat(detailTask.getBusinessPackageNo())
            .isEqualTo("510000000000120261117000000001");
        assertThat(detailTask.getBusinessSubrange())
            .isEqualTo("000000000001,000000100000");
        assertThat(detailTask.getAttemptCount()).isEqualTo(1);
        assertThat(detail.get("plan")).isNotNull();
        @SuppressWarnings("unchecked")
        List<DeliveryAttemptRecord> attempts =
            (List<DeliveryAttemptRecord>) detail.get("attempts");
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).getCreatedAt()).isNotNull();
        assertThat(attempts.get(0).getErrorCode()).isEqualTo("HTTP_503");
        assertThat(attempts.get(0).getDurationMs()).isEqualTo(25L);
    }

    @Test
    void planCancellationPreservesSentTaskAndCancelsPendingTask() {
        MessageRecord firstMessage = insertMessage("downlink-plan-first");
        OutboxRecord sentTask = outboxService.enqueueToA(firstMessage, 1);
        MessageRecord secondMessage = insertMessage("downlink-plan-second");
        updateConversation(secondMessage, firstMessage);
        OutboxRecord pendingTask = outboxService.enqueueToA(
            secondMessage,
            2,
            LocalDateTime.now().plusHours(1)
        );
        outboxMapper.markSent(sentTask.getId(), LocalDateTime.now());

        Map<String, Object> result = downlinkService.cancelPlan(
            pendingTask.getPlanId(),
            "整体计划取消"
        );

        assertThat(result.get("canceledCount")).isEqualTo(1);
        assertThat(result.get("preservedCount")).isEqualTo(1);
        assertThat(downlinkMapper.findTaskById(sentTask.getId()).getSendStatus())
            .isEqualTo("SENT");
        assertThat(downlinkMapper.findTaskById(pendingTask.getId()).getSendStatus())
            .isEqualTo("CANCELED");
        assertThat(downlinkMapper.findPlanById(pendingTask.getPlanId()).getPlanStatus())
            .isEqualTo("CANCELED");
        assertThat(downlinkMapper.findActions(pendingTask.getId()))
            .extracting(action -> action.getActionType())
            .containsExactly("PLAN_CANCEL");
    }

    @Test
    void pagesTasksUsingMessageAndStatusFilters() {
        OutboxRecord task = outboxService.enqueueToA(insertMessage("downlink-page"), 1);

        Map<String, Object> page = downlinkService.page(
            0,
            20,
            "PENDING",
            "CONFIRMATION",
            "CIM.001",
            PARTICIPANT_A,
            task.getBusinessDate(),
            "",
            null,
            null
        );

        assertThat(page.get("total")).isEqualTo(1L);
        assertThat((List<?>) page.get("items"))
            .extracting(item -> ((DownlinkTaskRecord) item).getId())
            .containsExactly(task.getId());
        assertThat((List<?>) page.get("statusCounts"))
            .as("全局发送状态统计")
            .isNotEmpty();
        assertThat((List<?>) page.get("messageCodes"))
            .as("报文号下拉候选只取下行任务使用过的报文编号")
            .contains("CIM.001.002");

        Map<String, Object> byChannel = downlinkService.page(
            0,
            20,
            "PENDING",
            "CONFIRMATION",
            "CIM.001",
            "100000",
            task.getBusinessDate(),
            "",
            null,
            null
        );
        assertThat(byChannel.get("total")).isEqualTo(1L);
        assertThat((List<?>) byChannel.get("items"))
            .extracting(item -> ((DownlinkTaskRecord) item).getId())
            .containsExactly(task.getId());
    }

    @Test
    void resolvesOriginalMessageCodeForConfirmationTask() {
        insertMessage("origin-msg-001", "NES.001.001", null);
        MessageRecord confirmation = insertMessage(
            "confirm-msg-001",
            "CIM.001.002",
            "origin-msg-001"
        );
        OutboxRecord task = outboxService.enqueueToA(confirmation, 1);

        Map<String, Object> page = downlinkService.page(
            0,
            20,
            "PENDING",
            "CONFIRMATION",
            "CIM.001",
            PARTICIPANT_A,
            task.getBusinessDate(),
            "",
            null,
            null
        );

        DownlinkTaskRecord item =
            (DownlinkTaskRecord) ((List<?>) page.get("items")).get(0);
        assertThat(item.getOriginalMessageId()).isEqualTo("origin-msg-001");
        assertThat(item.getOriginalMessageCode())
            .as("按原报文标识解析原报文编号")
            .isEqualTo("NES.001.001");
    }

    @Test
    void filtersTasksByPackageNoAndSubrange() {
        outboxService.enqueueToA(insertMessage("downlink-subrange"), 1);

        Map<String, Object> byPackage = downlinkService.page(
            0,
            20,
            "",
            "",
            "",
            "",
            null,
            "120261117",
            null,
            null
        );
        assertThat(byPackage.get("total")).as("按票据包号片段过滤").isEqualTo(1L);

        Map<String, Object> unfiltered = downlinkService.page(
            0,
            20,
            "",
            "",
            "",
            "",
            null,
            "",
            null,
            null
        );
        assertThat(unfiltered.get("total")).as("无筛选默认分页应返回全量总数而非 0").isEqualTo(1L);
        assertThat((List<?>) unfiltered.get("items")).hasSize(1);

        Map<String, Object> bySubrange = downlinkService.page(
            0,
            20,
            "",
            "",
            "",
            "",
            null,
            "",
            1L,
            100000L
        );
        assertThat(bySubrange.get("total")).as("按子票区间范围过滤").isEqualTo(1L);

        Map<String, Object> outside = downlinkService.page(
            0,
            20,
            "",
            "",
            "",
            "",
            null,
            "",
            2L,
            null
        );
        assertThat(outside.get("total")).as("区间起点超出后不返回").isEqualTo(0L);
    }

    @Test
    void filtersByErrorKeywordCaseInsensitiveMessageCodeAndScopedBulkResend() {
        MessageRecord firstMsg = insertMessage("downlink-scope-1", "CIM.001.002", null);
        OutboxRecord firstTask = outboxService.enqueueToA(firstMsg, 1);
        outboxMapper.markFailed(
            firstTask.getId(),
            "HTTP_404",
            "回调路径 /downlink 未找到",
            LocalDateTime.now()
        );

        MessageRecord secondMsg = insertMessage("downlink-scope-2", "CIM.003.002", null);
        OutboxRecord secondTask = outboxService.enqueueToA(secondMsg, 1);
        outboxMapper.markFailed(
            secondTask.getId(),
            "HTTP_503",
            "下游服务暂时不可用",
            LocalDateTime.now()
        );

        Map<String, Object> page = downlinkService.page(
            0,
            20,
            "",
            "",
            "cim.001",
            "100000",
            null,
            "",
            null,
            null,
            "未找到"
        );
        assertThat(page.get("total")).isEqualTo(1L);
        @SuppressWarnings("unchecked")
        Map<String, Long> filteredCounts =
            (Map<String, Long>) page.get("filteredStatusCounts");
        assertThat(filteredCounts.get("FAILED")).isEqualTo(1L);
        assertThat(filteredCounts.get("TOTAL")).isEqualTo(1L);
        assertThat((List<?>) page.get("targets")).isNotEmpty();

        Map<String, Object> resent = downlinkService.resendAllFailed(
            "仅重发 404 失败任务",
            50,
            "",
            "cim.001",
            "",
            null,
            "",
            null,
            null,
            "HTTP_404"
        );
        assertThat(((Number) resent.get("resent")).intValue()).isEqualTo(1);
        assertThat(downlinkMapper.findTaskById(firstTask.getId()).getSendStatus())
            .isEqualTo("PENDING");
        assertThat(downlinkMapper.findTaskById(secondTask.getId()).getSendStatus())
            .isEqualTo("FAILED");
    }

    @Test
    void detailReturnsSiblingPlanTasksAndAttemptsInDescendingOrder() {
        MessageRecord firstMessage = insertMessage("downlink-chain-1");
        OutboxRecord first = outboxService.enqueueToA(firstMessage, 1);
        MessageRecord secondMessage = insertMessage("downlink-chain-2");
        updateConversation(secondMessage, firstMessage);
        OutboxRecord second = outboxService.enqueueToA(secondMessage, 2);

        LocalDateTime startedAt = LocalDateTime.now();
        for (int attemptNo = 1; attemptNo <= 2; attemptNo++) {
            DeliveryAttemptRecord attempt = new DeliveryAttemptRecord();
            attempt.setOutboxId(first.getId());
            attempt.setAttemptNo(attemptNo);
            attempt.setStartedAt(startedAt.plusSeconds(attemptNo));
            attempt.setFinishedAt(startedAt.plusSeconds(attemptNo + 1));
            attempt.setResultStatus("FAILED");
            attempt.setHttpStatus(500 + attemptNo);
            attempt.setErrorCode("HTTP_" + (500 + attemptNo));
            attempt.setErrorMessage("attempt-" + attemptNo);
            attempt.setDurationMs(10L * attemptNo);
            outboxMapper.insertDeliveryAttempt(attempt);
        }

        Map<String, Object> detail = downlinkService.detail(first.getId());
        @SuppressWarnings("unchecked")
        List<DownlinkTaskRecord> planTasks =
            (List<DownlinkTaskRecord>) detail.get("planTasks");
        assertThat(planTasks)
            .extracting(DownlinkTaskRecord::getId)
            .containsExactly(first.getId(), second.getId());

        @SuppressWarnings("unchecked")
        List<DeliveryAttemptRecord> attempts =
            (List<DeliveryAttemptRecord>) detail.get("attempts");
        assertThat(attempts)
            .extracting(DeliveryAttemptRecord::getAttemptNo)
            .containsExactly(2, 1);
    }

    /**
     * 创建测试下行消息。
     *
     * <p>实现要点：只填充 `sim_message` 必填字段和下行分类字段，唯一关联标识由测试消息标识派生。
     *
     * @param messageId 测试 XML 消息标识。
     *
     * @return 已持久化并回填主键的报文记录。
     */
    private MessageRecord insertMessage(String messageId) {
        return insertMessage(messageId, "CIM.001.002", null);
    }

    /**
     * 创建带报文编号和原报文关联的测试下行消息。
     *
     * <p>实现要点：在通用测试消息基础上覆盖报文编号和 `original_message_id`，用于验证下行列表
     * 按原报文标识解析原报文编号。
     *
     * @param messageId 测试 XML 消息标识。
     * @param messageCode 报文编号，例如 `NES.001.001` 或 `CIM.001.002`。
     * @param originalMessageId 原报文消息标识，可为空。
     *
     * @return 已持久化并回填主键的报文记录。
     */
    private MessageRecord insertMessage(
        String messageId,
        String messageCode,
        String originalMessageId
    ) {
        LocalDateTime now = LocalDateTime.now();
        MessageRecord message = new MessageRecord();
        message.setMessageCode(messageCode);
        message.setMessageVersion("002");
        message.setDirection("D");
        message.setLogicalDirection("EX_TO_A");
        message.setMessageId(messageId);
        message.setOriginalMessageId(originalMessageId);
        message.setBusinessPackageNo("510000000000120261117000000001");
        message.setBusinessSubrange("000000000001,000000100000");
        message.setMessageCreatedAt(now);
        message.setCorrelationId("correlation-" + messageId);
        message.setSenderParticipantCode("000000000");
        message.setReceiverParticipantCode(PARTICIPANT_A);
        message.setMessageOrigin("EXCHANGE");
        message.setProcessingStatus("GENERATED");
        message.setVersionNo(0L);
        message.setCreatedAt(now);
        message.setUpdatedAt(now);
        messageMapper.insert(message);
        return message;
    }

    /**
     * 把第二条测试消息关联到首条业务根和业务案例。
     *
     * <p>实现要点：使用消息关联更新补齐根消息、业务案例和关联标识，使两次 Outbox 入队复用同一下行计划。
     *
     * @param message 待关联的第二条测试消息。
     * @param rootMessage 已持久化的根消息。
     */
    private void updateConversation(MessageRecord message, MessageRecord rootMessage) {
        messageMapper.associateConversation(
            message.getId(),
            rootMessage.getCorrelationId(),
            rootMessage.getId(),
            null
        );
        message.setCorrelationId(rootMessage.getCorrelationId());
        message.setRootMessageId(rootMessage.getId());
    }
}
