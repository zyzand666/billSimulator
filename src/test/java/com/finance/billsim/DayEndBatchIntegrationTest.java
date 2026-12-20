package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DayEndItemRecord;
import com.finance.billsim.domain.DayEndRunRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.DayEndBatchService;
import com.finance.billsim.service.DayEndJobCode;
import com.finance.billsim.service.DayEndQueryService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-day-end;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class DayEndBatchIntegrationTest {
    @Autowired
    private DayEndBatchService batchService;

    @Autowired
    private DayEndQueryService queryService;

    @Autowired
    private DayEndMapper dayEndMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @Autowired
    private BusinessDateService businessDateService;

    /**
     * 清理本测试专用数据库中的日终和业务对象，避免测试方法之间互相影响候选集。
     *
     * <p>实现要点：按从属到主表顺序删除测试数据，不触碰 Flyway 历史或基础主数据；
     * 自动日终会推进业务日期，因此每个用例开始前把业务日期重置到注入时钟当天。
     */
    @BeforeEach
    void resetData() {
        for (String table : Arrays.asList(
            "sim_day_end_item",
            "sim_day_end_run",
            "sim_business_date_switch",
            "sim_approval_task",
            "sim_message",
            "sim_bill_state_event",
            "sim_bill"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        jdbcTemplate.update(
            "UPDATE sim_business_date SET business_date = ?, previous_business_date = NULL, "
                + "system_status = 'SS00', version_no = version_no + 1, "
                + "last_switch_at = NULL, last_switch_by = NULL, "
                + "last_switch_reason = NULL WHERE id = 1",
            LocalDate.now(clock)
        );
        businessDateService.refresh();
    }

    @Test
    void supportedJobsExcludeMergedOverdueAndRemovedTasks() {
        assertThat(DayEndJobCode.all())
            .extracting(DayEndJobCode::name)
            .containsExactly(
                "PENDING_BUSINESS_EXPIRY",
                "BILL_DUE_TRANSITION",
                "PROMPT_PAYMENT_AUTO_REJECT",
                "PROMPT_PAYMENT_BATCH",
                "CLEARING_UNRESOLVED",
                "DAY_END_FILE_GENERATION",
                "BUSINESS_DATE_SWITCH"
            );
        for (String removed : Arrays.asList(
            "BILL_OVERDUE_TRANSITION",
            "REPO_DISCOUNT_DUE",
            "APPROVAL_TIMEOUT",
            "DAY_END_RECONCILIATION"
        )) {
            assertThatThrownBy(() -> DayEndJobCode.parse(removed))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("不支持的日终任务");
        }
    }

    @Test
    void promptPaymentBatchProcessesMaturedBill() {
        LocalDate businessDate = LocalDate.now(clock);
        BillRecord bill = insertBill(
            "509000000000120261112000000099",
            "已到期",
            "可流通",
            businessDate
        );

        DayEndRunRecord run = batchService.trigger(
            businessDate,
            Arrays.asList("PROMPT_PAYMENT_BATCH"),
            "验证到期自动发起提示付款"
        ).get(0);

        List<DayEndItemRecord> items = dayEndMapper.findItems(run.getId());
        assertThat(run.getRunStatus()).isEqualTo("SUCCEEDED");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).getResultCode()).isEqualTo("MATURITY_PROMPT_PROCESSED");
        assertThat(items.get(0).getPackageNo()).isEqualTo(bill.getPackageNo());
        assertThat(items.get(0).getRangeStartNo()).isEqualTo(1L);
        assertThat(items.get(0).getRangeEndNo()).isEqualTo(50000L);
        assertThat(businessMapper.findBillById(bill.getId()).getBillStatus())
            .isEqualTo("已结清");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message m "
                + "JOIN sim_payment p ON p.business_case_id = m.business_case_id "
                + "WHERE p.bill_id = ?",
            Long.class,
            bill.getId()
        )).isGreaterThan(0L);
    }

    @Test
    void automaticRunExecutesAllSixJobsAndAdvancesBusinessDate() {
        LocalDate businessDate = LocalDate.now(clock);
        insertBill(
            "509000000000120261112000000198",
            "已收票",
            "可流通",
            businessDate.minusDays(1)
        );

        List<DayEndRunRecord> runs = batchService.runAutomatic();

        assertThat(runs).hasSize(7);
        assertThat(runs)
            .extracting(DayEndRunRecord::getJobCode)
            .containsExactly(
                "PENDING_BUSINESS_EXPIRY",
                "BILL_DUE_TRANSITION",
                "PROMPT_PAYMENT_AUTO_REJECT",
                "PROMPT_PAYMENT_BATCH",
                "CLEARING_UNRESOLVED",
                "DAY_END_FILE_GENERATION",
                "BUSINESS_DATE_SWITCH"
            );
        assertThat(businessDateService.currentDate())
            .isEqualTo(businessDateService.nextBusinessDate(businessDate));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pipelineReturnsLatestRunPerJobAndPreviewReturnsCandidateCounts() {
        LocalDate businessDate = LocalDate.now(clock);
        insertBill(
            "509000000000120261112000000197",
            "已收票",
            "可流通",
            businessDate.minusDays(1)
        );
        batchService.trigger(
            businessDate,
            Arrays.asList("BILL_DUE_TRANSITION"),
            "第一次到期推进"
        );
        DayEndRunRecord latest = batchService.trigger(
            businessDate,
            Arrays.asList("BILL_DUE_TRANSITION"),
            "第二次到期推进"
        ).get(0);

        Map<String, Object> pipeline = queryService.pipeline(businessDate);
        List<Map<String, Object>> jobs =
            (List<Map<String, Object>>) pipeline.get("jobs");
        assertThat(jobs).hasSize(7);
        Map<String, Object> dueJob = jobs.stream()
            .filter(job -> "BILL_DUE_TRANSITION".equals(job.get("code")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(((DayEndRunRecord) dueJob.get("run")).getId())
            .isEqualTo(latest.getId());
        assertThat(jobs.stream().filter(job -> job.get("run") == null).count())
            .isEqualTo(6L);

        Map<String, Object> preview = batchService.preview(businessDate);
        List<Map<String, Object>> previewJobs =
            (List<Map<String, Object>>) preview.get("jobs");
        assertThat(previewJobs).hasSize(7);
        Map<String, Object> fileJob = previewJobs.stream()
            .filter(job -> "DAY_END_FILE_GENERATION".equals(job.get("code")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(fileJob.get("candidateCount")).isEqualTo(1);
        int previewTotal = previewJobs.stream()
            .mapToInt(job -> (Integer) job.get("candidateCount"))
            .sum();
        assertThat(preview.get("totalCandidates")).isEqualTo(previewTotal);
    }

    @Test
    void runPageFiltersByKeyword() {
        LocalDate businessDate = LocalDate.now(clock);
        batchService.trigger(
            businessDate,
            Arrays.asList("CLEARING_UNRESOLVED"),
            "关键字筛选运行"
        );

        Map<String, Object> matched = queryService.page(
            0,
            20,
            null,
            businessDate,
            "",
            "关键字筛选",
            false
        );
        assertThat(matched.get("total")).isEqualTo(1L);

        Map<String, Object> missing = queryService.page(
            0,
            20,
            null,
            businessDate,
            "",
            "不存在的运行原因",
            false
        );
        assertThat(missing.get("total")).isEqualTo(0L);
    }

    @Test
    void mergedMaturityTaskMarksDueAndOverdueForDueDateAndCatchUpBills() {
        LocalDate businessDate = LocalDate.now(clock);
        BillRecord dueToday = insertBill(
            "509000000000120261112000000191",
            "已收票",
            "可流通",
            businessDate
        );
        BillRecord alreadyMatured = insertBill(
            "509000000000120261112000000192",
            "已到期",
            "可流通",
            businessDate
        );
        BillRecord dueYesterday = insertBill(
            "509000000000120261112000000193",
            "已收票",
            "可流通",
            businessDate.minusDays(1)
        );

        DayEndRunRecord run = batchService.trigger(
            businessDate,
            Arrays.asList("BILL_DUE_TRANSITION"),
            "验证票交所到期日当日日终逾期口径"
        ).get(0);

        List<DayEndItemRecord> items = dayEndMapper.findItems(run.getId());
        assertThat(items)
            .extracting(DayEndItemRecord::getBusinessKey)
            .containsExactlyInAnyOrder(
                dueToday.getPackageNo(),
                alreadyMatured.getPackageNo(),
                dueYesterday.getPackageNo()
            );
        assertThat(resultCode(items, dueToday.getPackageNo()))
            .isEqualTo("BILL_MARKED_DUE_AND_OVERDUE");
        assertThat(resultCode(items, alreadyMatured.getPackageNo()))
            .isEqualTo("BILL_MARKED_OVERDUE");
        assertThat(resultCode(items, dueYesterday.getPackageNo()))
            .isEqualTo("BILL_MARKED_DUE_AND_OVERDUE");

        assertMaturedAndOverdue(dueToday, businessDate);
        assertMaturedAndOverdue(alreadyMatured, businessDate);
        assertMaturedAndOverdue(dueYesterday, businessDate.minusDays(1));

        DayEndRunRecord rerun = batchService.trigger(
            businessDate,
            Arrays.asList("BILL_DUE_TRANSITION"),
            "验证合并任务重复执行不重复标记"
        ).get(0);
        assertThat(dayEndMapper.findItems(rerun.getId())).isEmpty();
    }

    @Test
    void terminalBillsAreNotAdvancedByMergedMaturityTask() {
        LocalDate businessDate = LocalDate.now(clock);
        BillRecord cancelledToday = insertBill(
            "509000000000120261112000000194",
            "已终止",
            "已结束",
            businessDate
        );
        BillRecord cancelledYesterday = insertBill(
            "509000000000120261112000000195",
            "已终止",
            "已结束",
            businessDate.minusDays(1)
        );

        DayEndRunRecord run = batchService.trigger(
            businessDate,
            Arrays.asList("BILL_DUE_TRANSITION"),
            "验证终态票据不被到期/逾期推进覆盖"
        ).get(0);

        assertThat(dayEndMapper.findItems(run.getId())).isEmpty();
        assertThat(businessMapper.findBillById(cancelledToday.getId()).getBillStatus())
            .isEqualTo("已终止");
        BillRecord yesterdayBill =
            businessMapper.findBillById(cancelledYesterday.getId());
        assertThat(yesterdayBill.getBillStatus()).isEqualTo("已终止");
        assertThat(yesterdayBill.getOverdueFlag()).isZero();
    }

    /**
     * 读取指定票据在运行明细中的结果码。
     *
     * @param items 运行明细。
     * @param packageNo 票据包号。
     * @return 返回结果码；未命中时抛出断言错误。
     */
    private String resultCode(List<DayEndItemRecord> items, String packageNo) {
        return items.stream()
            .filter(item -> packageNo.equals(item.getBusinessKey()))
            .findFirst()
            .map(DayEndItemRecord::getResultCode)
            .orElseThrow(AssertionError::new);
    }

    /**
     * 断言票据已推进为已到期并带有正确的逾期日期。
     *
     * @param bill 票据记录。
     * @param expectedOverdueDate 期望的逾期日期。
     */
    private void assertMaturedAndOverdue(BillRecord bill, LocalDate expectedOverdueDate) {
        BillRecord current = businessMapper.findBillById(bill.getId());
        assertThat(current.getBillStatus()).isEqualTo("已到期");
        assertThat(current.getOverdueFlag()).isEqualTo(1);
        assertThat(current.getOverdueDate()).isEqualTo(expectedOverdueDate);
    }

    /**
     * 插入可用于日终测试的完整票据主档。
     *
     * @param packageNo 票据包号。
     * @param status 票据业务状态。
     * @param circulationFlag 流通标志。
     * @param dueDate 到期日期。
     * @return 已持久化票据。
     */
    private BillRecord insertBill(
        String packageNo,
        String status,
        String circulationFlag,
        LocalDate dueDate
    ) {
        BillRecord bill = new BillRecord();
        bill.setPackageNo(packageNo);
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(50000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS02");
        bill.setFaceAmount(new BigDecimal("500.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(dueDate.minusDays(30));
        bill.setDueDate(dueDate);
        bill.setBillStatus(status);
        bill.setCirculationFlag(circulationFlag);
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("A-DAY-END");
        bill.setCurrentHolderChannelCode("100000");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("A-DAY-END");
        bill.setDrawerChannelCode("100000");
        bill.setAcceptorParticipantCode("200000001");
        bill.setAcceptorParticipantIdentifier("B-DAY-END");
        bill.setAcceptorChannelCode("200000");
        bill.setPayeeParticipantCode("100000001");
        bill.setPayeeParticipantIdentifier("A-DAY-END");
        bill.setPayeeChannelCode("100000");
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        businessMapper.insertBill(bill);
        return businessMapper.findBillById(bill.getId());
    }
}
