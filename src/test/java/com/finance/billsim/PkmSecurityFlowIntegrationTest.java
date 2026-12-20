package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.SecurityKeyRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SecurityKeyMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.Sm2KeyService;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.security.pkm-signature-policy=ALLOW_UNBOUND",
    "spring.datasource.url=jdbc:h2:mem:billsim-pkm;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class PkmSecurityFlowIntegrationTest {
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final AtomicInteger SEQUENCE = new AtomicInteger(50000);

    @Autowired
    private Sm2KeyService sm2KeyService;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private SecurityKeyMapper securityKeyMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void prepareChannels() {
        jdbcTemplate.update("DELETE FROM sim_security_key");
        jdbcTemplate.update(
            "DELETE FROM sim_business_channel WHERE channel_code IN ('100001', '100099', '100098')"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel (channel_code, channel_name, channel_type, channel_status, internal_flag) "
                + "VALUES ('100001', '测试渠道100001', 'MT01', 'ST01', TRUE)"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel (channel_code, channel_name, channel_type, channel_status, internal_flag) "
                + "VALUES ('100099', '测试渠道100099', 'MT01', 'ST01', TRUE)"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel (channel_code, channel_name, channel_type, channel_status, internal_flag) "
                + "VALUES ('100098', '停用测试渠道100098', 'MT01', 'ST02', TRUE)"
        );
    }

    @Test
    void registersSystemKeyAndChannelKey() {
        String memberId = "100001";
        String channelKey = sm2KeyService.publicKeyDerHex(
            sm2KeyService.generateEphemeralKeyPair()
        );
        InboundResult request = inboundMessageService.handle(
            payload(
                "PKM.001.001",
                memberId,
                pkm001Body(memberId)
            )
        );
        assertThat(request.getStatus()).isEqualTo("COMPLETED");

        SecurityKeyRecord systemKey = securityKeyMapper.findActive(
            memberId,
            "SYSTEM_DELIVERY"
        );
        assertThat(systemKey).isNotNull();
        assertThat(systemKey.getKeyStatus()).isEqualTo("ACTIVE");

        List<MessageRecord> requestMessages =
            messageMapper.findByCorrelationId(request.getTraceId());
        assertThat(requestMessages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("PKM.001.001", "PKM.002.001");
        MessageRecord pkm002 = requestMessages.stream()
            .filter((message) -> "PKM.002.001".equals(message.getMessageCode()))
            .findFirst()
            .orElse(null);
        assertThat(pkm002).isNotNull();
        MessagePayloadRecord pkm002Payload = messageMapper.findPayload(pkm002.getId());
        String pkm002Xml = pkm002Payload.getRawXml();
        assertThat(pkm002Xml).contains(
            "<CPEPk>" + sm2KeyService.systemEncryptionPublicKey() + "</CPEPk>"
        );
        assertThat(pkm002Xml).doesNotContain("<CdesSgntr>SIMULATED</CdesSgntr>");
        // F-02: PKM.002 下行报文头 OrigSender=000000, OrigReceiver=memberId, 参与者类型为空格
        TransportHeader pkm002Header = headerCodec.parse(pkm002Payload.getRawTransportBytes()).getHeader();
        assertThat(pkm002Header.getOriginalSender()).isEqualTo("000000");
        assertThat(pkm002Header.getOriginalReceiver()).isEqualTo(memberId);
        assertThat((char) pkm002Payload.getRawTransportBytes()[179]).isEqualTo(' ');
        assertThat((char) pkm002Payload.getRawTransportBytes()[180]).isEqualTo(' ');
        // F-06: PKM CreDtTm 为秒级 ISODateTime（不含毫秒）
        assertThat(pkm002Xml).containsPattern("<CreDtTm>\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}</CreDtTm>");

        InboundResult registration = inboundMessageService.handle(
            payload(
                "PKM.003.001",
                memberId,
                pkm003Body(memberId, channelKey)
            )
        );
        assertThat(registration.getStatus()).isEqualTo("COMPLETED");

        SecurityKeyRecord channelKeyRecord = securityKeyMapper.findActive(
            memberId,
            "CHANNEL"
        );
        assertThat(channelKeyRecord).isNotNull();
        assertThat(channelKeyRecord.getKeyValue()).isEqualTo(channelKey);
        assertThat(channelKeyRecord.getKeyVersion()).isEqualTo(1);

        // F-04: 同一公钥转小写重复登记必须幂等，不新增版本
        InboundResult lowerCaseRetry = inboundMessageService.handle(
            payload(
                "PKM.003.001",
                memberId,
                pkm003Body(memberId, channelKey.toLowerCase(Locale.ROOT))
            )
        );
        assertThat(lowerCaseRetry.getStatus()).isEqualTo("COMPLETED");
        SecurityKeyRecord afterLower = securityKeyMapper.findActive(memberId, "CHANNEL");
        assertThat(afterLower.getKeyVersion()).isEqualTo(1);
        assertThat(afterLower.getKeyValue()).isEqualTo(channelKey);

        // F-04: 130 位未压缩裸点坐标 HEX 必须拒绝
        String rawPointHex = sm2KeyService.publicKeyHex(
            sm2KeyService.generateEphemeralKeyPair()
        );
        InboundResult rawPointRejected = inboundMessageService.handle(
            payload(
                "PKM.003.001",
                memberId,
                pkm003Body(memberId, rawPointHex)
            )
        );
        assertThat(rawPointRejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rawPointRejected.getResultMessage()).contains("标准 DER");
        assertThat(securityKeyMapper.findActive(memberId, "CHANNEL").getKeyVersion()).isEqualTo(1);

        List<MessageRecord> registrationMessages =
            messageMapper.findByCorrelationId(registration.getTraceId());
        assertThat(registrationMessages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("PKM.003.001", "CIM.001.002");
    }

    @Test
    void rejectsChannelKeyBeforeSystemKeyDelivery() {
        String memberId = "100099";
        String channelKey = sm2KeyService.publicKeyDerHex(
            sm2KeyService.generateEphemeralKeyPair()
        );
        InboundResult result = inboundMessageService.handle(
            payload(
                "PKM.003.001",
                memberId,
                pkm003Body(memberId, channelKey)
            )
        );
        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(securityKeyMapper.findActive(memberId, "CHANNEL")).isNull();
    }

    @Test
    void rejectsUnregisteredDisabledAndReservedChannelsWithF0OFailureCode() {
        // 未登记渠道
        InboundResult unknown = inboundMessageService.handle(
            payload("PKM.001.001", "999888", pkm001Body("999888"))
        );
        assertThat(unknown.getStatus()).isEqualTo("REJECTED");
        assertThat(unknown.getResultMessage()).contains("未登记");
        MessageRecord unknownPkm002 = messageMapper.findByCorrelationId(unknown.getTraceId()).stream()
            .filter(m -> "PKM.002.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("未找到失败 PKM.002"));
        String unknownXml = messageMapper.findPayload(unknownPkm002.getId()).getRawXml();
        assertThat(unknownXml).contains("<PrcCd>F0O100001</PrcCd>");
        assertThat(unknownXml).doesNotContain("<AnsInf>");

        // 已停用渠道
        InboundResult disabled = inboundMessageService.handle(
            payload("PKM.001.001", "100098", pkm001Body("100098"))
        );
        assertThat(disabled.getStatus()).isEqualTo("REJECTED");
        assertThat(disabled.getResultMessage()).contains("已停用");

        // 保留代码 000000 / 999999
        InboundResult exchangeSelf = inboundMessageService.handle(
            payload("PKM.001.001", "000000", pkm001Body("000000"))
        );
        assertThat(exchangeSelf.getStatus()).isEqualTo("REJECTED");

        InboundResult broadcastSelf = inboundMessageService.handle(
            payload("PKM.001.001", "999999", pkm001Body("999999"))
        );
        assertThat(broadcastSelf.getStatus()).isEqualTo("REJECTED");

        // 机构 A（100000）PKM.002 下行报文头参与者类型必须为空格
        InboundResult participantA = inboundMessageService.handle(
            payload("PKM.001.001", "100000", pkm001Body("100000"))
        );
        assertThat(participantA.getStatus()).isEqualTo("COMPLETED");
        MessageRecord pkm002ToA = messageMapper.findByCorrelationId(participantA.getTraceId()).stream()
            .filter(m -> "PKM.002.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("未找到发往机构 A 的 PKM.002"));
        MessagePayloadRecord pkm002ToAPayload = messageMapper.findPayload(pkm002ToA.getId());
        assertThat((char) pkm002ToAPayload.getRawTransportBytes()[179]).isEqualTo(' ');
        assertThat((char) pkm002ToAPayload.getRawTransportBytes()[180]).isEqualTo(' ');
    }

    private byte[] payload(String code, String sender, String body) {
        String messageId = nextMessageId(sender);
        TransportHeader header = headerFactory.outgoing(
            code,
            messageId,
            sender,
            "000000",
            sender,
            "000000",
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }

    private String pkm001Body(String memberId) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(memberId)
            + "<MbrId>" + memberId + "</MbrId>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    private String pkm003Body(String memberId, String publicKey) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(memberId)
            + "<MbrId>" + memberId + "</MbrId>"
            + "<MbrPk>" + publicKey + "</MbrPk>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    private String msgId(String senderChannel) {
        return "<MsgId><Id>" + nextMessageId(senderChannel) + "</Id><CreDtTm>"
            + LocalDateTime.now().format(DATE_TIME)
            + "</CreDtTm></MsgId>";
    }

    private String nextMessageId(String senderChannel) {
        return senderChannel
            + "000000000"
            + DateTimeFormatter.BASIC_ISO_DATE.format(
                businessDateProvider.currentDate()
            )
            + String.format("%010d", SEQUENCE.incrementAndGet());
    }
}
