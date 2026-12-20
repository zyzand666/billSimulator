package com.finance.billsim.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.service.RuntimeParameterStore;
import com.finance.billsim.protocol.TransportMessage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ProvidedSampleCompatibilityTest {
    private final TransportHeaderCodec headerCodec = new TransportHeaderCodec(
        strictPolicy()
    );
    private final SecureXmlMessageParser xmlParser = new SecureXmlMessageParser();
    private final XsdValidationService xsdValidationService = new XsdValidationService();

    @Test
    void parsesAllProvidedMessagesUsingTheirDeclaredCardinalityRules() throws Exception {
        Path samplePath = Paths.get("报文示例.txt");
        assertThat(samplePath).exists();
        String content = new String(
            Files.readAllBytes(samplePath),
            StandardCharsets.UTF_8
        );

        Map<String, ParsedXmlMessage> parsedByCode =
            new LinkedHashMap<String, ParsedXmlMessage>();
        int searchFrom = 0;
        while (true) {
            int headerStart = content.indexOf("{H:", searchFrom);
            if (headerStart < 0) {
                break;
            }
            String header = content.substring(
                headerStart,
                headerStart + TransportHeaderCodec.HEADER_LENGTH
            );
            String code = header.substring(44, 64).trim();
            String direction = header.substring(104, 105).trim();
            int bodyStart = content.indexOf("<?xml", headerStart);
            int bodyEnd = content.indexOf("</Document>", bodyStart)
                + "</Document>".length();
            byte[] body = content.substring(bodyStart, bodyEnd)
                .replace("\r", "")
                .getBytes(StandardCharsets.UTF_8);
            byte[] headerBytes = header.getBytes(StandardCharsets.US_ASCII);
            byte[] payload = new byte[headerBytes.length + body.length];
            System.arraycopy(headerBytes, 0, payload, 0, headerBytes.length);
            System.arraycopy(body, 0, payload, headerBytes.length, body.length);

            xsdValidationService.validate(code, direction, body);
            TransportMessage transport = headerCodec.parse(payload);
            assertThat(transport.getHeader().getMessageType()).isEqualTo(code);
            parsedByCode.put(code, xmlParser.parse(transport.getBody()));
            searchFrom = bodyEnd;
        }

        assertThat(parsedByCode).hasSize(8);
        for (ParsedXmlMessage message : parsedByCode.values()) {
            assertThat(message.getParticipants().values())
                .allMatch(participant -> participant.getIdentifier() != null);
        }
        assertThat(parsedByCode.get("NES.001.001").getPayeeParticipantIdentifier())
            .isEqualTo("10000100002");
        assertThat(parsedByCode.get("NES.006.001").getEndorseeParticipantIdentifier())
            .isEqualTo("1000000202");
        assertThat(parsedByCode.get("NES.007.001").getDiscountInvestorParticipantIdentifier())
            .isEqualTo("000023129");
        assertThat(parsedByCode.get("NES.009.001").getPledgeeParticipantIdentifier())
            .isEqualTo("10000100003");
    }
    private InboundValidationPolicy strictPolicy() {
        RuntimeParameterStore store = mock(RuntimeParameterStore.class);
        when(store.find(anyString())).thenReturn(null);
        return new InboundValidationPolicy(store, true, true, 15, 0, 5, false, false);
    }
}
