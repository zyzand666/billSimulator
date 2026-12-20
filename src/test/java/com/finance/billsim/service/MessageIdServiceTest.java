package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class MessageIdServiceTest {

    @Test
    void buildsThirtyDigitPackageNumberWithDailySequenceAndFixedCheckDigit() {
        InMemorySequenceSource source = new InMemorySequenceSource();
        MessageIdService service = serviceAt("2026-11-12", source);

        assertThat(service.nextBillPackageNo('5', "402461500018"))
            .isEqualTo("540246150001820261112000000010");
        assertThat(service.nextBillPackageNo('6', "402461500018"))
            .isEqualTo("640246150001820261112000000020");
        assertThat(service.nextBillPackageNo('5', "100000000001"))
            .isEqualTo("510000000000120261112000000030");
    }

    @Test
    void resetsDailySequenceWhenBusinessDateChanges() {
        InMemorySequenceSource source = new InMemorySequenceSource();
        AtomicReference<LocalDate> businessDate =
            new AtomicReference<LocalDate>(LocalDate.parse("2026-11-12"));
        MessageIdService service = new MessageIdService(
            source,
            new SimulatorProperties(),
            businessDate::get
        );

        assertThat(service.nextBillPackageNo('5', "100000000001"))
            .isEqualTo("510000000000120261112000000010");
        businessDate.set(LocalDate.parse("2026-11-13"));
        assertThat(service.nextBillPackageNo('5', "100000000001"))
            .isEqualTo("510000000000120261113000000010");
        assertThat(source.values)
            .containsEntry("BILL_PACKAGE_20261112", 1L)
            .containsEntry("BILL_PACKAGE_20261113", 1L);
    }

    @Test
    void generatesMessageIdsFromIndependentSequenceNames() {
        InMemorySequenceSource source = new InMemorySequenceSource();
        MessageIdService service = serviceAt("2026-11-12", source);

        assertThat(service.nextExchangeMessageId()).endsWith("202611120000000001");
        assertThat(service.nextVirtualBMessageId()).endsWith("202611120000000001");
        assertThat(service.nextParticipantAMessageId()).endsWith("202611120000000001");
        assertThat(source.values)
            .containsEntry("EXCHANGE_MESSAGE", 1L)
            .containsEntry("VIRTUAL_B_MESSAGE", 1L)
            .containsEntry("PARTICIPANT_A_MESSAGE", 1L);
    }

    private MessageIdService serviceAt(String businessDate, SequenceSource source) {
        LocalDate date = LocalDate.parse(businessDate);
        return new MessageIdService(source, new SimulatorProperties(), () -> date);
    }

    private static final class InMemorySequenceSource implements SequenceSource {
        private final Map<String, Long> values = new HashMap<String, Long>();

        @Override
        public long next(String sequenceName) {
            Long next = values.getOrDefault(sequenceName, 0L) + 1L;
            values.put(sequenceName, next);
            return next;
        }
    }
}
