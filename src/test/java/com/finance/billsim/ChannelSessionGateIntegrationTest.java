package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BusinessSubjectSampleService;
import com.finance.billsim.service.ChannelSessionAdminService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PublicControlQueryAdminService;
import com.finance.billsim.web.ChannelSessionActionRequest;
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
    "simulator.runtime-config-path=target/test-runtime-channel-gate.properties",
    "simulator.inbound-validation.require-login=true",
    "spring.datasource.url=jdbc:h2:mem:billsim-channel-gate;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class ChannelSessionGateIntegrationTest {
    @Autowired
    private ChannelSessionAdminService sessionAdminService;

    @Autowired
    private PublicControlQueryAdminService queryAdminService;

    @Autowired
    private BusinessSubjectSampleService subjectSampleService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * V39 会为默认渠道预置 LOGGED_IN 会话；门禁用例需要从未登录状态开始，
     * 每个用例前清空会话和事件。
     */
    @BeforeEach
    void resetDefaultSessions() {
        jdbcTemplate.update("DELETE FROM sim_channel_session_event");
        jdbcTemplate.update("DELETE FROM sim_channel_session");
    }

    @Test
    void businessQueryIsRejectedUntilChannelLogsIn() {
        InboundResult rejected = queryAdminService.submitQuery(
            query("100596", "000023129", "00000001")
        );

        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getResultMessage()).contains("未登录");
        List<MessageRecord> rejectedMessages = messageMapper.findByCorrelationId(
            rejected.getTraceId()
        );
        assertThat(rejectedMessages).hasSize(2);
        assertThat(rejectedMessages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("CCM.009.002", "CIM.001.002");
        assertThat(rejectedMessages.get(0).getProcessingResultCode())
            .isEqualTo("NOT_LOGGED_IN");

        ChannelSessionActionRequest login = new ChannelSessionActionRequest();
        login.setChannelCode("100596");
        assertThat(sessionAdminService.login(login).getStatus()).isEqualTo("COMPLETED");

        InboundResult accepted = queryAdminService.submitQuery(
            query("100596", "000023129", "00000002")
        );
        assertThat(accepted.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(accepted.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CCM.009.002", "CIM.001.002");

        ChannelSessionActionRequest logout = new ChannelSessionActionRequest();
        logout.setChannelCode("100596");
        assertThat(sessionAdminService.logout(logout).getStatus()).isEqualTo("COMPLETED");

        InboundResult rejectedAgain = queryAdminService.submitQuery(
            query("100596", "000023129", "00000003")
        );
        assertThat(rejectedAgain.getStatus()).isEqualTo("REJECTED");

        // 票交所 000000 模拟下发的 MEM.001.002 不受登录门禁拦截
        assertThat(subjectSampleService.sendChannelNotification().getStatus())
            .isEqualTo("COMPLETED");

        // 未登录时 MEM.008.001 应返回专用失败应答 MEM.009.001
        InboundResult mem008Rejected = subjectSampleService.queryEnterprise(
            "91310000MA1K3A001X",
            "CT02"
        );
        assertThat(mem008Rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(messageMapper.findByCorrelationId(mem008Rejected.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("MEM.008.001", "MEM.009.001");
    }

    private PublicControlQueryRequest query(
        String queryChannel,
        String queryParticipant,
        String queryId
    ) {
        PublicControlQueryRequest request = new PublicControlQueryRequest();
        request.setQueryChannelCode(queryChannel);
        request.setQueryParticipantCode(queryParticipant);
        request.setResponderChannelCode("100000");
        request.setResponderParticipantCode("100000001");
        request.setQueryDate(LocalDate.now().toString());
        request.setQueryId(queryId);
        request.setContent("登录门禁测试查询");
        return request;
    }
}
