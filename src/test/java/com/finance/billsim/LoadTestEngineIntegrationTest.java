package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.LoadTestItemRecord;
import com.finance.billsim.persistence.mapper.LoadTestMapper;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.TransportMessage;
import com.finance.billsim.service.LoadTestEngineService;
import com.finance.billsim.web.LoadTestRequest;
import com.finance.billsim.web.LoadTestSinkConfigRequest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 批量压测造票与下行洪峰发射器端到端集成测试。
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "simulator.outbox-enabled=false",
        "simulator.default-response-auto-accept=true",
        "simulator.inbound-validation.require-certificate-binding=true",
        "simulator.inbound-validation.require-login=true",
        "simulator.inbound-validation.require-pkm-registration=true",
        "spring.datasource.url=jdbc:h2:mem:billsim-load-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
    }
)
class LoadTestEngineIntegrationTest {

    @LocalServerPort
    private int serverPort;

    @Autowired
    private LoadTestEngineService loadTestEngineService;

    @Autowired
    private LoadTestMapper loadTestMapper;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SimulatorProperties properties;

    private HttpServer mockReceiver;
    private String mockReceiverUrl;
    private final CopyOnWriteArrayList<byte[]> receivedPayloads = new CopyOnWriteArrayList<byte[]>();
    private final AtomicBoolean mockFailMode = new AtomicBoolean(false);

