package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BillGenealogyServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void reconstructsMultiGenerationSplitTreeSegmentsAndTimeline() {
        BusinessMapper mapper = mock(BusinessMapper.class);
        String packageNo = "510000000000120261204000000999";

        // 原始整包 1..100000 (1000.00):
        // - 先从 #1 拆出 #2 (原 1..30000, 背书), 后 #2 又拆出 #4 (1..10000, 贴现), #2 剩余 10001..30000
        // - 再从 #1 拆出 #3 (30001..50000, 质押, 拒签保留子区间)
        // - #1 剩余 50001..100000
        BillRecord rootRemainder = bill(
            1L, null, null, packageNo, 50001L, 100000L, new BigDecimal("500.00"),
            "已收票", "可流通", "华东商业银行（机构A）", LocalDateTime.of(2026, 12, 4, 9, 0)
        );
        BillRecord child1Remainder = bill(
            2L, 1L, 101L, packageNo, 10001L, 30000L, new BigDecimal("200.00"),
            "已收票", "可流通", "盛海精密制造", LocalDateTime.of(2026, 12, 4, 10, 0)
        );
        BillRecord child2 = bill(
            3L, 1L, 102L, packageNo, 30001L, 50000L, new BigDecimal("200.00"),
            "已收票", "已质押", "华东商业银行（机构A）", LocalDateTime.of(2026, 12, 4, 10, 30)
        );
        BillRecord grandChild = bill(
            4L, 2L, 103L, packageNo, 1L, 10000L, new BigDecimal("100.00"),
            "已结清", "已结束", "江南商业银行（机构B）", LocalDateTime.of(2026, 12, 4, 11, 0)
        );
        grandChild.setSettledFlag(1);

        BusinessCaseRecord c1 = businessCase(101L, "ENDORSEMENT", "COMPLETED");
        BusinessCaseRecord c2 = businessCase(102L, "PLEDGE", "REJECTED");
        BusinessCaseRecord c3 = businessCase(103L, "DISCOUNT", "COMPLETED");

        when(mapper.findBillDetailById(4L)).thenReturn(grandChild);
        when(mapper.findBillDetailsByPackageNo(packageNo)).thenReturn(
            Arrays.asList(grandChild, child1Remainder, child2, rootRemainder)
        );
        when(mapper.findSplitBusinessCasesByPackageNo(packageNo)).thenReturn(
            Arrays.asList(c1, c2, c3)
        );
        Map<String, Object> ev = new LinkedHashMap<String, Object>();
        ev.put("BILL_ID", 4L);
        ev.put("EVENT_COUNT", 5L);
        when(mapper.findBillEventCountsByPackageNo(packageNo)).thenReturn(
            Collections.singletonList(ev)
        );

        BillGenealogyService service = new BillGenealogyService(mapper);
        Map<String, Object> result = service.loadGenealogy(4L);

        assertThat(result).isNotNull();
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("totalAmount")).isEqualTo(new BigDecimal("1000.00"));
        assertThat(summary.get("totalRangeStart")).isEqualTo(1L);
        assertThat(summary.get("totalRangeEnd")).isEqualTo(100000L);
        assertThat(summary.get("subBillCount")).isEqualTo(4);
        assertThat(summary.get("splitCount")).isEqualTo(3);
        assertThat(summary.get("hasSplits")).isEqualTo(true);
        assertThat(summary.get("maxDepth")).isEqualTo(3);

        List<Map<String, Object>> segments = (List<Map<String, Object>>) result.get("segments");
        assertThat(segments).hasSize(4);
        assertThat(segments.get(0).get("billId")).isEqualTo(4L);
        assertThat(segments.get(0).get("selected")).isEqualTo(true);
        assertThat(segments.get(0).get("visualCategory")).isEqualTo("SETTLED");
        assertThat(segments.get(0).get("ratioPercent")).isEqualTo(new BigDecimal("10.00"));
        assertThat(segments.get(0).get("eventCount")).isEqualTo(5L);
        assertThat(segments.get(2).get("retainedOnRejectOrCancel")).isEqualTo(true);
        assertThat(segments.get(3).get("ratioPercent")).isEqualTo(new BigDecimal("50.00"));

        Map<String, Object> tree = (Map<String, Object>) result.get("tree");
        assertThat(tree.get("kind")).isEqualTo("ORIGIN_PACKAGE");
        assertThat(tree.get("rangeStartNo")).isEqualTo(1L);
        assertThat(tree.get("rangeEndNo")).isEqualTo(100000L);
        List<Map<String, Object>> rootChildren = (List<Map<String, Object>>) tree.get("children");
        assertThat(rootChildren).hasSize(3);
        // 第一个子节点是二次拆分的父节点 (#2: 1..30000 -> #4 + #2 remainder)
        assertThat(rootChildren.get(0).get("kind")).isEqualTo("SPLIT_PARENT");
        assertThat(rootChildren.get(0).get("rangeStartNo")).isEqualTo(1L);
        assertThat(rootChildren.get(0).get("rangeEndNo")).isEqualTo(30000L);
        assertThat((List<Map<String, Object>>) rootChildren.get(0).get("children")).hasSize(2);
        // 最后一个子节点是根包剩余区间 (#1: 50001..100000)
        assertThat(rootChildren.get(2).get("kind")).isEqualTo("REMAINDER");
        assertThat(rootChildren.get(2).get("billId")).isEqualTo(1L);

        List<Map<String, Object>> timeline = (List<Map<String, Object>>) result.get("splitTimeline");
        assertThat(timeline).hasSize(3);
        assertThat(timeline.get(0).get("businessTypeLabel")).isEqualTo("背书转让");
        assertThat(timeline.get(0).get("sourceRangeStart")).isEqualTo(1L);
        assertThat(timeline.get(0).get("sourceRangeEnd")).isEqualTo(100000L);
        assertThat(timeline.get(1).get("businessTypeLabel")).isEqualTo("质押申请");
        assertThat(timeline.get(1).get("retainedOnRejectOrCancel")).isEqualTo(true);
        assertThat(timeline.get(2).get("businessTypeLabel")).isEqualTo("贴现申请");
        assertThat(timeline.get(2).get("sourceRangeStart")).isEqualTo(1L);
        assertThat(timeline.get(2).get("sourceRangeEnd")).isEqualTo(30000L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsSingleLeafForUnsplitBillAndNullWhenMissing() {
        BusinessMapper mapper = mock(BusinessMapper.class);
        BillRecord single = bill(
            10L, null, null, "510000000000120261204000000888", 1L, 50000L,
            new BigDecimal("500.00"), "已收票", "可流通", "机构A",
            LocalDateTime.of(2026, 12, 4, 9, 0)
        );
        when(mapper.findBillDetailById(10L)).thenReturn(single);
        when(mapper.findBillDetailsByPackageNo(single.getPackageNo()))
            .thenReturn(Collections.singletonList(single));
        when(mapper.findSplitBusinessCasesByPackageNo(single.getPackageNo()))
            .thenReturn(Collections.emptyList());
        when(mapper.findBillEventCountsByPackageNo(single.getPackageNo()))
            .thenReturn(Collections.emptyList());

        BillGenealogyService service = new BillGenealogyService(mapper);
        assertThat(service.loadGenealogy(999L)).isNull();

        Map<String, Object> result = service.loadGenealogy(10L);
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertThat(summary.get("hasSplits")).isEqualTo(false);
        assertThat(summary.get("subBillCount")).isEqualTo(1);
        assertThat((List<?>) result.get("splitTimeline")).isEmpty();
    }

    private BillRecord bill(
        Long id,
        Long parentBillId,
        Long splitCaseId,
        String packageNo,
        Long start,
        Long end,
        BigDecimal amount,
        String status,
        String flag,
        String holder,
        LocalDateTime createdAt
    ) {
        BillRecord record = new BillRecord();
        record.setId(id);
        record.setParentBillId(parentBillId);
        record.setSplitBusinessCaseId(splitCaseId);
        record.setPackageNo(packageNo);
        record.setRangeStartNo(start);
        record.setRangeEndNo(end);
        record.setFaceAmount(amount);
        record.setStandardAmount(new BigDecimal("0.01"));
        record.setBillType("AC01");
        record.setMediaCode("ME02");
        record.setSplitFlag(1);
        record.setIssueDate(LocalDate.of(2026, 12, 1));
        record.setDueDate(LocalDate.of(2027, 6, 1));
        record.setBillStatus(status);
        record.setCirculationFlag(flag);
        record.setCurrentHolderName(holder);
        record.setCurrentHolderChannelCode("100000");
        record.setCreatedAt(createdAt);
        record.setUpdatedAt(createdAt);
        return record;
    }

    private BusinessCaseRecord businessCase(Long id, String type, String status) {
        BusinessCaseRecord record = new BusinessCaseRecord();
        record.setId(id);
        record.setBusinessType(type);
        record.setBusinessStatus(status);
        return record;
    }
}
