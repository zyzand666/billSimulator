package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class TransportHeaderFactoryTest {

    private final SimulatorProperties properties = new SimulatorProperties();
    private final TransportHeaderFactory factory = new TransportHeaderFactory(
        Clock.fixed(Instant.parse("2026-11-11T03:30:00Z"), ZoneId.of("Asia/Shanghai")),
        properties,
        () -> LocalDate.parse("2026-11-11")
    );

    @Test
    void usesParticipantTypeForBusinessPartiesAndBlankForExchange() {
        properties.getParticipantA().setChannelCode("100000");
        properties.getParticipantA().setTypeCode("0");
        properties.getParticipantB().setChannelCode("200000");
        properties.getParticipantB().setTypeCode("0");
        properties.setExchangeChannelCode("000000");

        TransportHeader toExchange = factory.outgoing(
            "NES.001.001",
            "10000000000000000001",
            "100000",
            "000000",
            "100000",
            "000000",
            "U"
        );
        TransportHeader betweenParticipants = factory.outgoing(
            "CIM.003.002",
            "00000000000000000002",
            "000000",
            "200000",
            "100000",
            "200000",
            "D"
        );

        assertThat(toExchange.getOriginalSenderType()).isEqualTo("0");
        assertThat(toExchange.getOriginalReceiverType()).isEqualTo(" ");
        assertThat(betweenParticipants.getOriginalSenderType()).isEqualTo("0");
        assertThat(betweenParticipants.getOriginalReceiverType()).isEqualTo("0");
        assertThat(toExchange.getOriginalSendDate()).isEqualTo(LocalDate.parse("2026-11-11"));
    }
}
