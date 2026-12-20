package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.SampleEndorsementService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class EndorsementFlowIntegrationTest {

    @Autowired
    private SampleEndorsementService sampleEndorsementService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Test
    void splitsOutgoingRangeAndKeepsRemainderWithEndorser() {
        BillRecord before = businessMapper.findFirstTransferableBill("100000001");
        assertThat(before).isNotNull();
        assertThat(before.getSplitFlag()).isEqualTo(1);
        long start = before.getRangeStartNo();
        long splitEnd = start + Math.max(1L, (before.getRangeEndNo() - start) / 2);
        assertThat(splitEnd).isLessThan(before.getRangeEndNo());

        InboundResult result = sampleEndorsementService.sendPartial(splitEnd);

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        List<BillRecord> rows = businessMapper.findBillsByPackageNo(
            before.getPackageNo()
        );
        assertThat(rows).hasSize(2);
        BillRecord outgoing = rows.stream()
            .filter(row -> row.getRangeStartNo() == start)
            .findFirst()
            .orElseThrow(AssertionError::new);
        BillRecord remainder = rows.stream()
            .filter(row -> row.getRangeStartNo() == splitEnd + 1)
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(outgoing.getRangeEndNo()).isEqualTo(splitEnd);
        assertThat(outgoing.getCurrentHolderParticipantCode()).isEqualTo("200000001");
        assertThat(outgoing.getParentBillId()).isEqualTo(remainder.getId());
        assertThat(outgoing.getSplitFlag()).isEqualTo(1);
        assertThat(remainder.getRangeEndNo()).isEqualTo(before.getRangeEndNo());
        assertThat(remainder.getCurrentHolderParticipantCode()).isEqualTo("100000001");
        assertThat(outgoing.getFaceAmount().add(remainder.getFaceAmount()))
            .isEqualByComparingTo(before.getFaceAmount());
    }

    @Test
    void completesVirtualParticipantEndorsementFlow() {
        BillRecord before = businessMapper.findFirstTransferableBill("100000001");
        assertThat(before).isNotNull();

        InboundResult result = sampleEndorsementService.send(false);

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("accepted");

        List<MessageRecord> messages = messageMapper.findByCorrelationId(result.getTraceId());
        assertThat(messages).hasSize(7);
        assertThat(messages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(
                "NES.006.001",
                "CIM.001.002",
                "CIM.003.002",
                "CIM.025.001",
                "CIM.004.002",
                "CIM.001.002",
                "CIM.004.002"
            );

        BillRecord after = businessMapper.findBillById(before.getId());
        assertThat(after.getCurrentHolderParticipantCode()).isEqualTo("200000001");
        assertThat(after.getBillStatus()).isEqualTo("已收票");
        assertThat(after.getCirculationFlag()).isEqualTo("可流通");
    }

    @Test
    void routesSameParticipantEndorsementBackWithoutVirtualSignature() {
        InboundResult result = sampleEndorsementService.send(true);

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        assertThat(result.getResultMessage()).contains("same participant");

        List<MessageRecord> messages = messageMapper.findByCorrelationId(result.getTraceId());
        assertThat(messages).hasSize(4);
        assertThat(messages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(
                "NES.006.001",
                "CIM.001.002",
                "CIM.003.002",
                "CIM.025.001"
            );
        assertThat(messages)
            .filteredOn(message -> "CIM.004.002".equals(message.getMessageCode()))
            .isEmpty();
    }
}
