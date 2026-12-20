package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.SampleLifecycleService;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * CIM.024 票据信息查询到 CIM.025 应答的集成测试。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-cim024;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class Cim024QueryIntegrationTest {
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private SampleLifecycleService sampleLifecycleService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private SimulatorProperties properties;

    @Test
    @Transactional
    void holderQueryReturnsFullDetailWithoutHistory() {
        BillRecord bill = acceptedBill();
        String messageId = messageIdService.nextParticipantAMessageId();
        String body = queryBody(
            messageId,
            "100000",
            "A-CORP",
            "A-CORP",
            bill,
            "CQT01"
        );
        InboundResult result = inboundMessageService.handle(header(
            "CIM.024.001",
            messageId,
            "100000",
            body
        ));

        MessageRecord response = cim025(result);
        String xml = messageMapper.findPayload(response.getId()).getRawXml();
        assertThat(xml)
            .contains("<BizCtrlInf><PrcCd>" + properties.getSuccessCode())
            .contains("<OrgnlMsgId><Id>" + messageId + "</Id>")
            .contains("<DwrInf>")
            .contains("<AcptPsnInf>")
            .contains("<PyeeInf>")
            .contains("<RlvBnkInf>")
            .contains("<HldrInf>")
            .doesNotContain("<HistoryInf>");
    }

    @Test
    @Transactional
    void nonHolderQueryReturnsFailureWithoutBillBody() {
        BillRecord bill = acceptedBill();
        String messageId = messageIdService.nextVirtualBMessageId();
        String body = queryBody(
            messageId,
            "200000",
            "B-CORP",
            "B-CORP",
            bill,
            "CQT01"
        );
        InboundResult result = inboundMessageService.handle(header(
            "CIM.024.001",
            messageId,
            "200000",
            body
        ));

        MessageRecord response = cim025(result);
        String xml = messageMapper.findPayload(response.getId()).getRawXml();
        assertThat(xml)
            .contains("<BizCtrlInf><PrcCd>" + properties.getFailureCode())
            .contains("<PrcMsg>")
            .doesNotContain("<DraftBasicInf>")
            .doesNotContain("<HistoryInf>");
    }

    /**
     * 创建一张已承兑、持票人为 A-CORP 的票据。
     */
    private BillRecord acceptedBill() {
        sampleLifecycleService.issueBankBill();
        sampleLifecycleService.promptAcceptance();
        BillRecord bill = businessMapper.findFirstBillByStatus("已承兑");
        assertThat(bill).isNotNull();
        return bill;
    }

    /**
     * 构造 CIM.024 报文体。
     */
    private String queryBody(
        String messageId,
        String channelCode,
        String name,
        String account,
        BillRecord bill,
        String queryType
    ) {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        String subrange = String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        );
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<QryPsnInf><AppBrId>" + channelCode + "</AppBrId>"
            + "<NoDrtPtcptInf><Name>" + name + "</Name>"
            + "<SocCode>" + account + "</SocCode><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>" + account + "</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf></QryPsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiQry><QryType>" + queryType + "</QryType><QryDt>"
            + businessDateProvider.currentDate() + "</QryDt></BusiQry>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">"
            + bill.getFaceAmount().setScale(2).toPlainString()
            + "</CdAmt><StdAmt Ccy=\"CNY\">"
            + bill.getStandardAmount().setScale(2).toPlainString()
            + "</StdAmt></DraftBasicInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装并编码上行传输报文。
     */
    private byte[] header(
        String messageCode,
        String messageId,
        String senderChannel,
        String body
    ) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            senderChannel,
            properties.getExchangeChannelCode(),
            senderChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 从处理结果中取出 CIM.025 应答。
     */
    private MessageRecord cim025(InboundResult result) {
        List<MessageRecord> messages =
            messageMapper.findByCorrelationId(result.getTraceId());
        return messages.stream()
            .filter(message -> "CIM.025.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(() -> new AssertionError(
                "CIM.025 response was not generated: " + result.getResultMessage()
            ));
    }
}
