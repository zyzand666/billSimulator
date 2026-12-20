package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.RecourseHistoryMapper;
import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class RecourseResponsibilityServiceTest {

    @Test
    void excludesOtherGuarantorsForTheSameDebtor() {
        RecourseHistoryMapper mapper = mock(RecourseHistoryMapper.class);
        BillRecord bill = new BillRecord();
        bill.setId(1001L);
        bill.setAcceptorChannelCode("300000");
        bill.setAcceptorParticipantCode("300000001");
        bill.setAcceptorParticipantIdentifier("ACCEPTOR");
        bill.setDrawerChannelCode("100000");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("DRAWER");

        GuaranteeRecord first = guarantee(
            "200000001", "GUARANTOR-1", "300000001", "DEBTOR"
        );
        GuaranteeRecord second = guarantee(
            "200000001", "GUARANTOR-2", "300000001", "DEBTOR"
        );
        when(mapper.findActiveGuarantees(bill.getId()))
            .thenReturn(Arrays.asList(first, second));
        when(mapper.findActivePledge(bill.getId())).thenReturn(null);
        when(mapper.findAcceptedEndorsements(bill.getId()))
            .thenReturn(Collections.emptyList());
        when(mapper.findBillPartyRoles(bill.getId()))
            .thenReturn(Collections.emptyList());

        RecourseResponsibilityService service =
            new RecourseResponsibilityService(mapper, new SimulatorProperties());
        RecourseResponsibilityService.Resolution resolution = service.resolve(
            bill,
            "200000001",
            "GUARANTOR-1",
            null
        );

        assertThat(resolution.getSelected().getIdentifier()).isEqualTo("DEBTOR");
        assertThat(resolution.getCandidates())
            .extracting(item -> item.getIdentifier())
            .contains("DEBTOR")
            .doesNotContain("GUARANTOR-2");
    }

    @Test
    void ordersPostDiscountRecoveryPartiesBeforePriorEndorser() {
        RecourseHistoryMapper mapper = mock(RecourseHistoryMapper.class);
        BillRecord bill = baseBill();
        DiscountRecord discount = postDiscount();
        EndorsementRecord endorsement = new EndorsementRecord();
        endorsement.setId(501L);
        endorsement.setEndorserParticipantCode("400000001");
        endorsement.setEndorserParticipantIdentifier("PRIOR-ENDORSER");
        when(mapper.findActiveGuarantees(bill.getId()))
            .thenReturn(Collections.emptyList());
        when(mapper.findActivePledge(bill.getId())).thenReturn(null);
        when(mapper.findAcceptedEndorsements(bill.getId()))
            .thenReturn(Arrays.asList(endorsement));
        when(mapper.findBillPartyRoles(bill.getId()))
            .thenReturn(Collections.emptyList());
        when(mapper.findLatestDiscountForBill(bill.getId())).thenReturn(discount);
        when(mapper.findRecoursesForApplicant(bill.getId(), "100000001"))
            .thenReturn(Collections.emptyList());

        RecourseResponsibilityService.Resolution resolution =
            new RecourseResponsibilityService(
                mapper,
                configuredProperties()
            ).resolve(bill, "100000001", "A-CORP", null);

        assertThat(resolution.getSelected().getPartyRole())
            .isEqualTo("GUARANTEE_ENHANCER");
        assertThat(resolution.getCandidates())
            .extracting(item -> item.getPartyRole())
            .containsSubsequence(
                "GUARANTEE_ENHANCER",
                "DISCOUNT_INSTITUTION",
                "DISCOUNT_GUARANTOR",
                "ENDORSER",
                "ACCEPTOR"
            );
    }

    @Test
    void skipsPostDiscountPartyWhoseDvpAlreadyFailed() {
        RecourseHistoryMapper mapper = mock(RecourseHistoryMapper.class);
        BillRecord bill = baseBill();
        DiscountRecord discount = postDiscount();
        RecourseRecord failed = new RecourseRecord();
        failed.setRecourseeParticipantCode("200000001");
        failed.setRecourseeIdentifier("B-GUARANTEE-ENHANCER");
        failed.setRecourseStatus("CLEARING_FAILED");
        when(mapper.findActiveGuarantees(bill.getId()))
            .thenReturn(Collections.emptyList());
        when(mapper.findActivePledge(bill.getId())).thenReturn(null);
        when(mapper.findAcceptedEndorsements(bill.getId()))
            .thenReturn(Collections.emptyList());
        when(mapper.findBillPartyRoles(bill.getId()))
            .thenReturn(Collections.emptyList());
        when(mapper.findLatestDiscountForBill(bill.getId())).thenReturn(discount);
        when(mapper.findRecoursesForApplicant(bill.getId(), "100000001"))
            .thenReturn(Arrays.asList(failed));

        RecourseResponsibilityService.Resolution resolution =
            new RecourseResponsibilityService(
                mapper,
                new SimulatorProperties()
            ).resolve(bill, "100000001", "A-CORP", null);

        assertThat(resolution.getSelected().getPartyRole())
            .isEqualTo("DISCOUNT_INSTITUTION");
        assertThat(resolution.getCandidates())
            .extracting(item -> item.getIdentifier())
            .doesNotContain("B-GUARANTEE-ENHANCER");
    }

    private BillRecord baseBill() {
        BillRecord bill = new BillRecord();
        bill.setId(1001L);
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("A-CORP");
        bill.setAcceptorChannelCode("300000");
        bill.setAcceptorParticipantCode("300000001");
        bill.setAcceptorParticipantIdentifier("ACCEPTOR");
        bill.setDrawerChannelCode("100000");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("DRAWER");
        return bill;
    }

    private DiscountRecord postDiscount() {
        DiscountRecord discount = new DiscountRecord();
        discount.setId(88L);
        discount.setInvestorChannelCode("200000");
        discount.setInvestorParticipantCode("200000001");
        discount.setInvestorParticipantIdentifier("B-DISCOUNT-INVESTOR");
        discount.setGuaranteeEnhancerChannelCode("200000");
        discount.setGuaranteeEnhancerParticipantCode("200000001");
        discount.setGuaranteeEnhancerParticipantIdentifier("B-GUARANTEE-ENHANCER");
        discount.setDiscountGuarantorChannelCode("200000");
        discount.setDiscountGuarantorParticipantCode("200000001");
        discount.setDiscountGuarantorParticipantIdentifier("B-DISCOUNT-GUARANTOR");
        return discount;
    }

    private GuaranteeRecord guarantee(
        String guarantorCode,
        String guarantorIdentifier,
        String debtorCode,
        String debtorIdentifier
    ) {
        GuaranteeRecord guarantee = new GuaranteeRecord();
        guarantee.setId((long) (guarantorIdentifier.hashCode() & 0x7fffffff));
        guarantee.setGuarantorParticipantCode(guarantorCode);
        guarantee.setGuarantorParticipantIdentifier(guarantorIdentifier);
        guarantee.setGuarantorChannelCode("200000");
        guarantee.setGuaranteedPartyParticipantCode(debtorCode);
        guarantee.setGuaranteedPartyParticipantIdentifier(debtorIdentifier);
        guarantee.setGuaranteedPartyChannelCode("300000");
        return guarantee;
    }

    private SimulatorProperties configuredProperties() {
        SimulatorProperties properties = new SimulatorProperties();
        properties.getParticipantA().setChannelCode("100000");
        properties.getParticipantA().setParticipantCode("100000001");
        properties.getParticipantB().setChannelCode("200000");
        properties.getParticipantB().setParticipantCode("200000001");
        return properties;
    }
}
