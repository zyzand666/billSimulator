package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.CancellationRecord;
import com.finance.billsim.domain.DownlinkPlanRecord;
import com.finance.billsim.domain.DownlinkTaskRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.CancellationMapper;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.service.BillCancellationSampleService;
import com.finance.billsim.service.CancellationQueryService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.SampleLifecycleService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "simulator.default-response-auto-accept=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-cancellation;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class CancellationFlowIntegrationTest {

    @Autowired
    private SampleLifecycleService sampleLifecycleService;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private BillCancellationSampleService cancellationSampleService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private CancellationMapper cancellationMapper;

    @Autowired
    private DownlinkMapper downlinkMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private SimulationMapper simulationMapper;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private CancellationQueryService cancellationQueryService;

    @Test
    void withdrawsIssuedBillAndEntersTerminatedEndedState() {
        sampleLifecycleService.issueBankBill();
        BillRecord issued = businessMapper.findFirstBillByStatus("已出票");

        InboundResult result = cancellationSampleService.withdraw(issued.getPackageNo());

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("NES.014.001", "CIM.001.002")
            .doesNotContain("CIM.019.001");
        BillRecord withdrawn = businessMapper.findBillById(issued.getId());
        assertThat(withdrawn.getBillStatus()).isEqualTo("已终止");
        assertThat(withdrawn.getCirculationFlag()).isEqualTo("已结束");
        CancellationRecord record = latestCancellation();
        assertThat(record.getCancelType()).isEqualTo("BILL_WITHDRAW");
        assertThat(record.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(record.getOldBillStatus()).isEqualTo("已出票");
        assertThat(record.getNewBillStatus()).isEqualTo("已终止");
        assertThat(record.getMessageCode()).isEqualTo("NES.014.001");
        assertThat(record.getMessageId()).isNotBlank();
        assertThat(record.getBusinessSubrange()).isNotBlank();
        assertThat(record.getMessageReceivedAt()).isNotNull();
    }

    @Test
    void rejectsWithdrawalAfterBillEnteredCirculation() {
        sampleLifecycleService.issueBankBill();
        BillRecord issued = businessMapper.findFirstBillByStatus("已出票");
        markCirculating(issued, "EM00", "可流通");

        InboundResult result = cancellationSampleService.withdraw(issued.getPackageNo());

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(businessMapper.findBillById(issued.getId()).getBillStatus())
            .isEqualTo("已收票");
        CancellationRecord record = latestCancellation();
        assertThat(record.getStatus()).isEqualTo("REJECTED");
        assertThat(record.getReasonCode()).isEqualTo("WITHDRAW_STATUS_INVALID");
    }

    @Test
    void revokesNonTransferableMarkWithoutChangingHolder() {
        sampleLifecycleService.issueBankBill();
        BillRecord issued = businessMapper.findFirstBillByStatus("已出票");
        BillRecord circulating = markCirculating(issued, "EM01", "不可转让");

        InboundResult result =
            cancellationSampleService.revokeTransferability(circulating.getPackageNo());

        assertThat(result.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        BillRecord pendingRevoke = businessMapper.findBillById(issued.getId());
        assertThat(pendingRevoke.getTransferabilityMark()).isEqualTo("EM01");
        assertThat(pendingRevoke.getCirculationFlag()).isEqualTo("处理中");
        MessageRecord application = messageMapper.findById(result.getMessageInstanceId());
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskByBusinessCase(
            application.getBusinessCaseId()
        );
        InboundResult decision = manualApprovalService.decide(
            task.getId(),
            true,
            "同意撤销不得转让标记"
        );
        assertThat(decision.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(decision.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CIM.003.002", "CIM.025.001", "CIM.004.002");
        BillRecord revoked = businessMapper.findBillById(issued.getId());
        assertThat(revoked.getTransferabilityMark()).isEqualTo("EM00");
        assertThat(revoked.getCirculationFlag()).isEqualTo("可流通");
        assertThat(revoked.getCurrentHolderParticipantIdentifier())
            .isEqualTo(circulating.getCurrentHolderParticipantIdentifier());
        CancellationRecord record = latestCancellation();
        assertThat(record.getCancelType()).isEqualTo("TRANSFERABILITY_REVOKE");
        assertThat(record.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(record.getMessageCode()).isEqualTo("NES.015.001");
        assertThat(record.getMessageId()).isNotBlank();
        assertThat(record.getBusinessSubrange()).isNotBlank();
    }

    @Test
    void rejectsTransferabilityRevokeWhenMarkIsAbsent() {
        sampleLifecycleService.issueBankBill();
        BillRecord issued = businessMapper.findFirstBillByStatus("已出票");
        BillRecord circulating = markCirculating(issued, "EM00", "可流通");

        InboundResult result =
            cancellationSampleService.revokeTransferability(circulating.getPackageNo());

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(businessMapper.findBillById(issued.getId()).getTransferabilityMark())
            .isEqualTo("EM00");
        CancellationRecord record = latestCancellation();
        assertThat(record.getReasonCode())
            .isEqualTo("TRANSFERABILITY_MARK_NOT_RESTRICTED");
    }

    @Test
    void genericCancellationCancelsPendingDownlinkTasks() {
        sampleLifecycleService.issueBankBill();
        BillRecord issued = businessMapper.findFirstBillByStatus("已出票");
        markCirculating(issued, "EM00", "可流通");
        InboundResult guarantee =
            sampleApprovalService.guarantee(issued.getPackageNo(), true);
        Long businessCaseId = messageMapper.findById(guarantee.getMessageInstanceId())
            .getBusinessCaseId();
        ApprovalTaskRecord task =
            simulationMapper.findApprovalTaskByBusinessCase(businessCaseId);
        Long rootMessageId =
            messageMapper.findById(guarantee.getMessageInstanceId()).getRootMessageId() == null
                ? guarantee.getMessageInstanceId()
                : messageMapper.findById(guarantee.getMessageInstanceId()).getRootMessageId();
        List<DownlinkPlanRecord> plans =
            downlinkMapper.findPlansByRootMessage(rootMessageId);
        assertThat(plans).isNotEmpty();

        InboundResult cancellation = manualApprovalService.cancel(task.getId(), "测试撤销并清理待发送任务");

        MessageRecord cancelMessage = messageMapper.findById(cancellation.getMessageInstanceId());
        assertThat(cancelMessage.getBusinessPackageNo()).isEqualTo(issued.getPackageNo());
        assertThat(cancelMessage.getBusinessSubrange()).isNotNull();
        assertThat(downlinkMapper.findPlanById(plans.get(0).getId()).getPlanStatus())
            .isEqualTo("CANCELED");
        assertThat(downlinkMapper.findPlansByRootMessage(rootMessageId))
            .extracting(DownlinkPlanRecord::getPlanStatus)
            .contains("CANCELED");
        List<DownlinkTaskRecord> tasks = downlinkMapper.findPlanTasks(plans.get(0).getId());
        assertThat(tasks).anyMatch(item -> "CANCELED".equals(item.getSendStatus()));
        assertThat(tasks).allMatch(item ->
            !"PENDING".equals(item.getSendStatus())
                && !"RETRY_WAIT".equals(item.getSendStatus())
        );

        // CIM.002 通用业务撤销成功后应写入 sim_cancellation 台账，并可按类型、原因、消息 ID 查询。
        CancellationRecord record = latestCancellation();
        assertThat(record.getCancelType()).isEqualTo("CIM002");
        assertThat(record.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(record.getMessageCode()).isEqualTo("CIM.002.002");
        assertThat(record.getTargetMessageCode()).isEqualTo("NES.004.001");
        assertThat(record.getPackageNo()).isEqualTo(issued.getPackageNo());
        assertThat(record.getOldBillStatus()).isEqualTo("已收票");
        assertThat(record.getNewBillStatus()).isEqualTo("已收票");
        assertThat(record.getSenderChannelCode()).isNotBlank();

        Map<String, Object> page = cancellationQueryService.page(
            0,
            20,
            null,
            "CIM002",
            issued.getPackageNo().toLowerCase(),
            null,
            null,
            "",
            cancelMessage.getMessageId(),
            "通用业务撤销成功"
        );
        assertThat(page.get("total")).isEqualTo(1L);
        @SuppressWarnings("unchecked")
        Map<String, Long> summary = (Map<String, Long>) page.get("summary");
        assertThat(summary.get("TOTAL")).isEqualTo(1L);
        assertThat(summary.get("SUCCEEDED")).isEqualTo(1L);
    }

    @Test
    void filtersRejectedMissingBillCancellationBySubrangeFromMessage() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        MessageRecord cancelMsg = new MessageRecord();
        cancelMsg.setMessageCode("NES.014.001");
        cancelMsg.setMessageVersion("001");
        cancelMsg.setDirection("U");
        cancelMsg.setLogicalDirection("A_TO_EX");
        cancelMsg.setMessageId("100000100000001202611280000099999");
        cancelMsg.setBusinessPackageNo("599999999999920261128000099999");
        cancelMsg.setBusinessSubrange("000000000001,000000050000");
        cancelMsg.setMessageCreatedAt(now);
        cancelMsg.setCorrelationId("corr-missing-bill-cancel");
        cancelMsg.setSenderParticipantCode("100000001");
        cancelMsg.setReceiverParticipantCode("000000000");
        cancelMsg.setMessageOrigin("EXTERNAL_A");
        cancelMsg.setProcessingStatus("REJECTED");
        cancelMsg.setVersionNo(0L);
        cancelMsg.setCreatedAt(now);
        cancelMsg.setUpdatedAt(now);
        messageMapper.insert(cancelMsg);

        CancellationRecord rejected = new CancellationRecord();
        rejected.setCancelType("BILL_WITHDRAW");
        rejected.setCancelMessageInstanceId(cancelMsg.getId());
        rejected.setBillId(null);
        rejected.setPackageNo("599999999999920261128000099999");
        rejected.setBusinessDate(java.time.LocalDate.of(2026, 11, 28));
        rejected.setStatus("REJECTED");
        rejected.setReasonCode("CANCEL_BILL_NOT_FOUND");
        rejected.setReasonText("票据不存在");
        rejected.setCompletedAt(now);
        cancellationMapper.insert(rejected);

        Map<String, Object> page = cancellationQueryService.page(
            0,
            20,
            null,
            "BILL_WITHDRAW",
            "599999999999920261128000099999",
            1L,
            50000L,
            "REJECTED",
            "0000099999",
            "不存在"
        );
        assertThat(page.get("total")).isEqualTo(1L);
    }

    /**
     * 将已出票测试票据推进到已收票流通状态。
     *
     * <p>实现要点：通过票面版本号乐观锁更新状态、流通标志、转让标记和当前持票人，模拟提示收票已完成的前置数据。
     *
     * @param issued 已出票票据。
     * @param transferabilityMark 不得转让标记。
     * @param circulationFlag 流通标志。
     *
     * @return 更新后的票据快照。
     */
    private BillRecord markCirculating(
        BillRecord issued,
        String transferabilityMark,
        String circulationFlag
    ) {
        int updated = businessMapper.updateBillState(
            issued.getId(),
            "已收票",
            circulationFlag,
            transferabilityMark,
            issued.getCurrentHolderParticipantCode(),
            issued.getCurrentHolderParticipantIdentifier(),
            issued.getCurrentHolderChannelCode(),
            issued.getVersionNo()
        );
        assertThat(updated).isEqualTo(1);
        return businessMapper.findBillById(issued.getId());
    }

    /**
     * 返回最新一条撤销记录。
     *
     * <p>实现要点：按主键倒序分页读取第一条记录，确保断言命中当前测试刚产生的撤销结果。
     *
     * @return 最新撤销记录。
     */
    private CancellationRecord latestCancellation() {
        List<CancellationRecord> records =
            cancellationMapper.findPage(0, 1, null, "", "", null, null, "", "", "");
        assertThat(records).isNotEmpty();
        assertThat(cancellationMapper.findPage(0, 10, null, "", "", 1L, 100L, "", "", ""))
            .isNotNull();
        return records.get(0);
    }
}
