package com.finance.billsim.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.Cim018Notification;
import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.RuntimeParameterStore;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class XmlDeclarationsTest {
    private final SecureXmlMessageParser parser = new SecureXmlMessageParser();

    @Test
    void ensureDeclarationPrependsStandardHeaderIdempotently() {
        String raw = "<Document><MainBody/></Document>";
        String withDecl = XmlDeclarations.ensureDeclaration(raw);

        assertThat(withDecl)
            .isEqualTo("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody/></Document>");
        assertThat(XmlDeclarations.ensureDeclaration(withDecl)).isEqualTo(withDecl);
        assertThat(XmlDeclarations.ensureDeclaration("")).isEmpty();
        assertThat(XmlDeclarations.ensureDeclaration(null)).isNull();
    }

    @Test
    void acceptsValidUtf8XmlDeclarations() {
        assertThatCode(() -> XmlDeclarations.validateProlog(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document/>".getBytes(StandardCharsets.UTF_8)
        )).doesNotThrowAnyException();

        assertThatCode(() -> XmlDeclarations.validateProlog(
            "<?xml version=\"1.0\" encoding=\"utf-8\"?><Document/>".getBytes(StandardCharsets.UTF_8)
        )).doesNotThrowAnyException();

        assertThatCode(() -> XmlDeclarations.validateProlog(
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Document/>"
                .getBytes(StandardCharsets.UTF_8)
        )).doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingDeclarationLeadingWhitespaceBomAndNonUtf8Encoding() {
        assertThatThrownBy(() -> parser.parse(
            "<Document><MainBody/></Document>".getBytes(StandardCharsets.UTF_8)
        )).isInstanceOfSatisfying(
            ProtocolException.class,
            ex -> assertThat(ex.getCode()).isEqualTo("XML_DECLARATION_REQUIRED")
        );

        assertThatThrownBy(() -> parser.parse(
            " <?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody/></Document>"
                .getBytes(StandardCharsets.UTF_8)
        )).isInstanceOfSatisfying(
            ProtocolException.class,
            ex -> assertThat(ex.getCode()).isEqualTo("XML_LEADING_WHITESPACE_INVALID")
        );

        assertThatThrownBy(() -> parser.parse(
            "\n<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody/></Document>"
                .getBytes(StandardCharsets.UTF_8)
        )).isInstanceOfSatisfying(
            ProtocolException.class,
            ex -> assertThat(ex.getCode()).isEqualTo("XML_LEADING_WHITESPACE_INVALID")
        );

        byte[] bomBody = ("\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody/></Document>")
            .getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> parser.parse(bomBody))
            .isInstanceOfSatisfying(
                ProtocolException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("XML_BOM_INVALID")
            );

        assertThatThrownBy(() -> parser.parse(
            "<?xml version=\"1.0\" encoding=\"GBK\"?><Document><MainBody/></Document>"
                .getBytes(StandardCharsets.UTF_8)
        )).isInstanceOfSatisfying(
            ProtocolException.class,
            ex -> assertThat(ex.getCode()).isEqualTo("XML_DECLARATION_INVALID")
        );

        assertThatThrownBy(() -> parser.parse(
            "<?xml version=\"1.0\"?><Document><MainBody/></Document>"
                .getBytes(StandardCharsets.UTF_8)
        )).isInstanceOfSatisfying(
            ProtocolException.class,
            ex -> assertThat(ex.getCode()).isEqualTo("XML_DECLARATION_INVALID")
        );
    }

    @Test
    void preservesLeadingWhitespaceInPermissiveHeaderModeSoXmlPrologCheckRejectsIt() {
        RuntimeParameterStore store = mock(RuntimeParameterStore.class);
        when(store.find(anyString())).thenReturn(null);
        InboundValidationPolicy permissivePolicy = new InboundValidationPolicy(
            store,
            false,
            true,
            15,
            0,
            5,
            false,
            false
        );
        TransportHeaderCodec codec = new TransportHeaderCodec(permissivePolicy);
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

        byte[] payload = codec.assemble(
            header,
            " <?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody/></Document>"
                .getBytes(StandardCharsets.UTF_8)
        );
        TransportMessage parsed = codec.parse(payload);

        assertThatThrownBy(() -> parser.validateProlog(parsed.getBody()))
            .isInstanceOfSatisfying(
                ProtocolException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("XML_LEADING_WHITESPACE_INVALID")
            );
    }

    @Test
    void allMainSourceXmlBuildersPrependStandardUtf8Declaration() throws IOException {
        Path mainJava = Paths.get("src/main/java");
        assertThat(mainJava).exists();
        List<String> violations = new ArrayList<String>();
        try (Stream<Path> walk = Files.walk(mainJava)) {
            List<Path> files = new ArrayList<Path>();
            walk.filter(path -> path.toString().endsWith(".java")).forEach(files::add);
            for (Path file : files) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    String trimmed = line.trim();
                    if (trimmed.startsWith("*") || trimmed.startsWith("//")) {
                        continue;
                    }
                    if (!line.contains("\"<Document")) {
                        continue;
                    }
                    String prevLine = i > 0 ? lines.get(i - 1) : "";
                    boolean hasDeclaration = line.contains("UTF8_XML_DECLARATION")
                        || line.contains("<?xml version=\\\"1.0\\\" encoding=\\\"UTF-8\\\"?>")
                        || prevLine.contains("UTF8_XML_DECLARATION")
                        || prevLine.contains("<?xml version=\\\"1.0\\\" encoding=\\\"UTF-8\\\"?>");
                    if (!hasDeclaration) {
                        violations.add(
                            mainJava.relativize(file) + ":" + (i + 1) + " -> " + trimmed
                        );
                    }
                }
            }
        }
        assertThat(violations)
            .as("src/main/java 下所有构造 <Document> 报文的源码行都必须前置标准 UTF-8 XML 声明")
            .isEmpty();
    }

    @Test
    void allProtocolWritersAndForwardingOutputsCarryStandardUtf8Declaration() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 10, 0, 0);
        LocalDate today = LocalDate.of(2026, 12, 2);
        String msgId = "000000000000000202612020000000001";
        String origId = "100000100000001202612020000000001";

        BillRecord bill = new BillRecord();
        bill.setPackageNo("500000002312920261202000000001");
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(100000L);
        bill.setFaceAmount(new BigDecimal("1000.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setDrawerChannelCode("100000");
        bill.setDrawerParticipantIdentifier("A-CORP");
        bill.setAcceptorChannelCode("200000");
        bill.setAcceptorParticipantCode("200000001");

        BusinessDateProvider dateProvider = mock(BusinessDateProvider.class);
        when(dateProvider.currentDate()).thenReturn(today);

        List<String> outputs = new ArrayList<String>();
        outputs.add(new BusinessInitiationXmlBuilder(dateProvider).acceptance(origId, now, bill));
        SimulatorXmlWriter simulatorXmlWriter = new SimulatorXmlWriter(dateProvider);
        outputs.add(simulatorXmlWriter.cim001(msgId, now, origId, now, "SU0000", "ok", null));
        outputs.add(simulatorXmlWriter.cim003(
            msgId,
            now,
            "<MsgId><Id>" + origId + "</Id><CreDtTm>2026-12-02T10:00:00.000</CreDtTm></MsgId>",
            "NES002",
            false,
            bill.getPackageNo(),
            "000000000001,000000100000",
            bill.getFaceAmount(),
            bill.getStandardAmount(),
            "AC01",
            "CS01",
            today,
            today.plusMonths(6),
            Collections.<String, String>emptyMap()
        ));
        outputs.add(new BusinessSubjectXmlWriter().mem009Failure(
            msgId, now, origId, now, "ER0001", "not found"
        ));
        Cim018Notification cim018 = new Cim018Notification();
        cim018.setMessageId(msgId);
        cim018.setCreatedAt(now);
        cim018.setOriginalMessageId(origId);
        cim018.setOriginalCreatedAt(now);
        cim018.setNotificationType("NT01");
        cim018.setBusinessDate(today);
        outputs.add(new CommonNotificationXmlWriter().cim018(cim018));
        PaymentRecord payment = new PaymentRecord();
        payment.setPackageNo(bill.getPackageNo());
        payment.setSubrange("000000000001,000000100000");
        payment.setPaymentAmount(bill.getFaceAmount());
        ClearingRequestRecord clearing = new ClearingRequestRecord();
        clearing.setRequestNo("STL202612020001");
        outputs.add(new PaymentXmlWriter(dateProvider).cas002(msgId, now, payment, clearing));
        outputs.add(new PublicControlXmlWriter().ccm005Up(origId, now, "TM00"));
        outputs.add(new PublicControlXmlWriter().ccm007(msgId, now, "强制退出"));
        outputs.add(new RediscountXmlWriter(dateProvider).ces027(
            msgId, now, "100000", "100000001", "RM01"
        ));
        TradeInquiryRecord inquiry = new TradeInquiryRecord();
        inquiry.setReqId("INQ202612020001");
        inquiry.setInitiatorBranch("100000001");
        inquiry.setInitiatorUser("TRADER01");
        inquiry.setBusinessType("BT01");
        outputs.add(new TradeFamilyXmlWriter(dateProvider).inquiryCancel(
            origId, now, inquiry, "cancel"
        ));
        outputs.add(new TradeFamilyXmlWriter(dateProvider).inquiryCancelDown(
            msgId, now, inquiry, "cancel"
        ));
        outputs.add(new TradeInfoXmlWriter().cim033Failure(
            msgId, now, origId, now, "ER0001", "not found"
        ));

        for (String xml : outputs) {
            assertThat(xml)
                .startsWith(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
            assertThat(xml.indexOf("<?xml", 1))
                .as("正文内部不得出现重复的 XML 声明")
                .isEqualTo(-1);
            assertThatCode(() -> XmlDeclarations.validateProlog(
                xml.getBytes(StandardCharsets.UTF_8)
            )).doesNotThrowAnyException();
        }
    }
}
