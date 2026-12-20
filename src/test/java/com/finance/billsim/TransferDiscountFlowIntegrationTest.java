package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.SampleTradeService;
import com.finance.billsim.service.ScenarioService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-transfer-discount;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class TransferDiscountFlowIntegrationTest {
    private static final String PACKAGE_1 = "500000000000000000000000000001";
    private static final String PACKAGE_2 = "500000000000000000000000000002";
    private static final String PARTICIPANT_A = "100000001";
    private static final String PARTICIPANT_B = "200000001";

    @Autowired
    private SampleTradeService sampleTradeService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private TradeMapper tradeMapper;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private ScenarioService scenarioService;

    @Test
    void completesTransferDiscountDialogueQuote() {
        InboundResult result = sampleTradeService.transferDiscountQuote(PACKAGE_1, false);

        assertThat(result.getStatus())
            .withFailMessage(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("deal completed");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        assertThat(bill.getCirculationFlag()).isEqualTo("可流通");
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(
            messageMapper.findById(result.getMessageInstanceId()).getBusinessCaseId()
        );
        assertThat(quote.getQuoteStatus()).isEqualTo("ACCEPTED");
        assertThat(quote.getDealId()).isNotBlank();
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(com.finance.billsim.domain.MessageRecord::getMessageCode)
            .contains(
                "CES.001.002",
                "CES.010.002",
                "CES.002.002",
                "CES.011.002",
                "CES.003.002",
                "CAS.001.002",
                "CIM.025.001"
            );
    }

    @Test
    void terminatesTransferDiscountQuoteAndRestoresBill() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("transfer-discount-reject");
        rule.setBusinessType("TRADE_QUOTE");
        rule.setAction("AUTO_REJECT");
        scenarioService.create(rule);

        InboundResult result = sampleTradeService.transferDiscountQuote(PACKAGE_1, false);

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(bill.getCirculationFlag()).isEqualTo("可流通");
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(
            messageMapper.findById(result.getMessageInstanceId()).getBusinessCaseId()
        );
        assertThat(quote.getQuoteStatus()).isEqualTo("TERMINATED");
    }

    @Test
    void completesSameParticipantTransferDiscountThroughManualResponse() {
        InboundResult application =
            sampleTradeService.transferDiscountQuote(PACKAGE_2, true);
        assertThat(application.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> PACKAGE_2.equals(rowValue(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(rowValue(pending, "task_id")));

        InboundResult decision = manualApprovalService.decide(
            taskId,
            true,
            "同机构转贴现成交"
        );

        assertThat(decision.getStatus()).isEqualTo("COMPLETED");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(bill.getCirculationFlag()).isEqualTo("可流通");
    }

    @Test
    void modifiesOpenDialogueQuoteBeforeManualAcceptance() {
        InboundResult initial =
            sampleTradeService.transferDiscountQuote(PACKAGE_2, true);
        assertThat(initial.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        Long businessCaseId =
            messageMapper.findById(initial.getMessageInstanceId()).getBusinessCaseId();
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(businessCaseId);
        String initialMessageId =
            messageMapper.findById(initial.getMessageInstanceId()).getMessageId();

        InboundResult modified = sampleTradeService.transferDiscountQuoteModification(
            PACKAGE_2,
            quote.getQuoteId(),
            initialMessageId,
            true
        );

        assertThat(modified.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        TradeQuoteRecord updated = tradeMapper.findQuoteByQuoteId(quote.getQuoteId());
        assertThat(updated.getTradeRate()).isEqualByComparingTo("0.01");
        assertThat(updated.getApplicationMessageInstanceId())
            .isEqualTo(modified.getMessageInstanceId());
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> PACKAGE_2.equals(rowValue(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(rowValue(pending, "task_id")));

        InboundResult accepted = manualApprovalService.decide(
            taskId,
            true,
            "修改后成交"
        );
        assertThat(accepted.getStatus()).isEqualTo("COMPLETED");
    }

    private Object rowValue(Map<String, Object> row, String name) {
        Object value = row.get(name);
        return value != null ? value : row.get(name.toUpperCase());
    }
}
