package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.SecurityKeyRecord;
import com.finance.billsim.persistence.mapper.FileMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SecurityKeyMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.Ccm013AnnouncementResult;
import com.finance.billsim.service.Ccm013CertificateAdminService;
import com.finance.billsim.service.Ccm013CertificateService;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.Sm2KeyService;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.PublicControlCertificateRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.bouncycastle.util.encoders.Hex;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "simulator.security.key-store-directory=target/test-keys-pkm-004",
    "simulator.security.pkm-signature-policy=ENFORCE",
    "simulator.inbound-validation.require-certificate-binding=true",
    "simulator.inbound-validation.require-login=true",
    "simulator.inbound-validation.require-pkm-registration=true",
    "spring.datasource.url=jdbc:h2:mem:billsim-pkm-004;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class Pkm004KeyUpdateIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private Ccm013CertificateAdminService certificateAdminService;

    @Autowired
    private ChannelSessionAdminService channelSessionAdminService;

    @Autowired
    private Ccm013CertificateService certificateService;

    @Autowired
    private Sm2KeyService sm2KeyService;

    @Autowired
    private SecurityKeyMapper securityKeyMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private FileMapper fileMapper;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private DownlinkEndpointPolicy endpointPolicy;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetSecurityState() {
        jdbcTemplate.update("DELETE FROM sim_security_key");
        jdbcTemplate.update("DELETE FROM sim_channel_certificate");
        jdbcTemplate.update("DELETE FROM sim_channel_session_event");
        jdbcTemplate.update("DELETE FROM sim_channel_session");
        jdbcTemplate.update("DELETE FROM sim_business_channel WHERE channel_code = '100888'");
        endpointPolicy.updateDefaultEndpoint("");
        endpointPolicy.removeChannelEndpoint("100000");
        endpointPolicy.removeChannelEndpoint("100888");
        properties.setDownlinkEndpointUrl("http://127.0.0.1:9/ticket-system/downlink");
    }

    @Test
    void broadcastRotatesSystemKeySignsWithExchangeCertValidatesXsdAndSyncsChannels() throws Exception {
        bindAndLogin("100596");
        bindAndLogin("100000");

        String oldSystemKey = sm2KeyService.systemEncryptionPublicKey();
        mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processingStatus").value("COMPLETED"));
        mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100000\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processingStatus").value("COMPLETED"));

        MvcResult mvcResult = mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"BROADCAST\",\"rotateKey\":true}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.messageCode").value("PKM.004.001"))
            .andExpect(jsonPath("$.deliveryScope").value("BROADCAST"))
            .andExpect(jsonPath("$.deliveryMode").value("BROADCAST"))
            .andExpect(jsonPath("$.targetChannelCode").value("999999"))
            .andExpect(jsonPath("$.rotatedKey").value(true))
            .andExpect(jsonPath("$.signatureResult").value("SIGNED_SM2"))
            .andExpect(jsonPath("$.outboxIds").isNotEmpty())
            .andExpect(jsonPath("$.updatedChannelCount").value(2))
            .andReturn();

        JsonNode body = objectMapper.readTree(mvcResult.getResponse().getContentAsString());
        String newSystemKey = body.get("publicKey").asText();
        String previousKey = body.get("previousPublicKey").asText();
        long messageInstanceId = body.get("messageInstanceId").asLong();
        String messageId = body.get("messageId").asText();

        assertThat(newSystemKey).isNotEqualTo(oldSystemKey);
        assertThat(previousKey).isEqualTo(oldSystemKey);
        assertThat(sm2KeyService.systemEncryptionPublicKey()).isEqualTo(newSystemKey);
        assertThat(sm2KeyService.previousSystemEncryptionPublicKey()).isEqualTo(oldSystemKey);
        assertThat(sm2KeyService.isValidEncryptionPublicKey(newSystemKey)).isTrue();

        // 验证概览接口返回共存期归档旧公钥
        mockMvc.perform(get("/api/security/pkm"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.systemKeys[0].publicKey").value(newSystemKey))
            .andExpect(jsonPath("$.systemKeys[0].previousPublicKey").value(oldSystemKey))
            .andExpect(jsonPath("$.systemKeys[0].previousArchivedAt").isNotEmpty());

        // 验证落库报文头、XML 结构与票交所证书 CdesSgntr 真实 SM2 裸签
        MessageRecord pkm004 = messageMapper.findById(messageInstanceId);
        assertThat(pkm004).isNotNull();
        assertThat(pkm004.getMessageCode()).isEqualTo("PKM.004.001");
        assertThat(pkm004.getDirection()).isEqualTo("D");
        assertThat(pkm004.getSenderChannelCode()).isEqualTo("000000");
        assertThat(pkm004.getReceiverChannelCode()).isEqualTo("999999");

        MessagePayloadRecord payload = messageMapper.findPayload(messageInstanceId);
        assertThat(payload).isNotNull();
        assertThat(payload.getSignatureResult()).isEqualTo("SIGNED_SM2");
        TransportHeader broadcastHeader = headerCodec.parse(payload.getRawTransportBytes()).getHeader();
        assertThat(broadcastHeader.getEncryptFlag()).isEqualTo("N");
        assertThat(broadcastHeader.getOriginalSenderType()).isEmpty();
        assertThat(broadcastHeader.getOriginalReceiverType()).isEmpty();
        assertThat((char) payload.getRawTransportBytes()[179]).isEqualTo(' ');
        assertThat((char) payload.getRawTransportBytes()[180]).isEqualTo(' ');
        String xml = payload.getRawXml();
        assertThat(xml).contains("<PukCpeEnc>" + newSystemKey + "</PukCpeEnc>");
        assertCdesSignatureValid(xml);

        // 验证日终报文对账查询严格排除 PKM.004.001（附录1：是否对账=否）
        List<Map<String, Object>> reconRows = fileMapper.findMessageReconciliationData(
            LocalDateTime.now().minusDays(1),
            LocalDateTime.now().plusDays(1)
        );
        for (Map<String, Object> row : reconRows) {
            assertThat(String.valueOf(row.get("message_code"))).isNotEqualTo("PKM.004.001");
            assertThat(String.valueOf(row.get("MESSAGE_CODE"))).isNotEqualTo("PKM.004.001");
        }

        // 验证已交付渠道同步归档旧版本并升级到 v2；未交付渠道 100597 不被伪造记录
        List<SecurityKeyRecord> versions100596 = securityKeyMapper.findByMemberAndType(
            "100596",
            "SYSTEM_DELIVERY"
        );
        assertThat(versions100596).hasSize(2);
        assertThat(versions100596.get(0).getKeyVersion()).isEqualTo(2);
        assertThat(versions100596.get(0).getKeyStatus()).isEqualTo("ACTIVE");
        assertThat(versions100596.get(0).getKeyValue()).isEqualTo(newSystemKey);
        assertThat(versions100596.get(0).getResponseMessageId()).isEqualTo(messageId);
        assertThat(versions100596.get(0).getRequestMessageId()).isNull();
        assertThat(versions100596.get(0).getLinkedMessageCode()).isEqualTo("PKM.004.001");
        assertThat(versions100596.get(1).getKeyVersion()).isEqualTo(1);
        assertThat(versions100596.get(1).getKeyStatus()).isEqualTo("ARCHIVED");
        assertThat(versions100596.get(1).getKeyValue()).isEqualTo(oldSystemKey);

        assertThat(securityKeyMapper.findActive("100597", "SYSTEM_DELIVERY")).isNull();

        // 后续新渠道发起 PKM.001 应获得轮换后的新系统加密公钥
        bindAndLogin("100597");
        mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100597\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processingStatus").value("COMPLETED"))
            .andExpect(jsonPath("$.publicKey").value(newSystemKey));
    }

    @Test
    void singleReissuePreservesSystemKeyAndRoutesInternalOrExternal() throws Exception {
        bindAndLogin("100596");
        bindAndLogin("100000");
        MvcResult pkm001Mvc = mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\"}")
        )
            .andExpect(status().isOk())
            .andReturn();
        mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100000\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processingStatus").value("COMPLETED"));
        String pkm001Id = objectMapper.readTree(pkm001Mvc.getResponse().getContentAsString())
            .get("messageId").asText();
        String currentKey = sm2KeyService.systemEncryptionPublicKey();

        // 内部渠道点对点补发（默认不轮换密钥），不创建 HTTP 下行，且保留原 PKM.001 请求关联
        MvcResult internalMvc = mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"SINGLE\",\"targetChannelCode\":\"100596\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deliveryScope").value("SINGLE"))
            .andExpect(jsonPath("$.deliveryMode").value("INTERNAL"))
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.targetChannelCode").value("100596"))
            .andExpect(jsonPath("$.rotatedKey").value(false))
            .andExpect(jsonPath("$.publicKey").value(currentKey))
            .andExpect(jsonPath("$.sendStatus").value("NOT_REQUIRED"))
            .andExpect(jsonPath("$.outboxIds").isEmpty())
            .andExpect(jsonPath("$.updatedChannelCount").value(1))
            .andReturn();

        String internalPkm004Id = objectMapper.readTree(
            internalMvc.getResponse().getContentAsString()
        ).get("messageId").asText();
        SecurityKeyRecord active100596 = securityKeyMapper.findByMemberAndType(
            "100596",
            "SYSTEM_DELIVERY"
        ).get(0);
        assertThat(active100596.getKeyVersion()).isEqualTo(1);
        assertThat(active100596.getRequestMessageId()).isEqualTo(pkm001Id);
        assertThat(active100596.getResponseMessageId()).isEqualTo(internalPkm004Id);
        assertThat(active100596.getPkm002MessageId()).isNotBlank();
        assertThat(active100596.getPkm002MessageInstanceId()).isNotNull();
        assertThat(active100596.getLinkedMessageCode()).isEqualTo("PKM.004.001");

        // 外部渠道点对点补发，应生成 PENDING 下行任务且接收方为目标 6 位渠道，报文头参与者类型均为空格
        MvcResult externalMvc = mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"SINGLE\",\"targetChannelCode\":\"100000\",\"rotateKey\":false}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deliveryScope").value("SINGLE"))
            .andExpect(jsonPath("$.deliveryMode").value("DOWNLINK"))
            .andExpect(jsonPath("$.status").value("GENERATED"))
            .andExpect(jsonPath("$.targetChannelCode").value("100000"))
            .andExpect(jsonPath("$.rotatedKey").value(false))
            .andExpect(jsonPath("$.sendStatus").value("PENDING"))
            .andExpect(jsonPath("$.outboxId").isNumber())
            .andReturn();

        long externalMsgId = objectMapper.readTree(
            externalMvc.getResponse().getContentAsString()
        ).get("messageInstanceId").asLong();
        MessageRecord externalMsg = messageMapper.findById(externalMsgId);
        assertThat(externalMsg.getReceiverChannelCode()).isEqualTo("100000");
        MessagePayloadRecord externalPayload = messageMapper.findPayload(externalMsgId);
        TransportHeader singleHeader = headerCodec.parse(externalPayload.getRawTransportBytes()).getHeader();
        assertThat(singleHeader.getOriginalSenderType()).isEmpty();
        assertThat(singleHeader.getOriginalReceiverType()).isEmpty();
        assertThat((char) externalPayload.getRawTransportBytes()[179]).isEqualTo(' ');
        assertThat((char) externalPayload.getRawTransportBytes()[180]).isEqualTo(' ');
        assertCdesSignatureValid(externalPayload.getRawXml());
    }

    @Test
    void rejectsInvalidParametersAndUndeliveredSingleWithoutRotatingSystemKey() throws Exception {
        String keyBefore = sm2KeyService.systemEncryptionPublicKey();

        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"BROADCAST\",\"targetChannelCode\":\"100596\",\"rotateKey\":true}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("PKM004_TARGET_NOT_APPLICABLE"));

        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"INVALID\",\"rotateKey\":true}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("PKM004_DELIVERY_SCOPE_INVALID"));

        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"SINGLE\",\"targetChannelCode\":\"000000\",\"rotateKey\":true}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("TARGET_CHANNEL_INVALID"));

        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"SINGLE\",\"targetChannelCode\":\"888888\",\"rotateKey\":true}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("TARGET_CHANNEL_INVALID"));

        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"SINGLE\",\"targetChannelCode\":\"999998\",\"rotateKey\":true}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("TARGET_CHANNEL_UNKNOWN"));

        // 未完成 PKM.001 的渠道不能被点对点补发 PKM.004，避免绕过 PKM.003 前置校验
        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"SINGLE\",\"targetChannelCode\":\"100597\",\"rotateKey\":true}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("PKM_SYSTEM_KEY_NOT_DELIVERED"));

        assertThat(securityKeyMapper.findActive("100597", "SYSTEM_DELIVERY")).isNull();
        assertThat(sm2KeyService.systemEncryptionPublicKey()).isEqualTo(keyBefore);
    }

    @Test
    void emptyBodyDefaultsToBroadcastRotationAndKeepKeyBroadcastPreservesDiskKey() throws Exception {
        String initialKey = sm2KeyService.systemEncryptionPublicKey();

        // 空请求体默认 BROADCAST + rotateKey=true
        MvcResult rotatedMvc = mockMvc.perform(post("/api/security/pkm/004"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deliveryScope").value("BROADCAST"))
            .andExpect(jsonPath("$.targetChannelCode").value("999999"))
            .andExpect(jsonPath("$.rotatedKey").value(true))
            .andReturn();
        String rotatedKey = objectMapper.readTree(rotatedMvc.getResponse().getContentAsString())
            .get("publicKey").asText();
        assertThat(rotatedKey).isNotEqualTo(initialKey);

        // BROADCAST + rotateKey=false 沿用当前公钥且不轮换磁盘密钥
        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"BROADCAST\",\"rotateKey\":false}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deliveryScope").value("BROADCAST"))
            .andExpect(jsonPath("$.rotatedKey").value(false))
            .andExpect(jsonPath("$.publicKey").value(rotatedKey))
            .andExpect(jsonPath("$.previousPublicKey").value(initialKey));

        assertThat(sm2KeyService.systemEncryptionPublicKey()).isEqualTo(rotatedKey);
    }

    @Test
    void broadcastDeduplicatesExternalCallbacksAndRejectsMissingEndpointsWithoutRotating() throws Exception {
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel (channel_code, channel_name, channel_type, channel_status, internal_flag) "
                + "VALUES ('100888', '测试外部直连渠道', 'BANK', 'ST01', FALSE)"
        );
        bindAndLogin("100000");
        mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100000\"}")
        )
            .andExpect(status().isOk());

        // 1) 两个外部渠道指向不同专属回调地址 → 扇出 2 条 Outbox
        endpointPolicy.putChannelEndpoint("100000", "http://127.0.0.1:9/ext-a/downlink");
        endpointPolicy.putChannelEndpoint("100888", "http://127.0.0.1:9/ext-b/downlink");
        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"BROADCAST\",\"rotateKey\":false}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.outboxIds.length()").value(2));

        // 2) 两个外部渠道指向相同专属回调地址 → 去重仅生成 1 条 Outbox
        endpointPolicy.putChannelEndpoint("100888", "http://127.0.0.1:9/ext-a/downlink");
        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"BROADCAST\",\"rotateKey\":false}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.outboxIds.length()").value(1));

        // 3) 混合配置：100888 有专属地址，100000 无专属地址且全局默认地址为空 → 概览接口暴露缺失清单且广播拒绝轮换
        endpointPolicy.removeChannelEndpoint("100000");
        properties.setDownlinkEndpointUrl("");
        mockMvc.perform(get("/api/security/pkm"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.downlinkStatus.defaultConfigured").value(false))
            .andExpect(jsonPath("$.downlinkStatus.channelEndpointStatus['100888']").value(true))
            .andExpect(jsonPath("$.downlinkStatus.channelEndpointStatus['100000']").value(false))
            .andExpect(jsonPath("$.downlinkStatus.missingExternalChannels[0]").value("100000"));
        String keyBeforeMixedFailure = sm2KeyService.systemEncryptionPublicKey();
        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"BROADCAST\",\"rotateKey\":true}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("DOWNLINK_ENDPOINT_NOT_CONFIGURED"));
        assertThat(sm2KeyService.systemEncryptionPublicKey()).isEqualTo(keyBeforeMixedFailure);
        assertThat(securityKeyMapper.findByMemberAndType("100000", "SYSTEM_DELIVERY")).hasSize(1);

        // 4) 外部渠道单发缺失回调地址 → 拒绝且不轮换密钥
        mockMvc.perform(
            post("/api/security/pkm/004")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryScope\":\"SINGLE\",\"targetChannelCode\":\"100000\",\"rotateKey\":true}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("DOWNLINK_ENDPOINT_NOT_CONFIGURED"));
        assertThat(sm2KeyService.systemEncryptionPublicKey()).isEqualTo(keyBeforeMixedFailure);
    }

    @Test
    void twoPhaseKeyRotationRollbackRestoresDiskAndMemoryState() throws Exception {
        String originalCurrent = sm2KeyService.systemEncryptionPublicKey();
        String originalPrevious = sm2KeyService.previousSystemEncryptionPublicKey();
        Path keyDir = Paths.get(sm2KeyService.keyDirectoryPath());
        byte[] originalCurrentPubBytes = Files.readAllBytes(keyDir.resolve("system-encryption.x509"));

        // 预备阶段不得改写内存与磁盘
        Sm2KeyService.PreparedEncryptionKeyRotation prepared =
            sm2KeyService.prepareEncryptionKeyRotation();
        assertThat(prepared.getNewPublicKey()).isNotEqualTo(originalCurrent);
        assertThat(sm2KeyService.systemEncryptionPublicKey()).isEqualTo(originalCurrent);
        assertThat(Files.readAllBytes(keyDir.resolve("system-encryption.x509")))
            .isEqualTo(originalCurrentPubBytes);

        // 提交后再执行回滚，磁盘与内存均应完整还原
        sm2KeyService.commitEncryptionKeyRotation(prepared);
        assertThat(sm2KeyService.systemEncryptionPublicKey()).isEqualTo(prepared.getNewPublicKey());
        assertThat(sm2KeyService.previousSystemEncryptionPublicKey()).isEqualTo(originalCurrent);

        sm2KeyService.rollbackEncryptionKeyRotation(prepared);
        assertThat(sm2KeyService.systemEncryptionPublicKey()).isEqualTo(originalCurrent);
        assertThat(sm2KeyService.previousSystemEncryptionPublicKey()).isEqualTo(originalPrevious);
        assertThat(Files.readAllBytes(keyDir.resolve("system-encryption.x509")))
            .isEqualTo(originalCurrentPubBytes);
    }

    private void assertCdesSignatureValid(String xml) throws Exception {
        String mainBody = certificateService.extractMainBody(xml);
        int start = xml.indexOf("<CdesSgntr>") + "<CdesSgntr>".length();
        int end = xml.indexOf("</CdesSgntr>");
        byte[] sigBytes = Base64.getDecoder().decode(xml.substring(start, end));
        byte[] pubKeyDer = Hex.decode(certificateService.exchangeSigningPublicKeyDerHex());
        PublicKey exchangePublicKey = KeyFactory.getInstance("EC", "BC")
            .generatePublic(new X509EncodedKeySpec(pubKeyDer));
        Signature verifier = Signature.getInstance("SM3withSM2", "BC");
        verifier.initVerify(exchangePublicKey);
        verifier.update(mainBody.getBytes(StandardCharsets.UTF_8));
        assertThat(verifier.verify(sigBytes)).isTrue();
    }

    private void bindAndLogin(String channelCode) {
        PublicControlCertificateRequest certReq = new PublicControlCertificateRequest();
        certReq.setChannelCode(channelCode);
        certReq.setChangeType("CC00");
        Ccm013AnnouncementResult certResult = certificateAdminService.announce(certReq);
        assertThat(certResult.getProcessingStatus()).isEqualTo("COMPLETED");
        ChannelSessionActionRequest loginReq = new ChannelSessionActionRequest();
        loginReq.setChannelCode(channelCode);
        assertThat(channelSessionAdminService.login(loginReq).getSessionStatus())
            .isEqualTo("LOGGED_IN");
    }
}
