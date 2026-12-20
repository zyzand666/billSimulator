package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.TradeBackgroundPolicy;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeContractRecord;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.domain.TradeInvoiceRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import com.finance.billsim.protocol.XsdValidationService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.SampleLifecycleService;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.TradeInfoAdminService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * CIM.031/CIM.032 贸易信息登记与查询回归。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-trade-info;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class TradeInfoFlowIntegrationTest {
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private SampleLifecycleService sampleLifecycleService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private TradeInfoMapper tradeInfoMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private XsdValidationService xsdValidationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TradeBackgroundPolicy tradeBackgroundPolicy;

    @Autowired
    private TradeInfoAdminService tradeInfoAdminService;

    @BeforeEach
    void useStrictMode() {
        tradeBackgroundPolicy.setAll("STRICT", 200);
    }

    @Test
    void registersIssueTradeInformation() {
        BillRecord bill = issueBill();
        InboundResult result = sendRegistration(
            bill,
            "OT01",
            "BB01",
            contract("C-001") + contract("C-002"),
            "",
            "",
            "TM01"
        );
        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");

        TradeInfoRecord info = active(bill);
        assertThat(info.getTradeMode()).isEqualTo("TM01");
        assertThat(info.getRegistrationType()).isEqualTo("OT01");
        assertThat(tradeInfoMapper.findContracts(info.getId())).hasSize(2);
        List<MessageRecord> history =
            tradeInfoMapper.findRegistrationMessages(info.getPackageNo());
        assertThat(history).hasSize(1);
        assertThat(history.get(0).getDirection()).isEqualTo("U");
        assertThat(history.get(0).getSenderChannelCode()).isNotBlank();
        assertThat(history.get(0).getSenderDisplayName()).isNotBlank();
    }

    @Test
    void maintainsDocumentDetailsAndRegistrationTypes() {
        BillRecord bill = issueBill();
        String invoice = invoice("9001", "09", "100.00");
        String voucher = voucher("V001", true);
        InboundResult created = sendRegistration(
            bill,
            "OT01",
            "BB01",
            contract("C-001"),
            invoice,
            voucher,
            "TM01"
        );
        assertThat(created.getStatus())
            .as(created.getResultMessage())
            .isEqualTo("COMPLETED");
        TradeInfoRecord info = active(bill);
        Long infoId = info.getId();
        assertThat(tradeInfoMapper.findInvoices(infoId)).hasSize(1);
        assertThat(tradeInfoMapper.findOtherVouchers(infoId)).hasSize(1);
        assertThat(tradeInfoMapper.findAttachments(infoId)).hasSize(3);

        InboundResult supplemented = sendRegistration(
            bill,
            "OT04",
            "BB01",
            contract("C-003"),
            "",
            "",
            "TM02"
        );
        assertThat(supplemented.getStatus())
            .as(supplemented.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(tradeInfoMapper.findContracts(infoId)).hasSize(2);
        assertThat(active(bill).getTradeMode()).isEqualTo("TM02");

        InboundResult modified = sendRegistration(
            bill,
            "OT02",
            "BB01",
            "",
            invoice("9001", "09", "188.88"),
            voucher("V001", true),
            "TM03"
        );
        assertThat(modified.getStatus())
            .as(modified.getResultMessage())
            .isEqualTo("COMPLETED");
        TradeInvoiceRecord changed = tradeInfoMapper.findInvoice(
            infoId,
            "09",
            "9001"
        );
        assertThat(changed.getInvoiceAmount()).isEqualByComparingTo("188.88");

        InboundResult deleted = sendRegistration(
            bill,
            "OT03",
            "BB01",
            "",
            invoice("9001", "09", ""),
            voucher("V001", false),
            null
        );
        assertThat(deleted.getStatus())
            .as(deleted.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(tradeInfoMapper.findInvoices(infoId)).isEmpty();
        assertThat(tradeInfoMapper.findOtherVouchers(infoId)).isEmpty();
        TradeInfoRecord stillActive = tradeInfoMapper.findById(infoId);
        assertThat(stillActive.getRecordStatus()).isEqualTo("ACTIVE");
        assertThat(stillActive.getRegistrationType()).isEqualTo("OT03");

        InboundResult deletedAll = sendRegistration(
            bill,
            "OT03",
            "BB01",
            contract("C-001") + contract("C-003"),
            "",
            "",
            null
        );
        assertThat(deletedAll.getStatus())
            .as(deletedAll.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(tradeInfoMapper.findById(infoId).getRecordStatus())
            .isEqualTo("DELETED");

        InboundResult recreated = sendRegistration(
            bill,
            "OT01",
            "BB01",
            contract("C-001"),
            "",
            "",
            "TM01"
        );
        assertThat(recreated.getStatus())
            .as(recreated.getResultMessage())
            .isEqualTo("COMPLETED");
        TradeInfoRecord reused = active(bill);
        assertThat(reused.getId()).isEqualTo(infoId);
        assertThat(reused.getRecordStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void rejectsInvalidDocumentRules() {
        BillRecord bill = issueBill();
        InboundResult withoutAttachment = sendRegistration(
            bill,
            "OT01",
            "BB01",
            "",
            "",
            voucher("V001", false),
            "TM01"
        );
        assertThat(withoutAttachment.getStatus()).isEqualTo("REJECTED");
        assertThat(withoutAttachment.getResultMessage())
            .contains("TRADE_INFO_ATTACHMENT_REQUIRED");

        InboundResult duplicated = sendRegistration(
            bill,
            "OT01",
            "BB01",
            contract("C-001") + contract("C-001"),
            "",
            "",
            "TM01"
        );
        assertThat(duplicated.getStatus()).isEqualTo("REJECTED");
        assertThat(duplicated.getResultMessage())
            .contains("TRADE_INFO_DOCUMENT_DUPLICATED");

        InboundResult missingDocument = sendRegistration(
            bill,
            "OT01",
            "BB01",
            "",
            "",
            "",
            "TM01"
        );
        assertThat(missingDocument.getStatus()).isEqualTo("REJECTED");
        assertThat(missingDocument.getResultMessage())
            .contains("TRADE_INFO_DOCUMENT_MISSING");

        InboundResult created = sendRegistration(
            bill,
            "OT01",
            "BB01",
            contract("C-001"),
            "",
            "",
            "TM01"
        );
        assertThat(created.getStatus()).isEqualTo("COMPLETED");
        InboundResult again = sendRegistration(
            bill,
            "OT01",
            "BB01",
            contract("C-002"),
            "",
            "",
            "TM01"
        );
        assertThat(again.getStatus()).isEqualTo("REJECTED");
        assertThat(again.getResultMessage()).contains("TRADE_INFO_ALREADY_REGISTERED");

        InboundResult wrongSubrange = sendRegistrationWithSubrange(
            bill,
            "OT02",
            "BB01",
            "000000000001,000000000002",
            contract("C-001"),
            "",
            "",
            "TM01"
        );
        assertThat(wrongSubrange.getStatus()).isEqualTo("REJECTED");
        assertThat(wrongSubrange.getResultMessage())
            .contains("TRADE_INFO_SUBRANGE_MISMATCH");
    }

    @Test
    void countsInvoiceReuseAcrossRegistrations() {
        BillRecord first = issueBill();
        BillRecord second = issueBill();
        String invoice = invoice("9002", "10", "50.00");
        assertThat(sendRegistration(first, "OT01", "BB01", "", invoice, "", "TM01")
            .getStatus()).isEqualTo("COMPLETED");
        assertThat(sendRegistration(second, "OT01", "BB01", "", invoice, "", "TM01")
            .getStatus()).isEqualTo("COMPLETED");
        assertThat(tradeInfoMapper.countInvoiceUsage("10", "9002"))
            .isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void adminPageReturnsStatusSummaryAndDetailReturnsBatchUsageAndTradeChain() {
        BillRecord first = issueBill();
        BillRecord second = issueBill();
        String sharedInvoice = invoice("9101", "12", "50.00");
        String singleInvoice = invoice("9102", "12", "80.00");
        assertThat(sendRegistration(
            first,
            "OT01",
            "BB01",
            contract("C-ADM-1"),
            sharedInvoice + singleInvoice,
            "",
            "TM01"
        ).getStatus()).isEqualTo("COMPLETED");
        assertThat(sendRegistration(
            second,
            "OT01",
            "BB01",
            "",
            sharedInvoice,
            "",
            "TM01"
        ).getStatus()).isEqualTo("COMPLETED");
        assertThat(sendQuery(
            first,
            "100000",
            first.getDrawerParticipantIdentifier()
        ).getStatus()).isEqualTo("COMPLETED");

        Map<String, Object> page = tradeInfoAdminService.page(
            0,
            20,
            first.getPackageNo(),
            null,
            null,
            null,
            null,
            "ACTIVE",
            null,
            null,
            null,
            null,
            null
        );
        Map<String, Long> summary = (Map<String, Long>) page.get("summary");
        assertThat(summary.get("TOTAL")).isEqualTo(1L);
        assertThat(summary.get("ACTIVE")).isEqualTo(1L);
        assertThat(summary.get("DELETED")).isEqualTo(0L);

        TradeInfoRecord info = active(first);
        Map<String, Object> detail = tradeInfoAdminService.detail(info.getId());
        assertThat(detail).isNotNull();
        Map<Long, Integer> usage =
            (Map<Long, Integer>) detail.get("invoiceUsage");
        List<TradeInvoiceRecord> invoices =
            (List<TradeInvoiceRecord>) detail.get("invoices");
        assertThat(invoices).hasSize(2);
        for (TradeInvoiceRecord item : invoices) {
            if ("9101".equals(item.getInvoiceNo())) {
                assertThat(usage.get(item.getId())).isEqualTo(2);
            } else {
                assertThat(usage.get(item.getId())).isEqualTo(1);
            }
        }
        List<MessageRecord> messages =
            (List<MessageRecord>) detail.get("messages");
        assertThat(messages)
            .extracting(MessageRecord::getMessageCode)
            .contains("CIM.031.001", "CIM.001.002", "CIM.032.001", "CIM.033.001");
    }

    @Test
    void queriesTradeInfoAndGeneratesCim033() {
        BillRecord bill = issueBill();
        assertThat(sendRegistration(
            bill,
            "OT01",
            "BB01",
            contract("C-001"),
            invoice("9003", "11", "66.00"),
            "",
            "TM01"
        ).getStatus()).isEqualTo("COMPLETED");

        InboundResult query = sendQuery(
            bill,
            "100000",
            bill.getDrawerParticipantIdentifier()
        );
        assertThat(query.getStatus())
            .as(query.getResultMessage())
            .isEqualTo("COMPLETED");
        MessageRecord response = messageMapper
            .findByCorrelationId(query.getTraceId())
            .stream()
            .filter(message -> "CIM.033.001".equals(message.getMessageCode()))
            .findFirst()
            .orElse(null);
        assertThat(response).isNotNull();
        String rawXml = messageMapper.findPayload(response.getId()).getRawXml();
        assertThat(rawXml)
            .contains("<ContNo>C-001</ContNo>")
            .contains("<UsedTimes>1</UsedTimes>")
            .contains("<TraAmt Ccy=\"CNY\">1000.00</TraAmt>");
        xsdValidationService.validate(
            "CIM.033.001",
            "D",
            rawXml.getBytes(StandardCharsets.UTF_8)
        );
    }

    @Test
    void rejectsQueryFromUnrelatedParty() {
        BillRecord bill = issueBill();
        assertThat(sendRegistration(
            bill,
            "OT01",
            "BB01",
            contract("C-001"),
            "",
            "",
            "TM01"
        ).getStatus()).isEqualTo("COMPLETED");
        InboundResult query = sendQuery(
            bill,
            "100598",
            "000023329"
        );
        assertThat(query.getStatus()).isEqualTo("REJECTED");
        assertThat(query.getResultMessage())
            .contains("TRADE_INFO_QUERY_FORBIDDEN");
        MessageRecord response = messageMapper
            .findByCorrelationId(query.getTraceId())
            .stream()
            .filter(message -> "CIM.033.001".equals(message.getMessageCode()))
            .findFirst()
            .orElse(null);
        assertThat(response).isNotNull();
        String rawXml = messageMapper.findPayload(response.getId()).getRawXml();
        assertThat(rawXml).contains("TRADE_INFO_QUERY_FORBIDDEN");
        xsdValidationService.validate(
            "CIM.033.001",
            "D",
            rawXml.getBytes(StandardCharsets.UTF_8)
        );
    }

    @Test
    void protectsSupplyChainIssueTradeInfoAfterCollection() {
        BillRecord bill = issueBill();
        jdbcTemplate.update(
            "UPDATE sim_bill SET bill_source = 'CS03' WHERE id = ?",
            bill.getId()
        );
        BillRecord supplyChainBill = businessMapper.findBillByPackageNo(
            bill.getPackageNo()
        );
        assertThat(sendRegistration(
            supplyChainBill,
            "OT01",
            "BB01",
            contract("C-001"),
            "",
            "",
            "TM01"
        ).getStatus()).isEqualTo("COMPLETED");

        jdbcTemplate.update(
            "UPDATE sim_bill SET bill_status = '已收票' WHERE id = ?",
            bill.getId()
        );
        BillRecord collected = businessMapper.findBillByPackageNo(
            bill.getPackageNo()
        );
        InboundResult delete = sendRegistration(
            collected,
            "OT03",
            "BB01",
            contract("C-001"),
            "",
            "",
            null
        );
        assertThat(delete.getStatus()).isEqualTo("REJECTED");
        assertThat(delete.getResultMessage())
            .contains("TRADE_INFO_DELETE_AFTER_COLLECTION");
    }

    private BillRecord issueBill() {
        InboundResult issued = sampleLifecycleService.issueBill(
            "AC01",
            new BigDecimal("1000.00"),
            false
        );
        String packageNo = issued.getResultMessage().replace("bill issued: ", "");
        BillRecord bill = businessMapper.findBillByPackageNo(packageNo);
        assertThat(bill).isNotNull();
        return bill;
    }

    private TradeInfoRecord active(BillRecord bill) {
        TradeInfoRecord info = tradeInfoMapper.findActiveByBehaviorKey(
            bill.getPackageNo(),
            billSubrange(bill),
            "BB01",
            "0"
        );
        assertThat(info).isNotNull();
        return info;
    }

    private String contract(String contNo) {
        return "<ContInf>"
            + "<ContType>TIT01</ContType><ContTraMod>TM01</ContTraMod>"
            + "<ContNo>" + contNo + "</ContNo>"
            + "<Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<ContAmt Ccy=\"CNY\">100.00</ContAmt>"
            + "<AnxNos><AnxNo>ANX" + contNo.replace("-", "")
            + "</AnxNo></AnxNos>"
            + "</ContInf>";
    }

    private String invoice(String invoiceNo, String invoiceCode, String amount) {
        return "<InvInf>"
            + "<CheckCode>CHK</CheckCode>"
            + "<InvNum>" + invoiceNo + "</InvNum>"
            + "<InvCd>" + invoiceCode + "</InvCd>"
            + (amount == null || amount.isEmpty()
                ? ""
                : "<InvAmt Ccy=\"CNY\">" + amount + "</InvAmt>")
            + "<InvDt>" + DATE.format(businessDateProvider.currentDate()) + "</InvDt>"
            + "<InvTyp>IT01</InvTyp>"
            + "<InvAnxNos><InvAnxNo>INVANX1</InvAnxNo></InvAnxNos>"
            + "</InvInf>";
    }

    private String voucher(String no, boolean withAttachment) {
        return "<OthVouInf>"
            + "<OthVouNum>" + no + "</OthVouNum>"
            + "<OthVouPur>物流单</OthVouPur>"
            + (withAttachment
                ? "<OthVouNos><OthVouNo>OTHANX1</OthVouNo></OthVouNos>"
                : "")
            + "</OthVouInf>";
    }

    private InboundResult sendRegistration(
        BillRecord bill,
        String registrationType,
        String behavior,
        String contracts,
        String invoices,
        String vouchers,
        String tradeMode
    ) {
        return sendRegistrationWithSubrange(
            bill,
            registrationType,
            behavior,
            billSubrange(bill),
            contracts,
            invoices,
            vouchers,
            tradeMode
        );
    }

    private InboundResult sendRegistrationWithSubrange(
        BillRecord bill,
        String registrationType,
        String behavior,
        String subrange,
        String contracts,
        String invoices,
        String vouchers,
        String tradeMode
    ) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount() + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt>"
            + "<BillBeh>" + behavior + "</BillBeh></DraftBasicInf>"
            + "<RgstInf><RgstDt>"
            + DATE.format(businessDateProvider.currentDate())
            + "</RgstDt><RgstType>" + registrationType + "</RgstType>"
            + "<TraAmt Ccy=\"CNY\">" + bill.getFaceAmount() + "</TraAmt>"
            + (tradeMode == null
                ? ""
                : "<TraMod>" + tradeMode + "</TraMod>")
            + "</RgstInf>"
            + "<RgstPsnInf>"
            + SampleParticipantXml.direct(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            )
            + "</RgstPsnInf>"
            + "<SlfInf>"
            + SampleParticipantXml.direct(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            )
            + "</SlfInf>"
            + "<CpInf>"
            + SampleParticipantXml.direct(
                bill.getPayeeChannelCode(),
                bill.getPayeeParticipantIdentifier()
            )
            + "</CpInf>"
            + contracts
            + invoices
            + vouchers
            + "<IsVeriFic>1</IsVeriFic>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "CIM.031.001",
            messageId,
            bill.getDrawerChannelCode(),
            "000000",
            bill.getDrawerChannelCode(),
            "000000",
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    private InboundResult sendQuery(
        BillRecord bill,
        String channel,
        String participant
    ) {
        String idParticipant = "100000".equals(channel) ? "100000001"
            : participant;
        String messageId = messageIdService.nextChannelMessageId(
            channel,
            idParticipant
        );
        String body = queryXml(bill, channel, participant, messageId);
        TransportHeader header = headerFactory.outgoing(
            "CIM.032.001",
            messageId,
            channel,
            "000000",
            channel,
            "000000",
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    private String queryXml(
        BillRecord bill,
        String channel,
        String participant,
        String messageId
    ) {
        LocalDateTime now = LocalDateTime.now();
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<QryPsnInf>"
            + SampleParticipantXml.direct(channel, participant)
            + "</QryPsnInf>"
            + "<QryInf><QryDt>" + DATE.format(businessDateProvider.currentDate())
            + "</QryDt></QryInf>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + billSubrange(bill) + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount() + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt>"
            + "<BillBeh>BB01</BillBeh></DraftBasicInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    private String billSubrange(BillRecord bill) {
        return bill.getRangeStartNo() == null
            ? "0"
            : String.format(
                "%012d,%012d",
                bill.getRangeStartNo(),
                bill.getRangeEndNo()
            );
    }
}
