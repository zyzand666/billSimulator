package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BusinessSubjectSampleService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PublicControlQueryAdminService;
import com.finance.billsim.service.SecurityKeyService;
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
    "simulator.inbound-validation.require-pkm-registration=true",
    "spring.datasource.url=jdbc:h2:mem:billsim-pkm-registration-gate;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class PkmRegistrationGateIntegrationTest {
    private static final String CIM001 = "CIM.001.002";

    @Autowired
    private PublicControlQueryAdminService queryAdminService;

    @Autowired
    private BusinessSubjectSampleService subjectSampleService;

    @Autowired
    private SecurityKeyService securityKeyService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetKeys() {
        jdbcTemplate.update("DELETE FROM sim_security_key");
    }

    @Test
    void businessMessageIsRejectedUntilChannelKeyIsRegistered() {
        InboundResult rejected = queryAdminService.submitQuery(
            query("100597", "000023229", "00000001")
        );

        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getResultMessage()).contains("PKM_NOT_REGISTERED");
        List<MessageRecord> rejectedMessages = messageMapper.findByCorrelationId(
            rejected.getTraceId()
        );
        assertThat(rejectedMessages).hasSize(2);
        assertThat(rejectedMessages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("CCM.009.002", CIM001);
        assertThat(rejectedMessages.get(0).getProcessingResultCode())
            .isEqualTo("PKM_NOT_REGISTERED");

        securityKeyService.recordSystemDelivery(
            "100597",
            "SYSTEM-KEY",
            null,
            null
        );
        securityKeyService.registerChannelKey(
            "100597",
            "CHANNEL-KEY",
            null,
            null
        );

        InboundResult accepted = queryAdminService.submitQuery(
            query("100597", "000023229", "00000002")
        );
        assertThat(accepted.getStatus()).isEqualTo("COMPLETED");

        // 票交所 000000 模拟下发的 MEM.001.002 不受 PKM 登记门禁拦截
        assertThat(subjectSampleService.sendChannelNotification().getStatus())
            .isEqualTo("COMPLETED");

        // 未完成 PKM 登记时 MEM.011.001 应返回专用失败应答 MEM.012.001
        InboundResult mem011Rejected = subjectSampleService.queryCredit(
            "500000000000000000000000000001",
            "CI04"
        );
        assertThat(mem011Rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(messageMapper.findByCorrelationId(mem011Rejected.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("MEM.011.001", "MEM.012.001");
    }

    private PublicControlQueryRequest query(
        String queryChannel,
        String queryParticipant,
        String queryId
    ) {
        PublicControlQueryRequest request = new PublicControlQueryRequest();
        request.setQueryChannelCode(queryChannel);
        request.setQueryParticipantCode(queryParticipant);
        request.setResponderChannelCode("100596");
        request.setResponderParticipantCode("000023129");
        request.setQueryDate(LocalDate.now().toString());
        request.setQueryId(queryId);
        request.setContent("PKM 登记门禁测试查询");
        return request;
    }
}
