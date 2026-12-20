package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BusinessSubjectSampleService;
import com.finance.billsim.service.Ccm013AnnouncementResult;
import com.finance.billsim.service.Ccm013CertificateAdminService;
import com.finance.billsim.service.ChannelSessionActionResult;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PublicControlQueryAdminService;
import com.finance.billsim.service.SecurityKeyService;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.PublicControlCertificateRequest;
import com.finance.billsim.web.PublicControlQueryRequest;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "simulator.inbound-validation.require-certificate-binding=true",
    "simulator.inbound-validation.require-login=true",
    "simulator.inbound-validation.require-pkm-registration=true",
    "spring.datasource.url=jdbc:h2:mem:billsim-cert-gate;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class ChannelCertificateGateIntegrationTest {
    @Autowired
    private Ccm013CertificateAdminService certificateAdminService;

    @Autowired
    private ChannelSessionAdminService sessionAdminService;

    @Autowired
    private SecurityKeyService securityKeyService;

    @Autowired
    private PublicControlQueryAdminService queryAdminService;

    @Autowired
    private BusinessSubjectSampleService subjectSampleService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetSecurityState() {
        jdbcTemplate.update("DELETE FROM sim_channel_certificate");
        jdbcTemplate.update("DELETE FROM sim_channel_session_event");
        jdbcTemplate.update("DELETE FROM sim_channel_session");
        jdbcTemplate.update("DELETE FROM sim_security_key");
    }

    /**
     * 验证三道安全门禁同时开启时，严格按票交所口径执行
     * ① CCM.013 证书绑定 -> ② CCM.005 渠道登录 -> ③ PKM.003 公钥登记 -> 业务报文，
     * 互不冲突、无死锁，且撤销证书后立即拦截业务并可通过重绑恢复。
     */
    @Test
    void enforcesCertificateThenLoginThenPkmWithoutConflict() {
        // 1. 未绑定证书时，直接发业务报文被证书门禁拦截（先于登录与 PKM 门禁）
        InboundResult noCertBusiness = queryAdminService.submitQuery(
            query("100596", "000023129", "00000001")
        );
        assertThat(noCertBusiness.getStatus()).isEqualTo("REJECTED");
        assertThat(noCertBusiness.getResultMessage()).contains("CERTIFICATE_NOT_BOUND");
        List<MessageRecord> noCertMsgs = messageMapper.findByCorrelationId(
            noCertBusiness.getTraceId()
        );
        assertThat(noCertMsgs)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("CCM.009.002", "CIM.001.002");

        // 2. 未绑定证书时，直接发起 CCM.005 登录也被证书门禁拦截（证在登前）
        ChannelSessionActionRequest loginReq = new ChannelSessionActionRequest();
        loginReq.setChannelCode("100596");
        ChannelSessionActionResult noCertLogin = sessionAdminService.login(loginReq);
        assertThat(noCertLogin.getStatus()).isEqualTo("REJECTED");
        assertThat(noCertLogin.getResultMessage()).contains("CERTIFICATE_NOT_BOUND");

        // 3. 发送 CCM.013 (CC00) 绑定数字证书：豁免全部三道安全门禁，绑定成功
        Ccm013AnnouncementResult bound = certificateAdminService.announce(
            announcement("100596", "CC00")
        );
        assertThat(bound.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(bound.getCertificateStatus()).isEqualTo("ACTIVE");

        // 4. 已绑证但未登录时，业务报文通过证书门禁，被第二道登录门禁拦截
        InboundResult noLoginBusiness = queryAdminService.submitQuery(
            query("100596", "000023129", "00000002")
        );
        assertThat(noLoginBusiness.getStatus()).isEqualTo("REJECTED");
        assertThat(noLoginBusiness.getResultMessage()).contains("未登录");

        // 5. 绑证后发送 CCM.005 登录：通过证书门禁，豁免登录与 PKM 门禁，登录成功
        ChannelSessionActionResult loggedIn = sessionAdminService.login(loginReq);
        assertThat(loggedIn.getStatus()).isEqualTo("COMPLETED");
        assertThat(loggedIn.getSessionStatus()).isEqualTo("LOGGED_IN");

        // 6. 已绑证且已登录但未登记 PKM.003 时，被第三道 PKM 门禁拦截
        InboundResult noPkmBusiness = queryAdminService.submitQuery(
            query("100596", "000023129", "00000003")
        );
        assertThat(noPkmBusiness.getStatus()).isEqualTo("REJECTED");
        assertThat(noPkmBusiness.getResultMessage()).contains("PKM_NOT_REGISTERED");

        // 7. 完成 PKM.001 + PKM.003 登记后，业务报文顺利放行
        securityKeyService.recordSystemDelivery("100596", "SYSTEM-KEY", null, null);
        securityKeyService.registerChannelKey("100596", "CHANNEL-KEY", null, null);
        InboundResult readyBusiness = queryAdminService.submitQuery(
            query("100596", "000023129", "00000004")
        );
        assertThat(readyBusiness.getStatus()).isEqualTo("COMPLETED");

        // 8. 撤销证书 (CC02) 后，即使会话仍在线且已有 PKM 公钥，业务报文仍立即被证书门禁拦截
        Ccm013AnnouncementResult revoked = certificateAdminService.announce(
            announcement("100596", "CC02")
        );
        assertThat(revoked.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(revoked.getCertificateStatus()).isEqualTo("REVOKED");

        InboundResult afterRevoke = queryAdminService.submitQuery(
            query("100596", "000023129", "00000005")
        );
        assertThat(afterRevoke.getStatus()).isEqualTo("REJECTED");
        assertThat(afterRevoke.getResultMessage()).contains("CERTIFICATE_NOT_BOUND");

        // 9. 重新绑定新证书 (CC00) 即可恢复放行，不发生死锁
        Ccm013AnnouncementResult rebound = certificateAdminService.announce(
            announcement("100596", "CC00")
        );
        assertThat(rebound.getProcessingStatus()).isEqualTo("COMPLETED");
        assertThat(rebound.getCertificateStatus()).isEqualTo("ACTIVE");

        InboundResult recovered = queryAdminService.submitQuery(
            query("100596", "000023129", "00000006")
        );
        assertThat(recovered.getStatus()).isEqualTo("COMPLETED");

        // 10. 票交所 000000 主数据通知不受证书门禁拦截
        assertThat(subjectSampleService.sendChannelNotification().getStatus())
            .isEqualTo("COMPLETED");

        // 11. 未绑证渠道发送 MEM.008.001 返回专用失败应答 MEM.009.001
        InboundResult mem008Rejected = subjectSampleService.queryEnterprise(
            "91310000MA1K3A001X",
            "CT02"
        );
        assertThat(mem008Rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(messageMapper.findByCorrelationId(mem008Rejected.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("MEM.008.001", "MEM.009.001");
    }

    private PublicControlCertificateRequest announcement(
        String channelCode,
        String changeType
    ) {
        PublicControlCertificateRequest request = new PublicControlCertificateRequest();
        request.setChannelCode(channelCode);
        request.setChangeType(changeType);
        return request;
    }

    private PublicControlQueryRequest query(
        String queryChannel,
        String queryParticipant,
        String queryId
    ) {
        PublicControlQueryRequest request = new PublicControlQueryRequest();
        request.setQueryChannelCode(queryChannel);
        request.setQueryParticipantCode(queryParticipant);
        request.setResponderChannelCode("100597");
        request.setResponderParticipantCode("000023229");
        request.setQueryDate(LocalDate.now().toString());
        request.setQueryId(queryId);
        request.setContent("三门禁顺序集成测试查询");
        return request;
    }
}
