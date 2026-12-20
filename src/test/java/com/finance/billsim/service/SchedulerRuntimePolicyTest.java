package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SchedulerRuntimePolicyTest {
    private final Map<String, String> values = new HashMap<String, String>();
    private final RuntimeParameterStore store = store(values);

    @Test
    void usesConfiguredDefaultsWhenNothingPersisted() {
        SchedulerRuntimePolicy policy = policy(false, true);

        assertThat(policy.isDayEndEnabled()).isFalse();
        assertThat(policy.isMaturityPromptEnabled()).isTrue();
        assertThat(values).isEmpty();
    }

    @Test
    void persistsTogglesAndReloadsThem() {
        SchedulerRuntimePolicy policy = policy(false, true);

        policy.setDayEndEnabled(true);
        policy.setMaturityPromptEnabled(false);

        SchedulerRuntimePolicy reloaded = policy(false, true);
        assertThat(reloaded.isDayEndEnabled()).isTrue();
        assertThat(reloaded.isMaturityPromptEnabled()).isFalse();
        assertThat(values)
            .containsEntry("scheduler.day-end.enabled", "true")
            .containsEntry("scheduler.maturity-prompt.enabled", "false");
    }

    private SchedulerRuntimePolicy policy(
        boolean dayEndDefault,
        boolean maturityPromptDefault
    ) {
        return new SchedulerRuntimePolicy(
            store,
            dayEndDefault,
            maturityPromptDefault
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
