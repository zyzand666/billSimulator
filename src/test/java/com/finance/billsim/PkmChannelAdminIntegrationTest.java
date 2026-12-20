package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.persistence.mapper.SecurityKeyMapper;
import com.finance.billsim.service.Ccm013CertificateAdminService;
import com.finance.billsim.service.Ccm013AnnouncementResult;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.Sm2KeyService;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.PublicControlCertificateRequest;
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
    "simulator.security.key-store-directory=target/test-keys-pkm-admin",
    "simulator.security.pkm-signature-policy=ENFORCE",
    "simulator.inbound-validation.require-certificate-binding=true",
    "simulator.inbound-validation.require-login=true",
    "simulator.inbound-validation.require-pkm-registration=true",
    "spring.datasource.url=jdbc:h2:mem:billsim-pkm-admin;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class PkmChannelAdminIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private Ccm013CertificateAdminService certificateAdminService;

    @Autowired
    private ChannelSessionAdminService channelSessionAdminService;

    @Autowired
    private Sm2KeyService sm2KeyService;

    @Autowired
    private SecurityKeyMapper securityKeyMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetSecurityState() {
        jdbcTemplate.update("DELETE FROM sim_security_key");
        jdbcTemplate.update("DELETE FROM sim_channel_certificate");
        jdbcTemplate.update("DELETE FROM sim_channel_session_event");
        jdbcTemplate.update("DELETE FROM sim_channel_session");
    }

    @Test
    void submitsPkm001AndPkm003ThroughRealInboundWithFullGatesEnabled() throws Exception {
        bindAndLogin("100596");

        mockMvc.perform(get("/api/security/pkm"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.targets").isArray())
            .andExpect(jsonPath("$.businessDate").isNotEmpty())
            .andExpect(jsonPath("$.pkmSuccessCode").value("F0I002000"))
            .andExpect(jsonPath("$.generalSuccessCode").value("R0I000000"))
            .andExpect(jsonPath("$.downlinkStatus.defaultConfigured").value(true))
            .andExpect(jsonPath("$.downlinkStatus.missingExternalChannels").isEmpty())
            .andExpect(jsonPath("$.localCertificateFingerprints['100596']").isNotEmpty());

        MvcResult pkm001Mvc = mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.messageCode").value("PKM.001.001"))
            .andExpect(jsonPath("$.processingStatus").value("COMPLETED"))
            .andExpect(jsonPath("$.signatureResult").value("VERIFIED"))
            .andExpect(jsonPath("$.keyType").value("SYSTEM_DELIVERY"))
            .andExpect(jsonPath("$.keyVersion").value(1))
            .andExpect(jsonPath("$.keyStatus").value("ACTIVE"))
            .andExpect(jsonPath("$.responseMessageCode").value("PKM.002.001"))
            .andExpect(jsonPath("$.responseResultCode").value("F0I002000"))
            .andReturn();

        JsonNode pkm001Body = objectMapper.readTree(
            pkm001Mvc.getResponse().getContentAsString()
        );
        assertThat(pkm001Body.get("publicKey").asText())
            .isEqualTo(sm2KeyService.systemEncryptionPublicKey());

        // 自动生成 SM2 公钥上送 PKM.003
        MvcResult pkm003AutoMvc = mockMvc.perform(
            post("/api/security/pkm/003")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.messageCode").value("PKM.003.001"))
            .andExpect(jsonPath("$.processingStatus").value("COMPLETED"))
            .andExpect(jsonPath("$.signatureResult").value("VERIFIED"))
            .andExpect(jsonPath("$.keyType").value("CHANNEL"))
            .andExpect(jsonPath("$.keyVersion").value(1))
            .andExpect(jsonPath("$.keyStatus").value("ACTIVE"))
            .andExpect(jsonPath("$.autoGeneratedKey").value(true))
            .andExpect(jsonPath("$.responseMessageCode").value("CIM.001.002"))
            .andExpect(jsonPath("$.responseResultCode").value("R0I000000"))
            .andReturn();

        JsonNode pkm003AutoBody = objectMapper.readTree(
            pkm003AutoMvc.getResponse().getContentAsString()
        );
        assertThat(sm2KeyService.isValidEncryptionPublicKey(
            pkm003AutoBody.get("publicKey").asText()
        )).isTrue();

        // 自定义合法 SM2 公钥轮换升级到 v2
        String customDerHex = sm2KeyService.publicKeyDerHex(
            sm2KeyService.generateEphemeralKeyPair()
        );
        mockMvc.perform(
            post("/api/security/pkm/003")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\",\"memberPublicKey\":\"" + customDerHex + "\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processingStatus").value("COMPLETED"))
            .andExpect(jsonPath("$.keyVersion").value(2))
            .andExpect(jsonPath("$.autoGeneratedKey").value(false))
            .andExpect(jsonPath("$.publicKey").value(customDerHex));

        assertThat(securityKeyMapper.findActive("100596", "CHANNEL").getKeyVersion())
            .isEqualTo(2);
    }

    @Test
    void oneStepRegisterCompletesBothStepsAndStopsOnGateRejection() throws Exception {
        // 未绑证、未登录时一键办理应在第 1 步被门禁拒绝，不进入第 2 步
        mockMvc.perform(
            post("/api/security/pkm/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100597\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completed").value(false))
            .andExpect(jsonPath("$.pkm001Result.processingStatus").value("REJECTED"))
            .andExpect(jsonPath("$.pkm001Result.responseMessageCode").value("PKM.002.001"))
            .andExpect(jsonPath("$.pkm003Result").doesNotExist());

        assertThat(securityKeyMapper.findActive("100597", "SYSTEM_DELIVERY")).isNull();
        assertThat(securityKeyMapper.findActive("100597", "CHANNEL")).isNull();

        // 完成 CCM.013 + CCM.005 后一键办理应连续完成 PKM.001 与 PKM.003
        bindAndLogin("100597");
        mockMvc.perform(
            post("/api/security/pkm/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100597\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completed").value(true))
            .andExpect(jsonPath("$.pkm001Result.processingStatus").value("COMPLETED"))
            .andExpect(jsonPath("$.pkm001Result.responseMessageCode").value("PKM.002.001"))
            .andExpect(jsonPath("$.pkm003Result.processingStatus").value("COMPLETED"))
            .andExpect(jsonPath("$.pkm003Result.responseMessageCode").value("CIM.001.002"))
            .andExpect(jsonPath("$.pkm003Result.keyVersion").value(1));

        assertThat(securityKeyMapper.findActive("100597", "SYSTEM_DELIVERY")).isNotNull();
        assertThat(securityKeyMapper.findActive("100597", "CHANNEL")).isNotNull();
    }

    @Test
    void rejectsPkm003BeforePkm001AndInvalidPublicKeys() throws Exception {
        bindAndLogin("100596");

        // 未完成 PKM.001 直接发 PKM.003，应返回真实 CIM.001 拒绝
        mockMvc.perform(
            post("/api/security/pkm/003")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processingStatus").value("REJECTED"))
            .andExpect(jsonPath("$.responseMessageCode").value("CIM.001.002"))
            .andExpect(jsonPath("$.keyStatus").value("REJECTED"));

        // 先完成 PKM.001，再提交非合法 SM2 公钥（符合 XSD 字符集），由入站处理器拒绝
        mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processingStatus").value("COMPLETED"));

        mockMvc.perform(
            post("/api/security/pkm/003")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\",\"memberPublicKey\":\"DEADBEEF\"}")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processingStatus").value("REJECTED"))
            .andExpect(jsonPath("$.responseMessageCode").value("CIM.001.002"));

        // 非法 XSD 字符或票交所/综服平台渠道号应直接返回业务校验失败
        mockMvc.perform(
            post("/api/security/pkm/003")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\",\"memberPublicKey\":\"<invalid>\"}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("PKM_PUBLIC_KEY_FORMAT_INVALID"))
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("XSD")));

        mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"000000\"}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("QUERY_PARTICIPANT_INVALID"))
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("PKM 安全控制渠道")));

        mockMvc.perform(
            post("/api/security/pkm/001")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"888888\"}")
        )
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("QUERY_PARTICIPANT_INVALID"))
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("888888")));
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
