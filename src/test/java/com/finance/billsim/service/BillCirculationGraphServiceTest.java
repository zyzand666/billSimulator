package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BillCirculationGraphServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void buildsLinearSubBillChainWithAncestorLineageGuaranteeAttachmentAndVoidedSeparation() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        GraphTraceMapper graphTraceMapper = mock(GraphTraceMapper.class);
        String pkg = "631329009992120261130000008010";

        BillRecord root254 = bill(
            254L, null, null, pkg, 90001L, 100000L, new BigDecimal("100.00"),
            "已收票", "可流通", "ENT_PAYEE", "盛海贸易发展有限公司", "109992",
            LocalDateTime.of(2026, 11, 29, 23, 51, 22)
        );
        BillRecord pledge262 = bill(
            262L, 254L, 709L, pkg, 60001L, 70000L, new BigDecimal("100.00"),
            "已收票", "已质押", "ENT_PAYEE", "盛海贸易发展有限公司", "109992",
            LocalDateTime.of(2026, 11, 30, 0, 2, 35)
        );
        BillRecord release263 = bill(
            263L, 262L, 710L, pkg, 55001L, 60000L, new BigDecimal("50.00"),
            "已收票", "可流通", "ENT_PAYEE", "盛海贸易发展有限公司", "109992",
            LocalDateTime.of(2026, 11, 30, 0, 2, 37)
        );
        BillRecord target266 = bill(
            266L, 263L, 717L, pkg, 50001L, 55000L, new BigDecimal("50.00"),
            "已收票", "可流通", "ENT_PAYEE", "盛海贸易发展有限公司", "109992",
            LocalDateTime.of(2026, 11, 30, 0, 26, 37)
        );
        BillRecord trade255 = bill(
            255L, 254L, 694L, pkg, 1L, 20000L, new BigDecimal("200.00"),
            "已收票", "可流通", "109982001", "新衡商业银行总行营业部", "109982",
            LocalDateTime.of(2026, 11, 29, 23, 52, 6)
        );

        when(businessMapper.findBillDetailById(266L)).thenReturn(target266);
        when(businessMapper.findBillDetailsByPackageNo(pkg)).thenReturn(
            Arrays.asList(trade255, target266, release263, pledge262, root254)
        );
        when(businessMapper.findSplitBusinessCasesByPackageNo(pkg)).thenReturn(
            Arrays.asList(
                bc(694L, "ENDORSEMENT", "COMPLETED"),
                bc(709L, "PLEDGE", "COMPLETED"),
                bc(710L, "PLEDGE_RELEASE", "COMPLETED"),
                bc(717L, "ENDORSEMENT", "CANCELED")
            )
        );
        when(businessMapper.findBillLifecycleEventsByPackageNo(pkg)).thenReturn(
            Arrays.asList(
                ev(688L, 1001L, "ISSUE_REGISTERED", LocalDateTime.of(2026, 11, 29, 23, 51, 22)),
                ev(691L, 1002L, "ACCEPTANCE_ACCEPTED", LocalDateTime.of(2026, 11, 29, 23, 51, 45)),
                ev(693L, 1003L, "COLLECTION_ACCEPTED", LocalDateTime.of(2026, 11, 29, 23, 52, 4)),
                ev(694L, 1004L, "ENDORSEMENT_ACCEPTED", LocalDateTime.of(2026, 11, 29, 23, 52, 14)),
                ev(705L, 1005L, "ENDORSEMENT_ACCEPTED", LocalDateTime.of(2026, 11, 29, 23, 55, 46)),
                ev(709L, 1006L, "PLEDGE_ACCEPTED", LocalDateTime.of(2026, 11, 30, 0, 2, 35)),
                ev(710L, 1007L, "PLEDGE_RELEASE_ACCEPTED", LocalDateTime.of(2026, 11, 30, 0, 2, 37)),
                ev(716L, 1008L, "RECOURSE_CANCELED", LocalDateTime.of(2026, 11, 30, 0, 2, 40)),
                ev(717L, 1009L, "ENDORSEMENT_CANCELED", LocalDateTime.of(2026, 11, 30, 0, 26, 38))
            )
        );

        // 保证增信（挂载在承兑节点，不拉跨屏飞线）
        GuaranteeRecord guar = new GuaranteeRecord();
        guar.setId(26L);
        guar.setBusinessCaseId(692L);
        guar.setApplicationMessageInstanceId(7030L);
        guar.setBillId(254L);
        guar.setPackageNo(pkg);
        guar.setGuaranteeAmount(new BigDecimal("500.00"));
        guar.setGuarantorParticipantCode("109992001");
        guar.setGuarantorChannelCode("109992");
        guar.setGuaranteedPartyParticipantIdentifier("ENT_DRAWER");
        guar.setOriginalBillStatus("已承兑");
        guar.setApplicationStatus("ACTIVE");
        when(graphTraceMapper.findGuaranteesByPackageNo(pkg)).thenReturn(Collections.singletonList(guar));

        // 质押 #262 & 部分解质押 #263
        PledgeRecord pledge = new PledgeRecord();
        pledge.setId(23L);
        pledge.setBusinessCaseId(709L);
        pledge.setApplicationMessageInstanceId(7219L);
        pledge.setBillId(262L);
        pledge.setPackageNo(pkg);
        pledge.setPledgeAmount(new BigDecimal("200.00"));
        pledge.setPledgorParticipantIdentifier("ENT_PAYEE");
        pledge.setPledgorChannelCode("109992");
        pledge.setPledgeeParticipantIdentifier("ENT_DRAWER");
        pledge.setPledgeeChannelCode("109992");
        pledge.setApplicationStatus("ACTIVE");
        when(graphTraceMapper.findPledgesByPackageNo(pkg)).thenReturn(Collections.singletonList(pledge));

        Map<String, Object> pledgeRel = new LinkedHashMap<String, Object>();
        pledgeRel.put("id", 15L);
        pledgeRel.put("business_case_id", 710L);
        pledgeRel.put("application_message_instance_id", 7225L);
        pledgeRel.put("pledge_id", 23L);
        pledgeRel.put("package_no", pkg);
        pledgeRel.put("subrange", "000000050001,000000060000");
        pledgeRel.put("release_amount", new BigDecimal("100.00"));
        pledgeRel.put("release_status", "COMPLETED");
        pledgeRel.put("created_at", LocalDateTime.of(2026, 11, 30, 0, 2, 37));
        when(graphTraceMapper.findPledgeReleasesByPackageNo(pkg)).thenReturn(Collections.singletonList(pledgeRel));

        // 背书：#255 回头背书 + 跨渠道背书；#266 拆票背书后撤回保留
        EndorsementRecord e1 = new EndorsementRecord();
        e1.setId(96L);
        e1.setBusinessCaseId(694L);
        e1.setBillId(255L);
        e1.setEndorsementAmount(new BigDecimal("200.00"));
        e1.setEndorserParticipantIdentifier("ENT_PAYEE");
        e1.setEndorseeParticipantIdentifier("ENT_DRAWER");
        e1.setEndorseeChannelCode("109992");
        e1.setApplicationStatus("ACCEPTED");
        e1.setBehaviorSeq("1");

        EndorsementRecord e2 = new EndorsementRecord();
        e2.setId(99L);
        e2.setBusinessCaseId(705L);
        e2.setBillId(255L);
        e2.setEndorsementAmount(new BigDecimal("200.00"));
        e2.setEndorserParticipantIdentifier("ENT_DRAWER");
        e2.setEndorseeParticipantIdentifier("ENT_QM");
        e2.setEndorseeChannelCode("109991");
        e2.setApplicationStatus("ACCEPTED");
        e2.setBehaviorSeq("2");

        EndorsementRecord eCancelSplit = new EndorsementRecord();
        eCancelSplit.setId(105L);
        eCancelSplit.setBusinessCaseId(717L);
        eCancelSplit.setBillId(266L);
        eCancelSplit.setEndorsementAmount(new BigDecimal("50.00"));
        eCancelSplit.setEndorserParticipantIdentifier("ENT_PAYEE");
        eCancelSplit.setEndorseeParticipantIdentifier("ENT_DRAWER");
        eCancelSplit.setEndorseeChannelCode("109992");
        eCancelSplit.setApplicationStatus("CANCELED");
        when(graphTraceMapper.findEndorsementsByPackageNo(pkg)).thenReturn(
            Arrays.asList(e1, e2, eCancelSplit)
        );

        // #266 再贴现申请退回作废（归入 voidedAttempt，默认隐藏）
        Map<String, Object> rdiscVoid = new LinkedHashMap<String, Object>();
        rdiscVoid.put("apply_pk", 41L);
        rdiscVoid.put("trade_bill_id", 81L);
        rdiscVoid.put("business_case_id", 718L);
        rdiscVoid.put("application_message_instance_id", 7300L);
        rdiscVoid.put("apply_id", "R261202001");
        rdiscVoid.put("business_type", "RBT02");
        rdiscVoid.put("rq_branch", "109992001");
        rdiscVoid.put("cp_branch", "900000001");
        rdiscVoid.put("subrange", "000000050001,000000055000");
        rdiscVoid.put("bill_face_amount", new BigDecimal("50.00"));
        rdiscVoid.put("apply_status", "VOIDED");
        rdiscVoid.put("apply_created_at", LocalDateTime.of(2026, 12, 2, 15, 33, 24));
        when(graphTraceMapper.findRediscountAppliesWithBillByPackageNo(pkg))
            .thenReturn(Collections.singletonList(rdiscVoid));

        // #255 同业转贴现（同渠道直连行启明商行入市卖出，应生成 bridgeNote 消除孤岛）
        Map<String, Object> dealRow = new LinkedHashMap<String, Object>();
        dealRow.put("deal_pk", 6L);
        dealRow.put("trade_bill_id", 4L);
        dealRow.put("business_case_id", 723L);
        dealRow.put("deal_id", "D261202000000203");
        dealRow.put("business_type", "BT01");
        dealRow.put("seller_branch", "109991001");
        dealRow.put("buyer_branch", "109982001");
        dealRow.put("subrange", "000000000001,000000020000");
        dealRow.put("bill_face_amount", new BigDecimal("200.00"));
        dealRow.put("bill_settlement_amount", new BigDecimal("197.80"));
        dealRow.put("trade_rate", new BigDecimal("0.022"));
        dealRow.put("settlement_mode", "ST01");
        dealRow.put("deal_status", "COMPLETED");
        dealRow.put("deal_created_at", LocalDateTime.of(2026, 12, 2, 17, 29, 40));
        when(graphTraceMapper.findTradeDealsWithBillByPackageNo(pkg))
            .thenReturn(Collections.singletonList(dealRow));

        // #254 上已撤销的追索（脏边过滤为 voidedAttempt，不得触发“触发拒付追索”风险徽标）
        RecourseRecord canceledRec = new RecourseRecord();
        canceledRec.setId(33L);
        canceledRec.setBusinessCaseId(716L);
        canceledRec.setBillId(254L);
        canceledRec.setPackageNo(pkg);
        canceledRec.setRecourseAmount(new BigDecimal("100.00"));
        canceledRec.setRecourserIdentifier("ENT_PAYEE");
        canceledRec.setRecourseeIdentifier("ENT_DRAWER");
        canceledRec.setRecourseStatus("CANCELED");
        when(graphTraceMapper.findRecoursesByPackageNo(pkg)).thenReturn(Collections.singletonList(canceledRec));

        when(graphTraceMapper.findDiscountsByPackageNo(pkg)).thenReturn(Collections.emptyList());
        when(graphTraceMapper.findDiscountRedemptionsByPackageNo(pkg)).thenReturn(Collections.emptyList());
        when(graphTraceMapper.findPaymentsByPackageNo(pkg)).thenReturn(Collections.emptyList());

        when(graphTraceMapper.findEnterpriseDisplayIndex()).thenReturn(
            Arrays.asList(
                ent("ENT_DRAWER", "盛海精密制造有限公司", "109992"),
                ent("ENT_ACCEPTOR", "盛海物流股份有限公司", "109992"),
                ent("ENT_PAYEE", "盛海贸易发展有限公司", "109992"),
                ent("ENT_QM", "启明供应链科技有限公司", "109991")
            )
        );
        when(graphTraceMapper.findBranchDisplayIndex()).thenReturn(
            Arrays.asList(
                branch("109992001", "109992", "盛海商业银行总行", "盛海商行总行"),
                branch("109991001", "109991", "启明商业银行总行", "启明商行总行"),
                branch("109982001", "109982", "新衡商业银行总行营业部", "新衡银行总营")
            )
        );
        when(graphTraceMapper.findChannelDisplayIndex()).thenReturn(Collections.emptyList());

        BillCirculationGraphService service = new BillCirculationGraphService(businessMapper, graphTraceMapper);
        Map<String, Object> result = service.buildForBill(266L, null);

        assertThat(result).isNotNull();
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("scope")).isEqualTo("SUB_BILL");
        assertThat(summary.get("selectedBillId")).isEqualTo(266L);
        assertThat(summary.get("subVoidedAttemptCount")).isEqualTo(1);
        assertThat((List<String>) summary.get("riskBadges"))
            .contains("存在回头背书", "含质押锁定")
            .doesNotContain("触发拒付追索");

        // 1. 共享主干 3 步，且保证增信挂在承兑节点下
        List<Map<String, Object>> trunk = (List<Map<String, Object>>) result.get("trunk");
        assertThat(trunk).hasSize(3);
        assertThat(trunk.get(0).get("title")).isEqualTo("出票登记");
        assertThat(trunk.get(1).get("title")).isEqualTo("承兑签收");
        assertThat((List<Map<String, Object>>) trunk.get(1).get("attachments")).hasSize(1);
        assertThat(trunk.get(2).get("title")).isEqualTo("收票签收");

        // 2. 子票 #266 线性链完整回溯四代血缘，并正确区分撤回保留与未成交尝试
        Map<String, Object> subChain = (Map<String, Object>) result.get("subBillChain");
        assertThat((List<Long>) subChain.get("ancestorBillIds")).containsExactly(254L, 262L, 263L, 266L);
        List<Map<String, Object>> steps = (List<Map<String, Object>>) subChain.get("steps");
        // 01出票 -> 02承兑 -> 03收票 -> 04拆包质押(#262) -> 05部分解质押(#263) -> 06背书拆出撤回保留(#266) -> 07再贴现退回(voided) -> 终态
        assertThat(steps).hasSize(8);
        assertThat(steps.get(3).get("category")).isEqualTo("PLEDGE");
        assertThat(steps.get(3).get("phase")).isEqualTo("ANCESTOR");
        assertThat(steps.get(4).get("category")).isEqualTo("PLEDGE_RELEASE");
        assertThat(steps.get(4).get("phase")).isEqualTo("ANCESTOR");
        assertThat(steps.get(5).get("splitRetained")).isEqualTo(true);
        assertThat(steps.get(5).get("voidedAttempt")).isEqualTo(false);
        assertThat(steps.get(5).get("phase")).isEqualTo("CURRENT");
        assertThat(steps.get(6).get("voidedAttempt")).isEqualTo(true);
        assertThat(steps.get(7).get("isTerminal")).isEqualTo(true);

        // 3. 全包分流树包含嵌套拆包分支（#262 -> #263 -> #266）与 #255 入市过渡提示
        Map<String, Object> pkgTree = (Map<String, Object>) result.get("packageTree");
        List<Map<String, Object>> branches = (List<Map<String, Object>>) pkgTree.get("branches");
        assertThat(branches).hasSize(3); // #255, 嵌套分支 #262, 原包剩余 #254
        Map<String, Object> b255 = branches.get(0);
        List<Map<String, Object>> b255Steps = (List<Map<String, Object>>) b255.get("steps");
        assertThat(b255Steps.get(0).get("semanticBadge")).isEqualTo("↺ 回头背书(出票人)");
        assertThat(b255Steps.get(2).get("bridgeNote")).isEqualTo("经启明商行总行(109991)入市");

        Map<String, Object> grp262 = branches.get(1);
        assertThat(grp262.get("isGroup")).isEqualTo(true);
        assertThat(grp262.get("containsTarget")).isEqualTo(true);
        List<Map<String, Object>> grp262Children = (List<Map<String, Object>>) grp262.get("children");
        assertThat(grp262Children).hasSize(2);
        assertThat(grp262Children.get(0).get("isGroup")).isEqualTo(true); // #263 再次拆出 #266

        // 4. 按成交单号反查直接聚焦 #255
        TradeDealRecord deal = new TradeDealRecord();
        deal.setDealId("D261202000000203");
        deal.setTradeObjectType("TRADE_CLICK");
        deal.setTradeObjectId(6L);
        TradeBillRecord tb = new TradeBillRecord();
        tb.setPackageNo(pkg);
        tb.setSubrange("000000000001,000000020000");
        when(graphTraceMapper.findTradeDealByDealId("D261202000000203")).thenReturn(deal);
        when(graphTraceMapper.findTradeBillsByObject("TRADE_CLICK", 6L)).thenReturn(Collections.singletonList(tb));

        Map<String, Object> dealGraph = service.buildForTradeDeal("D261202000000203");
        Map<String, Object> dealSummary = (Map<String, Object>) dealGraph.get("summary");
        assertThat(dealSummary.get("selectedBillId")).isEqualTo(255L);
        assertThat(dealSummary.get("focusDealId")).isEqualTo("D261202000000203");
    }

    private static BillRecord bill(
        Long id, Long parentId, Long splitCaseId, String pkg,
        Long start, Long end, BigDecimal amt,
        String status, String circ, String holderId, String holderName, String holderCh,
        LocalDateTime createdAt
    ) {
        BillRecord b = new BillRecord();
        b.setId(id);
        b.setParentBillId(parentId);
        b.setSplitBusinessCaseId(splitCaseId);
        b.setPackageNo(pkg);
        b.setRangeStartNo(start);
        b.setRangeEndNo(end);
        b.setFaceAmount(amt);
        b.setBillType("AC02");
        b.setIssueDate(LocalDate.of(2026, 11, 30));
        b.setDueDate(LocalDate.of(2027, 5, 30));
        b.setBillStatus(status);
        b.setCirculationFlag(circ);
        b.setDrawerParticipantIdentifier("ENT_DRAWER");
        b.setDrawerName("盛海精密制造有限公司");
        b.setDrawerChannelCode("109992");
        b.setAcceptorParticipantIdentifier("ENT_ACCEPTOR");
        b.setAcceptorName("盛海物流股份有限公司");
        b.setAcceptorChannelCode("109992");
        b.setPayeeParticipantIdentifier("ENT_PAYEE");
        b.setPayeeName("盛海贸易发展有限公司");
        b.setPayeeChannelCode("109992");
        b.setCurrentHolderParticipantIdentifier(holderId);
        b.setCurrentHolderName(holderName);
        b.setCurrentHolderChannelCode(holderCh);
        b.setCreatedAt(createdAt);
        b.setUpdatedAt(createdAt);
        return b;
    }

    private static BusinessCaseRecord bc(Long id, String type, String status) {
        BusinessCaseRecord r = new BusinessCaseRecord();
        r.setId(id);
        r.setBusinessType(type);
        r.setBusinessStatus(status);
        return r;
    }

    private static Map<String, Object> ev(Long caseId, Long msgId, String type, LocalDateTime time) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("business_case_id", caseId);
        m.put("trigger_message_instance_id", msgId);
        m.put("event_type", type);
        m.put("event_time", time);
        return m;
    }

    private static Map<String, Object> ent(String sub, String name, String ch) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("subject_identifier", sub);
        m.put("soc_code", sub);
        m.put("customer_name", name);
        m.put("business_channel_code", ch);
        return m;
    }

    private static Map<String, Object> branch(String code, String ch, String full, String shortName) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("participant_code", code);
        m.put("business_channel_code", ch);
        m.put("full_name_zh", full);
        m.put("short_name_zh", shortName);
        return m;
    }
}
