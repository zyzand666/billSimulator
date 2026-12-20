package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.RediscountCreditRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.RediscountService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.TradeUiInitiationService;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-trade-repo-rediscount;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class TradeRepoAndRediscountIntegrationTest {
    private static final String PACKAGE_1 = "500000000000000000000000000001";
    private static final String PACKAGE_2 = "500000000000000000000000000002";
    private static final String PACKAGE_3 = "500000000000000000000000000003";
    private static final String PARTICIPANT_A = "100000001";
    private static final String PARTICIPANT_B = "200000001";

    @Autowired
    private TradeUiInitiationService initiationService;

    @Autowired
    private RediscountService rediscountService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private TradeMapper tradeMapper;

    @Autowired
    private TradeFamilyMapper tradeFamilyMapper;

    @Autowired
    private RediscountMapper rediscountMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Test
    void pledgeRepoDialogueQuoteCompletesWithCes005AndCes006() {
        responsePolicyService.setAutoRespond(true);
        responsePolicyService.setAutoAccept("TRADE_REPO_PLEDGE", true);
        InboundResult result = initiationService.initiateDialogueQuote(
            "BT02",
            PACKAGE_1,
            PARTICIPANT_B,
            new BigDecimal("90000.00"),
            7,
            new BigDecimal("0.022000"),
            null,
            "ST02",
            "CSM01",
            null
        );
        assertThat(result.getStatus()).withFailMessage(result.getResultMessage()).isEqualTo("COMPLETED");
        MessageRecord app = messageMapper.findById(result.getMessageInstanceId());
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(app.getBusinessCaseId());
        assertThat(quote).isNotNull();
        assertThat(quote.getBusinessType()).isEqualTo("BT02");
        assertThat(quote.getQuoteStatus()).isEqualTo("ACCEPTED");
        assertThat(quote.getDealId()).isNotBlank();

        List<MessageRecord> chain = messageMapper.findByCorrelationId(app.getCorrelationId());
        assertThat(chain)
            .extracting(MessageRecord::getMessageCode)
            .contains("CES.004.002", "CES.010.002", "CES.005.002", "CES.011.002", "CES.006.002");

        // 质押式回购成交后票据仍归正回购方持有且流转标志转为已质押
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(bill.getCirculationFlag()).isEqualTo("已质押");
    }

    @Test
    void buyoutRepoDialogueQuoteCompletesWithCes008AndCes009AndTransfersHolder() {
        responsePolicyService.setAutoRespond(true);
        responsePolicyService.setAutoAccept("TRADE_REPO_BUYOUT", true);
        InboundResult result = initiationService.initiateDialogueQuote(
            "BT03",
            PACKAGE_2,
            PARTICIPANT_B,
            null,
            14,
            new BigDecimal("0.023000"),
            new BigDecimal("0.021000"),
            "ST02",
            null,
            null
        );
        assertThat(result.getStatus()).withFailMessage(result.getResultMessage()).isEqualTo("COMPLETED");
        MessageRecord app = messageMapper.findById(result.getMessageInstanceId());
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(app.getBusinessCaseId());
        assertThat(quote).isNotNull();
        assertThat(quote.getBusinessType()).isEqualTo("BT03");
        assertThat(quote.getQuoteStatus()).isEqualTo("ACCEPTED");

        List<MessageRecord> chain = messageMapper.findByCorrelationId(app.getCorrelationId());
        assertThat(chain)
            .extracting(MessageRecord::getMessageCode)
            .contains("CES.007.002", "CES.010.002", "CES.008.002", "CES.011.002", "CES.009.002");

        // 买断式回购首期过户至逆回购方且流转标志按附录6转为待赎回
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        assertThat(bill.getCirculationFlag()).isEqualTo("待赎回");
    }

    @Test
    void repoDialogueQuoteManualRejectEmitsCes012AndRestoresBill() {
        responsePolicyService.setAutoRespond(false);
        InboundResult created = initiationService.initiateDialogueQuote(
            "BT02",
            PACKAGE_3,
            PARTICIPANT_B,
            new BigDecimal("80000.00"),
            7,
            new BigDecimal("0.020000"),
            null,
            "ST02",
            "CSM01",
            null
        );
        assertThat(created.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        MessageRecord app = messageMapper.findById(created.getMessageInstanceId());
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(app.getBusinessCaseId());
        assertThat(quote.getQuoteStatus()).isEqualTo("SENT");

        InboundResult rejected = initiationService.respondDialogueQuote(quote.getQuoteId(), false);
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");

        TradeQuoteRecord updated = tradeMapper.findQuoteByQuoteId(quote.getQuoteId());
        assertThat(updated.getQuoteStatus()).isEqualTo("TERMINATED");

        List<MessageRecord> chain = messageMapper.findByCorrelationId(app.getCorrelationId());
        assertThat(chain)
            .extracting(MessageRecord::getMessageCode)
            .contains("CES.004.002", "CES.005.002", "CES.011.002", "CES.012.002");

        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_3);
        assertThat(bill.getCirculationFlag()).isEqualTo("可流通");
    }

    @Test
    void pledgeAndBuyoutRepoInquiriesForwardAndCancelCleanly() {
        InboundResult bt02 = initiationService.initiateInquiry(
            "BT02",
            "CRD02",
            PACKAGE_1,
            new BigDecimal("100000.00"),
            new BigDecimal("0.021000"),
            null,
            "CSM01",
            null,
            "质押式回购询价"
        );
        assertThat(bt02.getStatus()).withFailMessage(bt02.getResultMessage()).isEqualTo("COMPLETED");
        TradeInquiryRecord inq2 =
            tradeFamilyMapper.findInquiryByApplicationMessageId(bt02.getMessageInstanceId());
        assertThat(inq2).isNotNull();
        assertThat(inq2.getBusinessType()).isEqualTo("BT02");
        assertThat(messageMapper.findByCorrelationId(
            messageMapper.findById(bt02.getMessageInstanceId()).getCorrelationId()
        )).extracting(MessageRecord::getMessageCode)
            .contains("CES.015.002", "CES.010.002", "CES.016.002");

        InboundResult cancel2 = initiationService.cancelInquiry(inq2.getReqId(), "撤销BT02询价");
        assertThat(cancel2.getStatus()).isEqualTo("COMPLETED");
        assertThat(tradeFamilyMapper.findInquiryByReqId(inq2.getReqId()).getInquiryStatus())
            .isEqualTo("CANCELED");

        InboundResult bt03 = initiationService.initiateInquiry(
            "BT03",
            "CRD02",
            PACKAGE_2,
            new BigDecimal("100000.00"),
            new BigDecimal("0.023000"),
            new BigDecimal("0.021000"),
            null,
            null,
            "买断式回购询价"
        );
        assertThat(bt03.getStatus()).withFailMessage(bt03.getResultMessage()).isEqualTo("COMPLETED");
        TradeInquiryRecord inq3 =
            tradeFamilyMapper.findInquiryByApplicationMessageId(bt03.getMessageInstanceId());
        assertThat(inq3).isNotNull();
        assertThat(inq3.getBusinessType()).isEqualTo("BT03");
        assertThat(messageMapper.findByCorrelationId(
            messageMapper.findById(bt03.getMessageInstanceId()).getCorrelationId()
        )).extracting(MessageRecord::getMessageCode)
            .contains("CES.017.002", "CES.010.002", "CES.018.002");

        InboundResult cancel3 = initiationService.cancelInquiry(inq3.getReqId(), "撤销BT03询价");
        assertThat(cancel3.getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void rediscountBuyoutReturnModifyAndApproveCompletesWithCes024AndCes023() {
        responsePolicyService.setAutoRespond(false);
        InboundResult created = rediscountService.submitApplyFromUi(
            "RBT01",
            "0",
            null,
            null,
            PACKAGE_1,
            PARTICIPANT_B,
            null,
            60,
            new BigDecimal("0.020000"),
            "ST02"
        );
        assertThat(created.getStatus())
            .withFailMessage(created.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        MessageRecord appMsg = messageMapper.findById(created.getMessageInstanceId());
        RediscountApplyRecord apply =
            rediscountMapper.findApplyByBusinessCaseId(appMsg.getBusinessCaseId());
        assertThat(apply).isNotNull();
        assertThat(apply.getApplyId()).hasSize(17);
        assertThat(apply.getApplyStatus()).isEqualTo("PENDING_ACCEPT");

        // 人行审批拒绝退回（CES.024.002）
        Map<String, Object> rejected = rediscountService.rejectByPboc(
            apply.getApplyId(),
            "PBOC01",
            "人行审核员",
            "补充影像资料",
            null,
            null,
            null,
            null,
            null,
            null
        );
        assertThat(rejected.get("messageCode")).isEqualTo("CES.024.002");
        String applyRelId = (String) rejected.get("applyRelId");
        assertThat(applyRelId).isNotBlank();
        assertThat(rediscountMapper.findApplyByApplyId(apply.getApplyId()).getApplyStatus())
            .isEqualTo("RETURNED");

        // 修改重发（CES.022.002 ActType=1）
        InboundResult modified = rediscountService.submitApplyFromUi(
            "RBT01",
            "1",
            apply.getApplyId(),
            applyRelId,
            PACKAGE_1,
            PARTICIPANT_B,
            null,
            45,
            new BigDecimal("0.019500"),
            "ST02"
        );
        assertThat(modified.getStatus())
            .withFailMessage(modified.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        assertThat(rediscountMapper.findApplyByApplyId(apply.getApplyId()).getApplyStatus())
            .isEqualTo("PENDING_ACCEPT");

        // 人行审批通过（CES.023.002）
        Map<String, Object> approved = rediscountService.approveByPboc(
            apply.getApplyId(), null, null, null, null, null, null
        );
        assertThat(approved.get("messageCode")).isEqualTo("CES.023.002");
        assertThat(approved.get("applyStatus")).isEqualTo("DEAL_DONE");

        // 买断式再贴现成交后票据权属转移至人行参与者
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        assertThat(bill.getCirculationFlag()).isEqualTo("可流通");
    }

    @Test
    void rediscountPledgeReturnAndVoidReleasesLockedBill() {
        responsePolicyService.setAutoRespond(false);
        InboundResult created = rediscountService.submitApplyFromUi(
            "RBT02",
            "0",
            null,
            null,
            PACKAGE_2,
            PARTICIPANT_B,
            new BigDecimal("95000.00"),
            30,
            new BigDecimal("0.021000"),
            "ST02"
        );
        assertThat(created.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        MessageRecord appMsg = messageMapper.findById(created.getMessageInstanceId());
        RediscountApplyRecord apply =
            rediscountMapper.findApplyByBusinessCaseId(appMsg.getBusinessCaseId());
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_2).getCirculationFlag())
            .isEqualTo("处理中");

        rediscountService.rejectByPboc(
            apply.getApplyId(), null, null, "退回作废测试", null, null, null, null, null, null
        );
        InboundResult voided = rediscountService.submitVoidFromUi(apply.getApplyId(), "作废申请");
        assertThat(voided.getStatus())
            .withFailMessage(voided.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(rediscountMapper.findApplyByApplyId(apply.getApplyId()).getApplyStatus())
            .isEqualTo("VOIDED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_2).getCirculationFlag())
            .isEqualTo("可流通");
    }

    @Test
    void rediscountCreditAndRelationNoticesEmitValidXmlAndEnforceChecks() {
        // 下发 CES.027 受理关系（先删除再新增）
        Map<String, Object> delRel = rediscountService.sendRelationNotice(
            "1", PARTICIPANT_B, PARTICIPANT_A, "100000"
        );
        assertThat(delRel.get("messageCode")).isEqualTo("CES.027.002");

        InboundResult rejectedByRel = rediscountService.submitApplyFromUi(
            "RBT02", "0", null, null, PACKAGE_3, PARTICIPANT_B,
            new BigDecimal("80000.00"), 30, new BigDecimal("0.020000"), "ST02"
        );
        assertThat(rejectedByRel.getStatus()).isEqualTo("REJECTED");

        rediscountService.sendRelationNotice("0", PARTICIPANT_B, PARTICIPANT_A, "100000");

        // 下发 CES.026 授信通知（设置较小额度拦截，再调高额度放行）
        RediscountCreditRecord lowCredit = new RediscountCreditRecord();
        lowCredit.setAuthType("2");
        lowCredit.setAuthAmount(new BigDecimal("100.00"));
        lowCredit.setIsValid("1");
        Map<String, Object> creditResp = rediscountService.sendCreditNotice(
            PARTICIPANT_A, "100000", Collections.singletonList(lowCredit)
        );
        assertThat(creditResp.get("messageCode")).isEqualTo("CES.026.002");

        InboundResult rejectedByCredit = rediscountService.submitApplyFromUi(
            "RBT02", "0", null, null, PACKAGE_3, PARTICIPANT_B,
            new BigDecimal("80000.00"), 30, new BigDecimal("0.020000"), "ST02"
        );
        assertThat(rejectedByCredit.getStatus()).isEqualTo("REJECTED");

        RediscountCreditRecord highCredit = new RediscountCreditRecord();
        highCredit.setAuthType("2");
        highCredit.setAuthAmount(new BigDecimal("5000000.00"));
        highCredit.setIsValid("1");
        rediscountService.sendCreditNotice(
            PARTICIPANT_A, "100000", Collections.singletonList(highCredit)
        );

        responsePolicyService.setAutoRespond(true);
        responsePolicyService.setAutoAccept("REDISCOUNT_PLEDGE", true);
        InboundResult accepted = rediscountService.submitApplyFromUi(
            "RBT02", "0", null, null, PACKAGE_3, PARTICIPANT_B,
            new BigDecimal("80000.00"), 30, new BigDecimal("0.020000"), "ST02"
        );
        assertThat(accepted.getStatus())
            .withFailMessage(accepted.getResultMessage())
            .isEqualTo("COMPLETED");
        MessageRecord appMsg = messageMapper.findById(accepted.getMessageInstanceId());
        assertThat(messageMapper.findByCorrelationId(appMsg.getCorrelationId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CES.020.002", "CES.010.002", "CES.021.002");
    }
}
