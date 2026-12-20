package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkLineageRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.domain.DownlinkTaskRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.DownlinkRoutingMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessInitiationAccount;
import com.finance.billsim.service.BusinessInitiationService;
import com.finance.billsim.service.DevLaneContext;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.DownlinkManagementService;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import com.finance.billsim.service.DownlinkSmartRoutingService.ResolvedRoute;
import com.finance.billsim.service.DownlinkSmartRoutingService.RouteContext;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 端到端验证页面全局下行路由模式（X-Sim-Downlink-Route-Mode: AUTO / DEFAULT_CHANNEL）：
 * <ul>
 *   <li>AUTO 模式保持血缘自动染色，网页发起回推至个人工作站；</li>
 *   <li>DEFAULT_CHANNEL 模式不写入血缘，且强制跳过票据认领/血缘/分流规则，走渠道或全局默认回调；</li>
 *   <li>异步重解析动态跟踪渠道/全局默认地址变更；</li>
 *   <li>/exchange/inbound 忽略页面路由模式请求头，确保本机直连联调不受影响；</li>
 *   <li>单条人工改派与清除改派与 UI_DEFAULT_CHANNEL 完全兼容。</li>
 * </ul>
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "simulator.inbound.require-certificate-binding=false",
    "simulator.inbound.require-login=false",
    "simulator.inbound.require-pkm-registration=false",
    "simulator.security.pkm-signature-policy=ALLOW_UNBOUND",
    "spring.datasource.url=jdbc:h2:mem:billsim-ui-route-mode;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class UiDownlinkRouteModeIntegrationTest {
    private static final String CHANNEL_A = "100000";
    private static final String COLLEAGUE_IP = "10.88.1.10";
    private static final String COLLEAGUE_CALLBACK = "http://10.88.1.10:18080/cpes/downlink";
    private static final String CHANNEL_A_DEFAULT = "http://channel-a-default.local:9000/cb";
    private static final String CHANNEL_A_DEFAULT_V2 = "http://channel-a-default-v2.local:9000/cb";
    private static final String GLOBAL_DEFAULT = "http://global-default.local:9000/cb";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DownlinkSmartRoutingService smartRoutingService;

    @Autowired
    private DownlinkEndpointPolicy endpointPolicy;

    @Autowired
    private DownlinkRoutingMapper routingMapper;

    @Autowired
    private DownlinkMapper downlinkMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private DownlinkManagementService downlinkManagementService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private BusinessInitiationService initiationService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    private DevWorkstationRecord colleagueWs;

    @BeforeEach
    void setUp() {
        smartRoutingService.setSmartRoutingEnabled(true);
        smartRoutingService.clearAllLineages();
        for (DownlinkRouteRuleRecord rule : routingMapper.findAllRules(DownlinkSmartRoutingService.RULE_TYPE_BILL_CLAIM)) {
            smartRoutingService.deleteRule(rule.getId());
        }
        for (DownlinkRouteRuleRecord rule : routingMapper.findAllRules(DownlinkSmartRoutingService.RULE_TYPE_PATTERN)) {
            smartRoutingService.deleteRule(rule.getId());
        }
        for (DevWorkstationRecord ws : routingMapper.findAllWorkstations()) {
            smartRoutingService.deleteWorkstation(ws.getId());
        }
        endpointPolicy.updateDefaultEndpoint(GLOBAL_DEFAULT);
        endpointPolicy.putChannelEndpoint(CHANNEL_A, CHANNEL_A_DEFAULT);

        colleagueWs = smartRoutingService.saveWorkstation(
            null,
            "联调同事A",
            COLLEAGUE_IP,
            CHANNEL_A,
            COLLEAGUE_CALLBACK,
            true,
            true,
            "页面发起测试工作站"
        );
    }

    @AfterEach
    void tearDown() {
        DevLaneContext.clear();
    }

    @Test
    void publicControlDirectDownlinkRespectsAutoVsDefaultChannelAndDynamicReResolution() throws Exception {
        LocalDate bizDate = businessDateProvider.currentDate();
        String ccm001Body = "{"
            + "\"messageCode\":\"CCM.001.002\","
            + "\"targetChannelCode\":\"" + CHANNEL_A + "\","
            + "\"businessDays\":[{\"date\":\"" + bizDate + "\",\"holidayMark\":\"0\"}]"
            + "}";

        // 1. AUTO 模式（不带请求头）：页面发起自动染色并投递至同事 A 工作站
        MvcResult autoRes = mockMvc.perform(post("/api/public-control/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .content(ccm001Body)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();
        long autoMsgId = objectMapper.readTree(autoRes.getResponse().getContentAsString())
            .path("messageInstanceId").asLong();
        List<DownlinkTaskRecord> autoTasks = downlinkMapper.findTasksByMessageInstanceId(autoMsgId);
        assertThat(autoTasks).hasSize(1);
        assertThat(autoTasks.get(0).getEndpointUrl()).isEqualTo(COLLEAGUE_CALLBACK);
        assertThat(autoTasks.get(0).getRouteMatchType()).isEqualTo("LINEAGE");
        assertThat(routingMapper.findRecentLineages(20)).isNotEmpty();

        // 2. 清空血缘后，改用 DEFAULT_CHANNEL 模式：跳过血缘写入且投递至渠道默认地址
        smartRoutingService.clearAllLineages();
        MvcResult defaultRes = mockMvc.perform(post("/api/public-control/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .header(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL)
                .content(ccm001Body)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();
        long defaultMsgId = objectMapper.readTree(defaultRes.getResponse().getContentAsString())
            .path("messageInstanceId").asLong();

        // 不应产生任何血缘染色记录
        assertThat(routingMapper.findRecentLineages(20)).isEmpty();

        List<DownlinkTaskRecord> defaultTasks = downlinkMapper.findTasksByMessageInstanceId(defaultMsgId);
        assertThat(defaultTasks).hasSize(1);
        DownlinkTaskRecord defaultTask = defaultTasks.get(0);
        assertThat(defaultTask.getEndpointUrl()).isEqualTo(CHANNEL_A_DEFAULT);
        assertThat(defaultTask.getRouteMatchType()).isEqualTo(DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL);
        assertThat(defaultTask.getRouteMatchLabel()).contains("页面指定默认渠道").contains(CHANNEL_A);
        assertThat(defaultTask.getRouteOverrideUrl()).isEqualTo(DownlinkSmartRoutingService.OVERRIDE_DEFAULT_CHANNEL);

        // 3. 动态重解析验证（模拟 OutboxDispatcher 异步发送前更新渠道默认地址）
        endpointPolicy.putChannelEndpoint(CHANNEL_A, CHANNEL_A_DEFAULT_V2);
        RouteContext liveCtx = new RouteContext();
        liveCtx.setRoutingTarget(CHANNEL_A);
        liveCtx.setMessageCode("CCM.001.002");
        liveCtx.setManualOverrideUrl(defaultTask.getRouteOverrideUrl());
        ResolvedRoute liveV2 = smartRoutingService.resolveRoute(liveCtx);
        assertThat(liveV2.getEndpointUrl()).isEqualTo(CHANNEL_A_DEFAULT_V2);
        assertThat(liveV2.getMatchType()).isEqualTo(DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL);
        assertThat(liveV2.getWorkstationId()).isNull();

        // 4. 清除渠道专属地址后动态回退至全局默认
        endpointPolicy.removeChannelEndpoint(CHANNEL_A);
        ResolvedRoute liveGlobal = smartRoutingService.resolveRoute(liveCtx);
        assertThat(liveGlobal.getEndpointUrl()).isEqualTo(GLOBAL_DEFAULT);
        assertThat(liveGlobal.getMatchType()).isEqualTo(DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL);
        assertThat(liveGlobal.getMatchLabel()).contains("页面指定全局默认");
    }

    @Test
    void businessInitiationDefaultChannelModeBypassesBillClaimLineageAndPatternRules() throws Exception {
        // 同时叠加 PATTERN 规则（指向同事 A）+ 同事 A 工作站血缘
        smartRoutingService.savePatternRule(
            null,
            "CIM全量给同事A",
            CHANNEL_A,
            "CIM.*",
            "",
            colleagueWs.getId(),
            "",
            10,
            true,
            null
        );

        // 发起三合一出票（出票人为外部渠道 100000 企业，承兑人 100598，收款人 100597）
        BusinessInitiationAccount drawer = findAccount(CHANNEL_A, true);
        BusinessInitiationAccount acceptor = findAccount("100598", false);
        BusinessInitiationAccount payee = findAccount("100597", true);

        String threeInOneBody = "{"
            + "\"businessCode\":\"THREE_IN_ONE\","
            + "\"initiatorChannelCode\":\"" + drawer.getChannelCode() + "\","
            + "\"initiatorParticipantCode\":\"" + drawer.getParticipantCode() + "\","
            + "\"receiverChannelCode\":\"" + acceptor.getChannelCode() + "\","
            + "\"receiverParticipantCode\":\"" + acceptor.getParticipantCode() + "\","
            + "\"payeeChannelCode\":\"" + payee.getChannelCode() + "\","
            + "\"payeeParticipantCode\":\"" + payee.getParticipantCode() + "\","
            + "\"amount\":10000.00,"
            + "\"dueDate\":\"" + businessDateProvider.currentDate().plusMonths(3) + "\","
            + "\"splitFlag\":\"1\","
            + "\"transferabilityMark\":\"EM00\""
            + "}";

        MvcResult issueRes = mockMvc.perform(post("/api/business-initiation/three-in-one")
                .contentType(MediaType.APPLICATION_JSON)
                .header(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL)
                .content(threeInOneBody)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();

        JsonNode issueJson = objectMapper.readTree(issueRes.getResponse().getContentAsString());
        String packageNo = issueJson.path("packageNo").asText();
        assertThat(packageNo).isNotBlank();

        // 整个三合一链路不得写入同事 A 血缘
        List<DownlinkLineageRecord> lineagesAfterIssue = routingMapper.findRecentLineages(20);
        assertThat(lineagesAfterIssue).isEmpty();

        // 所有发往外部渠道 100000（6 位渠道号或 9 位参与者号）的 Outbox 均命中 UI_DEFAULT_CHANNEL，走渠道默认地址
        List<MessageRecord> issueMessages = messageMapper.findByBusinessPackageNo(packageNo);
        List<DownlinkTaskRecord> issueDownlinks = issueMessages.stream()
            .flatMap(m -> downlinkMapper.findTasksByMessageInstanceId(m.getId()).stream())
            .collect(Collectors.toList());
        assertThat(issueDownlinks).isNotEmpty();
        assertThat(issueDownlinks)
            .allSatisfy(task -> {
                assertThat(task.getEndpointUrl()).isEqualTo(CHANNEL_A_DEFAULT);
                assertThat(task.getRouteMatchType())
                    .isEqualTo(DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL);
                assertThat(task.getRouteOverrideUrl())
                    .isEqualTo(DownlinkSmartRoutingService.OVERRIDE_DEFAULT_CHANNEL);
            });

        // 给该票据包显式叠加第 1 级 BILL_CLAIM 票据认领（认领给同事 A）
        smartRoutingService.claimBillPackage(
            packageNo,
            CHANNEL_A,
            colleagueWs.getId(),
            "",
            "测试叠加认领"
        );

        // 由 100597 收款人向外部渠道 100000 企业发起背书（此时 BILL_CLAIM + PATTERN + 血缘工作站同时生效）
        Long billId = initiationService.bills(
            "ENDORSEMENT",
            payee.getChannelCode(),
            payee.getParticipantCode()
        ).stream()
            .filter(b -> packageNo.equals(b.getPackageNo()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("未找到可背书票据"))
            .getId();
        String endorseBody = "{"
            + "\"businessCode\":\"ENDORSEMENT\","
            + "\"billId\":" + billId + ","
            + "\"initiatorChannelCode\":\"" + payee.getChannelCode() + "\","
            + "\"initiatorParticipantCode\":\"" + payee.getParticipantCode() + "\","
            + "\"receiverChannelCode\":\"" + drawer.getChannelCode() + "\","
            + "\"receiverParticipantCode\":\"" + drawer.getParticipantCode() + "\""
            + "}";
        MvcResult endorseRes = mockMvc.perform(post("/api/business-initiation")
                .contentType(MediaType.APPLICATION_JSON)
                .header(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL)
                .content(endorseBody)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();

        JsonNode endorseJson = objectMapper.readTree(endorseRes.getResponse().getContentAsString());
        String endorseTraceId = endorseJson.path("traceId").asText();
        List<MessageRecord> endorseMessages = messageMapper.findByCorrelationId(endorseTraceId);
        List<DownlinkTaskRecord> endorseOutboxes = endorseMessages.stream()
            .flatMap(m -> downlinkMapper.findTasksByMessageInstanceId(m.getId()).stream())
            .collect(Collectors.toList());
        assertThat(endorseOutboxes).isNotEmpty();
        assertThat(endorseOutboxes).allSatisfy(task -> {
            assertThat(task.getEndpointUrl()).isEqualTo(CHANNEL_A_DEFAULT);
            assertThat(task.getRouteMatchType())
                .isEqualTo(DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL);
        });
        // 依然没有写入血缘
        assertThat(routingMapper.findRecentLineages(20)).isEmpty();

        // 报文查询页支持按 UI_DEFAULT_CHANNEL 筛选
        MvcResult queryRes = mockMvc.perform(get("/api/messages/page")
                .param("routeMatchType", DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL)
                .param("size", "20"))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(objectMapper.readTree(queryRes.getResponse().getContentAsString()).path("items").size())
            .isGreaterThanOrEqualTo(1);
    }

    @Test
    void broadcastFanOutInDefaultChannelModeBypassesChannelPatternRules() throws Exception {
        // 给外部渠道 100000 配一条通配 CCM.* 分流规则指向同事 A
        smartRoutingService.savePatternRule(
            null,
            "CCM全量给同事A",
            CHANNEL_A,
            "CCM.*",
            "",
            colleagueWs.getId(),
            "",
            10,
            true,
            null
        );

        String ccm014Body = "{"
            + "\"messageCode\":\"CCM.014.002\","
            + "\"statusType\":\"FA01\","
            + "\"notifiedChannelCodes\":[\"" + CHANNEL_A + "\"]"
            + "}";
        MvcResult res = mockMvc.perform(post("/api/public-control/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .header(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL)
                .content(ccm014Body)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();
        long msgId = objectMapper.readTree(res.getResponse().getContentAsString())
            .path("messageInstanceId").asLong();
        List<DownlinkTaskRecord> fanOutTasks = downlinkMapper.findTasksByMessageInstanceId(msgId);
        assertThat(fanOutTasks).isNotEmpty();
        DownlinkTaskRecord channelATask = fanOutTasks.stream()
            .filter(t -> CHANNEL_A.equals(t.getTargetParticipantCode()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("未找到渠道 100000 的广播扇出任务"));
        assertThat(channelATask.getEndpointUrl()).isEqualTo(CHANNEL_A_DEFAULT);
        assertThat(channelATask.getRouteMatchType())
            .isEqualTo(DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL);
        assertThat(routingMapper.findRecentLineages(20)).isEmpty();
    }

    @Test
    void inboundExchangeEndpointIgnoresUiRouteModeHeaderToProtectLocalSystemDebugging() throws Exception {
        String msgId = messageIdService.nextChannelMessageId(CHANNEL_A, "000000000");
        String creDtTm = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").format(LocalDateTime.now());
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<Document><MainBody>"
            + "<MsgId><Id>" + msgId + "</Id><CreDtTm>" + creDtTm + "</CreDtTm></MsgId>"
            + "<MbrId>" + CHANNEL_A + "</MbrId>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        byte[] payload = wrapTransport("PKM.001.001", CHANNEL_A, msgId, xml);

        MvcResult res = mockMvc.perform(post("/exchange/inbound")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL)
                .content(payload)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();

        String traceId = objectMapper.readTree(res.getResponse().getContentAsString()).path("traceId").asText();
        List<MessageRecord> conv = messageMapper.findByCorrelationId(traceId);
        MessageRecord pkm002 = conv.stream()
            .filter(m -> "PKM.002.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("未找到 PKM.002.001 应答"));

        // /exchange/inbound 忽略页面请求头：正常染色并回推至同事 A 工作站
        assertThat(routingMapper.findRecentLineages(20)).isNotEmpty();
        List<DownlinkTaskRecord> tasks = downlinkMapper.findTasksByMessageInstanceId(pkm002.getId());
        assertThat(tasks).hasSize(1);
        assertThat(tasks.get(0).getEndpointUrl()).isEqualTo(COLLEAGUE_CALLBACK);
        assertThat(tasks.get(0).getRouteMatchType()).isEqualTo("LINEAGE");
    }

    @Test
    void manualReassignAndClearOverrideWorkCleanlyOnUiDefaultChannelOutbox() throws Exception {
        LocalDate bizDate = businessDateProvider.currentDate();
        String ccm001Body = "{"
            + "\"messageCode\":\"CCM.001.002\","
            + "\"targetChannelCode\":\"" + CHANNEL_A + "\","
            + "\"businessDays\":[{\"date\":\"" + bizDate + "\",\"holidayMark\":\"0\"}]"
            + "}";

        MvcResult res = mockMvc.perform(post("/api/public-control/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .header(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL)
                .content(ccm001Body)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();
        long msgId = objectMapper.readTree(res.getResponse().getContentAsString())
            .path("messageInstanceId").asLong();
        DownlinkTaskRecord task = downlinkMapper.findTasksByMessageInstanceId(msgId).get(0);
        assertThat(task.getRouteOverrideUrl()).isEqualTo(DownlinkSmartRoutingService.OVERRIDE_DEFAULT_CHANNEL);

        // 单条人工改派到指定地址
        String manualUrl = "http://10.99.9.9:19090/manual-cb";
        DownlinkTaskRecord reassigned = downlinkManagementService.reassignAndResend(
            task.getId(), manualUrl, "临时调试机", "人工改派测试"
        );
        assertThat(reassigned.getRouteOverrideUrl()).isEqualTo(manualUrl);
        assertThat(reassigned.getRouteMatchType()).isEqualTo("MANUAL_OVERRIDE");

        // 清除人工改派后恢复自动路由
        DownlinkTaskRecord cleared = downlinkManagementService.reassignAndResend(
            task.getId(), "", null, "恢复自动路由"
        );
        assertThat(cleared.getRouteOverrideUrl()).isNull();
        DownlinkTaskRecord reloaded = downlinkMapper.findTaskById(task.getId());
        assertThat(reloaded.getRouteOverrideUrl()).isNull();
    }

    @Test
    void colleagueIsolationEnsuresDefaultChannelHeaderOnlyAffectsCurrentBrowserUser() throws Exception {
        String colleagueBIp = "10.88.2.20";
        String colleagueBCallback = "http://10.88.2.20:18080/cpes/downlink";
        smartRoutingService.saveWorkstation(
            null,
            "联调同事B",
            colleagueBIp,
            CHANNEL_A,
            colleagueBCallback,
            true,
            true,
            "隔离测试工作站B"
        );

        LocalDate bizDate = businessDateProvider.currentDate();
        String ccm001Body = "{"
            + "\"messageCode\":\"CCM.001.002\","
            + "\"targetChannelCode\":\"" + CHANNEL_A + "\","
            + "\"businessDays\":[{\"date\":\"" + bizDate + "\",\"holidayMark\":\"0\"}]"
            + "}";

        // 同事 A 开启「统一默认渠道」：走渠道默认地址且不写血缘
        MvcResult resA = mockMvc.perform(post("/api/public-control/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .header(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL)
                .content(ccm001Body)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();
        long msgIdA = objectMapper.readTree(resA.getResponse().getContentAsString())
            .path("messageInstanceId").asLong();
        DownlinkTaskRecord taskA = downlinkMapper.findTasksByMessageInstanceId(msgIdA).get(0);
        assertThat(taskA.getEndpointUrl()).isEqualTo(CHANNEL_A_DEFAULT);
        assertThat(taskA.getRouteMatchType()).isEqualTo(DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL);
        assertThat(routingMapper.findRecentLineages(20)).isEmpty();

        // 同事 B 保持默认 AUTO（无请求头）：完全不受同事 A 影响，走同事 B 个人工作站并仅写入同事 B 血缘
        MvcResult resB = mockMvc.perform(post("/api/public-control/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .content(ccm001Body)
                .with(req -> {
                    req.setRemoteAddr(colleagueBIp);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();
        long msgIdB = objectMapper.readTree(resB.getResponse().getContentAsString())
            .path("messageInstanceId").asLong();
        DownlinkTaskRecord taskB = downlinkMapper.findTasksByMessageInstanceId(msgIdB).get(0);
        assertThat(taskB.getEndpointUrl()).isEqualTo(colleagueBCallback);
        assertThat(taskB.getRouteMatchType()).isEqualTo("LINEAGE");
        assertThat(routingMapper.findRecentLineages(20))
            .isNotEmpty()
            .allSatisfy(l -> assertThat(l.getWorkstationName()).isEqualTo("联调同事B"));
    }

    @Test
    void broadcastPatternEndpointAndPreCheckRespectForceDefaultChannelMode() throws Exception {
        // 仅保留全局默认、移除渠道专属，并给 100000 配一条 CCM.* 分流规则指向同事 A
        endpointPolicy.removeChannelEndpoint(CHANNEL_A);
        smartRoutingService.savePatternRule(
            null,
            "广播分流给同事A",
            CHANNEL_A,
            "CCM.*",
            "",
            colleagueWs.getId(),
            "",
            10,
            true,
            null
        );

        // 在 DEFAULT_CHANNEL 模式下发送全市场 CCM.014 广播：不应被 L3 PATTERN 规则拆出重复目标
        String ccm014Body = "{"
            + "\"messageCode\":\"CCM.014.002\","
            + "\"statusType\":\"FA01\","
            + "\"notifiedChannelCodes\":[\"" + CHANNEL_A + "\"]"
            + "}";
        MvcResult res = mockMvc.perform(post("/api/public-control/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .header(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL)
                .content(ccm014Body)
                .with(req -> {
                    req.setRemoteAddr(COLLEAGUE_IP);
                    return req;
                }))
            .andExpect(status().isOk())
            .andReturn();
        long msgId = objectMapper.readTree(res.getResponse().getContentAsString())
            .path("messageInstanceId").asLong();
        List<DownlinkTaskRecord> tasks = downlinkMapper.findTasksByMessageInstanceId(msgId);
        // 所有未配置渠道专属覆盖的外部渠道应合并去重为单条全局默认广播任务，绝不重复发两次到 GLOBAL_DEFAULT
        assertThat(tasks).hasSize(1);
        assertThat(tasks.get(0).getEndpointUrl()).isEqualTo(GLOBAL_DEFAULT);
        assertThat(tasks.get(0).getRouteMatchType())
            .isEqualTo(DownlinkSmartRoutingService.MATCH_TYPE_UI_DEFAULT_CHANNEL);

        // 前置端点门禁检查：清掉全局默认地址后，仅有同事 A 工作站/规则时，AUTO 判有地址而 DEFAULT_CHANNEL 判无地址
        endpointPolicy.updateDefaultEndpoint("");
        DevLaneContext.set(COLLEAGUE_IP, null, DevLaneContext.ROUTE_MODE_AUTO);
        assertThat(smartRoutingService.hasSmartEndpointFor(CHANNEL_A)).isTrue();
        assertThat(smartRoutingService.resolveBroadcastPatternEndpoint(CHANNEL_A, "CCM.014.002"))
            .isEqualTo(COLLEAGUE_CALLBACK);

        DevLaneContext.set(COLLEAGUE_IP, null, DevLaneContext.ROUTE_MODE_DEFAULT_CHANNEL);
        assertThat(smartRoutingService.hasSmartEndpointFor(CHANNEL_A)).isFalse();
        assertThat(smartRoutingService.hasAnySmartEndpointConfigured()).isFalse();
        assertThat(smartRoutingService.resolveBroadcastPatternEndpoint(CHANNEL_A, "CCM.014.002")).isEmpty();
    }

    private BusinessInitiationAccount findAccount(String channel, boolean enterprise) {
        return initiationService.accounts(null).stream()
            .filter(acct -> channel.equals(acct.getChannelCode()) && acct.isEnterprise() == enterprise)
            .findFirst()
            .orElseThrow(() -> new AssertionError("未找到测试账户 channel=" + channel + " enterprise=" + enterprise));
    }

    private byte[] wrapTransport(String messageCode, String senderChannel, String msgId, String xml) {
        byte[] bodyBytes = xml.getBytes(StandardCharsets.UTF_8);
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            msgId,
            senderChannel,
            "000000",
            senderChannel,
            "000000",
            "U"
        );
        return headerCodec.assemble(header, bodyBytes);
    }
}
