package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PublicControlFreeFormatAdminService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.web.PublicControlExtensionRequest;
import com.finance.billsim.web.PublicControlFreeFormatRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-ccm008;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class Ccm008FreeFormatIntegrationTest {
    private static final String CCM008 = "CCM.008.002";
    private static final String CIM001 = "CIM.001.002";

    @Autowired
    private PublicControlFreeFormatAdminService freeFormatAdminService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PublicControlXmlWriter xmlWriter;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private InboundMessageService inboundMessageService;

    @BeforeEach
    void clearChannelOperatingStatus() {
        jdbcTemplate.update(
            "DELETE FROM sim_channel_operating_status WHERE channel_code IN ('100000', '100596')"
        );
    }

    @Test
    void pointToPointToInternalReceiverRecordsForwardAndConfirmation() {
        InboundResult result = freeFormatAdminService.submit(
            request(
                "100000",
                "100000001",
                "100596",
                "000023129",
                "请协助核对跨渠道自由格式联络事项"
            )
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            result.getTraceId()
        );
        assertThat(messages).extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(CCM008, CCM008, CIM001);
        MessageRecord forwarded = messages.stream()
            .filter(message -> CCM008.equals(message.getMessageCode())
                && "D".equals(message.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(forwarded).isNotNull();
        assertThat(forwarded.getReceiverChannelCode()).isEqualTo("100596");
        assertThat(forwarded.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(forwarded.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(messageMapper.findPayload(forwarded.getId()).getRawXml())
            .contains("<Sndr><MbrId>100000</MbrId><BrId>100000001</BrId></Sndr>")
            .contains("<Rcvr><MbrId>100596</MbrId><RvBrId>000023129</RvBrId></Rcvr>")
            .contains("<Cnts>请协助核对跨渠道自由格式联络事项</Cnts>")
            .doesNotContain("CdesSgntr");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            forwarded.getId()
        )).isZero();
    }

    @Test
    void pointToPointToExternalReceiverCreatesRealDownlink() {
        InboundResult result = freeFormatAdminService.submit(
            request("100596", "000023129", "100000", "100000001", "外部渠道自由格式联络")
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            result.getTraceId()
        );
        MessageRecord forwarded = messages.stream()
            .filter(message -> CCM008.equals(message.getMessageCode())
                && "D".equals(message.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(forwarded).isNotNull();
        assertThat(forwarded.getReceiverChannelCode()).isEqualTo("100000");
        assertThat(forwarded.getProcessingStatus()).isEqualTo("GENERATED");
        assertThat(forwarded.getSendStatus()).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            forwarded.getId()
        )).isEqualTo(1L);
        MessageRecord confirmation = messages.stream()
            .filter(message -> CIM001.equals(message.getMessageCode()))
            .findFirst()
            .orElse(null);
        assertThat(confirmation).isNotNull();
        assertThat(confirmation.getReceiverChannelCode()).isEqualTo("100596");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            confirmation.getId()
        )).isZero();
    }

    @Test
    void messageAddressedToExchangeOnlyConfirmsSender() {
        InboundResult result = freeFormatAdminService.submit(
            request("100000", "100000001", "000000", "000000000", "向票交所报送联络信息")
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            result.getTraceId()
        );
        assertThat(messages).extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(CCM008, CIM001);
        assertThat(messages).noneMatch(message ->
            CCM008.equals(message.getMessageCode()) && "D".equals(message.getDirection()));
    }

    @Test
    void participantBroadcastIsRejectedWithFailureConfirmation() {
        InboundResult result = freeFormatAdminService.submit(
            request("100000", "100000001", "999999", "999999999", "尝试广播自由格式信息")
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("BROADCAST_NOT_ALLOWED");
        MessageRecord source = messageMapper.findById(result.getMessageInstanceId());
        assertThat(source.getProcessingStatus()).isEqualTo("REJECTED");
        assertThat(source.getProcessingResultCode()).isEqualTo("BROADCAST_NOT_ALLOWED");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            result.getTraceId()
        );
        assertThat(messages).extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(CCM008, CIM001);
        MessageRecord confirmation = messages.stream()
            .filter(message -> CIM001.equals(message.getMessageCode()))
            .findFirst()
            .orElse(null);
        assertThat(confirmation).isNotNull();
        assertThat(messageMapper.findPayload(confirmation.getId()).getRawXml())
            .contains("<PrcCd>R0O100001</PrcCd>")
            .contains("BROADCAST_NOT_ALLOWED");
    }

    @Test
    void attachmentRequiresAllowedSuffixAndValidBase64() {
        String attachment = Base64.getEncoder().encodeToString(
            "hello ccm008".getBytes(StandardCharsets.UTF_8)
        );
        PublicControlFreeFormatRequest success = request(
            "100000",
            "100000001",
            "100596",
            "000023129",
            "附件自由格式信息"
        );
        success.setAttachmentBase64(attachment);
        success.setFileSuffix("PDF");
        InboundResult successResult = freeFormatAdminService.submit(success);
        assertThat(successResult.getStatus()).isEqualTo("COMPLETED");
        MessageRecord forwarded = messageMapper.findByCorrelationId(
            successResult.getTraceId()
        ).stream()
            .filter(message -> CCM008.equals(message.getMessageCode())
                && "D".equals(message.getDirection()))
            .findFirst()
            .orElse(null);
        assertThat(forwarded).isNotNull();
        assertThat(messageMapper.findPayload(forwarded.getId()).getRawXml())
            .contains("<Att>" + attachment + "</Att>")
            .contains("<FileSuffix>PDF</FileSuffix>");

        PublicControlFreeFormatRequest missingSuffix = request(
            "100000",
            "100000001",
            "100596",
            "000023129",
            "缺少扩展名"
        );
        missingSuffix.setAttachmentBase64(attachment);
        InboundResult missingSuffixResult = freeFormatAdminService.submit(missingSuffix);
        assertThat(missingSuffixResult.getStatus()).isEqualTo("REJECTED");
        assertThat(missingSuffixResult.getResultMessage())
            .contains("FREE_FORMAT_SUFFIX_REQUIRED");

        PublicControlFreeFormatRequest invalidSuffix = request(
            "100000",
            "100000001",
            "100596",
            "000023129",
            "非法扩展名"
        );
        invalidSuffix.setAttachmentBase64(attachment);
        invalidSuffix.setFileSuffix("txt");
        InboundResult invalidSuffixResult = freeFormatAdminService.submit(invalidSuffix);
        assertThat(invalidSuffixResult.getStatus()).isEqualTo("REJECTED");
        assertThat(invalidSuffixResult.getResultMessage())
            .contains("FREE_FORMAT_SUFFIX_INVALID");

        PublicControlFreeFormatRequest invalidAttachment = request(
            "100000",
            "100000001",
            "100596",
            "000023129",
            "非法附件"
        );
        invalidAttachment.setAttachmentBase64("not-base64!!");
        invalidAttachment.setFileSuffix("pdf");
        InboundResult invalidAttachmentResult = freeFormatAdminService.submit(
            invalidAttachment
        );
        assertThat(invalidAttachmentResult.getStatus()).isEqualTo("REJECTED");
        assertThat(invalidAttachmentResult.getResultMessage())
            .contains("FREE_FORMAT_ATTACHMENT_INVALID");
    }

    @Test
    void senderMismatchAgainstTransportHeaderIsRejected() {
        String messageId = "100000"
            + "000023129"
            + DateTimeFormatter.BASIC_ISO_DATE.format(
                businessDateProvider.currentDate()
            )
            + "0000009901";
        String xml = xmlWriter.ccm008Up(
            messageId,
            LocalDateTime.now(),
            "100596",
            "000023129",
            "100000",
            "100000001",
            "发送方与报文头不一致",
            null,
            null,
            Collections.emptyList()
        );
        TransportHeader header = headerFactory.outgoing(
            CCM008,
            messageId,
            "100000",
            "000000",
            "100000",
            "000000",
            "U"
        );
        InboundResult result = inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("FREE_FORMAT_SENDER_MISMATCH");
        MessageRecord source = messageMapper.findById(result.getMessageInstanceId());
        assertThat(source.getProcessingResultCode()).isEqualTo("FREE_FORMAT_SENDER_MISMATCH");
        MessageRecord confirmation = messageMapper.findByCorrelationId(
            result.getTraceId()
        ).stream()
            .filter(message -> CIM001.equals(message.getMessageCode()))
            .findFirst()
            .orElse(null);
        assertThat(confirmation).isNotNull();
        assertThat(messageMapper.findPayload(confirmation.getId()).getRawXml())
            .contains("FREE_FORMAT_SENDER_MISMATCH");
    }

    @Test
    void faultedReceiverIsRejectedBeforeForwarding() {
        jdbcTemplate.update(
            "INSERT INTO sim_channel_operating_status "
                + "(id, channel_code, mem_sys_status, status_changed_at, version_no, "
                + "created_at, updated_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            990008L,
            "100596",
            "FA00"
        );

        InboundResult result = freeFormatAdminService.submit(
            request("100000", "100000001", "100596", "000023129", "发给故障渠道")
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("RECEIVER_CHANNEL_FAULT");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            result.getTraceId()
        );
        assertThat(messages).extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(CCM008, CIM001);
        assertThat(messages).noneMatch(message ->
            CCM008.equals(message.getMessageCode()) && "D".equals(message.getDirection()));
    }

    @Test
    void emptyExtensionValueIsRejectedWithFailureConfirmation() {
        PublicControlFreeFormatRequest request = request(
            "100000",
            "100000001",
            "100596",
            "000023129",
            "扩展属性为空"
        );
        PublicControlExtensionRequest extension = new PublicControlExtensionRequest();
        extension.setName("Note");
        extension.setValue("");
        request.setExtensions(Arrays.asList(extension));

        InboundResult result = freeFormatAdminService.submit(request);

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("FREE_FORMAT_EXTENSION_INVALID");
    }

    @Test
    void platformChannelWithoutBranchCanReceiveFreeFormatAndDownDirectionIsRejected() {
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('109905', 'MT05', '测试供应链平台', 'ACTIVE', 1, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        try {
            PublicControlFreeFormatRequest platformRequest = request(
                "100000",
                "100000001",
                "109905",
                "0",
                "发往供应链平台的自由格式报文"
            );
            InboundResult result = freeFormatAdminService.submit(platformRequest);
            assertThat(result.getStatus()).isEqualTo("COMPLETED");
        } finally {
            jdbcTemplate.update(
                "DELETE FROM sim_business_channel WHERE channel_code = '109905'"
            );
        }

        String downMessageId = "100000"
            + "100000001"
            + DateTimeFormatter.BASIC_ISO_DATE.format(
                businessDateProvider.currentDate()
            )
            + "0000009909";
        String downXml = xmlWriter.ccm008Down(
            downMessageId,
            LocalDateTime.now(),
            "100000",
            "100000001",
            "100596",
            "000023129",
            "下行自由格式误入站",
            null,
            null,
            Collections.emptyList()
        );
        TransportHeader downHeader = headerFactory.outgoing(
            CCM008,
            downMessageId,
            "100000",
            "000000",
            "100000",
            "000000",
            "D"
        );
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> inboundMessageService.handle(
            headerCodec.assemble(downHeader, downXml.getBytes(StandardCharsets.UTF_8))
        ))
            .isInstanceOf(com.finance.billsim.protocol.ProtocolException.class)
            .extracting(exception -> ((com.finance.billsim.protocol.ProtocolException) exception).getCode())
            .isEqualTo("MESSAGE_DIRECTION_INVALID");

        // P2-3: 上行 CCM008 只填 FileSuffix 但未填 Att 应返回失败确认
        PublicControlFreeFormatRequest orphanSuffixReq = request(
            "100000",
            "100000001",
            "100596",
            "000023129",
            "孤立附件后缀校验"
        );
        orphanSuffixReq.setFileSuffix("pdf");
        InboundResult orphanSuffixRes = freeFormatAdminService.submit(orphanSuffixReq);
        assertThat(orphanSuffixRes.getStatus()).isEqualTo("REJECTED");
        assertThat(orphanSuffixRes.getResultMessage()).contains("FREE_FORMAT_ATTACHMENT_INVALID");
    }

    /**
     * 构造一条带正文的管理端自由格式请求。
     *
     * @param senderChannel 发起方渠道。
     * @param senderParticipant 发起方参与者。
     * @param receiverChannel 接收方渠道。
     * @param receiverParticipant 接收方参与者。
     * @param content 自由格式正文。
     *
     * @return 返回管理端请求。
     */
    private PublicControlFreeFormatRequest request(
        String senderChannel,
        String senderParticipant,
        String receiverChannel,
        String receiverParticipant,
        String content
    ) {
        PublicControlFreeFormatRequest request = new PublicControlFreeFormatRequest();
        request.setSenderChannelCode(senderChannel);
        request.setSenderParticipantCode(senderParticipant);
        request.setReceiverChannelCode(receiverChannel);
        request.setReceiverParticipantCode(receiverParticipant);
        request.setContent(content);
        return request;
    }
}
