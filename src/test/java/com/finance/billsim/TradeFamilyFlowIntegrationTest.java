package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.SampleTradeService;
import com.finance.billsim.service.TradeClickResponseService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-trade-family;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class TradeFamilyFlowIntegrationTest {
    private static final String PACKAGE_1 = "500000000000000000000000000001";
    private static final String PACKAGE_2 = "500000000000000000000000000002";
    private static final String PACKAGE_3 = "500000000000000000000000000003";
    private static final String PARTICIPANT_A = "100000001";
    private static final String PARTICIPANT_B = "200000001";

    @Autowired
    private SampleTradeService sampleTradeService;

    @Autowired
    private TradeFamilyMapper tradeFamilyMapper;

    @Autowired
    private TradeMapper tradeMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private TradeClickResponseService clickResponseService;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Test
    void createsModifiesAndCancelsTransferDiscountInquiry() {
        InboundResult created =
            sampleTradeService.transferDiscountInquiry(PACKAGE_1, false);
        assertThat(created.getStatus())
            .withFailMessage(created.getResultMessage())
            .isEqualTo("COMPLETED");
        TradeInquiryRecord inquiry =
            tradeFamilyMapper.findInquiryByApplicationMessageId(
                created.getMessageInstanceId()
            );
        assertThat(inquiry).isNotNull();
        assertThat(inquiry.getInquiryStatus()).isEqualTo("SENT");

        InboundResult modified = sampleTradeService.transferDiscountInquiryModification(
            inquiry.getReqId(),
            PACKAGE_2,
            PACKAGE_1,
            false
        );
        assertThat(modified.getStatus()).isEqualTo("COMPLETED");
        TradeInquiryRecord updated =
            tradeFamilyMapper.findInquiryByReqId(inquiry.getReqId());
        assertThat(updated.getModificationCount()).isEqualTo(1);
        assertThat(tradeFamilyMapper.findTradeBills("INQUIRY", updated.getId()))
            .extracting(item -> item.getPackageNo())
            .containsExactly(PACKAGE_2);

        InboundResult canceled =
            sampleTradeService.transferDiscountInquiryCancel(updated.getReqId());
        assertThat(canceled.getStatus()).isEqualTo("COMPLETED");
        assertThat(tradeFamilyMapper.findInquiryByReqId(updated.getReqId())
            .getInquiryStatus()).isEqualTo("CANCELED");
    }

    @Test
    void rejectsPartialSubrangeOnDialogueQuoteModifyAndAcceptsFullBillRateModify() {
        InboundResult created =
            sampleTradeService.transferDiscountQuote(PACKAGE_1, true);
        MessageRecord application = messageMapper.findById(created.getMessageInstanceId());
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(
            application.getBusinessCaseId()
        );

        // CPES 票据交易分册明确规定暂不支持分包后发起申请
        InboundResult partialRejected = sampleTradeService.transferDiscountQuoteModification(
            PACKAGE_1,
            quote.getQuoteId(),
            application.getMessageId(),
            true,
            "000000000001,000000000005",
            new java.math.BigDecimal("50000.00"),
            new java.math.BigDecimal("0.015")
        );
        assertThat(partialRejected.getStatus()).isEqualTo("REJECTED");

        // 全票修改利率应正常受理
        InboundResult modified = sampleTradeService.transferDiscountQuoteModification(
            PACKAGE_1,
            quote.getQuoteId(),
            application.getMessageId(),
            true,
            null,
            null,
            new java.math.BigDecimal("0.015")
        );
        assertThat(modified.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        TradeQuoteRecord updated =
            tradeMapper.findQuoteByQuoteId(quote.getQuoteId());
        assertThat(updated.getTradeRate()).isEqualByComparingTo("0.015");
    }

    @Test
    void completesClickQuoteAndTransfersBillOwnership() {
        InboundResult result = sampleTradeService.clickQuote(
            PACKAGE_1,
            false,
            false,
            true
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("deal completed");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        TradeClickQuoteRecord quote = tradeFamilyMapper.findRecentClickQuotes().get(0);
        assertThat(quote.getQuoteStatus()).isEqualTo("FILLED");
        assertThat(quote.getRemainingAmount()).isEqualByComparingTo("0.00");
        TradeDealRecord deal = tradeFamilyMapper.findDealByDealId(quote.getDealId());
        assertThat(deal.getClearingStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void completesBuyerClickQuoteWhenVirtualSellerSubmitsBills() {
        InboundResult sell = sampleTradeService.clickQuote(
            PACKAGE_1,
            false,
            false,
            true
        );
        assertThat(sell.getStatus()).isEqualTo("COMPLETED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1)
            .getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);

        InboundResult buy = sampleTradeService.clickBuyQuote(true);

        assertThat(buy.getStatus())
            .withFailMessage(buy.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1)
            .getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(tradeFamilyMapper.findRecentClickQuotes().get(0).getTradeDirection())
            .isEqualTo("TDD01");
    }

    @Test
    void completesSameParticipantClickQuoteThroughManualResponse() {
        InboundResult application = sampleTradeService.clickQuote(
            PACKAGE_2,
            false,
            true,
            true
        );
        assertThat(application.getStatus())
            .withFailMessage(application.getResultMessage())
            .isEqualTo("COMPLETED");
        Long taskId = manualApprovalService.pending().stream()
            .filter(row -> PACKAGE_2.equals(
                row.get("package_no") == null
                    ? row.get("PACKAGE_NO") : row.get("package_no")
            ))
            .map(row -> Long.valueOf(String.valueOf(
                row.get("task_id") == null ? row.get("TASK_ID") : row.get("task_id")
            )))
            .findFirst()
            .orElseThrow(AssertionError::new);

        InboundResult result = manualApprovalService.decide(
            taskId,
            true,
            "同机构点击成交"
        );

        assertThat(result.getStatus())
            .withFailMessage(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(tradeFamilyMapper.findRecentClickQuotes().get(0).getQuoteStatus())
            .isEqualTo("FILLED");
    }

    @Test
    void partiallyFillsThenCancelsClickQuoteWithoutReversingCompletedDeal() {
        InboundResult created = sampleTradeService.clickQuote(
            PACKAGE_1 + "," + PACKAGE_2,
            true,
            false,
            false
        );
        TradeClickQuoteRecord quote = tradeFamilyMapper
            .findClickQuoteByApplicationMessageId(created.getMessageInstanceId());
        MessageRecord application = messageMapper.findById(created.getMessageInstanceId());
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseById(quote.getBusinessCaseId());

        InboundResult partial = clickResponseService.respondAutomatically(
            application,
            businessCase,
            quote,
            false,
            PACKAGE_2
        );

        assertThat(partial.getStatus()).isEqualTo("COMPLETED");
        TradeClickQuoteRecord updated =
            tradeFamilyMapper.findClickQuoteByQuoteId(quote.getQuoteId());
        assertThat(updated.getQuoteStatus()).isEqualTo("PARTIALLY_FILLED");
        assertThat(updated.getFilledAmount()).isEqualByComparingTo("100000.00");
        assertThat(updated.getRemainingAmount()).isEqualByComparingTo("100000.00");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_2)
            .getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);

        InboundResult canceled = sampleTradeService.clickCancel(
            quote.getQuoteId(),
            quote.getQuoteRelId()
        );

        assertThat(canceled.getStatus()).isEqualTo("COMPLETED");
        assertThat(tradeFamilyMapper.findClickQuoteByQuoteId(quote.getQuoteId())
            .getQuoteStatus()).isEqualTo("VOIDED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1)
            .getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_2)
            .getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
    }

    @Test
    void clearingFailureTerminatesClickQuoteAndRestoresBill() {
        InboundResult created = sampleTradeService.clickQuote(
            PACKAGE_3,
            false,
            false,
            false
        );
        TradeClickQuoteRecord quote = tradeFamilyMapper
            .findClickQuoteByApplicationMessageId(created.getMessageInstanceId());
        InboundResult failed = clickResponseService.respondAutomatically(
            messageMapper.findById(created.getMessageInstanceId()),
            businessMapper.findBusinessCaseById(quote.getBusinessCaseId()),
            quote,
            true,
            null
        );

        assertThat(failed.getStatus()).isEqualTo("REJECTED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_3)
            .getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        TradeClickQuoteRecord updated =
            tradeFamilyMapper.findClickQuoteByQuoteId(quote.getQuoteId());
        assertThat(updated.getQuoteStatus()).isEqualTo("TERMINATED");
        assertThat(updated.getClearingStatus()).isEqualTo("CLEARING_FAILED");
    }

    @Test
    void matchesAnonymousRepoQuoteAndAcceptsSubmittedBills() {
        InboundResult matched =
            sampleTradeService.anonymousRepoQuote(true, false);
        assertThat(matched.getStatus()).isEqualTo("COMPLETED");
        TradeAnonymousQuoteRecord quote = tradeFamilyMapper
            .findAnonymousQuoteByApplicationMessageId(matched.getMessageInstanceId());
        assertThat(quote.getQuoteStatus()).isEqualTo("MATCHED");
        assertThat(quote.getDealId()).isNotBlank();

        InboundResult submitted = sampleTradeService.anonymousRepoSubmit(
            matched.getMessageInstanceId(),
            PACKAGE_1
        );

        assertThat(submitted.getStatus()).isEqualTo("COMPLETED");
        TradeAnonymousQuoteRecord completed = tradeFamilyMapper
            .findAnonymousQuoteByQuoteId(quote.getQuoteId());
        assertThat(completed.getQuoteStatus()).isEqualTo("COMPLETED");
        assertThat(completed.getDealStatus()).isEqualTo("DS01");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1)
            .getCirculationFlag()).isEqualTo("已质押");
        assertThat(tradeFamilyMapper.findDealByDealId(quote.getDealId())
            .getClearingStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void cancelsUnmatchedAnonymousRepoQuote() {
        InboundResult created =
            sampleTradeService.anonymousRepoQuote(false, false);
        TradeAnonymousQuoteRecord quote = tradeFamilyMapper
            .findAnonymousQuoteByApplicationMessageId(created.getMessageInstanceId());
        assertThat(quote.getQuoteStatus()).isEqualTo("SENT");

        InboundResult canceled =
            sampleTradeService.anonymousRepoCancel(quote.getQuoteId());

        assertThat(canceled.getStatus()).isEqualTo("COMPLETED");
        assertThat(tradeFamilyMapper.findAnonymousQuoteByQuoteId(quote.getQuoteId())
            .getQuoteStatus()).isEqualTo("CANCELED");
    }

}
