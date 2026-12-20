package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SecurityKeyMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.Ccm013CertificateInfo;
import com.finance.billsim.service.Ccm013CertificateService;
import com.finance.billsim.service.ChannelCertificateService;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.Sm2KeyService;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "simulator.security.key-store-directory=target/test-keys-pkm-signature",
    "spring.datasource.url=jdbc:h2:mem:billsim-pkm-signature;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class PkmSignatureIntegrationTest {
    private static final String PKM001 = "PKM.001.001";
    private static final String PKM002 = "PKM.002.001";
    private static final String PKM003 = "PKM.003.001";
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private SecurityKeyMapper securityKeyMapper;

    @Autowired
    private Ccm013CertificateService certificateService;

    @Autowired
    private ChannelCertificateService channelCertificateService;

    @Autowired
    private Sm2KeyService sm2KeyService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetKeysAndCertificates() {
        jdbcTemplate.update("DELETE FROM sim_security_key");
        jdbcTemplate.update("DELETE FROM sim_channel_certificate");
    }

    @Test
    void validSignedPkm001ReturnsSystemKeyAndPkm003RegistersChannelKey() {
        bindCertificate("100596");

        InboundResult systemKey = inboundMessageService.handle(
            pkm001Payload("100596")
        );
        assertThat(systemKey.getStatus()).isEqualTo("COMPLETED");
        assertThat(securityKeyMapper.findActive("100596", "SYSTEM_DELIVERY"))
            .isNotNull();
        assertThat(messageMapper.findByCorrelationId(systemKey.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains(PKM001, PKM002);

        String channelPublicKey = sm2KeyService.publicKeyDerHex(
            sm2KeyService.generateEphemeralKeyPair()
        );
        InboundResult channelKey = inboundMessageService.handle(
            pkm003Payload("100596", channelPublicKey)
        );
        assertThat(channelKey.getStatus()).isEqualTo("COMPLETED");
        assertThat(securityKeyMapper.findActive("100596", "CHANNEL"))
            .isNotNull();
        assertThat(securityKeyMapper.findActive("100596", "CHANNEL").getKeyValue())
            .isEqualTo(channelPublicKey);
    }

    @Test
    void tamperedSignatureIsRejectedWithFailurePkm002() {
        bindCertificate("100596");
        String messageId = messageIdService.nextChannelMessageId(
            "100596",
            "000000000"
        );
        String body = pkm001Body("100596", messageId);
        String mainBody = certificateService.extractMainBody(body);
        String signature = certificateService.signNakedAsChannel("100596", mainBody);
        // 篡改签名最后一个字符，保持 Base64 结构。
        char last = signature.charAt(signature.length() - 1);
        String tampered = signature.substring(0, signature.length() - 1)
            + (last == 'A' ? 'B' : 'A');
        String signedBody = certificateService.applySignature(
            body,
            "PtcptSgntr",
            tampered
        );

        InboundResult result = inboundMessageService.handle(
            payload(PKM001, messageId, "100596", signedBody)
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("数字签名验证失败");
        assertThat(securityKeyMapper.findActive("100596", "SYSTEM_DELIVERY"))
            .isNull();
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .filteredOn(message -> PKM002.equals(message.getMessageCode()))
            .isNotEmpty();
    }

    @Test
    void memberIdDifferentFromTransportSenderIsRejected() {
        bindCertificate("100596");
        String messageId = messageIdService.nextChannelMessageId(
            "100596",
            "000000000"
        );
        String body = pkm001Body("100597", messageId);
        String mainBody = certificateService.extractMainBody(body);
        String signedBody = certificateService.applySignature(
            body,
            "PtcptSgntr",
            certificateService.signNakedAsChannel("100596", mainBody)
        );

        InboundResult result = inboundMessageService.handle(
            payload(PKM001, messageId, "100596", signedBody)
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("MbrId");
        assertThat(securityKeyMapper.findActive("100597", "SYSTEM_DELIVERY"))
            .isNull();
    }

    @Test
    void unboundCertificateIsRejectedUnderEnforcePolicy() {
        // 不绑定 100597 的 CCM013 证书，只在本机生成签名证书。
        InboundResult result = inboundMessageService.handle(
            pkm001Payload("100597")
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("CERTIFICATE_NOT_BOUND");
        assertThat(securityKeyMapper.findActive("100597", "SYSTEM_DELIVERY"))
            .isNull();
    }

    @Test
    void pkm002CdesSgntrVerifiesWithCcm013ExchangeCertificateAndPkm003AcceptsDerHex() throws Exception {
        bindCertificate("100596");

        InboundResult systemKey = inboundMessageService.handle(pkm001Payload("100596"));
        assertThat(systemKey.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findPayload(systemKey.getMessageInstanceId()).getSignatureResult())
            .isEqualTo("VERIFIED");

        MessageRecord pkm002 = messageMapper.findByCorrelationId(systemKey.getTraceId()).stream()
            .filter(message -> PKM002.equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("未找到 PKM.002.001"));
        assertThat(pkm002.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findPayload(pkm002.getId()).getSignatureResult())
            .isEqualTo("SIGNED_SM2");

        String pkm002Xml = messageMapper.findPayload(pkm002.getId()).getRawXml();
        String mainBody = certificateService.extractMainBody(pkm002Xml);
        int start = pkm002Xml.indexOf("<CdesSgntr>") + "<CdesSgntr>".length();
        int end = pkm002Xml.indexOf("</CdesSgntr>");
        byte[] sigBytes = java.util.Base64.getDecoder().decode(pkm002Xml.substring(start, end));
        byte[] pubKeyDer = org.bouncycastle.util.encoders.Hex.decode(
            certificateService.exchangeSigningPublicKeyDerHex()
        );
        java.security.PublicKey exchangePublicKey = java.security.KeyFactory
            .getInstance("EC", "BC")
            .generatePublic(new java.security.spec.X509EncodedKeySpec(pubKeyDer));
        java.security.Signature verifier = java.security.Signature.getInstance("SM3withSM2", "BC");
        verifier.initVerify(exchangePublicKey);
        verifier.update(mainBody.getBytes(StandardCharsets.UTF_8));
        assertThat(verifier.verify(sigBytes)).isTrue();

        String derPublicKeyHex = sm2KeyService.publicKeyDerHex(
            sm2KeyService.generateEphemeralKeyPair()
        );
        assertThat(derPublicKeyHex.length()).isGreaterThan(130);
        InboundResult channelKey = inboundMessageService.handle(
            pkm003Payload("100596", derPublicKeyHex)
        );
        assertThat(channelKey.getStatus()).isEqualTo("COMPLETED");
        assertThat(securityKeyMapper.findActive("100596", "CHANNEL").getKeyValue())
            .isEqualTo(derPublicKeyHex);
    }

    private void bindCertificate(String channelCode) {
        Ccm013CertificateInfo certificate =
            certificateService.rotateChannelCertificate(channelCode);
        MessageRecord source = new MessageRecord();
        source.setId(1L);
        source.setMessageId(messageIdService.nextChannelMessageId(
            channelCode,
            "000000000"
        ));
        source.setSenderChannelCode(channelCode);
        ChannelCertificateRecord record = channelCertificateService.bind(
            channelCode,
            certificate,
            source
        );
        assertThat(record.getCertificateStatus()).isEqualTo("ACTIVE");
    }

    private byte[] pkm001Payload(String channelCode) {
        String messageId = messageIdService.nextChannelMessageId(
            channelCode,
            "000000000"
        );
        String body = pkm001Body(channelCode, messageId);
        String mainBody = certificateService.extractMainBody(body);
        String signedBody = certificateService.applySignature(
            body,
            "PtcptSgntr",
            certificateService.signNakedAsChannel(channelCode, mainBody)
        );
        return payload(PKM001, messageId, channelCode, signedBody);
    }

    private byte[] pkm003Payload(String channelCode, String publicKey) {
        String messageId = messageIdService.nextChannelMessageId(
            channelCode,
            "000000000"
        );
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId)
            + "<MbrId>" + channelCode + "</MbrId>"
            + "<MbrPk>" + publicKey + "</MbrPk>"
            + "</MainBody><PtcptSgntr>PLACEHOLDER</PtcptSgntr></Document>";
        String mainBody = certificateService.extractMainBody(body);
        String signedBody = certificateService.applySignature(
            body,
            "PtcptSgntr",
            certificateService.signNakedAsChannel(channelCode, mainBody)
        );
        return payload(PKM003, messageId, channelCode, signedBody);
    }

    private String pkm001Body(String channelCode, String messageId) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId)
            + "<MbrId>" + channelCode + "</MbrId>"
            + "</MainBody><PtcptSgntr>PLACEHOLDER</PtcptSgntr></Document>";
    }

    private String msgId(String messageId) {
        return "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(LocalDateTime.now()) + "</CreDtTm></MsgId>";
    }

    private byte[] payload(
        String code,
        String messageId,
        String channelCode,
        String body
    ) {
        TransportHeader header = headerFactory.outgoing(
            code,
            messageId,
            channelCode,
            "000000",
            channelCode,
            "000000",
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }
}
