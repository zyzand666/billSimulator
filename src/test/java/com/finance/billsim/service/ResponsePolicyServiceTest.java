package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ResponsePolicyServiceTest {

    @Test
    void exposesOnlyBusinessTypesThatParticipateInDefaultResponse() {
        ResponsePolicyService service = new ResponsePolicyService(
            mock(SimulationMapper.class),
            new SimulatorProperties()
        );

        assertThat(service.list())
            .extracting(ResponsePolicyView::getBusinessType)
            .containsExactly(
                "COLLECTION",
                "ACCEPTANCE",
                "GUARANTEE",
                "PLEDGE",
                "PLEDGE_RELEASE",
                "ENDORSEMENT",
                "DISCOUNT",
                "DISCOUNT_REDEMPTION",
                "TRADE_QUOTE",
                "TRADE_REPO_PLEDGE",
                "TRADE_REPO_BUYOUT",
                "TRADE_CLICK",
                "TRADE_ANONYMOUS",
                "REDISCOUNT_PLEDGE",
                "REDISCOUNT_BUYOUT",
                "PROMPT_PAYMENT",
                "RECOURSE_SETTLEMENT"
            );
    }

    @Test
    void defaultsToAutoRespondWhenGlobalRuleIsMissing() {
        SimulationMapper mapper = mock(SimulationMapper.class);
        when(mapper.findScenarioRuleByName(ResponsePolicyService.GLOBAL_RULE_NAME))
            .thenReturn(null);
        ResponsePolicyService service = new ResponsePolicyService(
            mapper,
            new SimulatorProperties()
        );

        assertThat(service.global().isAutoRespond()).isTrue();
    }

    @Test
    void disablesAutoRespondByInsertingGlobalManualRule() {
        SimulationMapper mapper = mock(SimulationMapper.class);
        when(mapper.findScenarioRuleByName(ResponsePolicyService.GLOBAL_RULE_NAME))
            .thenReturn(null);
        ResponsePolicyService service = new ResponsePolicyService(
            mapper,
            new SimulatorProperties()
        );

        GlobalResponsePolicyView view = service.setAutoRespond(false);

        assertThat(view.isAutoRespond()).isFalse();
        ArgumentCaptor<ScenarioRuleRecord> captor =
            ArgumentCaptor.forClass(ScenarioRuleRecord.class);
        verify(mapper).insertScenarioRule(captor.capture());
        assertThat(captor.getValue().getRuleName())
            .isEqualTo(ResponsePolicyService.GLOBAL_RULE_NAME);
        assertThat(captor.getValue().getBusinessType()).isEqualTo("GLOBAL");
        assertThat(captor.getValue().getAction()).isEqualTo("MANUAL");
        assertThat(captor.getValue().getEnabled()).isEqualTo(1);
        verify(mapper, never()).updateScenarioRulePolicy(any(), any(), any());
    }

    @Test
    void enablesAutoRespondByUpdatingExistingGlobalRule() {
        SimulationMapper mapper = mock(SimulationMapper.class);
        ScenarioRuleRecord existing = new ScenarioRuleRecord();
        existing.setRuleName(ResponsePolicyService.GLOBAL_RULE_NAME);
        existing.setAction("MANUAL");
        existing.setEnabled(1);
        when(mapper.findScenarioRuleByName(ResponsePolicyService.GLOBAL_RULE_NAME))
            .thenReturn(existing);
        ResponsePolicyService service = new ResponsePolicyService(
            mapper,
            new SimulatorProperties()
        );

        GlobalResponsePolicyView view = service.setAutoRespond(true);

        assertThat(view.isAutoRespond()).isTrue();
        verify(mapper).updateScenarioRulePolicy(
            ResponsePolicyService.GLOBAL_RULE_NAME,
            "AUTO_ACCEPT",
            -1000000
        );
    }
}
