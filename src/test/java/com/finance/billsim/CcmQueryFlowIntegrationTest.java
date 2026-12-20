package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.Ccm013CertificateService;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PublicControlDownlinkQueryView;
import com.finance.billsim.service.PublicControlMessageService;
import com.finance.billsim.service.PublicControlQueryAdminService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.web.PublicControlExtensionRequest;
import com.finance.billsim.web.PublicControlQueryRequest;
import com.finance.billsim.web.PublicControlReplyRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-ccm-query;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class CcmQueryFlowIntegrationTest {
    @Autowired
    private PublicControlQueryAdminService queryAdminService;

    @Autowired
    private PublicControlMessageService publicControlMessageService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private PublicControlXmlWriter xmlWriter;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private Ccm013CertificateService certificateService;

    @Test
    void queryToInternalResponderRecordsForwardWithoutOutbox() {
        InboundResult result = queryAdminService.submitQuery(
            query("100000", "100000001", "100596", "000023129", "00000001")
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            result.getTraceId()
        );
        assertThat(messages).extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("CCM.009.002", "CCM.009.002", "CIM.001.002");
        MessageRecord forwardedQuery = messages.stream()
            .filter(message -> "CCM.009.002".equals(message.getMessageCode())
                && "100596".equals(message.getReceiverChannelCode()))
            .findFirst()
            .orElse(null);
        assertThat(forwardedQuery).isNotNull();
        assertThat(forwardedQuery.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(forwardedQuery.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            forwardedQuery.getId()
        )).isZero();
        assertThat(messageMapper.findPayload(forwardedQuery.getId()).getRawXml())
            .contains("<QryId>00000001</QryId>")
            .contains("<MbrId>100000</MbrId>")
            .contains("<MbrId>100596</MbrId>");
    }

    @Test
    void queryToExternalResponderAndReplyCreateRealDownlinks() {
        InboundResult queryResult = queryAdminService.submitQuery(
            query("100596", "000023129", "100000", "100000001", "00000002")
        );
        assertThat(queryResult.getStatus()).isEqualTo("COMPLETED");

        List<MessageRecord> queryMessages = messageMapper.findByCorrelationId(
            queryResult.getTraceId()
        );
        MessageRecord inboundQuery = queryMessages.stream()
            .filter(message -> "CCM.009.002".equals(message.getMessageCode())
                && "U".equals(message.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(inboundQuery).isNotNull();
        MessageRecord forwardedQuery = queryMessages.stream()
            .filter(message -> "CCM.009.002".equals(message.getMessageCode())
                && "100000".equals(message.getReceiverChannelCode()))
            .findFirst()
            .orElse(null);
        assertThat(forwardedQuery).isNotNull();
        assertThat(forwardedQuery.getProcessingStatus()).isEqualTo("GENERATED");
        assertThat(forwardedQuery.getSendStatus()).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            forwardedQuery.getId()
        )).isEqualTo(1L);

        PublicControlReplyRequest reply = new PublicControlReplyRequest();
        reply.setOriginalQueryInstanceId(forwardedQuery.getId());
        reply.setReplyChannelCode("100000");
        reply.setReplyParticipantCode("100000001");
        reply.setReplyDate(LocalDate.now().toString());
        reply.setReplyId("00000003");
        reply.setContent("已核对，背书连续");

        InboundResult replyResult = queryAdminService.submitReply(reply);
        assertThat(replyResult.getStatus()).isEqualTo("COMPLETED");
        List<MessageRecord> replyMessages = messageMapper.findByCorrelationId(
            replyResult.getTraceId()
        );
        assertThat(replyMessages).extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("CCM.010.002", "CCM.010.002", "CIM.001.002");
        MessageRecord forwardedReply = replyMessages.stream()
            .filter(message -> "CCM.010.002".equals(message.getMessageCode())
                && "100596".equals(message.getReceiverChannelCode()))
            .findFirst()
            .orElse(null);
        assertThat(forwardedReply).isNotNull();
        assertThat(forwardedReply.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(forwardedReply.getSendStatus()).isEqualTo("NOT_REQUIRED");
        String forwardedReplyXml = messageMapper.findPayload(forwardedReply.getId())
            .getRawXml();
        assertThat(forwardedReplyXml)
            .contains("<Id>" + inboundQuery.getMessageId() + "</Id>")
            .contains("<QryId>00000002</QryId>")
            .contains("<RspnId>00000003</RspnId>")
            .contains("已核对，背书连续")
            .doesNotContain("<CdesSgntr>SIMULATED</CdesSgntr>");
        assertThat(certificateService.verifyNakedAsExchange(
            extractTag(forwardedReplyXml, "CdesSgntr"),
            certificateService.extractMainBody(forwardedReplyXml)
        )).isTrue();
        assertThat(messageMapper.findPayload(forwardedReply.getId()).getSignatureResult())
            .isEqualTo("SIGNED_SM2");

        String forwardedQueryXml = messageMapper.findPayload(forwardedQuery.getId())
            .getRawXml();
        assertThat(forwardedQueryXml)
            .contains("<QryId>00000002</QryId>")
            .doesNotContain("<CdesSgntr>SIMULATED</CdesSgntr>");
        assertThat(certificateService.verifyNakedAsExchange(
            extractTag(forwardedQueryXml, "CdesSgntr"),
            certificateService.extractMainBody(forwardedQueryXml)
        )).isTrue();
        assertThat(messageMapper.findPayload(forwardedQuery.getId()).getSignatureResult())
            .isEqualTo("SIGNED_SM2");
    }

    @Test
    void rejectsInvalidQueryIdAndMissingOriginalQuery() {
        PublicControlQueryRequest invalid = query(
            "100596",
            "000023129",
            "100000",
            "100000001",
            "0001"
        );
        assertThatThrownBy(() -> queryAdminService.submitQuery(invalid))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("QUERY_ID_INVALID");

        PublicControlReplyRequest missing = new PublicControlReplyRequest();
        missing.setOriginalQueryInstanceId(999999L);
        missing.setReplyChannelCode("100000");
        missing.setReplyParticipantCode("100000001");
        missing.setReplyDate(LocalDate.now().toString());
        missing.setReplyId("00000004");
        missing.setContent("查复内容");
        assertThatThrownBy(() -> queryAdminService.submitReply(missing))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("ORIGINAL_QUERY_NOT_FOUND");
    }

    @Test
    void rejectsDuplicateQueryAndReplyNumbersAndRecordsOrigReceiver() {
        InboundResult first = queryAdminService.submitQuery(
            query("100596", "000023129", "100000", "100000001", "00000010")
        );
        assertThat(first.getStatus()).isEqualTo("COMPLETED");
        MessageRecord inboundQuery = messageMapper.findByCorrelationId(
            first.getTraceId()
        ).stream()
            .filter(message -> "CCM.009.002".equals(message.getMessageCode())
                && "U".equals(message.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(inboundQuery).isNotNull();
        assertThat(inboundQuery.getCounterpartyCode()).isEqualTo("100000001");

        InboundResult duplicateQuery = queryAdminService.submitQuery(
            query("100596", "000023129", "100000", "100000001", "00000010")
        );
        assertThat(duplicateQuery.getStatus()).isEqualTo("REJECTED");
        assertThat(duplicateQuery.getResultMessage())
            .contains("QUERY_ID_DUPLICATE");

        InboundResult forwarded = queryAdminService.submitQuery(
            query("100596", "000023129", "100000", "100000001", "00000011")
        );
        MessageRecord forwardedQuery = messageMapper.findByCorrelationId(
            forwarded.getTraceId()
        ).stream()
            .filter(message -> "CCM.009.002".equals(message.getMessageCode())
                && "100000".equals(message.getReceiverChannelCode()))
            .findFirst()
            .orElse(null);
        assertThat(forwardedQuery).isNotNull();

        PublicControlReplyRequest reply = new PublicControlReplyRequest();
        reply.setOriginalQueryInstanceId(forwardedQuery.getId());
        reply.setReplyChannelCode("100000");
        reply.setReplyParticipantCode("100000001");
        reply.setReplyDate(LocalDate.now().toString());
        reply.setReplyId("00000012");
        reply.setContent("查复书号唯一性测试");
        InboundResult firstReply = queryAdminService.submitReply(reply);
        assertThat(firstReply.getStatus()).isEqualTo("COMPLETED");

        InboundResult duplicateReply = queryAdminService.submitReply(reply);
        assertThat(duplicateReply.getStatus()).isEqualTo("REJECTED");
        assertThat(duplicateReply.getResultMessage())
            .contains("REPLY_ID_DUPLICATE");
    }

    @Test
    void rejectsFaultedReceiverAndReplyDateBeforeQueryDateAndDownDirection() {
        jdbcTemplate.update(
            "INSERT INTO sim_channel_operating_status "
                + "(id, channel_code, mem_sys_status, status_changed_at, version_no, "
                + "created_at, updated_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            990009L,
            "100596",
            "FA00"
        );
        try {
            InboundResult faulted = queryAdminService.submitQuery(
                query("100000", "100000001", "100596", "000023129", "00000020")
            );
            assertThat(faulted.getStatus()).isEqualTo("REJECTED");
            assertThat(faulted.getResultMessage()).contains("RECEIVER_CHANNEL_FAULT");
        } finally {
            jdbcTemplate.update(
                "DELETE FROM sim_channel_operating_status WHERE id = ?",
                990009L
            );
        }

        InboundResult okQuery = queryAdminService.submitQuery(
            query("100596", "000023129", "100000", "100000001", "00000021")
        );
        assertThat(okQuery.getStatus()).isEqualTo("COMPLETED");
        MessageRecord forwardedQuery = messageMapper.findByCorrelationId(
            okQuery.getTraceId()
        ).stream()
            .filter(message -> "CCM.009.002".equals(message.getMessageCode())
                && "D".equals(message.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(forwardedQuery).isNotNull();

        PublicControlReplyRequest earlyReply = new PublicControlReplyRequest();
        earlyReply.setOriginalQueryInstanceId(forwardedQuery.getId());
        earlyReply.setReplyChannelCode("100000");
        earlyReply.setReplyParticipantCode("100000001");
        earlyReply.setReplyDate(LocalDate.now().minusDays(1).toString());
        earlyReply.setReplyId("00000022");
        earlyReply.setContent("查复日期早于原查询日期");
        InboundResult earlyResult = queryAdminService.submitReply(earlyReply);
        assertThat(earlyResult.getStatus()).isEqualTo("REJECTED");
        assertThat(earlyResult.getResultMessage()).contains("REPLY_DATE_INVALID");

        String downMessageId = "100000"
            + "100000001"
            + DateTimeFormatter.BASIC_ISO_DATE.format(businessDateProvider.currentDate())
            + "0000009023";
        String downXml = xmlWriter.ccm009Down(
            downMessageId,
            LocalDateTime.now(),
            "100000",
            "100000001",
            "100596",
            "000023129",
            businessDateProvider.currentDate(),
            "00000023",
            "下行方向误送入站"
        );
        TransportHeader downHeader = headerFactory.outgoing(
            "CCM.009.002",
            downMessageId,
            "100000",
            "000000",
            "100000",
            "000000",
            "D"
        );
        assertThatThrownBy(() -> inboundMessageService.handle(
            headerCodec.assemble(downHeader, downXml.getBytes(StandardCharsets.UTF_8))
        ))
            .isInstanceOf(ProtocolException.class)
            .extracting(exception -> ((ProtocolException) exception).getCode())
            .isEqualTo("MESSAGE_DIRECTION_INVALID");
    }

    @Test
    void enforcesCrossTypeDailyNumberUniquenessForwardsExtensionsAndValidatesDatesAndOriginalCreatedAt() {
        // 1) CCM009 携带 ExtInfs，转发下行必须完整保留
        PublicControlExtensionRequest ext = new PublicControlExtensionRequest();
        ext.setName("TraceTag");
        ext.setValue("QRY-EXT-01");
        PublicControlQueryRequest qReq = query("100596", "000023129", "100000", "100000001", "00000055");
        qReq.setExtensions(Collections.singletonList(ext));
        InboundResult qRes = queryAdminService.submitQuery(qReq);
        assertThat(qRes.getStatus()).isEqualTo("COMPLETED");
        MessageRecord fwdQ = messageMapper.findByCorrelationId(qRes.getTraceId()).stream()
            .filter(m -> "CCM.009.002".equals(m.getMessageCode()) && "D".equals(m.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(fwdQ).isNotNull();
        assertThat(messageMapper.findPayload(fwdQ.getId()).getRawXml())
            .contains("<ExtInfs><ExtInf><Name>TraceTag</Name><Value>QRY-EXT-01</Value></ExtInf></ExtInfs>");

        // 2) 100000 向 100596 发起查询，100596 当日已用过书号 00000055 作为 QryId，再用于 RspnId 必须拒绝
        InboundResult reverseQ = queryAdminService.submitQuery(
            query("100000", "100000001", "100596", "000023129", "00000056")
        );
        assertThat(reverseQ.getStatus()).isEqualTo("COMPLETED");
        MessageRecord fwdReverseQ = messageMapper.findByCorrelationId(reverseQ.getTraceId()).stream()
            .filter(m -> "CCM.009.002".equals(m.getMessageCode()) && "D".equals(m.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(fwdReverseQ).isNotNull();

        PublicControlReplyRequest conflictReply = new PublicControlReplyRequest();
        conflictReply.setOriginalQueryInstanceId(fwdReverseQ.getId());
        conflictReply.setReplyChannelCode("100596");
        conflictReply.setReplyParticipantCode("000023129");
        conflictReply.setReplyDate(LocalDate.now().toString());
        conflictReply.setReplyId("00000055");
        conflictReply.setContent("同渠道当日查询书号与查复书号冲突测试");
        InboundResult conflictRes = queryAdminService.submitReply(conflictReply);
        assertThat(conflictRes.getStatus()).isEqualTo("REJECTED");
        assertThat(conflictRes.getResultMessage()).contains("REPLY_ID_DUPLICATE");

        // 3) 换一个新查复书号并携带 ExtInfs，转发下行 CCM010 必须完整保留 ExtInfs
        PublicControlExtensionRequest replyExt = new PublicControlExtensionRequest();
        replyExt.setName("ReplyTag");
        replyExt.setValue("RSPN-EXT-01");
        conflictReply.setReplyId("00000057");
        conflictReply.setExtensions(Collections.singletonList(replyExt));
        InboundResult okReply = queryAdminService.submitReply(conflictReply);
        assertThat(okReply.getStatus()).isEqualTo("COMPLETED");
        MessageRecord fwdR = messageMapper.findByCorrelationId(okReply.getTraceId()).stream()
            .filter(m -> "CCM.010.002".equals(m.getMessageCode()) && "D".equals(m.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(fwdR).isNotNull();
        assertThat(messageMapper.findPayload(fwdR.getId()).getRawXml())
            .contains("<ExtInfs><ExtInf><Name>ReplyTag</Name><Value>RSPN-EXT-01</Value></ExtInf></ExtInfs>");

        // 4) 查询日期不等于当前业务日期必须拒绝
        PublicControlQueryRequest wrongDateQ = query("100596", "000023129", "100000", "100000001", "00000058");
        wrongDateQ.setQueryDate(businessDateProvider.currentDate().minusDays(1).toString());
        InboundResult wrongDateRes = queryAdminService.submitQuery(wrongDateQ);
        assertThat(wrongDateRes.getStatus()).isEqualTo("REJECTED");
        assertThat(wrongDateRes.getResultMessage()).contains("QUERY_DATE_NOT_CURRENT");

        // 5) CCM010 的 OrgnlMsgId/CreDtTm 与原查询不一致必须拒绝
        String mismatchMsgId = "100000"
            + "100000001"
            + DateTimeFormatter.BASIC_ISO_DATE.format(businessDateProvider.currentDate())
            + "0000009059";
        String mismatchXml = xmlWriter.ccm010Up(
            mismatchMsgId,
            LocalDateTime.now(),
            fwdQ.getMessageId(),
            fwdQ.getMessageCreatedAt().minusMinutes(5),
            "100596",
            "000023129",
            "100000",
            "100000001",
            businessDateProvider.currentDate(),
            "00000055",
            businessDateProvider.currentDate(),
            "00000059",
            "原报文创建时间不一致测试"
        );
        TransportHeader mismatchHeader = headerFactory.outgoing(
            "CCM.010.002",
            mismatchMsgId,
            "100000",
            "000000",
            "100000",
            "100596",
            "U"
        );
        InboundResult mismatchRes = inboundMessageService.handle(
            headerCodec.assemble(mismatchHeader, mismatchXml.getBytes(StandardCharsets.UTF_8))
        );
        assertThat(mismatchRes.getStatus()).isEqualTo("REJECTED");
        assertThat(mismatchRes.getResultMessage())
            .contains("REPLY_ORIGINAL_CREATED_AT_MISMATCH");

        // 6) P1-2: CCM010 查复日期晚于当前营业日必须拒绝
        PublicControlReplyRequest futureReply = new PublicControlReplyRequest();
        futureReply.setOriginalQueryInstanceId(fwdQ.getId());
        futureReply.setReplyChannelCode("100000");
        futureReply.setReplyParticipantCode("100000001");
        futureReply.setReplyDate(businessDateProvider.currentDate().plusDays(1).toString());
        futureReply.setReplyId("00000061");
        futureReply.setContent("未来查复日期测试");
        InboundResult futureReplyRes = queryAdminService.submitReply(futureReply);
        assertThat(futureReplyRes.getStatus()).isEqualTo("REJECTED");
        assertThat(futureReplyRes.getResultMessage()).contains("REPLY_DATE_NOT_CURRENT");

        // 7) P2-2: CCM009 自查（查询方与查复方相同）必须拒绝
        InboundResult selfQueryRes = queryAdminService.submitQuery(
            query("100596", "000023129", "100596", "000023129", "00000062")
        );
        assertThat(selfQueryRes.getStatus()).isEqualTo("REJECTED");
        assertThat(selfQueryRes.getResultMessage()).contains("QUERY_SELF_NOT_ALLOWED");

        // 8) CCM010 下行查询摘要视图回显原查询要素与已查复状态
        List<PublicControlDownlinkQueryView> downlinkViews =
            publicControlMessageService.recentDownlinkQueries(50);
        PublicControlDownlinkQueryView repliedView = downlinkViews.stream()
            .filter(item -> fwdReverseQ.getId().equals(item.getId()))
            .findFirst()
            .orElse(null);
        assertThat(repliedView).isNotNull();
        assertThat(repliedView.getQueryId()).isEqualTo("00000056");
        assertThat(repliedView.getQueryDate()).isEqualTo(businessDateProvider.currentDate());
        assertThat(repliedView.getQueryContent()).isEqualTo("请确认该笔票据的业务状态");
        assertThat(repliedView.isReplied()).isTrue();
        assertThat(repliedView.getReplyMessageInstanceId()).isNotNull();

        PublicControlDownlinkQueryView unrepliedView = downlinkViews.stream()
            .filter(item -> fwdQ.getId().equals(item.getId()))
            .findFirst()
            .orElse(null);
        assertThat(unrepliedView).isNotNull();
        assertThat(unrepliedView.getQueryId()).isEqualTo("00000055");
        assertThat(unrepliedView.isReplied()).isFalse();
    }

    @Test
    void dynamicChannelQueryPersistsExactNineDigitResponderAndRepliesSuccessfully() {
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('999996', 'MT01', '动态直连测试机构', 'ACTIVE', 1, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_branch_participant "
                + "(business_channel_code, participant_code, branch_type, branch_class, "
                + "full_name_zh, branch_status, version_no, created_at, updated_at) "
                + "VALUES ('999996', '999996001', '01', '101', '动态测试直连机构', 'ACTIVE', 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        try {
            InboundResult queryRes = queryAdminService.submitQuery(
                query("100596", "000023129", "999996", "999996001", "00000077")
            );
            assertThat(queryRes.getStatus()).isEqualTo("COMPLETED");

            List<MessageRecord> queryMessages = messageMapper.findByCorrelationId(
                queryRes.getTraceId()
            );
            MessageRecord inboundQuery = queryMessages.stream()
                .filter(m -> "CCM.009.002".equals(m.getMessageCode()) && "U".equals(m.getDirection()))
                .findFirst()
                .orElseThrow(AssertionError::new);
            MessageRecord downlinkQuery = queryMessages.stream()
                .filter(m -> "CCM.009.002".equals(m.getMessageCode()) && "D".equals(m.getDirection()))
                .findFirst()
                .orElseThrow(AssertionError::new);

            // 动态渠道的 sim_message 必须记录精确的 9 位机构参与者代码，不得回退为 6 位渠道号 999996
            assertThat(inboundQuery.getCounterpartyCode()).isEqualTo("999996001");
            assertThat(downlinkQuery.getReceiverChannelCode()).isEqualTo("999996");
            assertThat(downlinkQuery.getReceiverParticipantCode()).isEqualTo("999996001");

            // recentDownlinkQueries 和 findDownlinkQuery 均返回完整 XML 解析要素
            PublicControlDownlinkQueryView recentView =
                publicControlMessageService.recentDownlinkQueries(50).stream()
                    .filter(item -> downlinkQuery.getId().equals(item.getId()))
                    .findFirst()
                    .orElse(null);
            assertThat(recentView).isNotNull();
            assertThat(recentView.getReceiverChannelCode()).isEqualTo("999996");
            assertThat(recentView.getReceiverParticipantCode()).isEqualTo("999996001");
            assertThat(recentView.getQueryId()).isEqualTo("00000077");

            PublicControlDownlinkQueryView detailView =
                publicControlMessageService.findDownlinkQuery(downlinkQuery.getId());
            assertThat(detailView.getReceiverChannelCode()).isEqualTo("999996");
            assertThat(detailView.getReceiverParticipantCode()).isEqualTo("999996001");
            assertThat(detailView.getQueryId()).isEqualTo("00000077");

            // 使用精确的 9 位查复方参与者发起 CCM.010 查复必须成功
            PublicControlReplyRequest reply = new PublicControlReplyRequest();
            reply.setOriginalQueryInstanceId(downlinkQuery.getId());
            reply.setReplyChannelCode("999996");
            reply.setReplyParticipantCode("999996001");
            reply.setReplyDate(businessDateProvider.currentDate().toString());
            reply.setReplyId("00000078");
            reply.setContent("动态渠道查复成功核验");
            InboundResult replyRes = queryAdminService.submitReply(reply);
            assertThat(replyRes.getStatus()).isEqualTo("COMPLETED");

            MessageRecord downlinkReply = messageMapper.findByCorrelationId(replyRes.getTraceId())
                .stream()
                .filter(m -> "CCM.010.002".equals(m.getMessageCode()) && "D".equals(m.getDirection()))
                .findFirst()
                .orElseThrow(AssertionError::new);
            assertThat(downlinkReply.getReceiverChannelCode()).isEqualTo("100596");
            assertThat(downlinkReply.getReceiverParticipantCode()).isEqualTo("000023129");
            assertThat(downlinkReply.getBusinessInitiatorCode()).isEqualTo("999996001");

            // 兼容历史缺少 XML 声明头（<Document>...）的已留痕 CCM.009 载荷，解析与查复均不得回退为 6 位渠道号
            String rawXmlWithoutDecl = messageMapper.findPayload(downlinkQuery.getId())
                .getRawXml()
                .replaceFirst("^<\\?xml[^>]*\\?>", "");
            jdbcTemplate.update(
                "UPDATE sim_message_payload SET raw_xml = ? WHERE message_instance_id = ?",
                rawXmlWithoutDecl,
                downlinkQuery.getId()
            );
            jdbcTemplate.update(
                "UPDATE sim_message SET receiver_participant_code = '999996' WHERE id = ?",
                downlinkQuery.getId()
            );
            PublicControlDownlinkQueryView legacyView =
                publicControlMessageService.findDownlinkQuery(downlinkQuery.getId());
            assertThat(legacyView.getReceiverChannelCode()).isEqualTo("999996");
            assertThat(legacyView.getReceiverParticipantCode()).isEqualTo("999996001");
            assertThat(legacyView.getQueryId()).isEqualTo("00000077");

            PublicControlReplyRequest legacyReply = new PublicControlReplyRequest();
            legacyReply.setOriginalQueryInstanceId(downlinkQuery.getId());
            legacyReply.setReplyChannelCode("999996");
            legacyReply.setReplyParticipantCode("999996001");
            legacyReply.setReplyDate(businessDateProvider.currentDate().toString());
            legacyReply.setReplyId("00000079");
            legacyReply.setContent("历史无 XML 声明头查复核验");
            InboundResult legacyReplyRes = queryAdminService.submitReply(legacyReply);
            assertThat(legacyReplyRes.getStatus()).isEqualTo("COMPLETED");
        } finally {
            jdbcTemplate.update("DELETE FROM sim_branch_participant WHERE business_channel_code = '999996'");
            jdbcTemplate.update("DELETE FROM sim_business_channel WHERE channel_code = '999996'");
        }
    }

    private String extractTag(String xml, String tag) {
        Matcher matcher = Pattern.compile("(?s)<" + tag + ">(.*?)</" + tag + ">")
            .matcher(xml);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private PublicControlQueryRequest query(
        String queryChannel,
        String queryParticipant,
        String responderChannel,
        String responderParticipant,
        String queryId
    ) {
        PublicControlQueryRequest request = new PublicControlQueryRequest();
        request.setQueryChannelCode(queryChannel);
        request.setQueryParticipantCode(queryParticipant);
        request.setResponderChannelCode(responderChannel);
        request.setResponderParticipantCode(responderParticipant);
        request.setQueryDate(LocalDate.now().toString());
        request.setQueryId(queryId);
        request.setContent("请确认该笔票据的业务状态");
        return request;
    }
}
