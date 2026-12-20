package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import com.finance.billsim.service.OutboxDispatcher;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 验证 V65 逐次投递地址快照、报文列表投递路由摘要与筛选、报文详情 downlinks 及链路追踪多尝试路由展示。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=true",
    "simulator.outbox-poll-interval-ms=600000",
    "spring.datasource.url=jdbc:h2:mem:billsim-route-visibility;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MessageDeliveryRouteVisibilityIntegrationTest {

    private static final String CHANNEL_A = "100001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private OutboxMapper outboxMapper;

    @Autowired
    private DownlinkMapper downlinkMapper;

    @Autowired
    private OutboxDispatcher outboxDispatcher;

    @Autowired
    private DownlinkEndpointPolicy endpointPolicy;

    @Autowired
    private DownlinkSmartRoutingService smartRoutingService;

    private HttpServer failServer;
    private HttpServer okServer;
    private String failUrl;
    private String okUrl;

    @BeforeAll
    void startServers() throws IOException {
        failServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        failServer.createContext("/cb-fail", (HttpExchange ex) -> {
            byte[] body = "rejected".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(400, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        });
        failServer.start();
        failUrl = "http://127.0.0.1:" + failServer.getAddress().getPort() + "/cb-fail";

        okServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        okServer.createContext("/cb-ok", (HttpExchange ex) -> {
            byte[] body = "accepted".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        });
        okServer.start();
        okUrl = "http://127.0.0.1:" + okServer.getAddress().getPort() + "/cb-ok";
    }

    @AfterAll
    void stopServers() {
        if (failServer != null) failServer.stop(0);
        if (okServer != null) okServer.stop(0);
    }

    @Test
    void snapshotsPerAttemptEndpointsAndExposesRoutingInMessageDetailTraceAndFilters() throws Exception {
        // 1. 先通过渠道专属回调指向 failUrl（返回 400 -> FAILED）
        endpointPolicy.putChannelEndpoint(CHANNEL_A, failUrl);

        MessageRecord msg = new MessageRecord();
        msg.setMessageCode("CIM.001.002");
        msg.setMessageVersion("002");
        msg.setDirection("D");
        msg.setLogicalDirection("EX_TO_A");
        msg.setMessageId("000000202612060000000009998887771");
        msg.setCorrelationId("CORR-ROUTE-VIS-001");
        msg.setSenderParticipantCode("000000000");
        msg.setReceiverParticipantCode("100001001");
        msg.setMessageOrigin("SIM_EXCHANGE");
        msg.setProcessingStatus("COMPLETED");
        msg.setVersionNo(0L);
        LocalDateTime now = LocalDateTime.now();
        msg.setReceivedAt(now);
        msg.setProcessedAt(now);
        msg.setCreatedAt(now);
        msg.setUpdatedAt(now);
        messageMapper.insert(msg);

        MessagePayloadRecord payload = new MessagePayloadRecord();
        payload.setMessageInstanceId(msg.getId());
        String rawHeader = String.format("%-12s%-6s%-173s", "{H:01000000", CHANNEL_A, "}");
        String rawXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody/></Document>";
        payload.setRawHeader(rawHeader);
        payload.setRawXml(rawXml);
        payload.setNormalizedXml(rawXml);
        payload.setRawTransportBytes((rawHeader + rawXml).getBytes(StandardCharsets.UTF_8));
        payload.setBodyLength(rawXml.getBytes(StandardCharsets.UTF_8).length);
        payload.setBodySha256("test-sha256");
        payload.setSignatureResult("SIGNED_SM2");
        messageMapper.insertPayload(payload);

        OutboxRecord outbox = new OutboxRecord();
        outbox.setMessageInstanceId(msg.getId());
        outbox.setTaskType("DOWNLINK_NOTICE");
        outbox.setPriority(10);
        outbox.setBusinessDate(LocalDate.of(2026, 12, 6));
        outbox.setTargetParticipantCode(CHANNEL_A);
        outbox.setTargetKind("EXTERNAL_A");
        outbox.setEndpointUrl(failUrl);
        outbox.setRouteMatchType("CHANNEL_DEFAULT");
        outbox.setRouteMatchLabel("🌐 渠道专属 (" + CHANNEL_A + ")");
        outbox.setSequenceNo(1);
        outbox.setSendStatus("PENDING");
        outbox.setScheduledAt(now.minusSeconds(5));
        outbox.setMaxRetryCount(3);
        outboxMapper.insert(outbox);

        // 2. 连续 2 次发往 failUrl 均失败（HTTP 400），验证多轮重试后改派重置 retry_count=0 的排序正确性
        outboxDispatcher.dispatch();
        // 手动重入队一次再打 failUrl，产生 attempt_no=1 和 attempt_no=2 两条失败记录
        outboxMapper.updateRouteOverrideAndRequeue(
            outbox.getId(),
            null,
            failUrl,
            "CHANNEL_DEFAULT",
            "🌐 渠道专属 (" + CHANNEL_A + ")",
            now.minusSeconds(3),
            "触发第 2 次失败尝试",
            now
        );
        outboxMapper.markRetry(
            outbox.getId(),
            1,
            now.minusSeconds(2),
            "HTTP_400",
            "rejected",
            now
        );
        outboxDispatcher.dispatch();

        List<DeliveryAttemptRecord> attemptsAfterFail = downlinkMapper.findAttempts(outbox.getId());
        assertThat(attemptsAfterFail).hasSize(2);
        assertThat(attemptsAfterFail.get(0).getAttemptNo()).isEqualTo(2);
        assertThat(attemptsAfterFail.get(0).getEndpointUrl()).isEqualTo(failUrl);
        assertThat(attemptsAfterFail.get(0).getRouteMatchType()).isEqualTo("CHANNEL_DEFAULT");
        assertThat(attemptsAfterFail.get(0).getRouteMatchLabel()).contains(CHANNEL_A);

        // 3. 人工改派给新工作站（okUrl）并重发 -> retry_count 重置为 0，新尝试 attempt_no=1 但 id 最大
        DevWorkstationRecord devWs = smartRoutingService.saveWorkstation(
            null,
            "联调小王",
            "10.88.88.88",
            CHANNEL_A,
            okUrl,
            true,
            true,
            "route visibility test"
        );
        outboxMapper.updateRouteOverrideAndRequeue(
            outbox.getId(),
            okUrl,
            okUrl,
            "MANUAL_OVERRIDE",
            "✋ 人工改派 → 联调小王",
            now.minusSeconds(1),
            "改派到联调小王重发",
            now
        );
        outboxDispatcher.dispatch();

        // 验证 3 次尝试按真实时间顺序排列（findAttempts 按 id DESC 最新在前，即使改派后 attempt_no 归 1 仍居首）
        List<DeliveryAttemptRecord> attemptsAfterSecond = downlinkMapper.findAttempts(outbox.getId());
        assertThat(attemptsAfterSecond).hasSize(3);
        assertThat(attemptsAfterSecond.get(0).getResultStatus()).isEqualTo("SUCCESS");
        assertThat(attemptsAfterSecond.get(0).getAttemptNo()).isEqualTo(1);
        assertThat(attemptsAfterSecond.get(0).getEndpointUrl()).isEqualTo(okUrl);
        assertThat(attemptsAfterSecond.get(0).getRouteMatchType()).isEqualTo("MANUAL_OVERRIDE");
        assertThat(attemptsAfterSecond.get(1).getResultStatus()).isEqualTo("FAILED");
        assertThat(attemptsAfterSecond.get(1).getAttemptNo()).isEqualTo(2);
        assertThat(attemptsAfterSecond.get(1).getEndpointUrl()).isEqualTo(failUrl);
        assertThat(attemptsAfterSecond.get(1).getRouteMatchType()).isEqualTo("CHANNEL_DEFAULT");
        assertThat(attemptsAfterSecond.get(2).getResultStatus()).isEqualTo("FAILED");
        assertThat(attemptsAfterSecond.get(2).getEndpointUrl()).isEqualTo(failUrl);

        // 4. 验证报文详情 API 返回 downlinks 及逐次 attempts 快照
        MvcResult detailRes = mockMvc.perform(get("/api/messages/" + msg.getId()))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode detailJson = objectMapper.readTree(detailRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(detailJson.path("message").path("deliveryEndpointUrl").asText()).isEqualTo(okUrl);
        assertThat(detailJson.path("message").path("deliveryRouteMatchType").asText()).isEqualTo("MANUAL_OVERRIDE");
        assertThat(detailJson.path("message").path("deliveryTargetCount").asInt()).isEqualTo(1);
        JsonNode downlinks = detailJson.path("downlinks");
        assertThat(downlinks.isArray()).isTrue();
        assertThat(downlinks).hasSize(1);
        assertThat(downlinks.get(0).path("endpointUrl").asText()).isEqualTo(okUrl);
        assertThat(downlinks.get(0).path("routeMatchType").asText()).isEqualTo("MANUAL_OVERRIDE");
        assertThat(downlinks.get(0).path("attempts")).hasSize(3);
        assertThat(downlinks.get(0).path("attempts").get(0).path("endpointUrl").asText()).isEqualTo(okUrl);
        assertThat(downlinks.get(0).path("attempts").get(1).path("endpointUrl").asText()).isEqualTo(failUrl);
        assertThat(downlinks.get(0).path("attempts").get(2).path("endpointUrl").asText()).isEqualTo(failUrl);

        // 5. 验证报文分页接口支持按当前地址、历史尝试地址与路由命中级别筛选
        MvcResult pageByCurrentUrl = mockMvc.perform(
            get("/api/messages/page")
                .param("deliveryEndpoint", "/cb-ok")
                .param("routeMatchType", "MANUAL_OVERRIDE")
        ).andExpect(status().isOk()).andReturn();
        JsonNode pageOkJson = objectMapper.readTree(pageByCurrentUrl.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(pageOkJson.path("total").asLong()).isGreaterThanOrEqualTo(1L);
        assertThat(pageOkJson.path("items").get(0).path("id").asLong()).isEqualTo(msg.getId());
        assertThat(pageOkJson.path("items").get(0).path("deliveryEndpointUrl").asText()).isEqualTo(okUrl);

        // 按历史第 1 次失败投递的 URL 关键字也能搜到该报文
        MvcResult pageByHistoricalUrl = mockMvc.perform(
            get("/api/messages/page")
                .param("deliveryEndpoint", "/cb-fail")
        ).andExpect(status().isOk()).andReturn();
        JsonNode pageHistJson = objectMapper.readTree(pageByHistoricalUrl.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(pageHistJson.path("total").asLong()).isGreaterThanOrEqualTo(1L);
        assertThat(pageHistJson.path("items").get(0).path("id").asLong()).isEqualTo(msg.getId());

        // 按不匹配的路由命中级别筛选不应命中该报文
        MvcResult pageMismatchRoute = mockMvc.perform(
            get("/api/messages/page")
                .param("messageId", msg.getMessageId())
                .param("routeMatchType", "BILL_CLAIM")
        ).andExpect(status().isOk()).andReturn();
        JsonNode pageMismatchJson = objectMapper.readTree(pageMismatchRoute.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(pageMismatchJson.path("total").asLong()).isEqualTo(0L);

        // 6. 验证链路追踪 API 返回 outbox / outboxes 及逐次 attempts 地址快照（按真实时间 id 正序）
        MvcResult traceRes = mockMvc.perform(get("/api/messages/" + msg.getId() + "/trace"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode traceJson = objectMapper.readTree(traceRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        JsonNode step = traceJson.path("steps").get(0);
        assertThat(step.path("outbox").path("endpointUrl").asText()).isEqualTo(okUrl);
        assertThat(step.path("outbox").path("routeMatchType").asText()).isEqualTo("MANUAL_OVERRIDE");
        assertThat(step.path("outboxes")).hasSize(1);
        JsonNode traceAttempts = step.path("outbox").path("attempts");
        assertThat(traceAttempts).hasSize(3);
        assertThat(traceAttempts.get(0).path("endpointUrl").asText()).isEqualTo(failUrl);
        assertThat(traceAttempts.get(0).path("routeMatchType").asText()).isEqualTo("CHANNEL_DEFAULT");
        assertThat(traceAttempts.get(1).path("endpointUrl").asText()).isEqualTo(failUrl);
        assertThat(traceAttempts.get(2).path("endpointUrl").asText()).isEqualTo(okUrl);
        assertThat(traceAttempts.get(2).path("routeMatchType").asText()).isEqualTo("MANUAL_OVERRIDE");
        assertThat(traceAttempts.get(2).path("id").asLong()).isGreaterThan(traceAttempts.get(1).path("id").asLong());
        assertThat(devWs.getId()).isNotNull();
    }
}
