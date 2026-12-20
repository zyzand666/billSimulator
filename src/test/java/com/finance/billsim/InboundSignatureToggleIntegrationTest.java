package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.domain.ChannelCertificateRecord;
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
import com.finance.billsim.web.ParameterConfigController;
import com.finance.billsim.web.PkmAdminController;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "simulator.security.key-store-directory=target/test-keys-signature-toggle",
    "simulator.security.pkm-signature-policy=ENFORCE",
    "simulator.inbound-validation.verify-inbound-signature=true",
    "simulator.inbound-validation.require-certificate-binding=true",
    "simulator.inbound-validation.require-login=false",
    "simulator.inbound-validation.require-pkm-registration=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-signature-toggle;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class InboundSignatureToggleIntegrationTest {
    private static final String CCM013 = "CCM.013.002";
    private static final String PKM001 = "PKM.001.001";
    private static final String PKM003 = "PKM.003.001";
    private static final String CHANNEL = "100596";
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private InboundValidationPolicy validationPolicy;

    @Autowired
    private ParameterConfigController parameterConfigController;

    @Autowired
    private PkmAdminController pkmAdminController;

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
    void resetState() {
        jdbcTemplate.update("DELETE FROM sim_security_key");
        jdbcTemplate.update("DELETE FROM sim_channel_certificate");
        validationPolicy.setVerifyInboundSignature(true);
    }

    @Test
    void toggleOffAllowsPlaceholderSignaturesForCcm013Pkm001AndPkm003AndToggleOnReenforces() {
        // 1. 默认开启验签：CCM.013 占位签名被拒
        InboundResult rejectedCcm013 = inboundMessageService.handle(
            ccm013Payload(CHANNEL, "CC00", "SIMULATED")
        );
        assertThat(rejectedCcm013.getStatus()).isEqualTo("REJECTED");
        assertThat(rejectedCcm013.getResultMessage()).contains("数字证书签名验证失败");
        assertThat(channelCertificateService.findActive(CHANNEL)).isNull();

        // 2. 通过参数配置 API 关闭入站报文验签
        Map<String, Object> updated = parameterConfigController.updateVerifyInboundSignature(false);
        assertThat(updated).containsEntry("verifyInboundSignature", false);
        assertThat(pkmAdminController.overview()).containsEntry("verifyInboundSignature", false);

        // 3. 关闭验签后：CCM.013 (CC00) 占位签名成功绑定本机模拟证书
        InboundResult boundCcm013 = inboundMessageService.handle(
            ccm013Payload(CHANNEL, "CC00", "SIMULATED")
        );
        assertThat(boundCcm013.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findPayload(boundCcm013.getMessageInstanceId()).getSignatureResult())
            .isEqualTo("SKIPPED_BY_CONFIGURATION");
        ChannelCertificateRecord activeCert = channelCertificateService.findActive(CHANNEL);
        assertThat(activeCert).isNotNull();
        assertThat(activeCert.getCertificateStatus()).isEqualTo("ACTIVE");

        // 4. 关闭验签后：PKM.001 占位签名成功返回系统加密公钥并记 SKIPPED_BY_CONFIGURATION
        InboundResult okPkm001 = inboundMessageService.handle(
            pkm001Payload(CHANNEL, "SIMULATED")
        );
        assertThat(okPkm001.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findPayload(okPkm001.getMessageInstanceId()).getSignatureResult())
            .isEqualTo("SKIPPED_BY_CONFIGURATION");
        assertThat(securityKeyMapper.findActive(CHANNEL, "SYSTEM_DELIVERY")).isNotNull();

        // 5. 关闭验签后：PKM.003 占位签名成功登记渠道加密公钥并记 SKIPPED_BY_CONFIGURATION
        String channelPublicKey = sm2KeyService.publicKeyDerHex(
            sm2KeyService.generateEphemeralKeyPair()
        );
        InboundResult okPkm003 = inboundMessageService.handle(
            pkm003Payload(CHANNEL, channelPublicKey, "SIMULATED")
        );
        assertThat(okPkm003.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findPayload(okPkm003.getMessageInstanceId()).getSignatureResult())
            .isEqualTo("SKIPPED_BY_CONFIGURATION");
        assertThat(securityKeyMapper.findActive(CHANNEL, "CHANNEL")).isNotNull();
        assertThat(securityKeyMapper.findActive(CHANNEL, "CHANNEL").getKeyValue())
            .isEqualTo(channelPublicKey);

        // 6. 关闭验签后：CCM.013 (CC02) 占位签名可撤销当前生效证书；再次撤销因无生效证书仍拒绝
        InboundResult revokedCcm013 = inboundMessageService.handle(
            ccm013Payload(CHANNEL, "CC02", "SIMULATED")
        );
        assertThat(revokedCcm013.getStatus()).isEqualTo("COMPLETED");
        assertThat(channelCertificateService.findActive(CHANNEL)).isNull();

        InboundResult revokeAgain = inboundMessageService.handle(
            ccm013Payload(CHANNEL, "CC02", "SIMULATED")
        );
        assertThat(revokeAgain.getStatus()).isEqualTo("REJECTED");
        assertThat(revokeAgain.getResultMessage()).contains("没有生效中的数字证书");

        // 7. 重新开启验签：立即恢复强验签拦截
        Map<String, Object> restored = parameterConfigController.updateVerifyInboundSignature(true);
        assertThat(restored).containsEntry("verifyInboundSignature", true);

        InboundResult rejectedAgain = inboundMessageService.handle(
            ccm013Payload(CHANNEL, "CC00", "SIMULATED")
        );
        assertThat(rejectedAgain.getStatus()).isEqualTo("REJECTED");
        assertThat(rejectedAgain.getResultMessage()).contains("数字证书签名验证失败");
    }

    @Test
    void toggleOffExtractsEmbeddedCertFromPkcs7WithMismatchedMainBody() {
        validationPolicy.setVerifyInboundSignature(false);

        // 用另一段 MainBody 生成真实 PKCS#7，使签名与实际报文不匹配但内嵌有效 SM2 证书
        Ccm013CertificateInfo rotated = certificateService.rotateChannelCertificate("100597");
        String mismatchedPkcs7 = certificateService.signAsChannel(
            "100597",
            "<MainBody><MsgId><Id>000</Id></MsgId></MainBody>"
        );

        InboundResult result = inboundMessageService.handle(
            ccm013Payload("100597", "CC00", mismatchedPkcs7)
        );
        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findPayload(result.getMessageInstanceId()).getSignatureResult())
            .isEqualTo("SKIPPED_BY_CONFIGURATION");
        ChannelCertificateRecord active = channelCertificateService.findActive("100597");
        assertThat(active).isNotNull();
        assertThat(active.getCertificateFingerprint()).isEqualTo(rotated.getFingerprint());
    }

    private byte[] ccm013Payload(String channelCode, String changeType, String signature) {
        String messageId = messageIdService.nextChannelMessageId(channelCode, "000000000");
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId)
            + "<CertNtfctnInf><ChngTp>" + changeType + "</ChngTp></CertNtfctnInf>"
            + "</MainBody><PtcptSgntr>" + signature + "</PtcptSgntr></Document>";
        return payload(CCM013, messageId, channelCode, body);
    }

    private byte[] pkm001Payload(String channelCode, String signature) {
        String messageId = messageIdService.nextChannelMessageId(channelCode, "000000000");
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId)
            + "<MbrId>" + channelCode + "</MbrId>"
            + "</MainBody><PtcptSgntr>" + signature + "</PtcptSgntr></Document>";
        return payload(PKM001, messageId, channelCode, body);
    }

    private byte[] pkm003Payload(String channelCode, String publicKey, String signature) {
        String messageId = messageIdService.nextChannelMessageId(channelCode, "000000000");
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId)
            + "<MbrId>" + channelCode + "</MbrId>"
            + "<MbrPk>" + publicKey + "</MbrPk>"
            + "</MainBody><PtcptSgntr>" + signature + "</PtcptSgntr></Document>";
        return payload(PKM003, messageId, channelCode, body);
    }

    private String msgId(String messageId) {
        return "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(LocalDateTime.now()) + "</CreDtTm></MsgId>";
    }

    private byte[] payload(String code, String messageId, String channelCode, String body) {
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
