package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-inbound-message-id;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class InboundMessageIdAndDuplicateIntegrationTest {
    private static final String CCM005 = "CCM.005.002";
    private static final String CCM006 = "CCM.006.002";
    private static final String PKM001 = "PKM.001.001";
    private static final String PKM002 = "PKM.002.001";
    private static final String CIM001 = "CIM.001.002";
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final AtomicInteger SEQUENCE = new AtomicInteger(0);

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void rejectsNon33NumericMessageIdWithDedicatedCcm006AndPkm002() {
        InboundResult result = inboundMessageService.handle(
            payload("1005960000000000000001", "100596")
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("MESSAGE_ID_FORMAT_INVALID");
        assertRejectedWith(result, "MESSAGE_ID_FORMAT_INVALID", CCM006);

        InboundResult pkmResult = inboundMessageService.handle(
            pkm001Payload("1005960000000000000002", "100596")
        );
        assertThat(pkmResult.getStatus()).isEqualTo("REJECTED");
        assertRejectedWith(pkmResult, "MESSAGE_ID_FORMAT_INVALID", PKM002);
    }

    @Test
    void rejectsMessageIdDateThatIsNotCurrentBusinessDate() {
        String messageId = messageId(
            "100596",
            "000000000",
            businessDateProvider.currentDate().minusDays(1)
        );
        InboundResult result = inboundMessageService.handle(
            payload(messageId, "100596")
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("MESSAGE_ID_DATE_NOT_CURRENT");
        assertRejectedWith(result, "MESSAGE_ID_DATE_NOT_CURRENT", CCM006);
    }

    @Test
    void rejectsChannelLevelMessageIdWithInstitutionParticipantSegment() {
        String messageId = messageId(
            "100596",
            "000023129",
            businessDateProvider.currentDate()
        );
        InboundResult result = inboundMessageService.handle(
            payload(messageId, "100596")
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage())
            .contains("MESSAGE_ID_PARTICIPANT_MISMATCH");
        assertRejectedWith(result, "MESSAGE_ID_PARTICIPANT_MISMATCH", CCM006);
    }

    @Test
    void acceptsChannelLevelMessageIdWithZeroParticipantSegment() {
        InboundResult result = inboundMessageService.handle(
            payload(
                messageId(
                    "100596",
                    "000000000",
                    businessDateProvider.currentDate()
                ),
                "100596"
            )
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CCM.005.002", "CCM.006.002");
    }

    @Test
    void duplicateCcm005ReturnsSuccessCcm006WithoutSecondBusinessEffect() {
        String messageId = messageId(
            "100596",
            "000000000",
            businessDateProvider.currentDate()
        );
        byte[] payload = payload(messageId, "100596");

        InboundResult first = inboundMessageService.handle(payload);
        InboundResult duplicate = inboundMessageService.handle(payload);

        assertThat(first.getStatus()).isEqualTo("COMPLETED");
        assertThat(duplicate.getStatus()).isEqualTo(InboundResult.STATUS_DUPLICATE);
        assertThat(duplicate.getResultMessage()).contains("重复报文");
        assertThat(messageMapper.countByMessageId(messageId)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message WHERE message_code = ? AND message_id = ?",
            Long.class,
            CCM005,
            messageId
        )).isEqualTo(1L);
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            first.getTraceId()
        );
        assertThat(messages)
            .filteredOn(message -> CIM001.equals(message.getMessageCode()))
            .isEmpty();
        assertThat(messages)
            .filteredOn(message -> CCM006.equals(message.getMessageCode()))
            .hasSize(2)
            .anySatisfy(message -> assertThat(
                messageMapper.findPayload(message.getId()).getRawXml()
            ).contains("原申请已收到（重复报文）"));
    }

    @Test
    void duplicateRejectedCcm005ReturnsFailureCcm006() {
        String messageId = messageId(
            "100596",
            "000000000",
            businessDateProvider.currentDate().minusDays(1)
        );
        byte[] rejectedPayload = ccm005Payload(messageId, "100596", "TM00");

        InboundResult first = inboundMessageService.handle(rejectedPayload);
        InboundResult duplicate = inboundMessageService.handle(rejectedPayload);

        assertThat(first.getStatus()).isEqualTo("REJECTED");
        assertThat(duplicate.getStatus()).isEqualTo(InboundResult.STATUS_DUPLICATE);
        assertThat(duplicate.getResultMessage()).contains("重复报文");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            first.getTraceId()
        );
        assertThat(messages)
            .filteredOn(message -> CIM001.equals(message.getMessageCode()))
            .isEmpty();
        assertThat(messages)
            .filteredOn(message -> CCM006.equals(message.getMessageCode()))
            .hasSize(2)
            .anySatisfy(message -> {
                String xml = messageMapper.findPayload(message.getId()).getRawXml();
                assertThat(xml).contains("原申请已被拒绝（重复报文）");
                assertThat(xml).doesNotContain("<PrcCd>R0I000000</PrcCd>");
            });
    }

    @Test
    void duplicateCcm008ReturnsSuccessCim001WithoutSecondBusinessEffect() {
        String messageId = messageId(
            "100596",
            "000023129",
            businessDateProvider.currentDate()
        );
        byte[] payload = ccm008Payload(messageId, "100596", "000023129");

        InboundResult first = inboundMessageService.handle(payload);
        InboundResult duplicate = inboundMessageService.handle(payload);

        assertThat(first.getStatus()).isEqualTo("COMPLETED");
        assertThat(duplicate.getStatus()).isEqualTo(InboundResult.STATUS_DUPLICATE);
        assertThat(messageMapper.countByMessageId(messageId)).isEqualTo(1L);
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            first.getTraceId()
        );
        assertThat(messages)
            .filteredOn(message -> CIM001.equals(message.getMessageCode()))
            .anySatisfy(message -> assertThat(
                messageMapper.findPayload(message.getId()).getRawXml()
            ).contains("原申请已收到（重复报文）"));
    }

    @Test
    void duplicateMessageIdFromAnotherChannelIsConflict() {
        String messageId = messageId(
            "100596",
            "000000000",
            businessDateProvider.currentDate()
        );
        inboundMessageService.handle(payload(messageId, "100596"));

        assertThatThrownBy(() -> inboundMessageService.handle(
            payload(messageId, "100000")
        ))
            .isInstanceOfSatisfying(
                ProtocolException.class,
                exception -> assertThat(exception.getCode())
                    .isEqualTo("MESSAGE_ID_CONFLICT")
            );
    }

    private void assertRejectedWith(
        InboundResult result,
        String processingCode,
        String expectedResponseCode
    ) {
        MessageRecord source = messageMapper.findById(result.getMessageInstanceId());
        assertThat(source.getProcessingResultCode()).isEqualTo(processingCode);
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .filteredOn(message -> expectedResponseCode.equals(message.getMessageCode()))
            .isNotEmpty();
    }

    private byte[] pkm001Payload(String messageId, String senderChannel) {
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<MbrId>" + senderChannel + "</MbrId>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            PKM001,
            messageId,
            senderChannel,
            "000000",
            senderChannel,
            "000000",
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] payload(String messageId, String senderChannel) {
        return ccm005Payload(messageId, senderChannel, "TM00");
    }

    private byte[] ccm005Payload(
        String messageId,
        String senderChannel,
        String actionType
    ) {
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<ActnTp><TpMk>" + actionType + "</TpMk></ActnTp>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            CCM005,
            messageId,
            senderChannel,
            "000000",
            senderChannel,
            "000000",
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] ccm008Payload(
        String messageId,
        String senderChannel,
        String senderParticipant
    ) {
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<Sndr><MbrId>" + senderChannel + "</MbrId><BrId>" + senderParticipant + "</BrId></Sndr>"
            + "<Rcvr><MbrId>000000</MbrId><RvBrId>000000000</RvBrId></Rcvr>"
            + "<MsgCnts><Cnts>重复报文校验测试</Cnts></MsgCnts>"
            + "</MainBody></Document>";
        TransportHeader header = headerFactory.outgoing(
            "CCM.008.002",
            messageId,
            senderChannel,
            "000000",
            senderChannel,
            "000000",
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }

    private String messageId(String channel, String participant, LocalDate date) {
        return channel
            + participant
            + DateTimeFormatter.BASIC_ISO_DATE.format(date)
            + String.format("%010d", SEQUENCE.incrementAndGet());
    }
}
