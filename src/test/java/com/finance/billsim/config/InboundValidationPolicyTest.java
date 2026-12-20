package com.finance.billsim.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.service.RuntimeParameterStore;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InboundValidationPolicyTest {
    private final Map<String, String> values = new HashMap<String, String>();
    private final RuntimeParameterStore store = store(values);

    @Test
    void defaultsToStandardFontOffset() {
        assertThat(policy(15, 0, 5).getFontOffsetPx()).isZero();
    }

    @Test
    void persistsFontOffsetAndClampsToAllowedRange() {
        InboundValidationPolicy policy = policy(15, 0, 5);

        policy.setFontOffsetPx(1);
        assertThat(policy.getFontOffsetPx()).isEqualTo(1);
        assertThat(policy(15, 0, 5).getFontOffsetPx()).isEqualTo(1);

        policy.setFontOffsetPx(9);
        assertThat(policy.getFontOffsetPx()).isEqualTo(3);
        policy.setFontOffsetPx(-9);
        assertThat(policy.getFontOffsetPx()).isEqualTo(-1);
        assertThat(values).containsEntry("display.fontOffsetPx", "-1");
    }

    @Test
    void persistsMonitorIntervalAndRejectsUnknownValues() {
        InboundValidationPolicy policy = policy(15, 0, 5);

        assertThat(policy.getMonitorIntervalSeconds()).isEqualTo(5);

        policy.setMonitorIntervalSeconds(10);
        assertThat(policy.getMonitorIntervalSeconds()).isEqualTo(10);
        assertThat(policy(15, 0, 5).getMonitorIntervalSeconds()).isEqualTo(10);

        policy.setMonitorIntervalSeconds(7);
        assertThat(policy.getMonitorIntervalSeconds()).isEqualTo(5);

        policy.setMonitorIntervalSeconds(30);
        assertThat(policy.getMonitorIntervalSeconds()).isEqualTo(30);
        assertThat(values).containsEntry("display.monitorIntervalSeconds", "30");
    }

    private InboundValidationPolicy policy(
        int tableFontSize,
        int fontOffset,
        int monitorInterval
    ) {
        return new InboundValidationPolicy(
            store,
            false,
            true,
            tableFontSize,
            fontOffset,
            monitorInterval,
            false,
            false
        );
    }

    private RuntimeParameterStore store(Map<String, String> values) {
        RuntimeParameterStore mockStore = mock(RuntimeParameterStore.class);
        when(mockStore.find(anyString())).thenAnswer(invocation ->
            values.get(invocation.getArgument(0).toString())
        );
        doAnswer(invocation -> {
            values.put(
                invocation.getArgument(0).toString(),
                invocation.getArgument(1).toString()
            );
            return null;
        }).when(mockStore).put(anyString(), anyString());
        return mockStore;
    }
}
