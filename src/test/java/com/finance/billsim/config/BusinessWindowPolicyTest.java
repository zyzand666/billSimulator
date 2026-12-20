package com.finance.billsim.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.RuntimeParameterStore;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class BusinessWindowPolicyTest {

    /**
     * 未保存参数时使用配置默认值，缺失参数不报错。
     */
    @Test
    void usesConfiguredDefaultsWhenDatabaseIsEmpty() {
        RuntimeParameterStore store = mock(RuntimeParameterStore.class);
        when(store.find(anyString())).thenReturn(null);

        BusinessWindowPolicy policy = new BusinessWindowPolicy(
            store,
            "08:00",
            "17:30",
            "17:00"
        );

        assertThat(policy.getDaytimeStart()).isEqualTo(LocalTime.of(8, 0));
        assertThat(policy.getDaytimeEnd()).isEqualTo(LocalTime.of(17, 30));
        assertThat(policy.getSettlementCutoff()).isEqualTo(LocalTime.of(17, 0));
        assertThat(policy.daytimeWindowText()).isEqualTo("08:00-17:30");
    }

    /**
     * 保存日间窗口时写成一个参数键，并在内存中同时更新开始和结束时间。
     */
    @Test
    void persistsDaytimeWindowAsSingleParameter() {
        RuntimeParameterStore store = mock(RuntimeParameterStore.class);
        when(store.find(anyString())).thenReturn(null);
        BusinessWindowPolicy policy = new BusinessWindowPolicy(
            store,
            "08:00",
            "17:30",
            "17:00"
        );

        policy.setDaytimeWindow(LocalTime.of(9, 0), LocalTime.of(18, 0));

        verify(store).put("business.window.daytime", "09:00-18:00");
        assertThat(policy.daytimeWindowText()).isEqualTo("09:00-18:00");
    }

    /**
     * 开始时间不早于结束时间时必须拒绝，且不得写入数据库。
     */
    @Test
    void rejectsInvalidDaytimeWindowBeforePersisting() {
        RuntimeParameterStore store = mock(RuntimeParameterStore.class);
        when(store.find(anyString())).thenReturn(null);
        BusinessWindowPolicy policy = new BusinessWindowPolicy(
            store,
            "08:00",
            "17:30",
            "17:00"
        );

        assertThatThrownBy(() ->
            policy.setDaytimeWindow(LocalTime.of(18, 0), LocalTime.of(9, 0))
        )
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("必须早于");

        verify(store, never()).put(anyString(), anyString());
    }

    /**
     * 结算截止时点按报文编号覆盖优先，未覆盖时回退到页面默认值。
     */
    @Test
    void cutoffPrefersPerMessageOverride() {
        RuntimeParameterStore store = mock(RuntimeParameterStore.class);
        when(store.find("business.window.daytime")).thenReturn(null);
        when(store.find("business.window.cutoff")).thenReturn(null);
        when(store.find("business.window.cutoff.NES.007.001"))
            .thenReturn("15:30");
        BusinessWindowPolicy policy = new BusinessWindowPolicy(
            store,
            "08:00",
            "17:30",
            "17:00"
        );

        assertThat(policy.cutoffFor("NES.007.001"))
            .isEqualTo(LocalTime.of(15, 30));
        assertThat(policy.cutoffFor("NES.011.001"))
            .isEqualTo(LocalTime.of(17, 0));
    }
}
