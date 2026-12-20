package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.BusinessWindowPolicy;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class BusinessWindowServiceTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 窗口内发起日间报文应通过，并且不触发截止时点或节假日校验。
     */
    @Test
    void allowsDaytimeMessageInsideConfiguredWindow() {
        BusinessWindowService service = serviceAt(
            LocalDateTime.of(2026, 11, 25, 10, 0)
        );

        assertThatCode(() ->
            service.validate("NES.001.001", new ParsedXmlMessage())
        ).doesNotThrowAnyException();
    }

    /**
     * 超出窗口时必须拒绝，错误信息要带出实际窗口和当前时间。
     */
    @Test
    void rejectsDaytimeMessageWithExplicitWindowInMessage() {
        BusinessWindowService service = serviceAt(
            LocalDateTime.of(2026, 11, 25, 19, 5)
        );

        assertThatThrownBy(() ->
            service.validate("NES.001.001", new ParsedXmlMessage())
        )
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("08:00-17:30")
            .hasMessageContaining("19:05")
            .hasMessageContaining("只能在票交所日间处理阶段");
    }

    /**
     * 结算截止时点报文超时后必须拒绝，错误信息要带出截止时点和当前时间。
     */
    @Test
    void rejectsMessageAfterSettlementCutoffWithExplicitTime() {
        BusinessWindowService service = serviceAt(
            LocalDateTime.of(2026, 11, 25, 18, 5)
        );

        assertThatThrownBy(() ->
            service.validate("NES.007.001", new ParsedXmlMessage())
        )
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("17:00")
            .hasMessageContaining("18:05")
            .hasMessageContaining("只能在结算指令截止时点");
    }

    /**
     * 与时间窗口无关的报文不受日间窗口和截止时点限制。
     */
    @Test
    void ignoresNonWindowMessageOutsideDaytime() {
        BusinessWindowService service = serviceAt(
            LocalDateTime.of(2026, 11, 25, 23, 30)
        );

        assertThatCode(() ->
            service.validate("CCM.001.002", new ParsedXmlMessage())
        ).doesNotThrowAnyException();
    }

    /**
     * CIM.023.001 超出日间处理窗口时必须拒绝，并提示实际窗口和当前时间。
     */
    @Test
    void rejectsCim023OutsideDaytimeWindow() {
        BusinessWindowService service = serviceAt(
            LocalDateTime.of(2026, 11, 25, 19, 10),
            "SS00"
        );

        assertThatThrownBy(() ->
            service.validate("CIM.023.001", new ParsedXmlMessage())
        )
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("08:00-17:30")
            .hasMessageContaining("19:10")
            .hasMessageContaining("CIM.023.001");
    }

    /**
     * CIM.023.001 在日终阶段（SS01）发起时必须拒绝，即使处于日间时间窗内。
     */
    @Test
    void rejectsCim023DuringDayEndStage() {
        BusinessWindowService service = serviceAt(
            LocalDateTime.of(2026, 11, 25, 10, 30),
            "SS01"
        );

        assertThatThrownBy(() ->
            service.validate("CIM.023.001", new ParsedXmlMessage())
        )
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("SS00")
            .hasMessageContaining("SS01");
    }

    private BusinessWindowService serviceAt(LocalDateTime now) {
        return serviceAt(now, "SS00");
    }

    private BusinessWindowService serviceAt(LocalDateTime now, String systemStatus) {
        Clock clock = Clock.fixed(now.atZone(ZONE).toInstant(), ZONE);
        BusinessDateService dateService = mock(BusinessDateService.class);
        when(dateService.currentStatus()).thenReturn(systemStatus);
        BusinessWindowPolicy policy = mock(BusinessWindowPolicy.class);
        when(policy.getDaytimeStart()).thenReturn(LocalTime.of(8, 0));
        when(policy.getDaytimeEnd()).thenReturn(LocalTime.of(17, 30));
        when(policy.daytimeWindowText()).thenReturn("08:00-17:30");
        when(policy.getSettlementCutoff()).thenReturn(LocalTime.of(17, 0));
        when(policy.cutoffFor("NES.007.001")).thenReturn(LocalTime.of(17, 0));
        return new BusinessWindowService(
            dateService,
            mock(BusinessDateProvider.class),
            mock(BusinessCalendarService.class),
            policy,
            clock
        );
    }
}
