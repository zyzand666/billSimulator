package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BusinessSubjectNotificationService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.Ccm013AnnouncementResult;
import com.finance.billsim.service.Ccm013CertificateAdminService;
import com.finance.billsim.service.Ccm013CertificateService;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.ChannelSessionGateService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PublicControlFreeFormatAdminService;
import com.finance.billsim.service.PublicControlMessageService;
import com.finance.billsim.service.PublicControlQueryAdminService;
import com.finance.billsim.service.PublicControlSendResult;
import com.finance.billsim.web.BusinessSubjectNotificationRequest;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.PublicControlCertificateRequest;
import com.finance.billsim.web.PublicControlFreeFormatRequest;
import com.finance.billsim.web.PublicControlMessageRequest;
import com.finance.billsim.web.PublicControlQueryRequest;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * 业务主体、公共控制、安全控制主动发起入口审计修复回归测试。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "simulator.security.key-store-directory=target/test-keys-proactive-audit",
    "simulator.inbound-validation.require-certificate-binding=false",
    "simulator.inbound-validation.require-login=true",
    "simulator.inbound-validation.require-pkm-registration=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-proactive-audit;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class ProactiveInitiationAuditFixesIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PublicControlMessageService publicControlMessageService;

    @Autowired
    private PublicControlFreeFormatAdminService freeFormatAdminService;

    @Autowired
    private PublicControlQueryAdminService queryAdminService;

    @Autowired
    private Ccm013CertificateService certificateService;

    @Autowired
    private Ccm013CertificateAdminService certificateAdminService;

    @Autowired
    private ChannelSessionAdminService channelSessionAdminService;

    @Autowired
    private ChannelSessionGateService channelSessionGateService;

    @Autowired
    private BusinessSubjectNotificationService subjectNotificationService;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Test
    @Transactional
    void ccm008SupportsSecondaryBranchParticipantOnConfiguredChannel() {
        ChannelSessionActionRequest loginReq = new ChannelSessionActionRequest();
        loginReq.setChannelCode("100596");
        channelSessionAdminService.login(loginReq);

        // 下行 CCM.008 发往配置渠道 100596 下挂的第 2 个有效机构参与者 000023130
        PublicControlMessageRequest downReq = new PublicControlMessageRequest();
        downReq.setMessageCode("CCM.008.002");
        downReq.setDeliveryScope("SINGLE");
        downReq.setTargetChannelCode("100596");
        downReq.setTargetParticipantCode("000023130");
        downReq.setFreeFormatContent("多机构参与者下行自由格式测试");

        PublicControlSendResult downRes = publicControlMessageService.send(downReq);
        assertThat(downRes.getStatus()).isEqualTo("COMPLETED");
        assertThat(downRes.getTargetChannelCode()).isEqualTo("100596");

        // 上行 CCM.008 由第 2 个机构参与者 000023130 发往票交所 000000
        PublicControlFreeFormatRequest upReq = new PublicControlFreeFormatRequest();
        upReq.setSenderChannelCode("100596");
        upReq.setSenderParticipantCode("000023130");
        upReq.setReceiverChannelCode("000000");
        upReq.setReceiverParticipantCode("000000000");
        upReq.setContent("多机构参与者上行自由格式测试");

        InboundResult upRes = freeFormatAdminService.submit(upReq);
        assertThat(upRes.getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void ccm013ValidationFailureDoesNotRotateExchangeDiskCertificate() {
        String fingerprintBefore = certificateService.exchangeCertificate().getFingerprint();

        PublicControlMessageRequest invalidBroadcast = new PublicControlMessageRequest();
        invalidBroadcast.setMessageCode("CCM.013.002");
        invalidBroadcast.setDeliveryScope("BROADCAST");
        invalidBroadcast.setTargetChannelCode("100596");
        invalidBroadcast.setCertificateChangeType("CC00");
        invalidBroadcast.setRotateExchangeCertificate(Boolean.TRUE);

        assertThatThrownBy(() -> publicControlMessageService.send(invalidBroadcast))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(ex -> ((BusinessValidationException) ex).getCode())
            .isEqualTo("PUBLIC_CONTROL_TARGET_NOT_APPLICABLE");

        assertThat(certificateService.exchangeCertificate().getFingerprint())
            .isEqualTo(fingerprintBefore);
    }

    @Test
    void ccm013UplinkFaultRejectionRestoresPreviousChannelDiskCertificate() {
        PublicControlCertificateRequest firstBind = new PublicControlCertificateRequest();
        firstBind.setChannelCode("100596");
        firstBind.setChangeType("CC00");
        Ccm013AnnouncementResult bound = certificateAdminService.announce(firstBind);
        assertThat(bound.getProcessingStatus()).isEqualTo("COMPLETED");
        String fingerprintBefore = certificateService.localChannelCertificateFingerprint("100596");
        assertThat(fingerprintBefore).isNotBlank();

        jdbcTemplate.update(
            "INSERT INTO sim_channel_operating_status "
                + "(id, channel_code, mem_sys_status, status_changed_at, version_no, "
                + "created_at, updated_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            991122L,
            "100596",
            "FA00"
        );
        try {
            PublicControlCertificateRequest faultedRotate = new PublicControlCertificateRequest();
            faultedRotate.setChannelCode("100596");
            faultedRotate.setChangeType("CC00");
            Ccm013AnnouncementResult rejected = certificateAdminService.announce(faultedRotate);
            assertThat(rejected.getProcessingStatus()).isEqualTo("REJECTED");
            assertThat(certificateService.localChannelCertificateFingerprint("100596"))
                .isEqualTo(fingerprintBefore);
        } finally {
            jdbcTemplate.update(
                "DELETE FROM sim_channel_operating_status WHERE id = ?",
                991122L
            );
        }
    }

    @Test
    @Transactional
    void mt05SupplyChainChannelIsRejectedOnCcm005AndExemptFromLoginGate() {
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('109905', 'MT05', '测试供应链平台', 'ST01', 1, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );

        ChannelSessionActionRequest req = new ChannelSessionActionRequest();
        req.setChannelCode("109905");
        assertThatThrownBy(() -> channelSessionAdminService.login(req))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(ex -> ((BusinessValidationException) ex).getCode())
            .isEqualTo("CHANNEL_TYPE_NOT_APPLICABLE");

        MessageRecord mt05Message = new MessageRecord();
        mt05Message.setMessageCode("MEM.007.001");
        mt05Message.setSenderChannelCode("109905");
        assertThat(channelSessionGateService.isAllowed(mt05Message)).isTrue();
    }

    @Test
    void pkmOneStepRegisterPreValidatesPublicKeyBeforeRunningPkm001() throws Exception {
        long pkm001CountBefore = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message WHERE message_code = 'PKM.001.001'",
            Long.class
        );

        mockMvc.perform(post("/api/security/pkm/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"channelCode\":\"100596\",\"memberPublicKey\":\"INVALID KEY!!!\"}"))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("PKM_PUBLIC_KEY_FORMAT_INVALID"));

        long pkm001CountAfter = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message WHERE message_code = 'PKM.001.001'",
            Long.class
        );
        assertThat(pkm001CountAfter).isEqualTo(pkm001CountBefore);
    }

    @Test
    @Transactional
    void ccm010DownlinkQueryDetailEndpointResolvesExactResponderParticipant() throws Exception {
        ChannelSessionActionRequest loginReq = new ChannelSessionActionRequest();
        loginReq.setChannelCode("100596");
        channelSessionAdminService.login(loginReq);

        PublicControlQueryRequest queryReq = new PublicControlQueryRequest();
        queryReq.setQueryChannelCode("100596");
        queryReq.setQueryParticipantCode("000023129");
        queryReq.setResponderChannelCode("100596");
        queryReq.setResponderParticipantCode("000023130");
        queryReq.setQueryDate(LocalDate.now().toString());
        queryReq.setQueryId("77665544");
        queryReq.setContent("查复单条解析接口核验");
        InboundResult queryRes = queryAdminService.submitQuery(queryReq);
        assertThat(queryRes.getStatus()).isEqualTo("COMPLETED");

        MessageRecord downlinkQuery = messageMapper.findByCorrelationId(queryRes.getTraceId())
            .stream()
            .filter(m -> "CCM.009.002".equals(m.getMessageCode()) && "D".equals(m.getDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);

        mockMvc.perform(get("/api/public-control/queries/downlinks/" + downlinkQuery.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(downlinkQuery.getId()))
            .andExpect(jsonPath("$.receiverChannelCode").value("100596"))
            .andExpect(jsonPath("$.receiverParticipantCode").value("000023130"))
            .andExpect(jsonPath("$.queryId").value("77665544"));
    }

    @Test
    @Transactional
    void mem004RejectsDuplicateActiveCc00AndRevokedHistoryDoesNotBypassSt03() {
        BusinessSubjectNotificationRequest first = new BusinessSubjectNotificationRequest();
        first.setMessageCode("MEM.004.002");
        first.setChangeType("CC00");
        first.setOriginalParticipantCode("000023129");
        first.setCurrentParticipantCode("000023130");
        first.setEffectiveDate(LocalDate.now().plusDays(2).toString());
        first.setAlsoBroadcastMem002(Boolean.FALSE);
        subjectNotificationService.send(first);

        // 1. 已存在相同有效承接关系时，重复发 CC00 被拒绝
        assertThatThrownBy(() -> subjectNotificationService.send(first))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(ex -> ((BusinessValidationException) ex).getCode())
            .isEqualTo("BRANCH_RELATION_ALREADY_EXISTS");

        // 2. 撤销该关系并注销原机构后，再次发 CC00 不能因存在 REVOKED 历史行而绕过 ST03 校验
        BusinessSubjectNotificationRequest revoke = new BusinessSubjectNotificationRequest();
        revoke.setMessageCode("MEM.004.002");
        revoke.setChangeType("CC02");
        revoke.setOriginalParticipantCode("000023129");
        revoke.setCurrentParticipantCode("000023130");
        revoke.setEffectiveDate(LocalDate.now().plusDays(2).toString());
        subjectNotificationService.send(revoke);

        jdbcTemplate.update(
            "UPDATE sim_branch_participant SET branch_status = 'ST03' "
                + "WHERE participant_code = '000023129'"
        );
        assertThatThrownBy(() -> subjectNotificationService.send(first))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(ex -> ((BusinessValidationException) ex).getCode())
            .isEqualTo("ORIGINAL_BRANCH_CANCELED");
    }
}
