package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class ApprovalPolicyServiceTest {

    @Test
    void defaultAutoAcceptAlsoAppliesToSameInstitutionResponses() {
        SimulationMapper mapper = mock(SimulationMapper.class);
        when(mapper.findMatchingScenarioRule(
            anyString(),
            anyString(),
            anyString(),
            any(BigDecimal.class)
        )).thenReturn(null);
        when(mapper.findApprovalTaskByBusinessCase(11L)).thenReturn(null);
        SimulatorProperties properties = new SimulatorProperties();
        properties.getParticipantA().setChannelCode("100000");
        properties.setDefaultResponseAutoAccept(true);
        ApprovalPolicyService service = new ApprovalPolicyService(
            mapper,
            properties,
            Clock.fixed(Instant.parse("2026-11-12T01:00:00Z"), ZoneId.of("Asia/Shanghai"))
        );

        ApprovalDecision decision = service.plan(
            source(),
            request(),
            "COLLECTION",
            businessCase(),
            "100000",
            true
        );

        assertThat(decision.isImmediate()).isTrue();
        assertThat(decision.isAccepted()).isTrue();
        assertThat(decision.getReason()).isEqualTo("AUTO_ACCEPT");
        verify(mapper).insertApprovalTask(any());
    }

    @Test
    void disablingGlobalDefaultRestoresManualSameInstitutionResponse() {
        SimulationMapper mapper = mock(SimulationMapper.class);
        when(mapper.findMatchingScenarioRule(
            anyString(),
            anyString(),
            anyString(),
            any(BigDecimal.class)
        )).thenReturn(null);
        when(mapper.findApprovalTaskByBusinessCase(11L)).thenReturn(null);
        SimulatorProperties properties = new SimulatorProperties();
        properties.getParticipantA().setChannelCode("100000");
        properties.setDefaultResponseAutoAccept(false);
        ApprovalPolicyService service = new ApprovalPolicyService(
            mapper,
            properties,
            Clock.systemDefaultZone()
        );

        ApprovalDecision decision = service.plan(
            source(),
            request(),
            "COLLECTION",
            businessCase(),
            "100000",
            true
        );

        assertThat(decision.isImmediate()).isFalse();
        assertThat(decision.getReason()).isEqualTo("MANUAL");
    }

    @Test
    void globalAutoRespondSwitchForcesManualResponse() {
        SimulationMapper mapper = mock(SimulationMapper.class);
        ScenarioRuleRecord globalRule = new ScenarioRuleRecord();
        globalRule.setRuleName(ResponsePolicyService.GLOBAL_RULE_NAME);
        globalRule.setAction("MANUAL");
        globalRule.setEnabled(1);
        when(mapper.findScenarioRuleByName(ResponsePolicyService.GLOBAL_RULE_NAME))
            .thenReturn(globalRule);
        when(mapper.findApprovalTaskByBusinessCase(11L)).thenReturn(null);
        SimulatorProperties properties = new SimulatorProperties();
        properties.getParticipantA().setChannelCode("100000");
        properties.setDefaultResponseAutoAccept(true);
        ApprovalPolicyService service = new ApprovalPolicyService(
            mapper,
            properties,
            Clock.systemDefaultZone()
        );

        ApprovalDecision decision = service.plan(
            source(),
            request(),
            "COLLECTION",
            businessCase(),
            "200000",
            false
        );

        assertThat(decision.isImmediate()).isFalse();
        assertThat(decision.getReason()).isEqualTo("MANUAL");
        assertThat(decision.getTask().getAction()).isEqualTo("MANUAL");
        assertThat(decision.getTask().getActionStatus()).isEqualTo("PENDING");
    }

    @Test
    void externalDynamicChannelSameInstitutionWaitsForExternalResponse() {
        SimulationMapper mapper = mock(SimulationMapper.class);
        SimulatorProperties properties = new SimulatorProperties();
        properties.getParticipantA().setChannelCode("100000");
        properties.setDefaultResponseAutoAccept(true);
        ApprovalPolicyService service = new ApprovalPolicyService(
            mapper,
            properties,
            Clock.systemDefaultZone()
        );

        ApprovalDecision decision = service.plan(
            source(),
            request(),
            "ENDORSEMENT",
            businessCase(),
            "109991",
            true
        );

        assertThat(decision.isImmediate()).isFalse();
        assertThat(decision.isAccepted()).isFalse();
        assertThat(decision.getReason()).isEqualTo("EXTERNAL_WAIT");
        assertThat(decision.getTask()).isNull();
    }

    private MessageRecord source() {
        MessageRecord source = new MessageRecord();
        source.setId(1L);
        source.setMessageCode("NES.003.001");
        return source;
    }

    private ParsedXmlMessage request() {
        ParsedXmlMessage request = new ParsedXmlMessage();
        request.setPackageAmount(new BigDecimal("100.00"));
        return request;
    }

    private BusinessCaseRecord businessCase() {
        BusinessCaseRecord businessCase = new BusinessCaseRecord();
        businessCase.setId(11L);
        return businessCase;
    }
}
