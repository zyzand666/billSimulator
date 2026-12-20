package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DayEndItemRecord;
import com.finance.billsim.domain.DayEndRunRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.service.BillStatusChangeService;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.DayEndBatchService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MaturityPromptPaymentService;
import com.finance.billsim.service.PaymentClearingService;
import com.finance.billsim.service.PaymentSampleService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.SampleRecourseService;
import com.finance.billsim.service.ScenarioService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * CIM.018/CIM.019 全场景通知集成测试。
 *
 * <p>覆盖 NT04/NT05/NT06/NT07/NT10/NT11 的签收标识、结算结果、清退原因和通知对象，
 * 以及 AR01/AR02/AR03/AR04/AR05/AR07/AR09/AR10 的触发、字段和接收方。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-cim-notifications;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class CimNotificationScenarioIntegrationTest {
    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private PaymentMapper paymentMapper;

    @Autowired
    private DiscountMapper discountMapper;

    @Autowired
    private ApprovalMapper approvalMapper;

    @Autowired
    private DayEndMapper dayEndMapper;

    @Autowired
    private DayEndBatchService dayEndBatchService;

    @Autowired
    private BusinessDateService businessDateService;

    @Autowired
    private PaymentSampleService paymentSampleService;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private SampleRecourseService sampleRecourseService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private ScenarioService scenarioService;

    @Autowired
    private BillStatusChangeService billStatusChangeService;

    @Autowired
    private MaturityPromptPaymentService maturityPromptPaymentService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @BeforeEach
    void resetSystemStatusToOperatingStage() {
        jdbcTemplate.update(
            "UPDATE sim_business_date SET system_status = 'SS00' WHERE id = 1"
        );
        businessDateService.refresh();
    }

    @Test
    void nt10UsesAgreeSignUpMarkAndSettlementResult() {
        BillRecord bill = receivedBill();
        InboundResult result = paymentSampleService.activePayment(
            bill.getPackageNo(),
            true,
            PaymentClearingService.SUCCEEDED
        );
        assertThat(result.getStatus()).isEqualTo("COMPLETED");

        MessageRecord notice = cim018(bill.getPackageNo(), "NT10");
        String xml = rawXml(notice);
        assertThat(xml)
            .contains("<NtType>NT10</NtType>")
            .contains("<SgnUpMk>SU00</SgnUpMk>")
            .contains("<StlRst>R20</StlRst>")
            .doesNotContain("<SgnUpCode>");
    }

    @Test
    void supersedingPendingPromptPaymentGeneratesNt05ForHolderAndAcceptor() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        responsePolicyService.setAutoRespond(false);
        try {
            InboundResult prompt = paymentSampleService.promptPayment(
                bill.getPackageNo(),
                false,
                PaymentClearingService.SUCCEEDED
            );
            assertThat(prompt.getStatus()).isEqualTo("APPLICATION_ACCEPTED");

            InboundResult active = paymentSampleService.activePayment(
                bill.getPackageNo(),
                true,
                PaymentClearingService.SUCCEEDED
            );
            assertThat(active.getStatus()).isEqualTo("COMPLETED");

            List<MessageRecord> nt05 = cim018All(bill.getPackageNo(), "NT05");
            assertThat(nt05).hasSize(2);
            assertThat(nt05)
                .extracting(MessageRecord::getReceiverChannelCode)
                .containsExactlyInAnyOrder(
                    bill.getCurrentHolderChannelCode(),
                    bill.getAcceptorChannelCode()
                );
            assertThat(rawXml(nt05.get(0)))
                .contains("<SgnUpMk>SU01</SgnUpMk>")
                .contains("<SgnUpCode>CP07</SgnUpCode>")
                .contains("<NtType>NT05</NtType>");
        } finally {
            responsePolicyService.setAutoRespond(true);
        }
    }

    @Test
    void nt11ReportsSettlementFailureWhenPayerBranchDiffersFromAccountBank() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        LocalDate businessDate = businessDateService.currentDate();
        paymentMapper.prepareMaturedBill(bill.getPackageNo(), businessDate);
        InboundResult prompt = paymentSampleService.promptPayment(
            bill.getPackageNo(),
            true,
            PaymentClearingService.QUEUED
        );
        assertThat(prompt.getStatus())
            .as(prompt.getResultMessage())
            .isEqualTo("COMPLETED");
        PaymentRecord payment = paymentMapper.findPaymentByApplication(
            prompt.getMessageInstanceId()
        );
        // 付款方业务办理机构 100596 的系统行号为 000000023129，把结算账户开户行改为
        // 000000023130，模拟“业务办理机构与结算账户开户行不一致”。
        jdbcTemplate.update(
            "UPDATE sim_payment SET payer_channel_code = ?, "
                + "payer_participant_code = ?, payer_open_branch_id = ? WHERE id = ?",
            "100596",
            "000023129",
            "000000023130",
            payment.getId()
        );
        payment = paymentMapper.findPaymentById(payment.getId());

        PaymentClearingService.PaymentClearingResult completed =
            paymentSampleService.completeClearing(
                paymentMapper.findClearingByPayment(payment.getId()).getId(),
                false,
                false
            );
        assertThat(completed.getResultCode()).isEqualTo("PAYMENT_REJECTED");

        List<MessageRecord> nt11 = cim018All(bill.getPackageNo(), "NT11");
        assertThat(nt11).hasSize(2);
        assertThat(nt11)
            .extracting(MessageRecord::getReceiverChannelCode)
            .containsExactlyInAnyOrder(
                payment.getPayerChannelCode(),
                payment.getReceiverChannelCode()
            );
        assertThat(rawXml(nt11.get(0)))
            .contains("<NtType>NT11</NtType>")
            .contains("<SgnUpMk>SU01</SgnUpMk>")
            .contains("<StlRst>R21</StlRst>")
            .doesNotContain("<SgnUpCode>");
    }

    @Test
    void pendingBusinessExpiryUsesNt06ForDueTomorrowAndNt07ForSameDay() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("cim-notification-no-guarantee-response");
        rule.setBusinessType("GUARANTEE");
        rule.setAction("NO_RESPONSE");
        scenarioService.create(rule);
        LocalDate businessDate = businessDateService.currentDate();

        BillRecord dueTomorrow = pendingGuaranteeBill();
        BillRecord sameDay = pendingGuaranteeBill();
        jdbcTemplate.update(
            "UPDATE sim_bill SET due_date = ? WHERE id = ?",
            java.sql.Date.valueOf(businessDate.plusDays(1)),
            dueTomorrow.getId()
        );
        jdbcTemplate.update(
            "UPDATE sim_bill SET due_date = ? WHERE id = ?",
            java.sql.Date.valueOf(businessDate.plusDays(30)),
            sameDay.getId()
        );

        DayEndRunRecord run = dayEndBatchService.trigger(
            businessDate,
            Collections.singletonList("PENDING_BUSINESS_EXPIRY"),
            "验证 NT06/NT07 清退通知"
        ).get(0);
        jdbcTemplate.update("UPDATE sim_business_date SET system_status = 'SS00'");
        businessDateService.refresh();
        assertThat(dayEndMapper.findItems(run.getId())).hasSize(2);

        MessageRecord nt06 = cim018(dueTomorrow.getPackageNo(), "NT06");
        MessageRecord nt07 = cim018(sameDay.getPackageNo(), "NT07");
        assertThat(rawXml(nt06))
            .contains("<ClrRsn>CR03</ClrRsn>")
            .doesNotContain("<SgnUpMk>");
        assertThat(rawXml(nt07))
            .contains("<ClrRsn>CR02</ClrRsn>")
            .doesNotContain("<SgnUpMk>");
        assertThat(cim018All(dueTomorrow.getPackageNo(), "NT06")).hasSize(2);
        assertThat(cim018All(sameDay.getPackageNo(), "NT07")).hasSize(2);
    }

    @Test
    void ar01VoidsBillAtDueDateMinusOneAndNotifiesBillParties() {
        LocalDate businessDate = businessDateService.currentDate();
        BillRecord bill = insertBill(
            "509000000000120261112000000301",
            "已承兑",
            "待收票",
            businessDate.plusDays(1)
        );

        DayEndRunRecord run = dayEndBatchService.trigger(
            businessDate,
            Collections.singletonList("BILL_DUE_TRANSITION"),
            "验证 AR01 到期前作废"
        ).get(0);
        jdbcTemplate.update("UPDATE sim_business_date SET system_status = 'SS00'");
        businessDateService.refresh();
        assertThat(resultCode(dayEndMapper.findItems(run.getId()), bill.getPackageNo()))
            .isEqualTo("BILL_VOIDED_BEFORE_DUE");
        BillRecord voided = businessMapper.findBillById(bill.getId());
        assertThat(voided.getBillStatus()).isEqualTo("已终止");
        assertThat(voided.getCirculationFlag()).isEqualTo("已结束");

        MessageRecord ar01 = cim019(bill.getPackageNo(), "AR01");
        assertThat(ar01.getReceiverChannelCode()).isIn(
            bill.getDrawerChannelCode(),
            bill.getAcceptorChannelCode(),
            bill.getPayeeChannelCode()
        );
        assertThat(rawXml(ar01))
            .contains("<Rsn>AR01</Rsn>")
            .contains("<CdStatus>CS05</CdStatus>");
        assertThat(cim019All(bill.getPackageNo(), "AR01"))
            .extracting(MessageRecord::getReceiverChannelCode)
            .contains(
                bill.getDrawerChannelCode(),
                bill.getAcceptorChannelCode(),
                bill.getPayeeChannelCode()
            );
    }

    @Test
    void ar03NotifiesBusinessPartiesWhenBillPassesBusinessDeadline() {
        LocalDate businessDate = businessDateService.currentDate();
        BillRecord bill = insertBill(
            "509000000000120261112000000302",
            "已收票",
            "可流通",
            businessDate.minusDays(1)
        );

        DayEndRunRecord run = dayEndBatchService.trigger(
            businessDate,
            Collections.singletonList("BILL_DUE_TRANSITION"),
            "验证 AR03 逾办理时限通知"
        ).get(0);
        jdbcTemplate.update("UPDATE sim_business_date SET system_status = 'SS00'");
        businessDateService.refresh();
        assertThat(resultCode(dayEndMapper.findItems(run.getId()), bill.getPackageNo()))
            .isEqualTo("BILL_MARKED_DUE_AND_OVERDUE");

        MessageRecord ar03 = cim019(bill.getPackageNo(), "AR03");
        assertThat(rawXml(ar03))
            .contains("<Rsn>AR03</Rsn>")
            .contains("<CdStatus>CS04</CdStatus>");
        assertThat(cim019All(bill.getPackageNo(), "AR03"))
            .extracting(MessageRecord::getReceiverChannelCode)
            .contains(
                bill.getDrawerChannelCode(),
                bill.getAcceptorChannelCode(),
                bill.getPayeeChannelCode(),
                bill.getCurrentHolderChannelCode()
            );
    }

    @Test
    void ar10NotifiesCustodyPartiesWhenRiskStatusChanges() {
        BillRecord bill = insertBill(
            "509000000000120261112000000303",
            "已收票",
            "可流通",
            businessDateService.currentDate().plusDays(20)
        );

        List<MessageRecord> generated = billStatusChangeService.change(
            bill.getPackageNo(),
            null,
            "RS01",
            "02",
            "场务风险状态变更"
        );

        assertThat(businessMapper.findBillById(bill.getId()).getRiskStatus())
            .isEqualTo("RS01");
        assertThat(generated).hasSize(1);
        MessageRecord ar10 = generated.get(0);
        assertThat(ar10.getReceiverChannelCode())
            .as(
                "generated=%s, current=%s",
                generated,
                businessMapper.findBillById(bill.getId())
            )
            .isEqualTo(bill.getCurrentHolderChannelCode());
        assertThat(rawXml(ar10))
            .contains("<Rsn>AR10</Rsn>")
            .contains("<AltrnTp>02</AltrnTp>")
            .contains("<RiskStatus>RS01</RiskStatus>")
            .contains("<Note1>0</Note1>");
    }

    @Test
    void ar09AlsoNotifiesPledgeeWhenPledgedBillIsFrozen() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        insertActivePledge(bill);

        InboundResult frozen = sampleRecourseService.freezeSample(
            bill.getPackageNo(),
            false
        );
        assertThat(frozen.getStatus()).isEqualTo("COMPLETED");

        List<MessageRecord> ar09 = cim019All(bill.getPackageNo(), "AR09");
        assertThat(ar09)
            .extracting(MessageRecord::getReceiverChannelCode)
            .contains(
                bill.getCurrentHolderChannelCode(),
                "100596"
            );
        assertThat(rawXml(ar09.get(0))).doesNotContain("<Note2>");
    }

    @Test
    void ar07NotifiesDiscountPartiesInsteadOfHolderOnActivePaymentFailure() {
        BillRecord bill = receivedBill();
        insertDiscount(bill);

        InboundResult result = paymentSampleService.activePayment(
            bill.getPackageNo(),
            true,
            PaymentClearingService.FAILED
        );
        assertThat(result.getStatus()).isEqualTo("COMPLETED");

        List<MessageRecord> ar07 = cim019All(bill.getPackageNo(), "AR07");
        assertThat(ar07)
            .extracting(MessageRecord::getReceiverChannelCode)
            .containsExactlyInAnyOrder("100596", "100597", "100598");
        assertThat(ar07)
            .extracting(MessageRecord::getReceiverChannelCode)
            .doesNotContain(bill.getCurrentHolderChannelCode());
    }

    @Test
    void nt04NotifiesAcceptorWhenSystemRejectsPaymentConfirmation() {
        LocalDate businessDate = businessDateService.currentDate();
        BillRecord bill = receivedBill();
        paymentMapper.prepareMaturedBill(bill.getPackageNo(), businessDate);
        jdbcTemplate.update(
            "UPDATE sim_bill SET frozen_flag = 1 WHERE id = ?",
            bill.getId()
        );

        String result = maturityPromptPaymentService.processBill(
            bill.getPackageNo(),
            businessDate
        );
        assertThat(result).startsWith("processed");

        MessageRecord nt04 = cim018(bill.getPackageNo(), "NT04");
        assertThat(nt04.getReceiverChannelCode())
            .isEqualTo(bill.getAcceptorChannelCode());
        assertThat(rawXml(nt04))
            .contains("<NtType>NT04</NtType>")
            .contains("<SgnUpMk>SU01</SgnUpMk>")
            .contains("<SgnUpCode>RR05</SgnUpCode>")
            .doesNotContain("<StlRst>");
    }

    /**
     * 创建一个已收票且可流通的票据。
     *
     * @return 已持久化票据。
     */
    private BillRecord receivedBill() {
        BillRecord bill = sampleApprovalService.issueAcceptedBill(false);
        assertThat(sampleApprovalService.collect(bill.getPackageNo()).getStatus())
            .isEqualTo("COMPLETED");
        return businessMapper.findBillById(bill.getId());
    }

    /**
     * 创建一个保证待签收票据。
     *
     * @return 待签收保证业务关联票据。
     */
    private BillRecord pendingGuaranteeBill() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult guarantee = sampleApprovalService.guarantee(
            bill.getPackageNo(),
            false
        );
        assertThat(guarantee.getStatus())
            .as(guarantee.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        return businessMapper.findBillById(bill.getId());
    }

    /**
     * 插入一张可用于日终测试的票据。
     */
    private BillRecord insertBill(
        String packageNo,
        String status,
        String flag,
        LocalDate dueDate
    ) {
        BillRecord bill = new BillRecord();
        bill.setPackageNo(packageNo);
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(50000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS02");
        bill.setFaceAmount(new BigDecimal("500.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(dueDate.minusDays(30));
        bill.setDueDate(dueDate);
        bill.setBillStatus(status);
        bill.setCirculationFlag(flag);
        bill.setTransferabilityMark("EM00");
        bill.setRiskStatus("RS00");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("A-CIM-NOTICE");
        bill.setCurrentHolderChannelCode("100000");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("A-CIM-NOTICE");
        bill.setDrawerChannelCode("100000");
        bill.setAcceptorParticipantCode("200000001");
        bill.setAcceptorParticipantIdentifier("B-CIM-NOTICE");
        bill.setAcceptorChannelCode("200000");
        bill.setPayeeParticipantCode("100000001");
        bill.setPayeeParticipantIdentifier("A-CIM-NOTICE");
        bill.setPayeeChannelCode("100000");
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        businessMapper.insertBill(bill);
        return businessMapper.findBillById(bill.getId());
    }

    /**
     * 为票据插入一笔生效质押，质权人为内部渠道 100596。
     */
    private void insertActivePledge(BillRecord bill) {
        PledgeRecord pledge = new PledgeRecord();
        pledge.setBusinessCaseId(960000L + bill.getId());
        pledge.setApplicationMessageInstanceId(860000L + bill.getId());
        pledge.setBillId(bill.getId());
        pledge.setPackageNo(bill.getPackageNo());
        pledge.setSubrange("000000000001,000000050000");
        pledge.setPledgeAmount(bill.getFaceAmount());
        pledge.setStandardAmount(bill.getStandardAmount());
        pledge.setReleasedAmount(BigDecimal.ZERO);
        pledge.setPledgorChannelCode(bill.getCurrentHolderChannelCode());
        pledge.setPledgorParticipantCode(bill.getCurrentHolderParticipantCode());
        pledge.setPledgorParticipantIdentifier(
            bill.getCurrentHolderParticipantIdentifier()
        );
        pledge.setPledgeeChannelCode("100596");
        pledge.setPledgeeParticipantCode("100596001");
        pledge.setPledgeeParticipantIdentifier("C-PLEDGEE");
        pledge.setOriginalBillStatus("已收票");
        pledge.setOriginalCirculationFlag("可流通");
        pledge.setApplicationStatus("ACTIVE");
        approvalMapper.insertPledge(pledge);
    }

    /**
     * 为票据插入一笔贴现关系，包含保证增信行、贴现行和贴现保证人。
     */
    private void insertDiscount(BillRecord bill) {
        DiscountRecord discount = new DiscountRecord();
        discount.setBusinessCaseId(970000L + bill.getId());
        discount.setApplicationMessageInstanceId(870000L + bill.getId());
        discount.setBillId(bill.getId());
        discount.setPackageNo(bill.getPackageNo());
        discount.setSubrange("000000000001,000000050000");
        discount.setDiscountAmount(bill.getFaceAmount());
        discount.setStandardAmount(bill.getStandardAmount());
        discount.setBusinessCategory("BC08");
        discount.setDiscountRate(new BigDecimal("0.02"));
        discount.setDiscountInterest(new BigDecimal("10.00"));
        discount.setSettlementMode("ST01");
        discount.setClearingType("CT01");
        discount.setSettlementAmount(new BigDecimal("490.00"));
        discount.setApplicantChannelCode(bill.getCurrentHolderChannelCode());
        discount.setApplicantParticipantCode(bill.getCurrentHolderParticipantCode());
        discount.setApplicantParticipantIdentifier(
            bill.getCurrentHolderParticipantIdentifier()
        );
        discount.setInvestorChannelCode("100597");
        discount.setInvestorParticipantCode("100597001");
        discount.setInvestorParticipantIdentifier("D-DISCOUNT-BANK");
        discount.setGuaranteeEnhancerChannelCode("100596");
        discount.setGuaranteeEnhancerParticipantCode("100596001");
        discount.setGuaranteeEnhancerParticipantIdentifier("C-ENHANCER");
        discount.setDiscountGuarantorChannelCode("100598");
        discount.setDiscountGuarantorParticipantCode("100598001");
        discount.setDiscountGuarantorParticipantIdentifier("E-DISCOUNT-GUARANTOR");
        discount.setOriginalBillStatus("已收票");
        discount.setOriginalCirculationFlag("可流通");
        discount.setOriginalHolderParticipantCode(
            bill.getCurrentHolderParticipantCode()
        );
        discount.setOriginalHolderParticipantIdentifier(
            bill.getCurrentHolderParticipantIdentifier()
        );
        discount.setOriginalHolderChannelCode(bill.getCurrentHolderChannelCode());
        discount.setBusinessStatus("ACTIVE");
        discount.setSettlementStatus("COMPLETED");
        discountMapper.insertDiscount(discount);
    }

    private List<MessageRecord> cim018All(String packageNo, String subtype) {
        return messages(packageNo).stream()
            .filter(message -> "CIM.018.001".equals(message.getMessageCode()))
            .filter(message -> subtype.equals(message.getBusinessSubtype()))
            .collect(Collectors.toList());
    }

    private MessageRecord cim018(String packageNo, String subtype) {
        return cim018All(packageNo, subtype).stream()
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private List<MessageRecord> cim019All(String packageNo, String subtype) {
        return messages(packageNo).stream()
            .filter(message -> "CIM.019.001".equals(message.getMessageCode()))
            .filter(message -> subtype.equals(message.getBusinessSubtype()))
            .collect(Collectors.toList());
    }

    private MessageRecord cim019(String packageNo, String subtype) {
        return cim019All(packageNo, subtype).stream()
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private List<MessageRecord> messages(String packageNo) {
        return messageMapper.findByBusinessPackageNo(packageNo);
    }

    private String rawXml(MessageRecord message) {
        return messageMapper.findPayload(message.getId()).getRawXml();
    }

    private String resultCode(List<DayEndItemRecord> items, String packageNo) {
        return items.stream()
            .filter(item -> packageNo.equals(item.getPackageNo()))
            .findFirst()
            .map(DayEndItemRecord::getResultCode)
            .orElseThrow(AssertionError::new);
    }
}
