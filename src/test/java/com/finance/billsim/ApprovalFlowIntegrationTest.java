package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.CreditEnhancementRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.ScenarioService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-approval;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class ApprovalFlowIntegrationTest {
    private static final String PACKAGE_1 =
        "500000000000000000000000000001";
    private static final String PACKAGE_2 =
        "500000000000000000000000000002";
    private static final String PARTICIPANT_A = "100000001";
    private static final String PARTICIPANT_B = "200000001";
    private static final String CHANNEL_A = "100000";
    private static final String CHANNEL_B = "200000";

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private ApprovalMapper approvalMapper;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private ScenarioService scenarioService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private SimulationMapper simulationMapper;

    @Test
    void completesCollectionAndTransfersBillToPayee() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(false);

        InboundResult result = sampleApprovalService.collect(accepted.getPackageNo());

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("accepted");
        assertSevenMessageApprovalFlow(result.getTraceId());
        List<MessageRecord> messages = messageMapper.findByCorrelationId(result.getTraceId());
        // CIM.004 通用业务应答按 SgnUpMk 在报文号后展示签收/拒签，签收对应 SU00。
        assertThat(messages)
            .filteredOn(message -> "CIM.004.002".equals(message.getMessageCode()))
            .extracting(MessageRecord::getBusinessSubtype)
            .contains("SU00");
        BillRecord collected = businessMapper.findBillById(accepted.getId());
        assertThat(collected.getBillStatus()).isEqualTo("已收票");
        assertThat(collected.getCirculationFlag()).isEqualTo("可流通");
        assertThat(collected.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        assertThat(collected.getCurrentHolderParticipantIdentifier()).isEqualTo("B-CORP");
    }

    @Test
    void appliesDefaultRejectPolicyToCollectionCim004() {
        responsePolicyService.setAutoAccept("COLLECTION", false);
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(false);

        InboundResult result = sampleApprovalService.collect(accepted.getPackageNo());

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("rejected by virtual payee");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(result.getTraceId());
        MessageRecord finalResponse = messages.stream()
            .filter(message -> "CIM.004.002".equals(message.getMessageCode()))
            .filter(message -> "EX_TO_A".equals(message.getLogicalDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(finalResponse.getOriginalMessageCode()).isEqualTo("NES.003.001");
        assertThat(finalResponse.getBusinessSubtype()).isEqualTo("SU01");
        assertThat(messageMapper.findPayload(finalResponse.getId()).getRawXml())
            .contains("<SgnUpMk>SU01</SgnUpMk>")
            .contains("模拟收款人拒绝收票");
        assertThat(businessMapper.findBillById(accepted.getId()).getBillStatus())
            .isEqualTo("已承兑");
    }

    @Test
    void routesSameParticipantCollectionBackWithoutVirtualSignature() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);

        InboundResult result = sampleApprovalService.collect(accepted.getPackageNo());

        assertThat(result.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(result.getResultMessage()).contains("same participant");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(result.getTraceId());
        assertThat(messages).hasSize(4);
        assertThat(messages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(
                "NES.003.001",
                "CIM.001.002",
                "CIM.003.002",
                "CIM.025.001"
            );
        BillRecord pending = businessMapper.findBillById(accepted.getId());
        assertThat(pending.getCirculationFlag()).isEqualTo("处理中");
        assertThat(pending.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
    }

    @Test
    void completesSameParticipantCollectionThroughManualCim004() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        InboundResult application = sampleApprovalService.collect(accepted.getPackageNo());

        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> accepted.getPackageNo().equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(value(pending, "task_id")));

        InboundResult decision = manualApprovalService.decide(
            taskId,
            true,
            "同机构人工签收"
        );

        assertThat(decision.getStatus()).isEqualTo("COMPLETED");
        assertThat(decision.getResultMessage()).contains("manual approval accepted");
        assertThat(messageMapper.findByCorrelationId(application.getTraceId())).hasSize(7);
        MessageRecord manualResponse = messageMapper.findByCorrelationId(application.getTraceId())
            .stream()
            .filter(message -> "CIM.004.002".equals(message.getMessageCode()))
            .filter(message -> "U".equals(message.getDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(manualResponse.getBusinessPackageNo()).isEqualTo(accepted.getPackageNo());
        assertThat(manualResponse.getBusinessSubrange())
            .isEqualTo(subrange(accepted));
        BillRecord collected = businessMapper.findBillById(accepted.getId());
        assertThat(collected.getBillStatus()).isEqualTo("已收票");
        assertThat(collected.getCirculationFlag()).isEqualTo("可流通");
        assertThat(manualApprovalService.pending())
            .noneMatch(row -> accepted.getPackageNo().equals(value(row, "package_no")));
    }

    @Test
    void rejectsSameParticipantGuaranteeThroughManualCim004() {
        InboundResult application = sampleApprovalService.guarantee(PACKAGE_2, true);
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> PACKAGE_2.equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(value(pending, "task_id")));

        InboundResult decision = manualApprovalService.decide(
            taskId,
            false,
            "人工拒绝保证"
        );

        assertThat(decision.getStatus()).isEqualTo("REJECTED");
        BillRecord restored = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(restored.getCirculationFlag()).isEqualTo("可流通");
        assertThat(approvalMapper.findActiveGuarantee(
            PACKAGE_2,
            "000000000001,000000000100",
            PARTICIPANT_A
        )).isNull();
    }

    @Test
    void cancelsPendingSameParticipantBusinessAndRestoresBill() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        InboundResult application = sampleApprovalService.collect(accepted.getPackageNo());
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> accepted.getPackageNo().equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(value(pending, "task_id")));

        InboundResult cancellation = manualApprovalService.cancel(taskId, "测试撤销");

        assertThat(cancellation.getStatus()).isEqualTo("CANCELED");
        assertThat(cancellation.getResultMessage()).contains("CANCELED");
        BillRecord restored = businessMapper.findBillById(accepted.getId());
        assertThat(restored.getBillStatus()).isEqualTo("已承兑");
        assertThat(restored.getCirculationFlag()).isEqualTo("待收票");
        List<MessageRecord> conversation =
            messageMapper.findByCorrelationId(application.getTraceId());
        assertThat(conversation).hasSize(7);
        assertThat(conversation)
            .filteredOn(message -> "CIM.002.002".equals(message.getMessageCode())
                && "D".equals(message.getDirection()))
            .hasSize(1);
    }

    @Test
    void holdsCollectionForManualCancellationWhenAutoRespondDisabled() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(false);
        responsePolicyService.setAutoRespond(false);

        InboundResult application = sampleApprovalService.collect(accepted.getPackageNo());

        assertThat(application.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(application.getResultMessage()).contains("MANUAL");
        BillRecord pendingBill = businessMapper.findBillById(accepted.getId());
        assertThat(pendingBill.getCirculationFlag()).isEqualTo("处理中");

        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> accepted.getPackageNo().equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(value(pending, "task_action")).isEqualTo("MANUAL");
        assertThat(value(pending, "task_action_status")).isEqualTo("PENDING");
        Long taskId = Long.valueOf(String.valueOf(value(pending, "task_id")));

        // 模拟票据系统在待签收期间发送 CIM.002 撤销申请。
        InboundResult cancellation = manualApprovalService.cancel(
            taskId,
            "自动应答关闭后由票据系统撤销提示收票"
        );

        assertThat(cancellation.getStatus()).isEqualTo("CANCELED");
        assertThat(manualApprovalService.pending())
            .noneMatch(row -> accepted.getPackageNo().equals(value(row, "package_no")));
        BillRecord restored = businessMapper.findBillById(accepted.getId());
        assertThat(restored.getBillStatus()).isEqualTo("已承兑");
        assertThat(restored.getCirculationFlag()).isEqualTo("待收票");
    }

    @Test
    void rejectsCollectionWhenBillIsNotAccepted() {
        InboundResult result = sampleApprovalService.collect(PACKAGE_1);

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(result.getTraceId());
        assertThat(messages).hasSize(2);
        assertThat(messages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("NES.003.001", "CIM.001.002");
    }

    @Test
    void notifiesDrawerAfterAcceptanceGuaranteeAccepted() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(false);
        assertThat(accepted.getBillStatus()).isEqualTo("已承兑");
        assertThat(accepted.getCirculationFlag()).isEqualTo("待收票");

        InboundResult result = sampleApprovalService.acceptanceGuarantee(
            accepted.getPackageNo()
        );

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("accepted by virtual guarantor");
        MessageRecord notice = messageMapper.findByBusinessPackageNo(accepted.getPackageNo())
            .stream()
            .filter(message -> "CIM.019.001".equals(message.getMessageCode()))
            .filter(message -> "AR05".equals(message.getBusinessSubtype()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(notice.getReceiverChannelCode()).isEqualTo("100000");
        assertThat(messageMapper.findPayload(notice.getId()).getRawXml())
            .contains("<Rsn>AR05</Rsn>")
            .contains("<AppBrId>100596</AppBrId>")
            .contains("<Note2>保证人同意承兑保证</Note2>");
        BillRecord guaranteed = businessMapper.findBillById(accepted.getId());
        assertThat(guaranteed.getBillStatus()).isEqualTo("已承兑");
        assertThat(guaranteed.getCirculationFlag()).isEqualTo("待收票");
    }

    @Test
    void completesGuaranteeAndRestoresBillState() {
        InboundResult result = sampleApprovalService.guarantee(PACKAGE_1, false);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertSevenMessageApprovalFlow(result.getTraceId());
        BillRecord guaranteed = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(guaranteed.getBillStatus()).isEqualTo("已收票");
        assertThat(guaranteed.getCirculationFlag()).isEqualTo("可流通");
        assertThat(approvalMapper.findActiveGuarantee(
            PACKAGE_1,
            "000000000001,000000000100",
            "200000001"
        )).isNotNull();
    }

    @Test
    void appliesAutomaticRejectionScenarioRule() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("guarantee-reject");
        rule.setBusinessType("GUARANTEE");
        rule.setMessageCode("NES.004.001");
        rule.setAction("AUTO_REJECT");
        rule.setDelaySeconds(0);
        scenarioService.create(rule);

        InboundResult result = sampleApprovalService.guarantee(PACKAGE_1, false);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("rejected");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1).getCirculationFlag())
            .isEqualTo("可流通");
        assertThat(scenarioService.list())
            .filteredOn(item -> "guarantee-reject".equals(item.getRuleName()))
            .extracting(ScenarioRuleRecord::getHitCount)
            .containsExactly(1);
    }

    @Test
    void leavesNoResponseScenarioInWaitingState() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("guarantee-no-response");
        rule.setBusinessType("GUARANTEE");
        rule.setAction("NO_RESPONSE");
        scenarioService.create(rule);

        InboundResult result = sampleApprovalService.guarantee(PACKAGE_2, false);

        assertThat(result.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(result.getResultMessage()).contains("NO_RESPONSE");
        BillRecord pending = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(pending.getCirculationFlag()).isEqualTo("处理中");
        assertThat(manualApprovalService.pending())
            .anySatisfy(row -> {
                assertThat(value(row, "package_no")).isEqualTo(PACKAGE_2);
                assertThat(value(row, "task_action_status")).isEqualTo("WAITING_RESPONSE");
            });
    }

    @Test
    void schedulesDelayedAutomaticApproval() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("guarantee-delay");
        rule.setBusinessType("GUARANTEE");
        rule.setAction("AUTO_ACCEPT");
        rule.setDelaySeconds(30);
        scenarioService.create(rule);

        InboundResult result = sampleApprovalService.guarantee(PACKAGE_2, false);

        assertThat(result.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(result.getResultMessage()).contains("AUTO_ACCEPT");
        assertThat(simulationMapper.findDueApprovalTasks(
            LocalDateTime.now().plusSeconds(31)
        )).anySatisfy(task -> {
            assertThat(task.getActionStatus()).isEqualTo("SCHEDULED");
            assertThat(task.getAction()).isEqualTo("AUTO_ACCEPT");
        });
    }

    @Test
    void routesSameParticipantGuaranteeBackAndKeepsItPending() {
        InboundResult result = sampleApprovalService.guarantee(PACKAGE_2, true);

        assertThat(result.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId())).hasSize(4);
        BillRecord pending = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(pending.getCirculationFlag()).isEqualTo("处理中");
        assertThat(approvalMapper.findActiveGuarantee(
            PACKAGE_2,
            "000000000001,000000000100",
            "100000001"
        )).isNull();
    }

    @Test
    void rejectsDuplicateMessageWithoutApplyingBusinessTwice() {
        byte[] payload = sampleApprovalService.guaranteePayload(PACKAGE_1, false);

        InboundResult first = inboundMessageService.handle(payload);
        InboundResult duplicate = inboundMessageService.handle(payload);
        assertThat(duplicate.getStatus()).isEqualTo(InboundResult.STATUS_DUPLICATE);
        assertThat(duplicate.getResultMessage()).contains("重复报文");
        assertThat(messageMapper.findByCorrelationId(first.getTraceId())).hasSize(8);
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1).getCirculationFlag())
            .isEqualTo("可流通");
    }

    @Test
    void completesPledgeAndKeepsHolderWithPledgor() {
        InboundResult result = sampleApprovalService.pledge(PACKAGE_1, false);

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertSevenMessageApprovalFlow(result.getTraceId());
        BillRecord pledged = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(pledged.getBillStatus()).isEqualTo("已收票");
        assertThat(pledged.getCirculationFlag()).isEqualTo("已质押");
        assertThat(pledged.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(approvalMapper.findActivePledgeForUpdate(PACKAGE_1)).isNotNull();
    }

    @Test
    void routesSameParticipantPledgeBackWithoutVirtualSignature() {
        InboundResult result = sampleApprovalService.pledge(PACKAGE_2, true);

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId())).hasSize(4);
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_2).getCirculationFlag())
            .isEqualTo("处理中");
        assertThat(approvalMapper.findActivePledgeForUpdate(PACKAGE_2)).isNull();
    }

    @Test
    void releasesPledgeForParticipantAAsPledgee() {
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        seedPledgedBill(bill, CHANNEL_A, "A-PLEDGEE", CHANNEL_B, "B-CORP", "已收票");

        InboundResult result = sampleApprovalService.release(
            PACKAGE_1,
            CHANNEL_A,
            "A-PLEDGEE"
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertSevenMessageApprovalFlow(result.getTraceId());
        BillRecord released = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(released.getBillStatus()).isEqualTo("已收票");
        assertThat(released.getCirculationFlag()).isEqualTo("可流通");
        assertThat(approvalMapper.findActivePledgeForUpdate(PACKAGE_1)).isNull();
    }

    @Test
    void usesCollectionInTransitAfterDuePledgeIsReleased() {
        BillRecord bill = insertBondBill(
            "500000000000000000000000000099",
            "已到期",
            LocalDate.now().minusDays(1)
        );
        seedPledgedBill(
            bill,
            CHANNEL_A,
            "A-PLEDGEE",
            CHANNEL_B,
            "B-CORP",
            "已到期"
        );

        InboundResult result = sampleApprovalService.release(
            bill.getPackageNo(),
            CHANNEL_A,
            "A-PLEDGEE"
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        BillRecord released = businessMapper.findBillById(bill.getId());
        assertThat(released.getBillStatus()).isEqualTo("已到期");
        assertThat(released.getCirculationFlag()).isEqualTo("托收在途");
    }

    @Test
    void supportsCreditEnhancementAddUpdateAndDelete() {
        InboundResult added = sampleApprovalService.creditEnhancement("BC05", "OT01");
        assertThat(added.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(added.getTraceId())).hasSize(2);
        CreditEnhancementRecord active = approvalMapper.findActiveCreditEnhancement(
            "BC05",
            PARTICIPANT_A,
            PARTICIPANT_B
        );
        assertThat(active).isNotNull();
        assertThat(active.getCreditAmount()).isEqualByComparingTo("5000000.00");

        InboundResult updated = sampleApprovalService.creditEnhancement("BC05", "OT02");
        assertThat(updated.getStatus()).isEqualTo("COMPLETED");
        CreditEnhancementRecord afterUpdate = approvalMapper.findActiveCreditEnhancement(
            "BC05",
            PARTICIPANT_A,
            PARTICIPANT_B
        );
        assertThat(afterUpdate.getVersionNo()).isEqualTo(1L);

        InboundResult deleted = sampleApprovalService.creditEnhancement("BC05", "OT03");
        assertThat(deleted.getStatus()).isEqualTo("COMPLETED");
        assertThat(approvalMapper.findActiveCreditEnhancement(
            "BC05",
            PARTICIPANT_A,
            PARTICIPANT_B
        )).isNull();
    }

    @Test
    void rejectsCreditEnhancementUpdateWithoutActiveRecord() {
        InboundResult result = sampleApprovalService.creditEnhancement("BC06", "OT02");

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId())).hasSize(2);
    }

    private void assertSevenMessageApprovalFlow(String correlationId) {
        List<MessageRecord> messages = messageMapper.findByCorrelationId(correlationId);
        assertThat(messages).hasSize(7);
        assertThat(messages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(
                messages.get(0).getMessageCode(),
                "CIM.001.002",
                "CIM.003.002",
                "CIM.025.001",
                "CIM.004.002",
                "CIM.001.002",
                "CIM.004.002"
            );
    }

    private void seedPledgedBill(
        BillRecord bill,
        String pledgeeChannel,
        String pledgeeIdentifier,
        String pledgorChannel,
        String pledgorIdentifier,
        String originalBillStatus
    ) {
        int updated = businessMapper.updateBillState(
            bill.getId(),
            originalBillStatus,
            "已质押",
            bill.getTransferabilityMark(),
            PARTICIPANT_B,
            pledgorIdentifier,
            pledgorChannel,
            bill.getVersionNo()
        );
        assertThat(updated).isEqualTo(1);
        PledgeRecord pledge = new PledgeRecord();
        pledge.setBusinessCaseId(900000L + bill.getId());
        pledge.setApplicationMessageInstanceId(800000L + bill.getId());
        pledge.setBillId(bill.getId());
        pledge.setPackageNo(bill.getPackageNo());
        pledge.setSubrange("000000000001,000000000100");
        pledge.setPledgeAmount(
            bill.getStandardAmount().multiply(BigDecimal.valueOf(100))
        );
        pledge.setStandardAmount(bill.getStandardAmount());
        pledge.setReleasedAmount(BigDecimal.ZERO);
        pledge.setPledgorChannelCode(pledgorChannel);
        pledge.setPledgorParticipantCode(PARTICIPANT_B);
        pledge.setPledgorParticipantIdentifier(pledgorIdentifier);
        pledge.setPledgeeChannelCode(pledgeeChannel);
        pledge.setPledgeeParticipantCode(PARTICIPANT_A);
        pledge.setPledgeeParticipantIdentifier(pledgeeIdentifier);
        pledge.setOriginalBillStatus(originalBillStatus);
        pledge.setOriginalCirculationFlag("可流通");
        pledge.setApplicationStatus("ACTIVE");
        approvalMapper.insertPledge(pledge);
    }

    private BillRecord insertBondBill(
        String packageNo,
        String billStatus,
        LocalDate dueDate
    ) {
        BillRecord bill = new BillRecord();
        bill.setPackageNo(packageNo);
        bill.setOriginalPackageNo(packageNo);
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(100L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS01");
        bill.setFaceAmount(new BigDecimal("100000.00"));
        bill.setStandardAmount(new BigDecimal("1000.00"));
        bill.setIssueDate(dueDate.minusMonths(3));
        bill.setDueDate(dueDate);
        bill.setBillStatus(billStatus);
        bill.setCirculationFlag("可流通");
        bill.setRiskStatus("RS00");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode(PARTICIPANT_B);
        bill.setCurrentHolderParticipantIdentifier("B-CORP");
        bill.setCurrentHolderChannelCode(CHANNEL_B);
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        businessMapper.insertBill(bill);
        bill.setVersionNo(0L);
        return bill;
    }

    private String subrange(BillRecord bill) {
        return String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        );
    }

    private Object value(Map<String, Object> row, String name) {
        Object value = row.get(name);
        return value != null ? value : row.get(name.toUpperCase());
    }
}
