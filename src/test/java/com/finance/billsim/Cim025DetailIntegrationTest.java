package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.Cim025History;
import com.finance.billsim.domain.HistoryPartyInfo;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.XsdValidationService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.SampleLifecycleService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * CIM.025 票据详细信息字段级集成测试。
 *
 * <p>验证实际转发链路的参与方、历史行为和状态快照，并用 XSD 校验组装器的完整输出。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-cim025;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class Cim025DetailIntegrationTest {
    @Autowired
    private SampleLifecycleService sampleLifecycleService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private SimulatorXmlWriter xmlWriter;

    @Autowired
    private XsdValidationService xsdValidationService;

    @Test
    @Transactional
    void acceptanceDetailCarriesPartiesHistoryAndProcessingFlag() {
        sampleLifecycleService.issueBankBill();
        InboundResult acceptance = sampleLifecycleService.promptAcceptance();

        MessageRecord detail = messageMapper
            .findByCorrelationId(acceptance.getTraceId())
            .stream()
            .filter(message -> "CIM.025.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("CIM.025 was not generated"));
        String xml = messageMapper.findPayload(detail.getId()).getRawXml();

        assertThat(xml)
            .contains("<DwrInf>")
            .contains("<AcptPsnInf>")
            .contains("<PyeeInf>")
            .contains("<RlvBnkInf>")
            .contains("<HldrInf>")
            .contains("<HistoryInf>")
            .contains("<EndorTp>ET18</EndorTp>")
            .contains("<CdTransFlag>TF0302</CdTransFlag>")
            .contains("<CdSource>CS02</CdSource>");
        // 企业主体必须保留非直接业务主体结构，不能把票据账户号写成 PtcptId。
        assertThat(xml).contains("<DwrInf><AppBrId>100000</AppBrId><NoDrtPtcptInf>");
        assertThat(xml).contains("<HldrInf><AppBrId>100000</AppBrId><NoDrtPtcptInf>");
    }

    @Test
    void writerEmitsFullDetailAndPassesDownstreamXsd() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        Cim025Detail detail = new Cim025Detail();
        detail.setDrawer(enterprise(
            "100596",
            "000023129",
            "ENTHH1000000111002000",
            "对接账户1",
            "HH1000000111002000",
            "ENTHH1000000111002000",
            "6222020000000000001",
            "000023129"
        ));
        detail.setAcceptor(direct("200000", "200000001"));
        detail.setPayee(enterprise(
            "200000",
            "200000001",
            "B-CORP",
            "机构B客户有限公司",
            "91310000MA1K3B001X",
            "ENTHH1000000111003000",
            "6222020000000000002",
            "000023229"
        ));
        detail.setReleaseBank(direct("200000", "200000001"));
        detail.setDiscountBank(direct("100000", "100000001"));
        detail.setHolder(enterprise(
            "100596",
            "000023129",
            "ENTHH1000000111002000",
            "对接账户1",
            "HH1000000111002000",
            "ENTHH1000000111002000",
            "6222020000000000001",
            "000023129"
        ));
        detail.setRecourseScope("OP01");
        detail.setDeliveryOrderNo("RE2021202611270000000001");
        detail.setHistory(Arrays.asList(
            history(detail.getDrawer(), null, "ET18", "00001"),
            history(detail.getDrawer(), detail.getAcceptor(), "ET05", "00002")
        ));

        String xml = xmlWriter.cim025(
            "100596000000000202611270000000001",
            now,
            "100596000000000202611270000000002",
            now.minusSeconds(1),
            "500000000000000000000000000001",
            "000000000001,000000100000",
            new BigDecimal("1000.00"),
            new BigDecimal("0.01"),
            "AC01",
            "CS02",
            now.toLocalDate(),
            now.toLocalDate().plusMonths(6),
            "已收票",
            "可流通",
            "RS00",
            "100596",
            "ENTHH1000000111002000",
            "EM00",
            detail
        );

        assertThat(xml)
            .contains("<DwrInf>")
            .contains("<DlvOrderNo>RE2021202611270000000001</DlvOrderNo>")
            .contains("<AcptPsnInf>")
            .contains("<PyeeInf>")
            .contains("<RlvBnkInf>")
            .contains("<DsctBnkInf>")
            .contains("<HldrInf>")
            .contains("<HistoryInf>")
            .contains("<EndorTp>ET18</EndorTp>")
            .contains("<EndorTp>ET05</EndorTp>")
            .contains("<ExtInfs><ExtInf><Name>RecRange</Name><Value>OP01</Value></ExtInf></ExtInfs>");
        assertThatCode(() -> xsdValidationService.validate(
            "CIM.025.001",
            "D",
            xml.getBytes(StandardCharsets.UTF_8)
        )).doesNotThrowAnyException();
    }

    /**
     * 构造企业参与方。
     */
    private HistoryPartyInfo enterprise(
        String channel,
        String participant,
        String identifier,
        String name,
        String socialCode,
        String ticketAccount,
        String bankAccount,
        String openBank
    ) {
        HistoryPartyInfo party = new HistoryPartyInfo();
        party.setChannelCode(channel);
        party.setParticipantCode(participant);
        party.setIdentifier(identifier);
        party.setNonDirectName(name);
        party.setNonDirectIdentifier(socialCode);
        party.setDistType("DT01");
        party.setTicketAccountNo(ticketAccount);
        party.setBankAccountName(name);
        party.setBankAccountNo(bankAccount);
        party.setOpenBankParticipantCode(openBank);
        return party;
    }

    /**
     * 构造直接参与者。
     */
    private HistoryPartyInfo direct(String channel, String participant) {
        HistoryPartyInfo party = new HistoryPartyInfo();
        party.setChannelCode(channel);
        party.setParticipantCode(participant);
        party.setIdentifier(participant);
        return party;
    }

    /**
     * 构造一条历史行为。
     */
    private Cim025History history(
        HistoryPartyInfo applicant,
        HistoryPartyInfo respondent,
        String endorType,
        String billBehaviorSeq
    ) {
        Cim025History history = new Cim025History();
        history.setApplicant(applicant);
        history.setRespondent(respondent);
        history.setEndorType(endorType);
        history.setDate(LocalDateTime.now(ZoneId.of("Asia/Shanghai")).toLocalDate());
        history.setSignUpMark("SU00");
        history.setBillBehaviorSeq(billBehaviorSeq);
        return history;
    }
}