    @BeforeEach
    void setUp() throws Exception {
        receivedPayloads.clear();
        mockFailMode.set(false);
        mockReceiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockReceiver.createContext("/downlink", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                InputStream in = exchange.getRequestBody();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int len;
                while ((len = in.read(buf)) != -1) {
                    bos.write(buf, 0, len);
                }
                receivedPayloads.add(bos.toByteArray());
                int status = mockFailMode.get() ? 503 : 200;
                byte[] resp = (status == 200 ? "OK" : "OVERLOAD").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, resp.length);
                OutputStream out = exchange.getResponseBody();
                out.write(resp);
                out.close();
            }
        });
        mockReceiver.start();
        mockReceiverUrl = "http://127.0.0.1:" + mockReceiver.getAddress().getPort() + "/downlink";

        LoadTestSinkConfigRequest sinkReset = new LoadTestSinkConfigRequest();
        sinkReset.setSimulatedDelayMs(0);
        sinkReset.setJitterMs(0);
        sinkReset.setFailureRatePercent(0);
        loadTestEngineService.updateSinkConfig(sinkReset);
        loadTestEngineService.resetSinkStats();
    }

    @AfterEach
    void tearDown() {
        if (mockReceiver != null) {
            mockReceiver.stop(0);
        }
    }

    private String localBaseUrl() {
        return "http://127.0.0.1:" + serverPort;
    }

    @Test
    @SuppressWarnings("unchecked")
    void catalogExposesDualModesAndExternalChannels() {
        Map<String, Object> catalog = loadTestEngineService.catalog(localBaseUrl());
        assertThat((List<?>) catalog.get("businessTemplates")).hasSize(6);
        assertThat((List<?>) catalog.get("burstTemplates")).hasSize(6);
        assertThat((List<?>) catalog.get("externalChannels")).isNotEmpty();
        assertThat(String.valueOf(catalog.get("localSinkUrl")))
            .endsWith("/api/load-test/sink");
    }

    @Test
    @SuppressWarnings("unchecked")
    void realBusinessBatchStagedBurstCreatesValidBillsAndDeliversAllOutboxes() throws Exception {
        LoadTestRequest req = new LoadTestRequest();
        req.setMode(LoadTestEngineService.MODE_REAL_BUSINESS);
        req.setTemplateCode(LoadTestEngineService.TPL_ENDORSE_PENDING);
        req.setFireMode(LoadTestEngineService.FIRE_STAGED_BURST);
        req.setTargetCount(3);
        req.setTargetTps(100);
        req.setConcurrency(4);
        req.setPrepareConcurrency(2);
        req.setTargetChannelCode(properties.getParticipantA().getChannelCode());
        req.setDestinationMode(LoadTestEngineService.DEST_CUSTOM_URL);
        req.setCustomEndpointUrl(mockReceiverUrl);
        req.setMinAmount(new BigDecimal("10000.00"));
        req.setMaxAmount(new BigDecimal("50000.00"));

        Map<String, Object> created = loadTestEngineService.createRun(req, localBaseUrl());
        Long runId = ((Number) ((Map<String, Object>) created.get("run")).get("id")).longValue();

        // 等待蓄水准备完成，此时停留在 READY_TO_FIRE，且外部接收端尚未收到任何包
        Map<String, Object> ready = waitForStatus(runId, "READY_TO_FIRE", 20_000L);
        Map<String, Object> readyRun = (Map<String, Object>) ready.get("run");
        assertThat(((Number) readyRun.get("preparedBills")).intValue()).isEqualTo(3);
        int preparedMessages = ((Number) readyRun.get("preparedMessages")).intValue();
        assertThat(preparedMessages).isGreaterThanOrEqualTo(3);
        assertThat(receivedPayloads).isEmpty();

        // 确认对应 sim_outbox 均处于 STAGED 蓄水态
        List<LoadTestItemRecord> readyItems = loadTestMapper.findItemsByRunAndStatus(runId, "READY");
        assertThat(readyItems).hasSize(preparedMessages);
        for (LoadTestItemRecord item : readyItems) {
            assertThat(item.getOutboxId()).isNotNull();
            String sendStatus = jdbcTemplate.queryForObject(
                "SELECT send_status FROM sim_outbox WHERE id = ?",
                String.class,
                item.getOutboxId()
            );
            assertThat(sendStatus).isEqualTo("STAGED");
        }

        // 一键开闸发射
        loadTestEngineService.fireRun(runId);
        Map<String, Object> done = waitForStatus(runId, "COMPLETED", 20_000L);
        Map<String, Object> doneRun = (Map<String, Object>) done.get("run");
        assertThat(((Number) doneRun.get("successCount")).intValue()).isEqualTo(preparedMessages);
        assertThat(((Number) doneRun.get("failedCount")).intValue()).isEqualTo(0);
        assertThat(receivedPayloads).hasSize(preparedMessages);

        // 校验每一条收到的真实下行字节均符合 191 字节头 + SHA-256 + UTF-8 XML 声明
        for (byte[] payload : receivedPayloads) {
            TransportMessage parsed = headerCodec.parse(payload);
            assertThat(parsed.getHeader().getDirection()).isEqualTo("D");
            String xml = new String(parsed.getBody(), StandardCharsets.UTF_8);
            assertThat(xml).startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document>");
        }

        // 校验 sim_outbox 状态均同步更新为 SENT
        for (LoadTestItemRecord item : readyItems) {
            String sendStatus = jdbcTemplate.queryForObject(
                "SELECT send_status FROM sim_outbox WHERE id = ?",
                String.class,
                item.getOutboxId()
            );
            assertThat(sendStatus).isEqualTo("SENT");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void realBusinessReadyHeldSyncAndPromptPaymentWorkEndToEnd() throws Exception {
        // 1) READY_HELD_SYNC：直接造出归外部持有的已承兑票据并推送终态 CIM.025
        LoadTestRequest heldReq = new LoadTestRequest();
        heldReq.setMode(LoadTestEngineService.MODE_REAL_BUSINESS);
        heldReq.setTemplateCode(LoadTestEngineService.TPL_READY_HELD_SYNC);
        heldReq.setFireMode(LoadTestEngineService.FIRE_AUTO);
        heldReq.setTargetCount(2);
        heldReq.setTargetTps(0);
        heldReq.setConcurrency(2);
        heldReq.setPrepareConcurrency(2);
        heldReq.setTargetChannelCode(properties.getParticipantA().getChannelCode());
        heldReq.setDestinationMode(LoadTestEngineService.DEST_CUSTOM_URL);
        heldReq.setCustomEndpointUrl(mockReceiverUrl);

        Map<String, Object> heldCreated = loadTestEngineService.createRun(heldReq, localBaseUrl());
        Long heldRunId = ((Number) ((Map<String, Object>) heldCreated.get("run")).get("id")).longValue();
        Map<String, Object> heldDone = waitForStatus(heldRunId, "COMPLETED", 20_000L);
        Map<String, Object> heldRun = (Map<String, Object>) heldDone.get("run");
        assertThat(((Number) heldRun.get("preparedBills")).intValue()).isEqualTo(2);
        assertThat(((Number) heldRun.get("successCount")).intValue()).isEqualTo(2);
        assertThat(receivedPayloads).hasSize(2);
        for (byte[] raw : receivedPayloads) {
            assertThat(headerCodec.parse(raw).getHeader().getMessageType()).isEqualTo("CIM.025.001");
        }

        // 2) PROMPT_PAYMENT_PENDING：商票时空折叠至今日到期并发起 NES.010 提示付款
        receivedPayloads.clear();
        LoadTestRequest promptReq = new LoadTestRequest();
        promptReq.setMode(LoadTestEngineService.MODE_REAL_BUSINESS);
        promptReq.setTemplateCode(LoadTestEngineService.TPL_PROMPT_PAYMENT);
        promptReq.setFireMode(LoadTestEngineService.FIRE_AUTO);
        promptReq.setTargetCount(1);
        promptReq.setTargetTps(0);
        promptReq.setConcurrency(2);
        promptReq.setPrepareConcurrency(1);
        promptReq.setTargetChannelCode(properties.getParticipantA().getChannelCode());
        promptReq.setDestinationMode(LoadTestEngineService.DEST_CUSTOM_URL);
        promptReq.setCustomEndpointUrl(mockReceiverUrl);

        Map<String, Object> promptCreated = loadTestEngineService.createRun(promptReq, localBaseUrl());
        Long promptRunId = ((Number) ((Map<String, Object>) promptCreated.get("run")).get("id")).longValue();
        Map<String, Object> promptDone = waitForStatus(promptRunId, "COMPLETED", 20_000L);
        Map<String, Object> promptRun = (Map<String, Object>) promptDone.get("run");
        assertThat(((Number) promptRun.get("preparedBills")).intValue()).isEqualTo(1);
        assertThat(((Number) promptRun.get("successCount")).intValue()).isGreaterThanOrEqualTo(1);
        assertThat(receivedPayloads).isNotEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void downlinkBurstMixedSupportsLocalSinkAndRetryFailed() throws Exception {
        // 先设置内置压测靶机 100% 返回 503，验证失败记录与重发闭环
        LoadTestSinkConfigRequest failCfg = new LoadTestSinkConfigRequest();
        failCfg.setSimulatedDelayMs(0);
        failCfg.setJitterMs(0);
        failCfg.setFailureRatePercent(100);
        loadTestEngineService.updateSinkConfig(failCfg);

        LoadTestRequest burstReq = new LoadTestRequest();
        burstReq.setMode(LoadTestEngineService.MODE_DOWNLINK_BURST);
        burstReq.setTemplateCode(LoadTestEngineService.TPL_BURST_MIXED);
        burstReq.setFireMode(LoadTestEngineService.FIRE_AUTO);
        burstReq.setTargetCount(20);
        burstReq.setTargetTps(200);
        burstReq.setConcurrency(8);
        burstReq.setTargetChannelCode(properties.getParticipantA().getChannelCode());
        burstReq.setDestinationMode(LoadTestEngineService.DEST_LOCAL_SINK);
        burstReq.setPersistMessages(Boolean.FALSE);
        burstReq.setPayloadKb(1);

        Map<String, Object> created = loadTestEngineService.createRun(burstReq, localBaseUrl());
        Long runId = ((Number) ((Map<String, Object>) created.get("run")).get("id")).longValue();
        Map<String, Object> firstDone = waitForStatus(runId, "COMPLETED", 20_000L);
        Map<String, Object> firstRun = (Map<String, Object>) firstDone.get("run");
        assertThat(((Number) firstRun.get("sentCount")).intValue()).isEqualTo(20);
        assertThat(((Number) firstRun.get("failedCount")).intValue()).isEqualTo(20);
        assertThat(((Number) firstRun.get("successCount")).intValue()).isEqualTo(0);

        // 恢复靶机正常（0% 失败），执行一键重发失败样本
        LoadTestSinkConfigRequest okCfg = new LoadTestSinkConfigRequest();
        okCfg.setSimulatedDelayMs(0);
        okCfg.setJitterMs(0);
        okCfg.setFailureRatePercent(0);
        loadTestEngineService.updateSinkConfig(okCfg);

        loadTestEngineService.retryFailed(runId);
        Map<String, Object> retriedDone = waitForStatus(runId, "COMPLETED", 20_000L);
        Map<String, Object> retriedRun = (Map<String, Object>) retriedDone.get("run");
        assertThat(((Number) retriedRun.get("successCount")).intValue()).isEqualTo(20);
        assertThat(((Number) retriedRun.get("failedCount")).intValue()).isEqualTo(0);

        Map<String, Object> sinkStats = loadTestEngineService.sinkSnapshot();
        assertThat(((Number) sinkStats.get("receivedCount")).longValue()).isEqualTo(40L);
        assertThat(((Number) sinkStats.get("successCount")).longValue()).isEqualTo(20L);
        // 校验重发后 preparedBills 保持不变（回归 BUG-03）
        assertThat(((Number) retriedRun.get("preparedBills")).intValue()).isEqualTo(20);
    }

    @Test
    @SuppressWarnings("unchecked")
    void commercialBillAc02TemplatesWorkEndToEnd() throws Exception {
        String[] templates = new String[] {
            LoadTestEngineService.TPL_ISSUE_DELIVERY,
            LoadTestEngineService.TPL_ENDORSE_PENDING,
            LoadTestEngineService.TPL_PROMPT_PAYMENT,
            LoadTestEngineService.TPL_READY_HELD_SYNC
        };
        for (String tpl : templates) {
            receivedPayloads.clear();
            LoadTestRequest req = new LoadTestRequest();
            req.setMode(LoadTestEngineService.MODE_REAL_BUSINESS);
            req.setTemplateCode(tpl);
            req.setFireMode(LoadTestEngineService.FIRE_AUTO);
            req.setTargetCount(1);
            req.setTargetTps(0);
            req.setConcurrency(2);
            req.setPrepareConcurrency(1);
            req.setBillType("AC02");
            req.setTargetChannelCode(properties.getParticipantA().getChannelCode());
            req.setDestinationMode(LoadTestEngineService.DEST_CUSTOM_URL);
            req.setCustomEndpointUrl(mockReceiverUrl);

            Map<String, Object> created = loadTestEngineService.createRun(req, localBaseUrl());
            Long runId = ((Number) ((Map<String, Object>) created.get("run")).get("id")).longValue();
            Map<String, Object> done = waitForStatus(runId, "COMPLETED", 20_000L);
            Map<String, Object> doneRun = (Map<String, Object>) done.get("run");
            assertThat(((Number) doneRun.get("preparedBills")).intValue()).isEqualTo(1);
            assertThat(((Number) doneRun.get("successCount")).intValue()).isGreaterThanOrEqualTo(1);
            assertThat(((Number) doneRun.get("failedCount")).intValue()).isEqualTo(0);
            assertThat(receivedPayloads).isNotEmpty();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void failedRunFreezesActualTpsAndDoubleRetryIncrementsAttemptNo() throws Exception {
        mockFailMode.set(true);
        LoadTestRequest req = new LoadTestRequest();
        req.setMode(LoadTestEngineService.MODE_REAL_BUSINESS);
        req.setTemplateCode(LoadTestEngineService.TPL_READY_HELD_SYNC);
        req.setFireMode(LoadTestEngineService.FIRE_AUTO);
        req.setTargetCount(1);
        req.setTargetTps(0);
        req.setConcurrency(1);
        req.setPrepareConcurrency(1);
        req.setTargetChannelCode(properties.getParticipantA().getChannelCode());
        req.setDestinationMode(LoadTestEngineService.DEST_CUSTOM_URL);
        req.setCustomEndpointUrl(mockReceiverUrl);

        Map<String, Object> created = loadTestEngineService.createRun(req, localBaseUrl());
        Long runId = ((Number) ((Map<String, Object>) created.get("run")).get("id")).longValue();
        Map<String, Object> firstDone = waitForStatus(runId, "COMPLETED", 20_000L);
        double tpsAtEnd = ((Number) ((Map<String, Object>) firstDone.get("run")).get("actualTps")).doubleValue();

        // 等待 400ms 后再查详情，actualTps 必须保持冻结不衰减（回归 BUG-04）
        Thread.sleep(400L);
        Map<String, Object> polled = loadTestEngineService.getRunDetail(runId);
        double tpsLater = ((Number) ((Map<String, Object>) polled.get("run")).get("actualTps")).doubleValue();
        assertThat(tpsLater).isEqualTo(tpsAtEnd);

        // 连续两次重发：第 1 次重发仍 503，第 2 次恢复 200
        loadTestEngineService.retryFailed(runId);
        Map<String, Object> secondDone = waitForStatus(runId, "COMPLETED", 20_000L);
        assertThat(((Number) ((Map<String, Object>) secondDone.get("run")).get("preparedBills")).intValue())
            .isEqualTo(1);

        mockFailMode.set(false);
        loadTestEngineService.retryFailed(runId);
        Map<String, Object> thirdDone = waitForStatus(runId, "COMPLETED", 20_000L);
        Map<String, Object> thirdRun = (Map<String, Object>) thirdDone.get("run");
        assertThat(((Number) thirdRun.get("successCount")).intValue()).isEqualTo(1);
        assertThat(((Number) thirdRun.get("failedCount")).intValue()).isEqualTo(0);
        assertThat(((Number) thirdRun.get("preparedBills")).intValue()).isEqualTo(1);

        List<LoadTestItemRecord> items = loadTestMapper.findItemsByRunAndStatus(runId, "SUCCESS");
        assertThat(items).hasSize(1);
        List<Integer> attemptNos = jdbcTemplate.queryForList(
            "SELECT attempt_no FROM sim_delivery_attempt WHERE outbox_id = ? ORDER BY id ASC",
            Integer.class,
            items.get(0).getOutboxId()
        );
        assertThat(attemptNos).containsExactly(1, 2, 3);
    }

    @Test
    @SuppressWarnings("unchecked")
    void cleanupStagedRunCancelsOutboxesAndDeletesRunRecords() throws Exception {
        LoadTestRequest req = new LoadTestRequest();
        req.setMode(LoadTestEngineService.MODE_REAL_BUSINESS);
        req.setTemplateCode(LoadTestEngineService.TPL_ISSUE_DELIVERY);
        req.setFireMode(LoadTestEngineService.FIRE_STAGED_BURST);
        req.setTargetCount(2);
        req.setTargetTps(50);
        req.setConcurrency(2);
        req.setPrepareConcurrency(2);
        req.setTargetChannelCode(properties.getParticipantA().getChannelCode());
        req.setDestinationMode(LoadTestEngineService.DEST_CUSTOM_URL);
        req.setCustomEndpointUrl(mockReceiverUrl);

        Map<String, Object> created = loadTestEngineService.createRun(req, localBaseUrl());
        Long runId = ((Number) ((Map<String, Object>) created.get("run")).get("id")).longValue();
        waitForStatus(runId, "READY_TO_FIRE", 20_000L);

        List<LoadTestItemRecord> readyItems = loadTestMapper.findItemsByRunAndStatus(runId, "READY");
        assertThat(readyItems).isNotEmpty();

        Map<String, Object> cleaned = loadTestEngineService.cleanupRun(runId);
        assertThat(((Number) cleaned.get("canceledOutboxes")).intValue()).isEqualTo(readyItems.size());
        assertThat(loadTestMapper.findRunById(runId)).isNull();

        for (LoadTestItemRecord item : readyItems) {
            String status = jdbcTemplate.queryForObject(
                "SELECT send_status FROM sim_outbox WHERE id = ?",
                String.class,
                item.getOutboxId()
            );
            assertThat(status).isEqualTo("CANCELED");
        }
    }

    @Test
    void createRunRejectsFinancialInstitutionForEnterpriseOnlyTemplateUpfront() {
        LoadTestRequest req = new LoadTestRequest();
        req.setMode(LoadTestEngineService.MODE_REAL_BUSINESS);
        req.setTemplateCode(LoadTestEngineService.TPL_ENDORSE_PENDING);
        req.setFireMode(LoadTestEngineService.FIRE_STAGED_BURST);
        req.setTargetCount(5);
        req.setTargetTps(100);
        req.setConcurrency(4);
        req.setTargetChannelCode(properties.getParticipantA().getChannelCode());
        // 使用机构参与者（非企业票据账户）发起背书造票，应在创建前立即拦截，避免后台盲跑卡 0%
        req.setTargetParticipantCode(properties.getParticipantA().getParticipantCode());
        req.setDestinationMode(LoadTestEngineService.DEST_LOCAL_SINK);

        org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> loadTestEngineService.createRun(req, localBaseUrl())
        )
            .isInstanceOf(com.finance.billsim.service.BusinessValidationException.class)
            .hasMessageContaining("企业票据账户");
    }

    @Test
    @SuppressWarnings("unchecked")
    void autoFireProgressesSmoothlyAndExposesLiveConsistentCounters() throws Exception {
        LoadTestRequest req = new LoadTestRequest();
        req.setMode(LoadTestEngineService.MODE_DOWNLINK_BURST);
        req.setTemplateCode(LoadTestEngineService.TPL_BURST_CIM001);
        req.setFireMode(LoadTestEngineService.FIRE_AUTO);
        req.setTargetCount(15);
        req.setTargetTps(0);
        req.setConcurrency(4);
        req.setTargetChannelCode(properties.getParticipantA().getChannelCode());
        req.setDestinationMode(LoadTestEngineService.DEST_CUSTOM_URL);
        req.setCustomEndpointUrl(mockReceiverUrl);
        req.setPersistMessages(Boolean.FALSE);

        Map<String, Object> created = loadTestEngineService.createRun(req, localBaseUrl());
        Long runId = ((Number) ((Map<String, Object>) created.get("run")).get("id")).longValue();

        // 轮询期间不应暴露瞬态 READY_TO_FIRE 导致前端停掉轮询
        long deadline = System.currentTimeMillis() + 20_000L;
        Map<String, Object> done = null;
        while (System.currentTimeMillis() < deadline) {
            Map<String, Object> detail = loadTestEngineService.getRunDetail(runId);
            Map<String, Object> run = (Map<String, Object>) detail.get("run");
            String status = String.valueOf(run.get("runStatus"));
            assertThat(status).isNotEqualTo("READY_TO_FIRE");
            if ("COMPLETED".equals(status)) {
                done = detail;
                break;
            }
            Thread.sleep(20L);
        }
        assertThat(done).isNotNull();
        Map<String, Object> doneRun = (Map<String, Object>) done.get("run");
        assertThat(((Number) doneRun.get("preparedBills")).intValue()).isEqualTo(15);
        assertThat(((Number) doneRun.get("preparedMessages")).intValue()).isEqualTo(15);
        assertThat(((Number) doneRun.get("prepareErrors")).intValue()).isEqualTo(0);
        assertThat(((Number) doneRun.get("sentCount")).intValue()).isEqualTo(15);
        assertThat(((Number) doneRun.get("successCount")).intValue()).isEqualTo(15);
        assertThat(receivedPayloads).hasSize(15);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> waitForStatus(Long runId, String expectedStatus, long timeoutMs)
        throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        Map<String, Object> last = null;
        while (System.currentTimeMillis() < deadline) {
            last = loadTestEngineService.getRunDetail(runId);
            Map<String, Object> run = (Map<String, Object>) last.get("run");
            String status = String.valueOf(run.get("runStatus"));
            if (expectedStatus.equals(status)) {
                return last;
            }
            if ("FAILED".equals(status) && !"FAILED".equals(expectedStatus)) {
                throw new AssertionError("Load test failed unexpectedly: " + run.get("errorMessage"));
            }
            Thread.sleep(80L);
        }
        throw new AssertionError(
            "Timed out waiting for status " + expectedStatus + ", last=" + last
        );
    }
}
