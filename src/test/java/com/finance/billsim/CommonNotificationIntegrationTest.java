package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.CommonNotificationService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-common-notification;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class CommonNotificationIntegrationTest {
    @Autowired
    private CommonNotificationService notificationService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void generatesValidatedCim019AndDeduplicatesSameBusinessAction() {
        BillRecord bill = insertBill();
        String idempotencyBase = "freeze-deduplication";

        List<MessageRecord> first = notificationService.notifyBillChange(
            null,
            bill,
            null,
            "AR09",
            "100000",
            "A-NOTICE",
            "ST01",
            "司法冻结",
            null,
            idempotencyBase,
            "100000"
        );
        List<MessageRecord> second = notificationService.notifyBillChange(
            null,
            bill,
            null,
            "AR09",
            "100000",
            "A-NOTICE",
            "ST01",
            "司法冻结",
            null,
            idempotencyBase,
            "100000"
        );

        assertThat(first).hasSize(1);
        assertThat(first.get(0).getMessageCode()).isEqualTo("CIM.019.001");
        assertThat(messageMapper.findById(first.get(0).getId()).getBusinessSubtype())
            .isEqualTo("AR09");
        assertThat(second).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_common_notification",
            Integer.class
        )).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT notification_status FROM sim_common_notification",
            String.class
        )).isEqualTo("GENERATED");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT raw_xml FROM sim_message_payload WHERE message_instance_id = ?",
            String.class,
            first.get(0).getId()
        )).contains(
            "<Rsn>AR09</Rsn>",
            "<AltrnTp>ST01</AltrnTp>"
        );
    }

    private BillRecord insertBill() {
        BillRecord bill = new BillRecord();
        bill.setPackageNo("509000000000120261112000000099");
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(50000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS02");
        bill.setFaceAmount(new BigDecimal("500.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(LocalDate.now().minusDays(20));
        bill.setDueDate(LocalDate.now().plusDays(30));
        bill.setBillStatus("已收票");
        bill.setCirculationFlag("可流通");
        bill.setTransferabilityMark("EM00");
        bill.setRiskStatus("RS00");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("A-NOTICE");
        bill.setCurrentHolderChannelCode("100000");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("A-NOTICE");
        bill.setDrawerChannelCode("100000");
        bill.setAcceptorParticipantCode("100000001");
        bill.setAcceptorParticipantIdentifier("A-NOTICE-ACCEPTOR");
        bill.setAcceptorChannelCode("100000");
        bill.setPayeeParticipantCode("100000001");
        bill.setPayeeParticipantIdentifier("A-NOTICE");
        bill.setPayeeChannelCode("100000");
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        businessMapper.insertBill(bill);
        return businessMapper.findBillById(bill.getId());
    }
}
