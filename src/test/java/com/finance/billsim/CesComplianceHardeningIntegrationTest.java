package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.RediscountCreditRecord;
import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.RediscountService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.TradeDayEndExpiryService;
import com.finance.billsim.service.TradeRepoMaturityService;
import com.finance.billsim.service.TradeUiInitiationService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * CPES V1.4 票据交易分册（CES.001–CES.037）全量合规加固集成测试。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-ces-compliance;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class CesComplianceHardeningIntegrationTest {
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
    private TradeRepoMaturityService tradeRepoMaturityService;

    @Autowired
    private TradeDayEndExpiryService tradeDayEndExpiryService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private BusinessDateService businessDateService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private TradeMapper tradeMapper;

    @Autowired
    private TradeFamilyMapper tradeFamilyMapper;

    @Autowired
    private RediscountMapper rediscountMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void dialogueQuoteRecCmdZeroAcceptsAndOneTerminatesWithRefCmdZeroAndDirectionFlip() {
        responsePolicyService.setAutoRespond(false);
        InboundResult init = initiationService.initiateDialogueQuote(
            "BT01",
            null,
            PACKAGE_1,
            PARTICIPANT_B,
            null,
            null,
            new BigDecimal("0.022000"),
            null,
            "ST02",
            "CS00",
            "0",
            null,
            null
        );
        assertThat(init.getStatus()).withFailMessage(init.getResultMessage()).isEqualTo("APPLICATION_ACCEPTED");
        MessageRecord app = messageMapper.findById(init.getMessageInstanceId());
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(app.getBusinessCaseId());
        assertThat(quote.getTradeDirection()).isEqualTo("TDD02");
        assertThat(quote.getForwardMessageId()).isNotBlank();

        // 转发给买方的 CES.002 必须翻转为买入方向（TDD01）
        MessageRecord forward = messageMapper.findByMessageId(quote.getForwardMessageId());
        assertThat(forward).isNotNull();
        String forwardXml = messageMapper.findPayload(forward.getId()).getRawXml();
        assertThat(forwardXml).contains("<TrdDir>TDD01</TrdDir>");

        // 买方使用 RecCmd=0 同意成交，双方均收到 CES.003 与 CAS.001(RE1011)，买方收到 CIM.025
        InboundResult accept = initiationService.respondDialogueQuote(quote.getQuoteId(), true);
        assertThat(accept.getStatus()).withFailMessage(accept.getResultMessage()).isEqualTo("COMPLETED");
        String ces011Xml = messageMapper.findPayload(accept.getMessageInstanceId()).getRawXml();
        assertThat(ces011Xml).contains("<RecCmd>0</RecCmd>");
        List<MessageRecord> chain = messageMapper.findByCorrelationId(app.getCorrelationId());
        assertThat(chain.stream().filter(m -> "CES.003.002".equals(m.getMessageCode())).count())
            .isEqualTo(2);
        assertThat(chain.stream().filter(m -> "CAS.001.002".equals(m.getMessageCode())).count())
            .isEqualTo(2);
        assertThat(chain.stream().filter(m -> "CIM.025.001".equals(m.getMessageCode())).count())
            .isEqualTo(1);

        // 第二笔报价使用 RecCmd=1 手工终止，下发 CES.012 RefCmd=0 并释放票据
        InboundResult init2 = initiationService.initiateDialogueQuote(
            "BT01", PACKAGE_2, PARTICIPANT_B, null, null,
            new BigDecimal("0.020000"), null, "ST02", null, null
        );
        MessageRecord app2 = messageMapper.findById(init2.getMessageInstanceId());
        TradeQuoteRecord quote2 = tradeMapper.findQuoteByBusinessCaseId(app2.getBusinessCaseId());
        InboundResult term = initiationService.respondDialogueQuote(quote2.getQuoteId(), false);
        assertThat(term.getStatus()).isEqualTo("REJECTED");
        assertThat(messageMapper.findPayload(term.getMessageInstanceId()).getRawXml())
            .contains("<RecCmd>1</RecCmd>");
        List<MessageRecord> ces012List = messageMapper.findByCorrelationId(app2.getCorrelationId())
            .stream()
            .filter(m -> "CES.012.002".equals(m.getMessageCode()))
            .collect(java.util.stream.Collectors.toList());
        assertThat(ces012List).hasSize(2);
        assertThat(messageMapper.findPayload(ces012List.get(0).getId()).getRawXml())
            .contains("<RefCmd>0</RefCmd>");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_2).getCirculationFlag())
            .isEqualTo("可流通");
    }

    @Test
    void dialogueQuoteBuyerRoundTripModifyAndSellerAccept() {
        responsePolicyService.setAutoRespond(false);
        InboundResult init = initiationService.initiateDialogueQuote(
            "BT01", PACKAGE_1, PARTICIPANT_B, null, null,
            new BigDecimal("0.025000"), null, "ST02", null, null
        );
        MessageRecord app = messageMapper.findById(init.getMessageInstanceId());
        TradeQuoteRecord quote = tradeMapper.findQuoteByBusinessCaseId(app.getBusinessCaseId());

        // 买方发起还价修改（QuoteOp=1，senderIsBuyer=true）
        InboundResult modified = initiationService.modifyDialogueQuote(
            quote.getQuoteId(),
            null,
            null,
            new BigDecimal("0.021000"),
            null,
            "ST02",
            true
        );
        assertThat(modified.getStatus())
            .withFailMessage(modified.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        TradeQuoteRecord afterModify = tradeMapper.findQuoteByQuoteId(quote.getQuoteId());
        assertThat(afterModify.getTradeRate()).isEqualByComparingTo("0.021000");
        assertThat(afterModify.getLastSenderBranch()).isEqualTo(PARTICIPANT_B);

        // 卖方同意买方还价后成交
        InboundResult accepted = initiationService.respondDialogueQuote(quote.getQuoteId(), true);
        assertThat(accepted.getStatus())
            .withFailMessage(accepted.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1).getCurrentHolderParticipantCode())
            .isEqualTo(PARTICIPANT_B);
    }

    @Test
    void inquiryEnforcesXsdModifyAndDownlinkCancel() {
        InboundResult created = initiationService.initiateInquiry(
            "BT01",
            "TDD02",
            null,
            PACKAGE_1,
            new BigDecimal("100000.00"),
            new BigDecimal("0.022000"),
            null,
            "1",
            null,
            "AC01",
            "TM000",
            "TM180",
            null,
            null,
            "全市场转贴现询价"
        );
        assertThat(created.getStatus())
            .withFailMessage(created.getResultMessage())
            .isEqualTo("COMPLETED");
        String ces013Xml = messageMapper.findPayload(created.getMessageInstanceId()).getRawXml();
        assertThat(ces013Xml).doesNotContain("<OrgnlMsgId>");
        assertThat(ces013Xml).contains("<MinTenorDays>TM000</MinTenorDays>");

        TradeInquiryRecord inquiry = tradeFamilyMapper.findInquiryByApplicationMessageId(
            created.getMessageInstanceId()
        );
        InboundResult modified = initiationService.modifyInquiry(
            inquiry.getReqId(),
            new BigDecimal("100000.00"),
            new BigDecimal("0.020500"),
            null,
            "下调利率"
        );
        assertThat(modified.getStatus())
            .withFailMessage(modified.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(tradeFamilyMapper.findInquiryByReqId(inquiry.getReqId()).getModificationCount())
            .isEqualTo(1);

        InboundResult canceled = initiationService.cancelInquiry(inquiry.getReqId(), "撤销询价");
        assertThat(canceled.getStatus()).isEqualTo("COMPLETED");
        MessageRecord appMsg = messageMapper.findById(created.getMessageInstanceId());
        long ces019Count = messageMapper.findByCorrelationId(appMsg.getCorrelationId())
            .stream()
            .filter(m -> "CES.019.002".equals(m.getMessageCode()))
            .count();
        // 上行 CES.019 + 下行转发 CES.019（CdesSgntr）
        assertThat(ces019Count).isGreaterThanOrEqualTo(2);
    }

    @Test
    void clickQuoteEnforcesTs03DvpAndSupportsManualCes030Response() {
        // TS03 外部点击不允许 ST02 FOP
        InboundResult rejectedFop = initiationService.initiateClickQuote(
            "TDD02", null, PACKAGE_1, null, new BigDecimal("0.020000"),
            "ST02", "CS00", "TS03", false, new BigDecimal("1.00"), false, false, null
        );
        assertThat(rejectedFop.getStatus()).isEqualTo("REJECTED");

        // TS02 内部点击允许 ST02 与 0.00 利率；外部机构（不同渠道）应答 TS02 必须被拦截，同渠道机构手工 CES.030 应答可成交
        InboundResult created = initiationService.initiateClickQuote(
            "TDD02", null, PACKAGE_1, null, new BigDecimal("0.00"),
            "ST02", "CS00", "TS02", false, new BigDecimal("1.00"), false, true, null
        );
        assertThat(created.getStatus())
            .withFailMessage(created.getResultMessage())
            .isEqualTo("COMPLETED");
        TradeClickQuoteRecord quote = tradeFamilyMapper.findClickQuoteByApplicationMessageId(
            created.getMessageInstanceId()
        );
        assertThat(quote.getTradeDirection()).isEqualTo("TDD02");

        InboundResult externalRejected = initiationService.respondClickQuote(
            quote.getQuoteId(), PARTICIPANT_B, null, null
        );
        assertThat(externalRejected.getStatus()).isEqualTo("REJECTED");

        InboundResult responded = initiationService.respondClickQuote(
            quote.getQuoteId(), PARTICIPANT_A, null, null
        );
        assertThat(responded.getStatus())
            .withFailMessage(responded.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1).getCurrentHolderParticipantCode())
            .isEqualTo(PARTICIPANT_A);
    }

    @Test
    void anonymousRepoOrderBookMatchesRealOppositeQuotesAndCompletesCrd01Submission() {
        // 机构 A 发起逆回购挂单（不自动虚拟撮合）
        InboundResult crd01 = initiationService.initiateAnonymousQuote(
            PARTICIPANT_A,
            "CRD01",
            new BigDecimal("100000.00"),
            "TM007",
            7,
            new BigDecimal("0.020000"),
            "AC01",
            "201",
            "CS00",
            false,
            false
        );
        assertThat(crd01.getStatus()).withFailMessage(crd01.getResultMessage()).isEqualTo("COMPLETED");
        TradeAnonymousQuoteRecord q1 = tradeFamilyMapper.findAnonymousQuoteByApplicationMessageId(
            crd01.getMessageInstanceId()
        );
        assertThat(q1.getQuoteStatus()).isEqualTo("SENT");

        // 机构 B 发起相反方向（正回购）挂单（同样不虚拟撮合）-> 触发真实订单簿撮合！
        InboundResult crd02 = initiationService.initiateAnonymousQuote(
            PARTICIPANT_B,
            "CRD02",
            new BigDecimal("100000.00"),
            "TM007",
            7,
            new BigDecimal("0.020000"),
            "AC01",
            "201",
            "CS00",
            false,
            false
        );
        assertThat(crd02.getStatus()).withFailMessage(crd02.getResultMessage()).isEqualTo("COMPLETED");
        TradeAnonymousQuoteRecord matchedQ1 = tradeFamilyMapper.findAnonymousQuoteByQuoteId(q1.getQuoteId());
        assertThat(matchedQ1.getQuoteStatus()).isEqualTo("MATCHED");
        assertThat(matchedQ1.getMatchedBranch()).isEqualTo(PARTICIPANT_B);
        assertThat(matchedQ1.getDealId()).isNotBlank();

        // 校验 CES.034 公式：SetAmt = BuyAmt - PayInt，SetAmt2 = BuyAmt
        MessageRecord appMsg = messageMapper.findById(crd02.getMessageInstanceId());
        MessageRecord ces034 = messageMapper.findByCorrelationId(appMsg.getCorrelationId())
            .stream()
            .filter(m -> "CES.034.002".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String ces034Xml = messageMapper.findPayload(ces034.getId()).getRawXml();
        assertThat(ces034Xml).contains("<SetAmt2 Ccy=\"CNY\">100000.00</SetAmt2>");

        // 将 PACKAGE_1 持票人设为机构 B（正回购方），由正回购方提交标的票据完成质押成交
        jdbcTemplate.update(
            "UPDATE sim_bill SET current_holder_participant_code = ?, current_holder_channel_code = ? WHERE package_no = ?",
            PARTICIPANT_B,
            "200000",
            PACKAGE_1
        );
        InboundResult submitted = initiationService.submitAnonymousBills(
            matchedQ1.getQuoteId(), null, PACKAGE_1
        );
        assertThat(submitted.getStatus())
            .withFailMessage(submitted.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1).getCirculationFlag())
            .isEqualTo("已质押");
        assertThat(messageMapper.findByCorrelationId(appMsg.getCorrelationId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CES.034.002", "CES.035.002", "CES.006.002", "CAS.001.002");
    }

    @Test
    void rediscountEnforcesCumulativeCreditAndRbt02PledgedState() {
        responsePolicyService.setAutoRespond(false);
        // 校验 CES.026 重复授信类型拦截
        RediscountCreditRecord dup1 = new RediscountCreditRecord();
        dup1.setAuthType("2");
        dup1.setAuthAmount(new BigDecimal("150000.00"));
        dup1.setIsValid("1");
        RediscountCreditRecord dup2 = new RediscountCreditRecord();
        dup2.setAuthType("2");
        dup2.setAuthAmount(new BigDecimal("200000.00"));
        dup2.setIsValid("1");
        assertThatThrownBy(() -> rediscountService.sendCreditNotice(
            PARTICIPANT_A, "100000", Arrays.asList(dup1, dup2)
        )).isInstanceOf(BusinessValidationException.class);

        // 下发 150,000 授信余额：第一笔 100,000 通过，第二笔 100,000（累计 200,000 > 150,000）被拦截
        rediscountService.sendCreditNotice(PARTICIPANT_A, "100000", Collections.singletonList(dup1));
        InboundResult first = rediscountService.submitApplyFromUi(
            "RBT02", "0", null, null, null, PACKAGE_1, PARTICIPANT_B,
            new BigDecimal("100000.00"), 14, new BigDecimal("0.020000"), "ST02"
        );
        assertThat(first.getStatus())
            .withFailMessage(first.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");

        InboundResult secondOverLimit = rediscountService.submitApplyFromUi(
            "RBT02", "0", null, null, null, PACKAGE_2, PARTICIPANT_B,
            new BigDecimal("100000.00"), 14, new BigDecimal("0.020000"), "ST02"
        );
        assertThat(secondOverLimit.getStatus()).isEqualTo("REJECTED");

        // 人行同意第一笔 RBT02 -> 票据转为已质押并生成 CES.021 + CAS.001
        MessageRecord appMsg = messageMapper.findById(first.getMessageInstanceId());
        RediscountApplyRecord apply =
            rediscountMapper.findApplyByBusinessCaseId(appMsg.getBusinessCaseId());
        Map<String, Object> approved = rediscountService.approveByPboc(
            apply.getApplyId(), null, null, null, null, null, null
        );
        assertThat(approved.get("messageCode")).isEqualTo("CES.021.002");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1).getCirculationFlag())
            .isEqualTo("已质押");
        assertThat(messageMapper.findByCorrelationId(appMsg.getCorrelationId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CES.021.002", "CAS.001.002");
    }

    @Test
    void businessWindowSs01RejectsCesWithCes010Confirmation() {
        LocalDate currentDate = businessDateProvider.currentDate();
        businessDateService.acceptNewState(currentDate, "SS01");
        try {
            InboundResult rejected = initiationService.initiateDialogueQuote(
                "BT01", PACKAGE_1, PARTICIPANT_B, null, null,
                new BigDecimal("0.020000"), null, "ST02", null, null
            );
            assertThat(rejected.getStatus()).isEqualTo("REJECTED");
            MessageRecord app = messageMapper.findById(rejected.getMessageInstanceId());
            List<MessageRecord> chain = messageMapper.findByCorrelationId(app.getCorrelationId());
            assertThat(chain)
                .extracting(MessageRecord::getMessageCode)
                .contains("CES.010.002")
                .doesNotContain("CIM.001.002");
        } finally {
            businessDateService.acceptNewState(currentDate, "SS00");
        }
    }

    @Test
    void dayEndMaturesRepoDealsAndExpiresOpenQuotes() {
        responsePolicyService.setAutoRespond(true);
        responsePolicyService.setAutoAccept("TRADE_REPO_PLEDGE", true);
        responsePolicyService.setAutoAccept("TRADE_REPO_BUYOUT", true);

        // 1. 成交一笔 BT02 质押式回购与一笔 BT03 买断式回购
        InboundResult bt02 = initiationService.initiateDialogueQuote(
            "BT02", PACKAGE_1, PARTICIPANT_B, new BigDecimal("90000.00"), 7,
            new BigDecimal("0.022000"), null, "ST02", "CSM01", null
        );
        assertThat(bt02.getStatus()).isEqualTo("COMPLETED");
        TradeQuoteRecord q2 = tradeMapper.findQuoteByBusinessCaseId(
            messageMapper.findById(bt02.getMessageInstanceId()).getBusinessCaseId()
        );
        InboundResult bt03 = initiationService.initiateDialogueQuote(
            "BT03", PACKAGE_2, PARTICIPANT_B, null, 7,
            new BigDecimal("0.022000"), new BigDecimal("0.021000"), "ST02", null, null
        );
        assertThat(bt03.getStatus()).isEqualTo("COMPLETED");
        TradeQuoteRecord q3 = tradeMapper.findQuoteByBusinessCaseId(
            messageMapper.findById(bt03.getMessageInstanceId()).getBusinessCaseId()
        );

        // 触发到期日终处理（模拟业务日推进至 +10 天）
        LocalDate maturityDay = businessDateProvider.currentDate().plusDays(10);
        assertThat(tradeRepoMaturityService.processMatureRepoDeal(q2.getDealId(), maturityDay, "test").getStatus())
            .isEqualTo("SUCCEEDED");
        assertThat(tradeRepoMaturityService.processMatureRepoDeal(q3.getDealId(), maturityDay, "test").getStatus())
            .isEqualTo("SUCCEEDED");
        // BT02 已解押恢复可流通
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1).getCirculationFlag())
            .isEqualTo("可流通");
        // BT03 到期权属返还正回购方（机构 A）
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_2).getCurrentHolderParticipantCode())
            .isEqualTo(PARTICIPANT_A);

        // 2. 挂一笔未应答对话报价并触发日终超时清退 -> CES.012(RefCmd=1) + 释放票据
        responsePolicyService.setAutoRespond(false);
        InboundResult openQuote = initiationService.initiateDialogueQuote(
            "BT01", PACKAGE_3, PARTICIPANT_B, null, null,
            new BigDecimal("0.020000"), null, "ST02", null, null
        );
        MessageRecord openApp = messageMapper.findById(openQuote.getMessageInstanceId());
        TradeQuoteRecord q = tradeMapper.findQuoteByBusinessCaseId(openApp.getBusinessCaseId());
        assertThat(tradeDayEndExpiryService.expireDialogueQuote(q.getQuoteId(), businessDateProvider.currentDate()).getStatus())
            .isEqualTo("SUCCEEDED");
        assertThat(tradeMapper.findQuoteByQuoteId(q.getQuoteId()).getQuoteStatus())
            .isEqualTo("EXPIRED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_3).getCirculationFlag())
            .isEqualTo("可流通");
        MessageRecord timeoutCes012 = messageMapper.findByCorrelationId(openApp.getCorrelationId())
            .stream()
            .filter(m -> "CES.012.002".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(messageMapper.findPayload(timeoutCes012.getId()).getRawXml())
            .contains("<RefCmd>1</RefCmd>");
    }

    @Test
    void yieldRatePositiveCas001DealIdFopAccountsCim025HistoryAndBt03Status() {
        responsePolicyService.setAutoRespond(true);
        responsePolicyService.setAutoAccept("TRADE_QUOTE", true);
        responsePolicyService.setAutoAccept("TRADE_REPO_BUYOUT", true);

        // 1. BT01 ST02 (FOP): YieldRate > 0, CAS.001 含 DealId 且不含 FAcctNo/FAcctNm, CIM.025 含 DlvOrderNo/ET05 且不含 OrgnlMsgId
        InboundResult bt01 = initiationService.initiateDialogueQuote(
            "BT01", null, PACKAGE_1, PARTICIPANT_B, null, null,
            new BigDecimal("0.022000"), null, "ST02", "CS00", "0", null, null
        );
        assertThat(bt01.getStatus()).withFailMessage(bt01.getResultMessage()).isEqualTo("COMPLETED");
        String ces001Xml = messageMapper.findPayload(bt01.getMessageInstanceId()).getRawXml();
        assertThat(ces001Xml).doesNotContain("<YieldRate>-");
        assertThat(ces001Xml).contains("<YieldRate>0.");

        MessageRecord bt01App = messageMapper.findById(bt01.getMessageInstanceId());
        TradeQuoteRecord bt01Quote = tradeMapper.findQuoteByBusinessCaseId(bt01App.getBusinessCaseId());
        List<MessageRecord> bt01Chain = messageMapper.findByCorrelationId(bt01App.getCorrelationId());

        MessageRecord cas001 = bt01Chain.stream()
            .filter(m -> "CAS.001.002".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String cas001Xml = messageMapper.findPayload(cas001.getId()).getRawXml();
        assertThat(cas001Xml).contains("<DealId>" + bt01Quote.getDealId() + "</DealId>");
        assertThat(cas001Xml).doesNotContain("<FAcctNo>");
        assertThat(cas001Xml).doesNotContain("<FAcctNm>");

        MessageRecord cim025 = bt01Chain.stream()
            .filter(m -> "CIM.025.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String cim025Xml = messageMapper.findPayload(cim025.getId()).getRawXml();
        assertThat(cim025Xml).contains("<DlvOrderNo>");
        assertThat(cim025Xml).doesNotContain("<OrgnlMsgId>");
        assertThat(cim025Xml).contains("<EndorTp>ET05</EndorTp>");
        assertThat(cim025Xml).contains(PARTICIPANT_A);
        assertThat(cim025Xml).contains(PARTICIPANT_B);

        // 2. BT03 买断式回购成交后票据流转标志为“待赎回”，CIM.025 历史含 ET13，到期后恢复“可流通”并返还正回购方
        InboundResult bt03 = initiationService.initiateDialogueQuote(
            "BT03", null, PACKAGE_2, PARTICIPANT_B, null, 7,
            new BigDecimal("0.022000"), new BigDecimal("0.021000"), "ST02", "CS00", "0", null, null
        );
        assertThat(bt03.getStatus()).withFailMessage(bt03.getResultMessage()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findPayload(bt03.getMessageInstanceId()).getRawXml())
            .doesNotContain("<YieldRate>-");
        BillRecord bt03Bill = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(bt03Bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        assertThat(bt03Bill.getCirculationFlag()).isEqualTo("待赎回");

        MessageRecord bt03App = messageMapper.findById(bt03.getMessageInstanceId());
        TradeQuoteRecord bt03Quote = tradeMapper.findQuoteByBusinessCaseId(bt03App.getBusinessCaseId());
        MessageRecord bt03Cim025 = messageMapper.findByCorrelationId(bt03App.getCorrelationId())
            .stream()
            .filter(m -> "CIM.025.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(messageMapper.findPayload(bt03Cim025.getId()).getRawXml())
            .contains("<EndorTp>ET13</EndorTp>");

        LocalDate maturityDay = businessDateProvider.currentDate().plusDays(10);
        assertThat(tradeRepoMaturityService.processMatureRepoDeal(bt03Quote.getDealId(), maturityDay, "test").getStatus())
            .isEqualTo("SUCCEEDED");
        BillRecord maturedBt03Bill = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(maturedBt03Bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(maturedBt03Bill.getCirculationFlag()).isEqualTo("可流通");
    }

    @Test
    void anonymousOrderBookUsesMatchedRateAndSynchronizesBothPairedQuotes() {
        // 机构 A 逆回购（资金借出方）挂单 2.00%，机构 B 正回购（资金借入方）挂单 2.50% -> 正回购出价 >= 逆回购要价，按先挂单利率 2.00% 撮合，且双边报价同步流转
        InboundResult crd01 = initiationService.initiateAnonymousQuote(
            PARTICIPANT_A, "CRD01", new BigDecimal("100000.00"), "TM007", 7,
            new BigDecimal("0.020000"), "AC01", "202", "202", "CS00", false, false
        );
        assertThat(crd01.getStatus()).withFailMessage(crd01.getResultMessage()).isEqualTo("COMPLETED");
        TradeAnonymousQuoteRecord q1 = tradeFamilyMapper.findAnonymousQuoteByApplicationMessageId(
            crd01.getMessageInstanceId()
        );

        InboundResult crd02 = initiationService.initiateAnonymousQuote(
            PARTICIPANT_B, "CRD02", new BigDecimal("100000.00"), "TM007", 7,
            new BigDecimal("0.025000"), "AC01", "202", "202", "CS00", false, false
        );
        assertThat(crd02.getStatus()).withFailMessage(crd02.getResultMessage()).isEqualTo("COMPLETED");
        TradeAnonymousQuoteRecord q2 = tradeFamilyMapper.findAnonymousQuoteByApplicationMessageId(
            crd02.getMessageInstanceId()
        );

        TradeAnonymousQuoteRecord matchedQ1 = tradeFamilyMapper.findAnonymousQuoteByQuoteId(q1.getQuoteId());
        TradeAnonymousQuoteRecord matchedQ2 = tradeFamilyMapper.findAnonymousQuoteByQuoteId(q2.getQuoteId());
        assertThat(matchedQ1.getQuoteStatus()).isEqualTo("MATCHED");
        assertThat(matchedQ2.getQuoteStatus()).isEqualTo("MATCHED");
        assertThat(matchedQ1.getDealId()).isEqualTo(matchedQ2.getDealId());
        assertThat(matchedQ2.getTradeRate()).isEqualByComparingTo("0.020000");

        jdbcTemplate.update(
            "UPDATE sim_bill SET current_holder_participant_code = ?, current_holder_channel_code = ? WHERE package_no = ?",
            PARTICIPANT_B, "200000", PACKAGE_1
        );
        InboundResult submitted = initiationService.submitAnonymousBills(matchedQ1.getQuoteId(), null, PACKAGE_1);
        assertThat(submitted.getStatus()).withFailMessage(submitted.getResultMessage()).isEqualTo("COMPLETED");

        // 双方匿名报价均同步更新为 COMPLETED / DS01，成交单与 CES.006 使用撮合利率 2.00%
        assertThat(tradeFamilyMapper.findAnonymousQuoteByQuoteId(q1.getQuoteId()).getQuoteStatus())
            .isEqualTo("COMPLETED");
        assertThat(tradeFamilyMapper.findAnonymousQuoteByQuoteId(q2.getQuoteId()).getQuoteStatus())
            .isEqualTo("COMPLETED");
        TradeDealRecord deal = tradeFamilyMapper.findDealByDealId(matchedQ1.getDealId());
        assertThat(deal.getTradeRate()).isEqualByComparingTo("0.020000");
        assertThat(deal.getDealStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void rediscountRbt02UsesSumAmountExposureAndMaturityReleasesCreditLimit() {
        responsePolicyService.setAutoRespond(false);
        RediscountCreditRecord limit = new RediscountCreditRecord();
        limit.setAuthType("2");
        limit.setAuthAmount(new BigDecimal("100000.00"));
        limit.setIsValid("1");
        rediscountService.sendCreditNotice(PARTICIPANT_A, "100000", Collections.singletonList(limit));

        // 票面 100,000、回购金额 80,000：按官方口径以票面总额 SumAmt=100,000 占用余额
        InboundResult first = rediscountService.submitApplyFromUi(
            "RBT02", "0", null, null, null, PACKAGE_1, PARTICIPANT_B,
            new BigDecimal("80000.00"), 14, new BigDecimal("0.020000"), "ST02"
        );
        assertThat(first.getStatus()).withFailMessage(first.getResultMessage()).isEqualTo("APPLICATION_ACCEPTED");

        // 此时授信余额 100,000 已全额占用，第二笔 100,000 应被拦截
        InboundResult blocked = rediscountService.submitApplyFromUi(
            "RBT02", "0", null, null, null, PACKAGE_2, PARTICIPANT_B,
            new BigDecimal("10000.00"), 14, new BigDecimal("0.020000"), "ST02"
        );
        assertThat(blocked.getStatus()).isEqualTo("REJECTED");

        // 人行同意后，再触发回购到期处理 -> 解除质押并释放授信余额
        MessageRecord appMsg = messageMapper.findById(first.getMessageInstanceId());
        RediscountApplyRecord apply = rediscountMapper.findApplyByBusinessCaseId(appMsg.getBusinessCaseId());
        Map<String, Object> approved = rediscountService.approveByPboc(
            apply.getApplyId(), null, null, null, null, null, null
        );
        String dealId = String.valueOf(approved.get("dealId"));
        LocalDate maturityDay = businessDateProvider.currentDate().plusDays(20);
        assertThat(tradeRepoMaturityService.processMatureRepoDeal(dealId, maturityDay, "test").getStatus())
            .isEqualTo("SUCCEEDED");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_1).getCirculationFlag()).isEqualTo("可流通");

        // 到期后授信余额已释放，第二笔 100,000 申请可通过
        InboundResult afterRelease = rediscountService.submitApplyFromUi(
            "RBT02", "0", null, null, null, PACKAGE_2, PARTICIPANT_B,
            new BigDecimal("80000.00"), 14, new BigDecimal("0.020000"), "ST02"
        );
        assertThat(afterRelease.getStatus())
            .withFailMessage(afterRelease.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
    }
}
