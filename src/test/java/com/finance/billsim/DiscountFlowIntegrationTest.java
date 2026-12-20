package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.DiscountMaturityService;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.SampleDiscountService;
import com.finance.billsim.service.ScenarioService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-discount;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class DiscountFlowIntegrationTest {
    private static final String PACKAGE_1 = "500000000000000000000000000001";
    private static final String PACKAGE_2 = "500000000000000000000000000002";
    private static final String PACKAGE_3 = "500000000000000000000000000003";
    private static final String PARTICIPANT_A = "100000001";
    private static final String PARTICIPANT_B = "200000001";

    @Autowired
    private SampleDiscountService sampleDiscountService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private DiscountMapper discountMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private OutboxMapper outboxMapper;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private ScenarioService scenarioService;

    @Autowired
    private DiscountMaturityService discountMaturityService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void splitsPartialDiscountAndKeepsRemainderWithApplicant() {
        BillRecord before = businessMapper.findFirstTransferableBill(PARTICIPANT_A);
        assertThat(before).isNotNull();
        long start = before.getRangeStartNo();
        long end = start + 49;
        assertThat(end).isLessThan(before.getRangeEndNo());

        InboundResult result = sampleDiscountService.discountPartial(
            before.getPackageNo(),
            "BC08",
            end
        );

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        List<BillRecord> rows = businessMapper.findBillsByPackageNo(
            before.getPackageNo()
        );
        assertThat(rows).hasSize(2);
        BillRecord outgoing = rows.stream()
            .filter(row -> row.getRangeStartNo() == start)
            .findFirst()
            .orElseThrow(AssertionError::new);
        BillRecord remainder = rows.stream()
            .filter(row -> row.getRangeStartNo() == end + 1)
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(outgoing.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        assertThat(remainder.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(outgoing.getFaceAmount().add(remainder.getFaceAmount()))
            .isEqualByComparingTo(before.getFaceAmount());

        // 样例利息必须按 2% 年利率和 30/360 期限计算，不能写死；实付金额 = 贴现金额 - 利息。
        DiscountRecord record =
            discountMapper.findDiscountByBusinessCaseId(findBusinessCaseId(result));
        BillRecord discountedBill = businessMapper.findBillById(record.getBillId());
        long days = days360(record.getSettlementDate(), discountedBill.getDueDate());
        BigDecimal expectedInterest = record.getDiscountAmount()
            .multiply(new BigDecimal("0.02"))
            .multiply(BigDecimal.valueOf(days))
            .divide(BigDecimal.valueOf(360), 2, java.math.RoundingMode.HALF_UP);
        assertThat(record.getDiscountInterest()).isEqualByComparingTo(expectedInterest);
        assertThat(record.getSettlementAmount()).isEqualByComparingTo(
            record.getDiscountAmount().subtract(expectedInterest)
        );
    }

    /**
     * 按 30/360 规则计算日期差，作为样例计息公式的独立校验口径。
     *
     * @param from 起始日期。
     * @param to 结束日期。
     *
     * @return 返回折算天数。
     */
    private static long days360(LocalDate from, LocalDate to) {
        long fromDays = from.getYear() * 360L + from.getMonthValue() * 30L
            + Math.min(from.getDayOfMonth(), 30);
        long toDays = to.getYear() * 360L + to.getMonthValue() * 30L
            + Math.min(to.getDayOfMonth(), 30);
        return toDays - fromDays;
    }

    @Test
    void completesBuyoutDiscountAndTransfersHolderToInvestor() {
        InboundResult result = sampleDiscountService.discount(PACKAGE_1, "BC08", false);

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("accepted");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        assertThat(bill.getCirculationFlag()).isEqualTo("可流通");
        DiscountRecord discount =
            discountMapper.findDiscountByBusinessCaseId(findBusinessCaseId(result));
        assertThat(discount.getBusinessCategory()).isEqualTo("BC08");
        assertThat(discount.getBusinessStatus()).isEqualTo("ACTIVE");
        assertThat(discount.getSettlementStatus()).isEqualTo("SUCCEEDED");
        assertThat(discount.getSettlementResultCode()).isEqualTo("R20");
        assertThat(discount.getClearingOrderNo()).isNotBlank();

        List<MessageRecord> messages =
            messageMapper.findByCorrelationId(result.getTraceId());
        assertThat(messages).hasSize(9);
        MessageRecord settlementNotice = messages.stream()
            .filter(message -> "CAS.001.002".equals(message.getMessageCode()))
            .filter(message -> "EX_TO_A".equals(message.getLogicalDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String settlementXml =
            messageMapper.findPayload(settlementNotice.getId()).getRawXml();
        assertThat(settlementXml)
            .contains("<StlTp>RE4011</StlTp>")
            .contains("<SetMode>ST02</SetMode>")
            .contains("<StlRlt>R20</StlRlt>")
            .doesNotContain("<SetAmt");
        assertThat(outboxMapper.findDue(LocalDateTime.now().plusDays(1), 100))
            .anyMatch(outbox ->
                settlementNotice.getId().equals(outbox.getMessageInstanceId())
                    && "PENDING".equals(outbox.getSendStatus())
                    && "100000001".equals(outbox.getTargetParticipantCode())
            );
    }

    @Test
    void persistsPostDiscountRecoveryPartiesFromExtensions() {
        InboundResult result = sampleDiscountService.discount(
            PACKAGE_1,
            "BC08",
            false,
            "ST01",
            "200000",
            "200000"
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        DiscountRecord discount =
            discountMapper.findDiscountByBusinessCaseId(findBusinessCaseId(result));
        assertThat(discount.getGuaranteeEnhancerParticipantCode())
            .isEqualTo(PARTICIPANT_B);
        assertThat(discount.getGuaranteeEnhancerParticipantIdentifier())
            .isEqualTo("B-GUARANTEE-ENHANCER");
        assertThat(discount.getDiscountGuarantorParticipantCode())
            .isEqualTo(PARTICIPANT_B);
        assertThat(discount.getDiscountGuarantorParticipantIdentifier())
            .isEqualTo("B-DISCOUNT-GUARANTOR");
    }

    @Test
    void persistsDvpSettlementModeAndCompletesDiscount() {
        InboundResult result = sampleDiscountService.discount(
            PACKAGE_3,
            "BC08",
            false,
            "ST01"
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        DiscountRecord discount =
            discountMapper.findDiscountByBusinessCaseId(findBusinessCaseId(result));
        assertThat(discount.getSettlementMode()).isEqualTo("ST01");
        // 样例利息按 2% 年利率和 30/360 期限从票据到期日计算，实付金额必须等于贴现票面金额减利息；
        // 不写死具体金额，避免测试随系统日期漂移。
        assertThat(discount.getDiscountInterest().signum()).isPositive();
        assertThat(discount.getSettlementAmount()).isEqualByComparingTo(
            discount.getDiscountAmount().subtract(discount.getDiscountInterest())
        );
        assertThat(discount.getSettlementStatus()).isEqualTo("SUCCEEDED");
        assertThat(discount.getSettlementResultCode()).isEqualTo("R20");
        assertThat(businessMapper.findBillByPackageNo(PACKAGE_3)
            .getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);

        MessageRecord settlementNotice =
            messageMapper.findByCorrelationId(result.getTraceId()).stream()
                .filter(message -> "CAS.001.002".equals(message.getMessageCode()))
                .filter(message -> "EX_TO_A".equals(message.getLogicalDirection()))
                .findFirst()
                .orElseThrow(AssertionError::new);
        String settlementXml =
            messageMapper.findPayload(settlementNotice.getId()).getRawXml();
        String settlementText = discount.getSettlementAmount()
            .setScale(2, java.math.RoundingMode.HALF_UP)
            .toPlainString();
        String interestText = discount.getDiscountInterest()
            .setScale(2, java.math.RoundingMode.HALF_UP)
            .toPlainString();
        assertThat(settlementXml)
            .contains("<StlTp>RE4011</StlTp>")
            .contains("<SetMode>ST01</SetMode>")
            .contains("<SetAmt Ccy=\"CNY\">" + settlementText + "</SetAmt>")
            .contains("<PayInt Ccy=\"CNY\">" + interestText + "</PayInt>")
            .contains("<StlRlt>R20</StlRlt>");
    }

    @Test
    void completesRepoDiscountAndRedemption() {
        InboundResult discount = sampleDiscountService.discount(PACKAGE_2, "BC09", false);
        assertThat(discount.getStatus())
            .as(discount.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(discountMapper.findDiscountByBusinessCaseId(
            findBusinessCaseId(discount)
        ).getSettlementResultCode()).isEqualTo("R20");
        BillRecord repo = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(repo.getCirculationFlag()).isEqualTo("待赎回");
        assertThat(repo.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        MessageRecord settlementNotice =
            messageMapper.findByCorrelationId(discount.getTraceId()).stream()
                .filter(message -> "CAS.001.002".equals(message.getMessageCode()))
                .filter(message -> "EX_TO_A".equals(message.getLogicalDirection()))
                .findFirst()
                .orElseThrow(AssertionError::new);
        assertThat(messageMapper.findPayload(settlementNotice.getId()).getRawXml())
            .contains("<StlTp>RE4021</StlTp>")
            .contains("<StlRlt>R20</StlRlt>");

        openRepoRedemptionWindow(PACKAGE_2);
        InboundResult redemptionApplication = sampleDiscountService.redeem(PACKAGE_2);
        assertThat(redemptionApplication.getStatus())
            .as(redemptionApplication.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> PACKAGE_2.equals(rowValue(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(rowValue(pending, "task_id")));
        InboundResult redemption = manualApprovalService.decide(
            taskId,
            true,
            "同机构回购赎回人工签收"
        );

        assertThat(redemption.getStatus()).isEqualTo("COMPLETED");
        assertThat(redemption.getResultMessage()).contains("manual approval accepted");
        BillRecord redeemed = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(redeemed.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(redeemed.getCirculationFlag()).isEqualTo("可流通");
        DiscountRecord discountRecord =
            discountMapper.findDiscountByBusinessCaseId(findBusinessCaseId(discount));
        assertThat(discountRecord.getBusinessStatus()).isEqualTo("REDEEMED");
    }

    @Test
    void rejectsDiscountByScenarioAndRestoresBill() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("discount-auto-reject");
        rule.setBusinessType("DISCOUNT");
        rule.setAction("AUTO_REJECT");
        rule.setDelaySeconds(0);
        scenarioService.create(rule);

        InboundResult result = sampleDiscountService.discount(PACKAGE_1, "BC08", false);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getResultMessage()).contains("rejected");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        assertThat(bill.getCirculationFlag()).isEqualTo("可流通");
    }

    @Test
    void completesSameParticipantDiscountThroughManualApproval() {
        InboundResult application = sampleDiscountService.discount(
            PACKAGE_2,
            "BC08",
            true,
            "ST01"
        );
        assertThat(application.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> PACKAGE_2.equals(rowValue(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(rowValue(pending, "task_id")));

        InboundResult decision = manualApprovalService.decide(
            taskId,
            true,
            "同机构贴现人工签收"
        );

        assertThat(decision.getStatus()).isEqualTo("COMPLETED");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(bill.getCurrentHolderParticipantIdentifier())
            .isEqualTo("A-DISCOUNT-INVESTOR");
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_A);
        DiscountRecord discount =
            discountMapper.findDiscountByBusinessCaseId(findBusinessCaseId(decision));
        assertThat(discount.getSettlementMode()).isEqualTo("ST01");
        assertThat(discount.getSettlementResultCode()).isEqualTo("R20");
        assertThat(messageMapper.findByCorrelationId(decision.getTraceId()))
            .filteredOn(message -> "CAS.001.002".equals(message.getMessageCode()))
            .hasSize(1);
    }

    @Test
    void rejectsRepoRedemptionAndKeepsBillPending() {
        InboundResult discount = sampleDiscountService.discount(PACKAGE_2, "BC09", false);
        assertThat(discount.getStatus())
            .as(discount.getResultMessage())
            .isEqualTo("COMPLETED");
        openRepoRedemptionWindow(PACKAGE_2);
        InboundResult redemption = sampleDiscountService.redeem(PACKAGE_2);
        assertThat(redemption.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        Map<String, Object> pending = manualApprovalService.pending().stream()
            .filter(row -> PACKAGE_2.equals(rowValue(row, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(rowValue(pending, "task_id")));

        InboundResult decision = manualApprovalService.decide(
            taskId,
            false,
            "拒绝回购赎回"
        );

        assertThat(decision.getStatus()).isEqualTo("REJECTED");
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_2);
        assertThat(bill.getCirculationFlag()).isEqualTo("待赎回");
        assertThat(bill.getCurrentHolderParticipantCode()).isEqualTo(PARTICIPANT_B);
        assertThat(discountMapper.findDiscountByBusinessCaseId(
            findBusinessCaseId(discount)
        ).getBusinessStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void releasesRepoDiscountAfterRedemptionDeadline() {
        BillRecord bill = businessMapper.findBillByPackageNo(PACKAGE_1);
        int updated = businessMapper.updateBillState(
            bill.getId(),
            "已收票",
            "待赎回",
            bill.getTransferabilityMark(),
            PARTICIPANT_B,
            "B-DISCOUNT-INVESTOR",
            "200000",
            bill.getVersionNo()
        );
        assertThat(updated).isEqualTo(1);

        DiscountRecord discount = new DiscountRecord();
        discount.setBusinessCaseId(999001L);
        discount.setApplicationMessageInstanceId(999002L);
        discount.setBillId(bill.getId());
        discount.setPackageNo(PACKAGE_1);
        discount.setSubrange("000000000001,000000000010");
        discount.setDiscountAmount(new BigDecimal("1000.00"));
        discount.setStandardAmount(new BigDecimal("100.00"));
        discount.setBusinessCategory("BC09");
        discount.setDiscountRate(new BigDecimal("0.02"));
        discount.setDiscountInterest(new BigDecimal("10.00"));
        discount.setRedemptionOpenDate(LocalDate.now().minusDays(10));
        discount.setRedemptionDueDate(LocalDate.now().minusDays(1));
        discount.setTransferabilityMark("EM00");
        discount.setApplicantChannelCode("100000");
        discount.setApplicantParticipantCode(PARTICIPANT_A);
        discount.setApplicantParticipantIdentifier("A-CORP");
        discount.setInvestorChannelCode("200000");
        discount.setInvestorParticipantCode(PARTICIPANT_B);
        discount.setInvestorParticipantIdentifier("B-DISCOUNT-INVESTOR");
        discount.setOriginalBillStatus("已收票");
        discount.setOriginalCirculationFlag("可流通");
        discount.setOriginalHolderParticipantCode(PARTICIPANT_A);
        discount.setOriginalHolderParticipantIdentifier("A-CORP");
        discount.setOriginalHolderChannelCode("100000");
        discount.setBusinessStatus("ACTIVE");
        discountMapper.insertDiscount(discount);

        discountMaturityService.releaseOverdueRepoDiscounts();

        BillRecord released = businessMapper.findBillByPackageNo(PACKAGE_1);
        assertThat(released.getCirculationFlag()).isEqualTo("可流通");
        assertThat(discountMapper.findDiscountById(discount.getId()).getBusinessStatus())
            .isEqualTo("OVERDUE");
    }

    private void openRepoRedemptionWindow(String packageNo) {
        // 票交所口径要求回购赎回申请日必须为业务当前日期；样例按申请日次日开放，
        // 测试通过把开放日调整到当前业务日来模拟赎回窗口已到。
        jdbcTemplate.update(
            "UPDATE sim_discount SET redemption_open_date = ? WHERE package_no = ?",
            java.sql.Date.valueOf(LocalDate.now()),
            packageNo
        );
    }

    private Long findBusinessCaseId(InboundResult result) {
        return messageMapper.findById(result.getMessageInstanceId()).getBusinessCaseId();
    }

    private Object rowValue(Map<String, Object> row, String name) {
        Object value = row.get(name);
        return value != null ? value : row.get(name.toUpperCase());
    }
}
