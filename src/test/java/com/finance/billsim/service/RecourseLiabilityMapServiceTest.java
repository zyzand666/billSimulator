package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillPartyRoleRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import com.finance.billsim.persistence.mapper.RecourseHistoryMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 追索权连带责任地图聚合服务单元测试。
 *
 * <p><b>职责契约：</b>验证双工作模式判定、保证人优先连带、已清偿/追索中叠态、OP01 有限追索与
 * 《票据法》第 69 条三类回头票受限规则的准确输出。
 * <p><b>结构说明：</b>通过 Mockito 隔离持久化层，直接串联真实的 {@link RecourseResponsibilityService}
 * 与 {@link BackEndorsementDetectionService}，确保与核心追索规则 100% 对齐。
 * <p><b>关键不变量：</b>无合法被追索人时不得抛出未捕获异常，必须返回清晰受限盾牌与文案。
 */
class RecourseLiabilityMapServiceTest {

    private BusinessMapper businessMapper;
    private GraphTraceMapper graphTraceMapper;
    private RecourseHistoryMapper historyMapper;
    private BusinessDateProvider businessDateProvider;
    private RecourseLiabilityMapService service;

    @BeforeEach
    void setUp() {
        businessMapper = mock(BusinessMapper.class);
        graphTraceMapper = mock(GraphTraceMapper.class);
        historyMapper = mock(RecourseHistoryMapper.class);
        businessDateProvider = mock(BusinessDateProvider.class);

        when(businessDateProvider.currentDate()).thenReturn(LocalDate.of(2026, 11, 30));
        when(graphTraceMapper.findEnterpriseDisplayIndex()).thenReturn(defaultEnterpriseDirectory());
        when(graphTraceMapper.findBranchDisplayIndex()).thenReturn(defaultBranchDirectory());
        when(graphTraceMapper.findGuaranteesByPackageNo(anyString())).thenReturn(Collections.<GuaranteeRecord>emptyList());
        when(graphTraceMapper.findPledgesByPackageNo(anyString())).thenReturn(Collections.<PledgeRecord>emptyList());
        when(graphTraceMapper.findEndorsementsByPackageNo(anyString())).thenReturn(Collections.<EndorsementRecord>emptyList());
        when(graphTraceMapper.findDiscountsByPackageNo(anyString())).thenReturn(Collections.emptyList());
        when(graphTraceMapper.findPaymentsByPackageNo(anyString())).thenReturn(Collections.<PaymentRecord>emptyList());
        when(graphTraceMapper.findRecoursesByPackageNo(anyString())).thenReturn(Collections.<RecourseRecord>emptyList());
        when(graphTraceMapper.findTradeDealsWithBillByPackageNo(anyString())).thenReturn(Collections.<Map<String, Object>>emptyList());
        when(graphTraceMapper.findRediscountAppliesWithBillByPackageNo(anyString())).thenReturn(Collections.<Map<String, Object>>emptyList());
        when(historyMapper.findActiveGuarantees(anyLong())).thenReturn(Collections.<GuaranteeRecord>emptyList());
        when(historyMapper.findActivePledge(anyLong())).thenReturn(null);
        when(historyMapper.findAcceptedEndorsements(anyLong())).thenReturn(Collections.<EndorsementRecord>emptyList());
        when(historyMapper.findBillPartyRoles(anyLong())).thenReturn(Collections.<BillPartyRoleRecord>emptyList());
        when(historyMapper.findLatestDiscountForBill(anyLong())).thenReturn(null);
        when(historyMapper.findRecoursesForApplicant(anyLong(), anyString())).thenReturn(Collections.<RecourseRecord>emptyList());

        SimulatorProperties properties = new SimulatorProperties();
        RecourseResponsibilityService responsibilityService =
            new RecourseResponsibilityService(historyMapper, properties, null, businessMapper, graphTraceMapper);
        BackEndorsementDetectionService backEndorsementService =
            new BackEndorsementDetectionService(businessMapper, graphTraceMapper);

        service = new RecourseLiabilityMapService(
            businessMapper,
            graphTraceMapper,
            responsibilityService,
            backEndorsementService,
            businessDateProvider
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void refusedBillShouldEnterEligibleRecourseModeWithGuarantorAndSettledOverlay() {
        BillRecord bill = baseBill(265L, "已到期", "托收在途", "OP00");
        bill.setCurrentHolderChannelCode("100000");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("ENT_HOLD");
        bill.setCurrentHolderName("持票贸易有限公司");

        when(businessMapper.findBillDetailById(265L)).thenReturn(bill);
        when(businessMapper.findBillDetailsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(bill));

        GuaranteeRecord guarantee = new GuaranteeRecord();
        guarantee.setId(11L);
        guarantee.setBillId(265L);
        guarantee.setBusinessCaseId(692L);
        guarantee.setApplicationMessageInstanceId(7030L);
        guarantee.setApplicationStatus("ACTIVE");
        guarantee.setGuarantorChannelCode("200000");
        guarantee.setGuarantorParticipantCode("200000001");
        guarantee.setGuarantorParticipantIdentifier("200000001");
        guarantee.setGuaranteedPartyChannelCode("109992");
        guarantee.setGuaranteedPartyParticipantCode("109992001");
        guarantee.setGuaranteedPartyParticipantIdentifier("ENT_ACCEPTOR");
        when(graphTraceMapper.findGuaranteesByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(guarantee));
        when(historyMapper.findActiveGuarantees(265L))
            .thenReturn(Collections.singletonList(guarantee));

        PaymentRecord refused = new PaymentRecord();
        refused.setId(50L);
        refused.setBillId(265L);
        refused.setPaymentStatus("REJECTED");
        when(graphTraceMapper.findPaymentsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(refused));

        RecourseRecord settled = new RecourseRecord();
        settled.setId(32L);
        settled.setBillId(265L);
        settled.setBusinessCaseId(715L);
        settled.setApplicationMessageInstanceId(7262L);
        settled.setRecourseType("BC14");
        settled.setRecourseAmount(new BigDecimal("100.00"));
        settled.setRecourseStatus("SETTLED");
        settled.setRecourserChannelCode("100000");
        settled.setRecourserParticipantCode("100000001");
        settled.setRecourserIdentifier("ENT_HOLD");
        settled.setRecourseeChannelCode("109992");
        settled.setRecourseeParticipantCode("109992001");
        settled.setRecourseeIdentifier("ENT_DRAWER");
        when(graphTraceMapper.findRecoursesByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(settled));

        Map<String, Object> result = service.buildForBill(265L);
        assertThat(result).isNotNull();

        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("mode")).isEqualTo("ELIGIBLE_RECOURSE");
        assertThat(summary.get("canInitiateNow")).isEqualTo(true);
        assertThat(summary.get("recommendedCategory")).isEqualTo("BC14");
        assertThat(summary.get("settledCount")).isEqualTo(1);

        List<Map<String, Object>> shields = (List<Map<String, Object>>) result.get("shields");
        assertThat(shields).isNotEmpty();
        // 保证人连带优先位列 #1 绿盾
        assertThat(shields.get(0).get("roleCode")).isEqualTo("GUARANTOR");
        assertThat(shields.get(0).get("status")).isEqualTo("ELIGIBLE");
        assertThat(shields.get(0).get("priority")).isEqualTo(1);

        Map<String, Object> drawerShield = findShieldByIdentifier(shields, "ENT_DRAWER");
        assertThat(drawerShield).isNotNull();
        assertThat(drawerShield.get("status")).isEqualTo("SETTLED");
        assertThat(drawerShield.get("recourseId")).isEqualTo(32L);

        List<Map<String, Object>> history = (List<Map<String, Object>>) result.get("recourseHistory");
        assertThat(history).hasSize(1);
        assertThat(history.get(0).get("applicationMessageInstanceId")).isEqualTo(7262L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void circulableUnmaturedBillShouldEnterPreviewSimulationMode() {
        BillRecord bill = baseBill(250L, "已收票", "可流通", "OP00");
        bill.setCurrentHolderChannelCode("100000");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("ENT_PAYEE");
        when(businessMapper.findBillDetailById(250L)).thenReturn(bill);
        when(businessMapper.findBillDetailsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(bill));

        Map<String, Object> result = service.buildForBill(250L);
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("mode")).isEqualTo("PREVIEW_SIMULATION");
        assertThat(summary.get("canInitiateNow")).isEqualTo(false);
        assertThat((Integer) summary.get("eligibleCount")).isGreaterThanOrEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void limitedRecourseOp01ShouldRestrictDrawerAndEndorsers() {
        BillRecord bill = baseBill(270L, "已到期", "托收在途", "OP01");
        bill.setCurrentHolderChannelCode("100000");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("ENT_HOLD");
        when(businessMapper.findBillDetailById(270L)).thenReturn(bill);
        when(businessMapper.findBillDetailsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(bill));

        EndorsementRecord end = endorsement(1L, 270L, "100000001", "ENT_PAYEE", "100000001", "ENT_HOLD");
        when(graphTraceMapper.findEndorsementsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(end));
        when(historyMapper.findAcceptedEndorsements(270L))
            .thenReturn(Collections.singletonList(end));

        Map<String, Object> result = service.buildForBill(270L);
        List<Map<String, Object>> shields = (List<Map<String, Object>>) result.get("shields");

        Map<String, Object> acceptorShield = findShieldByIdentifier(shields, "ENT_ACCEPTOR");
        Map<String, Object> drawerShield = findShieldByIdentifier(shields, "ENT_DRAWER");
        Map<String, Object> endorserShield = findShieldByIdentifier(shields, "ENT_PAYEE");

        assertThat(acceptorShield).isNotNull();
        assertThat(acceptorShield.get("status")).isEqualTo("ELIGIBLE");
        assertThat(drawerShield).isNotNull();
        assertThat(drawerShield.get("status")).isEqualTo("RESTRICTED");
        assertThat(String.valueOf(drawerShield.get("reason"))).contains("OP01");
        assertThat(endorserShield).isNotNull();
        assertThat(endorserShield.get("status")).isEqualTo("RESTRICTED");
        assertThat(String.valueOf(endorserShield.get("reason"))).contains("OP01");
    }

    @Test
    @SuppressWarnings("unchecked")
    void drawerReturnBackEndorsementShouldRestrictPriorEndorsersPerArticle69() {
        BillRecord bill = baseBill(255L, "已收票", "可流通", "OP00");
        // 出票人 ENT_DRAWER 回头持票
        bill.setCurrentHolderChannelCode("109992");
        bill.setCurrentHolderParticipantCode("109992001");
        bill.setCurrentHolderParticipantIdentifier("ENT_DRAWER");
        when(businessMapper.findBillDetailById(255L)).thenReturn(bill);
        when(businessMapper.findBillDetailsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(bill));

        // 首手收款人 ENT_PAYEE 背书回出票人 ENT_DRAWER
        EndorsementRecord e1 = endorsement(1L, 255L, "100000001", "ENT_PAYEE", "109992001", "ENT_DRAWER");
        when(graphTraceMapper.findEndorsementsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(e1));
        when(historyMapper.findAcceptedEndorsements(255L))
            .thenReturn(Collections.singletonList(e1));

        Map<String, Object> result = service.buildForBill(255L);
        Map<String, Object> back = (Map<String, Object>) result.get("backEndorsement");
        assertThat(back.get("backEndorsed")).isEqualTo(true);
        assertThat(back.get("currentlyBackEndorsed")).isEqualTo(true);
        assertThat(back.get("primaryType")).isEqualTo("DRAWER_RETURN");

        List<Map<String, Object>> shields = (List<Map<String, Object>>) result.get("shields");
        Map<String, Object> payeeShield = findShieldByIdentifier(shields, "ENT_PAYEE");
        assertThat(payeeShield).isNotNull();
        assertThat(payeeShield.get("status")).isEqualTo("RESTRICTED");
        assertThat(String.valueOf(payeeShield.get("reason"))).contains("第69条");
    }

    @Test
    @SuppressWarnings("unchecked")
    void priorEndorserReturnShouldRestrictLoopSubsequentPartiesOnly() {
        BillRecord bill = baseBill(264L, "已到期", "托收在途", "OP00");
        // 首手收款人 ENT_PAYEE -> ENT_MID -> ENT_PAYEE（前手回头）
        bill.setCurrentHolderChannelCode("100000");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("ENT_PAYEE");
        when(businessMapper.findBillDetailById(264L)).thenReturn(bill);
        when(businessMapper.findBillDetailsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(bill));

        EndorsementRecord e1 = endorsement(1L, 264L, "100000001", "ENT_PAYEE", "100000001", "ENT_MID");
        EndorsementRecord e2 = endorsement(2L, 264L, "100000001", "ENT_MID", "100000001", "ENT_PAYEE");
        when(graphTraceMapper.findEndorsementsByPackageNo(bill.getPackageNo()))
            .thenReturn(Arrays.asList(e1, e2));
        when(historyMapper.findAcceptedEndorsements(264L))
            .thenReturn(Arrays.asList(e2, e1));

        Map<String, Object> result = service.buildForBill(264L);
        List<Map<String, Object>> shields = (List<Map<String, Object>>) result.get("shields");

        Map<String, Object> midShield = findShieldByIdentifier(shields, "ENT_MID");
        Map<String, Object> drawerShield = findShieldByIdentifier(shields, "ENT_DRAWER");
        assertThat(midShield).isNotNull();
        assertThat(midShield.get("status")).isEqualTo("RESTRICTED");
        assertThat(String.valueOf(midShield.get("reason"))).contains("回头闭环内后手不可追索");
        assertThat(drawerShield).isNotNull();
        assertThat(drawerShield.get("status")).isEqualTo("ELIGIBLE");
    }

    @Test
    @SuppressWarnings("unchecked")
    void frozenBillShouldEnterBlockedRiskMode() {
        BillRecord bill = baseBill(280L, "已到期", "托收在途", "OP00");
        bill.setFrozenFlag(1);
        bill.setRiskStatus("RS03");
        bill.setCurrentHolderChannelCode("100000");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("ENT_PAYEE");
        when(businessMapper.findBillDetailById(280L)).thenReturn(bill);
        when(businessMapper.findBillDetailsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(bill));

        Map<String, Object> result = service.buildForBill(280L);
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("mode")).isEqualTo("BLOCKED_RISK");
        assertThat(summary.get("canInitiateNow")).isEqualTo(false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void splitBillShouldInheritParentEndorsementChainAndSameChannelBankGuarantor() {
        BillRecord root = baseBill(254L, "已收票", "可流通", "OP00");
        root.setRangeStartNo(1L);
        root.setRangeEndNo(100000L);
        BillRecord child = baseBill(265L, "已到期", "托收在途", "OP00");
        child.setParentBillId(254L);
        child.setSplitBusinessCaseId(500L);
        child.setCurrentHolderChannelCode("109992");
        child.setCurrentHolderParticipantCode("109992001");
        child.setCurrentHolderParticipantIdentifier("ENT_HOLD");

        when(businessMapper.findBillDetailById(265L)).thenReturn(child);
        when(businessMapper.findBillDetailsByPackageNo(child.getPackageNo()))
            .thenReturn(Arrays.asList(root, child));
        when(businessMapper.findBillsByPackageNo(child.getPackageNo()))
            .thenReturn(Arrays.asList(root, child));

        // 同渠道 109992001 的银行保证人挂在父包 #254，拆票前已生效
        GuaranteeRecord parentGuarantee = new GuaranteeRecord();
        parentGuarantee.setId(9L);
        parentGuarantee.setBillId(254L);
        parentGuarantee.setBusinessCaseId(400L);
        parentGuarantee.setApplicationStatus("ACTIVE");
        parentGuarantee.setGuarantorChannelCode("109992");
        parentGuarantee.setGuarantorParticipantCode("109992001");
        parentGuarantee.setGuarantorParticipantIdentifier("109992001");
        parentGuarantee.setGuaranteedPartyChannelCode("109992");
        parentGuarantee.setGuaranteedPartyParticipantCode("109992001");
        parentGuarantee.setGuaranteedPartyParticipantIdentifier("ENT_DRAWER");
        when(graphTraceMapper.findGuaranteesByPackageNo(child.getPackageNo()))
            .thenReturn(Collections.singletonList(parentGuarantee));

        // 父包上发生背书 ENT_PAYEE -> ENT_MID，子票上发生背书 ENT_MID -> ENT_HOLD
        EndorsementRecord parentEndorse = endorsement(10L, 254L, "100000001", "ENT_PAYEE", "100000001", "ENT_MID");
        parentEndorse.setBusinessCaseId(450L);
        EndorsementRecord childEndorse = endorsement(11L, 265L, "100000001", "ENT_MID", "109992001", "ENT_HOLD");
        childEndorse.setBusinessCaseId(520L);
        when(graphTraceMapper.findEndorsementsByPackageNo(child.getPackageNo()))
            .thenReturn(Arrays.asList(parentEndorse, childEndorse));

        Map<String, Object> result = service.buildForBill(265L);
        List<Map<String, Object>> shields = (List<Map<String, Object>>) result.get("shields");

        // 同渠道银行保证人不再误判为持票企业自身，父包与子票两手背书人全部纳入绿盾
        Map<String, Object> guarantorShield = findShieldByIdentifier(shields, "109992001");
        Map<String, Object> midShield = findShieldByIdentifier(shields, "ENT_MID");
        Map<String, Object> payeeShield = findShieldByIdentifier(shields, "ENT_PAYEE");
        assertThat(guarantorShield).isNotNull();
        assertThat(guarantorShield.get("status")).isEqualTo("ELIGIBLE");
        assertThat(midShield).isNotNull();
        assertThat(midShield.get("status")).isEqualTo("ELIGIBLE");
        assertThat(payeeShield).isNotNull();
        assertThat(payeeShield.get("status")).isEqualTo("ELIGIBLE");
    }

    @Test
    @SuppressWarnings("unchecked")
    void discountBankHolderShouldRecourseDirectDiscountApplicantAndPreDiscountEndorsers() {
        BillRecord bill = baseBill(257L, "已到期", "托收在途", "OP00");
        bill.setCurrentHolderChannelCode("200000");
        bill.setCurrentHolderParticipantCode("200000001");
        bill.setCurrentHolderParticipantIdentifier("200000001");
        when(businessMapper.findBillDetailById(257L)).thenReturn(bill);
        when(businessMapper.findBillDetailsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(bill));

        DiscountRecord discount = new DiscountRecord();
        discount.setId(31L);
        discount.setBillId(257L);
        discount.setBusinessStatus("ACTIVE");
        discount.setApplicantChannelCode("100000");
        discount.setApplicantParticipantCode("100000001");
        discount.setApplicantParticipantIdentifier("ENT_MID");
        discount.setInvestorChannelCode("200000");
        discount.setInvestorParticipantCode("200000001");
        discount.setInvestorParticipantIdentifier("200000001");
        when(historyMapper.findLatestDiscountForBill(257L)).thenReturn(discount);
        when(graphTraceMapper.findDiscountsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(discount));

        EndorsementRecord prior = endorsement(1L, 257L, "100000001", "ENT_PAYEE", "100000001", "ENT_MID");
        when(historyMapper.findAcceptedEndorsements(257L)).thenReturn(Collections.singletonList(prior));
        when(graphTraceMapper.findEndorsementsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(prior));

        Map<String, Object> result = service.buildForBill(257L);
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("recourseStage")).isEqualTo("POST_DISCOUNT_INSTITUTION");

        List<Map<String, Object>> shields = (List<Map<String, Object>>) result.get("shields");
        Map<String, Object> applicantShield = findShieldByIdentifier(shields, "ENT_MID");
        Map<String, Object> endorserShield = findShieldByIdentifier(shields, "ENT_PAYEE");
        assertThat(applicantShield).isNotNull();
        assertThat(applicantShield.get("status")).isEqualTo("ELIGIBLE");
        assertThat(applicantShield.get("roleCode")).isEqualTo("DISCOUNT_APPLICANT");
        assertThat(applicantShield.get("priority")).isEqualTo(1);
        assertThat(endorserShield).isNotNull();
        assertThat(endorserShield.get("status")).isEqualTo("ELIGIBLE");
    }

    @Test
    @SuppressWarnings("unchecked")
    void postDiscountNonInvestorHolderShouldMarkOnlineRecoveryAndRestrictInterbankTradeSeller() {
        BillRecord bill = baseBill(290L, "已到期", "托收在途", "OP00");
        bill.setCurrentHolderChannelCode("300000");
        bill.setCurrentHolderParticipantCode("300000001");
        bill.setCurrentHolderParticipantIdentifier("300000001");
        when(businessMapper.findBillDetailById(290L)).thenReturn(bill);
        when(businessMapper.findBillDetailsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(bill));

        DiscountRecord discount = new DiscountRecord();
        discount.setId(41L);
        discount.setBillId(290L);
        discount.setBusinessStatus("ACTIVE");
        discount.setApplicantChannelCode("100000");
        discount.setApplicantParticipantCode("100000001");
        discount.setApplicantParticipantIdentifier("ENT_PAYEE");
        discount.setInvestorChannelCode("200000");
        discount.setInvestorParticipantCode("200000001");
        discount.setInvestorParticipantIdentifier("200000001");
        when(historyMapper.findLatestDiscountForBill(290L)).thenReturn(discount);
        when(graphTraceMapper.findDiscountsByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(discount));

        Map<String, Object> tradeDeal = new HashMap<String, Object>();
        tradeDeal.put("business_type", "BT01");
        tradeDeal.put("deal_status", "COMPLETED");
        tradeDeal.put("subrange", "000000080001,000000090000");
        tradeDeal.put("seller_branch", "400000001");
        tradeDeal.put("buyer_branch", "300000001");
        when(graphTraceMapper.findTradeDealsWithBillByPackageNo(bill.getPackageNo()))
            .thenReturn(Collections.singletonList(tradeDeal));

        Map<String, Object> result = service.buildForBill(290L);
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("recourseStage")).isEqualTo("POST_DISCOUNT_ONLINE");

        List<Map<String, Object>> shields = (List<Map<String, Object>>) result.get("shields");
        Map<String, Object> investorShield = findShieldByIdentifier(shields, "200000001");
        Map<String, Object> tradeSellerShield = findShieldByIdentifier(shields, "400000001");
        assertThat(investorShield).isNotNull();
        assertThat(investorShield.get("status")).isEqualTo("ELIGIBLE");
        assertThat(investorShield.get("autoClear")).isEqualTo(true);
        assertThat(tradeSellerShield).isNotNull();
        assertThat(tradeSellerShield.get("status")).isEqualTo("RESTRICTED");
        assertThat(String.valueOf(tradeSellerShield.get("reason"))).contains("同业转贴现");
    }

    @Test
    @SuppressWarnings("unchecked")
    public void splitChildShouldNotInheritParentPostSplitDiscountPledgeOrRecourse() {
        BillRecord parent = baseBill(311L, "已结清", "已结束", "OP00");
        parent.setRangeStartNo(40001L);
        parent.setRangeEndNo(100000L);

        BillRecord child = baseBill(312L, "已收票", "可流通", "OP00");
        child.setParentBillId(311L);
        child.setSplitBusinessCaseId(557L);
        child.setRangeStartNo(1L);
        child.setRangeEndNo(40000L);
        child.setCurrentHolderChannelCode("100000");
        child.setCurrentHolderParticipantCode("100000001");
        child.setCurrentHolderParticipantIdentifier("ENT_HOLD");
        child.setCurrentHolderName("持票贸易有限公司");

        EndorsementRecord splitEndorse = endorsement(
            41L, 312L, "100000001", "ENT_PAYEE", "100000001", "ENT_HOLD"
        );
        splitEndorse.setBusinessCaseId(557L);

        PledgeRecord postSplitParentPledge = new PledgeRecord();
        postSplitParentPledge.setId(71L);
        postSplitParentPledge.setBillId(311L);
        postSplitParentPledge.setBusinessCaseId(558L);
        postSplitParentPledge.setApplicationStatus("RELEASED");
        postSplitParentPledge.setPledgorParticipantCode("100000001");
        postSplitParentPledge.setPledgorParticipantIdentifier("ENT_PAYEE");
        postSplitParentPledge.setPledgeeParticipantCode("109992001");
        postSplitParentPledge.setPledgeeParticipantIdentifier("ENT_MID");

        DiscountRecord postSplitParentDiscount = new DiscountRecord();
        postSplitParentDiscount.setId(81L);
        postSplitParentDiscount.setBillId(311L);
        postSplitParentDiscount.setBusinessCaseId(560L);
        postSplitParentDiscount.setBusinessStatus("ACTIVE");
        postSplitParentDiscount.setApplicantParticipantCode("100000001");
        postSplitParentDiscount.setApplicantParticipantIdentifier("ENT_PAYEE");
        postSplitParentDiscount.setInvestorChannelCode("200000");
        postSplitParentDiscount.setInvestorParticipantCode("200000001");
        postSplitParentDiscount.setInvestorParticipantIdentifier("200000001");

        RecourseRecord postSplitParentRecourse = new RecourseRecord();
        postSplitParentRecourse.setId(91L);
        postSplitParentRecourse.setBillId(311L);
        postSplitParentRecourse.setBusinessCaseId(562L);
        postSplitParentRecourse.setSubrange("000000040001,000000100000");
        postSplitParentRecourse.setRecourseStatus("CANCELED");
        postSplitParentRecourse.setRecourseType("BC15");

        when(businessMapper.findBillDetailById(312L)).thenReturn(child);
        when(businessMapper.findBillsByPackageNo(child.getPackageNo()))
            .thenReturn(Arrays.asList(parent, child));
        when(graphTraceMapper.findEndorsementsByPackageNo(child.getPackageNo()))
            .thenReturn(Collections.singletonList(splitEndorse));
        when(graphTraceMapper.findPledgesByPackageNo(child.getPackageNo()))
            .thenReturn(Collections.singletonList(postSplitParentPledge));
        when(graphTraceMapper.findDiscountsByPackageNo(child.getPackageNo()))
            .thenReturn(Collections.singletonList(postSplitParentDiscount));
        when(graphTraceMapper.findRecoursesByPackageNo(child.getPackageNo()))
            .thenReturn(Collections.singletonList(postSplitParentRecourse));

        Map<String, Object> result = service.buildForBill(312L);
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("recourseStage")).isEqualTo("PRE_DISCOUNT");

        List<Map<String, Object>> shields = (List<Map<String, Object>>) result.get("shields");
        assertThat(findShieldByIdentifier(shields, "200000001")).isNull();
        assertThat(findShieldByIdentifier(shields, "ENT_MID")).isNull();
        assertThat(findShieldByIdentifier(shields, "ENT_PAYEE")).isNotNull();
        assertThat(findShieldByIdentifier(shields, "ENT_PAYEE").get("roleCode")).isEqualTo("ENDORSER");
        assertThat((List<?>) result.get("recourseHistory")).isEmpty();
    }

    private BillRecord baseBill(Long id, String billStatus, String circulationFlag, String recourseScope) {
        BillRecord bill = new BillRecord();
        bill.setId(id);
        bill.setPackageNo("631329009992120261130000008010");
        bill.setRangeStartNo(80001L);
        bill.setRangeEndNo(90000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC02");
        bill.setFaceAmount(new BigDecimal("100.00"));
        bill.setBillStatus(billStatus);
        bill.setCirculationFlag(circulationFlag);
        bill.setRecourseScope(recourseScope);
        bill.setRiskStatus("RS00");
        bill.setDueDate(LocalDate.of(2027, 5, 30));
        bill.setDrawerChannelCode("109992");
        bill.setDrawerParticipantCode("109992001");
        bill.setDrawerParticipantIdentifier("ENT_DRAWER");
        bill.setDrawerName("盛海精密制造有限公司");
        bill.setAcceptorChannelCode("109992");
        bill.setAcceptorParticipantCode("109992001");
        bill.setAcceptorParticipantIdentifier("ENT_ACCEPTOR");
        bill.setAcceptorName("盛海承兑实业有限公司");
        bill.setPayeeChannelCode("100000");
        bill.setPayeeParticipantCode("100000001");
        bill.setPayeeParticipantIdentifier("ENT_PAYEE");
        bill.setPayeeName("盛海贸易发展有限公司");
        return bill;
    }

    private EndorsementRecord endorsement(
        Long id,
        Long billId,
        String fromP,
        String fromId,
        String toP,
        String toId
    ) {
        EndorsementRecord record = new EndorsementRecord();
        record.setId(id);
        record.setBillId(billId);
        record.setApplicationStatus("ACCEPTED");
        record.setEndorserParticipantCode(fromP);
        record.setEndorserParticipantIdentifier(fromId);
        record.setEndorseeParticipantCode(toP);
        record.setEndorseeParticipantIdentifier(toId);
        record.setEndorsementAmount(new BigDecimal("100.00"));
        return record;
    }

    private Map<String, Object> findShieldByIdentifier(List<Map<String, Object>> shields, String identifier) {
        for (Map<String, Object> shield : shields) {
            if (identifier.equals(shield.get("identifier"))) {
                return shield;
            }
        }
        return null;
    }

    private List<Map<String, Object>> defaultEnterpriseDirectory() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        list.add(entRow("ENT_DRAWER", "盛海精密制造有限公司", "109992"));
        list.add(entRow("ENT_ACCEPTOR", "盛海承兑实业有限公司", "109992"));
        list.add(entRow("ENT_PAYEE", "盛海贸易发展有限公司", "100000"));
        list.add(entRow("ENT_MID", "中转贸易有限公司", "100000"));
        list.add(entRow("ENT_HOLD", "持票贸易有限公司", "100000"));
        return list;
    }

    private Map<String, Object> entRow(String sub, String name, String channel) {
        Map<String, Object> row = new HashMap<String, Object>();
        row.put("subject_identifier", sub);
        row.put("customer_name", name);
        row.put("business_channel_code", channel);
        return row;
    }

    private List<Map<String, Object>> defaultBranchDirectory() {
        Map<String, Object> row = new HashMap<String, Object>();
        row.put("participant_code", "200000001");
        row.put("short_name_zh", "盛海商行总行");
        row.put("full_name_zh", "盛海商业银行总行");
        row.put("business_channel_code", "200000");
        return Collections.singletonList(row);
    }
}
