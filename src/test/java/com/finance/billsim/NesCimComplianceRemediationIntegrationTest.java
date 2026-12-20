package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BillStatusChangeService;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.Cim025Assembler;
import com.finance.billsim.service.DayEndBatchService;
import com.finance.billsim.service.DiscountLedgerService;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.MaturityPromptPaymentService;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.PaymentClearingService;
import com.finance.billsim.service.PaymentSampleService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.SampleDiscountService;
import com.finance.billsim.service.SampleEndorsementService;
import com.finance.billsim.service.SampleLifecycleService;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.SampleRecourseService;
import com.finance.billsim.service.ScenarioService;
import com.finance.billsim.service.TransportHeaderFactory;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * NES 与关联 CIM 规范符合性四批次整改专项回归测试。
 *
 * <p>固定业务日期为营业日（2026-11-30 周一）且系统状态为 SS00，确保周末/节假日
 * 运行时亦可完整回归 DVP、承兑虚拟拒绝、提前提示付款拒付、追索立即清偿、SS01 门禁、
 * CIM.024/025、风险联动、周末到期顺延与回购逾期日终释放。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-nes-cim-remediation;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class NesCimComplianceRemediationIntegrationTest {
    private static final LocalDate BUSINESS_DAY = LocalDate.of(2026, 11, 30);
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private SampleLifecycleService sampleLifecycleService;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private SampleEndorsementService sampleEndorsementService;

    @Autowired
    private SampleDiscountService sampleDiscountService;

    @Autowired
    private SampleRecourseService sampleRecourseService;

    @Autowired
    private PaymentSampleService paymentSampleService;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private ScenarioService scenarioService;

    @Autowired
    private BillStatusChangeService billStatusChangeService;

    @Autowired
    private DiscountLedgerService discountLedgerService;

    @Autowired
    private Cim025Assembler cim025Assembler;

    @Autowired
    private MaturityPromptPaymentService maturityPromptPaymentService;

    @Autowired
    private DayEndBatchService dayEndBatchService;

    @Autowired
    private BusinessDateService businessDateService;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private SimulatorXmlWriter xmlWriter;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private PaymentMapper paymentMapper;

    @Autowired
    private DiscountMapper discountMapper;

    @Autowired
    private RecourseMapper recourseMapper;

    @Autowired
    private SimulationMapper simulationMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetBusinessDateAndPolicies() {
        jdbcTemplate.update(
            "UPDATE sim_business_date SET business_date = ?, system_status = 'SS00'",
            java.sql.Date.valueOf(BUSINESS_DAY)
        );
        businessDateService.refresh();
        responsePolicyService.setAutoRespond(true);
        jdbcTemplate.update("DELETE FROM sim_scenario_rule");
    }

    @Test
    void virtualAcceptanceRejectEmitsSu01AndVirtualAckReferencesCim004Id() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("accept-virtual-reject");
        rule.setBusinessType("ACCEPTANCE");
        rule.setAction("AUTO_REJECT");
        rule.setDelaySeconds(0);
        scenarioService.create(rule);

        sampleLifecycleService.issueBankBill();
        InboundResult result = sampleLifecycleService.promptAcceptance();
        assertThat(result.getStatus()).isEqualTo("COMPLETED");

        List<MessageRecord> conversation = messageMapper.findByCorrelationId(result.getTraceId());
        MessageRecord virtualCim004 = conversation.stream()
            .filter(m -> "CIM.004.002".equals(m.getMessageCode())
                && "B_TO_EX".equals(m.getLogicalDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        MessageRecord finalCim004 = conversation.stream()
            .filter(m -> "CIM.004.002".equals(m.getMessageCode())
                && "EX_TO_A".equals(m.getLogicalDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        MessageRecord virtualAck = conversation.stream()
            .filter(m -> "CIM.001.002".equals(m.getMessageCode())
                && "EX_TO_B".equals(m.getLogicalDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);

        assertThat(rawXml(virtualCim004)).contains("<SgnUpMk>SU01</SgnUpMk>");
        assertThat(rawXml(finalCim004))
            .contains("<SgnUpMk>SU01</SgnUpMk>")
            .doesNotContain("承兑成功");
        assertThat(rawXml(virtualAck))
            .contains("<OrgnlMsgId><Id>" + virtualCim004.getMessageId() + "</Id>");
    }

    @Test
    void earlyPromptPaymentRefusalDoesNotStartBc14Recourse() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("early-prompt-reject");
        rule.setBusinessType("PROMPT_PAYMENT");
        rule.setAction("AUTO_REJECT");
        rule.setDelaySeconds(0);
        scenarioService.create(rule);

        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult result = paymentSampleService.promptPayment(
            bill.getPackageNo(),
            false,
            PaymentClearingService.SUCCEEDED
        );
        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).doesNotContain("recourse=");

        BillRecord after = businessMapper.findBillById(bill.getId());
        assertThat(after.getBillStatus()).isEqualTo("已收票");
        assertThat(after.getCirculationFlag()).isEqualTo("可流通");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_recourse WHERE package_no = ?",
            Integer.class,
            bill.getPackageNo()
        )).isEqualTo(0);
    }

    @Test
    void endorsementRejectsSelfEndorsementAndInProcessingBill() {
        BillRecord bill = sampleRecourseService.createEligibleBill();

        InboundResult selfResult = sendEndorsement(bill, "100000", "A-CORP");
        assertThat(selfResult.getStatus()).isEqualTo("REJECTED");
        assertThat(selfResult.getResultMessage()).contains("不能为同一企业");

        jdbcTemplate.update(
            "UPDATE sim_bill SET circulation_flag = '处理中' WHERE id = ?",
            bill.getId()
        );
        InboundResult inProgressResult = sendEndorsement(bill, "200000", "B-CORP");
        assertThat(inProgressResult.getStatus()).isEqualTo("REJECTED");
        assertThat(inProgressResult.getResultMessage()).contains("不允许背书");
    }

    @Test
    void recourseBc15RejectsSettledBillAndCim002CancelsNes012AndImmediateSettlementSetsSettledFlag() {
        // 1. 已结清票据禁止发起 BC15 非拒付追索
        BillRecord settledBill = sampleRecourseService.createEligibleBill();
        jdbcTemplate.update(
            "UPDATE sim_bill SET bill_status = '已结清', circulation_flag = '已结束', settled_flag = 1 WHERE id = ?",
            settledBill.getId()
        );
        InboundResult bc15Settled =
            sampleRecourseService.recourseSample(settledBill.getPackageNo(), "BC15");
        assertThat(bc15Settled.getStatus()).isEqualTo("REJECTED");
        assertThat(bc15Settled.getResultMessage()).contains("BILL_ALREADY_SETTLED");

        // 2. CIM.002 支持撤回在途 NES.012 追索通知
        BillRecord cancelableBill = sampleRecourseService.createEligibleBill();
        InboundResult notice1 =
            sampleRecourseService.recourseSample(cancelableBill.getPackageNo(), "BC15");
        assertThat(notice1.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        MessageRecord noticeMsg1 = messageMapper.findById(notice1.getMessageInstanceId());
        InboundResult cancelResult = sendCim002Cancel(noticeMsg1, "100000", "A-CORP");
        assertThat(cancelResult.getStatus())
            .as(cancelResult.getResultMessage())
            .isEqualTo("CANCELED");
        RecourseRecord canceledRecourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(noticeMsg1.getId());
        assertThat(canceledRecourse.getRecourseStatus()).isEqualTo("CANCELED");
        assertThat(businessMapper.findBillById(cancelableBill.getId()).getCirculationFlag())
            .isEqualTo("可流通");

        // 3. NES.013 全额同意清偿签收后必须同步置 settled_flag=1
        BillRecord settleBill = sampleRecourseService.createEligibleBill();
        InboundResult notice2 =
            sampleRecourseService.recourseSample(settleBill.getPackageNo(), "BC15");
        String noticeMsgId2 = messageMapper.findById(notice2.getMessageInstanceId()).getMessageId();
        InboundResult settlement =
            sampleRecourseService.settlementSample(noticeMsgId2, false, "ST02");
        assertThat(settlement.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskByBusinessCase(
            messageMapper.findById(settlement.getMessageInstanceId()).getBusinessCaseId()
        );
        InboundResult accepted = manualApprovalService.decide(task.getId(), true, "全额追索清偿");
        assertThat(accepted.getStatus()).isEqualTo("COMPLETED");
        BillRecord afterSettle = businessMapper.findBillById(settleBill.getId());
        assertThat(afterSettle.getBillStatus()).isEqualTo("已结清");
        assertThat(afterSettle.getSettledFlag()).isEqualTo(1);
    }

    @Test
    void repoRedemptionEmitsRe4022Cas001AndLedgerDetailReturnsRedemption() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        jdbcTemplate.update(
            "UPDATE sim_bill SET due_date = ? WHERE id = ?",
            java.sql.Date.valueOf(BUSINESS_DAY.plusMonths(3)),
            bill.getId()
        );
        InboundResult discountResult = sampleDiscountService.discount(bill.getPackageNo(), "BC09", false);
        assertThat(discountResult.getStatus())
            .as(discountResult.getResultMessage())
            .isEqualTo("COMPLETED");
        DiscountRecord discount = discountMapper.findDiscountByBusinessCaseId(
            messageMapper.findById(discountResult.getMessageInstanceId()).getBusinessCaseId()
        );
        jdbcTemplate.update(
            "UPDATE sim_discount SET redemption_open_date = ? WHERE id = ?",
            java.sql.Date.valueOf(BUSINESS_DAY),
            discount.getId()
        );

        InboundResult redeemApp = sampleDiscountService.redeem(bill.getPackageNo());
        assertThat(redeemApp.getStatus())
            .as(redeemApp.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskByBusinessCase(
            messageMapper.findById(redeemApp.getMessageInstanceId()).getBusinessCaseId()
        );
        InboundResult redeemAccepted = manualApprovalService.decide(task.getId(), true, "同意赎回");
        assertThat(redeemAccepted.getStatus()).isEqualTo("COMPLETED");

        List<MessageRecord> redeemMessages =
            messageMapper.findByCorrelationId(redeemAccepted.getTraceId());
        MessageRecord cas001 = redeemMessages.stream()
            .filter(m -> "CAS.001.002".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(rawXml(cas001))
            .contains("<StlTp>RE4022</StlTp>")
            .contains("<StlRlt>R20</StlRlt>");

        Map<String, Object> ledgerDetail = discountLedgerService.detail(discount.getId());
        assertThat(ledgerDetail.get("redemption")).isNotNull();
    }

    @Test
    void ss01DayEndStageStrictlyBlocksNesAndAssociatedCimMessages() {
        jdbcTemplate.update("UPDATE sim_business_date SET system_status = 'SS01'");
        businessDateService.refresh();

        InboundResult issue = sampleLifecycleService.issueBankBill();
        assertThat(issue.getStatus()).isEqualTo("REJECTED");
        assertThat(issue.getResultMessage()).contains("SYSTEM_NOT_IN_OPERATING_STAGE");
    }

    @Test
    void cim024RejectsUnauthorizedDirectParticipant() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        String messageId = messageIdService.nextVirtualBMessageId();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(LocalDateTime.now(ZoneId.of("Asia/Shanghai")))
            + "</CreDtTm></MsgId>"
            + "<QryPsnInf><AppBrId>200000</AppBrId>"
            + "<DrtPtcptInf><PtcptId>200000001</PtcptId>"
            + "</DrtPtcptInf></QryPsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiQry><QryType>CQT01</QryType><QryDt>"
            + DATE.format(BUSINESS_DAY) + "</QryDt></BusiQry>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>000000000001,000000050000</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount().setScale(2).toPlainString() + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "CIM.024.001",
            messageId,
            "200000",
            properties.getExchangeChannelCode(),
            "200000",
            properties.getExchangeChannelCode(),
            "U"
        );
        InboundResult result = inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
        MessageRecord cim025 = messageMapper.findByCorrelationId(result.getTraceId()).stream()
            .filter(m -> "CIM.025.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(rawXml(cim025))
            .contains("<PrcCd>" + properties.getFailureCode() + "</PrcCd>")
            .doesNotContain("<DraftBasicInf>");
    }

    @Test
    void cim025MapsCollectionToEt18AndBuyoutDiscountToEt05() {
        sampleLifecycleService.issueBankBill();
        sampleLifecycleService.promptAcceptance();
        BillRecord accepted = businessMapper.findFirstBillByStatus("已承兑");
        sampleApprovalService.collect(accepted.getPackageNo());
        BillRecord collected = businessMapper.findBillById(accepted.getId());
        // 切回机构 A 持有以便发起买断式贴现
        jdbcTemplate.update(
            "UPDATE sim_bill SET current_holder_channel_code = '100000', "
                + "current_holder_participant_code = '100000001', "
                + "current_holder_participant_identifier = 'A-CORP' WHERE id = ?",
            collected.getId()
        );
        InboundResult buyout = sampleDiscountService.discount(collected.getPackageNo(), "BC08", false);
        assertThat(buyout.getStatus()).isEqualTo("COMPLETED");

        Cim025Detail detail = cim025Assembler.assemble(businessMapper.findBillById(collected.getId()));
        assertThat(detail.getHistory())
            .anyMatch(h -> "ET18".equals(h.getEndorType()))
            .anyMatch(h -> "ET05".equals(h.getEndorType()))
            .noneMatch(h -> "ET14".equals(h.getEndorType()));
    }

    @Test
    void billStatusChangeToRs03SyncsFrozenFlagAndBlocksEndorsement() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        billStatusChangeService.change(bill.getPackageNo(), null, "RS03", "02", "司法冻结");

        BillRecord updated = businessMapper.findBillById(bill.getId());
        assertThat(updated.getRiskStatus()).isEqualTo("RS03");
        assertThat(updated.getFrozenFlag()).isEqualTo(1);

        InboundResult endorse = sendEndorsement(updated, "200000", "B-CORP");
        assertThat(endorse.getStatus()).isEqualTo("REJECTED");
        assertThat(endorse.getResultMessage()).contains("冻结");
    }

    @Test
    void maturityPromptPaymentRollsOverWeekendDueBillAndDayEndReleasesOverdueRepoAndClosesAutoRejectTask() {
        // 1. 周六到期票在周一（2026-11-30）自动顺延发起到期提示付款
        BillRecord weekendBill = sampleRecourseService.createEligibleBill();
        jdbcTemplate.update(
            "UPDATE sim_bill SET due_date = ? WHERE id = ?",
            java.sql.Date.valueOf(BUSINESS_DAY.minusDays(2)),
            weekendBill.getId()
        );
        String maturityResult = maturityPromptPaymentService.processBill(
            weekendBill.getId(),
            weekendBill.getPackageNo(),
            BUSINESS_DAY
        );
        assertThat(maturityResult).startsWith("processed:");
        assertThat(businessMapper.findBillById(weekendBill.getId()).getSettledFlag()).isEqualTo(1);

        // 2. 日终 BILL_DUE_TRANSITION 自动释放逾期未赎回的回购式贴现
        BillRecord repoBill = sampleRecourseService.createEligibleBill();
        jdbcTemplate.update(
            "UPDATE sim_bill SET due_date = ? WHERE id = ?",
            java.sql.Date.valueOf(BUSINESS_DAY.plusMonths(3)),
            repoBill.getId()
        );
        InboundResult repoDiscount = sampleDiscountService.discount(repoBill.getPackageNo(), "BC09", false);
        assertThat(repoDiscount.getStatus()).isEqualTo("COMPLETED");
        DiscountRecord repoRecord = discountMapper.findDiscountByBusinessCaseId(
            messageMapper.findById(repoDiscount.getMessageInstanceId()).getBusinessCaseId()
        );
        jdbcTemplate.update(
            "UPDATE sim_discount SET redemption_due_date = ? WHERE id = ?",
            java.sql.Date.valueOf(BUSINESS_DAY),
            repoRecord.getId()
        );
        dayEndBatchService.trigger(
            BUSINESS_DAY,
            Collections.singletonList("BILL_DUE_TRANSITION"),
            "验证日终释放逾期回购贴现"
        );
        jdbcTemplate.update("UPDATE sim_business_date SET system_status = 'SS00'");
        businessDateService.refresh();
        assertThat(businessMapper.findBillById(repoBill.getId()).getCirculationFlag())
            .isEqualTo("可流通");
        assertThat(discountMapper.findDiscountById(repoRecord.getId()).getBusinessStatus())
            .isEqualTo("OVERDUE");

        // 3. 日终提示付款未应答自动拒付同时关闭挂起的 sim_approval_task
        responsePolicyService.setAutoRespond(false);
        try {
            BillRecord promptBill = sampleRecourseService.createEligibleBill();
            InboundResult promptApp = paymentSampleService.promptPayment(
                promptBill.getPackageNo(),
                false,
                PaymentClearingService.SUCCEEDED
            );
            assertThat(promptApp.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            PaymentRecord payment =
                paymentMapper.findPaymentByApplication(promptApp.getMessageInstanceId());
            dayEndBatchService.trigger(
                BUSINESS_DAY,
                Collections.singletonList("PROMPT_PAYMENT_AUTO_REJECT"),
                "验证自动拒付关闭待办"
            );
            ApprovalTaskRecord task =
                simulationMapper.findApprovalTaskByBusinessCase(payment.getBusinessCaseId());
            assertThat(task).isNotNull();
            assertThat(task.getActionStatus()).isEqualTo("REJECTED");
        } finally {
            responsePolicyService.setAutoRespond(true);
            jdbcTemplate.update("UPDATE sim_business_date SET system_status = 'SS00'");
            businessDateService.refresh();
        }
    }

    private InboundResult sendEndorsement(
        BillRecord bill,
        String endorseeChannel,
        String endorseeIdentifier
    ) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<BedInf>" + SampleParticipantXml.enterprise("100000", "A-CORP") + "</BedInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>000000000001,000000050000</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount().setScale(2).toPlainString() + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<BusiInf><Dt>" + DATE.format(BUSINESS_DAY) + "</Dt>"
            + "<BusiCategory>BC07</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
            + "<BBedInf>" + SampleParticipantXml.enterprise(endorseeChannel, endorseeIdentifier) + "</BBedInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.006.001",
            messageId,
            "100000",
            properties.getExchangeChannelCode(),
            "100000",
            endorseeChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    private InboundResult sendCim002Cancel(
        MessageRecord application,
        String applicantChannel,
        String applicantIdentifier
    ) {
        String cancelMsgId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        String body = xmlWriter.cim002(
            cancelMsgId,
            now,
            application.getMessageId(),
            application.getMessageCreatedAt(),
            applicantChannel,
            applicantIdentifier,
            "合规回归撤回测试",
            false
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.002.002",
            cancelMsgId,
            applicantChannel,
            properties.getExchangeChannelCode(),
            applicantChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    private String rawXml(MessageRecord message) {
        return messageMapper.findPayload(message.getId()).getRawXml();
    }
}
