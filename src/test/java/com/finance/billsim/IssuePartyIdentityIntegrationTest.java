package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 出票信息登记参与方同一人规则回归。
 *
 * <p>覆盖银票/财票出票人与收款人、商票承兑人与收款人、同一企业不同票据账户，
 * 以及商票允许出票人与收款人相同的例外分支。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-issue-party-identity;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class IssuePartyIdentityIntegrationTest {
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Test
    void rejectsBankBillWhenDrawerAndPayeeAreSameEnterprise() {
        InboundResult result = issue("AC01", "A-CORP", "A-CORP", true);

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("出票人与收款人不能为同一人");
    }

    @Test
    void rejectsBankBillWhenPayeeUsesAnotherAccountOfTheSameEnterprise() {
        InboundResult result = issue("AC01", "A-CORP", "A-ENHANCER", true);

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("出票人与收款人不能为同一人");
    }

    @Test
    void allowsBankBillWhenDrawerAndPayeeAreDifferentEnterprisesOnSameChannel() {
        InboundResult result = issue("AC01", "C-CORP", "A-CORP", true);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void rejectsCommercialBillWhenAcceptorAndPayeeAreSameEnterprise() {
        InboundResult result = issueWithPayeeChannel(
            "AC02",
            "A-CORP",
            properties.getParticipantB().getChannelCode(),
            "B-CORP",
            false
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("承兑人与收款人不能为同一人");
    }

    @Test
    void allowsCommercialBillWhenDrawerAndPayeeAreSameEnterprise() {
        InboundResult result = issue("AC02", "A-CORP", "A-CORP", false);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
    }

    /**
     * 组装并提交一条出票登记上行报文，收款人固定使用渠道 A。
     *
     * @param billType 票据种类 AC01 或 AC02。
     * @param drawerIdentifier 出票人企业标识。
     * @param payeeIdentifier 收款人企业标识。
     * @param bankAcceptor 承兑人是否为机构参与者。
     *
     * @return 返回统一入站处理结果。
     */
    private InboundResult issue(
        String billType,
        String drawerIdentifier,
        String payeeIdentifier,
        boolean bankAcceptor
    ) {
        return issueWithPayeeChannel(
            billType,
            drawerIdentifier,
            properties.getParticipantA().getChannelCode(),
            payeeIdentifier,
            bankAcceptor
        );
    }

    /**
     * 组装并提交一条出票登记上行报文。
     *
     * @param billType 票据种类 AC01 或 AC02。
     * @param drawerIdentifier 出票人企业标识。
     * @param payeeChannel 收款人所在渠道。
     * @param payeeIdentifier 收款人企业标识。
     * @param bankAcceptor 承兑人是否为机构参与者。
     *
     * @return 返回统一入站处理结果。
     */
    private InboundResult issueWithPayeeChannel(
        String billType,
        String drawerIdentifier,
        String payeeChannel,
        String payeeIdentifier,
        boolean bankAcceptor
    ) {
        LocalDate businessDate = businessDateProvider.currentDate();
        String messageId = messageIdService.nextParticipantAMessageId();
        String acceptorXml = bankAcceptor
            ? SampleParticipantXml.direct(
                properties.getParticipantB().getChannelCode(),
                properties.getParticipantB().getParticipantCode()
            )
            : SampleParticipantXml.enterprise(
                properties.getParticipantB().getChannelCode(),
                "B-CORP"
            );
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(LocalDateTime.now()) + "</CreDtTm></MsgId>"
            + "<DwrInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                drawerIdentifier
            )
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt>"
            + "<BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>" + billType + "</CdType>"
            + "<CdSource>CS01</CdSource><IssDt>" + DATE.format(businessDate) + "</IssDt>"
            + "<DueDt>" + DATE.format(businessDate.plusMonths(3)) + "</DueDt></DraftInf>"
            + "<AcptPsnInf>" + acceptorXml + "</AcptPsnInf>"
            + "<PyeeInf>"
            + SampleParticipantXml.enterprise(
                payeeChannel,
                payeeIdentifier
            )
            + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.001.001",
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            properties.getParticipantB().getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }
}
