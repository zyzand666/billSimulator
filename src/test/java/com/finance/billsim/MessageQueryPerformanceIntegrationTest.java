package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import com.finance.billsim.service.MessageQuerySyncService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 验证 Phase 1 + Phase 2 报文查询性能架构：
 * <ul>
 *   <li>写时物化列（event_time、收发渠道、原报文号、子票数值区间、XML 结果/子类型、广播标记、尾号反转列、Outbox 投递摘要）；</li>
 *   <li>16 槽分桶汇总表 {@code sim_message_stats} 与零 DB 水位线探针 {@code /api/messages/watermark}；</li>
 *   <li>SARGable 精确/前缀/尾号反转快查与 {@code fuzzyMatch=true} 任意子串模式；</li>
 *   <li>渠道双路 UNION 归并、Keyset 游标翻页（NEXT/PREV）、零 OFFSET 末页（LAST）与锚点直达（ANCHOR）；</li>
 *   <li>存量历史记录平滑回填与分桶统计重建。</li>
 * </ul>
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-msg-query-perf;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class MessageQueryPerformanceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private OutboxMapper outboxMapper;

    @Autowired
    private MessageQuerySyncService syncService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void materializesColumnsSyncsStatsWatermarkAndSupportsSargableTailAndFuzzyQueries() throws Exception {
        JsonNode wmBefore = getJson("/api/messages/watermark");
        long versionBefore = wmBefore.path("version").asLong();

        String pkgNo = "610020261211000000000000778899";
        String reqMsgId = "100000202612110000000000000556677";
        String ackMsgId = "000000202612110000000000000556678";
        String ntfMsgId = "000000202612110000000000000556679";
        String bcMsgId = "000000202612110000000000000556680";
        LocalDateTime baseTime = LocalDateTime.of(2026, 12, 11, 10, 0, 0);

        // 1. 插入上行申请报文（NES.001.001）
        MessageRecord req = buildMessage(
            "NES.001.001", "U", reqMsgId, null, pkgNo, "000000000001,000000050000",
            "100000001", "000000000", "RECEIVED", baseTime
        );
        messageMapper.insert(req);
        messageMapper.markProcessed(req.getId(), "COMPLETED", "R0I000", null, null);

        // 2. 插入下行确认报文（CIM.001.002），带 XML PrcCd=R0I000，且绑定原消息 ID
        MessageRecord ack = buildMessage(
            "CIM.001.002", "D", ackMsgId, reqMsgId, pkgNo, "000000000001,000000050000",
            "000000000", "100000001", "COMPLETED", baseTime.plusSeconds(1)
        );
        messageMapper.insert(ack);
        insertPayload(ack.getId(), "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><PrcCd>R0I000</PrcCd></MainBody></Document>");

        // 为 ack 写入一条 Outbox，自动同步 delivery_* 摘要
        OutboxRecord outbox = new OutboxRecord();
        outbox.setMessageInstanceId(ack.getId());
        outbox.setTaskType("DOWNLINK_NOTICE");
        outbox.setPriority(10);
        outbox.setBusinessDate(LocalDate.of(2026, 12, 11));
        outbox.setTargetParticipantCode("100000");
        outbox.setTargetKind("HTTP");
        outbox.setEndpointUrl("http://127.0.0.1:18080/cb");
        outbox.setRouteMatchType("CHANNEL_DEFAULT");
        outbox.setRouteMatchLabel("渠道默认");
        outbox.setSequenceNo(1);
        outbox.setSendStatus("PENDING");
        outbox.setScheduledAt(baseTime.plusSeconds(1));
        outbox.setMaxRetryCount(3);
        outboxMapper.insert(outbox);
        outboxMapper.markSent(outbox.getId(), baseTime.plusSeconds(2));

        // 3. 插入 CIM.019.001 通知报文（含 <Rsn>AR05</Rsn>）
        MessageRecord ntf = buildMessage(
            "CIM.019.001", "D", ntfMsgId, reqMsgId, pkgNo, "000000000001,000000050000",
            "000000000", "000000000", "COMPLETED", baseTime.plusSeconds(3)
        );
        messageMapper.insert(ntf);
        insertPayload(ntf.getId(), "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><Rsn>AR05</Rsn></MainBody></Document>");

        // 4. 插入全市场广播报文（receiver = 999999）
        MessageRecord bc = buildMessage(
            "CCM.001.002", "D", bcMsgId, null, null, null,
            "000000000", "999999", "COMPLETED", baseTime.plusSeconds(4)
        );
        bc.setLogicalDirection("EX_TO_ALL");
        messageMapper.insert(bc);

        // 验证水位线与分桶统计实时更新
        JsonNode wmAfter = getJson("/api/messages/watermark");
        assertThat(wmAfter.path("version").asLong()).isGreaterThan(versionBefore);
        assertThat(wmAfter.path("latestMessageId").asLong()).isGreaterThanOrEqualTo(bc.getId());

        JsonNode dash = getJson("/api/dashboard");
        assertThat(dash.path("total").asLong()).isGreaterThanOrEqualTo(4L);

        // 验证物化列正确回填（含内存名称补齐、XML 结果与子类型、Outbox SENT、广播标记）
        MessageRecord loadedAck = messageMapper.findById(ack.getId());
        assertThat(loadedAck.getOriginalMessageCode()).isEqualTo("NES.001.001");
        assertThat(loadedAck.getBusinessResultStatus()).isEqualTo("SUCCESS");
        assertThat(loadedAck.getSendStatus()).isEqualTo("SENT");
        assertThat(loadedAck.getDeliveryMode()).isEqualTo("ASYNC_OUTBOX");
        assertThat(loadedAck.getDeliveryTargetCount()).isEqualTo(1);
        assertThat(loadedAck.getSenderDisplayName()).isNotBlank();
        assertThat(loadedAck.getSubrangeStartNo()).isEqualTo(1L);
        assertThat(loadedAck.getSubrangeEndNo()).isEqualTo(50000L);

        MessageRecord loadedNtf = messageMapper.findById(ntf.getId());
        assertThat(loadedNtf.getBusinessSubtype()).isEqualTo("AR05");
        assertThat(loadedNtf.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(loadedNtf.getDeliveryMode()).isEqualTo("INTERNAL");

        MessageRecord loadedBc = messageMapper.findById(bc.getId());
        assertThat(loadedBc.getIsBroadcast()).isEqualTo(1);
        assertThat(loadedBc.getReceiverDisplayName()).isEqualTo("全市场广播");

        // 验证尾号反转 B-Tree 快查（后 6 位 778899 与消息尾号 556678）
        JsonNode byPkgTail = getJson("/api/messages/page?packageNo=778899");
        assertThat(byPkgTail.path("total").asLong()).isEqualTo(3L);
        assertThat(byPkgTail.path("totalExact").asBoolean()).isTrue();

        JsonNode byMsgTail = getJson("/api/messages/page?messageId=556678");
        assertThat(byMsgTail.path("total").asLong()).isEqualTo(1L);
        assertThat(byMsgTail.path("items").get(0).path("id").asLong()).isEqualTo(ack.getId());

        // 验证中间片段在默认首尾快查模式下不走全表模糊，而在 fuzzyMatch=true 下可命中
        JsonNode midFast = getJson("/api/messages/page?packageNo=202612110000");
        assertThat(midFast.path("total").asLong()).isEqualTo(0L);
        JsonNode midFuzzy = getJson("/api/messages/page?packageNo=202612110000&fuzzyMatch=true");
        assertThat(midFuzzy.path("total").asLong()).isEqualTo(3L);

        // 验证原报文号、广播、发送状态、渠道双路 UNION 筛选均命中
        JsonNode byOrigCode = getJson("/api/messages/page?originalMessageCode=NES001");
        assertThat(byOrigCode.path("total").asLong()).isGreaterThanOrEqualTo(2L);

        JsonNode byBroadcast = getJson("/api/messages/page?direction=B&messageId=" + bcMsgId);
        assertThat(byBroadcast.path("total").asLong()).isEqualTo(1L);

        JsonNode bySendStatus = getJson("/api/messages/page?sendStatus=SENT&messageId=" + ackMsgId);
        assertThat(bySendStatus.path("total").asLong()).isEqualTo(1L);
    }

    @Test
    void supportsKeysetNextPrevInstantLastPageChannelUnionAndAnchorJump() throws Exception {
        String testChannel = "889901";
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 10, 9, 0, 0);
        List<Long> insertedIds = new ArrayList<Long>();
        for (int i = 1; i <= 25; i++) {
            boolean isSender = (i % 2 == 1);
            String msgId = String.format("88990120261210000000000000000%04d", i);
            MessageRecord rec = buildMessage(
                "NES.002.001",
                isSender ? "U" : "D",
                msgId,
                null,
                null,
                null,
                isSender ? testChannel : "000000",
                isSender ? "000000" : testChannel,
                "COMPLETED",
                t0.plusSeconds(i)
            );
            rec.setSenderChannelCode(isSender ? testChannel : "000000");
            rec.setReceiverChannelCode(isSender ? "000000" : testChannel);
            messageMapper.insert(rec);
            insertedIds.add(rec.getId());
        }

        // 第 1 页（size=10，渠道双路 UNION 归并）
        JsonNode page0 = getJson("/api/messages/page?channelCode=" + testChannel + "&size=10");
        assertThat(page0.path("total").asLong()).isEqualTo(25L);
        assertThat(page0.path("items")).hasSize(10);
        assertThat(page0.path("hasNext").asBoolean()).isTrue();
        assertThat(page0.path("hasPrev").asBoolean()).isFalse();
        long page0LastId = page0.path("nextCursorId").asLong();
        assertThat(page0.path("items").get(0).path("id").asLong()).isEqualTo(insertedIds.get(24));

        // 第 2 页（Keyset NEXT，0 OFFSET）
        JsonNode page1 = getJson(
            "/api/messages/page?channelCode=" + testChannel
                + "&size=10&page=1&cursorDirection=NEXT&cursorId=" + page0LastId
        );
        assertThat(page1.path("items")).hasSize(10);
        assertThat(page1.path("hasNext").asBoolean()).isTrue();
        assertThat(page1.path("hasPrev").asBoolean()).isTrue();
        assertThat(page1.path("items").get(0).path("id").asLong()).isEqualTo(insertedIds.get(14));
        long page1FirstId = page1.path("prevCursorId").asLong();
        long page1LastId = page1.path("nextCursorId").asLong();

        // 从第 2 页 Keyset PREV 回到第 1 页，结果必须严格一致
        JsonNode backToPage0 = getJson(
            "/api/messages/page?channelCode=" + testChannel
                + "&size=10&page=0&cursorDirection=PREV&cursorId=" + page1FirstId
        );
        assertThat(backToPage0.path("items")).hasSize(10);
        assertThat(backToPage0.path("items").get(0).path("id").asLong()).isEqualTo(insertedIds.get(24));
        assertThat(backToPage0.path("items").get(9).path("id").asLong()).isEqualTo(insertedIds.get(15));

        // 零 OFFSET 直达末页（LAST）
        JsonNode lastPage = getJson(
            "/api/messages/page?channelCode=" + testChannel + "&size=10&cursorDirection=LAST"
        );
        assertThat(lastPage.path("items")).hasSize(5);
        assertThat(lastPage.path("hasNext").asBoolean()).isFalse();
        assertThat(lastPage.path("hasPrev").asBoolean()).isTrue();
        assertThat(lastPage.path("items").get(0).path("id").asLong()).isEqualTo(insertedIds.get(4));
        assertThat(lastPage.path("items").get(4).path("id").asLong()).isEqualTo(insertedIds.get(0));

        // 验证全部 3 页并集无重复、无遗漏
        Set<Long> seen = new HashSet<Long>();
        for (JsonNode item : page0.path("items")) seen.add(item.path("id").asLong());
        for (JsonNode item : page1.path("items")) seen.add(item.path("id").asLong());
        for (JsonNode item : lastPage.path("items")) seen.add(item.path("id").asLong());
        assertThat(seen).containsExactlyInAnyOrderElementsOf(insertedIds);

        // 验证 ANCHOR 锚点直达最早一条附近，零 OFFSET 直接定位
        long targetAnchorId = insertedIds.get(3);
        JsonNode anchorPage = getJson(
            "/api/messages/page?channelCode=" + testChannel
                + "&size=10&focusMessageId=" + targetAnchorId + "&focusMode=ANCHOR"
        );
        assertThat(anchorPage.path("anchorMode").asBoolean()).isTrue();
        assertThat(anchorPage.path("focusMessageFound").asBoolean()).isTrue();
        assertThat(anchorPage.path("items").get(0).path("id").asLong()).isEqualTo(targetAnchorId);
        assertThat(page1LastId).isEqualTo(insertedIds.get(5));
    }

    @Test
    void backfillsLegacyRowsAndRebuildsStatsTable() {
        String legacyMsgId = "100000202612090000000000000991122";
        String legacyPkg = "610020261209000000000000991122";
        jdbcTemplate.update(
            "INSERT INTO sim_message ("
                + "message_code, message_version, direction, message_id, correlation_id, "
                + "business_package_no, business_subrange, sender_participant_code, receiver_participant_code, "
                + "processing_status, processing_result_code, received_at, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            "CIM.001.002", "002", "D", legacyMsgId, "CORR-LEGACY-BACKFILL",
            legacyPkg, "000000000001,000000010000", "000000000", "100000001",
            "COMPLETED", "R0I000"
        );
        jdbcTemplate.update("DELETE FROM sim_message_stats");

        int backfilled = syncService.backfillMaterializedColumns();
        syncService.rebuildStatsIfNeeded();

        assertThat(backfilled).isGreaterThanOrEqualTo(1);
        MessageRecord healed = messageMapper.findByMessageId(legacyMsgId);
        assertThat(healed).isNotNull();
        assertThat(healed.getEventTime()).isNotNull();
        assertThat(healed.getPackageNoRev()).isEqualTo(new StringBuilder(legacyPkg).reverse().toString());
        assertThat(healed.getMessageIdRev()).isEqualTo(new StringBuilder(legacyMsgId).reverse().toString());
        assertThat(healed.getSubrangeStartNo()).isEqualTo(1L);
        assertThat(healed.getSubrangeEndNo()).isEqualTo(10000L);
        assertThat(healed.getBusinessResultStatus()).isEqualTo("SUCCESS");
        assertThat(healed.getDeliveryMode()).isEqualTo("SYNC_RESPONSE");

        Long statsTotal = jdbcTemplate.queryForObject(
            "SELECT SUM(stat_count) FROM sim_message_stats WHERE stat_key = 'TOTAL'",
            Long.class
        );
        Long actualTotal = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message",
            Long.class
        );
        assertThat(statsTotal).isEqualTo(actualTotal);
    }

    private JsonNode getJson(String uri) throws Exception {
        MvcResult result = mockMvc.perform(get(uri))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MessageRecord buildMessage(
        String code,
        String direction,
        String messageId,
        String originalMessageId,
        String packageNo,
        String subrange,
        String senderCode,
        String receiverCode,
        String processingStatus,
        LocalDateTime eventTime
    ) {
        MessageRecord m = new MessageRecord();
        m.setMessageCode(code);
        m.setMessageVersion(code.substring(code.lastIndexOf('.') + 1));
        m.setDirection(direction);
        m.setMessageId(messageId);
        m.setOriginalMessageId(originalMessageId);
        m.setCorrelationId("CORR-" + messageId);
        m.setBusinessPackageNo(packageNo);
        m.setBusinessSubrange(subrange);
        m.setSenderParticipantCode(senderCode);
        m.setReceiverParticipantCode(receiverCode);
        m.setMessageOrigin("SIM_TEST");
        m.setProcessingStatus(processingStatus);
        m.setVersionNo(0L);
        m.setReceivedAt(eventTime);
        m.setCreatedAt(eventTime);
        m.setUpdatedAt(eventTime);
        return m;
    }

    private void insertPayload(Long messageId, String rawXml) {
        MessagePayloadRecord payload = new MessagePayloadRecord();
        payload.setMessageInstanceId(messageId);
        String rawHeader = String.format("%-191s", "{H:01000000}");
        payload.setRawHeader(rawHeader);
        payload.setRawXml(rawXml);
        payload.setNormalizedXml(rawXml);
        payload.setRawTransportBytes((rawHeader + rawXml).getBytes(StandardCharsets.UTF_8));
        payload.setBodyLength(rawXml.getBytes(StandardCharsets.UTF_8).length);
        payload.setBodySha256("perf-test-sha");
        payload.setSignatureResult("SIGNED_SM2");
        messageMapper.insertPayload(payload);
    }
}
