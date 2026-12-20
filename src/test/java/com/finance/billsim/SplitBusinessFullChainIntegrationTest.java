package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.service.BillSplitService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.ScenarioService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * 拆包业务全链路集成测试。
 *
 * <p>从出票开始，依次覆盖提示承兑、提示收票、背书、保证、质押、质押解除和贴现，
 * 验证同一票据包拆出多个业务包后的区间、金额、持有人和状态不变量。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.default-response-auto-accept=true",
    "spring.datasource.url=jdbc:h2:mem:billsim-split-chain;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class SplitBusinessFullChainIntegrationTest {
    private static final String CHANNEL_A = "100000";
    private static final String PARTICIPANT_A = "100000001";
    private static final String CHANNEL_B = "200000";
    private static final String PARTICIPANT_B = "200000001";
    private static final String EXCHANGE = "000000";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private Clock clock;

    @Autowired
    private ScenarioService scenarioService;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private BillSplitService billSplitService;

    @Autowired
    private SimulatorXmlWriter xmlWriter;

    @Test
    void runsAllFiveSplitBusinessesOnOneBillIssuedFromScratch() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        String packageNo = accepted.getPackageNo();
        assertThat(messageCodes(packageNo))
            .as("出票和提示承兑报文必须已经留痕")
            .contains("NES.001.001", "NES.002.001");

        InboundResult collection = sampleApprovalService.collect(packageNo);
        assertThat(collection.getStatus())
            .as(collection.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(singleRow(packageNo).getCurrentHolderParticipantCode())
            .isEqualTo(PARTICIPANT_A);

        // 1. 背书：A 将低序号 1-30000 拆出给 B，剩余 30001-100000 留在 A。
        InboundResult endorsement = endorse(
            packageNo,
            1L,
            30000L,
            CHANNEL_A,
            "A-CORP",
            CHANNEL_B,
            "B-CORP"
        );
        assertThat(endorsement.getStatus())
            .as(endorsement.getResultMessage())
            .isEqualTo("COMPLETED");
        assertRange(packageNo, 1L, 30000L)
            .hasHolder(CHANNEL_B, "B-CORP")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 30001L, 100000L)
            .hasHolder(CHANNEL_A, "A-CORP");
        assertThat(row(packageNo, 1L).getParentBillId())
            .as("拆出的背书业务包必须关联剩余包")
            .isEqualTo(row(packageNo, 30001L).getId());

        // 2. 保证：A 将 30001-40000 拆出办理保证，剩余 40001-100000 留在 A。
        InboundResult guarantee = guarantee(
            packageNo,
            30001L,
            40000L,
            CHANNEL_A,
            "A-CORP",
            CHANNEL_B,
            "B-GUARANTOR"
        );
        assertThat(guarantee.getStatus())
            .as(guarantee.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(row(packageNo, 30001L).getParentBillId())
            .as("拆出的保证业务包必须关联剩余包")
            .isEqualTo(row(packageNo, 40001L).getId());
        assertRange(packageNo, 30001L, 40000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 40001L, 100000L)
            .hasHolder(CHANNEL_A, "A-CORP");

        // 3. 质押：A 将 40001-50000 拆出质押给 B，剩余 50001-100000 留在 A。
        InboundResult pledge = pledge(
            packageNo,
            40001L,
            50000L,
            CHANNEL_A,
            "A-CORP",
            CHANNEL_B,
            "B-PLEDGEE"
        );
        assertThat(pledge.getStatus())
            .as(pledge.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(row(packageNo, 40001L).getParentBillId())
            .as("拆出的质押业务包必须关联剩余包")
            .isEqualTo(row(packageNo, 50001L).getId());
        assertRange(packageNo, 40001L, 50000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("已质押");
        assertRange(packageNo, 50001L, 100000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");

        // 4. 解质押：质权人 B 释放 40001-45000，剩余 45001-50000 继续质押。
        InboundResult release = release(
            packageNo,
            40001L,
            45000L,
            CHANNEL_B,
            "B-PLEDGEE"
        );
        assertThat(release.getStatus())
            .as(release.getResultMessage())
            .isEqualTo("COMPLETED");
        assertRange(packageNo, 40001L, 45000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 45001L, 50000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("已质押");

        // 5. 贴现：A 将 50001-60000 拆出贴现给 B，剩余 60001-100000 留在 A。
        InboundResult discount = discount(
            packageNo,
            50001L,
            60000L,
            CHANNEL_A,
            "A-CORP",
            CHANNEL_B,
            "B-DISCOUNT-INVESTOR"
        );
        assertThat(discount.getStatus())
            .as(discount.getResultMessage())
            .isEqualTo("COMPLETED");
        assertRange(packageNo, 50001L, 60000L)
            .hasHolder(CHANNEL_B, "B-DISCOUNT-INVESTOR")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 60001L, 100000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");

        assertPartition(packageNo, 1L, 100000L, new BigDecimal("1000.00"));
        assertThat(messageCodes(packageNo)).contains(
            "NES.006.001",
            "NES.004.001",
            "NES.009.001",
            "NES.010.001",
            "NES.007.001"
        );
    }

    @Test
    void rejectionsMergePartialBusinessPackagesBackIntoRemainder() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        String packageNo = accepted.getPackageNo();
        sampleApprovalService.collect(packageNo);

        scenarioService.create(rule("GUARANTEE", "NES.004.001", "AUTO_REJECT"));
        InboundResult guarantee = guarantee(
            packageNo, 1L, 10000L, CHANNEL_A, "A-CORP", CHANNEL_B, "B-GUARANTOR");
        assertRejectedAndRestored(guarantee, packageNo);

        scenarioService.create(rule("PLEDGE", "NES.009.001", "AUTO_REJECT"));
        InboundResult pledge = pledge(
            packageNo, 1L, 10000L, CHANNEL_A, "A-CORP", CHANNEL_B, "B-PLEDGEE");
        assertRejectedAndRestored(pledge, packageNo);

        scenarioService.create(rule("DISCOUNT", "NES.007.001", "AUTO_REJECT"));
        InboundResult discount = discount(
            packageNo,
            1L,
            10000L,
            CHANNEL_A,
            "A-CORP",
            CHANNEL_B,
            "B-DISCOUNT-INVESTOR"
        );
        assertRejectedAndRestored(discount, packageNo);

        scenarioService.create(rule("ENDORSEMENT", "NES.006.001", "AUTO_REJECT"));
        InboundResult endorsement = endorse(
            packageNo, 1L, 10000L, CHANNEL_A, "A-CORP", CHANNEL_B, "B-CORP");
        assertRejectedAndRestored(endorsement, packageNo);

        assertThat(messageCodes(packageNo)).contains(
            "NES.004.001", "NES.009.001", "NES.007.001", "NES.006.001");
    }

    @Test
    void keepsSettledSplitPackageWhenFullGuaranteeIsRejected() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        String packageNo = accepted.getPackageNo();
        sampleApprovalService.collect(packageNo);
        InboundResult endorsement = endorse(
            packageNo, 1L, 30000L, CHANNEL_A, "A-CORP", CHANNEL_B, "B-CORP");
        assertThat(endorsement.getStatus())
            .as(endorsement.getResultMessage())
            .isEqualTo("COMPLETED");

        scenarioService.create(rule("GUARANTEE", "NES.004.001", "AUTO_REJECT"));
        InboundResult guarantee = guarantee(
            packageNo, 1L, 30000L, CHANNEL_B, "B-CORP", CHANNEL_B, "B-GUARANTOR");

        assertThat(guarantee.getStatus())
            .as(guarantee.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(guarantee.getResultMessage()).contains("rejected");
        assertRange(packageNo, 1L, 30000L)
            .hasHolder(CHANNEL_B, "B-CORP")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 30001L, 100000L)
            .hasHolder(CHANNEL_A, "A-CORP");
        assertPartition(packageNo, 1L, 100000L, new BigDecimal("1000.00"));
    }

    @Test
    void keepsSettledSplitPackageWhenFullDiscountIsRejected() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        String packageNo = accepted.getPackageNo();
        sampleApprovalService.collect(packageNo);
        InboundResult endorsement = endorse(
            packageNo, 1L, 30000L, CHANNEL_A, "A-CORP", CHANNEL_B, "B-CORP");
        assertThat(endorsement.getStatus())
            .as(endorsement.getResultMessage())
            .isEqualTo("COMPLETED");

        scenarioService.create(rule("DISCOUNT", "NES.007.001", "AUTO_REJECT"));
        InboundResult discount = discount(
            packageNo,
            1L,
            30000L,
            CHANNEL_B,
            "B-CORP",
            "100596",
            "ENTHH1000000111002000"
        );

        assertThat(discount.getStatus())
            .as(discount.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(discount.getResultMessage()).contains("rejected");
        assertRange(packageNo, 1L, 30000L)
            .hasHolder(CHANNEL_B, "B-CORP")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 30001L, 100000L)
            .hasHolder(CHANNEL_A, "A-CORP");
        assertPartition(packageNo, 1L, 100000L, new BigDecimal("1000.00"));
    }

    @Test
    void cancelsPendingSplitEndorsementAndKeepsSplitRange() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        String packageNo = accepted.getPackageNo();
        sampleApprovalService.collect(packageNo);
        scenarioService.create(rule("ENDORSEMENT", "NES.006.001", "NO_RESPONSE"));

        InboundResult application = endorse(
            packageNo, 1L, 30000L, CHANNEL_A, "A-CORP", CHANNEL_B, "B-CORP");
        assertThat(application.getResultMessage()).contains("approval waiting");

        InboundResult cancellation = manualApprovalService.cancel(
            pendingTaskId(packageNo),
            "撤销待签收部分背书"
        );

        assertThat(cancellation.getStatus()).isEqualTo("CANCELED");
        // 按 CPES 规范：发起业务申请时已分包的票据，撤销后保持已分包区间，各自恢复为原持票人可流通状态。
        assertRange(packageNo, 1L, 30000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 30001L, 100000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");
        assertPartition(packageNo, 1L, 100000L, new BigDecimal("1000.00"));
    }

    @Test
    void manualCim004PartialReleaseUsesPledgedPackageAndKeepsRemainderPledged() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        String packageNo = accepted.getPackageNo();
        sampleApprovalService.collect(packageNo);
        InboundResult pledge = pledge(
            packageNo, 1L, 10000L, CHANNEL_A, "A-CORP", CHANNEL_B, "B-PLEDGEE");
        assertThat(pledge.getStatus())
            .as(pledge.getResultMessage())
            .isEqualTo("COMPLETED");

        responsePolicyService.setAutoRespond(false);
        InboundResult application = release(
            packageNo, 1L, 4000L, CHANNEL_B, "B-PLEDGEE");
        assertThat(application.getStatus())
            .as(application.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        assertThat(pendingTaskId(packageNo)).isNotNull();

        MessageRecord releaseMessage = messageMapper
            .findByCorrelationId(application.getTraceId())
            .stream()
            .filter(message -> "NES.010.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String responseId = messageIdService.nextParticipantAMessageId();
        String responseBody = xmlWriter.cim004(
            responseId,
            LocalDateTime.now(clock),
            releaseMessage.getMessageId(),
            releaseMessage.getMessageCreatedAt(),
            CHANNEL_A,
            "A-CORP",
            "SU00",
            null,
            "人工同意部分解押",
            null,
            false
        );
        TransportHeader responseHeader = headerFactory.outgoing(
            "CIM.004.002",
            responseId,
            CHANNEL_A,
            EXCHANGE,
            CHANNEL_A,
            CHANNEL_B,
            "U"
        );
        InboundResult response = inboundMessageService.handle(
            headerCodec.assemble(
                responseHeader,
                responseBody.getBytes(StandardCharsets.UTF_8)
            )
        );

        assertThat(response.getStatus())
            .as(response.getResultMessage())
            .isEqualTo("COMPLETED");
        assertRange(packageNo, 1L, 4000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 4001L, 10000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("已质押");
        assertPartition(packageNo, 1L, 100000L, new BigDecimal("1000.00"));
    }

    @Test
    void filtersBillsAndMessagesBySubrangeAndConversationCoverage() {
        BillRecord accepted = sampleApprovalService.issueAcceptedBill(true);
        String packageNo = accepted.getPackageNo();
        sampleApprovalService.collect(packageNo);
        endorse(packageNo, 1L, 30000L, CHANNEL_A, "A-CORP", CHANNEL_B, "B-CORP");

        List<BillRecord> low = businessMapper.findBillPage(
            0, 20, packageNo, "", "", "", "", "", "", 1L, 30000L);
        assertThat(low).hasSize(1);
        assertThat(low.get(0).getRangeStartNo()).isEqualTo(1L);
        assertThat(low.get(0).getRangeEndNo()).isEqualTo(30000L);

        List<BillRecord> high = businessMapper.findBillPage(
            0, 20, packageNo, "", "", "", "", "", "", 30001L, 100000L);
        assertThat(high).hasSize(1);
        assertThat(high.get(0).getRangeStartNo()).isEqualTo(30001L);

        BillRecord lowBill = low.get(0);
        List<MessageRecord> lowConversation =
            messageMapper.findByPackageAndSubrangeCoverage(
                packageNo, lowBill.getId(), 1L, 30000L);
        assertThat(lowConversation)
            .extracting(MessageRecord::getMessageCode)
            .contains("NES.006.001", "NES.001.001");

        BillRecord highBill = high.get(0);
        List<MessageRecord> highConversation =
            messageMapper.findByPackageAndSubrangeCoverage(
                packageNo, highBill.getId(), 30001L, 100000L);
        assertThat(highConversation)
            .extracting(MessageRecord::getMessageCode)
            .contains("NES.001.001", "NES.003.001", "NES.006.001");

        // 剩余包自身的区间不再被拆出报文的子票区间覆盖，拆票步骤按子票的
        // split_business_case_id 补入链路，前端据此标注“拆票”位置。
        assertThat(lowBill.getSplitBusinessCaseId()).isNotNull();
        MessageRecord splitStep = highConversation.stream()
            .filter(message -> "NES.006.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(splitStep.getBusinessCaseId())
            .isEqualTo(lowBill.getSplitBusinessCaseId());
        assertThat(splitStep.getBusinessSubrange())
            .isEqualTo("000000000001,000000030000");

        List<MessageRecord> lowMessages = messageMapper.findPage(
            0, 200, "", "", packageNo, 1L, 30000L, "", "", "",
            "", "", "", null, null);
        assertThat(lowMessages).isNotEmpty();
        assertThat(lowMessages).allSatisfy(message -> {
            String[] parts = message.getBusinessSubrange().split(",");
            assertThat(Long.parseLong(parts[0])).isGreaterThanOrEqualTo(1L);
            assertThat(Long.parseLong(parts[1])).isLessThanOrEqualTo(30000L);
        });
    }


    @Test
    void rejectsInvalidSplitBoundariesBeforeWriting() {
        BillRecord bill = businessMapper.findFirstTransferableBill(PARTICIPANT_A);
        assertThat(bill).isNotNull();
        assertSplitError(
            () -> billSplitService.splitForBusiness(
                bill, "000000000002,000000000010", new BigDecimal("900.00")),
            "SUBRANGE_START_INVALID"
        );
        assertSplitError(
            () -> billSplitService.splitForBusiness(
                bill, "000000000001,000000000010", new BigDecimal("900.00")),
            "SUBRANGE_AMOUNT_MISMATCH"
        );
        assertSplitError(
            () -> billSplitService.splitForBusiness(
                bill, "000000000001,000000000101", new BigDecimal("1000.00")),
            "SUBRANGE_OUT_OF_RANGE"
        );
        // 提交整笔持有区间但金额小于票面金额：不符合“金额 = 区间 × 标准金额”，必须报错，
        // 不能静默按整包业务处理。
        String fullRange = String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        );
        assertSplitError(
            () -> billSplitService.splitForBusiness(
                bill, fullRange, new BigDecimal("0.10")),
            "SUBRANGE_AMOUNT_MISMATCH"
        );
        BillRecord nonSplit = businessMapper.findFirstTransferableBill(PARTICIPANT_A);
        nonSplit.setSplitFlag(0);
        assertSplitError(
            () -> billSplitService.splitForBusiness(
                nonSplit, "000000000001,000000000010", new BigDecimal("1000.00")),
            "BILL_SPLIT_NOT_ALLOWED"
        );
    }

    private InboundResult endorse(
        String packageNo,
        long start,
        long end,
        String endorserChannel,
        String endorserIdentifier,
        String endorseeChannel,
        String endorseeIdentifier
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        BillRecord bill = row(packageNo, start);
        String messageId = nextMessageId(endorserChannel);
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, now)
            + "<BedInf>"
            + SampleParticipantXml.enterprise(endorserChannel, endorserIdentifier)
            + "</BedInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, start, end)
            + "<BusiInf><Dt>" + DATE.format(now.toLocalDate()) + "</Dt>"
            + "<BusiCategory>BC07</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
            + "<BBedInf>"
            + SampleParticipantXml.enterprise(endorseeChannel, endorseeIdentifier)
            + "</BBedInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.006.001", body, endorserChannel, endorseeChannel);
    }

    private InboundResult guarantee(
        String packageNo,
        long start,
        long end,
        String guaranteedChannel,
        String guaranteedIdentifier,
        String guarantorChannel,
        String guarantorIdentifier
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        BillRecord bill = row(packageNo, start);
        String messageId = nextMessageId(guaranteedChannel);
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, now)
            + "<WrntInf>"
            + SampleParticipantXml.enterprise(
                guaranteedChannel,
                guaranteedIdentifier
            )
            + "</WrntInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, start, end)
            + "<BusiInf><Dt>" + DATE.format(now.toLocalDate()) + "</Dt>"
            + "<BusiCategory>BC04</BusiCategory></BusiInf>"
            + "<GrntInf>"
            + SampleParticipantXml.enterprise(guarantorChannel, guarantorIdentifier)
            + "</GrntInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.004.001", body, guaranteedChannel, guarantorChannel);
    }

    private InboundResult pledge(
        String packageNo,
        long start,
        long end,
        String pledgorChannel,
        String pledgorIdentifier,
        String pledgeeChannel,
        String pledgeeIdentifier
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        BillRecord bill = row(packageNo, start);
        String messageId = nextMessageId(pledgorChannel);
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, now)
            + "<PlgorInf>"
            + SampleParticipantXml.enterprise(pledgorChannel, pledgorIdentifier)
            + "</PlgorInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, start, end)
            + "<BusiInf><Dt>" + DATE.format(now.toLocalDate()) + "</Dt>"
            + "<BusiCategory>BC11</BusiCategory></BusiInf>"
            + "<PlgePsnInf>"
            + SampleParticipantXml.enterprise(pledgeeChannel, pledgeeIdentifier)
            + "</PlgePsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.009.001", body, pledgorChannel, pledgeeChannel);
    }

    private InboundResult release(
        String packageNo,
        long start,
        long end,
        String pledgeeChannel,
        String pledgeeIdentifier
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        BillRecord bill = row(packageNo, start);
        String messageId = nextMessageId(pledgeeChannel);
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, now)
            + "<PlgePsnInf>"
            + SampleParticipantXml.enterprise(pledgeeChannel, pledgeeIdentifier)
            + "</PlgePsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, start, end)
            + "<BusiInf><Dt>" + DATE.format(now.toLocalDate()) + "</Dt>"
            + "<BusiCategory>BC12</BusiCategory></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.010.001", body, pledgeeChannel, EXCHANGE);
    }

    private InboundResult discount(
        String packageNo,
        long start,
        long end,
        String applicantChannel,
        String applicantIdentifier,
        String investorChannel,
        String investorIdentifier
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        BillRecord bill = row(packageNo, start);
        String messageId = nextMessageId(applicantChannel);
        BigDecimal amount = standardAmount(bill).multiply(
            BigDecimal.valueOf(end - start + 1)
        );
        // 与样例贴现一致：2% 年利率、6 个月期限，实付金额 = 票面金额 - 贴现利息。
        BigDecimal interest = amount
            .multiply(new BigDecimal("0.02"))
            .multiply(BigDecimal.valueOf(180))
            .divide(BigDecimal.valueOf(360), 2, java.math.RoundingMode.HALF_UP);
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, now)
            + "<DsctOutInf>"
            + SampleParticipantXml.enterprise(
                applicantChannel,
                applicantIdentifier
            )
            + "</DsctOutInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, start, end)
            + "<BusiInf><Dt>" + DATE.format(now.toLocalDate()) + "</Dt>"
            + "<BusiCategory>BC08</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<DsctRt>0.02</DsctRt>"
            + "<DsctInt Ccy=\"CNY\">" + money(interest) + "</DsctInt></BusiInf>"
            + "<DsctInInf>"
            + SampleParticipantXml.enterprise(investorChannel, investorIdentifier)
            + "</DsctInInf>"
            + "<SettleInf><SetMode>ST02</SetMode><ClrTp>CT01</ClrTp>"
            + "<SetDate>" + DATE.format(now.toLocalDate()) + "</SetDate>"
            + "<SetAmt Ccy=\"CNY\">"
            + money(amount.subtract(interest))
            + "</SetAmt></SettleInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.007.001", body, applicantChannel, investorChannel);
    }

    private InboundResult send(
        String messageCode,
        String body,
        String senderChannel,
        String receiverChannel
    ) {
        String messageId = nextMessageId(senderChannel);
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            senderChannel,
            EXCHANGE,
            senderChannel,
            receiverChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    private String nextMessageId(String senderChannel) {
        return CHANNEL_B.equals(senderChannel)
            ? messageIdService.nextVirtualBMessageId()
            : messageIdService.nextParticipantAMessageId();
    }

    private String msgId(String messageId, LocalDateTime now) {
        return "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>";
    }

    private String draftBasic(BillRecord bill, long start, long end) {
        BigDecimal standard = standardAmount(bill);
        BigDecimal amount = standard.multiply(
            BigDecimal.valueOf(end - start + 1)
        );
        return "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + range(start, end) + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + money(amount) + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">" + money(standard) + "</StdAmt>"
            + "</DraftBasicInf>";
    }

    private String range(long start, long end) {
        return String.format("%012d,%012d", start, end);
    }

    private String money(BigDecimal value) {
        return value.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString();
    }

    private BigDecimal standardAmount(BillRecord bill) {
        return bill.getStandardAmount() == null
            ? new BigDecimal("0.01")
            : bill.getStandardAmount();
    }

    private ScenarioRuleRecord rule(
        String businessType,
        String messageCode,
        String action
    ) {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName(businessType + "-" + action + "-" + messageCode);
        rule.setBusinessType(businessType);
        rule.setMessageCode(messageCode);
        rule.setAction(action);
        rule.setDelaySeconds(0);
        return rule;
    }

    private void assertRejectedAndRestored(InboundResult result, String packageNo) {
        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("rejected");
        // 按 CPES 规范：已分包票据拒签后保持已分包区间，各自恢复为原持票人可流通状态。
        assertRange(packageNo, 1L, 10000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");
        assertRange(packageNo, 10001L, 100000L)
            .hasHolder(CHANNEL_A, "A-CORP")
            .hasCirculationFlag("可流通");
        assertPartition(packageNo, 1L, 100000L, new BigDecimal("1000.00"));
    }

    private Long pendingTaskId(String packageNo) {
        return manualApprovalService.pending().stream()
            .filter(row -> packageNo.equals(value(row, "package_no")))
            .map(row -> Long.valueOf(String.valueOf(value(row, "task_id"))))
            .findFirst()
            .orElseThrow(() -> new AssertionError(
                "未找到票据包 " + packageNo + " 的待办任务"
            ));
    }

    private Object value(Map<String, Object> row, String name) {
        Object value = row.get(name);
        return value != null ? value : row.get(name.toUpperCase());
    }

    private void assertSplitError(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(
            BusinessValidationException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(code)
        );
    }

    private BillRecord singleRow(String packageNo) {
        List<BillRecord> rows = sortedRows(packageNo);
        assertThat(rows).hasSize(1);
        return rows.get(0);
    }

    private BillRecord row(String packageNo, long start) {
        return sortedRows(packageNo).stream()
            .filter(row -> row.getRangeStartNo() == start)
            .findFirst()
            .orElseThrow(() -> new AssertionError(
                "未找到包 " + packageNo + " 起始序号 " + start + " 的票据区间"
            ));
    }

    private List<BillRecord> sortedRows(String packageNo) {
        List<BillRecord> rows = businessMapper.findBillsByPackageNo(packageNo);
        rows.sort(Comparator.comparing(BillRecord::getRangeStartNo));
        return rows;
    }

    private List<String> messageCodes(String packageNo) {
        return messageMapper.findByBusinessPackageNo(packageNo).stream()
            .map(MessageRecord::getMessageCode)
            .collect(java.util.stream.Collectors.toList());
    }

    private RangeAssert assertRange(String packageNo, long start, long end) {
        return new RangeAssert(packageNo, start, end);
    }

    /**
     * 对同一包号下指定区间的票据做链式断言。
     */
    private final class RangeAssert {
        private final BillRecord record;

        private RangeAssert(String packageNo, long start, long end) {
            this.record = sortedRows(packageNo).stream()
                .filter(row -> row.getRangeStartNo() == start)
                .filter(row -> row.getRangeEndNo() == end)
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                    "未找到区间 " + range(start, end) + "，实际区间为 "
                        + sortedRows(packageNo).stream()
                            .map(row -> range(row.getRangeStartNo(), row.getRangeEndNo()))
                            .collect(java.util.stream.Collectors.toList())
                ));
        }

        private RangeAssert hasHolder(String channelCode, String identifier) {
            assertThat(record.getCurrentHolderChannelCode()).isEqualTo(channelCode);
            assertThat(record.getCurrentHolderParticipantIdentifier())
                .isEqualTo(identifier);
            return this;
        }

        private RangeAssert hasCirculationFlag(String flag) {
            assertThat(record.getCirculationFlag()).isEqualTo(flag);
            return this;
        }
    }

    private void assertPartition(
        String packageNo,
        long expectedStart,
        long expectedEnd,
        BigDecimal expectedAmount
    ) {
        List<BillRecord> rows = sortedRows(packageNo);
        assertThat(rows).isNotEmpty();
        assertThat(rows.get(0).getRangeStartNo()).isEqualTo(expectedStart);
        assertThat(rows.get(rows.size() - 1).getRangeEndNo()).isEqualTo(expectedEnd);
        BigDecimal total = BigDecimal.ZERO;
        long expectedNext = expectedStart;
        for (BillRecord row : rows) {
            assertThat(row.getRangeStartNo()).isEqualTo(expectedNext);
            assertThat(row.getRangeEndNo()).isGreaterThanOrEqualTo(row.getRangeStartNo());
            BigDecimal expectedRowAmount = standardAmount(row).multiply(
                BigDecimal.valueOf(
                    row.getRangeEndNo() - row.getRangeStartNo() + 1
                )
            );
            assertThat(row.getFaceAmount()).isEqualByComparingTo(expectedRowAmount);
            total = total.add(row.getFaceAmount());
            expectedNext = row.getRangeEndNo() + 1;
        }
        assertThat(expectedNext).isEqualTo(expectedEnd + 1);
        assertThat(total).isEqualByComparingTo(expectedAmount);
    }
}
