package com.finance.billsim.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.domain.BillQueryCriteria;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BillQueryFeedService;
import com.finance.billsim.service.BillSpecimenService;
import com.finance.billsim.service.BillSubjectDisplayCache;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

class BillAdminControllerTest {

    private static final String PACKAGE_NO = "500000000000000000000000000001";

    /**
     * 跨列表跳转定位必须用列表同一筛选条件和排序键换算目标页码。
     */
    @Test
    void pageResolvesFocusBillFromPackageAndSubrange() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        when(businessMapper.findFocusBillId(PACKAGE_NO, 1L, 100L)).thenReturn(42L);
        when(businessMapper.countBillPageByIdFiltered(
            42L,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        )).thenReturn(1L);
        when(businessMapper.countBillPageBeforeFiltered(
            42L,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        )).thenReturn(45L);
        when(businessMapper.countBillStatuses()).thenReturn(Collections.emptyList());
        when(businessMapper.summarizeBills()).thenReturn(Collections.emptyMap());
        BillAdminController controller =
            new BillAdminController(businessMapper, mock(MessageMapper.class));

        Map<String, Object> page = controller.page(
            0,
            20,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            PACKAGE_NO,
            1L,
            100L
        );

        assertThat(page.get("focusBillId")).isEqualTo(42L);
        assertThat(page.get("focusBillFound")).isEqualTo(Boolean.TRUE);
        assertThat(page.get("focusBillPage")).isEqualTo(2);
        assertThat(page.get("queryTimeMs")).isInstanceOf(Long.class);
        assertThat(((Long) page.get("queryTimeMs")).longValue()).isGreaterThanOrEqualTo(0L);
        verify(businessMapper).findFocusBillId(PACKAGE_NO, 1L, 100L);
        verify(businessMapper, never()).findFocusBillId(PACKAGE_NO, null, null);
    }

    /**
     * 报文记录的历史区间没有命中票据主档时，退化为仅按包号查找最近一张票据。
     */
    @Test
    void pageFallsBackToPackageWhenExactSubrangeIsMissing() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        when(businessMapper.findFocusBillId(PACKAGE_NO, 5L, 9L)).thenReturn(null);
        when(businessMapper.findFocusBillId(PACKAGE_NO, null, null)).thenReturn(7L);
        when(businessMapper.countBillPageByIdFiltered(
            7L,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        )).thenReturn(1L);
        when(businessMapper.countBillPageBeforeFiltered(
            7L,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        )).thenReturn(0L);
        when(businessMapper.countBillStatuses()).thenReturn(Collections.emptyList());
        when(businessMapper.summarizeBills()).thenReturn(Collections.emptyMap());
        BillAdminController controller =
            new BillAdminController(businessMapper, mock(MessageMapper.class));

        Map<String, Object> page = controller.page(
            0,
            20,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            PACKAGE_NO,
            5L,
            9L
        );

        assertThat(page.get("focusBillId")).isEqualTo(7L);
        assertThat(page.get("focusBillFound")).isEqualTo(Boolean.TRUE);
        assertThat(page.get("focusBillPage")).isEqualTo(0);
        verify(businessMapper).findFocusBillId(PACKAGE_NO, 5L, 9L);
        verify(businessMapper).findFocusBillId(PACKAGE_NO, null, null);
    }

    /**
     * 目标票据被当前筛选排除时只返回“未命中”，由前端决定是否清空筛选后重试。
     */
    @Test
    void pageReportsFocusMissingWhenCurrentFiltersExcludeTarget() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        when(businessMapper.findFocusBillId(PACKAGE_NO, null, null)).thenReturn(42L);
        when(businessMapper.countBillPageByIdFiltered(
            42L,
            "",
            "",
            "已结清",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        )).thenReturn(0L);
        when(businessMapper.countBillStatuses()).thenReturn(Collections.emptyList());
        when(businessMapper.summarizeBills()).thenReturn(Collections.emptyMap());
        BillAdminController controller =
            new BillAdminController(businessMapper, mock(MessageMapper.class));

        Map<String, Object> page = controller.page(
            0,
            20,
            "",
            "",
            "已结清",
            "",
            "",
            "",
            "",
            null,
            null,
            PACKAGE_NO,
            null,
            null
        );

        assertThat(page.get("focusBillId")).isEqualTo(42L);
        assertThat(page.get("focusBillFound")).isEqualTo(Boolean.FALSE);
        assertThat(page.get("focusBillPage")).isEqualTo(0);
        verify(businessMapper, never()).countBillPageBeforeFiltered(
            42L,
            "",
            "",
            "已结清",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        );
    }

    /**
     * 没有定位请求时不触发额外的定位查询，保持原有分页接口的查询次数。
     */
    @Test
    void pageSkipsFocusQueriesWithoutFocusPackage() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        when(businessMapper.countBillPageFiltered(
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        )).thenReturn(1L);
        when(businessMapper.findBillPageFiltered(
            0,
            20,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        )).thenReturn(Arrays.asList(new BillRecord()));
        when(businessMapper.countBillStatuses()).thenReturn(Collections.emptyList());
        when(businessMapper.summarizeBills()).thenReturn(Collections.emptyMap());
        BillAdminController controller =
            new BillAdminController(businessMapper, mock(MessageMapper.class));

        Map<String, Object> page = controller.page(
            0,
            20,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        );

        assertThat(page.get("focusBillId")).isNull();
        assertThat(page.get("focusBillFound")).isEqualTo(Boolean.FALSE);
        verify(businessMapper, never()).findFocusBillId("", null, null);
    }

    /**
     * 限制标记与到期日范围应规范化后透传给 Mapper；非法枚举和非法日期按未筛选处理。
     */
    @Test
    void pageNormalizesRestrictionAndDueDateFilters() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        when(businessMapper.countBillPageFiltered(
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "FROZEN",
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 12, 31)
        )).thenReturn(0L);
        when(businessMapper.countBillPageFiltered(
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        )).thenReturn(0L);
        when(businessMapper.countBillStatuses()).thenReturn(Collections.emptyList());
        when(businessMapper.summarizeBills()).thenReturn(Collections.emptyMap());
        BillAdminController controller =
            new BillAdminController(businessMapper, mock(MessageMapper.class));

        controller.page(
            0,
            20,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null,
            " frozen ",
            "2026-11-01",
            "2026-12-31"
        );
        verify(businessMapper).countBillPageFiltered(
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "FROZEN",
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 12, 31)
        );

        controller.page(
            0,
            20,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null,
            "UNKNOWN",
            "bad-date",
            "2026-99-99"
        );
        verify(businessMapper).countBillPageFiltered(
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null
        );
    }

    /**
     * 票面票样接口命中票据时返回 200 及快照，缺失时返回 404。
     */
    @Test
    void specimenReturnsSnapshotOrNotFound() {
        BillSpecimenService specimenService = mock(BillSpecimenService.class);
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("displayDate", "2026-11-28");
        payload.put("accepted", Boolean.TRUE);
        when(specimenService.loadSpecimen(10L)).thenReturn(payload);
        when(specimenService.loadSpecimen(99L)).thenReturn(null);

        BillAdminController controller = new BillAdminController(
            mock(BusinessMapper.class),
            mock(MessageMapper.class),
            specimenService
        );

        ResponseEntity<Map<String, Object>> ok = controller.specimen(10L);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ok.getBody()).containsEntry("displayDate", "2026-11-28");

        ResponseEntity<Map<String, Object>> missing = controller.specimen(99L);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    /**
     * 封顶计数（超过 1 万条且未请求精确统计）下点击末页时，页码应推进到封顶末页而非停留在 0。
     */
    @Test
    void lastPageAdvancesPageIndexWhenCountIsCapped() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        BillRecord oldest = new BillRecord();
        oldest.setId(1L);
        oldest.setPackageNo(PACKAGE_NO);
        when(businessMapper.countBillSearch(any(BillQueryCriteria.class))).thenReturn(10_001L);
        when(businessMapper.searchBillPage(any(BillQueryCriteria.class)))
            .thenReturn(Collections.singletonList(oldest));

        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        BillQueryFeedService feedService = new BillQueryFeedService(jdbcTemplate);
        BillSubjectDisplayCache displayCache = new BillSubjectDisplayCache(jdbcTemplate);

        BillAdminController controller = new BillAdminController(
            businessMapper,
            mock(MessageMapper.class),
            null,
            null,
            null,
            feedService,
            displayCache
        );

        Map<String, Object> result = controller.page(
            0,
            20,
            "",
            "AC01",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            "",
            null,
            null,
            "",
            "",
            "",
            null,
            "",
            "LAST",
            false,
            false,
            "AUTO"
        );

        assertThat(result.get("totalExact")).isEqualTo(Boolean.FALSE);
        assertThat(result.get("total")).isEqualTo(10_000L);
        assertThat(result.get("hasNext")).isEqualTo(Boolean.FALSE);
        assertThat(result.get("page")).isEqualTo(499);
    }
}
