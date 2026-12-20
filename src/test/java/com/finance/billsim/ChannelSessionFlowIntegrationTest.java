package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.ChannelSessionEventRecord;
import com.finance.billsim.domain.ChannelSessionRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ChannelSessionMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.ChannelSessionActionResult;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.ChannelSessionEventPage;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.PublicControlExtensionRequest;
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
    "simulator.runtime-config-path=target/test-runtime-channel-session.properties",
    "spring.datasource.url=jdbc:h2:mem:billsim-channel-session;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class ChannelSessionFlowIntegrationTest {
    @Autowired
    private ChannelSessionAdminService adminService;

    @Autowired
    private ChannelSessionMapper sessionMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * V39 会为默认渠道预置 LOGGED_IN 会话；本类验证首次登录、重复操作等状态机，
     * 每个用例前清空会话和事件，保持用例之间的确定性。
     */
    @BeforeEach
    void resetDefaultSessions() {
        jdbcTemplate.update("DELETE FROM sim_channel_session_event");
        jdbcTemplate.update("DELETE FROM sim_channel_session");
    }

    @Test
    void internalChannelLoginCreatesCcm006WithoutOutbox() {
        ChannelSessionActionResult result = adminService.login(request("100596"));

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getSessionStatus()).isEqualTo("LOGGED_IN");
        assertThat(result.getDeliveryMode()).isEqualTo("INTERNAL");
        assertThat(result.getSendStatus()).isEqualTo("NOT_REQUIRED");
        assertThat(result.getCcm005MessageId()).hasSize(33);
        assertThat(result.getCcm006MessageId()).hasSize(33);

        ChannelSessionRecord session = sessionMapper.findByChannel("100596");
        assertThat(session).isNotNull();
        assertThat(session.getSessionStatus()).isEqualTo("LOGGED_IN");
        assertThat(session.getLastAction()).isEqualTo("TM00");
        assertThat(session.getLastResponseMessage()).isEqualTo("登录成功");
        assertThat(session.getLastResponseCode()).isEqualTo("R0I000000");
        assertThat(session.getLoginAt()).isNotNull();

        MessageRecord response = messageMapper.findByMessageId(result.getCcm006MessageId());
        assertThat(response).isNotNull();
        assertThat(response.getMessageCode()).isEqualTo("CCM.006.002");
        assertThat(response.getOriginalMessageId()).isEqualTo(result.getCcm005MessageId());
        MessagePayloadRecord payload = messageMapper.findPayload(response.getId());
        assertThat(payload.getRawXml())
            .contains("<OrgnlMsgId><Id>" + result.getCcm005MessageId() + "</Id>")
            .contains("<PrcCd>R0I000000</PrcCd>")
            .contains("<TpMk>TM00</TpMk>")
            .contains("<SysDt>")
            .contains("<CurSysSts>SS00</CurSysSts>")
            .doesNotContain("CdesSgntr");
        assertThat(payload.getRawHeader().substring(18, 24)).isEqualTo("000000");
        assertThat(payload.getRawHeader().substring(24, 30)).isEqualTo("100596");

        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            response.getId()
        )).isZero();
    }

    @Test
    void firstLoginSendsOneCcm013CertificateNotice() {
        ChannelSessionActionResult first = adminService.login(request("100596"));

        List<MessageRecord> firstMessages = messageMapper.findByCorrelationId(
            first.getTraceId()
        );
        assertThat(firstMessages)
            .filteredOn(message -> "CCM.013.002".equals(message.getMessageCode()))
            .hasSize(1);
        MessageRecord downlink = firstMessages.stream()
            .filter(message -> "CCM.013.002".equals(message.getMessageCode()))
            .findFirst()
            .orElse(null);
        assertThat(downlink).isNotNull();
        assertThat(downlink.getReceiverChannelCode()).isEqualTo("100596");
        assertThat(messageMapper.findPayload(downlink.getId()).getRawXml())
            .contains("<ChngTp>CC00</ChngTp>")
            .doesNotContain("SIMULATED");

        ChannelSessionActionResult second = adminService.login(request("100596"));
        assertThat(second.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(first.getTraceId()))
            .filteredOn(message -> "CCM.013.002".equals(message.getMessageCode()))
            .hasSize(1);
    }

    @Test
    void internalChannelLogoutCreatesCcm006AndKeepsSessionLoggedOut() {
        adminService.login(request("100596"));

        ChannelSessionActionResult result = adminService.logout(request("100596"));

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getSessionStatus()).isEqualTo("LOGGED_OUT");
        assertThat(result.getCcm006ProcessMessage()).isEqualTo("退出成功");
        ChannelSessionRecord session = sessionMapper.findByChannel("100596");
        assertThat(session.getSessionStatus()).isEqualTo("LOGGED_OUT");
        assertThat(session.getLastAction()).isEqualTo("TM01");
        assertThat(session.getLogoutAt()).isNotNull();

        MessagePayloadRecord payload = messageMapper.findPayload(
            messageMapper.findByMessageId(result.getCcm006MessageId()).getId()
        );
        assertThat(payload.getRawXml()).contains("<TpMk>TM01</TpMk>");
    }

    @Test
    void externalChannelLoginEnqueuesRealDownlinkWithExchangeHeader() {
        ChannelSessionActionResult result = adminService.login(request("100000"));

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getSessionStatus()).isEqualTo("LOGGED_IN");
        assertThat(result.getDeliveryMode()).isEqualTo("DOWNLINK");
        assertThat(result.getSendStatus()).isEqualTo("PENDING");

        MessageRecord response = messageMapper.findByMessageId(result.getCcm006MessageId());
        assertThat(response).isNotNull();
        MessagePayloadRecord payload = messageMapper.findPayload(response.getId());
        assertThat(payload.getRawHeader().substring(12, 18)).isEqualTo("100000");
        // 用户确认的口径：CCM006 报文头 OrigSender=000000、OrigReceiver=渠道。
        assertThat(payload.getRawHeader().substring(18, 24)).isEqualTo("000000");
        assertThat(payload.getRawHeader().substring(24, 30)).isEqualTo("100000");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Long.class,
            response.getId()
        )).isEqualTo(1L);
    }

    @Test
    void duplicateLoginAndLogoutAreIdempotent() {
        adminService.login(request("100596"));
        ChannelSessionActionResult duplicateLogin = adminService.login(request("100596"));

        assertThat(duplicateLogin.getStatus()).isEqualTo("COMPLETED");
        assertThat(duplicateLogin.getSessionStatus()).isEqualTo("LOGGED_IN");
        assertThat(duplicateLogin.getCcm006ProcessMessage()).contains("重复登录");
        ChannelSessionEventPage events = adminService.events("100596", 0, 20);
        assertThat(events.getEvents())
            .extracting(ChannelSessionEventRecord::getEventType)
            .contains("LOGIN_SUCCESS", "DUPLICATE_LOGIN");

        adminService.logout(request("100596"));
        ChannelSessionActionResult duplicateLogout = adminService.logout(request("100596"));
        assertThat(duplicateLogout.getStatus()).isEqualTo("COMPLETED");
        assertThat(duplicateLogout.getSessionStatus()).isEqualTo("LOGGED_OUT");
        assertThat(duplicateLogout.getCcm006ProcessMessage()).contains("已退出");
        assertThat(adminService.events("100596", 0, 20).getEvents())
            .extracting(ChannelSessionEventRecord::getEventType)
            .contains("LOGOUT_SUCCESS", "DUPLICATE_LOGOUT");
        assertThat(sessionMapper.findByChannel("100596").getSessionStatus())
            .isEqualTo("LOGGED_OUT");
    }

    @Test
    void rejectsExchangeChannelAndInvalidChannelCode() {
        assertThatThrownBy(() -> adminService.login(request("000000")))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("SESSION_CHANNEL_INVALID");
        assertThatThrownBy(() -> adminService.login(request("1000")))
            .isInstanceOf(BusinessValidationException.class);
    }

    @Test
    void rejectsInactiveChannelAndFaultedLoginDoesNotReturnStalePreviousSuccess() {
        ChannelSessionActionResult first = adminService.login(request("100596"));
        assertThat(first.getStatus()).isEqualTo("COMPLETED");
        assertThat(first.getCcm006MessageId()).isNotBlank();

        jdbcTemplate.update(
            "UPDATE sim_business_channel SET channel_status = 'INACTIVE' "
                + "WHERE channel_code = '100596'"
        );
        try {
            assertThatThrownBy(() -> adminService.login(request("100596")))
                .isInstanceOf(BusinessValidationException.class)
                .extracting(exception ->
                    ((BusinessValidationException) exception).getCode())
                .isEqualTo("CHANNEL_INACTIVE");
        } finally {
            jdbcTemplate.update(
                "UPDATE sim_business_channel SET channel_status = 'ACTIVE' "
                    + "WHERE channel_code = '100596'"
            );
        }

        jdbcTemplate.update(
            "INSERT INTO sim_channel_operating_status "
                + "(id, channel_code, mem_sys_status, status_changed_at, version_no, "
                + "created_at, updated_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP, 0, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            990016L,
            "100596",
            "FA00"
        );
        try {
            ChannelSessionActionResult faulted = adminService.login(request("100596"));
            assertThat(faulted.getStatus()).isEqualTo("REJECTED");
            assertThat(faulted.getCcm006MessageId()).isNotBlank();
            assertThat(faulted.getCcm006MessageId()).isNotEqualTo(first.getCcm006MessageId());
            assertThat(faulted.getCcm006ProcessCode()).isNotEqualTo(first.getCcm006ProcessCode());
            assertThat(faulted.getCcm006ProcessMessage()).contains("故障");
        } finally {
            jdbcTemplate.update(
                "DELETE FROM sim_channel_operating_status WHERE id = ?",
                990016L
            );
        }

        // P2-5: 未登记渠道登录被拒绝
        assertThatThrownBy(() -> adminService.login(request("998877")))
            .isInstanceOf(BusinessValidationException.class)
            .extracting(exception ->
                ((BusinessValidationException) exception).getCode())
            .isEqualTo("CHANNEL_UNKNOWN");
    }

    @Test
    void loginWithExtensionsPersistsExtInfsAndReturnsCcm006InstanceId() {
        ChannelSessionActionRequest req = request("100596");
        PublicControlExtensionRequest ext = new PublicControlExtensionRequest();
        ext.setName("ClientNode");
        ext.setValue("GW-01");
        req.setExtensions(Collections.singletonList(ext));

        ChannelSessionActionResult result = adminService.login(req);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getSessionStatus()).isEqualTo("LOGGED_IN");
        assertThat(result.getCcm006InstanceId()).isNotNull();
        MessagePayloadRecord upPayload = messageMapper.findPayload(result.getMessageInstanceId());
        assertThat(upPayload.getRawXml())
            .contains("<ActnTp><TpMk>TM00</TpMk></ActnTp>")
            .contains("<ExtInfs><ExtInf><Name>ClientNode</Name><Value>GW-01</Value></ExtInf></ExtInfs>");
    }

    private ChannelSessionActionRequest request(String channelCode) {
        ChannelSessionActionRequest request = new ChannelSessionActionRequest();
        request.setChannelCode(channelCode);
        return request;
    }
}
