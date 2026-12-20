package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.RecourseSettlementRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.SampleRecourseService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-recourse;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class RecourseFlowIntegrationTest {
    private static final String PACKAGE_NO = "500000000000000000000000000099";

    @Autowired
    private SampleRecourseService sampleRecourseService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private RecourseMapper recourseMapper;

    @Autowired
    private DiscountMapper discountMapper;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private ApprovalMapper approvalMapper;

    @Test
    void completesNonDishonorRecourseAndSettlement() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult notice =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC15");

        assertThat(notice.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(messageMapper.findByCorrelationId(notice.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(
                "NES.012.001", "CIM.001.002", "CIM.003.002", "CIM.025.001"
            );
        RecourseRecord recourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                notice.getMessageInstanceId()
            );
        assertThat(recourse.getRecourseStatus()).isEqualTo("NOTIFIED");
        assertThat(recourse.getRecourseAmount()).isEqualByComparingTo("500.00");
        assertThat(businessMapper.findBillById(bill.getId()).getCirculationFlag())
            .isEqualTo("追索中");

        MessageRecord noticeMessage = messageMapper.findById(notice.getMessageInstanceId());
        InboundResult settlement = sampleRecourseService.settlementSample(
            noticeMessage.getMessageId(),
            false
        );
        assertThat(settlement.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(manualApprovalService.pending())
            .anyMatch(row -> bill.getPackageNo().equals(value(row, "package_no"))
                && "RECOURSE".equals(value(row, "business_type")));

        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> bill.getPackageNo().equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        InboundResult decision = manualApprovalService.decide(
            Long.valueOf(String.valueOf(value(pending, "task_id"))),
            true,
            "追索同意清偿"
        );

        assertThat(decision.getStatus()).isEqualTo("COMPLETED");
        RecourseRecord settledRecourse =
            recourseMapper.findRecourseById(recourse.getId());
        assertThat(settledRecourse.getRecourseStatus()).isEqualTo("SETTLED");
        RecourseSettlementRecord completedSettlement =
            recourseMapper.findSettlementByApplicationMessageInstanceId(
                settlement.getMessageInstanceId()
            );
        assertThat(completedSettlement.getSettlementStatus()).isEqualTo("COMPLETED");
        assertThat(completedSettlement.getClearingMessageInstanceId()).isNotNull();
        BillRecord settledBill = businessMapper.findBillById(bill.getId());
        assertThat(settledBill.getBillStatus()).isEqualTo("已结清");
        assertThat(settledBill.getCirculationFlag()).isEqualTo("已结束");
        assertThat(recourseMapper.findResponsibilities(recourse.getId()))
            .anyMatch(item -> "PAID".equals(item.getLiabilityStatus()));
        assertThat(messageMapper.findByCorrelationId(notice.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains(
                "NES.012.001",
                "NES.013.001",
                "CIM.004.002",
                "CAS.001.002"
            );
        // 承兑人本人清偿时，承兑人既不是“其他被追索人”也不是应接收 AR04 的第三方。
        assertThat(messageMapper.findByCorrelationId(notice.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .doesNotContain("CIM.019.001");
    }

    @Test
    void recordsPartialSettlementWithoutClosingRemainingBill() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult notice =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC15");
        InboundResult settlement = sampleRecourseService.settlementSample(
            messageMapper.findById(notice.getMessageInstanceId()).getMessageId(),
            true
        );
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> bill.getPackageNo().equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);

        InboundResult decision = manualApprovalService.decide(
            Long.valueOf(String.valueOf(value(pending, "task_id"))),
            true,
            "部分子票清偿"
        );

        assertThat(decision.getStatus()).isEqualTo("COMPLETED");
        RecourseRecord recourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                notice.getMessageInstanceId()
            );
        assertThat(recourse.getRecourseStatus()).isEqualTo("PARTIALLY_SETTLED");
        RecourseSettlementRecord partial =
            recourseMapper.findSettlementByApplicationMessageInstanceId(
                settlement.getMessageInstanceId()
            );
        assertThat(partial.getSettlementAmount()).isEqualByComparingTo("1.00");
        assertThat(partial.getSettlementStatus()).isEqualTo("PARTIALLY_SETTLED");
        BillRecord remaining = businessMapper.findBillById(bill.getId());
        assertThat(remaining.getBillStatus())
            .isNotEqualTo("已结清");
        assertThat(remaining.getRangeStartNo()).isEqualTo(101L);
        assertThat(remaining.getRangeEndNo()).isEqualTo(50000L);
        assertThat(remaining.getFaceAmount()).isEqualByComparingTo("499.00");
        List<BillRecord> bills = businessMapper.findBillsByPackageNo(
            bill.getPackageNo()
        );
        assertThat(bills).hasSize(2);
        BillRecord settledPart = bills.stream()
            .filter(item -> Long.valueOf(1L).equals(item.getRangeStartNo()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(settledPart.getRangeEndNo()).isEqualTo(100L);
        assertThat(settledPart.getFaceAmount()).isEqualByComparingTo("1.00");
        assertThat(settledPart.getBillStatus()).isEqualTo("已结清");
        assertThat(settledPart.getParentBillId()).isEqualTo(bill.getId());
        // 部分清偿拆票必须记录业务案例，剩余包对话链才能定位拆票步骤和来源区间。
        assertThat(settledPart.getSplitBusinessCaseId()).isNotNull();
        List<MessageRecord> remainingChain =
            messageMapper.findByPackageAndSubrangeCoverage(
                bill.getPackageNo(),
                bill.getId(),
                remaining.getRangeStartNo(),
                remaining.getRangeEndNo()
            );
        assertThat(remainingChain)
            .filteredOn(message -> "NES.013.001".equals(message.getMessageCode()))
            .isNotEmpty()
            .allSatisfy(message -> assertThat(message.getBusinessCaseId())
                .isEqualTo(settledPart.getSplitBusinessCaseId()));
    }

    @Test
    void failedRecourseDvpKeepsBillOpenForNextCandidate() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult notice =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC15");
        InboundResult settlement = sampleRecourseService.settlementSample(
            messageMapper.findById(notice.getMessageInstanceId()).getMessageId(),
            false,
            "ST01",
            "FAILED"
        );
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> bill.getPackageNo().equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);

        InboundResult decision = manualApprovalService.decide(
            Long.valueOf(String.valueOf(value(pending, "task_id"))),
            true,
            "同意但模拟 DVP 失败"
        );

        assertThat(decision.getStatus()).isEqualTo("COMPLETED");
        RecourseRecord recourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                notice.getMessageInstanceId()
            );
        assertThat(recourse.getRecourseStatus()).isEqualTo("CLEARING_FAILED");
        RecourseSettlementRecord failed =
            recourseMapper.findSettlementByApplicationMessageInstanceId(
                settlement.getMessageInstanceId()
            );
        assertThat(failed.getSettlementStatus()).isEqualTo("CLEARING_FAILED");
        assertThat(failed.getFailureCode()).isEqualTo("SF02");
        BillRecord restored = businessMapper.findBillById(bill.getId());
        assertThat(restored.getBillStatus()).isEqualTo("已收票");
        assertThat(restored.getCirculationFlag()).isEqualTo("追索中");
        assertThat(messageMapper.findByCorrelationId(notice.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CAS.001.002");
    }

    @Test
    void nonClosingDebtorSettlementCreatesReRecourseRelationship() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        insertActiveDiscount(bill);
        InboundResult notice =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC15", true);
        RecourseRecord first =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                notice.getMessageInstanceId()
            );
        assertThat(first.getRecourseeIdentifier()).isEqualTo("B-DISCOUNT-INVESTOR");
        InboundResult settlement = sampleRecourseService.settlementSample(
            messageMapper.findById(notice.getMessageInstanceId()).getMessageId(),
            false
        );
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> bill.getPackageNo().equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);

        assertThat(manualApprovalService.decide(
            Long.valueOf(String.valueOf(value(pending, "task_id"))),
            true,
            "非终局债务人全额清偿"
        ).getStatus()).isEqualTo("COMPLETED");

        MessageRecord ar04 = messageMapper.findByBusinessPackageNo(bill.getPackageNo())
            .stream()
            .filter(message -> "CIM.019.001".equals(message.getMessageCode()))
            .filter(message -> "AR04".equals(message.getBusinessSubtype()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(ar04.getReceiverChannelCode()).isEqualTo(bill.getAcceptorChannelCode());
        RecourseSettlementRecord completed = recourseMapper
            .findSettlementByApplicationMessageInstanceId(settlement.getMessageInstanceId());
        String ar04Xml = messageMapper.findPayload(ar04.getId()).getRawXml();
        assertThat(ar04Xml)
            .contains("<Rsn>AR04</Rsn>")
            .contains("<AppBrId>" + completed.getApplicantChannelCode() + "</AppBrId>");

        BillRecord transferred = businessMapper.findBillById(bill.getId());
        assertThat(transferred.getBillStatus()).isEqualTo("已收票");
        assertThat(transferred.getCirculationFlag()).isEqualTo("追索中");
        assertThat(transferred.getCurrentHolderParticipantIdentifier())
            .isEqualTo("B-DISCOUNT-INVESTOR");
        InboundResult reRecourse =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC15", true);
        assertThat(reRecourse.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        RecourseRecord second =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                reRecourse.getMessageInstanceId()
            );
        assertThat(second.getPreviousRecourseId()).isEqualTo(first.getId());
        assertThat(second.getRecourserParticipantCode()).isEqualTo("200000001");
    }

    @Test
    void rejectionRestoresRecourseNotificationState() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult notice =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC15");
        InboundResult settlement = sampleRecourseService.settlementSample(
            messageMapper.findById(notice.getMessageInstanceId()).getMessageId(),
            false
        );
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> bill.getPackageNo().equals(value(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);

        InboundResult decision = manualApprovalService.decide(
            Long.valueOf(String.valueOf(value(pending, "task_id"))),
            false,
            "拒绝清偿"
        );

        assertThat(decision.getStatus()).isEqualTo("REJECTED");
        RecourseRecord recourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                notice.getMessageInstanceId()
            );
        assertThat(recourse.getRecourseStatus()).isEqualTo("NOTIFIED");
        RecourseSettlementRecord rejected =
            recourseMapper.findSettlementByApplicationMessageInstanceId(
                settlement.getMessageInstanceId()
            );
        assertThat(rejected.getSettlementStatus()).isEqualTo("REJECTED");
        BillRecord restored = businessMapper.findBillById(bill.getId());
        assertThat(restored.getBillStatus()).isEqualTo("已收票");
        assertThat(restored.getCirculationFlag()).isEqualTo("追索中");
    }

    @Test
    void judicialFreezeBlocksRecourseUntilReleased() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult frozen = sampleRecourseService.freezeSample(
            bill.getPackageNo(),
            false
        );

        assertThat(frozen.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(frozen.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CIM.019.001");
        assertThat(businessMapper.findBillById(bill.getId()).getFrozenFlag())
            .isEqualTo(1);
        InboundResult rejected = sampleRecourseService.recourseSample(
            bill.getPackageNo(),
            "BC15"
        );
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getResultMessage()).contains("BILL_FROZEN");

        InboundResult released = sampleRecourseService.freezeSample(
            bill.getPackageNo(),
            true
        );
        assertThat(released.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(released.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .contains("CIM.019.001");
        assertThat(businessMapper.findBillById(bill.getId()).getFrozenFlag())
            .isEqualTo(0);
        assertThat(sampleRecourseService.recourseSample(
            bill.getPackageNo(),
            "BC15"
        ).getStatus()).isEqualTo("APPLICATION_ACCEPTED");
    }

    @Test
    void acceptsFopSettlementForRecourse() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult notice =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC15");

        InboundResult accepted = sampleRecourseService.settlementSample(
            messageMapper.findById(notice.getMessageInstanceId()).getMessageId(),
            false,
            "ST02"
        );

        assertThat(accepted.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(accepted.getResultMessage())
            .doesNotContain("SETTLEMENT_MODE_INVALID");
    }

    @Test
    void automaticallySelectsAcceptorWhenRecourseeIsOmitted() {
        BillRecord bill = sampleRecourseService.createEligibleBill();

        InboundResult result = sampleRecourseService.recourseSample(
            bill.getPackageNo(),
            "BC15",
            true
        );

        assertThat(result.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        RecourseRecord recourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                result.getMessageInstanceId()
            );
        assertThat(recourse.getRecourseeIdentifier())
            .isEqualTo(bill.getAcceptorParticipantIdentifier())
            .isEqualTo("200000001");
        assertThat(recourseMapper.findResponsibilities(recourse.getId()))
            .anyMatch(item -> "ACCEPTOR".equals(item.getPartyRole())
                && "NOTIFIED".equals(item.getLiabilityStatus()));
    }

    @Test
    void guaranteeCandidateTakesPriorityOverFallbackAcceptor() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        insertActiveGuarantee(bill);

        InboundResult result = sampleRecourseService.recourseSample(
            bill.getPackageNo(),
            "BC15",
            true
        );

        RecourseRecord recourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                result.getMessageInstanceId()
            );
        assertThat(recourse.getRecourseeIdentifier()).isEqualTo("B-GUARANTOR");
        assertThat(recourseMapper.findResponsibilities(recourse.getId()))
            .anyMatch(item -> "GUARANTOR".equals(item.getPartyRole())
                && "NOTIFIED".equals(item.getLiabilityStatus()));
    }

    @Test
    void acceptedEndorsementCreatesPriorEndorserCandidate() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        insertAcceptedEndorsement(bill);

        InboundResult result = sampleRecourseService.recourseSample(
            bill.getPackageNo(),
            "BC15",
            true
        );

        RecourseRecord recourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                result.getMessageInstanceId()
            );
        assertThat(recourse.getRecourseeIdentifier()).isEqualTo("B-ENDORSER");
        assertThat(recourseMapper.findResponsibilities(recourse.getId()))
            .anyMatch(item -> "ENDORSER".equals(item.getPartyRole())
                && "NOTIFIED".equals(item.getLiabilityStatus()));
    }

    @Test
    void pledgeeCannotBeAutomaticallySelectedAsRecoursee() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        insertActivePledge(bill);

        InboundResult result = sampleRecourseService.recourseSample(
            bill.getPackageNo(),
            "BC15",
            true
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("RECOURSEE_NOT_ELIGIBLE");
    }

    private void insertActiveGuarantee(BillRecord bill) {
        GuaranteeRecord guarantee = new GuaranteeRecord();
        guarantee.setBusinessCaseId(900000L + bill.getId());
        guarantee.setApplicationMessageInstanceId(800000L + bill.getId());
        guarantee.setBillId(bill.getId());
        guarantee.setPackageNo(bill.getPackageNo());
        guarantee.setSubrange("000000000001,000000050000");
        guarantee.setGuaranteeAmount(new BigDecimal("500.00"));
        guarantee.setStandardAmount(new BigDecimal("0.01"));
        guarantee.setGuaranteedPartyChannelCode("100000");
        guarantee.setGuaranteedPartyParticipantCode("100000001");
        guarantee.setGuaranteedPartyParticipantIdentifier("A-CORP");
        guarantee.setGuarantorChannelCode("200000");
        guarantee.setGuarantorParticipantCode("200000001");
        guarantee.setGuarantorParticipantIdentifier("B-GUARANTOR");
        guarantee.setOriginalBillStatus("已收票");
        guarantee.setOriginalCirculationFlag("可流通");
        guarantee.setApplicationStatus("ACTIVE");
        approvalMapper.insertGuarantee(guarantee);
    }

    private void insertAcceptedEndorsement(BillRecord bill) {
        EndorsementRecord endorsement = new EndorsementRecord();
        endorsement.setBusinessCaseId(910000L + bill.getId());
        endorsement.setApplicationMessageInstanceId(810000L + bill.getId());
        endorsement.setBillId(bill.getId());
        endorsement.setPackageNo(bill.getPackageNo());
        endorsement.setSubrange("000000000001,000000050000");
        endorsement.setSubrangeEndNo("000000050000");
        endorsement.setEndorsementAmount(new BigDecimal("500.00"));
        endorsement.setStandardAmount(new BigDecimal("0.01"));
        endorsement.setTransferabilityMark("EM00");
        endorsement.setEndorserParticipantCode("200000001");
        endorsement.setEndorserParticipantIdentifier("B-ENDORSER");
        endorsement.setEndorseeParticipantCode("100000001");
        endorsement.setEndorseeParticipantIdentifier("A-CORP");
        endorsement.setEndorseeChannelCode("100000");
        endorsement.setApplicationStatus("ACCEPTED");
        businessMapper.insertEndorsement(endorsement);
    }

    private void insertActiveDiscount(BillRecord bill) {
        DiscountRecord discount = new DiscountRecord();
        discount.setBusinessCaseId(930000L + bill.getId());
        discount.setApplicationMessageInstanceId(830000L + bill.getId());
        discount.setBillId(bill.getId());
        discount.setPackageNo(bill.getPackageNo());
        discount.setSubrange("000000000001,000000050000");
        discount.setDiscountAmount(new BigDecimal("500.00"));
        discount.setStandardAmount(new BigDecimal("0.01"));
        discount.setBusinessCategory("BC08");
        discount.setDiscountRate(new BigDecimal("0.02"));
        discount.setDiscountInterest(new BigDecimal("10.00"));
        discount.setSettlementMode("ST01");
        discount.setClearingType("CT01");
        discount.setSettlementAmount(new BigDecimal("490.00"));
        discount.setApplicantChannelCode("100000");
        discount.setApplicantParticipantCode("100000001");
        discount.setApplicantParticipantIdentifier("A-CORP");
        discount.setInvestorChannelCode("200000");
        discount.setInvestorParticipantCode("200000001");
        discount.setInvestorParticipantIdentifier("B-DISCOUNT-INVESTOR");
        discount.setOriginalBillStatus("已收票");
        discount.setOriginalCirculationFlag("可流通");
        discount.setOriginalHolderParticipantCode("100000001");
        discount.setOriginalHolderParticipantIdentifier("A-CORP");
        discount.setOriginalHolderChannelCode("100000");
        discount.setBusinessStatus("ACTIVE");
        discount.setSettlementStatus("COMPLETED");
        discountMapper.insertDiscount(discount);
    }

    private void insertActivePledge(BillRecord bill) {
        PledgeRecord pledge = new PledgeRecord();
        pledge.setBusinessCaseId(920000L + bill.getId());
        pledge.setApplicationMessageInstanceId(820000L + bill.getId());
        pledge.setBillId(bill.getId());
        pledge.setPackageNo(bill.getPackageNo());
        pledge.setSubrange("000000000001,000000050000");
        pledge.setPledgeAmount(new BigDecimal("500.00"));
        pledge.setStandardAmount(new BigDecimal("0.01"));
        pledge.setReleasedAmount(BigDecimal.ZERO);
        pledge.setPledgorChannelCode("100000");
        pledge.setPledgorParticipantCode("100000001");
        pledge.setPledgorParticipantIdentifier("A-CORP");
        pledge.setPledgeeChannelCode(bill.getAcceptorChannelCode());
        pledge.setPledgeeParticipantCode(bill.getAcceptorParticipantCode());
        pledge.setPledgeeParticipantIdentifier(
            bill.getAcceptorParticipantIdentifier()
        );
        pledge.setOriginalBillStatus("已收票");
        pledge.setOriginalCirculationFlag("可流通");
        pledge.setApplicationStatus("ACTIVE");
        approvalMapper.insertPledge(pledge);
    }

    private Object value(Map<String, Object> row, String key) {
        return row.get(key) != null ? row.get(key) : row.get(key.toUpperCase());
    }
}
