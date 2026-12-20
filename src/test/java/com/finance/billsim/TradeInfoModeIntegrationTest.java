package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.config.TradeBackgroundPolicy;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import com.finance.billsim.protocol.XsdValidationService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.SampleLifecycleService;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * 贸易背景校验模式、行为流水号粒度和扩展属性回放的回归。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-trade-mode;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class TradeInfoModeIntegrationTest {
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
    private TradeBackgroundPolicy tradeBackgroundPolicy;

    @BeforeEach
    void resetToOffMode() {
        tradeBackgroundPolicy.setAll("OFF", 200);
    }

    @Test
    void offModeAcceptsMismatchedPartiesAndNoDocuments() {
        BillRecord bill = issueBill();
        InboundResult result = send(
            bill,
            "OT01",
            "BB01",
            null,
            null,
            partyXml(bill.getPayeeChannelCode(), "DIRECT",
                bill.getPayeeParticipantIdentifier()),
            partyXml(bill.getDrawerChannelCode(), "DIRECT",
                bill.getDrawerParticipantIdentifier()),
            null,
            "",
            ""
        );
        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(tradeInfoMapper.findActiveByBehaviorKey(
            bill.getPackageNo(),
            "0",
            "BB01",
            "0"
        )).isNotNull();
    }

    @Test
    void basicModeEnforcesDocumentRulesButNotParties() {
        BillRecord bill = issueBill();
        tradeBackgroundPolicy.setAll("BASIC", 200);
        InboundResult empty = send(
            bill,
            "OT01",
            "BB01",
            null,
            null,
            partyXml(bill.getPayeeChannelCode(), "DIRECT",
                bill.getPayeeParticipantIdentifier()),
            partyXml(bill.getDrawerChannelCode(), "DIRECT",
                bill.getDrawerParticipantIdentifier()),
            null,
            "",
            ""
        );
        assertThat(empty.getStatus()).isEqualTo("REJECTED");
        assertThat(empty.getResultMessage()).contains("TRADE_INFO_DOCUMENT_MISSING");

        InboundResult mismatched = send(
            bill,
            "OT01",
            "BB01",
            null,
            null,
            partyXml(bill.getPayeeChannelCode(), "DIRECT",
                bill.getPayeeParticipantIdentifier()),
            partyXml(bill.getDrawerChannelCode(), "DIRECT",
                bill.getDrawerParticipantIdentifier()),
            null,
            contract("C-001"),
            ""
        );
        assertThat(mismatched.getStatus())
            .as(mismatched.getResultMessage())
            .isEqualTo("COMPLETED");
    }

    @Test
    void documentLimitIsConfigurable() {
        BillRecord bill = issueBill();
        tradeBackgroundPolicy.setAll("BASIC", 2);
        InboundResult result = send(
            bill,
            "OT01",
            "BB01",
            null,
            null,
            partyXml(bill.getDrawerChannelCode(), "DIRECT",
                bill.getDrawerParticipantIdentifier()),
            partyXml(bill.getPayeeChannelCode(), "DIRECT",
                bill.getPayeeParticipantIdentifier()),
            null,
            contract("C-001") + contract("C-002") + contract("C-003"),
            ""
        );
        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage())
            .contains("TRADE_INFO_DOCUMENT_LIMIT_EXCEEDED");
    }

    @Test
    void strictModeRejectsMismatchedParties() {
        BillRecord bill = issueBill();
        tradeBackgroundPolicy.setAll("STRICT", 200);
        InboundResult result = send(
            bill,
            "OT01",
            "BB01",
            null,
            null,
            partyXml(bill.getPayeeChannelCode(), "DIRECT",
                bill.getPayeeParticipantIdentifier()),
            partyXml(bill.getDrawerChannelCode(), "DIRECT",
                bill.getDrawerParticipantIdentifier()),
            null,
            contract("C-001"),
            ""
        );
        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("TRADE_INFO_PARTY_MISMATCH");
    }

    @Test
    void twoEndorsementBehaviorsRegisterSeparately() {
        BillRecord bill = issueBill();
        InboundResult first = send(
            bill,
            "OT01",
            "BB02",
            "1",
            null,
            partyXml(bill.getPayeeChannelCode(), "DIRECT",
                bill.getPayeeParticipantIdentifier()),
            partyXml("100598", "DIRECT", "000023329"),
            null,
            contract("C-END-1"),
            ""
        );
        assertThat(first.getStatus())
            .as(first.getResultMessage())
            .isEqualTo("COMPLETED");

        InboundResult second = send(
            bill,
            "OT01",
            "BB02",
            "2",
            null,
            partyXml("100598", "DIRECT", "000023329"),
            partyXml("100598", "DIRECT", "000023330"),
            null,
            contract("C-END-2"),
            ""
        );
        assertThat(second.getStatus())
            .as(second.getResultMessage())
            .isEqualTo("COMPLETED");

        InboundResult duplicated = send(
            bill,
            "OT01",
            "BB02",
            "1",
            null,
            partyXml(bill.getPayeeChannelCode(), "DIRECT",
                bill.getPayeeParticipantIdentifier()),
            partyXml("100598", "DIRECT", "000023329"),
            null,
            contract("C-END-3"),
            ""
        );
        assertThat(duplicated.getStatus()).isEqualTo("REJECTED");
        assertThat(duplicated.getResultMessage())
            .contains("TRADE_INFO_ALREADY_REGISTERED");

        TradeInfoRecord seqOne = tradeInfoMapper.findActiveByBehaviorKey(
            bill.getPackageNo(),
            "0",
            "BB02",
            "1"
        );
        TradeInfoRecord seqTwo = tradeInfoMapper.findActiveByBehaviorKey(
            bill.getPackageNo(),
            "0",
            "BB02",
            "2"
        );
        assertThat(seqOne).isNotNull();
        assertThat(seqTwo).isNotNull();
        assertThat(seqOne.getId()).isNotEqualTo(seqTwo.getId());

        InboundResult queryOne = sendQuery(bill, "BB02", "1");
        assertThat(queryOne.getStatus())
            .as(queryOne.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(latestResponseXml(queryOne))
            .contains("<ContNo>C-END-1</ContNo>")
            .contains("<BillBehSeq>1</BillBehSeq>");

        InboundResult queryTwo = sendQuery(bill, "BB02", "2");
        assertThat(queryTwo.getStatus()).isEqualTo("COMPLETED");
        assertThat(latestResponseXml(queryTwo))
            .contains("<ContNo>C-END-2</ContNo>")
            .contains("<BillBehSeq>2</BillBehSeq>");

        InboundResult queryMissing = sendQuery(bill, "BB02", "9");
        assertThat(queryMissing.getStatus()).isEqualTo("REJECTED");
        assertThat(queryMissing.getResultMessage())
            .contains("TRADE_INFO_NOT_FOUND");
    }

    @Test
    void extensionsAndAccountsAreReplayedInCim033() {
        BillRecord bill = issueBill();
        String buyer = "<AppBrId>" + bill.getDrawerChannelCode() + "</AppBrId>"
            + "<NoDrtPtcptInf>"
            + "<Name>购买方企业</Name>"
            + "<SocCode>91330000BUYER0001</SocCode>"
            + "<DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>TICKET001</Acct></CdAcctInf>"
            + "<BrAcctInf><AcctName>购买方企业</AcctName>"
            + "<Acct>BANK001</Acct><OpenBrId>100000001</OpenBrId></BrAcctInf>"
            + "</NoDrtPtcptInf>";
        String extensions = "<ExtInfs>"
            + "<ExtInf><Name>PlatformCode</Name><Value>SCM-001</Value></ExtInf>"
            + "<ExtInf><Name>BizBatch</Name><Value>B-20261126</Value></ExtInf>"
            + "</ExtInfs>";
        InboundResult result = send(
            bill,
            "OT01",
            "BB01",
            null,
            null,
            buyer,
            partyXml(bill.getPayeeChannelCode(), "DIRECT",
                bill.getPayeeParticipantIdentifier()),
            extensions,
            contract("C-001"),
            ""
        );
        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");

        TradeInfoRecord record = tradeInfoMapper.findActiveByBehaviorKey(
            bill.getPackageNo(),
            "0",
            "BB01",
            "0"
        );
        assertThat(tradeInfoMapper.findExtensions(record.getId())).hasSize(2);

        InboundResult query = sendQuery(bill, "BB01", null);
        assertThat(query.getStatus()).isEqualTo("COMPLETED");
        String xml = latestResponseXml(query);
        assertThat(xml)
            .contains("<Name>购买方企业</Name>")
            .contains("<CdAcctInf><Acct>TICKET001</Acct></CdAcctInf>")
            .contains("<BrAcctInf>")
            .contains("<AcctName>购买方企业</AcctName>")
            .contains("<OpenBrId>100000001</OpenBrId>")
            .contains("<ExtInfs>")
            .contains("<Name>PlatformCode</Name><Value>SCM-001</Value>")
            .contains("<Name>BizBatch</Name><Value>B-20261126</Value>")
            .contains("<CdRange>0</CdRange>");
        xsdValidationService.validate(
            "CIM.033.001",
            "D",
            xml.getBytes(StandardCharsets.UTF_8)
        );
    }

    @Test
    void parameterLimitsAreValidated() {
        tradeBackgroundPolicy.setAll("BASIC", 50);
        assertThat(tradeBackgroundPolicy.getMode()).isEqualTo("BASIC");
        assertThat(tradeBackgroundPolicy.getDocumentLimit()).isEqualTo(50);

        assertThatThrownBy(() -> tradeBackgroundPolicy.setAll("UNKNOWN", 50))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                exception -> assertThat(exception.getCode())
                    .isEqualTo("TRADE_VALIDATION_PARAMETER_INVALID")
            );
        assertThatThrownBy(() -> tradeBackgroundPolicy.setAll("BASIC", 0))
            .isInstanceOf(BusinessValidationException.class);
        assertThatThrownBy(() -> tradeBackgroundPolicy.setAll("BASIC", 201))
            .isInstanceOf(BusinessValidationException.class);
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

    private String contract(String contNo) {
        return "<ContInf>"
            + "<ContType>TIT01</ContType><ContTraMod>TM01</ContTraMod>"
            + "<ContNo>" + contNo + "</ContNo>"
            + "<Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<ContAmt Ccy=\"CNY\">100.00</ContAmt>"
            + "</ContInf>";
    }

    /**
     * 生成参与者 XML：DIRECT 输出直接主体，INDIRECT 输出带账户的非直接主体。
     */
    private String partyXml(String channel, String kind, String identifier) {
        if ("INDIRECT".equals(kind)) {
            return "<AppBrId>" + channel + "</AppBrId>"
                + "<NoDrtPtcptInf><Name>" + identifier + "</Name>"
                + "<SocCode>" + identifier + "</SocCode>"
                + "<DistTp>DT01</DistTp></NoDrtPtcptInf>";
        }
        return SampleParticipantXml.direct(channel, identifier);
    }

    private InboundResult send(
        BillRecord bill,
        String registrationType,
        String behavior,
        String behaviorSeq,
        String subrange,
        String buyerXml,
        String sellerXml,
        String extensions,
        String contracts,
        String invoices
    ) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + (subrange == null ? "0" : subrange) + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount() + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt>"
            + "<BillBeh>" + behavior + "</BillBeh>"
            + (behaviorSeq == null
                ? ""
                : "<BillBehSeq>" + behaviorSeq + "</BillBehSeq>")
            + "</DraftBasicInf>"
            + "<RgstInf><RgstDt>"
            + DATE.format(businessDateProvider.currentDate())
            + "</RgstDt><RgstType>" + registrationType + "</RgstType>"
            + "<TraAmt Ccy=\"CNY\">" + bill.getFaceAmount() + "</TraAmt>"
            + "<TraMod>TM01</TraMod></RgstInf>"
            + "<RgstPsnInf>" + buyerXml + "</RgstPsnInf>"
            + "<SlfInf>" + buyerXml + "</SlfInf>"
            + "<CpInf>" + sellerXml + "</CpInf>"
            + contracts
            + invoices
            + (extensions == null ? "" : extensions)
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
        String behavior,
        String sequence
    ) {
        String channel = bill.getDrawerChannelCode();
        String participant = bill.getDrawerParticipantIdentifier();
        String idParticipant = "100000".equals(channel)
            ? "100000001"
            : participant;
        String messageId = messageIdService.nextChannelMessageId(
            channel,
            idParticipant
        );
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<QryPsnInf>"
            + SampleParticipantXml.direct(channel, participant)
            + "</QryPsnInf>"
            + "<QryInf><QryDt>"
            + DATE.format(businessDateProvider.currentDate())
            + "</QryDt></QryInf>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>0</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount() + "</CdAmt>"
            + "<BillBeh>" + behavior + "</BillBeh>"
            + (sequence == null
                ? ""
                : "<BillBehSeq>" + sequence + "</BillBehSeq>")
            + "</DraftBasicInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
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

    private String latestResponseXml(InboundResult result) {
        MessageRecord response = messageMapper
            .findByCorrelationId(result.getTraceId())
            .stream()
            .filter(message -> "CIM.033.001".equals(message.getMessageCode()))
            .reduce((first, second) -> second)
            .orElse(null);
        assertThat(response).isNotNull();
        return messageMapper.findPayload(response.getId()).getRawXml();
    }
}
