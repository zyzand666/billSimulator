package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.SampleLifecycleService;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.ScenarioService;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-lifecycle;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class BillLifecycleIntegrationTest {
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private SampleLifecycleService sampleLifecycleService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private SimulationMapper simulationMapper;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private ScenarioService scenarioService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private SimulatorXmlWriter xmlWriter;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void registersIssueAndCompletesAcceptance() throws Exception {
        InboundResult issue = sampleLifecycleService.issueBankBill();
        assertThat(issue.getStatus()).isEqualTo("COMPLETED");

        MessagePayloadRecord inboundPayload =
            messageMapper.findPayload(issue.getMessageInstanceId());
        assertThat(inboundPayload).isNotNull();
        assertThat(inboundPayload.getRawHeader()).hasSize(191);
        assertThat(inboundPayload.getRawHeader())
            .startsWith("{H:")
            .endsWith("}\r\n")
            .contains("NES.001.001");
        assertThat(inboundPayload.getRawTransportBytes())
            .hasSize(191 + inboundPayload.getBodyLength());
        mockMvc.perform(get("/api/messages/{id}", issue.getMessageInstanceId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rawTransportMessage").value(startsWith("{H:")));

        List<MessageRecord> issueMessages = messageMapper.findByCorrelationId(issue.getTraceId());
        assertThat(issueMessages).hasSize(2);
        assertThat(issueMessages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("NES.001.001", "CIM.001.002");
        assertThat(issueMessages).allSatisfy(message -> {
            assertThat(message.getSenderChannelCode()).isNotBlank();
            assertThat(message.getReceiverChannelCode()).isNotBlank();
            assertThat(message.getSenderDisplayName()).isNotBlank();
            assertThat(message.getReceiverDisplayName()).isNotBlank();
            assertThat(message.getSenderShortName()).isNotBlank();
            assertThat(message.getReceiverShortName()).isNotBlank();
        });
        MessageRecord issueConfirmation = issueMessages.stream()
            .filter(message -> "CIM.001.002".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(messageMapper.findPayload(issueConfirmation.getId()).getRawXml())
            .contains("<PrcCd>R0I000000</PrcCd>");
        assertThat(issueConfirmation.getBusinessResultStatus()).isEqualTo("SUCCESS");

        BillRecord issuedBill = businessMapper.findFirstBillByStatus("已出票");
        assertThat(issuedBill).isNotNull();
        assertThat(issuedBill.getPackageNo()).startsWith("5");
        assertThat(issuedBill.getPackageNo()).hasSize(30);
        assertThat(issuedBill.getPackageNo()).matches("\\d{30}");
        assertThat(issuedBill.getPackageNo().substring(1, 13))
            .isEqualTo("100000000001");
        assertThat(issuedBill.getPackageNo().substring(13, 21))
            .isEqualTo(LocalDate.now(ZoneId.of("Asia/Shanghai")).toString().replace("-", ""));
        assertThat(issuedBill.getPackageNo().substring(21, 29)).matches("\\d{8}");
        assertThat(issuedBill.getPackageNo().charAt(29)).isEqualTo('0');
        mockMvc.perform(get("/api/bills/{id}/conversation", issuedBill.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$").isArray())
            .andExpect(jsonPath("$[0].messageCode").exists())
            .andExpect(jsonPath("$[0].senderDisplayName").exists());
        mockMvc.perform(get("/api/bills/{id}", issuedBill.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.packageNo").value(issuedBill.getPackageNo()))
            .andExpect(jsonPath("$.issueDate").exists())
            .andExpect(jsonPath("$.dueDate").exists())
            .andExpect(jsonPath("$.drawerParticipantIdentifier").exists())
            .andExpect(jsonPath("$.acceptorParticipantIdentifier").exists());
        mockMvc.perform(get("/api/bills/{id}", 999999999L))
            .andExpect(status().isNotFound());
        assertThat(issuedBill.getBillType()).isEqualTo("AC01");
        assertThat(issuedBill.getRangeStartNo()).isEqualTo(1L);
        assertThat(issuedBill.getRangeEndNo()).isEqualTo(100000L);
        assertThat(issueMessages)
            .allSatisfy(message -> {
                assertThat(message.getBusinessPackageNo())
                    .isEqualTo(issuedBill.getPackageNo());
                assertThat(message.getBusinessSubrange())
                    .isEqualTo("000000000001,000000100000");
            });

        InboundResult acceptance = sampleLifecycleService.promptAcceptance();
        assertThat(acceptance.getStatus()).isEqualTo("COMPLETED");

        List<MessageRecord> acceptanceMessages =
            messageMapper.findByCorrelationId(acceptance.getTraceId());
        assertThat(acceptanceMessages).hasSize(7);
        assertThat(acceptanceMessages)
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder(
                "NES.002.001",
                "CIM.001.002",
                "CIM.003.002",
                "CIM.025.001",
                "CIM.004.002",
                "CIM.001.002",
                "CIM.004.002"
            );

        BillRecord acceptedBill = businessMapper.findBillById(issuedBill.getId());
        assertThat(acceptedBill.getBillStatus()).isEqualTo("已承兑");
        assertThat(acceptedBill.getCirculationFlag()).isEqualTo("待收票");
    }

    @Test
    @Transactional
    void completesAcceptanceForReportedDrawerChannel() {
        String packageNo = "500000002312920261113000000999";
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        BillRecord bill = new BillRecord();
        bill.setPackageNo(packageNo);
        bill.setOriginalPackageNo(packageNo);
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(100000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS01");
        bill.setFaceAmount(new BigDecimal("1000.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(today);
        bill.setDueDate(today.plusMonths(6));
        bill.setBillStatus("已出票");
        bill.setCirculationFlag("待收票");
        bill.setRiskStatus("RS00");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode("100596");
        bill.setCurrentHolderParticipantIdentifier("10000100001");
        bill.setCurrentHolderChannelCode("100596");
        bill.setDrawerParticipantCode("100596");
        bill.setDrawerParticipantIdentifier("10000100001");
        bill.setDrawerChannelCode("100596");
        bill.setAcceptorParticipantCode("100598");
        bill.setAcceptorParticipantIdentifier("000023329");
        bill.setAcceptorChannelCode("100598");
        bill.setPayeeParticipantCode("100597");
        bill.setPayeeParticipantIdentifier("20000100001");
        bill.setPayeeChannelCode("100597");
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        bill.setOverdueFlag(0);
        businessMapper.insertBill(bill);

        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        String messageId = "100596" + "000023129"
            + DateTimeFormatter.BASIC_ISO_DATE.format(now.toLocalDate())
            + "1625000001";
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DwrInf><AppBrId>100596</AppBrId><NoDrtPtcptInf>"
            + "<Name>对接账户1</Name><SocCode>HH1000000111002000</SocCode><DistTp>DT02</DistTp>"
            + "<BrAcctInf><AcctName>对接账户1</AcctName><Acct>10000100001</Acct>"
            + "<OpenBrId>000023129</OpenBrId></BrAcctInf></NoDrtPtcptInf></DwrInf>"
            + "<SgntrMk><PrxySgntr>PS01</PrxySgntr><PtcptSgntr>1</PtcptSgntr></SgntrMk>"
            + "<DraftBasicInf><CdNo>" + packageNo + "</CdNo>"
            + "<CdRange>000000000001,000000100000</CdRange>"
            + "<CdAmt Ccy=\"CNY\">1000.00</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<BusiInf><Dt>" + today + "</Dt><BusiCategory>BC02</BusiCategory>"
            + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.002.001",
            messageId,
            "100596",
            "000000",
            "100596",
            "100598",
            "U"
        );

        InboundResult result = inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        BillRecord accepted = businessMapper.findBillByPackageNo(packageNo);
        assertThat(accepted.getBillStatus()).isEqualTo("已承兑");
        assertThat(accepted.getCirculationFlag()).isEqualTo("待收票");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .filteredOn(message -> "CIM.004.002".equals(message.getMessageCode()))
            .filteredOn(message -> "EX_TO_B".equals(message.getLogicalDirection()))
            .hasSize(1);
        List<MessageRecord> billMessages =
            messageMapper.findByBusinessPackageNo(packageNo);
        assertThat(billMessages).isNotEmpty();
        assertThat(billMessages).allSatisfy(message -> {
            assertThat(message.getBusinessPackageNo()).isEqualTo(packageNo);
            assertThat(message.getBusinessSubrange())
                .isEqualTo("000000000001,000000100000");
        });
    }

    @Test
    @Transactional
    void rejectsDrawerBranchForIssueRegistration() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDate issueDate = now.toLocalDate();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DwrInf><AppBrId>100000</AppBrId>"
            + "<DrtPtcptInf><PtcptId>100000001</PtcptId></DrtPtcptInf></DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + issueDate + "</Dt><BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf><CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">100.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType><CdSource>CS01</CdSource>"
            + "<IssDt>" + issueDate + "</IssDt><DueDt>" + issueDate.plusMonths(6)
            + "</DueDt></DraftInf>"
            + "<AcptPsnInf><AppBrId>200000</AppBrId>"
            + "<DrtPtcptInf><PtcptId>200000001</PtcptId></DrtPtcptInf></AcptPsnInf>"
            + "<PyeeInf><AppBrId>200000</AppBrId>"
            + "<DrtPtcptInf><PtcptId>200000001</PtcptId></DrtPtcptInf></PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.001.001",
            messageId,
            "100000",
            "000000",
            "100000",
            "200000",
            "U"
        );

        InboundResult result = inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("出票人必须为企业");
    }

    @Test
    void rejectsEnterpriseAcceptorForBankBill() {
        long billCountBefore = businessMapper.countBillPage(
            "", "", "", "", "", "", "", null, null);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        LocalDate issueDate = now.toLocalDate();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DwrInf><AppBrId>100000</AppBrId>"
            + "<NoDrtPtcptInf><SocCode>A-CORP</SocCode><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>A-CORP</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf></DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + issueDate + "</Dt><BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">100.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType>"
            + "<CdSource>CS01</CdSource><IssDt>" + issueDate
            + "</IssDt><DueDt>" + issueDate.plusMonths(6) + "</DueDt></DraftInf>"
            + "<AcptPsnInf><AppBrId>200000</AppBrId>"
            + "<NoDrtPtcptInf><SocCode>B-CORP</SocCode><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>B-CORP</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf></AcptPsnInf>"
            + "<PyeeInf><AppBrId>200000</AppBrId>"
            + "<NoDrtPtcptInf><SocCode>B-CORP</SocCode><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>B-CORP</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf></PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.001.001",
            messageId,
            "100000",
            "000000",
            "100000",
            "200000",
            "U"
        );

        InboundResult result = inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("承兑人必须为银行或财务公司");
        assertThat(businessMapper.countBillPage("", "", "", "", "", "", "", null, null))
            .isEqualTo(billCountBefore);
    }

    @Test
    void routesReportedExternalChannelToUnifiedCallbackWithoutVirtualResponse() {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        BillRecord bill = new BillRecord();
        bill.setPackageNo("590000000000120261113000000001");
        bill.setOriginalPackageNo(bill.getPackageNo());
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(100000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS01");
        bill.setFaceAmount(new BigDecimal("1000.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(today);
        bill.setDueDate(today.plusMonths(6));
        bill.setBillStatus("已出票");
        bill.setCirculationFlag("待收票");
        bill.setRiskStatus("RS00");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("A-CORP");
        bill.setCurrentHolderChannelCode("100000");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("A-CORP");
        bill.setDrawerChannelCode("100000");
        bill.setAcceptorParticipantCode("900001001");
        bill.setAcceptorParticipantIdentifier("900001");
        bill.setAcceptorChannelCode("900001");
        bill.setPayeeParticipantCode("200000001");
        bill.setPayeeParticipantIdentifier("B-CORP");
        bill.setPayeeChannelCode("200000");
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        businessMapper.insertBill(bill);
        BranchParticipantRecord externalBranch = new BranchParticipantRecord();
        externalBranch.setBusinessChannelCode("900001");
        externalBranch.setParticipantCode("900001001");
        externalBranch.setBranchType("2");
        externalBranch.setBranchClass("202");
        externalBranch.setFullNameZh("外部报备测试机构");
        externalBranch.setBranchStatus("ST01");
        externalBranch.setSystemBankCode("900000000001");
        subjectMapper.insertBranch(externalBranch);

        InboundResult result = sampleLifecycleService.promptAcceptance();

        assertThat(result.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(result.getResultMessage()).contains("forwarded to external participant");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_virtual_action",
            Integer.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE target_participant_code = '900001'",
            Integer.class
        )).isEqualTo(2);
        assertThat(jdbcTemplate.queryForList(
            "SELECT DISTINCT target_participant_code FROM sim_outbox ORDER BY target_participant_code",
            String.class
        )).containsExactly("100000001", "900001");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .doesNotContain("CIM.004.002");

        MessageRecord externalApplication = messageMapper
            .findByCorrelationId(result.getTraceId())
            .stream()
            .filter(message -> "NES.002.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        LocalDateTime responseTime = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        String responseId = "900001900001001"
            + today.toString().replace("-", "")
            + "9000000001";
        String responseBody = xmlWriter.cim004(
            responseId,
            responseTime,
            externalApplication.getMessageId(),
            externalApplication.getMessageCreatedAt(),
            "900001",
            "900001",
            "SU00",
            null,
            "外部报备渠道真实签收",
            null,
            false
        );
        TransportHeader responseHeader = headerFactory.outgoing(
            "CIM.004.002",
            responseId,
            "900001",
            "000000",
            "900001",
            "000000",
            "U"
        );

        InboundResult externalResponse = inboundMessageService.handle(
            headerCodec.assemble(
                responseHeader,
                responseBody.getBytes(StandardCharsets.UTF_8)
            )
        );

        assertThat(externalResponse.getStatus())
            .as(externalResponse.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(externalResponse.getResultMessage())
            .contains("manual approval accepted");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_virtual_action",
            Integer.class
        )).isZero();
        assertThat(businessMapper.findBillById(bill.getId()).getBillStatus())
            .isEqualTo("已承兑");
        assertThat(jdbcTemplate.queryForList(
            "SELECT DISTINCT target_participant_code FROM sim_outbox "
                + "WHERE target_participant_code IN ('100000001', '900001') "
                + "ORDER BY target_participant_code",
            String.class
        )).containsExactly("100000001", "900001");
    }

    @Test
    void persistsXsdFailureWithRawTransportAndStructuredError() {
        TransportHeader header = headerFactory.outgoing(
            "NES.001.001",
            "10000000000000000002",
            "100000",
            "000000",
            "100000",
            "000000",
            "U"
        );
        byte[] payload = headerCodec.assemble(
            header,
            (
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                    + "<MsgId><Id>100000100000001202611120000000021</Id></MsgId>"
                    + "<OrgnlMsgId><Id>100000100000001202611120000000020</Id></OrgnlMsgId>"
                    + "<CdNo>500000000000000000000000000021</CdNo>"
                    + "</MainBody></Document>"
            ).getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> inboundMessageService.handle(payload))
            .isInstanceOf(ProtocolException.class)
            .hasMessageContaining("XSD");

        ProtocolFailureRecord failure = simulationMapper.findRecentProtocolFailures(10).stream()
            .filter(item -> "XSD_VALIDATION_FAILED".equals(item.getErrorCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(failure.getFailureStage()).isEqualTo("XSD");
        assertThat(failure.getMessageId())
            .isEqualTo("100000100000001202611120000000021");
        assertThat(failure.getOriginalMessageId())
            .isEqualTo("100000100000001202611120000000020");
        assertThat(failure.getBusinessPackageNo())
            .isEqualTo("500000000000000000000000000021");
        assertThat(failure.getRawHeader()).hasSize(191);
        assertThat(failure.getRawTransportBytes()).hasSizeGreaterThan(191);
    }

    @Test
    void persistsPayloadShorterThanTransportHeader() {
        byte[] payload = "SHORT-PAYLOAD".getBytes(StandardCharsets.US_ASCII);
        long failureCountBefore =
            simulationMapper.countProtocolFailures(
                "", "", "", null, null, "", "", "", "", "", "", null, null);

        assertThatThrownBy(() -> inboundMessageService.handle(payload))
            .isInstanceOf(ProtocolException.class)
            .hasMessageContaining("191");

        assertThat(simulationMapper.countProtocolFailures(
            "", "", "", null, null, "", "", "", "", "", "", null, null))
            .isEqualTo(failureCountBefore + 1);
        ProtocolFailureRecord failure =
            simulationMapper.findRecentProtocolFailures(1).get(0);
        assertThat(failure.getErrorCode()).isEqualTo("HEADER_TOO_SHORT");
        assertThat(failure.getFailureStage()).isEqualTo("HEADER");
        assertThat(failure.getRawHeader()).isEqualTo("SHORT-PAYLOAD");
        assertThat(failure.getRawXml()).isNull();
        assertThat(failure.getRawTransportBytes()).isEqualTo(payload);
    }

    @Test
    void restoresIssuedBillWhenAcceptanceIsAutomaticallyRejected() {
        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("acceptance-auto-reject");
        rule.setBusinessType("ACCEPTANCE");
        rule.setAction("AUTO_REJECT");
        scenarioService.create(rule);
        try {
            InboundResult issue = sampleLifecycleService.issueBankBill();
            BillRecord issued = businessMapper.findBillByPackageNo(
                businessMapper.findFirstBillByStatus("已出票").getPackageNo()
            );

            InboundResult acceptance = sampleLifecycleService.promptAcceptance();

            assertThat(issue.getStatus()).isEqualTo("COMPLETED");
            assertThat(acceptance.getStatus()).isEqualTo("COMPLETED");
            assertThat(acceptance.getResultMessage()).contains("rejected");
            BillRecord unchanged = businessMapper.findBillById(issued.getId());
            assertThat(unchanged.getBillStatus()).isEqualTo("已出票");
            assertThat(unchanged.getCirculationFlag()).isEqualTo("待收票");
        } finally {
            scenarioService.setEnabled(rule.getId(), false);
        }
    }

    @Test
    void acceptsIssueInitiatedByNonParticipantAChannel() {
        String messageId = messageIdService.nextVirtualBMessageId();
        LocalDateTime now = LocalDateTime.now();
        LocalDate issueDate = now.toLocalDate();
        LocalDate dueDate = issueDate.plusMonths(6);
        DateTimeFormatter date = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + now.format(DATE_TIME) + "</CreDtTm></MsgId>"
            + "<DwrInf>" + SampleParticipantXml.enterprise("200000", "B-CORP")
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + date.format(issueDate) + "</Dt>"
            + "<BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType>"
            + "<CdSource>CS01</CdSource><IssDt>" + date.format(issueDate)
            + "</IssDt><DueDt>" + date.format(dueDate) + "</DueDt></DraftInf>"
            + "<AcptPsnInf>"
            + SampleParticipantXml.direct("100596", "000023129")
            + "</AcptPsnInf>"
            + "<PyeeInf>"
            + SampleParticipantXml.enterprise("100000", "A-CORP")
            + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.001.001",
            messageId,
            "200000",
            "000000",
            "200000",
            "000000",
            "U"
        );
        InboundResult result = inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            result.getTraceId()
        );
        MessageRecord request = messages.stream()
            .filter(message -> "NES.001.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(request.getSenderParticipantCode()).isEqualTo("200000001");
        assertThat(messages)
            .filteredOn(message -> "CIM.001.002".equals(message.getMessageCode()))
            .allSatisfy(message ->
                assertThat(message.getLogicalDirection()).isEqualTo("EX_TO_B")
            );
        for (MessageRecord generated : messages) {
            MessagePayloadRecord payload = messageMapper.findPayload(generated.getId());
            assertThat(payload).isNotNull();
            assertThat(payload.getRawXml())
                .startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document>");
            assertThat(headerCodec.parse(payload.getRawTransportBytes()).getBody())
                .isEqualTo(payload.getRawXml().getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void rejectsInboundMissingXmlDeclarationAndLeadingWhitespaceAsXmlStageFailure() {
        TransportHeader missingDeclHeader = headerFactory.outgoing(
            "NES.001.001",
            "10000000000000000091",
            "100000",
            "000000",
            "100000",
            "000000",
            "U"
        );
        byte[] missingDeclPayload = headerCodec.assemble(
            missingDeclHeader,
            (
                "<Document><MainBody>"
                    + "<MsgId><Id>100000100000001202611120000000091</Id></MsgId>"
                    + "</MainBody></Document>"
            ).getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> inboundMessageService.handle(missingDeclPayload))
            .isInstanceOfSatisfying(
                ProtocolException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("XML_DECLARATION_REQUIRED")
            );

        ProtocolFailureRecord missingDeclFailure = simulationMapper
            .findRecentProtocolFailures(10).stream()
            .filter(item -> "XML_DECLARATION_REQUIRED".equals(item.getErrorCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(missingDeclFailure.getFailureStage()).isEqualTo("XML");

        TransportHeader leadingSpaceHeader = headerFactory.outgoing(
            "NES.001.001",
            "10000000000000000092",
            "100000",
            "000000",
            "100000",
            "000000",
            "U"
        );
        byte[] leadingSpacePayload = headerCodec.assemble(
            leadingSpaceHeader,
            (
                " <?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
                    + "<MsgId><Id>100000100000001202611120000000092</Id></MsgId>"
                    + "</MainBody></Document>"
            ).getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> inboundMessageService.handle(leadingSpacePayload))
            .isInstanceOfSatisfying(
                ProtocolException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("XML_LEADING_WHITESPACE_INVALID")
            );
    }
}
