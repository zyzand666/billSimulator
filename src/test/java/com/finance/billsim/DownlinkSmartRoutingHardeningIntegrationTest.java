package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.TransportMessage;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessSubjectNotificationResult;
import com.finance.billsim.service.BusinessSubjectNotificationService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.DevLaneContext;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import com.finance.billsim.service.DownlinkSmartRoutingService.ResolvedRoute;
import com.finance.billsim.service.DownlinkSmartRoutingService.RouteContext;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.OutboxDispatcher;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.TradeUiInitiationService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.web.BusinessSubjectNotificationRequest;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 四级链路染色与智能分流多方隔离与 P0/P1 缺陷回归集成测试（真实多端口 HTTP 回调 + MockMvc + OutboxDispatcher）。
 *
 * <p>覆盖 D1–D8 全部关键场景：
 * <ul>
 *   <li>D1: 未染色发起 + 全渠道(*)对手方签收不得反向劫持原发起方渠道下行；</li>
 *   <li>D2: BILL_CLAIM(*) / PATTERN(*) 严格校验绑定工作站渠道（保存时自动收窄并拦截错配，运行期二次防串台）；</li>
 *   <li>D3: 999999 全市场广播禁止被单人血缘劫持；</li>
 *   <li>D4: 同 Case 分渠道多方血缘（双边外部渠道均回各自工作站）+ 同渠道接力回执精准回触发人；</li>
 *   <li>D5: BT02 质押回购 CES.006 补齐 business_case_id 且别名兜底表完备，同笔交易不拆裂；</li>
 *   <li>D6: ACTIVE_PAYMENT(NES.016*) / BILL_FREEZE(CIM.023*) / RECOURSE_SETTLEMENT 精确匹配且不穿透误匹配；</li>
 *   <li>D7: 仅配置 L2/L3 智能路由（无 L4 默认地址）时 CCM.005 等前置端点门禁正常放行并真实投递；</li>
 *   <li>D8: 无 L4 渠道覆盖时 999999 广播扇出仍识别单渠道 L3 规则并精准投递。</li>
 * </ul>
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=true",
    "simulator.outbox-poll-interval-ms=600000",
    "simulator.approval-scheduler-enabled=false",
    "simulator.business-window-daytime=00:00-23:59",
    "simulator.business-window-cutoff=23:59",
    "simulator.security.pkm-signature-policy=ALLOW_UNBOUND",
    "simulator.downlink-endpoint-url=",
    "spring.datasource.url=jdbc:h2:mem:billsim-smart-routing-hardening;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DownlinkSmartRoutingHardeningIntegrationTest {
    private static final String CH_A = "100000";
    private static final String BR_A = "100000001";
    private static final String CH_B = "109977";
    private static final String BR_B = "109977001";
    private static final String SYS_BANK_B = "109977000001";
    private static final String CH_C = "109988";
    private static final String BR_C = "109988001";
    private static final String EXCH = "000000";
    private static final String P_ZERO = "000000000";

    private static final String IP_ZHANG = "10.20.1.11";
    private static final String IP_LI = "10.20.1.22";
    private static final String IP_WANG = "10.20.2.33";
    private static final String IP_ZHAO = "10.20.2.44";
    private static final String IP_WILD = "10.20.3.55";
    private static final String IP_ST_UNREGISTERED = "10.99.9.9";

    private static final String B_E1_SOC = "91310000MA9977101X";
    private static final String B_E2_SOC = "91310000MA9977102X";
    private static final String B_E1_NAME = "多方回归B企业一";
    private static final String B_E2_NAME = "多方回归B企业二";

    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter ISO_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final AtomicLong SEQ = new AtomicLong(8100000001L);

    private MockReceiver rxZhang;
    private MockReceiver rxLi;
    private MockReceiver rxWang;
    private MockReceiver rxZhao;
    private MockReceiver rxWild;
    private MockReceiver rxChADef;
    private MockReceiver rxChBDef;
    private MockReceiver rxGlobalDef;
    private final List<MockReceiver> allReceivers = new ArrayList<MockReceiver>();

    private boolean onboarded;
    private String bE1TicketAcct;
    private String bE2TicketAcct;

    private DevWorkstationRecord wsZhang;
    private DevWorkstationRecord wsLi;
    private DevWorkstationRecord wsWang;
    private DevWorkstationRecord wsZhao;
    private DevWorkstationRecord wsWild;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private TransportHeaderFactory headerFactory;
    @Autowired private TransportHeaderCodec headerCodec;
    @Autowired private BusinessDateProvider businessDateProvider;
    @Autowired private DownlinkSmartRoutingService smartRoutingService;
    @Autowired private DownlinkEndpointPolicy endpointPolicy;
    @Autowired private OutboxDispatcher outboxDispatcher;
    @Autowired private MessageMapper messageMapper;
    @Autowired private BusinessMapper businessMapper;
    @Autowired private TradeMapper tradeMapper;
    @Autowired private InboundMessageService inboundMessageService;
    @Autowired private ManualApprovalService manualApprovalService;
    @Autowired private SampleApprovalService sampleApprovalService;
    @Autowired private TradeUiInitiationService tradeUiInitiationService;
    @Autowired private ResponsePolicyService responsePolicyService;
    @Autowired private BusinessSubjectNotificationService subjectNotificationService;
    @Autowired private ChannelSessionAdminService channelSessionAdminService;

    static final class CapturedDelivery {
        final String messageCode;
        final String receiverChannel;
        final String xml;

        CapturedDelivery(TransportHeader hdr, String xml) {
            this.messageCode = hdr.getMessageType();
            this.receiverChannel = hdr.getReceiverId();
            this.xml = xml;
        }
    }

    final class MockReceiver {
        final HttpServer server;
        final int port;
        final String path;
        final CopyOnWriteArrayList<CapturedDelivery> received = new CopyOnWriteArrayList<CapturedDelivery>();

        MockReceiver(String path) throws IOException {
            this.path = path;
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.port = this.server.getAddress().getPort();
            this.server.createContext(path, this::handle);
            this.server.start();
        }

        String url() {
            return "http://127.0.0.1:" + port + path;
        }

        void clear() {
            received.clear();
        }

        List<String> codes() {
            return received.stream().map(d -> d.messageCode).collect(Collectors.toList());
        }

        private void handle(HttpExchange exchange) throws IOException {
            try {
                byte[] bytes = readAll(exchange.getRequestBody());
                if ("POST".equalsIgnoreCase(exchange.getRequestMethod()) && bytes.length >= 191) {
                    TransportMessage tm = headerCodec.parse(bytes);
                    received.add(new CapturedDelivery(tm.getHeader(), new String(tm.getBody(), StandardCharsets.UTF_8)));
                }
                byte[] ok = "OK".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, ok.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(ok);
                }
            } finally {
                exchange.close();
            }
        }

        void stop() {
            server.stop(0);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    @BeforeAll
    void initServersAndChannels() throws Exception {
        rxZhang = new MockReceiver("/zhang");
        rxLi = new MockReceiver("/li");
        rxWang = new MockReceiver("/wang");
        rxZhao = new MockReceiver("/zhao");
        rxWild = new MockReceiver("/wild");
        rxChADef = new MockReceiver("/ch-a-def");
        rxChBDef = new MockReceiver("/ch-b-def");
        rxGlobalDef = new MockReceiver("/global-def");
        Collections.addAll(allReceivers, rxZhang, rxLi, rxWang, rxZhao, rxWild, rxChADef, rxChBDef, rxGlobalDef);

        if (!onboarded) {
            LocalDate cur = businessDateProvider.currentDate();
            if (cur.getDayOfWeek().getValue() >= 6) {
                LocalDate monday = cur.plusDays(8 - cur.getDayOfWeek().getValue());
                jdbcTemplate.update("UPDATE sim_business_date SET business_date = ?", monday);
            }
            onboardChannel(CH_B, BR_B, SYS_BANK_B, "回归外部B机构", "91310000MA9977100X");
            bE1TicketAcct = registerEnterprise(CH_B, BR_B, B_E1_NAME, B_E1_SOC, "1");
            bE2TicketAcct = registerEnterprise(CH_B, BR_B, B_E2_NAME, B_E2_SOC, "2");
            jdbcTemplate.update(
                "INSERT INTO sim_branch_trader (business_channel_code, participant_code, user_id, user_type, user_role, user_name, user_status, version_no) "
                    + "VALUES (?, ?, 'TRADER1', 'UT01', 'UR01', 'B交易员1', 'ACTIVE', 0)",
                CH_B, BR_B
            );
            onboardChannel(CH_C, BR_C, "109988000001", "回归外部C机构", "91310000MA9988100X");
            onboarded = true;
        }
    }

    @AfterAll
    void stopServers() {
        for (MockReceiver r : allReceivers) {
            r.stop();
        }
    }

    @BeforeEach
    void resetState() {
        DevLaneContext.clear();
        jdbcTemplate.update("UPDATE sim_outbox SET send_status = 'CANCELED' WHERE send_status IN ('PENDING','RETRY_WAIT','CLAIMED')");
        jdbcTemplate.update("DELETE FROM sim_downlink_lineage");
        jdbcTemplate.update("DELETE FROM sim_downlink_route_rule");
        jdbcTemplate.update("DELETE FROM sim_dev_workstation");
        jdbcTemplate.update("DELETE FROM sim_channel_operating_status WHERE channel_code IN ('100000','109977','109988')");

        endpointPolicy.updateDefaultEndpoint(rxGlobalDef.url());
        endpointPolicy.putChannelEndpoint(CH_A, rxChADef.url());
        endpointPolicy.putChannelEndpoint(CH_B, rxChBDef.url());
        endpointPolicy.removeChannelEndpoint(CH_C);
        smartRoutingService.setSmartRoutingEnabled(true);

        wsZhang = smartRoutingService.saveWorkstation(null, "张三", IP_ZHANG, CH_A, rxZhang.url(), true, true, null);
        wsLi = smartRoutingService.saveWorkstation(null, "李四", IP_LI, CH_A, rxLi.url(), true, true, null);
        wsWang = smartRoutingService.saveWorkstation(null, "王五", IP_WANG, CH_B, rxWang.url(), true, true, null);
        wsZhao = smartRoutingService.saveWorkstation(null, "赵六", IP_ZHAO, CH_B, rxZhao.url(), true, true, null);
        wsWild = smartRoutingService.saveWorkstation(null, "全渠道开发", IP_WILD, "*", rxWild.url(), true, true, null);
        clearReceivers();
    }

    @AfterEach
    void clearContext() {
        DevLaneContext.clear();
    }

    @Test
    void d1_wildcardCounterpartySigningUnstainedInitiatorNeverHijacksInitiatorChannel() throws Exception {
        BillRecord bill = prepareCollectedBillOnA();
        dispatchAll();
        clearReceivers();

        LocalDate bizDate = businessDateProvider.currentDate();
        String applyId = nextMsgId(CH_A, BR_A);
        LocalDateTime applyTime = LocalDateTime.now();
        byte[] nes006 = buildFrame(
            "NES.006.001", applyId, CH_A, EXCH, CH_A, CH_B, "U",
            buildNes006Xml(applyId, applyTime, bizDate, bill.getPackageNo(),
                SampleParticipantXml.enterprise(CH_A, "A-CORP"),
                bPartyXml(B_E1_NAME, B_E1_SOC, bE1TicketAcct))
        );
        assertThat(postInboundAsIp(IP_ST_UNREGISTERED, nes006).get("status").asText())
            .isEqualTo("APPLICATION_ACCEPTED");
        dispatchAll();
        clearReceivers();

        String signId = nextMsgId(CH_B, BR_B);
        byte[] cim004 = buildFrame(
            "CIM.004.002", signId, CH_B, EXCH, CH_B, CH_A, "U",
            buildCim004Xml(signId, applyId, applyTime, bizDate, CH_B, bE1TicketAcct, null)
        );
        assertThat(postInboundAsIp(IP_WILD, cim004).get("status").asText()).isEqualTo("COMPLETED");
        dispatchAll();

        // 核心红线：100000 的 CIM.004 必须去 CH_A_DEF，绝不能被 109977 的全渠道(*)工作站劫持；
        // 同时 109977 开发者自己的 CIM.001 受理回执精准回到 WILD(*)！
        assertThat(rxWild.codes()).containsExactly("CIM.001.002");
        assertThat(rxWild.received).allMatch(d -> CH_B.equals(d.receiverChannel));
        assertThat(rxChADef.codes()).containsExactly("CIM.004.002");
        assertThat(rxChADef.received).allMatch(d -> CH_A.equals(d.receiverChannel));
    }

    @Test
    void d2_billClaimAndPatternRulesStrictlyRespectBoundWorkstationChannel() throws Exception {
        BillRecord bill = prepareCollectedBillOnA();
        dispatchAll();
        clearReceivers();

        // 1. 保存时：若指向绑定 100000 的工作站但渠道传 "*"，自动收窄为 100000；若显式传错渠道 109977 则拒绝
        DownlinkRouteRuleRecord narrowedClaim = smartRoutingService.claimBillPackage(
            bill.getPackageNo(), "*", wsZhang.getId(), "", "自动收窄测试"
        );
        assertThat(narrowedClaim.getChannelCode()).isEqualTo(CH_A);

        DownlinkRouteRuleRecord narrowedPattern = smartRoutingService.savePatternRule(
            null, "自动收窄规则", "*", "MEM.*", "", wsZhang.getId(), "", 20, true, null
        );
        assertThat(narrowedPattern.getChannelCode()).isEqualTo(CH_A);

        assertThatThrownBy(() -> smartRoutingService.savePatternRule(
            null, "错配渠道规则", CH_B, "MEM.*", "", wsZhang.getId(), "", 10, true, null
        )).isInstanceOf(BusinessValidationException.class)
            .extracting("code").isEqualTo("ROUTE_WORKSTATION_CHANNEL_MISMATCH");

        // 2. 即使存量库中已有 channel_code='*' 的旧规则指向 wsZhang(100000)，运行期二次防串台也绝不劫持 109977！
        jdbcTemplate.update(
            "UPDATE sim_downlink_route_rule SET channel_code = '*' WHERE id IN (?, ?)",
            narrowedClaim.getId(), narrowedPattern.getId()
        );

        LocalDate bizDate = businessDateProvider.currentDate();
        String applyId = nextMsgId(CH_A, BR_A);
        LocalDateTime applyTime = LocalDateTime.now();
        postInboundAsIp(IP_ZHANG, buildFrame(
            "NES.006.001", applyId, CH_A, EXCH, CH_A, CH_B, "U",
            buildNes006Xml(applyId, applyTime, bizDate, bill.getPackageNo(),
                SampleParticipantXml.enterprise(CH_A, "A-CORP"),
                bPartyXml(B_E1_NAME, B_E1_SOC, bE1TicketAcct))
        ));
        postInboundAsIp(IP_ST_UNREGISTERED, buildMem008Frame(CH_B, BR_B));
        dispatchAll();

        assertThat(rxZhang.received).allMatch(d -> CH_A.equals(d.receiverChannel));
        assertThat(rxZhang.codes()).containsExactly("CIM.001.002");
        assertThat(rxChBDef.codes()).contains("CIM.003.002", "CIM.025.001", "MEM.009.001");
    }

    @Test
    void d3AndD8_broadcastNeverHijackedByLineageAndRespectsPerChannelL3Rules() {
        // D3: 全渠道(*)工作站从模拟器 UI 触发 999999 广播，不得劫持任何外部渠道副本
        BusinessSubjectNotificationRequest req = buildMem001BroadcastRequest();
        DevLaneContext.set(IP_WILD, null);
        subjectNotificationService.send(req);
        DevLaneContext.clear();
        dispatchAll();

        assertThat(rxWild.received).isEmpty();
        assertThat(rxChADef.codes()).containsExactly("MEM.001.002");
        assertThat(rxChBDef.codes()).containsExactly("MEM.001.002");
        assertThat(rxGlobalDef.codes()).containsExactly("MEM.001.002");

        // D8: 移除 CH_A / CH_B 的 L4 渠道专属地址，仅给 CH_A 配 L3 MEM_SUBJECT 规则给李四；
        // 广播扇出必须将 CH_A 发往李四，其余无覆盖渠道走全局默认！
        clearReceivers();
        endpointPolicy.removeChannelEndpoint(CH_A);
        endpointPolicy.removeChannelEndpoint(CH_B);
        smartRoutingService.savePatternRule(null, "主体广播给李四", CH_A, "", "MEM_SUBJECT", wsLi.getId(), "", 30, true, null);

        BusinessSubjectNotificationResult res = subjectNotificationService.send(req);
        assertThat(res.getOutboxIds()).hasSize(2);
        dispatchAll();

        assertThat(rxLi.codes()).containsExactly("MEM.001.002");
        assertThat(rxGlobalDef.codes()).containsExactly("MEM.001.002");
        assertThat(rxWild.received).isEmpty();
    }

    @Test
    void d4_perChannelDualPartyLineageAndSameChannelHandoverReceiptIsolation() throws Exception {
        // Part A: 跨外部渠道双边转贴现（100000 张三发 CES.001 -> 109977 王五发 CES.011），双方全部下行均各自血缘回本机！
        DevLaneContext.set(IP_ZHANG, null);
        InboundResult quoteRes = tradeUiInitiationService.initiateDialogueQuote(
            "BT01", "500000000000000000000000000002", BR_B,
            new BigDecimal("100000.00"), 0, new BigDecimal("0.025000"), null, "ST02", "CSM01", null
        );
        DevLaneContext.clear();
        assertThat(quoteRes.getStatus()).as(quoteRes.getResultMessage()).isEqualTo("APPLICATION_ACCEPTED");
        MessageRecord appMsg = messageMapper.findById(quoteRes.getMessageInstanceId());
        TradeQuoteRecord quoteRec = tradeMapper.findQuoteByBusinessCaseId(appMsg.getBusinessCaseId());
        dispatchAll();
        assertThat(rxZhang.codes()).containsExactly("CES.010.002");
        assertThat(rxChBDef.codes()).containsExactly("CES.002.002");

        clearReceivers();
        String ces011Id = nextMsgId(CH_B, BR_B);
        MessageRecord fwdCes002 = messageMapper.findByMessageId(quoteRec.getForwardMessageId());
        assertThat(postInboundAsIp(IP_WANG, buildFrame(
            "CES.011.002", ces011Id, CH_B, EXCH, CH_B, CH_A, "U",
            buildCes011Xml(ces011Id, fwdCes002.getMessageId(), fwdCes002.getMessageCreatedAt(), quoteRec, BR_B)
        )).get("status").asText()).isEqualTo("COMPLETED");
        dispatchAll();

        // 张三精准收到 CH_A 的成交与清算通知；王五通过双边血缘精准收到 CH_B 的全部 4 条下行（不再落回 CH_B_DEF）！
        assertThat(rxZhang.received).allMatch(d -> CH_A.equals(d.receiverChannel));
        assertThat(rxZhang.codes()).contains("CES.003.002", "CAS.001.002");
        assertThat(rxWang.received).allMatch(d -> CH_B.equals(d.receiverChannel));
        assertThat(rxWang.codes()).contains("CES.010.002", "CES.003.002", "CAS.001.002", "CIM.025.001");
        assertThat(rxChBDef.received).isEmpty();

        // Part B: 同渠道接力（109977 王五发起背书，同渠道赵六发 CIM.004 签收）
        // 赵六自己的 CIM.001 受理确认必须回到赵六，原背书签收结果 CIM.004 仍回到发起人王五！
        String bPkg = issueAndCollectBillOnB(IP_WANG);
        dispatchAll();
        clearReceivers();

        LocalDate bizDate = businessDateProvider.currentDate();
        String endorId = nextMsgId(CH_B, BR_B);
        LocalDateTime endorTime = LocalDateTime.now();
        assertThat(postInboundAsIp(IP_WANG, buildFrame(
            "NES.006.001", endorId, CH_B, EXCH, CH_B, CH_B, "U",
            buildNes006Xml(endorId, endorTime, bizDate, bPkg,
                bPartyXml(B_E1_NAME, B_E1_SOC, bE1TicketAcct),
                bPartyXml(B_E2_NAME, B_E2_SOC, bE2TicketAcct))
        )).get("status").asText()).isEqualTo("APPLICATION_ACCEPTED");
        dispatchAll();
        clearReceivers();

        String signId = nextMsgId(CH_B, BR_B);
        assertThat(postInboundAsIp(IP_ZHAO, buildFrame(
            "CIM.004.002", signId, CH_B, EXCH, CH_B, CH_B, "U",
            buildCim004Xml(signId, endorId, endorTime, bizDate, CH_B, bE2TicketAcct, null)
        )).get("status").asText()).isEqualTo("COMPLETED");
        dispatchAll();

        assertThat(rxZhao.codes()).containsExactly("CIM.001.002");
        assertThat(rxZhao.received.get(0).xml).contains(signId);
        assertThat(rxWang.codes()).containsExactly("CIM.004.002");
    }

    @Test
    void d5_pledgeRepoBt02KeepsAllDownlinksTogetherOnSameRule() {
        smartRoutingService.savePatternRule(null, "交易全量给李四", CH_A, "", "TRADE_ALL", wsLi.getId(), "", 30, true, null);
        smartRoutingService.savePatternRule(null, "质押回购BT02给张三", CH_A, "", "BT02", wsZhang.getId(), "", 20, true, null);
        responsePolicyService.setAutoRespond(true);
        responsePolicyService.setAutoAccept("TRADE_REPO_PLEDGE", true);

        InboundResult repoRes = tradeUiInitiationService.initiateDialogueQuote(
            "BT02", "500000000000000000000000000003", "200000001",
            new BigDecimal("90000.00"), 7, new BigDecimal("0.022000"), null, "ST02", "CSM01", null
        );
        assertThat(repoRes.getStatus()).as(repoRes.getResultMessage()).isEqualTo("COMPLETED");
        dispatchAll();

        // 同笔 BT02 质押式回购的 CES.010 / CES.006 / CAS.001 必须全部命中 BT02 发给张三，李四 0 收到！
        assertThat(rxZhang.codes()).contains("CES.010.002", "CES.006.002", "CAS.001.002");
        assertThat(rxLi.received).isEmpty();
    }

    @Test
    void d6_businessTypeMatchingHasNoCrossTypeBleedAndMatchesActualFreezeAndActivePayment() {
        smartRoutingService.savePatternRule(null, "主动付款给李四", CH_A, "", "ACTIVE_PAYMENT", wsLi.getId(), "", 10, true, null);
        smartRoutingService.savePatternRule(null, "冻结给张三", CH_A, "", "BILL_FREEZE", wsZhang.getId(), "", 15, true, null);
        smartRoutingService.savePatternRule(null, "追索清偿给李四", CH_A, "", "RECOURSE_SETTLEMENT", wsLi.getId(), "", 16, true, null);

        // 1. PROMPT_PAYMENT(NES.011) 不得误匹配 ACTIVE_PAYMENT
        RouteContext promptPay = new RouteContext();
        promptPay.setRoutingTarget(CH_A);
        promptPay.setMessageCode("CIM.001.002");
        promptPay.setOriginalMessageCode("NES.011.001");
        promptPay.setBusinessType("PROMPT_PAYMENT");
        assertThat(smartRoutingService.resolveRoute(promptPay).getMatchType()).isEqualTo("CHANNEL_DEFAULT");

        // 2. 真正主动付款 NES.016 必须命中 ACTIVE_PAYMENT
        RouteContext activePay = new RouteContext();
        activePay.setRoutingTarget(CH_A);
        activePay.setMessageCode("CIM.001.002");
        activePay.setOriginalMessageCode("NES.016.001");
        assertThat(smartRoutingService.resolveRoute(activePay).getEndpointUrl()).isEqualTo(rxLi.url());

        // 3. ENDORSEMENT 的 CIM.018 不得误匹配 BILL_FREEZE
        RouteContext endorseCim018 = new RouteContext();
        endorseCim018.setRoutingTarget(CH_A);
        endorseCim018.setMessageCode("CIM.018.001");
        endorseCim018.setBusinessType("ENDORSEMENT");
        assertThat(smartRoutingService.resolveRoute(endorseCim018).getMatchType()).isEqualTo("CHANNEL_DEFAULT");

        // 4. 真实冻结 CIM.023 必须命中 BILL_FREEZE
        RouteContext actualFreeze = new RouteContext();
        actualFreeze.setRoutingTarget(CH_A);
        actualFreeze.setMessageCode("CIM.001.002");
        actualFreeze.setOriginalMessageCode("CIM.023.001");
        ResolvedRoute freezeRoute = smartRoutingService.resolveRoute(actualFreeze);
        assertThat(freezeRoute.getMatchType()).isEqualTo("RULE_PATTERN");
        assertThat(freezeRoute.getEndpointUrl()).isEqualTo(rxZhang.url());

        // 5. RECOURSE(NES.012 追索通知) 不得误匹配 RECOURSE_SETTLEMENT，而 NES.013 同意清偿必须命中
        RouteContext recourseNotice = new RouteContext();
        recourseNotice.setRoutingTarget(CH_A);
        recourseNotice.setMessageCode("CIM.003.002");
        recourseNotice.setOriginalMessageCode("NES.012.001");
        recourseNotice.setBusinessType("RECOURSE");
        assertThat(smartRoutingService.resolveRoute(recourseNotice).getMatchType()).isEqualTo("CHANNEL_DEFAULT");

        RouteContext recourseSettle = new RouteContext();
        recourseSettle.setRoutingTarget(CH_A);
        recourseSettle.setMessageCode("CIM.003.002");
        recourseSettle.setOriginalMessageCode("NES.013.001");
        recourseSettle.setBusinessType("RECOURSE");
        assertThat(smartRoutingService.resolveRoute(recourseSettle).getEndpointUrl()).isEqualTo(rxLi.url());
    }

    @Test
    void d7_publicControlPreCheckGateAcceptsSmartRoutingWithoutL4Fallback() {
        // 清空 L4 全局默认和渠道专属地址，仅保留工作站血缘 / L3 规则
        endpointPolicy.removeChannelEndpoint(CH_A);
        endpointPolicy.updateDefaultEndpoint("");
        clearReceivers();

        ChannelSessionActionRequest loginReq = new ChannelSessionActionRequest();
        loginReq.setChannelCode(CH_A);
        DevLaneContext.set(IP_ZHANG, null);
        channelSessionAdminService.login(loginReq);
        DevLaneContext.clear();
        dispatchAll();

        assertThat(rxZhang.codes()).containsExactly("CCM.006.002");
    }

    // ==================== 辅助方法 ====================

    private void clearReceivers() {
        for (MockReceiver r : allReceivers) {
            r.clear();
        }
    }

    private void dispatchAll() {
        for (int i = 0; i < 6; i++) {
            outboxDispatcher.dispatch();
        }
    }

    private JsonNode postInboundAsIp(String remoteIp, byte[] frame) throws Exception {
        MvcResult res = mockMvc.perform(
            post("/exchange/inbound")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(frame)
                .with(req -> {
                    req.setRemoteAddr(remoteIp);
                    return req;
                })
        ).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private BillRecord prepareCollectedBillOnA() {
        BillRecord bill = sampleApprovalService.issueAcceptedBill(true);
        InboundResult col = sampleApprovalService.collect(bill.getPackageNo());
        if ("APPLICATION_ACCEPTED".equals(col.getStatus())) {
            List<Map<String, Object>> pendings = manualApprovalService.pending();
            Long taskId = pendings.stream()
                .filter(row -> bill.getPackageNo().equals(row.get("package_no") != null ? row.get("package_no") : row.get("PACKAGE_NO")))
                .map(row -> Long.valueOf(String.valueOf(row.get("task_id") != null ? row.get("task_id") : row.get("TASK_ID"))))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No pending collection task"));
            assertThat(manualApprovalService.decide(taskId, true, "自动收票").getStatus()).isEqualTo("COMPLETED");
        }
        return businessMapper.findBillByPackageNo(bill.getPackageNo());
    }

    private String issueAndCollectBillOnB(String remoteIp) throws Exception {
        LocalDate bizDate = businessDateProvider.currentDate();
        String issueId = nextMsgId(CH_B, BR_B);
        String issueXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgIdXml(issueId, LocalDateTime.now())
            + "<DwrInf>" + bPartyXml(B_E1_NAME, B_E1_SOC, bE1TicketAcct) + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf><CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC02</CdType><CdSource>CS02</CdSource>"
            + "<IssDt>" + bizDate.format(ISO_DATE) + "</IssDt><DueDt>" + bizDate.plusMonths(6).format(ISO_DATE) + "</DueDt></DraftInf>"
            + "<AcptPsnInf>" + bPartyXml(B_E2_NAME, B_E2_SOC, bE2TicketAcct) + "</AcptPsnInf>"
            + "<PyeeInf>" + bPartyXml(B_E1_NAME, B_E1_SOC, bE1TicketAcct) + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>TEST-SIG</PtcptSgntr></Document>";
        assertThat(postInboundAsIp(remoteIp, buildFrame("NES.001.001", issueId, CH_B, EXCH, CH_B, CH_B, "U", issueXml))
            .get("status").asText()).isEqualTo("COMPLETED");
        String pkg = jdbcTemplate.queryForObject(
            "SELECT package_no FROM sim_bill WHERE drawer_channel_code = ? ORDER BY id DESC LIMIT 1", String.class, CH_B
        );
        String aId = nextMsgId(CH_B, BR_B);
        LocalDateTime aTime = LocalDateTime.now();
        String aXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(aId, aTime)
            + "<DwrInf>" + bPartyXml(B_E1_NAME, B_E1_SOC, bE1TicketAcct) + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(pkg, "000000000001,000000100000", "1000.00")
            + "<BusiInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><BusiCategory>BC02</BusiCategory>"
            + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
            + "</MainBody><PtcptSgntr>TEST-SIG</PtcptSgntr></Document>";
        postInboundAsIp(remoteIp, buildFrame("NES.002.001", aId, CH_B, EXCH, CH_B, CH_B, "U", aXml));
        String asId = nextMsgId(CH_B, BR_B);
        postInboundAsIp(remoteIp, buildFrame("CIM.004.002", asId, CH_B, EXCH, CH_B, CH_B, "U",
            buildCim004Xml(asId, aId, aTime, bizDate, CH_B, bE2TicketAcct, "CC00")));
        String cId = nextMsgId(CH_B, BR_B);
        LocalDateTime cTime = LocalDateTime.now();
        String cXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(cId, cTime)
            + "<DwrInf>" + bPartyXml(B_E1_NAME, B_E1_SOC, bE1TicketAcct) + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(pkg, "000000000001,000000100000", "1000.00")
            + "<BusiInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><BusiCategory>BC03</BusiCategory></BusiInf>"
            + "</MainBody><PtcptSgntr>TEST-SIG</PtcptSgntr></Document>";
        postInboundAsIp(remoteIp, buildFrame("NES.003.001", cId, CH_B, EXCH, CH_B, CH_B, "U", cXml));
        String csId = nextMsgId(CH_B, BR_B);
        postInboundAsIp(remoteIp, buildFrame("CIM.004.002", csId, CH_B, EXCH, CH_B, CH_B, "U",
            buildCim004Xml(csId, cId, cTime, bizDate, CH_B, bE1TicketAcct, null)));
        return pkg;
    }

    private void onboardChannel(String ch, String br, String sysBank, String name, String soc) {
        LocalDateTime now = LocalDateTime.now();
        String m1 = nextMsgId(EXCH, P_ZERO);
        String xml1 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(m1, now)
            + "<MbrInfElmt><AltrnTp>AT01</AltrnTp><AltrnTm>" + now.format(ISO_DT) + "</AltrnTm>"
            + "<MbrId>" + ch + "</MbrId><MbrTp>MT01</MbrTp><MbrNm>" + name + "</MbrNm>"
            + "<MbrSts>ST01</MbrSts><MbrAcctSvcr>" + sysBank + "</MbrAcctSvcr><ClearMode>CLE001</ClearMode></MbrInfElmt>"
            + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
        assertThat(inboundMessageService.handle(buildFrame("MEM.001.002", m1, EXCH, ch, EXCH, ch, "D", xml1)).getStatus())
            .isEqualTo("COMPLETED");
        String m2 = nextMsgId(EXCH, P_ZERO);
        String xml2 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(m2, now)
            + "<BrInfElmt><AltrnTp>AT01</AltrnTp><AltrnTm>" + now.format(ISO_DT) + "</AltrnTm>"
            + "<MbrId>" + ch + "</MbrId><BrId>" + br + "</BrId><BrCd>1210000031" + br + "00</BrCd>"
            + "<BrTp>2</BrTp><BrClss>202</BrClss><FullNmZh>" + name + "直连分行</FullNmZh><ShrtNmZh>" + name + "</ShrtNmZh>"
            + "<SocCode>" + soc + "</SocCode><PrCd>31</PrCd><BrCorpClss>CC00</BrCorpClss>"
            + "<ProdBegDt>2020-01-01</ProdBegDt><ProdEndDt>2099-12-31</ProdEndDt><BrSts>ST01</BrSts>"
            + "<TxAcctSts>ST01</TxAcctSts><RegAcctSts>ST01</RegAcctSts>"
            + "<CorpRep>测试法人</CorpRep><Addr>上海</Addr><Attn>测试经办</Attn>"
            + "<Tel>021-69977001</Tel><FxCd>021-69977001</FxCd><ZpCd>200120</ZpCd>"
            + "<SysPartyAcctSvcr>" + sysBank + "</SysPartyAcctSvcr></BrInfElmt>"
            + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
        assertThat(inboundMessageService.handle(buildFrame("MEM.002.002", m2, EXCH, ch, EXCH, ch, "D", xml2)).getStatus())
            .isEqualTo("COMPLETED");
    }

    private String registerEnterprise(String ch, String br, String name, String soc, String suffix) {
        LocalDate bizDate = businessDateProvider.currentDate();
        String msgId = nextMsgId(ch, br);
        String bdStr = bizDate.format(ISO_DATE);
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, LocalDateTime.now())
            + "<RgstInf><AppBrId>" + ch + "</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + bdStr + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>" + name + "</Name><SocCode>" + soc + "</SocCode></CorpAttr>"
            + "<CorpProp><CorpScale>SC02</CorpScale><IndCls>C0000</IndCls>"
            + "<DrAcg>0</DrAcg><IsGr>0</IsGr><CorpTp>CT01</CorpTp><IsTech>0</IsTech></CorpProp>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>" + name + "</AcctNm>"
            + "<Acct>622299771000000000" + suffix + "</Acct><AcctSvcr>" + SYS_BANK_B + "</AcctSvcr>"
            + "<AcctType>AT01</AcctType><AcctFctvDt>" + bdStr + "</AcctFctvDt></CorpAcctInf>"
            + "<PsnInf><Name>法人代表" + suffix + "</Name><DocTp>DC01</DocTp>"
            + "<DocNb>31010119900101099" + suffix + "</DocNb></PsnInf>"
            + "</MainBody><PtcptSgntr>TEST-SIG</PtcptSgntr></Document>";
        assertThat(inboundMessageService.handle(buildFrame("MEM.007.001", msgId, ch, EXCH, ch, EXCH, "U", xml)).getStatus())
            .isEqualTo("COMPLETED");
        return jdbcTemplate.queryForObject(
            "SELECT account_no FROM sim_enterprise_ticket_account WHERE business_channel_code = ? ORDER BY id DESC LIMIT 1",
            String.class, ch
        );
    }

    private BusinessSubjectNotificationRequest buildMem001BroadcastRequest() {
        BusinessSubjectNotificationRequest req = new BusinessSubjectNotificationRequest();
        req.setMessageCode("MEM.001.002");
        req.setChangeType("AT02");
        req.setChannelCode(CH_A);
        req.setChannelName("机构A测试渠道");
        req.setChannelType("MT01");
        req.setChannelStatus("ST01");
        req.setClearingBankCode("100000000001");
        req.setClearingMode("CLE001");
        req.setTargetChannelCode("999999");
        return req;
    }

    private byte[] buildFrame(
        String msgCode, String msgId, String senderCh, String recvCh,
        String origSender, String origRecv, String direction, String xml
    ) {
        TransportHeader header = headerFactory.outgoing(msgCode, msgId, senderCh, recvCh, origSender, origRecv, direction);
        return headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8));
    }

    private String nextMsgId(String senderChannel, String participant) {
        return senderChannel + participant + businessDateProvider.currentDate().format(BASIC_DATE)
            + String.format("%010d", SEQ.getAndIncrement());
    }

    private String msgIdXml(String msgId, LocalDateTime now) {
        return "<MsgId><Id>" + msgId + "</Id><CreDtTm>" + now.format(ISO_DT) + "</CreDtTm></MsgId>";
    }

    private String bPartyXml(String name, String soc, String ticketAcct) {
        return "<AppBrId>" + CH_B + "</AppBrId><NoDrtPtcptInf>"
            + "<Name>" + name + "</Name><SocCode>" + soc + "</SocCode>"
            + "<DistTp>DT01</DistTp><CdAcctInf><Acct>" + ticketAcct + "</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf>";
    }

    private String draftBasic(String pkg, String range, String amount) {
        return "<DraftBasicInf><CdNo>" + pkg + "</CdNo><CdRange>" + range + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + amount + "</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>";
    }

    private String buildNes006Xml(
        String msgId, LocalDateTime time, LocalDate bizDate, String pkg, String bedXml, String bbedXml
    ) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, time)
            + "<BedInf>" + bedXml + "</BedInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(pkg, "000000000001,000000100000", "1000.00")
            + "<BusiInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><BusiCategory>BC07</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
            + "<BBedInf>" + bbedXml + "</BBedInf>"
            + "</MainBody><PtcptSgntr>TEST-SIG</PtcptSgntr></Document>";
    }

    private String buildCim004Xml(
        String msgId, String origMsgId, LocalDateTime origTime, LocalDate bizDate,
        String ch, String signerId, String ucondl
    ) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, LocalDateTime.now())
            + "<OrgnlMsgId><Id>" + origMsgId + "</Id><CreDtTm>" + origTime.format(ISO_DT) + "</CreDtTm></OrgnlMsgId>"
            + "<SgnPsnInf><AppBrId>" + ch + "</AppBrId><DrtPtcptInf><PtcptId>" + signerId + "</PtcptId></DrtPtcptInf></SgnPsnInf>"
            + "<SgnUpInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><SgnUpMk>SU00</SgnUpMk>"
            + (ucondl != null ? "<UcondlConsgnmtMrk>" + ucondl + "</UcondlConsgnmtMrk>" : "")
            + "</SgnUpInf></MainBody><PtcptSgntr>TEST-SIG</PtcptSgntr></Document>";
    }

    private String buildCes011Xml(
        String msgId, String origMsgId, LocalDateTime origTime, TradeQuoteRecord quote, String responderBranch
    ) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, LocalDateTime.now())
            + "<OrgnlMsgId><Id>" + origMsgId + "</Id><CreDtTm>" + origTime.format(ISO_DT) + "</CreDtTm></OrgnlMsgId>"
            + "<QuoteInf><QuoteId>" + quote.getQuoteId() + "</QuoteId>"
            + "<BusiType>" + quote.getBusinessType() + "</BusiType></QuoteInf>"
            + "<RecInf><RecBranch>" + responderBranch + "</RecBranch>"
            + "<RecUser>TRADER1</RecUser><RecCmd>0</RecCmd></RecInf>"
            + "</MainBody><PtcptSgntr>TEST-SIG</PtcptSgntr></Document>";
    }

    private byte[] buildMem008Frame(String ch, String br) {
        String msgId = nextMsgId(ch, br);
        String soc = CH_B.equals(ch) ? B_E1_SOC : "91310000MA1K3A001X";
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgIdXml(msgId, LocalDateTime.now())
            + "<PrtPtInf><AppBrId>" + ch + "</AppBrId>"
            + "<DrtPtcptInf><PtcptId>" + br + "</PtcptId></DrtPtcptInf></PrtPtInf>"
            + "<PrtPtInfs><SocCode>" + soc + "</SocCode></PrtPtInfs>"
            + "<BusiQry><QryType>CT01</QryType>"
            + "<QryDt>" + businessDateProvider.currentDate().format(ISO_DATE) + "</QryDt></BusiQry>"
            + "</MainBody><PtcptSgntr>TEST-SIG</PtcptSgntr></Document>";
        return buildFrame("MEM.008.001", msgId, ch, EXCH, ch, EXCH, "U", xml);
    }
}
