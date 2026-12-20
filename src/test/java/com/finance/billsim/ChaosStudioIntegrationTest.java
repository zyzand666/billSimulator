package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.ChaosRuleRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.ChaosMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.ChannelSessionService;
import com.finance.billsim.service.ChaosEngineService;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.MessageRecorder;
import com.finance.billsim.service.OutboxDispatcher;
import com.finance.billsim.service.OutboxService;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.TransportHeaderFactory;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 第二期「CPES 混沌工程故障注入台」全场景端到端集成测试。
 *
 * <p>内嵌真实本地 HTTP 回调接收桩，端到端验证：
 * <ul>
 *   <li>五重安全护栏（强制作用域、TTL 上下限与自动过期、命中上限耗尽、全局总开关、一键紧急熔断）；</li>
 *   <li>七大金融级故障原语（DELAY / REORDER / DUPLICATE / DROP_OR_FAIL / CHANNEL_STRIKE / GHOST_TIMEOUT / FORCE_REJECT）；</li>
 *   <li>跨渠道 / 跨工作站 / 跨票据包严格作用域隔离；</li>
 *   <li>实景因果泳道 {@code GET /api/messages/{id}/trace} 混沌红标准确关联。</li>
 * </ul>
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=true",
    "simulator.outbox-poll-interval-ms=600000",
    "simulator.default-response-auto-accept=true",
    "simulator.inbound-validation.require-certificate-binding=false",
    "simulator.inbound-validation.require-login=false",
    "simulator.inbound-validation.require-pkm-registration=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-chaos-p2;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class ChaosStudioIntegrationTest {
    private static final String EXT_CH_A = "100000";
    private static final String EXT_CH_B = "100777";
    private static final String PKG_TARGET = "610997700000120261206000008801";
    private static final String PKG_OTHER = "610997700000120261206000008802";

    private static HttpServer mockCallbackServer;
    private static String callbackUrlA;
    private static String callbackUrlB;
    private static final List<ReceivedCallback> receivedA = new CopyOnWriteArrayList<ReceivedCallback>();
    private static final List<ReceivedCallback> receivedB = new CopyOnWriteArrayList<ReceivedCallback>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ChaosEngineService chaosEngineService;

    @Autowired
    private ChaosMapper chaosMapper;

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxDispatcher outboxDispatcher;

    @Autowired
    private DownlinkEndpointPolicy endpointPolicy;

    @Autowired
    private DownlinkSmartRoutingService smartRoutingService;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private MessageRecorder messageRecorder;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private ChannelSessionService channelSessionService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeAll
    static void startMockCallbackServer() throws IOException {
        mockCallbackServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockCallbackServer.createContext("/cb/a", exchange -> handleCallback(exchange, receivedA));
        mockCallbackServer.createContext("/cb/b", exchange -> handleCallback(exchange, receivedB));
        mockCallbackServer.start();
        int port = mockCallbackServer.getAddress().getPort();
        callbackUrlA = "http://127.0.0.1:" + port + "/cb/a";
        callbackUrlB = "http://127.0.0.1:" + port + "/cb/b";
    }

    @AfterAll
    static void stopMockCallbackServer() {
        if (mockCallbackServer != null) {
            mockCallbackServer.stop(0);
        }
    }

    private static void handleCallback(HttpExchange exchange, List<ReceivedCallback> sink) throws IOException {
        byte[] body = readAllBytes(exchange.getRequestBody());
        String msgCode = "";
        if (body.length >= 64) {
            msgCode = new String(body, 44, 20, StandardCharsets.US_ASCII).trim();
        }
        String dupHeader = exchange.getRequestHeaders().getFirst("X-Simulator-Chaos-Duplicate");
        sink.add(new ReceivedCallback(msgCode, body, dupHeader, System.currentTimeMillis()));
        byte[] resp = "OK".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, resp.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(resp);
        }
    }

    private static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) >= 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    @BeforeEach
    void setUp() {
        receivedA.clear();
        receivedB.clear();
        chaosEngineService.emergencyStop();
        chaosEngineService.setGlobalEnabled(true);
        // 清理残留未发 Outbox 任务，确保每个用例独立
        jdbcTemplate.update("UPDATE sim_outbox SET send_status = 'CANCELED' WHERE send_status IN ('PENDING','RETRY_WAIT','CLAIMED')");
        ensureExternalChannelB();
        endpointPolicy.putChannelEndpoint(EXT_CH_A, callbackUrlA);
        endpointPolicy.putChannelEndpoint(EXT_CH_B, callbackUrlB);
        // 恢复渠道运行状态（防止 CHANNEL_STRIKE CCM014 遗留 FA00）
        jdbcTemplate.update("DELETE FROM sim_channel_operating_status WHERE channel_code IN (?, ?)", EXT_CH_A, EXT_CH_B);
    }

    @AfterEach
    void tearDown() {
        chaosEngineService.emergencyStop();
        chaosEngineService.setGlobalEnabled(true);
    }

    private void ensureExternalChannelB() {
        if (subjectMapper.findChannel(EXT_CH_B) == null) {
            BusinessChannelRecord ch = new BusinessChannelRecord();
            ch.setChannelCode(EXT_CH_B);
            ch.setChannelName("外部对比测试渠道777");
            ch.setChannelType("MT01");
            ch.setChannelStatus("ST01");
            ch.setSocCode("91310000CH77700001");
            ch.setClearingBankCode("100777001");
            ch.setClearingMode("CM01");
            ch.setSettlementConfirmation("SC01");
            ch.setLimitedRecourseFlag("0");
            ch.setEffectiveFrom(LocalDate.of(2025, 1, 1));
            ch.setEffectiveTo(LocalDate.of(2099, 12, 31));
            subjectMapper.insertChannel(ch);
        }
    }

    // ==================== 1. 五重安全护栏与参数校验 ====================

    @Test
    void guardrailsRejectMissingScopeInvalidTtlMaxHitsAndDirectionMismatch() throws Exception {
        // 无界全局规则 -> 400 CHAOS_SCOPE_REQUIRED
        Map<String, Object> noScope = new LinkedHashMap<String, Object>();
        noScope.put("direction", "OUTBOUND");
        noScope.put("faultType", "DELAY");
        noScope.put("ttlSeconds", 300);
        mockMvc.perform(post("/api/chaos/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(noScope)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CHAOS_SCOPE_REQUIRED"));

        // TTL < 30 -> 400 CHAOS_TTL_OUT_OF_RANGE
        Map<String, Object> shortTtl = new LinkedHashMap<String, Object>();
        shortTtl.put("direction", "OUTBOUND");
        shortTtl.put("faultType", "DELAY");
        shortTtl.put("targetChannelCode", EXT_CH_A);
        shortTtl.put("ttlSeconds", 10);
        mockMvc.perform(post("/api/chaos/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(shortTtl)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CHAOS_TTL_OUT_OF_RANGE"));

        // TTL > 1800 -> 400 CHAOS_TTL_OUT_OF_RANGE
        shortTtl.put("ttlSeconds", 3600);
        mockMvc.perform(post("/api/chaos/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(shortTtl)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CHAOS_TTL_OUT_OF_RANGE"));

        // maxHits > 100 -> 400 CHAOS_MAX_HITS_OUT_OF_RANGE
        Map<String, Object> badHits = new LinkedHashMap<String, Object>();
        badHits.put("direction", "OUTBOUND");
        badHits.put("faultType", "DELAY");
        badHits.put("targetChannelCode", EXT_CH_A);
        badHits.put("ttlSeconds", 300);
        badHits.put("maxHits", 500);
        mockMvc.perform(post("/api/chaos/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(badHits)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CHAOS_MAX_HITS_OUT_OF_RANGE"));

        // 方向与故障类型错配 -> 400 CHAOS_FAULT_DIRECTION_MISMATCH
        Map<String, Object> mismatch = new LinkedHashMap<String, Object>();
        mismatch.put("direction", "INBOUND");
        mismatch.put("faultType", "DUPLICATE");
        mismatch.put("targetChannelCode", EXT_CH_A);
        mismatch.put("ttlSeconds", 300);
        mockMvc.perform(post("/api/chaos/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mismatch)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CHAOS_FAULT_DIRECTION_MISMATCH"));
    }

    // ==================== 2. 下行 DELAY（无损延后且不死循环） ====================

    @Test
    void outboundDelayDefersOnceWithoutBurningRetryCount() throws Exception {
        createRuleViaApi("延迟演练", "OUTBOUND", "DELAY", EXT_CH_A, null, PKG_TARGET, "CIM.004.*",
            mapOf("minDelayMs", 400, "maxDelayMs", 450), 300, 5);

        OutboxRecord task = enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);

        // 第 1 次调度：命中 DELAY，无损延后，不发 HTTP，retry_count 保持 0
        outboxDispatcher.dispatch();
        assertThat(receivedA).isEmpty();
        Map<String, Object> rowAfterDefer = jdbcTemplate.queryForMap(
            "SELECT send_status, retry_count, last_error_code FROM sim_outbox WHERE id = ?", task.getId());
        assertThat(rowAfterDefer.get("send_status")).isEqualTo("PENDING");
        assertThat(((Number) rowAfterDefer.get("retry_count")).intValue()).isEqualTo(0);
        assertThat(rowAfterDefer.get("last_error_code")).isEqualTo("CHAOS_DELAY");

        // 等待延后窗口过期后再调度：不再二次延后，正常 HTTP 200 送达
        Thread.sleep(550L);
        outboxDispatcher.dispatch();
        assertThat(receivedA).hasSize(1);
        assertThat(receivedA.get(0).messageCode).isEqualTo("CIM.004.002");
        String statusAfter = jdbcTemplate.queryForObject(
            "SELECT send_status FROM sim_outbox WHERE id = ?", String.class, task.getId());
        assertThat(statusAfter).isEqualTo("SENT");
    }

    // ==================== 3. 下行 REORDER（乱序清算冲击） ====================

    @Test
    void outboundReorderHoldsCim004SoCas001ArrivesFirst() throws Exception {
        createRuleViaApi("乱序清算冲击", "OUTBOUND", "REORDER", EXT_CH_A, null, PKG_TARGET, "*",
            mapOf("holdMessageCodes", Collections.singletonList("CIM.004.*"), "holdMs", 500), 300, 5);

        // 先入队 CIM.004.002，再入队 CAS.001.002（正常情况下 CIM.004 先到）
        OutboxRecord cim004 = enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        OutboxRecord cas001 = enqueueSyntheticDownlink("CAS.001.002", EXT_CH_A, PKG_TARGET);

        // 第 1 轮调度：CIM.004 被扣留 500ms，CAS.001 抢先送达！
        outboxDispatcher.dispatch();
        assertThat(receivedA).hasSize(1);
        assertThat(receivedA.get(0).messageCode).isEqualTo("CAS.001.002");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT send_status FROM sim_outbox WHERE id = ?", String.class, cim004.getId())).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT send_status FROM sim_outbox WHERE id = ?", String.class, cas001.getId())).isEqualTo("SENT");

        // 等待 600ms 后第 2 轮调度：CIM.004 随后到达
        Thread.sleep(600L);
        outboxDispatcher.dispatch();
        assertThat(receivedA).hasSize(2);
        assertThat(receivedA.get(0).messageCode).isEqualTo("CAS.001.002");
        assertThat(receivedA.get(1).messageCode).isEqualTo("CIM.004.002");
        assertThat(receivedA.get(1).receivedAtMs).isGreaterThanOrEqualTo(receivedA.get(0).receivedAtMs);
    }

    // ==================== 4. 下行 DUPLICATE（幂等重复轰炸） ====================

    @Test
    void outboundDuplicateReplaysExactRawBytesNTimes() throws Exception {
        createRuleViaApi("幂等轰炸3连击", "OUTBOUND", "DUPLICATE", EXT_CH_A, null, PKG_TARGET, "CIM.004.*",
            mapOf("repeatCount", 3, "intervalMs", 50), 300, 5);

        OutboxRecord task = enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        outboxDispatcher.dispatch();

        assertThat(receivedA).hasSize(3);
        assertThat(receivedA.get(0).body).isEqualTo(receivedA.get(1).body);
        assertThat(receivedA.get(0).body).isEqualTo(receivedA.get(2).body);
        assertThat(receivedA.get(1).duplicateHeader).isEqualTo("2/3");
        assertThat(receivedA.get(2).duplicateHeader).isEqualTo("3/3");

        Integer attempts = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_delivery_attempt WHERE outbox_id = ?", Integer.class, task.getId());
        assertThat(attempts).isEqualTo(3);

        // 验证实景因果泳道 API 挂接了混沌红标
        mockMvc.perform(get("/api/messages/" + task.getMessageInstanceId() + "/trace"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.hasChaosInjection").value(true))
            .andExpect(jsonPath("$.summary.chaosHitCount").value(1))
            .andExpect(jsonPath("$.steps[0].chaosEvents[0].faultType").value("DUPLICATE"));
    }

    // ==================== 5. 下行 DROP_OR_FAIL（瞬断重试后恢复） ====================

    @Test
    void outboundDropOrFailFailsFirstNTimesThenDeliversSuccessfully() throws Exception {
        createRuleViaApi("瞬断抖动2次后恢复", "OUTBOUND", "DROP_OR_FAIL", EXT_CH_A, null, PKG_TARGET, "*",
            mapOf("failTimes", 2, "httpStatus", 502), 300, 10);

        OutboxRecord task = enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);

        // 第 1 次：模拟 HTTP 502 失败 -> RETRY_WAIT
        outboxDispatcher.dispatch();
        assertThat(receivedA).isEmpty();
        Map<String, Object> r1 = jdbcTemplate.queryForMap(
            "SELECT send_status, retry_count, last_error_code FROM sim_outbox WHERE id = ?", task.getId());
        assertThat(r1.get("send_status")).isEqualTo("RETRY_WAIT");
        assertThat(((Number) r1.get("retry_count")).intValue()).isEqualTo(1);
        assertThat(r1.get("last_error_code")).isEqualTo("CHAOS_HTTP_502");

        // 拨回 next_retry_at 立即触发第 2 次：仍模拟 HTTP 502 失败
        jdbcTemplate.update("UPDATE sim_outbox SET next_retry_at = ? WHERE id = ?",
            LocalDateTime.now().minusSeconds(1), task.getId());
        outboxDispatcher.dispatch();
        assertThat(receivedA).isEmpty();
        Integer retry2 = jdbcTemplate.queryForObject(
            "SELECT retry_count FROM sim_outbox WHERE id = ?", Integer.class, task.getId());
        assertThat(retry2).isEqualTo(2);

        // 第 3 次：放行，真实 HTTP 200 送达并置 SENT
        jdbcTemplate.update("UPDATE sim_outbox SET next_retry_at = ? WHERE id = ?",
            LocalDateTime.now().minusSeconds(1), task.getId());
        outboxDispatcher.dispatch();
        assertThat(receivedA).hasSize(1);
        String finalStatus = jdbcTemplate.queryForObject(
            "SELECT send_status FROM sim_outbox WHERE id = ?", String.class, task.getId());
        assertThat(finalStatus).isEqualTo("SENT");
    }

    // ==================== 6. 下行 CHANNEL_STRIKE（CCM.007 强退 & CCM.014 故障） ====================

    @Test
    void outboundChannelStrikeTriggersCcm007ForceLogoutAndCcm014FaultWithoutRecursion() throws Exception {
        // 先让 EXT_CH_A 处于已登录状态
        jdbcTemplate.update("DELETE FROM sim_channel_session WHERE channel_code = ?", EXT_CH_A);
        jdbcTemplate.update(
            "INSERT INTO sim_channel_session (id, channel_code, participant_code, session_status, last_action, login_at, system_date, system_status, version_no, created_at, updated_at) "
                + "VALUES (?, ?, ?, 'LOGGED_IN', 'TM00', CURRENT_TIMESTAMP, ?, 'SS00', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            990001L, EXT_CH_A, "000000000", businessDateProvider.currentDate()
        );
        assertThat(channelSessionService.isLoggedIn(EXT_CH_A)).isTrue();

        // 6a. CCM007 强退突袭
        createRuleViaApi("强退突袭", "OUTBOUND", "CHANNEL_STRIKE", EXT_CH_A, null, null, "CIM.004.*",
            mapOf("strikeType", "CCM007_FORCE_LOGOUT", "afterHitCount", 1), 300, 3);

        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        outboxDispatcher.dispatch();

        assertThat(channelSessionService.isLoggedIn(EXT_CH_A)).isFalse();
        String sessionStatus = jdbcTemplate.queryForObject(
            "SELECT session_status FROM sim_channel_session WHERE channel_code = ?", String.class, EXT_CH_A);
        assertThat(sessionStatus).isEqualTo("FORCED_OUT");

        // 6b. 切换为 CCM014 故障突袭
        chaosEngineService.emergencyStop();
        createRuleViaApi("故障突袭", "OUTBOUND", "CHANNEL_STRIKE", EXT_CH_A, null, null, "CIM.004.*",
            mapOf("strikeType", "CCM014_FAULT", "afterHitCount", 1), 300, 3);

        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        outboxDispatcher.dispatch();

        String opStatus = jdbcTemplate.queryForObject(
            "SELECT mem_sys_status FROM sim_channel_operating_status WHERE channel_code = ?",
            String.class, EXT_CH_A);
        assertThat(opStatus).isEqualTo("FA00");
    }

    // ==================== 7. 上行 GHOST_TIMEOUT（真实落库 + 延迟返回 504） ====================

    @Test
    void inboundGhostTimeoutCommitsBillAndReturnsHttp504WithTraceBadge() throws Exception {
        String senderChannel = properties.getParticipantA().getChannelCode();
        createRuleViaApi("上行假超时", "INBOUND", "GHOST_TIMEOUT", senderChannel, null, null, "NES.001.*",
            mapOf("delayMs", 250, "returnHttpStatus", 504), 300, 3);

        long beforeBills = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill", Long.class);
        byte[] nes001 = buildIssueRegistrationBytes();

        long startMs = System.currentTimeMillis();
        MvcResult res = mockMvc.perform(post("/exchange/inbound")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(nes001))
            .andExpect(status().isGatewayTimeout())
            .andExpect(jsonPath("$.code").value("CHAOS_GHOST_TIMEOUT"))
            .andExpect(jsonPath("$.chaosInjected").value(true))
            .andExpect(jsonPath("$.committedMessageInstanceId").isNumber())
            .andReturn();
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isGreaterThanOrEqualTo(200L);

        // 验证业务数据确实已提交落库！
        long afterBills = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill", Long.class);
        assertThat(afterBills).isEqualTo(beforeBills + 1);

        Map<?, ?> body = objectMapper.readValue(res.getResponse().getContentAsString(), Map.class);
        long committedMsgId = ((Number) body.get("committedMessageInstanceId")).longValue();

        // 验证实景因果泳道准确标注 GHOST_TIMEOUT 红标
        mockMvc.perform(get("/api/messages/" + committedMsgId + "/trace"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.hasChaosInjection").value(true))
            .andExpect(jsonPath("$.steps[0].chaosEvents[0].faultType").value("GHOST_TIMEOUT"));
    }

    // ==================== 8. 上行 FORCE_REJECT（CIM001 拒绝 + HTTP 400 双模） ====================

    @Test
    void inboundForceRejectSupportsCim001RejectAndHttp400WithoutMutatingBills() throws Exception {
        String senderChannel = properties.getParticipantA().getChannelCode();
        long beforeBills = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill", Long.class);

        // 8a. CIM001_REJECT 模式：返回 REJECTED、生成失败 CIM.001、不落票据
        createRuleViaApi("强制业务拒收", "INBOUND", "FORCE_REJECT", senderChannel, null, null, "NES.001.*",
            mapOf("errorCode", "PE999001", "errorMessage", "混沌强制拒收测试", "rejectMode", "CIM001_REJECT"),
            300, 5);

        MvcResult r1 = mockMvc.perform(post("/exchange/inbound")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(buildIssueRegistrationBytes()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andReturn();
        Map<?, ?> r1Body = objectMapper.readValue(r1.getResponse().getContentAsString(), Map.class);
        long rejectedMsgId = ((Number) r1Body.get("messageInstanceId")).longValue();

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill", Long.class)).isEqualTo(beforeBills);
        mockMvc.perform(get("/api/messages/" + rejectedMsgId + "/trace"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.hasChaosInjection").value(true))
            .andExpect(jsonPath("$.steps[0].chaosEvents[0].faultType").value("FORCE_REJECT"));

        // 8b. HTTP_400 模式：直接返回 HTTP 400 错误体，不落业务票据
        chaosEngineService.emergencyStop();
        createRuleViaApi("强制HTTP400阻断", "INBOUND", "FORCE_REJECT", senderChannel, null, null, "NES.001.*",
            mapOf("errorCode", "PE999400", "errorMessage", "协议层直拒测试", "rejectMode", "HTTP_400"),
            300, 5);

        mockMvc.perform(post("/exchange/inbound")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(buildIssueRegistrationBytes()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PE999400"))
            .andExpect(jsonPath("$.chaosInjected").value(true));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill", Long.class)).isEqualTo(beforeBills);
    }

    // ==================== 9. 跨渠道 / 跨工作站 / 跨票包严格隔离 ====================

    @Test
    void scopeIsolationPreventsCrossChannelPackageAndWorkstationBleed() throws Exception {
        // 创建仅针对 EXT_CH_B + PKG_OTHER 的 DUPLICATE 规则
        createRuleViaApi("隔离规则B", "OUTBOUND", "DUPLICATE", EXT_CH_B, null, PKG_OTHER, "*",
            mapOf("repeatCount", 3, "intervalMs", 10), 300, 10);

        // 发往 EXT_CH_A + PKG_TARGET 的报文绝不应被命中
        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        // 发往 EXT_CH_B + PKG_TARGET 的报文（票包不匹配）绝不应被命中
        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_B, PKG_TARGET);
        // 发往 EXT_CH_B + PKG_OTHER 的报文应准确命中（收到 3 次）
        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_B, PKG_OTHER);

        outboxDispatcher.dispatch();

        assertThat(receivedA).hasSize(1);
        assertThat(receivedB).hasSize(4); // 1 次未命中(PKG_TARGET) + 3 次命中(PKG_OTHER)

        // 工作站作用域隔离验证
        chaosEngineService.emergencyStop();
        receivedA.clear();
        DevWorkstationRecord ws1 = smartRoutingService.saveWorkstation(
            null, "混沌隔离工作站1", "10.99.1.1", EXT_CH_A, callbackUrlA, true, true, "测试1");
        smartRoutingService.claimBillPackage(PKG_TARGET, EXT_CH_A, ws1.getId(), "", "认领测试");

        createRuleViaApi("仅命中工作站1", "OUTBOUND", "DUPLICATE", null, ws1.getId(), null, "*",
            mapOf("repeatCount", 2, "intervalMs", 10), 300, 10);

        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET); // 走工作站 1 -> 命中 x2
        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_OTHER);  // 不走工作站 1 -> 正常 x1
        outboxDispatcher.dispatch();
        assertThat(receivedA).hasSize(3);
    }

    // ==================== 10. TTL 过期、命中上限耗尽、全局开关与一键熔断 ====================

    @Test
    void lifecycleCoversExhaustionTtlExpiryGlobalSwitchAndEmergencyStop() throws Exception {
        // 10a. maxHits = 1 自动耗尽 -> EXHAUSTED
        long ruleId1 = createRuleViaApi("单次命中熔断", "OUTBOUND", "DUPLICATE", EXT_CH_A, null, PKG_TARGET, "*",
            mapOf("repeatCount", 2, "intervalMs", 10), 300, 1);
        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        outboxDispatcher.dispatch();
        assertThat(receivedA).hasSize(2);
        ChaosRuleRecord after1 = chaosMapper.findRuleById(ruleId1);
        assertThat(after1.getRuleStatus()).isEqualTo("EXHAUSTED");
        assertThat(after1.getHitCount()).isEqualTo(1);

        // 第 2 条报文不再命中已耗尽规则
        receivedA.clear();
        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        outboxDispatcher.dispatch();
        assertThat(receivedA).hasSize(1);

        // 10b. TTL 到期自动熔断 -> EXPIRED
        long ruleId2 = createRuleViaApi("TTL到期测试", "OUTBOUND", "DUPLICATE", EXT_CH_A, null, PKG_TARGET, "*",
            mapOf("repeatCount", 2, "intervalMs", 10), 60, 5);
        jdbcTemplate.update("UPDATE sim_chaos_rule SET expires_at = ? WHERE id = ?",
            LocalDateTime.now().minusSeconds(5), ruleId2);
        int expiredCount = chaosEngineService.expireDueRulesNow();
        assertThat(expiredCount).isGreaterThanOrEqualTo(1);
        assertThat(chaosMapper.findRuleById(ruleId2).getRuleStatus()).isEqualTo("EXPIRED");

        // 10c. 全局总开关暂停与一键紧急熔断
        long ruleId3 = createRuleViaApi("总开关测试", "OUTBOUND", "DUPLICATE", EXT_CH_A, null, PKG_TARGET, "*",
            mapOf("repeatCount", 2, "intervalMs", 10), 300, 5);
        mockMvc.perform(put("/api/chaos/global-enabled")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.globalEnabled").value(false))
            .andExpect(jsonPath("$.effectiveActiveCount").value(0));

        receivedA.clear();
        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        outboxDispatcher.dispatch();
        assertThat(receivedA).hasSize(1); // 总开关关闭时完全旁路

        mockMvc.perform(put("/api/chaos/global-enabled")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.globalEnabled").value(true));

        mockMvc.perform(post("/api/chaos/emergency-stop"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stoppedCount").value(1))
            .andExpect(jsonPath("$.activeRuleCount").value(0));
        assertThat(chaosMapper.findRuleById(ruleId3).getRuleStatus()).isEqualTo("DISABLED");
    }

    // ==================== 11. 管理端查询、单条停用与事件分页 API ====================

    @Test
    void managementRestApisReturnOverviewOptionsRulesAndEvents() throws Exception {
        long ruleId = createRuleViaApi("API综合检查", "OUTBOUND", "DUPLICATE", EXT_CH_A, null, PKG_TARGET, "CIM.*",
            mapOf("repeatCount", 2, "intervalMs", 10), 300, 5);

        mockMvc.perform(get("/api/chaos/overview"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.activeRuleCount").value(1))
            .andExpect(jsonPath("$.presets.length()").value(6));

        mockMvc.perform(get("/api/chaos/options"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.channels").isArray())
            .andExpect(jsonPath("$.workstations").isArray());

        mockMvc.perform(get("/api/chaos/rules").param("ruleStatus", "ACTIVE").param("targetChannelCode", EXT_CH_A))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(ruleId));

        enqueueSyntheticDownlink("CIM.004.002", EXT_CH_A, PKG_TARGET);
        outboxDispatcher.dispatch();

        mockMvc.perform(get("/api/chaos/events").param("ruleId", String.valueOf(ruleId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].faultType").value("DUPLICATE"));

        mockMvc.perform(post("/api/chaos/rules/" + ruleId + "/disable"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ruleStatus").value("DISABLED"));
    }

    // ==================== 辅助方法 ====================

    private long createRuleViaApi(
        String name,
        String direction,
        String faultType,
        String channelCode,
        Long workstationId,
        String packageNo,
        String pattern,
        Map<String, Object> config,
        int ttlSeconds,
        int maxHits
    ) throws Exception {
        Map<String, Object> req = new LinkedHashMap<String, Object>();
        req.put("ruleName", name);
        req.put("direction", direction);
        req.put("faultType", faultType);
        req.put("targetChannelCode", channelCode);
        req.put("targetWorkstationId", workstationId);
        req.put("targetPackageNo", packageNo);
        req.put("messageCodePattern", pattern);
        req.put("config", config);
        req.put("ttlSeconds", ttlSeconds);
        req.put("maxHits", maxHits);
        MvcResult result = mockMvc.perform(post("/api/chaos/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ruleStatus").value("ACTIVE"))
            .andReturn();
        Map<?, ?> body = objectMapper.readValue(result.getResponse().getContentAsString(), Map.class);
        return ((Number) body.get("id")).longValue();
    }

    private byte[] buildIssueRegistrationBytes() {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDate issueDate = businessDateProvider.currentDate();
        LocalDate dueDate = issueDate.plusMonths(6);
        DateTimeFormatter dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        DateTimeFormatter dtFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + dtFmt.format(LocalDateTime.now()) + "</CreDtTm></MsgId>"
            + "<DwrInf>" + SampleParticipantXml.enterprise(properties.getParticipantA().getChannelCode(), "A-CORP") + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + dateFmt.format(issueDate) + "</Dt><BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf><CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType><CdSource>CS02</CdSource>"
            + "<IssDt>" + dateFmt.format(issueDate) + "</IssDt><DueDt>" + dateFmt.format(dueDate) + "</DueDt></DraftInf>"
            + "<AcptPsnInf>" + SampleParticipantXml.direct(
                properties.getParticipantB().getChannelCode(),
                properties.getParticipantB().getParticipantCode()) + "</AcptPsnInf>"
            + "<PyeeInf>" + SampleParticipantXml.enterprise(properties.getParticipantB().getChannelCode(), "B-CORP") + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.001.001",
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            properties.getParticipantB().getChannelCode(),
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }

    private OutboxRecord enqueueSyntheticDownlink(String messageCode, String receiverChannel, String packageNo) {
        String msgId = messageIdService.nextExchangeMessageId();
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><MsgId><Id>"
            + msgId + "</Id></MsgId><CdInf><CdNo>" + packageNo + "</CdNo></CdInf></MainBody></Document>";
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            msgId,
            properties.getExchangeChannelCode(),
            receiverChannel,
            properties.getExchangeChannelCode(),
            receiverChannel,
            "D"
        );
        byte[] raw = headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8));
        MessageRecord msg = new MessageRecord();
        msg.setMessageId(msgId);
        msg.setCorrelationId(UUID.randomUUID().toString());
        msg.setMessageCode(messageCode);
        msg.setMessageVersion("001");
        msg.setDirection("D");
        msg.setLogicalDirection("EX_TO_A");
        msg.setTransportMessageId(header.getTransportMessageId());
        msg.setTransportReferenceId(header.getTransportReferenceId());
        msg.setSenderParticipantCode("000000000");
        msg.setReceiverParticipantCode(receiverChannel);
        msg.setSenderChannelCode("000000");
        msg.setReceiverChannelCode(receiverChannel);
        msg.setBusinessPackageNo(packageNo);
        msg.setMessageOrigin("EXCHANGE");
        msg.setProcessingStatus("GENERATED");
        msg.setVersionNo(0L);
        LocalDateTime now = LocalDateTime.now();
        msg.setCreatedAt(now);
        msg.setUpdatedAt(now);
        messageMapper.insert(msg);

        // 写入原始载荷字节，使 OutboxDispatcher 可以直接投递
        MessagePayloadRecord payloadRecord = new MessagePayloadRecord();
        payloadRecord.setMessageInstanceId(msg.getId());
        payloadRecord.setRawTransportBytes(raw);
        payloadRecord.setRawHeader(new String(raw, 0, 191, StandardCharsets.US_ASCII));
        payloadRecord.setRawXml(xml);
        payloadRecord.setNormalizedXml(xml);
        payloadRecord.setBodyLength(xml.getBytes(StandardCharsets.UTF_8).length);
        payloadRecord.setBodySha256(header.getBodyChecksum());
        payloadRecord.setSignatureResult("SIGNED_SM2");
        payloadRecord.setEncryptionResult("NONE");
        messageMapper.insertPayload(payloadRecord);
        return outboxService.enqueueToA(msg, 1);
    }

    private static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return m;
    }

    private static final class ReceivedCallback {
        private final String messageCode;
        private final byte[] body;
        private final String duplicateHeader;
        private final long receivedAtMs;

        private ReceivedCallback(String messageCode, byte[] body, String duplicateHeader, long receivedAtMs) {
            this.messageCode = messageCode;
            this.body = body;
            this.duplicateHeader = duplicateHeader;
            this.receivedAtMs = receivedAtMs;
        }
    }
}
