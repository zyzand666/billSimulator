package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ProtocolFailureRecorder;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 票据系统上行联调三大缺陷专项回归测试：
 * 1. CIM.031.001 贸易信息表存量高主键与 sim_sequence 落后自动校准 + ProtocolFailureRecorder 超长异常安全截断；
 * 2. 拆包同包存在无关活跃质押时，NES.011.001 提示付款按子票精准解析收款主体且保留 9 位动态参与者码；
 * 3. 全局自动应答开启时，外部动态渠道同渠道业务必须等待外部 CIM.004.002 / CIM.002.002，不得被虚拟机构抢签。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "simulator.default-response-auto-accept=true",
    "simulator.business-window-daytime=00:00-23:59",
    "simulator.business-window-cutoff=23:59",
    "spring.datasource.url=jdbc:h2:mem:billsim-uplink-fixes;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class UplinkRegressionFixesIntegrationTest {
    private static final LocalDate BUSINESS_DAY = LocalDate.of(2026, 11, 30);
    private static final String EXCHANGE = "000000";
    private static final String P_ZERO = "000000000";
    private static final String VIRTUAL_CH = "200000";
    private static final String VIRTUAL_BR = "200000001";
    private static final String CH = "109992";
    private static final String BR = "109992001";
    private static final String SYS_BANK = "109992000001";
    private static final String E1_NAME = "回归测试制造企业";
    private static final String E1_SOC = "91310000MA9992001X";
    private static final String E1_SETTLE = "6222999200000000001";
    private static final String E2_NAME = "回归测试供应企业";
    private static final String E2_SOC = "91310000MA9992002X";
    private static final String E2_SETTLE = "6222999200000000002";

    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter ISO_DT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final DateTimeFormatter ISO_DT_SEC =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private static final AtomicLong SEQ = new AtomicLong(9992000001L);

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private BusinessDateService businessDateService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private PaymentMapper paymentMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private TradeInfoMapper tradeInfoMapper;

    @Autowired
    private ProtocolFailureRecorder protocolFailureRecorder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String e1Acct;
    private String e2Acct;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update(
            "UPDATE sim_business_date SET business_date = ?, system_status = 'SS00'",
            java.sql.Date.valueOf(BUSINESS_DAY)
        );
        businessDateService.refresh();
        responsePolicyService.setAutoRespond(true);
        ensureDynamicChannelOnboarded();
    }

    @Test
    void calibratesLaggingTradeInfoSequenceAndTruncatesOversizedProtocolFailure() {
        // 制造存量高主键（id=50）与 sim_sequence.TRADE_INFO_ID=0 的失步场景
        String seedPkg = issueAc01Bill("500.00");
        BillRecord seedBill = findBill(seedPkg, 1L, 50000L);
        jdbcTemplate.update(
            "INSERT INTO sim_trade_info ("
                + "id, bill_id, package_no, subrange, range_start_no, range_end_no, "
                + "bill_behavior, bill_behavior_seq, registration_date, registration_type, "
                + "trade_amount, record_status, version_no, created_at, updated_at"
                + ") VALUES (50, ?, ?, '000000000001,000000050000', 1, 50000, "
                + "'BB01', '0', ?, 'OT01', 500.00, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            seedBill.getId(),
            seedPkg,
            java.sql.Date.valueOf(BUSINESS_DAY)
        );
        jdbcTemplate.update(
            "UPDATE sim_sequence SET sequence_value = 0 WHERE sequence_name = 'TRADE_INFO_ID'"
        );

        String targetPkg = issueAc01Bill("1000.00");
        String cim31Id = nextMsgId(CH, BR);
        String cim31Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(cim31Id, LocalDateTime.now())
            + "<DraftBasicInf><CdNo>" + targetPkg + "</CdNo>"
            + "<CdRange>000000000001,000000100000</CdRange>"
            + "<CdAmt Ccy=\"CNY\">1000.00</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt>"
            + "<BillBeh>BB01</BillBeh></DraftBasicInf>"
            + "<RgstInf><RgstDt>" + BUSINESS_DAY + "</RgstDt><RgstType>OT01</RgstType>"
            + "<TraAmt Ccy=\"CNY\">1000.00</TraAmt><TraMod>TM01</TraMod></RgstInf>"
            + "<RgstPsnInf><AppBrId>" + CH + "</AppBrId><DrtPtcptInf><PtcptId>"
            + e1Acct + "</PtcptId></DrtPtcptInf></RgstPsnInf>"
            + "<SlfInf><AppBrId>" + CH + "</AppBrId><DrtPtcptInf><PtcptId>"
            + e1Acct + "</PtcptId></DrtPtcptInf></SlfInf>"
            + "<CpInf><AppBrId>" + CH + "</AppBrId><DrtPtcptInf><PtcptId>"
            + e2Acct + "</PtcptId></DrtPtcptInf></CpInf>"
            + "<ContInf><ContType>TIT01</ContType><ContTraMod>TM01</ContTraMod>"
            + "<ContNo>FIX-CONT-01</ContNo><Dt>" + BUSINESS_DAY + "</Dt>"
            + "<ContAmt Ccy=\"CNY\">1000.00</ContAmt></ContInf>"
            + "<IsVeriFic>1</IsVeriFic></MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult result = sendUplink("CIM.031.001", cim31Id, EXCHANGE, cim31Xml);
        assertThat(result.getStatus()).as(result.getResultMessage()).isEqualTo("COMPLETED");
        TradeInfoRecord saved = tradeInfoMapper.findActiveByBehaviorKey(
            targetPkg,
            "000000000001,000000100000",
            "BB01",
            "0"
        );
        assertThat(saved).isNotNull();
        assertThat(saved.getId()).isGreaterThan(50L);

        // 验证超长中文异常写入 sim_protocol_failure 时按 UTF-8 字节安全截断不抛错
        StringBuilder hugeMessage = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            hugeMessage.append("达梦主键冲突异常详情");
        }
        long beforeCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_protocol_failure",
            Long.class
        );
        protocolFailureRecorder.recordUnexpected(
            "invalid".getBytes(StandardCharsets.UTF_8),
            null,
            null,
            new RuntimeException(hugeMessage.toString())
        );
        long afterCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_protocol_failure",
            Long.class
        );
        assertThat(afterCount).isEqualTo(beforeCount + 1);
        String storedMsg = jdbcTemplate.queryForObject(
            "SELECT error_message FROM sim_protocol_failure ORDER BY id DESC LIMIT 1",
            String.class
        );
        assertThat(storedMsg).endsWith("...");
        assertThat(storedMsg.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(1900);
    }

    @Test
    void externalSameChannelWaitsForCim004AndSplitPaymentResolvesExactHolderAndNineDigitCode() {
        String pkg = issueAc01Bill("1000.00");

        // 1. 虚拟承兑行 200000 自动签收承兑
        String acptId = nextMsgId(CH, BR);
        InboundResult acpt = sendUplink(
            "NES.002.001",
            acptId,
            VIRTUAL_CH,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(acptId, LocalDateTime.now())
                + "<DwrInf>" + e1Party() + "</DwrInf>"
                + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                + draftBasic(pkg, "000000000001,000000100000", "1000.00")
                + "<BusiInf><Dt>" + BUSINESS_DAY + "</Dt><BusiCategory>BC02</BusiCategory>"
                + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
                + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
        );
        assertThat(acpt.getStatus()).isEqualTo("COMPLETED");

        // 2. 缺陷 3 回归：外部同渠道提示收票（E1 -> E2）在全局 autoRespond=true 下必须等待外部 CIM.004.002
        String colId = nextMsgId(CH, BR);
        LocalDateTime colTime = LocalDateTime.now();
        InboundResult col = sendUplink(
            "NES.003.001",
            colId,
            CH,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(colId, colTime)
                + "<DwrInf>" + e1Party() + "</DwrInf>"
                + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                + draftBasic(pkg, "000000000001,000000100000", "1000.00")
                + "<BusiInf><Dt>" + BUSINESS_DAY + "</Dt><BusiCategory>BC03</BusiCategory></BusiInf>"
                + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
        );
        assertThat(col.getStatus())
            .as("外部同渠道提示收票不得被虚拟机构抢签")
            .isEqualTo("APPLICATION_ACCEPTED");
        String colSignId = nextMsgId(CH, BR);
        InboundResult colSign = sendUplink(
            "CIM.004.002",
            colSignId,
            EXCHANGE,
            buildCim004(colSignId, colId, colTime, e2Acct, "SU00")
        );
        assertThat(colSign.getStatus()).isEqualTo("COMPLETED");

        // 3. 缺陷 3 回归：外部同渠道拆分背书（1..20000, E2 -> E1）必须停在 WAIT_EXTERNAL_RESPONSE 且支持 CIM.002.002 撤回
        String endId = nextMsgId(CH, BR);
        LocalDateTime endTime = LocalDateTime.now();
        InboundResult end = sendUplink(
            "NES.006.001",
            endId,
            CH,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(endId, endTime)
                + "<BedInf>" + e2Party() + "</BedInf>"
                + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                + draftBasic(pkg, "000000000001,000000020000", "200.00")
                + "<BusiInf><Dt>" + BUSINESS_DAY + "</Dt><BusiCategory>BC07</BusiCategory>"
                + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
                + "<BBedInf>" + e1Party() + "</BBedInf>"
                + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
        );
        assertThat(end.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        String cancelId = nextMsgId(CH, BR);
        InboundResult cancel = sendUplink(
            "CIM.002.002",
            cancelId,
            EXCHANGE,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(cancelId, LocalDateTime.now())
                + "<OrgnlMsgId><Id>" + endId + "</Id><CreDtTm>"
                + ISO_DT.format(endTime) + "</CreDtTm></OrgnlMsgId>"
                + "<AplPsnInf><AppBrId>" + CH + "</AppBrId><DrtPtcptInf><PtcptId>"
                + e2Acct + "</PtcptId></DrtPtcptInf></AplPsnInf>"
                + "<Note>同渠道外部背书撤回回归</Note></MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
        );
        assertThat(cancel.getStatus()).isEqualTo("CANCELED");
        BillRecord keptSplit = findBill(pkg, 1L, 20000L);
        assertThat(keptSplit.getCirculationFlag()).isEqualTo("可流通");
        assertThat(keptSplit.getCurrentHolderParticipantIdentifier()).isEqualTo(e2Acct);

        // 4. 拆分质押 20001..50000（E2 质押给 E1，E1 外部签收）形成同包无关活跃质押
        String plgId = nextMsgId(CH, BR);
        LocalDateTime plgTime = LocalDateTime.now();
        InboundResult plg = sendUplink(
            "NES.009.001",
            plgId,
            CH,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(plgId, plgTime)
                + "<PlgorInf>" + e2Party() + "</PlgorInf>"
                + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                + draftBasic(pkg, "000000020001,000000050000", "300.00")
                + "<BusiInf><Dt>" + BUSINESS_DAY + "</Dt><BusiCategory>BC11</BusiCategory></BusiInf>"
                + "<PlgePsnInf>" + e1Party() + "</PlgePsnInf>"
                + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
        );
        assertThat(plg.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        String plgSignId = nextMsgId(CH, BR);
        assertThat(sendUplink("CIM.004.002", plgSignId, EXCHANGE,
            buildCim004(plgSignId, plgId, plgTime, e1Acct, "SU00")).getStatus())
            .isEqualTo("COMPLETED");

        // 5. 缺陷 2 回归：E2 对未质押子票 50001..100000（500.00元）发起提示付款，校验收款主体为 E2 且参与者码为 9 位 109992001
        String payId = nextMsgId(CH, BR);
        InboundResult pay = sendUplink(
            "NES.011.001",
            payId,
            VIRTUAL_CH,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(payId, LocalDateTime.now())
                + "<PstPsnInf>" + e2Party() + "</PstPsnInf>"
                + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                + draftBasic(pkg, "000000050001,000000100000", "500.00")
                + "<BusiInf><Dt>" + BUSINESS_DAY + "</Dt><BusiCategory>BC13</BusiCategory>"
                + "<BtNoInf><BtNo>PAYFIX20261130</BtNo></BtNoInf></BusiInf>"
                + "<SettleInf><SetMode>ST01</SetMode><ClrTp>CT01</ClrTp><SetDate>" + BUSINESS_DAY + "</SetDate>"
                + "<SetAmt Ccy=\"CNY\">500.00</SetAmt>"
                + "<AcctInf><AcctName>" + E2_NAME + "</AcctName><AcctNo>" + E2_SETTLE + "</AcctNo>"
                + "<BrId>" + BR + "</BrId></AcctInf></SettleInf>"
                + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
        );
        assertThat(pay.getStatus()).as(pay.getResultMessage()).isEqualTo("COMPLETED");

        BillRecord paidBill = findBill(pkg, 50001L, 100000L);
        PaymentRecord payment = paymentMapper.findLatestPaymentByBill(paidBill.getId());
        assertThat(payment).isNotNull();
        assertThat(payment.getReceiverChannelCode()).isEqualTo(CH);
        assertThat(payment.getReceiverParticipantCode()).isEqualTo(BR);
        assertThat(payment.getReceiverSubjectIdentifier()).isEqualTo(e2Acct);
        assertThat(payment.getReceiverSocCode()).isEqualTo(E2_SOC);
        assertThat(payment.getReceiverAccountNo()).isEqualTo(E2_SETTLE);

        ClearingRequestRecord clearing = paymentMapper.findClearingRequestById(payment.getClearingRequestId());
        assertThat(clearing).isNotNull();
        assertThat(clearing.getCreditorParticipantCode()).isEqualTo(BR);
        assertThat(clearing.getDebtorParticipantCode()).isEqualTo(VIRTUAL_BR);
    }

    @Test
    void splitBillCim025InheritsAncestorHistoryWithBusinessDateAndNes010FailureHeaderUsesChannel() {
        // 使用显著超前于自然日的 CPES 营业日，验证 CIM.025 HistoryInf.Dt 严格采用营业日而非物理时钟日期
        LocalDate shiftedDay = LocalDate.of(2026, 12, 3);
        jdbcTemplate.update(
            "UPDATE sim_business_date SET business_date = ?, system_status = 'SS00'",
            java.sql.Date.valueOf(shiftedDay)
        );
        businessDateService.refresh();
        try {
            // 1. 出票 -> 虚拟行承兑 -> 外部收票
            String issId = nextMsgIdForDate(CH, BR, shiftedDay);
            InboundResult issued = sendUplinkForDate(
                "NES.001.001",
                issId,
                EXCHANGE,
                shiftedDay,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(issId, LocalDateTime.now())
                    + "<DwrInf>" + e1Party() + "</DwrInf>"
                    + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                    + "<BusiInf><Dt>" + shiftedDay + "</Dt><BusiCategory>BC01</BusiCategory>"
                    + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf><CdSplit>1</CdSplit></BusiInf>"
                    + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
                    + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType><CdSource>CS02</CdSource>"
                    + "<IssDt>" + shiftedDay + "</IssDt><DueDt>" + shiftedDay.plusMonths(6) + "</DueDt></DraftInf>"
                    + "<AcptPsnInf><AppBrId>" + VIRTUAL_CH + "</AppBrId><DrtPtcptInf><PtcptId>"
                    + VIRTUAL_BR + "</PtcptId></DrtPtcptInf></AcptPsnInf>"
                    + "<PyeeInf>" + e2Party() + "</PyeeInf>"
                    + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
            );
            assertThat(issued.getStatus()).isEqualTo("COMPLETED");
            String pkg = issued.getResultMessage().replace("bill issued: ", "").trim();

            String acptId = nextMsgIdForDate(CH, BR, shiftedDay);
            assertThat(sendUplinkForDate(
                "NES.002.001",
                acptId,
                VIRTUAL_CH,
                shiftedDay,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(acptId, LocalDateTime.now())
                    + "<DwrInf>" + e1Party() + "</DwrInf>"
                    + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                    + draftBasic(pkg, "000000000001,000000100000", "1000.00")
                    + "<BusiInf><Dt>" + shiftedDay + "</Dt><BusiCategory>BC02</BusiCategory>"
                    + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
                    + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
            ).getStatus()).isEqualTo("COMPLETED");

            String colId = nextMsgIdForDate(CH, BR, shiftedDay);
            LocalDateTime colTime = LocalDateTime.now();
            assertThat(sendUplinkForDate(
                "NES.003.001",
                colId,
                CH,
                shiftedDay,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(colId, colTime)
                    + "<DwrInf>" + e1Party() + "</DwrInf>"
                    + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                    + draftBasic(pkg, "000000000001,000000100000", "1000.00")
                    + "<BusiInf><Dt>" + shiftedDay + "</Dt><BusiCategory>BC03</BusiCategory></BusiInf>"
                    + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
            ).getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            String colSignId = nextMsgIdForDate(CH, BR, shiftedDay);
            assertThat(sendUplinkForDate(
                "CIM.004.002",
                colSignId,
                EXCHANGE,
                shiftedDay,
                buildCim004ForDate(colSignId, colId, colTime, e2Acct, "SU00", shiftedDay)
            ).getStatus()).isEqualTo("COMPLETED");

            // 2. 首次拆分背书 1..20000（E2 -> E1）：转发 CIM.025.001 必须继承父票出票/承兑/收票历史且 Dt=2026-12-03
            String end1Id = nextMsgIdForDate(CH, BR, shiftedDay);
            LocalDateTime end1Time = LocalDateTime.now();
            InboundResult end1 = sendUplinkForDate(
                "NES.006.001",
                end1Id,
                CH,
                shiftedDay,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(end1Id, end1Time)
                    + "<BedInf>" + e2Party() + "</BedInf>"
                    + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                    + draftBasic(pkg, "000000000001,000000020000", "200.00")
                    + "<BusiInf><Dt>" + shiftedDay + "</Dt><BusiCategory>BC07</BusiCategory>"
                    + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
                    + "<BBedInf>" + e1Party() + "</BBedInf>"
                    + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
            );
            assertThat(end1.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            MessageRecord end1Detail = messageMapper.findByCorrelationId(end1.getTraceId())
                .stream()
                .filter(message -> "CIM.025.001".equals(message.getMessageCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("拆分背书未生成 CIM.025.001"));
            String end1Cim25Xml = messageMapper.findPayload(end1Detail.getId()).getRawXml();
            assertThat(end1Cim25Xml)
                .contains("<HistoryInf>")
                .contains("<EndorTp>ET18</EndorTp>")
                .contains("<EndorTp>ET01</EndorTp>")
                .contains("<Dt>" + shiftedDay + "</Dt>");
            // 物理时钟日期若与营业日不同，不得泄露进 HistoryInf
            LocalDate wallToday = LocalDate.now();
            if (!wallToday.equals(shiftedDay)) {
                assertThat(end1Cim25Xml).doesNotContain("<Dt>" + wallToday + "</Dt>");
            }

            // 签收 1..20000 后，在剩余父包 20001..100000 上办理后续质押（20001..50000）
            String end1SignId = nextMsgIdForDate(CH, BR, shiftedDay);
            assertThat(sendUplinkForDate(
                "CIM.004.002",
                end1SignId,
                EXCHANGE,
                shiftedDay,
                buildCim004ForDate(end1SignId, end1Id, end1Time, e1Acct, "SU00", shiftedDay)
            ).getStatus()).isEqualTo("COMPLETED");

            String plgId = nextMsgIdForDate(CH, BR, shiftedDay);
            LocalDateTime plgTime = LocalDateTime.now();
            assertThat(sendUplinkForDate(
                "NES.009.001",
                plgId,
                CH,
                shiftedDay,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(plgId, plgTime)
                    + "<PlgorInf>" + e2Party() + "</PlgorInf>"
                    + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                    + draftBasic(pkg, "000000020001,000000050000", "300.00")
                    + "<BusiInf><Dt>" + shiftedDay + "</Dt><BusiCategory>BC11</BusiCategory></BusiInf>"
                    + "<PlgePsnInf>" + e1Party() + "</PlgePsnInf>"
                    + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
            ).getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            String plgSignId = nextMsgIdForDate(CH, BR, shiftedDay);
            assertThat(sendUplinkForDate(
                "CIM.004.002",
                plgSignId,
                EXCHANGE,
                shiftedDay,
                buildCim004ForDate(plgSignId, plgId, plgTime, e1Acct, "SU00", shiftedDay)
            ).getStatus()).isEqualTo("COMPLETED");

            // 3. 对已拆出的 1..20000 再次背书（E1 -> E2）：CIM.025 含祖先+自身首次背书，但绝不含父包后续质押 ET03
            String end2Id = nextMsgIdForDate(CH, BR, shiftedDay);
            InboundResult end2 = sendUplinkForDate(
                "NES.006.001",
                end2Id,
                CH,
                shiftedDay,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(end2Id, LocalDateTime.now())
                    + "<BedInf>" + e1Party() + "</BedInf>"
                    + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                    + draftBasic(pkg, "000000000001,000000020000", "200.00")
                    + "<BusiInf><Dt>" + shiftedDay + "</Dt><BusiCategory>BC07</BusiCategory>"
                    + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
                    + "<BBedInf>" + e2Party() + "</BBedInf>"
                    + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
            );
            assertThat(end2.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            MessageRecord end2Detail = messageMapper.findByCorrelationId(end2.getTraceId())
                .stream()
                .filter(message -> "CIM.025.001".equals(message.getMessageCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("二次背书未生成 CIM.025.001"));
            String end2Cim25Xml = messageMapper.findPayload(end2Detail.getId()).getRawXml();
            assertThat(end2Cim25Xml)
                .contains("<EndorTp>ET18</EndorTp>")
                .contains("<EndorTp>ET01</EndorTp>")
                .contains("<EndorTp>ET05</EndorTp>")
                .doesNotContain("<EndorTp>ET03</EndorTp>");

            // 4. NES.010.001 对未质押子票发起解质押被拒时，失败 CIM.001 传输头 origReceiver 必须为 109992，不得硬编码为 100000
            String badRelId = nextMsgIdForDate(CH, BR, shiftedDay);
            InboundResult badRel = sendUplinkForDate(
                "NES.010.001",
                badRelId,
                CH,
                shiftedDay,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(badRelId, LocalDateTime.now())
                    + "<PlgePsnInf>" + e1Party() + "</PlgePsnInf>"
                    + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
                    + draftBasic(pkg, "000000050001,000000100000", "500.00")
                    + "<BusiInf><Dt>" + shiftedDay + "</Dt><BusiCategory>BC12</BusiCategory></BusiInf>"
                    + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
            );
            assertThat(badRel.getStatus()).isEqualTo("REJECTED");
            MessageRecord failAck = messageMapper.findByCorrelationId(badRel.getTraceId())
                .stream()
                .filter(message -> "CIM.001.002".equals(message.getMessageCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("NES.010 拒绝未生成 CIM.001.002"));
            MessagePayloadRecord failPayload = messageMapper.findPayload(failAck.getId());
            String rawHeader = failPayload.getRawHeader();
            // 191 字节头: 6..12=sender(000000), 12..18=receiver(109992), 18..24=origSender(109992), 24..30=origReceiver(109992)
            assertThat(rawHeader.substring(18, 24)).isEqualTo(CH);
            assertThat(rawHeader.substring(24, 30)).isEqualTo(CH);
            assertThat(rawHeader.substring(24, 30)).isNotEqualTo("100000");
        } finally {
            jdbcTemplate.update(
                "UPDATE sim_business_date SET business_date = ?, system_status = 'SS00'",
                java.sql.Date.valueOf(BUSINESS_DAY)
            );
            businessDateService.refresh();
        }
    }

    private void ensureDynamicChannelOnboarded() {
        Integer existing = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_business_channel WHERE channel_code = ?",
            Integer.class,
            CH
        );
        if (existing == null || existing == 0) {
            String m1 = nextMsgId(EXCHANGE, P_ZERO);
            assertThat(sendDown("MEM.001.002", m1, "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(m1, LocalDateTime.now())
                + "<MbrInfElmt><AltrnTp>AT01</AltrnTp><AltrnTm>" + ISO_DT_SEC.format(LocalDateTime.now()) + "</AltrnTm>"
                + "<MbrId>" + CH + "</MbrId><MbrTp>MT01</MbrTp><MbrNm>回归测试渠道</MbrNm><MbrSts>ST01</MbrSts>"
                + "<MbrAcctSvcr>" + SYS_BANK + "</MbrAcctSvcr><ClearMode>CLE001</ClearMode></MbrInfElmt>"
                + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>").getStatus()).isEqualTo("COMPLETED");
            String m2 = nextMsgId(EXCHANGE, P_ZERO);
            assertThat(sendDown("MEM.002.002", m2, "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(m2, LocalDateTime.now())
                + "<BrInfElmt><AltrnTp>AT01</AltrnTp><AltrnTm>" + ISO_DT_SEC.format(LocalDateTime.now()) + "</AltrnTm>"
                + "<MbrId>" + CH + "</MbrId><BrId>" + BR + "</BrId><BrCd>121000003110999200100</BrCd>"
                + "<BrTp>2</BrTp><BrClss>202</BrClss><FullNmZh>回归测试银行总行</FullNmZh><ShrtNmZh>回归银行</ShrtNmZh>"
                + "<SocCode>91310000MA9992000X</SocCode><PrCd>31</PrCd><BrCorpClss>CC00</BrCorpClss>"
                + "<ProdBegDt>2020-01-01</ProdBegDt><ProdEndDt>2099-12-31</ProdEndDt>"
                + "<BrSts>ST01</BrSts><TxAcctSts>ST01</TxAcctSts><RegAcctSts>ST01</RegAcctSts>"
                + "<CorpRep>法人</CorpRep><Addr>上海</Addr><Attn>经办</Attn><Tel>021-69992001</Tel>"
                + "<FxCd>021-69992001</FxCd><ZpCd>200120</ZpCd><SysPartyAcctSvcr>" + SYS_BANK + "</SysPartyAcctSvcr>"
                + "</BrInfElmt></MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>").getStatus()).isEqualTo("COMPLETED");
            e1Acct = registerEnterprise(E1_NAME, E1_SOC, E1_SETTLE, "1");
            e2Acct = registerEnterprise(E2_NAME, E2_SOC, E2_SETTLE, "2");
        } else {
            e1Acct = jdbcTemplate.queryForObject(
                "SELECT subject_identifier FROM sim_enterprise_customer WHERE business_channel_code = ? AND soc_code = ?",
                String.class, CH, E1_SOC
            );
            e2Acct = jdbcTemplate.queryForObject(
                "SELECT subject_identifier FROM sim_enterprise_customer WHERE business_channel_code = ? AND soc_code = ?",
                String.class, CH, E2_SOC
            );
        }
    }

    private String registerEnterprise(String name, String soc, String acct, String suffix) {
        String id = nextMsgId(CH, BR);
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(id, LocalDateTime.now())
            + "<RgstInf><AppBrId>" + CH + "</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + ISO_DATE.format(BUSINESS_DAY) + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>" + name + "</Name><SocCode>" + soc + "</SocCode></CorpAttr>"
            + "<CorpProp><CorpScale>SC02</CorpScale><IndCls>C0000</IndCls><DrAcg>0</DrAcg><IsGr>0</IsGr><CorpTp>CT01</CorpTp><IsTech>0</IsTech></CorpProp>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>" + name + "</AcctNm><Acct>" + acct + "</Acct>"
            + "<AcctSvcr>" + SYS_BANK + "</AcctSvcr><AcctType>AT01</AcctType><AcctFctvDt>" + ISO_DATE.format(BUSINESS_DAY) + "</AcctFctvDt></CorpAcctInf>"
            + "<PsnInf><Name>法人" + suffix + "</Name><DocTp>DC01</DocTp><DocNb>31010119900101992" + suffix + "</DocNb></PsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        assertThat(sendUplink("MEM.007.001", id, EXCHANGE, xml).getStatus()).isEqualTo("COMPLETED");
        return jdbcTemplate.queryForObject(
            "SELECT subject_identifier FROM sim_enterprise_customer WHERE business_channel_code = ? AND soc_code = ?",
            String.class, CH, soc
        );
    }

    private String issueAc01Bill(String amount) {
        String id = nextMsgId(CH, BR);
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(id, LocalDateTime.now())
            + "<DwrInf>" + e1Party() + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + BUSINESS_DAY + "</Dt><BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf><CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">" + amount + "</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType><CdSource>CS02</CdSource>"
            + "<IssDt>" + BUSINESS_DAY + "</IssDt><DueDt>" + BUSINESS_DAY.plusMonths(6) + "</DueDt></DraftInf>"
            + "<AcptPsnInf><AppBrId>" + VIRTUAL_CH + "</AppBrId><DrtPtcptInf><PtcptId>" + VIRTUAL_BR + "</PtcptId></DrtPtcptInf></AcptPsnInf>"
            + "<PyeeInf>" + e2Party() + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult result = sendUplink("NES.001.001", id, EXCHANGE, xml);
        assertThat(result.getStatus()).as(result.getResultMessage()).isEqualTo("COMPLETED");
        return result.getResultMessage().replace("bill issued: ", "").trim();
    }

    private BillRecord findBill(String pkg, long start, long end) {
        List<BillRecord> bills = businessMapper.findBillsByPackageNo(pkg);
        return bills.stream()
            .filter(b -> Long.valueOf(start).equals(b.getRangeStartNo()) && Long.valueOf(end).equals(b.getRangeEndNo()))
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private String e1Party() {
        return "<AppBrId>" + CH + "</AppBrId><NoDrtPtcptInf><Name>" + E1_NAME + "</Name>"
            + "<SocCode>" + E1_SOC + "</SocCode><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>" + e1Acct + "</Acct></CdAcctInf></NoDrtPtcptInf>";
    }

    private String e2Party() {
        return "<AppBrId>" + CH + "</AppBrId><NoDrtPtcptInf><Name>" + E2_NAME + "</Name>"
            + "<SocCode>" + E2_SOC + "</SocCode><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>" + e2Acct + "</Acct></CdAcctInf></NoDrtPtcptInf>";
    }

    private String draftBasic(String pkg, String range, String amount) {
        return "<DraftBasicInf><CdNo>" + pkg + "</CdNo><CdRange>" + range + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + amount + "</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>";
    }

    private String buildCim004(String id, String origId, LocalDateTime origTime, String signer, String sgnUpMk) {
        return buildCim004ForDate(id, origId, origTime, signer, sgnUpMk, BUSINESS_DAY);
    }

    private String buildCim004ForDate(
        String id,
        String origId,
        LocalDateTime origTime,
        String signer,
        String sgnUpMk,
        LocalDate date
    ) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(id, LocalDateTime.now())
            + "<OrgnlMsgId><Id>" + origId + "</Id><CreDtTm>" + ISO_DT.format(origTime) + "</CreDtTm></OrgnlMsgId>"
            + "<SgnPsnInf><AppBrId>" + CH + "</AppBrId><DrtPtcptInf><PtcptId>" + signer + "</PtcptId></DrtPtcptInf></SgnPsnInf>"
            + "<SgnUpInf><Dt>" + date + "</Dt><SgnUpMk>" + sgnUpMk + "</SgnUpMk></SgnUpInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    private InboundResult sendUplink(String code, String msgId, String origReceiver, String xml) {
        return sendUplinkForDate(code, msgId, origReceiver, BUSINESS_DAY, xml);
    }

    private InboundResult sendUplinkForDate(
        String code,
        String msgId,
        String origReceiver,
        LocalDate date,
        String xml
    ) {
        TransportHeader header = headerFactory.outgoing(code, msgId, CH, EXCHANGE, CH, origReceiver, "U");
        return inboundMessageService.handle(headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8)));
    }

    private InboundResult sendDown(String code, String msgId, String xml) {
        TransportHeader header = headerFactory.outgoing(code, msgId, EXCHANGE, CH, EXCHANGE, CH, "D");
        return inboundMessageService.handle(headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8)));
    }

    private String nextMsgId(String senderCh, String participant9) {
        return nextMsgIdForDate(senderCh, participant9, BUSINESS_DAY);
    }

    private String nextMsgIdForDate(String senderCh, String participant9, LocalDate date) {
        return senderCh + participant9 + BASIC_DATE.format(date)
            + String.format("%010d", SEQ.getAndIncrement());
    }

    private String msgIdXml(String id, LocalDateTime now) {
        return "<MsgId><Id>" + id + "</Id><CreDtTm>" + ISO_DT.format(now) + "</CreDtTm></MsgId>";
    }
}
