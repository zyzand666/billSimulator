package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.DiscountLedgerRecord;
import com.finance.billsim.domain.DiscountLedgerSummary;
import com.finance.billsim.service.DiscountLedgerService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.SampleDiscountService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-discount-ledger;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class DiscountLedgerIntegrationTest {
    private static final String PACKAGE_NO = "500000000000000000000000000001";

    @Autowired
    private SampleDiscountService sampleDiscountService;

    @Autowired
    private DiscountLedgerService ledgerService;

    @Test
    void pagesSummarizesAndLoadsDiscountDetail() {
        InboundResult result =
            sampleDiscountService.discount(PACKAGE_NO, "BC08", false);
        assertThat(result.getStatus()).isEqualTo("COMPLETED");

        Map<String, Object> page = ledgerService.page(
            0,
            20,
            LocalDate.now().minusDays(1),
            LocalDate.now().plusDays(1),
            "BC08",
            "ACTIVE",
            PACKAGE_NO.substring(20),
            1L,
            100L,
            "100000001",
            "200000001",
            ""
        );
        assertThat(page.get("total")).isEqualTo(1L);
        List<?> items = (List<?>) page.get("items");
        assertThat(items).hasSize(1);
        DiscountLedgerRecord record = (DiscountLedgerRecord) items.get(0);
        assertThat(record.getPackageNo()).isEqualTo(PACKAGE_NO);
        assertThat(record.getMessageId()).isNotBlank();
        assertThat(record.getSettlementStatus()).isEqualTo("SUCCEEDED");

        DiscountLedgerSummary summary = ledgerService.summary(
            LocalDate.now().minusDays(1),
            LocalDate.now().plusDays(1),
            "BC08",
            "ACTIVE",
            PACKAGE_NO.substring(20),
            1L,
            100L,
            "100000001",
            "200000001",
            ""
        );
        assertThat(summary.getTotalCount()).isEqualTo(1L);
        assertThat(summary.getBuyoutCount()).isEqualTo(1L);
        assertThat(summary.getSettlementSucceededCount()).isEqualTo(1L);
        assertThat(summary.getTotalDiscountAmount()).isEqualByComparingTo("10000.00");

        Map<String, Object> detail = ledgerService.detail(record.getId());
        assertThat(detail.get("discount")).isNotNull();
        assertThat(detail.get("message")).isNotNull();
        assertThat((List<?>) detail.get("conversation")).hasSize(9);
    }
}
