package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessDateState;
import com.finance.billsim.domain.BusinessDateSwitchRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.service.BusinessDateAdjustmentService;
import com.finance.billsim.service.BusinessDateAdminService;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.BusinessDateSwitchResult;
import com.finance.billsim.service.BusinessDateSwitchService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.DayEndBatchService;
import com.finance.billsim.service.DayEndJobCode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-business-date;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class BusinessDateSwitchIntegrationTest {
    private static final LocalDate CURRENT = LocalDate.of(2026, 11, 18);
    private static final LocalDate NEXT = LocalDate.of(2026, 11, 19);

    @Autowired
    private BusinessDateService businessDateService;

    @Autowired
    private BusinessDateSwitchService switchService;

    @Autowired
    private BusinessDateAdminService adminService;

    @Autowired
    private BusinessDateAdjustmentService adjustmentService;

    @Autowired
    private DayEndBatchService dayEndBatchService;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @BeforeEach
    void resetBusinessDate() {
        jdbcTemplate.update("DELETE FROM sim_business_date_switch");
        jdbcTemplate.update("DELETE FROM sim_day_end_item");
        jdbcTemplate.update("DELETE FROM sim_day_end_run");
        jdbcTemplate.update("DELETE FROM sim_message WHERE message_code = 'CCM.004.002'");
        jdbcTemplate.update(
            "UPDATE sim_business_date SET business_date = ?, previous_business_date = NULL, "
                + "system_status = 'SS00', version_no = version_no + 1, "
                + "last_switch_at = NULL, last_switch_by = NULL, "
                + "last_switch_reason = NULL WHERE id = 1",
            CURRENT
        );
        businessDateService.refresh();
        insertSucceededClosingRuns(CURRENT);
    }

    @Test
    void initializesBusinessDateFromInjectedClock() {
        assertThat(businessDateService.actualDate()).isEqualTo(LocalDate.now(clock));
    }

    @Test
    void nextBusinessDateSkipsWeekend() {
        LocalDate friday = LocalDate.of(2026, 11, 20);
        assertThat(friday.getDayOfWeek()).isEqualTo(DayOfWeek.FRIDAY);
        assertThat(businessDateService.nextBusinessDate(friday))
            .isEqualTo(LocalDate.of(2026, 11, 23));
    }

    @Test
    void manualAdjustCanMoveDateBackwardAndSendsCcm004() {
        BusinessDateSwitchResult result = adjustmentService.adjust(
            CURRENT.minusDays(1),
            "SS00",
            "TEST",
            "手工回退业务日期"
        );

        assertThat(result.isAlreadySwitched()).isFalse();
        assertThat(result.getFromDate()).isEqualTo(CURRENT);
        assertThat(result.getToDate()).isEqualTo(CURRENT.minusDays(1));
        assertThat(result.getFromStatus()).isEqualTo("SS00");
        assertThat(result.getToStatus()).isEqualTo("SS00");
        assertThat(businessDateService.currentDate()).isEqualTo(CURRENT.minusDays(1));
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message m "
                + "JOIN sim_message_payload p ON p.message_instance_id = m.id "
                + "WHERE m.message_code = 'CCM.004.002' "
                + "AND p.raw_xml LIKE '%<OrgnlSysDt>2026-11-18</OrgnlSysDt>%' "
                + "AND p.raw_xml LIKE '%<SysDt>2026-11-17</SysDt>%'",
            Long.class
        )).isGreaterThan(0L);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_business_date_switch WHERE switch_mode = 'MANUAL_ADJUST'",
            Long.class
        )).isEqualTo(1L);
    }

    @Test
    void manualAdjustCanChangeStatusOnly() {
        BusinessDateSwitchResult result = adjustmentService.adjust(
            CURRENT,
            "SS01",
            "TEST",
            "手工进入日终阶段"
        );

        assertThat(result.isAlreadySwitched()).isFalse();
        assertThat(result.getFromDate()).isEqualTo(CURRENT);
        assertThat(result.getToDate()).isEqualTo(CURRENT);
        assertThat(result.getFromStatus()).isEqualTo("SS00");
        assertThat(result.getToStatus()).isEqualTo("SS01");
        assertThat(businessDateService.currentStatus()).isEqualTo("SS01");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message m "
                + "JOIN sim_message_payload p ON p.message_instance_id = m.id "
                + "WHERE m.message_code = 'CCM.004.002' "
                + "AND p.raw_xml LIKE '%<OrgnlSysSts>SS00</OrgnlSysSts>%' "
                + "AND p.raw_xml LIKE '%<CurSysSts>SS01</CurSysSts>%'",
            Long.class
        )).isGreaterThan(0L);
    }

    @Test
    void manualAdjustWithoutChangeIsNoop() {
        long beforeMessages = countNotices();
        BusinessDateSwitchResult result = adjustmentService.adjust(
            CURRENT,
            "SS00",
            "TEST",
            "无变化"
        );

        assertThat(result.isAlreadySwitched()).isTrue();
        assertThat(result.getNotificationCount()).isZero();
        assertThat(countNotices()).isEqualTo(beforeMessages);
        assertThat(countSwitches()).isZero();
    }

    @Test
    void switchFailsWhenClosingJobsMissing() {
        jdbcTemplate.update("DELETE FROM sim_day_end_run");
        businessDateService.refresh();

        assertThatThrownBy(() -> switchService.switchTo(
            NEXT,
            "MANUAL",
            "TEST",
            "验证缺日终拒绝切日",
            null
        ))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("切日前必须先完成当前业务日");

        BusinessDateState state = businessDateService.state();
        assertThat(state.getBusinessDate()).isEqualTo(CURRENT);
        assertThat(countSwitches()).isZero();
    }

    @Test
    void rejectsHistoricalDayEndExecution() {
        assertThatThrownBy(() -> dayEndBatchService.trigger(
            CURRENT.minusDays(1),
            Collections.singletonList("CLEARING_UNRESOLVED"),
            "历史日期不应执行"
        ))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("只能对当前票交所业务日期");
    }

    @Test
    void switchAdvancesDateAndSendsDayEndNotice() {
        Map<String, Object> result = adminService.switchBusinessDate(
            NEXT,
            "验证切日与营业日通知",
            true,
            "MANUAL",
            "TEST"
        );

        assertThat(result.get("fromDate")).isEqualTo(CURRENT);
        assertThat(result.get("toDate")).isEqualTo(NEXT);
        assertThat(((Number) result.get("notificationCount")).intValue())
            .isGreaterThan(0);
        assertThat(businessDateService.currentDate()).isEqualTo(NEXT);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message m "
                + "JOIN sim_message_payload p ON p.message_instance_id = m.id "
                + "WHERE m.message_code = 'CCM.004.002' "
                + "AND p.raw_xml LIKE '%<OrgnlSysDt>2026-11-18</OrgnlSysDt>%' "
                + "AND p.raw_xml LIKE '%<SysDt>2026-11-19</SysDt>%' "
                + "AND p.raw_xml LIKE '%<OrgnlSysSts>SS01</OrgnlSysSts>%' "
                + "AND p.raw_xml LIKE '%<CurSysSts>SS00</CurSysSts>%'",
            Long.class
        )).isGreaterThan(0L);

        BusinessDateState state = businessDateService.state();
        assertThat(state.getBusinessDate()).isEqualTo(NEXT);
        assertThat(state.getPreviousBusinessDate()).isEqualTo(CURRENT);
        assertThat(state.getLastSwitchBy()).isEqualTo("TEST");
        assertThat(countSwitches()).isEqualTo(1);
    }

    @Test
    void dayEndBatchEntersDayEndThenSwitchesAndSendsTwoCcm004() {
        dayEndBatchService.trigger(
            CURRENT,
            Collections.singletonList("BUSINESS_DATE_SWITCH"),
            "验证日终批处理 CCM004 时序"
        );

        assertThat(businessDateService.currentDate()).isEqualTo(NEXT);
        assertThat(businessDateService.state().getSystemStatus()).isEqualTo("SS00");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message m "
                + "JOIN sim_message_payload p ON p.message_instance_id = m.id "
                + "WHERE m.message_code = 'CCM.004.002' "
                + "AND p.raw_xml LIKE '%<OrgnlSysDt>2026-11-18</OrgnlSysDt>%' "
                + "AND p.raw_xml LIKE '%<SysDt>2026-11-18</SysDt>%' "
                + "AND p.raw_xml LIKE '%<OrgnlSysSts>SS00</OrgnlSysSts>%' "
                + "AND p.raw_xml LIKE '%<CurSysSts>SS01</CurSysSts>%'",
            Long.class
        )).isGreaterThan(0L);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message m "
                + "JOIN sim_message_payload p ON p.message_instance_id = m.id "
                + "WHERE m.message_code = 'CCM.004.002' "
                + "AND p.raw_xml LIKE '%<OrgnlSysDt>2026-11-18</OrgnlSysDt>%' "
                + "AND p.raw_xml LIKE '%<SysDt>2026-11-19</SysDt>%' "
                + "AND p.raw_xml LIKE '%<OrgnlSysSts>SS01</OrgnlSysSts>%' "
                + "AND p.raw_xml LIKE '%<CurSysSts>SS00</CurSysSts>%'",
            Long.class
        )).isGreaterThan(0L);
        assertThat(countSwitches()).isEqualTo(1);
    }

    @Test
    void repeatedSwitchToSameTargetIsIdempotent() {
        switchService.switchTo(NEXT, "MANUAL", "TEST", "第一次切日", null);
        long messages = countNotices();

        BusinessDateSwitchResult repeated = switchService.switchTo(
            NEXT,
            "MANUAL",
            "TEST",
            "重复切日",
            null
        );

        assertThat(repeated.isAlreadySwitched()).isTrue();
        assertThat(countNotices()).isEqualTo(messages);
        assertThat(countSwitches()).isEqualTo(1);
    }

    @Test
    void rejectsNonBusinessDayAndBackwardTarget() {
        assertThatThrownBy(() -> switchService.switchTo(
            LocalDate.of(2026, 11, 21),
            "MANUAL",
            "TEST",
            "周末切日",
            null
        ))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("周一至周五");

        assertThatThrownBy(() -> switchService.switchTo(
            CURRENT.minusDays(1),
            "MANUAL",
            "TEST",
            "回退切日",
            null
        ))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("不能早于");
    }

    @Test
    void businessDayAndNextBusinessDateRespectCcm001CalendarAdjustments() {
        LocalDate friday = LocalDate.of(2026, 11, 20);
        LocalDate saturdayMakeup = LocalDate.of(2026, 11, 21);
        LocalDate mondayHoliday = LocalDate.of(2026, 11, 23);
        LocalDate tuesday = LocalDate.of(2026, 11, 24);
        jdbcTemplate.update(
            "INSERT INTO sim_business_calendar (calendar_date, holiday_flag, updated_at) "
                + "VALUES (?, '0', CURRENT_TIMESTAMP)",
            saturdayMakeup
        );
        jdbcTemplate.update(
            "INSERT INTO sim_business_calendar (calendar_date, holiday_flag, updated_at) "
                + "VALUES (?, '1', CURRENT_TIMESTAMP)",
            mondayHoliday
        );
        try {
            assertThat(businessDateService.isBusinessDay(saturdayMakeup)).isTrue();
            assertThat(businessDateService.isBusinessDay(mondayHoliday)).isFalse();
            assertThat(businessDateService.nextBusinessDate(friday))
                .isEqualTo(saturdayMakeup);
            assertThat(businessDateService.nextBusinessDate(saturdayMakeup))
                .isEqualTo(tuesday);
        } finally {
            jdbcTemplate.update(
                "DELETE FROM sim_business_calendar WHERE calendar_date IN (?, ?)",
                saturdayMakeup,
                mondayHoliday
            );
        }
    }

    @Test
    void businessDateSwitchAutomaticallyActivatesDueBranchRelations() {
        String participantCode = "299999961";
        String traderId = "TR961";
        jdbcTemplate.update(
            "DELETE FROM sim_business_entity_event WHERE entity_key LIKE ?",
            "%" + participantCode + "%"
        );
        jdbcTemplate.update(
            "DELETE FROM sim_branch_relation WHERE original_participant_code = ?",
            participantCode
        );
        jdbcTemplate.update(
            "DELETE FROM sim_branch_trader WHERE participant_code = ?",
            participantCode
        );
        jdbcTemplate.update(
            "DELETE FROM sim_branch_participant WHERE participant_code = ?",
            participantCode
        );

        BranchParticipantRecord branch = new BranchParticipantRecord();
        branch.setBusinessChannelCode("100596");
        branch.setParticipantCode(participantCode);
        branch.setParticipantBusinessCode("121005963129999996100");
        branch.setBranchType("2");
        branch.setBranchClass("202");
        branch.setFullNameZh("切日自动生效测试机构");
        branch.setShortNameZh("切日测试机构");
        branch.setProvinceCode("31");
        branch.setCorporateClass("CC00");
        branch.setBranchStatus("ST01");
        branch.setTransactionAccountStatus("ST01");
        branch.setCustodyAccountStatus("ST01");
        subjectMapper.insertBranch(branch);

        BranchTraderRecord trader = new BranchTraderRecord();
        trader.setBusinessChannelCode("100596");
        trader.setParticipantCode(participantCode);
        trader.setUserId(traderId);
        trader.setUserType("UT01");
        trader.setUserRole("UR01");
        trader.setUserName("切日测试交易员");
        trader.setUserStatus("ACTIVE");
        subjectMapper.insertTrader(trader);

        // 在当前业务日 CURRENT 注册次日 NEXT 生效的新原承接关系，当前日不注销
        subjectMapper.insertBranchRelation("CC00", participantCode, "000023130", NEXT);
        assertThat(subjectMapper.findBranch("100596", participantCode).getBranchStatus())
            .isEqualTo("ST01");
        assertThat(subjectMapper.findTrader("100596", participantCode, traderId).getUserStatus())
            .isEqualTo("ACTIVE");

        // 切日到 NEXT：自动触发到期承接关系生效，注销机构与三项状态、停用交易员并写入变更事件
        BusinessDateSwitchResult switched = switchService.switchTo(
            NEXT,
            "DAY_END",
            "TEST",
            "验证未来承接关系到期自动生效",
            null
        );
        assertThat(switched.getToDate()).isEqualTo(NEXT);

        BranchParticipantRecord afterSwitch = subjectMapper.findBranch("100596", participantCode);
        assertThat(afterSwitch.getBranchStatus()).isEqualTo("ST03");
        assertThat(afterSwitch.getTransactionAccountStatus()).isEqualTo("ST03");
        assertThat(afterSwitch.getCustodyAccountStatus()).isEqualTo("ST03");
        assertThat(subjectMapper.findTrader("100596", participantCode, traderId).getUserStatus())
            .isEqualTo("INACTIVE");
        assertThat(subjectMapper.findEvents(500))
            .anyMatch(event ->
                "MEM.004.002".equals(event.getMessageCode())
                    && "BRANCH".equals(event.getEntityType())
                    && ("100596:" + participantCode).equals(event.getEntityKey())
                    && "CANCELED".equals(event.getEventType())
                    && ("DATE_SWITCH:" + NEXT).equals(event.getMessageId())
            )
            .anyMatch(event ->
                "MEM.004.002".equals(event.getMessageCode())
                    && "TRADER".equals(event.getEntityType())
                    && ("100596:" + participantCode + ":" + traderId).equals(event.getEntityKey())
                    && "CANCELED".equals(event.getEventType())
                    && ("DATE_SWITCH:" + NEXT).equals(event.getMessageId())
            );

        // 清理测试脏数据，避免影响其他测试用例
        jdbcTemplate.update(
            "DELETE FROM sim_business_entity_event WHERE entity_key LIKE ?",
            "%" + participantCode + "%"
        );
        jdbcTemplate.update(
            "DELETE FROM sim_branch_relation WHERE original_participant_code = ?",
            participantCode
        );
        jdbcTemplate.update(
            "DELETE FROM sim_branch_trader WHERE participant_code = ?",
            participantCode
        );
        jdbcTemplate.update(
            "DELETE FROM sim_branch_participant WHERE participant_code = ?",
            participantCode
        );
    }

    private void insertSucceededClosingRuns(LocalDate businessDate) {
        int runNo = 1;
        for (DayEndJobCode job : DayEndJobCode.closing()) {
            jdbcTemplate.update(
                "INSERT INTO sim_day_end_run (job_code, business_date, run_no, run_mode, "
                    + "run_status, total_count, success_count, skipped_count, failed_count, "
                    + "cancel_requested, created_at, updated_at) "
                    + "VALUES (?, ?, ?, 'AUTO', 'SUCCEEDED', 0, 0, 0, 0, 0, "
                    + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                job.name(),
                businessDate,
                runNo++
            );
        }
    }

    private long countSwitches() {
        return jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_business_date_switch",
            Long.class
        );
    }

    private long countNotices() {
        return jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_message WHERE message_code = 'CCM.004.002'",
            Long.class
        );
    }
}
