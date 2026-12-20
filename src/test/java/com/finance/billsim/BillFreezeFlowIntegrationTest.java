package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateAdjustmentService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.SampleRecourseService;
import com.finance.billsim.service.TransportHeaderFactory;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * CIM.023.001 冻结/解除冻结登记规范一致性集成测试。
 *
 * <p>覆盖：冻结/解冻与 `RS03`/`RS00` 风险状态联动、`<BusiInf>/<Note>` 透传至 AR09 `<Note1>`、
 * 终态票据与提示付款已同意待清算拦截、解除冻结登记人一致性、供应链平台 `PtcptId=0` 口径，
 * 以及 `SS01` 日终阶段拦截。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "simulator.day-end.enabled=false",
    "simulator.business-window.daytime-start=00:00",
    "simulator.business-window.daytime-end=23:59",
    "simulator.business-window.settlement-cutoff=23:59",
    "spring.datasource.url=jdbc:h2:mem:billsim-freeze;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class BillFreezeFlowIntegrationTest {
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter COMPACT_DATE =
        DateTimeFormatter.ofPattern("yyyyMMdd");

    @Autowired
    private SampleRecourseService sampleRecourseService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private PaymentMapper paymentMapper;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private com.finance.billsim.service.BusinessDateService businessDateService;

    @Autowired
    private BusinessDateAdjustmentService adjustmentService;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private Clock clock;

    @Test
    void freezeAndReleaseSyncRiskStatusAndForwardNoteToAr09() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        String freezeNote = "司法协助冻结文书（2026）沪01执保1号";
        InboundResult frozen = sendFreeze(
            bill,
            bill.getAcceptorChannelCode(),
            directMaintainerXml(bill.getAcceptorChannelCode(), bill.getAcceptorParticipantIdentifier()),
            "ST01",
            freezeNote,
            bill.getAcceptorParticipantIdentifier()
        );

        assertThat(frozen.getStatus()).isEqualTo("COMPLETED");
        BillRecord afterFreeze = businessMapper.findBillById(bill.getId());
        assertThat(afterFreeze.getFrozenFlag()).isEqualTo(1);
        assertThat(afterFreeze.getRiskStatus()).isEqualTo("RS03");

        String freezeAr09Xml = findAr09Xml(frozen.getTraceId());
        assertThat(freezeAr09Xml)
            .contains("<RiskStatus>RS03</RiskStatus>")
            .contains("<Rsn>AR09</Rsn>")
            .contains("<AltrnTp>ST01</AltrnTp>")
            .contains("<Note1>" + freezeNote + "</Note1>");

        String releaseNote = "司法解除冻结文书（2026）沪01执保2号";
        InboundResult released = sendFreeze(
            afterFreeze,
            bill.getAcceptorChannelCode(),
            directMaintainerXml(bill.getAcceptorChannelCode(), bill.getAcceptorParticipantIdentifier()),
            "ST02",
            releaseNote,
            bill.getAcceptorParticipantIdentifier()
        );

        assertThat(released.getStatus()).isEqualTo("COMPLETED");
        BillRecord afterRelease = businessMapper.findBillById(bill.getId());
        assertThat(afterRelease.getFrozenFlag()).isEqualTo(0);
        assertThat(afterRelease.getRiskStatus()).isEqualTo("RS00");

        String releaseAr09Xml = findAr09Xml(released.getTraceId());
        assertThat(releaseAr09Xml)
            .contains("<RiskStatus>RS00</RiskStatus>")
            .contains("<AltrnTp>ST02</AltrnTp>")
            .contains("<Note1>" + releaseNote + "</Note1>");
    }

    @Test
    void rejectsFreezeOnSettledBillAndPromptPaymentPendingClearing() {
        BillRecord settledBill = sampleRecourseService.createEligibleBill();
        paymentMapper.markBillSettled(settledBill.getId());
        BillRecord reloadedSettled = businessMapper.findBillById(settledBill.getId());

        InboundResult settledReject = sendFreeze(
            reloadedSettled,
            reloadedSettled.getAcceptorChannelCode(),
            directMaintainerXml(
                reloadedSettled.getAcceptorChannelCode(),
                reloadedSettled.getAcceptorParticipantIdentifier()
            ),
            "ST01",
            "已结清票据尝试冻结",
            reloadedSettled.getAcceptorParticipantIdentifier()
        );
        assertThat(settledReject.getStatus()).isEqualTo("REJECTED");
        assertThat(settledReject.getResultMessage()).contains("FREEZE_BILL_STATUS_INVALID");

        BillRecord clearingBill = sampleRecourseService.createEligibleBill();
        PaymentRecord payment = new PaymentRecord();
        payment.setBillId(clearingBill.getId());
        payment.setBusinessCaseId(1L);
        payment.setApplicationMessageInstanceId(999001L);
        payment.setPackageNo(clearingBill.getPackageNo());
        payment.setSubrange(String.format("%012d,%012d", clearingBill.getRangeStartNo(), clearingBill.getRangeEndNo()));
        payment.setPaymentType("PROMPT");
        payment.setPaymentAmount(clearingBill.getFaceAmount());
        payment.setStandardAmount(new BigDecimal("0.01"));
        payment.setSettlementMode("ST01");
        payment.setClearingType("CT01");
        payment.setSettlementDate(businessDateProvider.currentDate());
        payment.setPayerChannelCode(clearingBill.getAcceptorChannelCode());
        payment.setPayerParticipantCode(clearingBill.getAcceptorParticipantCode());
        payment.setPayerSubjectIdentifier(clearingBill.getAcceptorParticipantIdentifier());
        payment.setReceiverChannelCode(clearingBill.getCurrentHolderChannelCode());
        payment.setReceiverParticipantCode(clearingBill.getCurrentHolderParticipantCode());
        payment.setReceiverSubjectIdentifier(clearingBill.getCurrentHolderParticipantIdentifier());
        payment.setOriginalBillStatus(clearingBill.getBillStatus());
        payment.setOriginalCirculationFlag(clearingBill.getCirculationFlag());
        payment.setPaymentStatus("ACCEPTED");
        paymentMapper.insertPayment(payment);

        InboundResult clearingReject = sendFreeze(
            clearingBill,
            clearingBill.getAcceptorChannelCode(),
            directMaintainerXml(
                clearingBill.getAcceptorChannelCode(),
                clearingBill.getAcceptorParticipantIdentifier()
            ),
            "ST01",
            "提示付款同意待清算尝试冻结",
            clearingBill.getAcceptorParticipantIdentifier()
        );
        assertThat(clearingReject.getStatus()).isEqualTo("REJECTED");
        assertThat(clearingReject.getResultMessage())
            .contains("FREEZE_PAYMENT_CLEARING_IN_PROGRESS");
    }

    @Test
    void rejectsReleaseByDifferentMaintainerAndRejectsZeroIdentifierOnNormalChannel() {
        BillRecord bill = sampleRecourseService.createEligibleBill();

        InboundResult zeroReject = sendFreeze(
            bill,
            bill.getAcceptorChannelCode(),
            directMaintainerXml(bill.getAcceptorChannelCode(), "0"),
            "ST01",
            "普通渠道非法填写0",
            "000000000"
        );
        assertThat(zeroReject.getStatus()).isEqualTo("REJECTED");
        assertThat(zeroReject.getResultMessage())
            .contains("FREEZE_MAINTAINER_IDENTIFIER_INVALID");

        InboundResult frozen = sendFreeze(
            bill,
            bill.getAcceptorChannelCode(),
            directMaintainerXml(bill.getAcceptorChannelCode(), bill.getAcceptorParticipantIdentifier()),
            "ST01",
            "正常冻结",
            bill.getAcceptorParticipantIdentifier()
        );
        assertThat(frozen.getStatus()).isEqualTo("COMPLETED");

        InboundResult mismatchReject = sendFreeze(
            businessMapper.findBillById(bill.getId()),
            bill.getAcceptorChannelCode(),
            directMaintainerXml(bill.getAcceptorChannelCode(), "200000099"),
            "ST02",
            "他人尝试解冻",
            "200000099"
        );
        assertThat(mismatchReject.getStatus()).isEqualTo("REJECTED");
        assertThat(mismatchReject.getResultMessage())
            .contains("FREEZE_RELEASE_MAINTAINER_MISMATCH");
    }

    @Test
    void enforcesSupplyChainZeroIdentifierRule() {
        String supplyChainChannel = "880005";
        BusinessChannelRecord channel = new BusinessChannelRecord();
        channel.setChannelCode(supplyChainChannel);
        channel.setChannelType("MT05");
        channel.setChannelName("测试供应链平台");
        channel.setChannelStatus("ACTIVE");
        channel.setSocCode("91310000MA1FL9999X");
        channel.setEffectiveFrom(businessDateProvider.currentDate());
        subjectMapper.insertChannel(channel);

        BillRecord bill = createSupplyChainBill(supplyChainChannel);

        InboundResult wrongId = sendFreeze(
            bill,
            supplyChainChannel,
            directMaintainerXml(supplyChainChannel, "880005001"),
            "ST01",
            "供应链平台未填0",
            "880005001"
        );
        assertThat(wrongId.getStatus()).isEqualTo("REJECTED");
        assertThat(wrongId.getResultMessage())
            .contains("FREEZE_SUPPLY_CHAIN_MAINTAINER_INVALID");

        InboundResult frozen = sendFreeze(
            bill,
            supplyChainChannel,
            directMaintainerXml(supplyChainChannel, "0"),
            "ST01",
            "供应链平台司法冻结",
            "000000000"
        );
        assertThat(frozen.getStatus()).isEqualTo("COMPLETED");
        assertThat(businessMapper.findBillById(bill.getId()).getRiskStatus()).isEqualTo("RS03");

        InboundResult released = sendFreeze(
            businessMapper.findBillById(bill.getId()),
            supplyChainChannel,
            directMaintainerXml(supplyChainChannel, "0"),
            "ST02",
            "供应链平台解除司法冻结",
            "000000000"
        );
        assertThat(released.getStatus()).isEqualTo("COMPLETED");
        assertThat(businessMapper.findBillById(bill.getId()).getRiskStatus()).isEqualTo("RS00");
    }

    @Test
    void rejectsCim023DuringDayEndSystemStage() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        LocalDate currentDate = businessDateProvider.currentDate();
        try {
            adjustmentService.adjust(currentDate, "SS01", "TEST", "测试进入日终阶段");
            businessDateService.refresh();

            InboundResult rejected = sendFreeze(
                bill,
                bill.getAcceptorChannelCode(),
                directMaintainerXml(bill.getAcceptorChannelCode(), bill.getAcceptorParticipantIdentifier()),
                "ST01",
                "日终阶段尝试冻结",
                bill.getAcceptorParticipantIdentifier()
            );
            assertThat(rejected.getStatus()).isEqualTo("REJECTED");
            assertThat(rejected.getResultMessage()).contains("SYSTEM_NOT_IN_OPERATING_STAGE");
        } finally {
            businessDateService.acceptNewState(currentDate, "SS00");
        }
    }

    private BillRecord createSupplyChainBill(String supplyChainChannel) {
        LocalDate today = businessDateProvider.currentDate();
        BillRecord bill = new BillRecord();
        bill.setPackageNo(messageIdService.nextBillPackageNo(
            '6',
            properties.getParticipantA().getSystemBankCode()
        ));
        bill.setOriginalPackageNo(bill.getPackageNo());
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(10000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC02");
        bill.setBillSource("CS03");
        bill.setFaceAmount(new BigDecimal("100.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(today.minusDays(5));
        bill.setDueDate(today.plusDays(30));
        bill.setBillStatus("已收票");
        bill.setCirculationFlag("可流通");
        bill.setRiskStatus("RS00");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode(properties.getParticipantA().getParticipantCode());
        bill.setCurrentHolderParticipantIdentifier("A-CORP");
        bill.setCurrentHolderChannelCode(properties.getParticipantA().getChannelCode());
        bill.setDrawerParticipantCode(supplyChainChannel);
        bill.setDrawerParticipantIdentifier("SC-DRAWER");
        bill.setDrawerChannelCode(supplyChainChannel);
        bill.setAcceptorParticipantCode(supplyChainChannel);
        bill.setAcceptorParticipantIdentifier("SC-ACCEPTOR");
        bill.setAcceptorChannelCode(supplyChainChannel);
        bill.setPayeeParticipantCode(properties.getParticipantA().getParticipantCode());
        bill.setPayeeParticipantIdentifier("A-CORP");
        bill.setPayeeChannelCode(properties.getParticipantA().getChannelCode());
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        businessMapper.insertBill(bill);
        return businessMapper.findBillById(bill.getId());
    }

    private InboundResult sendFreeze(
        BillRecord bill,
        String senderChannel,
        String maintainerXml,
        String registrationType,
        String note,
        String msgIdParticipant
    ) {
        LocalDate today = businessDateProvider.currentDate();
        LocalDateTime now = LocalDateTime.now(clock);
        String suffix = messageIdService.nextVirtualBMessageId().substring(23);
        String messageId = senderChannel + msgIdParticipant + COMPACT_DATE.format(today) + suffix;
        String range = String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id>"
            + "<CreDtTm>" + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<MaintInf>" + maintainerXml + "</MaintInf>"
            + "<DraftBasicInf>"
            + "<CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + range + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount().toPlainString() + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt>"
            + "</DraftBasicInf>"
            + "<BusiInf>"
            + "<Dt>" + DATE.format(today) + "</Dt>"
            + "<BusiCategory>BC17</BusiCategory>"
            + (note == null ? "" : "<Note>" + note + "</Note>")
            + "<RgtType>" + registrationType + "</RgtType>"
            + "<StpRlvDt>" + DATE.format(today) + "</StpRlvDt>"
            + "<AttInfs><AttInf><AttType>FT07</AttType>"
            + "<AttBtNo>FT" + registrationType + COMPACT_DATE.format(today) + "000001000000000000</AttBtNo>"
            + "</AttInf></AttInfs>"
            + "</BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "CIM.023.001",
            messageId,
            senderChannel,
            properties.getExchangeChannelCode(),
            senderChannel,
            senderChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    private String directMaintainerXml(String channelCode, String identifier) {
        return "<AppBrId>" + channelCode + "</AppBrId>"
            + "<DrtPtcptInf><PtcptId>" + identifier + "</PtcptId></DrtPtcptInf>";
    }

    private String findAr09Xml(String correlationId) {
        List<MessageRecord> messages = messageMapper.findByCorrelationId(correlationId);
        MessageRecord ar09 = messages.stream()
            .filter(item -> "CIM.019.001".equals(item.getMessageCode()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("未找到 AR09 CIM.019.001 报文"));
        return messageMapper.findPayload(ar09.getId()).getRawXml();
    }
}
