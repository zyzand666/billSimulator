package com.finance.billsim.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.service.RuntimeParameterStore;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class TransportHeaderCodecTest {

    private final TransportHeaderCodec codec = strictCodec();

    @Test
    void assemblesAndParsesA191ByteHeader() {
        TransportHeader header = new TransportHeader();
        header.setBeginFlag("{H:");
        header.setVersionId("001");
        header.setSenderId("100000");
        header.setReceiverId("000000");
        header.setOriginalSender("100000");
        header.setOriginalReceiver("200000");
        header.setOriginalSendDate(LocalDate.of(2026, 11, 11));
        header.setOriginalSendTime(LocalTime.of(10, 30, 0));
        header.setMessageType("NES.006.001");
        header.setTransportMessageId("10000000000000000001");
        header.setTransportReferenceId("00000000000000000000");
        header.setDirection("U");
        header.setPriority("3");
        header.setEncryptFlag("N");
        header.setOriginalSenderType("1");
        header.setOriginalReceiverType("1");
        header.setReserve("       ");
        header.setEndFlag("}\r\n");

        byte[] body = "<Document/>".getBytes(StandardCharsets.UTF_8);
        byte[] payload = codec.assemble(header, body);
        TransportMessage parsed = codec.parse(payload);

        assertThat(payload).hasSize(TransportHeaderCodec.HEADER_LENGTH + body.length);
        assertThat(parsed.getHeader().getMessageType()).isEqualTo("NES.006.001");
        assertThat(parsed.getHeader().getBodyLength()).isEqualTo(body.length);
        assertThat(parsed.getHeader().getBodyChecksum()).isEqualTo(codec.sha256(body));
        assertThat(parsed.getBody()).isEqualTo(body);
    }

    @Test
    void restoresFormattedBodyWhoseFormattingWhitespaceWasAddedAfterAssembly() {
        TransportHeader header = validHeader();
        byte[] body = (
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Document><MainBody><Name> A B </Name></MainBody></Document>"
        ).getBytes(StandardCharsets.UTF_8);
        byte[] payload = codec.assemble(header, body);
        String formatted = (
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n"
                + "<Document>\r\n"
                + "  <MainBody>\r\n"
                + "    <Name> A B </Name>\r\n"
                + "  </MainBody>\r\n"
                + "</Document>\r\n"
        );
        byte[] formattedPayload = new byte[TransportHeaderCodec.HEADER_LENGTH
            + formatted.getBytes(StandardCharsets.UTF_8).length];
        System.arraycopy(payload, 0, formattedPayload, 0, TransportHeaderCodec.HEADER_LENGTH);
        System.arraycopy(
            formatted.getBytes(StandardCharsets.UTF_8),
            0,
            formattedPayload,
            TransportHeaderCodec.HEADER_LENGTH,
            formatted.getBytes(StandardCharsets.UTF_8).length
        );

        TransportMessage parsed = codec.parse(formattedPayload);

        assertThat(parsed.getBody()).isEqualTo(body);
        assertThat(parsed.getRawPayload()).isEqualTo(payload);
    }

    @Test
    void rejectsFormattedBodyWhenBusinessValuesNoLongerMatchHeaderChecksum() {
        TransportHeader header = validHeader();
        byte[] originalBody = "<Document><Amount>100.00</Amount></Document>"
            .getBytes(StandardCharsets.UTF_8);
        byte[] payload = codec.assemble(header, originalBody);
        String formatted = "<Document>\n  <Amount>520.00</Amount>\n</Document>";
        byte[] formattedBytes = formatted.getBytes(StandardCharsets.UTF_8);
        byte[] formattedPayload = new byte[TransportHeaderCodec.HEADER_LENGTH
            + formattedBytes.length];
        System.arraycopy(payload, 0, formattedPayload, 0, TransportHeaderCodec.HEADER_LENGTH);
        System.arraycopy(
            formattedBytes,
            0,
            formattedPayload,
            TransportHeaderCodec.HEADER_LENGTH,
            formattedBytes.length
        );

        assertThatThrownBy(() -> codec.parse(formattedPayload))
            .isInstanceOfSatisfying(
                ProtocolException.class,
                exception -> assertThat(exception.getCode())
                    .isEqualTo("BODY_CHECKSUM_MISMATCH")
            );
    }

    @Test
    void skipsInputHeaderLengthAndChecksumWhenPolicyIsDisabled() {
        InboundValidationPolicy policy = policy(false, true);
        TransportHeaderCodec permissiveCodec = new TransportHeaderCodec(policy);
        TransportHeader header = validHeader();
        byte[] oldBody = "<Document><Amount>100.00</Amount></Document>"
            .getBytes(StandardCharsets.UTF_8);
        byte[] payload = codec.assemble(header, oldBody);
        String editedXml = "<Document>\n  <Amount>520.00</Amount>\n</Document>";
        byte[] editedBytes = editedXml.getBytes(StandardCharsets.UTF_8);
        byte[] editedPayload = new byte[TransportHeaderCodec.HEADER_LENGTH
            + editedBytes.length];
        System.arraycopy(payload, 0, editedPayload, 0, TransportHeaderCodec.HEADER_LENGTH);
        System.arraycopy(
            editedBytes,
            0,
            editedPayload,
            TransportHeaderCodec.HEADER_LENGTH,
            editedBytes.length
        );

        TransportMessage parsed = permissiveCodec.parse(editedPayload);

        assertThat(parsed.getBody())
            .isEqualTo("<Document><Amount>520.00</Amount></Document>"
                .getBytes(StandardCharsets.UTF_8));
        assertThat(parsed.getHeader().getBodyLength())
            .isEqualTo(parsed.getBody().length);
        assertThat(parsed.getRawPayload())
            .isEqualTo(permissiveCodec.assemble(validHeader(), parsed.getBody()));
    }

    @Test
    void rejectsInvalidParticipantTypeInHeader() {
        TransportHeader header = new TransportHeader();
        header.setBeginFlag("{H:");
        header.setVersionId("001");
        header.setSenderId("100000");
        header.setReceiverId("000000");
        header.setOriginalSender("100000");
        header.setOriginalReceiver("000000");
        header.setOriginalSendDate(LocalDate.of(2026, 11, 11));
        header.setOriginalSendTime(LocalTime.of(10, 30, 0));
        header.setMessageType("NES.001.001");
        header.setTransportMessageId("10000000000000000001");
        header.setTransportReferenceId("00000000000000000000");
        header.setDirection("U");
        header.setPriority("3");
        header.setEncryptFlag("N");
        header.setOriginalSenderType("2");
        header.setOriginalReceiverType(" ");
        header.setReserve("       ");
        header.setEndFlag("}\r\n");

        byte[] body = "<Document/>".getBytes(StandardCharsets.UTF_8);
        byte[] payload = codec.assemble(header, body);

        assertThatThrownBy(() -> codec.parse(payload))
            .hasMessageContaining("OrigSenderTp");
    }

    private TransportHeader validHeader() {
        TransportHeader header = new TransportHeader();
        header.setBeginFlag("{H:");
        header.setVersionId("001");
        header.setSenderId("100000");
        header.setReceiverId("000000");
        header.setOriginalSender("100000");
        header.setOriginalReceiver("200000");
        header.setOriginalSendDate(LocalDate.of(2026, 11, 11));
        header.setOriginalSendTime(LocalTime.of(10, 30, 0));
        header.setMessageType("NES.006.001");
        header.setTransportMessageId("10000000000000000001");
        header.setTransportReferenceId("00000000000000000000");
        header.setDirection("U");
        header.setPriority("3");
        header.setEncryptFlag("N");
        header.setOriginalSenderType("1");
        header.setOriginalReceiverType("1");
        header.setReserve("       ");
        header.setEndFlag("}\r\n");
        return header;
    }

    private TransportHeaderCodec strictCodec() {
        return new TransportHeaderCodec(
            policy(true, true)
        );
    }

    private InboundValidationPolicy policy(
        boolean validateMessageLength,
        boolean validateReportedEnterprise
    ) {
        RuntimeParameterStore store = mock(RuntimeParameterStore.class);
        when(store.find(anyString())).thenReturn(null);
        return new InboundValidationPolicy(
            store,
            validateMessageLength,
            validateReportedEnterprise,
            15,
            0,
            5,
            false,
            false
        );
    }
}
