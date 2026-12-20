package com.finance.billsim.service;

import com.finance.billsim.domain.PublicControlBusinessDay;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 票交所营业日与节假日日历。
 *
 * <p><b>职责契约：</b>维护 CCM.001.002 下发的节假日标识，并为 DVP/FOP 时间窗口提供
 * 节假日判断；业务日期推进仍由 BusinessDateService 负责。
 * <p><b>关键不变量：</b>周末始终视为非营业日；CCM.001 明确标记的节假日覆盖默认判断。
 */
@Service
public class BusinessCalendarService {
    private final JdbcTemplate jdbcTemplate;

    /**
     * 构造营业日日历服务。
     *
     * @param jdbcTemplate 数据库访问模板。
     */
    public BusinessCalendarService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 判断指定日期是否为节假日。
     *
     * <p>实现要点：优先按 `sim_business_calendar` 中 CCM.001 下发的显式标识判断（`1` 为节假日，
     * `0` 为营业日，支持周末调休补班）；日历未登记该日期时按周六、周日默认视为节假日。
     *
     * @param date 日期。
     * @return 为节假日时返回 true，为营业日时返回 false。
     */
    public boolean isHoliday(LocalDate date) {
        if (date == null) {
            return true;
        }
        List<String> marks = jdbcTemplate.query(
            "SELECT holiday_flag FROM sim_business_calendar WHERE calendar_date = ?",
            new Object[] { java.sql.Date.valueOf(date) },
            (resultSet, rowNum) -> resultSet.getString(1)
        );
        if (!marks.isEmpty()) {
            return "1".equals(marks.get(0));
        }
        DayOfWeek dayOfWeek = date.getDayOfWeek();
        return dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY;
    }

    /**
     * 记录 CCM.001 下发的营业日/节假日标识。
     *
     * @param days 营业日明细。
     */
    public void record(List<PublicControlBusinessDay> days) {
        if (days == null || days.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (PublicControlBusinessDay day : days) {
            if (day.getDate() == null || day.getHolidayMark() == null) {
                continue;
            }
            int updated = jdbcTemplate.update(
                "UPDATE sim_business_calendar SET holiday_flag = ?, updated_at = ? "
                    + "WHERE calendar_date = ?",
                day.getHolidayMark(),
                now,
                java.sql.Date.valueOf(day.getDate())
            );
            if (updated == 0) {
                jdbcTemplate.update(
                    "INSERT INTO sim_business_calendar "
                        + "(calendar_date, holiday_flag, updated_at) VALUES (?, ?, ?)",
                    java.sql.Date.valueOf(day.getDate()),
                    day.getHolidayMark(),
                    now
                );
            }
        }
    }
}
