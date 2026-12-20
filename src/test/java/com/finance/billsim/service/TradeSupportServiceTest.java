package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import org.junit.jupiter.api.Test;

class TradeSupportServiceTest {

    @Test
    void resolvesReportedExternalSenderWithoutFallingBackToVirtualB() {
        BusinessSubjectMapper subjectMapper = mock(BusinessSubjectMapper.class);
        BranchParticipantRecord branch = new BranchParticipantRecord();
        branch.setBusinessChannelCode("900001");
        branch.setParticipantCode("900001001");
        branch.setSystemBankCode("900000000001");
        branch.setFullNameZh("外部报备测试机构");
        when(subjectMapper.findBranchByParticipantCode("900001001"))
            .thenReturn(branch);
        TradeSupportService service = service(subjectMapper);
        MessageRecord source = source("900001001");

        assertThat(service.senderChannelFor(source)).isEqualTo("900001");

        MessageRecord unresolved = source("900001");
        assertThat(service.senderChannelFor(unresolved)).isEqualTo("900001");
    }

    private TradeSupportService service(BusinessSubjectMapper subjectMapper) {
        return new TradeSupportService(
            new SimulatorProperties(),
            subjectMapper,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null
        );
    }

    private MessageRecord source(String senderParticipantCode) {
        MessageRecord source = new MessageRecord();
        source.setSenderParticipantCode(senderParticipantCode);
        return source;
    }
}
