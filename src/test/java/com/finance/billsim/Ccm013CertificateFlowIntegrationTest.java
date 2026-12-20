package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.Ccm013AnnouncementResult;
import com.finance.billsim.service.Ccm013CertificateAdminService;
import com.finance.billsim.service.Ccm013CertificateService;
import com.finance.billsim.service.Ccm013CertificateOverview;
import com.finance.billsim.service.Ccm013Verification;
import com.finance.billsim.service.ChannelCertificateService;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.PublicControlMessageService;
import com.finance.billsim.service.PublicControlSendResult;
import com.finance.billsim.web.PublicControlCertificateRequest;
import com.finance.billsim.web.PublicControlExtensionRequest;
import com.finance.billsim.web.PublicControlMessageRequest;
import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.DEROctetString;
import org.bouncycastle.asn1.DERSet;
import org.bouncycastle.asn1.gm.GMObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.Attribute;
import org.bouncycastle.asn1.pkcs.ContentInfo;
import org.bouncycastle.asn1.pkcs.IssuerAndSerialNumber;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.SignedData;
import org.bouncycastle.asn1.pkcs.SignerInfo;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.Certificate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "simulator.runtime-config-path=target/test-runtime-ccm013.properties",
    "simulator.inbound-validation.require-login=true",
    "spring.datasource.url=jdbc:h2:mem:billsim-ccm013;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class Ccm013CertificateFlowIntegrationTest {
    private static final Pattern SIGNATURE = Pattern.compile(
        "(?s)<%s>(.*?)</%s>"
    );

    @Autowired
    private PublicControlMessageService messageService;

    @Autowired
    private Ccm013CertificateAdminService certificateAdminService;

    @Autowired
    private Ccm013CertificateService certificateService;

    @Autowired
    private ChannelCertificateService channelCertificateService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private DownlinkEndpointPolicy endpointPolicy;

    @Test
    void downlinkSingleTargetRecordsPkcs7SignatureAndNoHttpOutbox() {
        PublicControlSendResult result = messageService.send(
            ccm013("SINGLE", "100596", "CC00")
        );

        assertThat(result.getMessageCode()).isEqualTo("CCM.013.002");
        assertThat(result.getDeliveryMode()).isEqualTo("INTERNAL");
        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(result.getOutboxId()).isNull();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            result.getMessageInstanceId()
        )).isZero();
        String xml = messageMapper.findPayload(result.getMessageInstanceId())
            .getRawXml();
        assertThat(xml).contains(
            "<CertNtfctnInf><ChngTp>CC00</ChngTp></CertNtfctnInf>"
        );
        assertThat(xml).doesNotContain("SIMULATED");
        String signature = signatureOf(xml, "CdesSgntr");
        assertThat(signature.length()).isGreaterThan(500);
        Ccm013Verification verification = certificateService.verify(
            signature,
            certificateService.extractMainBody(xml)
        );
        assertThat(verification.isValid()).isTrue();
        assertThat(verification.getCertificate().getSubject())
            .contains("CPES-EXCHANGE");
        assertThat(verification.getCertificate().getSignatureAlgorithm())
            .isEqualToIgnoringCase("SM3WITHSM2");
    }

    @Test
    void downlinkExternalTargetCreatesRealOutboxTask() {
        PublicControlSendResult result = messageService.send(
            ccm013("SINGLE", "100000", "CC00")
        );

        assertThat(result.getDeliveryMode()).isEqualTo("DOWNLINK");
        assertThat(result.getStatus()).isEqualTo("GENERATED");
        assertThat(result.getSendStatus()).isEqualTo("PENDING");
        assertThat(result.getOutboxId()).isNotNull();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            result.getMessageInstanceId()
        )).isEqualTo(1L);
    }

    @Test
    void downlinkBroadcastUsesMarketReceiverAndSingleOutbox() {
        PublicControlSendResult result = messageService.send(
            ccm013("BROADCAST", null, "CC00")
        );

        assertThat(result.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(result.getTargetChannelCode()).isEqualTo("999999");
        assertThat(result.getOutboxId()).isNotNull();
        assertThat(messageMapper.findById(result.getMessageInstanceId())
            .getReceiverParticipantCode()).isEqualTo("999999");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            result.getMessageInstanceId()
        )).isEqualTo(1L);
    }

    @Test
    void downlinkBroadcastFansOutByDeduplicatedExternalChannelEndpoints() {
        String originalStartupDefault = properties.getDownlinkEndpointUrl();
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('109968', 'MT01', '证书外部银行一', 'ACTIVE', 0, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('109969', 'MT01', '证书外部银行二', 'ACTIVE', 0, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        try {
            endpointPolicy.putChannelEndpoint(
                "109968",
                "http://127.0.0.1:19201/cert-shared"
            );
            endpointPolicy.putChannelEndpoint(
                "109969",
                "http://127.0.0.1:19201/cert-shared"
            );

            PublicControlSendResult result = messageService.send(
                ccm013("BROADCAST", null, "CC00")
            );

            assertThat(result.getDeliveryMode()).isEqualTo("BROADCAST");
            assertThat(result.getTargetChannelCode()).isEqualTo("999999");
            assertThat(result.getOutboxIds()).hasSize(2);
            assertThat(result.getOutboxId()).isEqualTo(result.getOutboxIds().get(0));
            List<Map<String, Object>> outboxes = jdbcTemplate.queryForList(
                "SELECT plan_id, target_participant_code, endpoint_url "
                    + "FROM sim_outbox WHERE message_instance_id = ? ORDER BY sequence_no",
                result.getMessageInstanceId()
            );
            assertThat(outboxes).hasSize(2);
            assertThat(outboxes.get(0).get("target_participant_code")).isEqualTo("109968");
            assertThat(outboxes.get(0).get("endpoint_url"))
                .isEqualTo("http://127.0.0.1:19201/cert-shared");
            assertThat(outboxes.get(1).get("target_participant_code")).isEqualTo("999999");
            assertThat(outboxes.get(1).get("endpoint_url"))
                .isEqualTo(originalStartupDefault);
            assertThat(outboxes.get(0).get("plan_id"))
                .isEqualTo(outboxes.get(1).get("plan_id"));

            MessageRecord stored = messageMapper.findById(result.getMessageInstanceId());
            assertThat(stored).isNotNull();
            assertThat(stored.getSendStatus()).isEqualTo("PENDING");

            // 仅配置渠道专属地址且未配置全局默认地址时，只扇出到已配置渠道
            properties.setDownlinkEndpointUrl("");
            endpointPolicy.updateDefaultEndpoint("");

            PublicControlSendResult channelOnly = messageService.send(
                ccm013("BROADCAST", null, "CC00")
            );
            assertThat(channelOnly.getOutboxIds()).hasSize(1);
            Map<String, Object> onlyOutbox = jdbcTemplate.queryForMap(
                "SELECT target_participant_code, endpoint_url FROM sim_outbox WHERE id = ?",
                channelOnly.getOutboxId()
            );
            assertThat(onlyOutbox.get("target_participant_code")).isEqualTo("109968");
            assertThat(onlyOutbox.get("endpoint_url"))
                .isEqualTo("http://127.0.0.1:19201/cert-shared");
        } finally {
            properties.setDownlinkEndpointUrl(originalStartupDefault);
            endpointPolicy.updateDefaultEndpoint("");
            endpointPolicy.removeChannelEndpoint("109968");
            endpointPolicy.removeChannelEndpoint("109969");
            jdbcTemplate.update(
                "DELETE FROM sim_business_channel WHERE channel_code IN ('109968', '109969')"
            );
        }
    }

    @Test
    void downlinkWritesOptionalExtensions() {
        PublicControlExtensionRequest extension = new PublicControlExtensionRequest();
        extension.setName("CertificateScene");
        extension.setValue("首次登录&A");
        PublicControlMessageRequest request = ccm013("SINGLE", "100596", "CC00");
        request.setExtensions(Arrays.asList(extension));

        PublicControlSendResult result = messageService.send(request);

        assertThat(messageMapper.findPayload(result.getMessageInstanceId())
            .getRawXml())
            .contains(
                "<ExtInfs><ExtInf><Name>CertificateScene</Name>"
                    + "<Value>首次登录&amp;A</Value></ExtInf></ExtInfs>"
            );
    }

    @Test
    void downlinkRejectsInvalidChangeTypeScopeAndBroadcastTarget() {
        assertThatThrownBy(() -> messageService.send(
            ccm013("SINGLE", "100596", "CC01")
        ))
            .isInstanceOf(com.finance.billsim.service.BusinessValidationException.class)
            .extracting(exception -> codeOf(exception))
            .isEqualTo("CERTIFICATE_CHANGE_TYPE_INVALID");
        assertThatThrownBy(() -> messageService.send(
            ccm013("ALL", "100596", "CC00")
        ))
            .isInstanceOf(com.finance.billsim.service.BusinessValidationException.class)
            .extracting(exception -> codeOf(exception))
            .isEqualTo("CERTIFICATE_DELIVERY_SCOPE_INVALID");
        PublicControlMessageRequest broadcastWithTarget =
            ccm013("BROADCAST", "100596", "CC00");
        assertThatThrownBy(() -> messageService.send(broadcastWithTarget))
            .isInstanceOf(com.finance.billsim.service.BusinessValidationException.class)
            .extracting(exception -> codeOf(exception))
            .isEqualTo("PUBLIC_CONTROL_TARGET_NOT_APPLICABLE");

        PublicControlExtensionRequest blankName = new PublicControlExtensionRequest();
        blankName.setName("  ");
        blankName.setValue("A");
        PublicControlMessageRequest invalidExtension =
            ccm013("SINGLE", "100596", "CC00");
        invalidExtension.setExtensions(Arrays.asList(blankName));
        assertThatThrownBy(() -> messageService.send(invalidExtension))
            .isInstanceOf(com.finance.billsim.service.BusinessValidationException.class)
            .extracting(exception -> codeOf(exception))
            .isEqualTo("EXTENSION_NAME_INVALID");
    }

    @Test
    void channelAnnouncementBindsCertificateAndExchangeConfirmsWithCim001() {
        Ccm013AnnouncementResult result = certificateAdminService.announce(
            announcement("100596", "CC00")
        );

        assertThat(result.getMessageCode()).isEqualTo("CCM.013.002");
        assertThat(result.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(result.getChangeType()).isEqualTo("CC00");
        assertThat(result.getCertificateStatus()).isEqualTo("ACTIVE");
        assertThat(result.getCertificateFingerprint()).hasSize(64);
        assertThat(result.getSignatureLength()).isGreaterThan(500);
        assertThat(result.getConfirmationMessageInstanceId()).isNotNull();
        assertThat(result.getConfirmationMessageId()).isNotNull();
        assertThat(result.getConfirmationProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(result.getConfirmationResultCode())
            .isEqualTo(properties.getSuccessCode());
        assertThat(result.getConfirmationResultMessage()).contains("绑定成功");

        ChannelCertificateRecord active = channelCertificateService.findActive(
            "100596"
        );
        assertThat(active).isNotNull();
        assertThat(active.getCertificateFingerprint())
            .isEqualTo(result.getCertificateFingerprint());
        assertThat(active.getBoundMessageId()).isEqualTo(result.getMessageId());
        assertThat(active.getChangeType()).isEqualTo("CC00");
        assertThat(active.getValidTo()).isAfter(active.getValidFrom());

        String upXml = messageMapper.findPayload(result.getMessageInstanceId())
            .getRawXml();
        assertThat(upXml).contains(
            "<CertNtfctnInf><ChngTp>CC00</ChngTp></CertNtfctnInf>"
        ).doesNotContain("SIMULATED");
        Ccm013Verification verification = certificateService.verify(
            signatureOf(upXml, "PtcptSgntr"),
            certificateService.extractMainBody(upXml)
        );
        assertThat(verification.isValid()).isTrue();
        assertThat(verification.getCertificate().getFingerprint())
            .isEqualTo(result.getCertificateFingerprint());

        MessageRecord confirmation = messageMapper.findById(
            result.getConfirmationMessageInstanceId()
        );
        assertThat(confirmation.getMessageCode()).isEqualTo("CIM.001.002");
        assertThat(confirmation.getOriginalMessageId())
            .isEqualTo(result.getMessageId());
        assertThat(messageMapper.findPayload(confirmation.getId()).getRawXml())
            .contains(
                "<OrgnlMsgId><Id>" + result.getMessageId() + "</Id>",
                "<PrcCd>" + properties.getSuccessCode() + "</PrcCd>"
            );

        MessageRecord source = messageMapper.findById(result.getMessageInstanceId());
        MessageRecord downlink = messageMapper.findByCorrelationId(
            source.getCorrelationId()
        ).stream()
            .filter(message -> "CCM.013.002".equals(message.getMessageCode())
                && "D".equals(message.getDirection())
                && "100596".equals(message.getReceiverChannelCode()))
            .findFirst()
            .orElse(null);
        // P1-1: 银行类等非平台渠道绑定证书时不立即自动下行 CCM.013，改在首次登录时下发，避免双重下行
        assertThat(downlink).isNull();
    }

    @Test
    void platformChannelBindTriggersAutoDownlinkAndSupportsLongExtensionAndRejectsUnknownChannel() {
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_name, channel_type, channel_status, internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('880005', '测试供应链平台', 'MT05', 'ST01', 1, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        try {
            PublicControlCertificateRequest req = announcement("880005", "CC00");
            com.finance.billsim.web.PublicControlExtensionRequest ext =
                new com.finance.billsim.web.PublicControlExtensionRequest();
            ext.setName("LongNote");
            StringBuilder longVal = new StringBuilder(1200);
            for (int i = 0; i < 1200; i++) {
                longVal.append('A');
            }
            ext.setValue(longVal.toString());
            req.setExtensions(java.util.Collections.singletonList(ext));

            Ccm013AnnouncementResult result = certificateAdminService.announce(req);
            assertThat(result.getProcessingStatus()).isEqualTo("COMPLETED");
            assertThat(result.getCertificateStatus()).isEqualTo("ACTIVE");
            assertThat(result.getAutoDownlinkMessageInstanceId()).isNotNull();
            assertThat(result.getAutoDownlinkMessageId()).isNotBlank();

            MessageRecord source = messageMapper.findById(result.getMessageInstanceId());
            MessageRecord downlink = messageMapper.findByCorrelationId(
                source.getCorrelationId()
            ).stream()
                .filter(message -> "CCM.013.002".equals(message.getMessageCode())
                    && "D".equals(message.getDirection())
                    && "880005".equals(message.getReceiverChannelCode()))
                .findFirst()
                .orElse(null);
            assertThat(downlink).isNotNull();
            assertThat(result.getAutoDownlinkMessageInstanceId()).isEqualTo(downlink.getId());
            assertThat(result.getAutoDownlinkMessageId()).isEqualTo(downlink.getMessageId());
            assertThat(messageMapper.findPayload(downlink.getId()).getSignatureResult())
                .isEqualTo("SIGNED_PKCS7");
        } finally {
            jdbcTemplate.update("DELETE FROM sim_channel_certificate WHERE channel_code = '880005'");
            jdbcTemplate.update("DELETE FROM sim_business_channel WHERE channel_code = '880005'");
        }

        // P2-5: 未登记渠道通过管理端上送 CCM.013 应被拒绝
        assertThatThrownBy(() -> certificateAdminService.announce(announcement("998877", "CC00")))
            .isInstanceOf(com.finance.billsim.service.BusinessValidationException.class);
    }

    @Test
    void channelAnnouncementReplacesPreviousCertificateAndKeepsHistory() {
        Ccm013AnnouncementResult first = certificateAdminService.announce(
            announcement("100596", "CC00")
        );
        Ccm013AnnouncementResult second = certificateAdminService.announce(
            announcement("100596", "CC00")
        );

        assertThat(second.getCertificateFingerprint())
            .isNotEqualTo(first.getCertificateFingerprint());
        assertThat(second.getCertificateStatus()).isEqualTo("ACTIVE");
        ChannelCertificateRecord active = channelCertificateService.findActive(
            "100596"
        );
        assertThat(active.getCertificateFingerprint())
            .isEqualTo(second.getCertificateFingerprint());
        List<ChannelCertificateRecord> history =
            channelCertificateService.findByChannel("100596");
        assertThat(history).extracting(ChannelCertificateRecord::getCertificateStatus)
            .contains("ACTIVE", "REPLACED");
        assertThat(history)
            .filteredOn(record -> "REPLACED".equals(record.getCertificateStatus()))
            .anySatisfy(record -> assertThat(record.getCertificateFingerprint())
                .isEqualTo(first.getCertificateFingerprint()));
    }

    @Test
    void channelAnnouncementRevokesCurrentCertificate() {
        Ccm013AnnouncementResult bound = certificateAdminService.announce(
            announcement("100596", "CC00")
        );
        Ccm013AnnouncementResult revoked = certificateAdminService.announce(
            announcement("100596", "CC02")
        );

        assertThat(revoked.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(revoked.getCertificateStatus()).isEqualTo("REVOKED");
        assertThat(revoked.getConfirmationResultCode())
            .isEqualTo(properties.getSuccessCode());
        assertThat(channelCertificateService.findActive("100596")).isNull();
        ChannelCertificateRecord record = channelCertificateService.findByChannel(
            "100596"
        ).get(0);
        assertThat(record.getCertificateStatus()).isEqualTo("REVOKED");
        assertThat(record.getChangeType()).isEqualTo("CC02");
        assertThat(record.getCertificateFingerprint())
            .isEqualTo(bound.getCertificateFingerprint());
        assertThat(record.getRevokedMessageId()).isEqualTo(revoked.getMessageId());
        assertThat(record.getRevokedAt()).isNotNull();
    }

    @Test
    void channelRevokeWithoutBindingGetsFailureCim001() {
        Ccm013AnnouncementResult result = certificateAdminService.announce(
            announcement("100597", "CC02")
        );

        assertThat(result.getProcessingStatus()).isEqualTo("REJECTED");
        assertThat(result.getCertificateStatus()).isEqualTo("REJECTED");
        assertThat(result.getConfirmationMessageInstanceId()).isNotNull();
        assertThat(result.getConfirmationResultCode())
            .isEqualTo(properties.getFailureCode());
        assertThat(result.getConfirmationResultMessage())
            .contains("没有生效中的数字证书");
        assertThat(channelCertificateService.findActive("100597")).isNull();
    }

    @Test
    void repeatedRevokeRejectsWithoutEchoingPreviousRevokedCertificate() {
        certificateAdminService.announce(announcement("100596", "CC00"));
        Ccm013AnnouncementResult revoked = certificateAdminService.announce(
            announcement("100596", "CC02")
        );
        assertThat(revoked.getProcessingStatus()).isEqualTo("COMPLETED");

        // 渠道已有历史 REVOKED 行时，再次 CC02 必须返回本次拒绝，不能把上一条历史证书
        // 的状态、序列号或指纹当成本次结果回显。
        Ccm013AnnouncementResult repeated = certificateAdminService.announce(
            announcement("100596", "CC02")
        );

        assertThat(repeated.getProcessingStatus()).isEqualTo("REJECTED");
        assertThat(repeated.getCertificateStatus()).isEqualTo("REJECTED");
        assertThat(repeated.getCertificateSerial()).isNull();
        assertThat(repeated.getCertificateSubject()).isNull();
        assertThat(repeated.getCertificateFingerprint()).isNull();
        assertThat(repeated.getCertificateValidFrom()).isNull();
        assertThat(repeated.getCertificateValidTo()).isNull();
        assertThat(repeated.getConfirmationResultCode())
            .isEqualTo(properties.getFailureCode());
        assertThat(repeated.getConfirmationResultMessage())
            .contains("没有生效中的数字证书");
    }

    @Test
    void verifySupportsDetachedMultiCertAndSignedAttrsPkcs7() throws Exception {
        String mainBody = "<MainBody><MsgId><Id>100596000000000202612020000000001</Id>"
            + "<CreDtTm>2026-12-02T12:00:00.000</CreDtTm></MsgId>"
            + "<CertNtfctnInf><ChngTp>CC00</ChngTp></CertNtfctnInf></MainBody>";
        String attachedSig = certificateService.signAsExchange(mainBody);
        ContentInfo attachedOuter = ContentInfo.getInstance(
            Base64.getMimeDecoder().decode(attachedSig)
        );
        SignedData attachedSignedData = SignedData.getInstance(attachedOuter.getContent());
        Certificate exchangeAsn1Cert = Certificate.getInstance(
            attachedSignedData.getCertificates().getObjectAt(0)
        );
        X509Certificate exchangeX509 = (X509Certificate) CertificateFactory
            .getInstance("X.509", "BC")
            .generateCertificate(new ByteArrayInputStream(exchangeAsn1Cert.getEncoded("DER")));

        // 另一张证书放在证书集首位，验证按 IssuerAndSerialNumber 匹配叶证书
        String channelSig = certificateService.signAsChannel("100596", mainBody);
        SignedData channelSignedData = SignedData.getInstance(
            ContentInfo.getInstance(Base64.getMimeDecoder().decode(channelSig)).getContent()
        );
        Certificate otherAsn1Cert = Certificate.getInstance(
            channelSignedData.getCertificates().getObjectAt(0)
        );

        PrivateKey exchangePrivateKey = KeyFactory.getInstance("EC", "BC")
            .generatePrivate(new PKCS8EncodedKeySpec(
                Base64.getDecoder().decode(certificateService.exchangeSigningPrivateKeyBase64())
            ));

        // 1) Detached + 多证书链（非首位）+ 换行 Base64
        Signature rawSigner = Signature.getInstance("SM3withSM2", "BC");
        rawSigner.initSign(exchangePrivateKey);
        rawSigner.update(mainBody.getBytes(StandardCharsets.UTF_8));
        byte[] rawSigBytes = rawSigner.sign();

        AlgorithmIdentifier sm3Alg = new AlgorithmIdentifier(GMObjectIdentifiers.sm3);
        AlgorithmIdentifier sm2Alg = new AlgorithmIdentifier(GMObjectIdentifiers.sm2sign_with_sm3);
        IssuerAndSerialNumber issuerAndSerial = new IssuerAndSerialNumber(
            X500Name.getInstance(exchangeX509.getIssuerX500Principal().getEncoded()),
            exchangeX509.getSerialNumber()
        );
        SignerInfo detachedSignerInfo = new SignerInfo(
            new ASN1Integer(BigInteger.ONE),
            issuerAndSerial,
            sm3Alg,
            null,
            sm2Alg,
            new DEROctetString(rawSigBytes),
            null
        );
        ASN1EncodableVector certChain = new ASN1EncodableVector();
        certChain.add(otherAsn1Cert);
        certChain.add(exchangeAsn1Cert);
        ContentInfo detachedOuter = new ContentInfo(
            PKCSObjectIdentifiers.signedData,
            new SignedData(
                new ASN1Integer(BigInteger.ONE),
                new DERSet(sm3Alg),
                new ContentInfo(PKCSObjectIdentifiers.data, null),
                new DERSet(certChain),
                null,
                new DERSet(detachedSignerInfo)
            )
        );
        String mimeDetachedBase64 = Base64.getMimeEncoder(64, "\r\n".getBytes(StandardCharsets.UTF_8))
            .encodeToString(detachedOuter.getEncoded("DER"));
        Ccm013Verification detachedResult = certificateService.verify(mimeDetachedBase64, mainBody);
        assertThat(detachedResult.isValid()).isTrue();
        assertThat(detachedResult.getCertificate().getSubject()).contains("CPES-EXCHANGE");

        // 2) Detached + SignedAttrs (messageDigest SM3)
        byte[] sm3Digest = MessageDigest.getInstance("SM3", "BC")
            .digest(mainBody.getBytes(StandardCharsets.UTF_8));
        ASN1EncodableVector attrs = new ASN1EncodableVector();
        attrs.add(new Attribute(
            PKCSObjectIdentifiers.pkcs_9_at_contentType,
            new DERSet(PKCSObjectIdentifiers.data)
        ));
        attrs.add(new Attribute(
            PKCSObjectIdentifiers.pkcs_9_at_messageDigest,
            new DERSet(new DEROctetString(sm3Digest))
        ));
        DERSet authAttrs = new DERSet(attrs);
        Signature attrSigner = Signature.getInstance("SM3withSM2", "BC");
        attrSigner.initSign(exchangePrivateKey);
        attrSigner.update(authAttrs.getEncoded("DER"));
        SignerInfo attrSignerInfo = new SignerInfo(
            new ASN1Integer(BigInteger.ONE),
            issuerAndSerial,
            sm3Alg,
            authAttrs,
            sm2Alg,
            new DEROctetString(attrSigner.sign()),
            null
        );
        ContentInfo signedAttrsOuter = new ContentInfo(
            PKCSObjectIdentifiers.signedData,
            new SignedData(
                new ASN1Integer(BigInteger.ONE),
                new DERSet(sm3Alg),
                new ContentInfo(PKCSObjectIdentifiers.data, null),
                new DERSet(certChain),
                null,
                new DERSet(attrSignerInfo)
            )
        );
        String signedAttrsBase64 = Base64.getEncoder()
            .encodeToString(signedAttrsOuter.getEncoded("DER"));
        Ccm013Verification signedAttrsResult = certificateService.verify(signedAttrsBase64, mainBody);
        assertThat(signedAttrsResult.isValid()).isTrue();
        assertThat(signedAttrsResult.getCertificate().getSubject()).contains("CPES-EXCHANGE");

        // 3) 篡改原文时 SignedAttrs 摘要不匹配必须拒绝
        Ccm013Verification tamperedResult = certificateService.verify(
            signedAttrsBase64,
            mainBody.replace("CC00", "CC02")
        );
        assertThat(tamperedResult.isValid()).isFalse();
        assertThat(tamperedResult.getFailureReason()).contains("摘要");
    }

    @Test
    void overviewExposesExchangeCertificateAndChannelBindings() {
        certificateAdminService.announce(announcement("100596", "CC00"));

        Ccm013CertificateOverview overview = certificateAdminService.overview();

        assertThat(overview.getExchange()).isNotNull();
        assertThat(overview.getExchange().getSubject()).contains("CPES-EXCHANGE");
        assertThat(overview.getExchange().getFingerprint()).hasSize(64);
        assertThat(overview.getBindings())
            .filteredOn(binding -> "100596".equals(binding.getChannelCode()))
            .anySatisfy(binding -> {
                assertThat(binding.getChannelName()).isNotBlank();
                assertThat(binding.getStatus()).isEqualTo("ACTIVE");
                assertThat(binding.getCertificateFingerprint()).hasSize(64);
            });
    }

    private PublicControlMessageRequest ccm013(
        String deliveryScope,
        String targetChannelCode,
        String changeType
    ) {
        PublicControlMessageRequest request = new PublicControlMessageRequest();
        request.setMessageCode("CCM.013.002");
        request.setDeliveryScope(deliveryScope);
        request.setTargetChannelCode(targetChannelCode);
        request.setCertificateChangeType(changeType);
        request.setBusinessDays(new ArrayList<>());
        request.setCommonData(new ArrayList<>());
        request.setExtensions(new ArrayList<>());
        return request;
    }

    private PublicControlCertificateRequest announcement(
        String channelCode,
        String changeType
    ) {
        PublicControlCertificateRequest request =
            new PublicControlCertificateRequest();
        request.setChannelCode(channelCode);
        request.setChangeType(changeType);
        request.setExtensions(new ArrayList<>());
        return request;
    }

    private String signatureOf(String xml, String elementName) {
        Matcher matcher = Pattern.compile(
            String.format(
                SIGNATURE.pattern(),
                elementName,
                elementName
            )
        ).matcher(xml);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private String codeOf(Throwable exception) {
        return ((com.finance.billsim.service.BusinessValidationException) exception)
            .getCode();
    }
}
