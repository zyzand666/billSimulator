package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.FileMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.service.MaturityPromptPaymentService;
import com.finance.billsim.service.SampleApprovalService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-maturity;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class MaturityPromptPaymentIntegrationTest {
    @Autowired
    private MaturityPromptPaymentService maturityService;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private PaymentMapper paymentMapper;

    @Autowired
    private FileMapper fileMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private Clock clock;

    @Test
    void autoInitiatesMaturityPromptForBankAndMerchantBillsAndGeneratesFile() {
        LocalDate businessDate = LocalDate.now(clock);
        BillRecord bank = maturedAcceptedBill(false, businessDate);
        // 让日初文件命中机构 A 的承兑人渠道，同时验证收付款双方 CAS。
        jdbcTemplate.update(
            "UPDATE sim_bill SET acceptor_channel_code = ?, "
                + "acceptor_participant_code = ?, acceptor_participant_identifier = ? "
                + "WHERE package_no = ?",
            properties.getParticipantA().getChannelCode(),
            properties.getParticipantA().getParticipantCode(),
            "A-CORP",
            bank.getPackageNo()
        );
        BillRecord merchant = maturedAcceptedBill(true, businessDate);

        Map<String, Object> result = maturityService.processDueBills(businessDate);
        assertThat((Integer) result.get("processed"))
            .as(String.valueOf(result.get("failures")))
            .isGreaterThanOrEqualTo(2);

        BillRecord bankAfter = businessMapper.findBillByPackageNo(bank.getPackageNo());
        assertThat(bankAfter.getBillStatus()).isEqualTo("已结清");
        assertThat(bankAfter.getSettledFlag()).isEqualTo(1);
        List<String> bankCodes = jdbcTemplate.queryForList(
            "SELECT m.message_code FROM sim_message m "
                + "JOIN sim_payment p ON p.business_case_id = m.business_case_id "
                + "WHERE p.bill_id = ? ORDER BY m.id",
            String.class,
            bank.getId()
        );
        assertThat(bankCodes).doesNotContain("NES.011.001");
        assertThat(bankCodes).doesNotContain("CIM.018.001");
        assertThat(bankCodes).contains("CAS.001.002");
        assertThat(bankCodes.stream().filter("CAS.001.002"::equals).count())
            .isEqualTo(2);

        BillRecord merchantAfter = businessMapper.findBillByPackageNo(
            merchant.getPackageNo()
        );
        assertThat(merchantAfter.getBillStatus()).isEqualTo("已结清");
        List<String> merchantCodes = jdbcTemplate.queryForList(
            "SELECT m.message_code FROM sim_message m "
                + "JOIN sim_payment p ON p.business_case_id = m.business_case_id "
                + "WHERE p.bill_id = ? ORDER BY m.id",
            String.class,
            merchant.getId()
        );
        assertThat(merchantCodes).contains(
            "CIM.018.001",
            "CIM.003.002",
            "CIM.004.002",
            "CIM.001.002",
            "CAS.001.002"
        );
        assertThat(merchantCodes).doesNotContain("NES.011.001");
        Long merchantRootMessageId = jdbcTemplate.queryForObject(
            "SELECT c.root_message_instance_id FROM sim_business_case c "
                + "JOIN sim_payment p ON p.business_case_id = c.id "
                + "WHERE p.bill_id = ?",
            Long.class,
            merchant.getId()
        );
        assertThat(merchantRootMessageId).isNotNull();
        MessageRecord merchantRoot = messageMapper.findById(merchantRootMessageId);
        assertThat(merchantRoot.getMessageCode()).isEqualTo("CIM.018.001");
        assertThat(merchantRoot.getBusinessSubtype()).isEqualTo("NT01");

        List<FileJobRecord> files = fileMapper.findJobs(
            0,
            50,
            businessDate,
            "ACCEPTED_MATURITY_HISTORY",
            null
        );
        assertThat(files).isNotEmpty();
        assertThat(files.get(0).getRecordCount()).isGreaterThan(0);
    }

    @Test
    void repeatedBatchDoesNotCreateSecondPayment() {
        LocalDate businessDate = LocalDate.now(clock);
        BillRecord bill = maturedAcceptedBill(false, businessDate);
        maturityService.processDueBills(businessDate);
        int before = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_payment WHERE bill_id = ?",
            Integer.class,
            bill.getId()
        );

        maturityService.processDueBills(businessDate);
        int after = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_payment WHERE bill_id = ?",
            Integer.class,
            bill.getId()
        );
        assertThat(after).isEqualTo(before).isEqualTo(1);
    }

    private BillRecord maturedAcceptedBill(boolean merchant, LocalDate businessDate) {
        BillRecord bill = sampleApprovalService.issueAcceptedBill(false);
        assertThat(sampleApprovalService.collect(bill.getPackageNo()).getStatus())
            .isEqualTo("COMPLETED");
        if (merchant) {
            jdbcTemplate.update(
                "UPDATE sim_bill SET bill_type = 'AC02' WHERE package_no = ?",
                bill.getPackageNo()
            );
        }
        paymentMapper.prepareMaturedBill(bill.getPackageNo(), businessDate);
        return businessMapper.findBillByPackageNo(bill.getPackageNo());
    }
}
