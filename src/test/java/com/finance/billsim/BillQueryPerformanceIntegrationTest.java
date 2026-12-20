package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.service.BillQueryFeedService;
import com.finance.billsim.service.BillQuerySyncService;
import com.finance.billsim.web.BillAdminController;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * V71 票据查询百万级性能架构集成测试。
 *
 * <p>覆盖：反转包号尾号索引查询、Keyset 复合游标翻页（NEXT/PREV/LAST）、16 槽分桶汇总表同步、
 * 回头票写时物化与快捷芯片筛选、主体名称内存字典反查与 0ms 空集短路、以及主键锚点直达模式。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.runtime-config-path=target/bill-perf-test-runtime.properties",
    "simulator.downlink-endpoint-url=http://127.0.0.1:65535/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-bill-perf;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class BillQueryPerformanceIntegrationTest {

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private BillAdminController controller;

    @Autowired
    private BillQueryFeedService feedService;

    @Autowired
    private BillQuerySyncService syncService;

    @Test
    @Transactional
    @SuppressWarnings("unchecked")
    void keysetPaginationAndSuffixSearchWorkEndToEnd() {
        long versionBefore = ((Number) controller.watermark().get("version")).longValue();
        List<Long> insertedIds = new ArrayList<Long>();
        for (int i = 1; i <= 5; i++) {
            String pkg = String.format("5888000000000000000000000900%02d", i);
            BillRecord bill = newBill(pkg, "AC01", "已收票", "可流通");
            businessMapper.insertBill(bill);
            insertedIds.add(bill.getId());
        }

        long versionAfter = ((Number) controller.watermark().get("version")).longValue();
        assertThat(versionAfter).isGreaterThan(versionBefore);

        // 1. 尾号反转检索（输入最后 6 位 090003）命中精确单条。
        Map<String, Object> suffixPage = controller.page(
            0, 20, "090003", "", "", "", "", "", "", null, null, "", null, null, "", "", ""
        );
        List<BillRecord> suffixItems = (List<BillRecord>) suffixPage.get("items");
        assertThat(suffixItems).hasSize(1);
        assertThat(suffixItems.get(0).getPackageNo()).isEqualTo("588800000000000000000000090003");
        assertThat(suffixPage.get("total")).isEqualTo(1L);
        assertThat(suffixPage.get("queryTimeMs")).isInstanceOf(Long.class);

        // 1b. 中间片段检索：默认首尾快查不命中，开启 fuzzyMatch=true 时精确命中。
        Map<String, Object> midDefault = controller.page(
            0, 20, "8880000000", "", "", "", "", "", "", null, null, "", null, null, "", "", "",
            null, "", "", false, false, "AUTO"
        );
        assertThat((List<BillRecord>) midDefault.get("items")).isEmpty();
        Map<String, Object> midFuzzy = controller.page(
            0, 20, "8880000000", "", "", "", "", "", "", null, null, "", null, null, "", "", "",
            null, "", "", false, true, "AUTO"
        );
        assertThat((List<BillRecord>) midFuzzy.get("items")).hasSize(5);

        // 2. Keyset 复合游标遍历：首页 -> NEXT -> PREV -> LAST，覆盖全部 5 条且零重复。
        Map<String, Object> p0 = controller.page(
            0, 2, "58880000000000000000000009", "", "", "", "", "", "", null, null,
            "", null, null, "", "", "", null, "", "", false, false, "AUTO"
        );
        List<BillRecord> p0Items = (List<BillRecord>) p0.get("items");
        assertThat(p0Items).hasSize(2);
        assertThat(p0.get("hasNext")).isEqualTo(Boolean.TRUE);
        assertThat(p0.get("hasPrev")).isEqualTo(Boolean.FALSE);
        assertThat(p0.get("total")).isEqualTo(5L);

        Long nextId = (Long) p0.get("nextCursorId");
        LocalDateTime nextCreatedAt = (LocalDateTime) p0.get("nextCursorCreatedAt");
        Map<String, Object> p1 = controller.page(
            1, 2, "58880000000000000000000009", "", "", "", "", "", "", null, null,
            "", null, null, "", "", "", nextId, nextCreatedAt.toString(), "NEXT", false, false, "AUTO"
        );
        List<BillRecord> p1Items = (List<BillRecord>) p1.get("items");
        assertThat(p1Items).hasSize(2);
        assertThat(p1.get("hasNext")).isEqualTo(Boolean.TRUE);
        assertThat(p1.get("hasPrev")).isEqualTo(Boolean.TRUE);
        assertThat(p1Items.get(0).getId()).isNotEqualTo(p0Items.get(1).getId());

        // PREV 回到首页数据完全一致
        Long prevId = (Long) p1.get("prevCursorId");
        LocalDateTime prevCreatedAt = (LocalDateTime) p1.get("prevCursorCreatedAt");
        Map<String, Object> backToP0 = controller.page(
            0, 2, "58880000000000000000000009", "", "", "", "", "", "", null, null,
            "", null, null, "", "", "", prevId, prevCreatedAt.toString(), "PREV", false, false, "AUTO"
        );
        List<BillRecord> backItems = (List<BillRecord>) backToP0.get("items");
        assertThat(backItems).extracting(BillRecord::getId)
            .containsExactlyElementsOf(p0Items.stream().map(BillRecord::getId).collect(java.util.stream.Collectors.toList()));

        // LAST 直接取末页余数（5 % 2 = 1 条，且是最早那张 090001）
        Map<String, Object> lastPage = controller.page(
            0, 2, "58880000000000000000000009", "", "", "", "", "", "", null, null,
            "", null, null, "", "", "", null, "", "LAST", false, false, "AUTO"
        );
        List<BillRecord> lastItems = (List<BillRecord>) lastPage.get("items");
        assertThat(lastItems).hasSize(1);
        assertThat(lastItems.get(0).getPackageNo()).isEqualTo("588800000000000000000000090001");
        assertThat(lastPage.get("hasNext")).isEqualTo(Boolean.FALSE);
        assertThat(lastPage.get("page")).isEqualTo(2);

        // 3. ANCHOR 锚点直达：目标位于本页首位，无需深翻页 OFFSET
        Map<String, Object> anchorPage = controller.page(
            0, 2, "58880000000000000000000009", "", "", "", "", "", "", null, null,
            "588800000000000000000000090002", 1L, 100L, "", "", "", null, "", "", false, false, "ANCHOR"
        );
        assertThat(anchorPage.get("anchorMode")).isEqualTo(Boolean.TRUE);
        assertThat(anchorPage.get("focusBillFound")).isEqualTo(Boolean.TRUE);
        List<BillRecord> anchorItems = (List<BillRecord>) anchorPage.get("items");
        assertThat(anchorItems).isNotEmpty();
        assertThat(anchorItems.get(0).getPackageNo()).isEqualTo("588800000000000000000000090002");
    }

    @Test
    @Transactional
    @SuppressWarnings("unchecked")
    void backEndorsementMaterializationStatsAndPartyNameShortCircuitStayConsistent() {
        Map<String, Object> beforeSummary = feedService.getStatsSnapshot().summary;
        long beforeTotal = ((Number) beforeSummary.get("total")).longValue();
        long beforeBack = ((Number) beforeSummary.get("back_endorsed_count")).longValue();

        String pkg = "588800000000000000000000099901";
        BillRecord bill = newBill(pkg, "AC02", "已收票", "可流通");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("ENT-DRAWER-99");
        bill.setDrawerChannelCode("100001");
        bill.setPayeeParticipantCode("200000002");
        bill.setPayeeParticipantIdentifier("ENT-PAYEE-99");
        bill.setPayeeChannelCode("200002");
        bill.setCurrentHolderParticipantCode("200000002");
        bill.setCurrentHolderParticipantIdentifier("ENT-PAYEE-99");
        bill.setCurrentHolderChannelCode("200002");
        businessMapper.insertBill(bill);

        // 新增一条回头背书给原出票人，拦截器应自动物化 back_endorsed_flag=1 并同步 sim_bill_stats
        EndorsementRecord end = new EndorsementRecord();
        end.setBusinessCaseId(999901L);
        end.setApplicationMessageInstanceId(999901L);
        end.setBillId(bill.getId());
        end.setPackageNo(pkg);
        end.setSubrange("1,100");
        end.setSubrangeEndNo("100");
        end.setEndorsementAmount(new BigDecimal("1.00"));
        end.setStandardAmount(new BigDecimal("0.01"));
        end.setTransferabilityMark("EM00");
        end.setEndorserParticipantCode("200000002");
        end.setEndorserParticipantIdentifier("ENT-PAYEE-99");
        end.setEndorseeParticipantCode("100000001");
        end.setEndorseeParticipantIdentifier("ENT-DRAWER-99");
        end.setEndorseeChannelCode("100001");
        end.setApplicationStatus("ACCEPTED");
        businessMapper.insertEndorsement(end);

        Map<String, Object> afterSummary = feedService.getStatsSnapshot().summary;
        assertThat(((Number) afterSummary.get("total")).longValue()).isEqualTo(beforeTotal + 1);
        assertThat(((Number) afterSummary.get("back_endorsed_count")).longValue()).isEqualTo(beforeBack + 1);

        // 按 BACK_ENDORSED 筛选直接走单表物化列索引并返回完整回头票标签
        Map<String, Object> backPage = controller.page(
            0, 20, pkg, "", "", "", "", "", "", null, null, "", null, null, "BACK_ENDORSED", "", ""
        );
        List<BillRecord> backItems = (List<BillRecord>) backPage.get("items");
        assertThat(backItems).hasSize(1);
        assertThat(backItems.get(0).getBackEndorsed()).isTrue();
        assertThat(backItems.get(0).getBackEndorseType()).isEqualTo("DRAWER_RETURN");
        assertThat(backItems.get(0).getBackEndorseLabel()).isEqualTo("出票人回头");

        // 不存在的出票人名称直接 0ms 短路返回空结果
        Map<String, Object> emptyNamePage = controller.page(
            0, 20, "", "", "", "", "绝对不存在的虚拟主体XYZ_9999", "", "", null, null,
            "", null, null, "", "", ""
        );
        assertThat((List<BillRecord>) emptyNamePage.get("items")).isEmpty();
        assertThat(emptyNamePage.get("total")).isEqualTo(0L);
    }

    private static BillRecord newBill(String packageNo, String billType, String status, String circ) {
        BillRecord bill = new BillRecord();
        bill.setPackageNo(packageNo);
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(100L);
        bill.setOriginalPackageNo(packageNo);
        bill.setMediaCode("ME02");
        bill.setBillType(billType);
        bill.setBillSource("CS01");
        bill.setFaceAmount(new BigDecimal("1.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(LocalDate.of(2026, 1, 1));
        bill.setDueDate(LocalDate.of(2026, 6, 1));
        bill.setBillStatus(status);
        bill.setCirculationFlag(circ);
        bill.setRiskStatus("RS00");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("ENT-A");
        bill.setCurrentHolderChannelCode("100001");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("ENT-A");
        bill.setDrawerChannelCode("100001");
        bill.setAcceptorParticipantCode("100000001");
        bill.setAcceptorParticipantIdentifier("100000001");
        bill.setAcceptorChannelCode("100001");
        bill.setPayeeParticipantCode("200000002");
        bill.setPayeeParticipantIdentifier("ENT-B");
        bill.setPayeeChannelCode("200002");
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        bill.setOverdueFlag(0);
        return bill;
    }
}
