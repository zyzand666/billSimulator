package com.finance.billsim.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.BusinessDateProperties;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/**
 * 验证自动日终只在自然日营业日触发。
 *
 * <p>周六、周日应跳过整个日终批处理，避免周五切到周一后，周末再次把业务日期推到周二、周三；
 * 手工触发不受本守卫影响。
 */
class DayEndSchedulerTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final SchedulerRuntimePolicy policy = mock(SchedulerRuntimePolicy.class);
    private final DayEndBatchService batchService = mock(DayEndBatchService.class);

    /**
     * 验证周六、周日的 23:58 触发不执行自动日终。
     */
    @Test
    void skipsAutomaticDayEndOnWeekend() {
        when(policy.isDayEndEnabled()).thenReturn(true);

        schedulerAt(LocalDateTime.of(2026, 11, 21, 23, 58)).runDaily();
        schedulerAt(LocalDateTime.of(2026, 11, 22, 23, 58)).runDaily();

        verify(batchService, never()).runAutomatic();
    }

    /**
     * 验证周一至周五的 23:58 触发仍执行自动日终。
     */
    @Test
    void triggersAutomaticDayEndOnBusinessDay() {
        when(policy.isDayEndEnabled()).thenReturn(true);

        schedulerAt(LocalDateTime.of(2026, 11, 20, 23, 58)).runDaily();

        verify(batchService, times(1)).runAutomatic();
    }

    /**
     * 验证自动日终开关关闭时周末和工作日都不执行。
     */
    @Test
    void doesNothingWhenSwitchDisabled() {
        when(policy.isDayEndEnabled()).thenReturn(false);

        schedulerAt(LocalDateTime.of(2026, 11, 20, 23, 58)).runDaily();
        schedulerAt(LocalDateTime.of(2026, 11, 21, 23, 58)).runDaily();

        verify(batchService, never()).runAutomatic();
    }

    private DayEndScheduler schedulerAt(LocalDateTime dateTime) {
        Clock clock = Clock.fixed(dateTime.atZone(ZONE).toInstant(), ZONE);
        BusinessDateService businessDateService = new BusinessDateService(
            mock(BusinessDateStore.class),
            mock(BusinessDateProperties.class),
            clock
        );
        return new DayEndScheduler(policy, batchService, businessDateService, clock);
    }
}
