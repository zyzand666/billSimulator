package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PublicControlMessageService;
import com.finance.billsim.service.PublicControlQueryAdminService;
import com.finance.billsim.web.PublicControlMessageRequest;
import com.finance.billsim.web.PublicControlQueryRequest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "simulator.runtime-config-path=target/test-runtime-channel-fault.properties",
    "spring.datasource.url=jdbc:h2:mem:billsim-channel-fault;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class ChannelFaultGateIntegrationTest {
    @Autowired
    private PublicControlMessageService messageService;

    @Autowired
    private PublicControlQueryAdminService queryAdminService;

    @Autowired
    private MessageMapper messageMapper;

    @Test
    void faultChannelInboundIsRejectedUntilRecoveryNoticeArrives() {
        InboundResult normal = queryAdminService.submitQuery(
            query("100596", "000023129", "00000001")
        );
        assertThat(normal.getStatus()).isEqualTo("COMPLETED");

        messageService.send(ccm014("FA00", "100596"));

        InboundResult rejected = queryAdminService.submitQuery(
            query("100596", "000023129", "00000002")
        );
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getResultMessage()).contains("故障");
        List<MessageRecord> rejectedMessages = messageMapper.findByCorrelationId(
            rejected.getTraceId()
        );
        assertThat(rejectedMessages).hasSize(2);
        assertThat(rejectedMessages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("CCM.009.002", "CIM.001.002");
        assertThat(rejectedMessages.get(0).getProcessingResultCode())
            .isEqualTo("CHANNEL_FAULT");

        messageService.send(ccm014("FA01", "100596"));

        InboundResult recovered = queryAdminService.submitQuery(
            query("100596", "000023129", "00000003")
        );
        assertThat(recovered.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(recovered.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CCM.009.002", "CIM.001.002");
    }

    private PublicControlMessageRequest ccm014(
        String statusType,
        String... notifiedChannelCodes
    ) {
        PublicControlMessageRequest request = new PublicControlMessageRequest();
        request.setMessageCode("CCM.014.002");
        request.setStatusType(statusType);
        request.setNotifiedChannelCodes(Arrays.asList(notifiedChannelCodes));
        request.setExtensions(new ArrayList<>());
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
        request.setResponderChannelCode("100000");
        request.setResponderParticipantCode("100000001");
        request.setQueryDate(LocalDate.now().toString());
        request.setQueryId(queryId);
        request.setContent("渠道故障门禁测试查询");
        return request;
    }
}
