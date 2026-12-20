package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.DayEndBatchService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.PaymentClearingService;
import com.finance.billsim.service.PaymentSampleService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.ScenarioService;
import com.finance.billsim.web.PaymentAdminController;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-payment;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class PaymentFlowIntegrationTest {
    private static final String PACKAGE_1 = "500000000000000000000000000001";
    private static final String PACKAGE_2 = "500000000000000000000000000002";
    private static final String PACKAGE_3 = "500000000000000000000000000003";

    @Autowired
    private PaymentSampleService sampleService;

    @Autowired
    private PaymentMapper paymentMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private ScenarioService scenarioService;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private RecourseMapper recourseMapper;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private DayEndBatchService dayEndBatchService;

    @Autowired
    private BusinessDateService businessDateService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PaymentAdminController paymentAdminController;

    @Test
    void rejectsUnansweredPromptPaymentAtDayEnd() {
        responsePolicyService.setAutoRespond(false);
        try {
            LocalDate businessDate = businessDateService.currentDate();
            InboundResult application = sampleService.promptPayment(
                PACKAGE_1,
                false,
                PaymentClearingService.SUCCEEDED
            );
            assertThat(application.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            PaymentRecord pending = paymentMapper.findPaymentByApplication(
                application.getMessageInstanceId()
            );
            assertThat(pending.getPaymentStatus()).isEqualTo("APPLIED");

            // 申请时间晚于当前业务日时不得拒付：票交所只处理“申请发起当日日终”仍未应答的申请。
            java.sql.Timestamp futureApplicationTime =
                java.sql.Timestamp.valueOf(businessDate.plusDays(1).atTime(10, 0));
            jdbcTemplate.update(
                "UPDATE sim_business_case SET created_at = ? WHERE id = ?",
                futureApplicationTime,
                pending.getBusinessCaseId()
            );
            jdbcTemplate.update(
                "UPDATE sim_payment SET created_at = ?, settlement_date = ? WHERE id = ?",
                futureApplicationTime,
                java.sql.Date.valueOf(businessDate.plusDays(1)),
                pending.getId()
            );
            dayEndBatchService.trigger(
                businessDate,
                Collections.singletonList("PROMPT_PAYMENT_AUTO_REJECT"),
                "验证申请日晚于业务日的日终不拒付"
            );
            assertThat(paymentMapper.findPaymentById(pending.getId()).getPaymentStatus())
                .isEqualTo("APPLIED");

            // 将申请时间调整到当前业务日，验证通知 Dt 使用日终业务日期而不是运行日。
            java.sql.Timestamp applicationTime =
                java.sql.Timestamp.valueOf(businessDate.atTime(10, 0));
            jdbcTemplate.update(
                "UPDATE sim_business_case SET created_at = ? WHERE id = ?",
                applicationTime,
                pending.getBusinessCaseId()
            );
            jdbcTemplate.update(
                "UPDATE sim_payment SET created_at = ?, settlement_date = ? WHERE id = ?",
                applicationTime,
                java.sql.Date.valueOf(businessDate),
                pending.getId()
            );
            jdbcTemplate.update(
                "UPDATE sim_message SET message_created_at = ?, created_at = ? WHERE id = ?",
                applicationTime,
                applicationTime,
                application.getMessageInstanceId()
            );

            dayEndBatchService.trigger(
                businessDate,
                Collections.singletonList("PROMPT_PAYMENT_AUTO_REJECT"),
                "验证日终未应答自动拒付"
            );

            PaymentRecord rejected = paymentMapper.findPaymentById(pending.getId());
            assertThat(rejected.getPaymentStatus()).isEqualTo("REJECTED");
            assertThat(rejected.getFailureCode()).isEqualTo("CP07");
            assertThat(rejected.getFailureReason()).contains("自动拒付");
            assertThat(businessMapper.findBusinessCaseById(pending.getBusinessCaseId())
                .getBusinessStatus()).isEqualTo("REJECTED");
            BillRecord bill = businessMapper.findBillById(pending.getBillId());
            assertThat(bill.getBillStatus()).isNotEqualTo("处理中");
            MessageRecord applicationMessage =
                messageMapper.findById(application.getMessageInstanceId());
            assertThat(applicationMessage.getProcessingStatus()).isEqualTo("REJECTED");

            List<MessageRecord> notices = messageMapper.findByBusinessPackageNo(
                pending.getPackageNo()
            );
            List<MessageRecord> nt05Notices = notices.stream()
                .filter(message -> "CIM.018.001".equals(message.getMessageCode()))
                .filter(message -> "NT05".equals(message.getBusinessSubtype()))
                .collect(java.util.stream.Collectors.toList());
            assertThat(nt05Notices).hasSize(2);
            assertThat(nt05Notices)
                .extracting(MessageRecord::getReceiverChannelCode)
                .containsExactlyInAnyOrder(
                    pending.getReceiverChannelCode(),
                    pending.getPayerChannelCode()
                );
            String noticeXml = messageMapper.findPayload(nt05Notices.get(0).getId())
                .getRawXml();
            assertThat(noticeXml)
                .contains("<NtType>NT05</NtType>")
                .contains("<SgnUpMk>SU01</SgnUpMk>")
                .contains("<SgnUpCode>CP07</SgnUpCode>")
                .contains("<Dt>" + businessDate + "</Dt>")
                .contains("<OrgnlMsgId><Id>" + applicationMessage.getMessageId() + "</Id>");
        } finally {
            responsePolicyService.setAutoRespond(true);
            jdbcTemplate.update("UPDATE sim_business_date SET system_status = 'SS00'");
            businessDateService.refresh();
        }
    }

    @Test
    void completesEarlyPromptPaymentWithClearingResult() {
        InboundResult result = sampleService.promptPayment(
            PACKAGE_1,
            false,
            PaymentClearingService.SUCCEEDED
        );

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(bill.getBillStatus()).isEqualTo("已结清");
        assertThat(bill.getCirculationFlag()).isEqualTo("已结束");
        assertThat(bill.getSettledFlag()).isEqualTo(1);
        PaymentRecord payment = paymentMapper.findPaymentByApplication(
            result.getMessageInstanceId()
        );
        assertThat(payment.getPaymentType()).isEqualTo("PROMPT");
        assertThat(payment.getPaymentStatus()).isEqualTo("COMPLETED");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(result.getTraceId());
        assertThat(messages)
            .extracting(MessageRecord::getMessageCode)
            .contains("NES.011.001", "CIM.001.002", "CIM.003.002",
                "CIM.025.001", "CIM.004.002", "CAS.001.002");
    }

    @Test
    void queuesThenCompletesMaturedPromptPayment() {
        InboundResult result = sampleService.promptPayment(
            PACKAGE_2,
            true,
            PaymentClearingService.QUEUED
        );
        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        PaymentRecord payment = paymentMapper.findPaymentByApplication(
            result.getMessageInstanceId()
        );
        assertThat(payment.getPaymentStatus()).isEqualTo("CLEARING_QUEUED");
        ClearingRequestRecord clearing = paymentMapper.findClearingByPayment(payment.getId());
        assertThat(clearing.getClearingStatus()).isEqualTo("QUEUED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_2).getSettledFlag())
            .isEqualTo(0);
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CAS.002.002");

        PaymentClearingService.PaymentClearingResult completed =
            sampleService.completeClearing(clearing.getId(), true, false);
        assertThat(completed.getResultCode()).isEqualTo("PAYMENT_COMPLETED");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(bill.getBillStatus()).isEqualTo("已结清");
        assertThat(bill.getSettledFlag()).isEqualTo(1);
    }

    @Test
    void settlesMaturedBillThroughActivePaymentAndCrossChannelNotice() {
        InboundResult result = sampleService.activePayment(
            PACKAGE_3,
            true,
            PaymentClearingService.SUCCEEDED
        );
        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        PaymentRecord payment = paymentMapper.findPaymentByApplication(
            result.getMessageInstanceId()
        );
        assertThat(payment.getPaymentType()).isEqualTo("ACTIVE");
        assertThat(payment.getPaymentStatus()).isEqualTo("COMPLETED");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_3);
        assertThat(bill.getBillStatus()).isEqualTo("已结清");
        assertThat(bill.getSettledFlag()).isEqualTo(1);
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains(
                "NES.016.001",
                "CIM.001.002",
                "CAS.016.001",
                "CIM.018.001"
            );
    }

    @Test
    void restoresMaturedBillWhenActivePaymentClearingFails() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(false);
        InboundResult collected = sampleApprovalService.collect(accepted.getPackageNo());
        assertThat(collected.getStatus()).isEqualTo("COMPLETED");

        InboundResult result = sampleService.activePayment(
            accepted.getPackageNo(),
            true,
            PaymentClearingService.FAILED
        );
        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        PaymentRecord payment = paymentMapper.findPaymentByApplication(
            result.getMessageInstanceId()
        );
        assertThat(payment.getPaymentStatus()).isEqualTo("REJECTED");
        BillRecord bill = businessMapper.findBillByPackageNo(accepted.getPackageNo());
        assertThat(bill.getBillStatus()).isEqualTo("已到期");
        assertThat(bill.getCirculationFlag()).isEqualTo("托收在途");
        assertThat(bill.getSettledFlag()).isEqualTo(0);
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CAS.016.001")
            // 未贴现票据没有保证增信行、贴现行或贴现保证人，AR07 不应回退通知持票人。
            .doesNotContain("CIM.019.001");
    }

    @Test
    void appliesClearingFailureScenarioToAcceptedPromptPayment() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        InboundResult collected = sampleApprovalService.collect(accepted.getPackageNo());
        assertThat(collected.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        Map<String, Object> collectionTask = manualApprovalService.pending().stream()
            .filter(row -> accepted.getPackageNo().equals(rowValue(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(manualApprovalService.decide(
            Long.valueOf(String.valueOf(rowValue(collectionTask, "task_id"))),
            true,
            "同机构收票确认"
        ).getStatus()).isEqualTo("COMPLETED");
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("prompt-payment-clearing-fail");
        rule.setBusinessType("PROMPT_PAYMENT");
        rule.setAction("CLEARING_FAIL");
        rule.setCounterpartyChannelCode("200000");
        scenarioService.create(rule);
        try {
            InboundResult result = sampleService.promptPayment(
                accepted.getPackageNo(),
                false,
                PaymentClearingService.SUCCEEDED
            );
            assertThat(result.getStatus()).isEqualTo("COMPLETED");
            PaymentRecord payment = paymentMapper.findPaymentByApplication(
                result.getMessageInstanceId()
            );
            assertThat(payment.getPaymentStatus()).isEqualTo("REJECTED");
            BillRecord bill = businessMapper.findBillByPackageNo(accepted.getPackageNo());
            assertThat(bill.getBillStatus()).isEqualTo("已收票");
            assertThat(bill.getCirculationFlag()).isEqualTo("可流通");
            assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
                .extracting(MessageRecord::getMessageCode)
                .contains("CAS.001.002");
        } finally {
            scenarioService.setEnabled(rule.getId(), false);
        }
    }

    @Test
    void rejectsActivePaymentBeforeMaturity() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(false);
        assertThat(sampleApprovalService.collect(accepted.getPackageNo()).getStatus())
            .isEqualTo("COMPLETED");

        InboundResult result = sampleService.activePayment(
            accepted.getPackageNo(),
            false,
            PaymentClearingService.SUCCEEDED
        );
        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("ACTIVE_PAYMENT_NOT_DUE");
        assertThat(businessMapper.findBillByPackageNo(accepted.getPackageNo()).getSettledFlag())
            .isEqualTo(0);
    }

    @Test
    void completesManualPromptPaymentResponseAndClearing() {
        BillRecord bill = createParticipantAHeldBill();
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("prompt-payment-manual-response");
        rule.setBusinessType("PROMPT_PAYMENT");
        rule.setAction("MANUAL");
        rule.setCounterpartyChannelCode("200000");
        scenarioService.create(rule);
        try {
            InboundResult application = sampleService.promptPayment(
                bill.getPackageNo(),
                false,
                PaymentClearingService.SUCCEEDED
            );
            assertThat(application.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            Map<String, Object> paymentTask = manualApprovalService.pending().stream()
                .filter(row -> bill.getPackageNo().equals(rowValue(row, "package_no")))
                .findFirst()
                .orElseThrow(AssertionError::new);
            InboundResult decision = manualApprovalService.decide(
                Long.valueOf(String.valueOf(rowValue(paymentTask, "task_id"))),
                true,
                "人工同意付款"
            );
            assertThat(decision.getStatus()).isEqualTo("COMPLETED");
            BillRecord settled = businessMapper.findBillByPackageNo(bill.getPackageNo());
            assertThat(settled.getBillStatus()).isEqualTo("已结清");
            assertThat(settled.getSettledFlag()).isEqualTo(1);
            assertThat(messageMapper.findByCorrelationId(deciderTrace(decision)))
                .extracting(MessageRecord::getMessageCode)
                .contains("CIM.004.002", "CAS.001.002");
        } finally {
            scenarioService.setEnabled(rule.getId(), false);
        }
    }

    @Test
    void refusalAutomaticallyStartsBc14Recourse() {
        BillRecord bill = createParticipantAHeldBill();
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("prompt-payment-auto-reject-" + bill.getId());
        rule.setBusinessType("PROMPT_PAYMENT");
        rule.setAction("AUTO_REJECT");
        rule.setCounterpartyChannelCode("200000");
        scenarioService.create(rule);
        try {
            InboundResult result = sampleService.promptPayment(
                bill.getPackageNo(),
                false,
                PaymentClearingService.SUCCEEDED
            );

            assertThat(result.getStatus()).isEqualTo("COMPLETED");
            assertThat(result.getResultMessage()).containsIgnoringCase("recourse");
            assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
                .extracting(MessageRecord::getMessageCode)
                .contains("NES.012.001");
            RecourseRecord recourse = recourseMapper.findRecentRecourses(20)
                .stream()
                .filter(item -> bill.getPackageNo().equals(item.getPackageNo()))
                .findFirst()
                .orElseThrow(AssertionError::new);
            assertThat(recourse.getRecourseType()).isEqualTo("BC14");
            assertThat(recourse.getRecourseStatus()).isEqualTo("NOTIFIED");
        } finally {
            scenarioService.setEnabled(rule.getId(), false);
        }
    }

    @Test
    void adminCompleteQueuedDefaultsToCas001ForPromptPaymentWithoutSourceMessage() {
        BillRecord bill = createParticipantAHeldBill();
        InboundResult queued = sampleService.promptPayment(
            bill.getPackageNo(),
            false,
            PaymentClearingService.QUEUED
        );
        assertThat(queued.getStatus()).isEqualTo("COMPLETED");
        PaymentRecord payment = paymentMapper.findPaymentByApplication(
            queued.getMessageInstanceId()
        );
        Long clearingId = payment.getClearingRequestId();
        // 模拟无原申请报文（如到期自动提示付款或种子数据）且缺少信用代码的排队记录。
        jdbcTemplate.update(
            "UPDATE sim_payment SET application_message_instance_id = NULL, "
                + "payer_soc_code = NULL, receiver_soc_code = NULL WHERE id = ?",
            payment.getId()
        );

        Map<String, Object> response = paymentAdminController.completeQueuedClearing(
            clearingId,
            Collections.<String, Object>singletonMap("success", Boolean.TRUE)
        );
        assertThat(response.get("resultCode")).isEqualTo("PAYMENT_COMPLETED");
        assertThat(response.get("noticeMessageCode")).isEqualTo("CAS.001.002");
        assertThat(businessMapper.findBillByPackageNo(bill.getPackageNo()).getBillStatus())
            .isEqualTo("已结清");
    }

    @Test
    void crossChannelCompleteQueuedSkipsNt10WhenSourceMessageIsMissing() {
        BillRecord bill = createParticipantAHeldBill();
        InboundResult queued = sampleService.promptPayment(
            bill.getPackageNo(),
            false,
            PaymentClearingService.QUEUED
        );
        PaymentRecord payment = paymentMapper.findPaymentByApplication(
            queued.getMessageInstanceId()
        );
        Long clearingId = payment.getClearingRequestId();
        jdbcTemplate.update(
            "UPDATE sim_payment SET application_message_instance_id = NULL, "
                + "payer_soc_code = NULL, receiver_soc_code = NULL WHERE id = ?",
            payment.getId()
        );
        jdbcTemplate.update(
            "UPDATE sim_business_case SET root_message_instance_id = NULL WHERE id = ?",
            payment.getBusinessCaseId()
        );

        Map<String, Object> body = new java.util.LinkedHashMap<String, Object>();
        body.put("success", Boolean.TRUE);
        body.put("crossChannel", Boolean.TRUE);
        Map<String, Object> response = paymentAdminController.completeQueuedClearing(
            clearingId,
            body
        );
        assertThat(response.get("resultCode")).isEqualTo("PAYMENT_COMPLETED");
        assertThat(response.get("noticeMessageCode")).isEqualTo("CAS.016.001");
        assertThat(businessMapper.findBillByPackageNo(bill.getPackageNo()).getBillStatus())
            .isEqualTo("已结清");
    }

    private BillRecord createParticipantAHeldBill() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        InboundResult collected = sampleApprovalService.collect(accepted.getPackageNo());
        assertThat(collected.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        Map<String, Object> task = manualApprovalService.pending().stream()
            .filter(row -> accepted.getPackageNo().equals(rowValue(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        manualApprovalService.decide(
            Long.valueOf(String.valueOf(rowValue(task, "task_id"))),
            true,
            "同机构收票确认"
        );
        return businessMapper.findBillByPackageNo(accepted.getPackageNo());
    }

    private String deciderTrace(InboundResult result) {
        MessageRecord message = messageMapper.findById(result.getMessageInstanceId());
        return message.getCorrelationId();
    }

    private Object rowValue(Map<String, Object> row, String key) {
        return row.get(key) == null ? row.get(key.toUpperCase()) : row.get(key);
    }
}
