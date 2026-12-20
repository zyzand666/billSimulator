package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.ActiveManagementAccountRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseSupplementRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XsdValidationService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessEntityEligibilityService;
import com.finance.billsim.service.BusinessSubjectNotificationService;
import com.finance.billsim.service.BusinessSubjectSampleService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.web.BusinessSubjectNotificationRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:65535/downlink",
    "simulator.runtime-config-path=target/mem-pam-fixes-test-runtime.properties",
    "spring.datasource.url=jdbc:h2:mem:billsim-mem-pam-fixes;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class MemPamFixesIntegrationTest {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private BusinessEntityEligibilityService eligibilityService;

    @Autowired
    private BusinessSubjectNotificationService notificationService;

    @Autowired
    private BusinessSubjectSampleService sampleService;

    @Autowired
    private XsdValidationService xsdValidationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void mem004RevokeFutureRelationKeepsBranchActiveAndCc01UpdatesInPlace() {
        BranchParticipantRecord branch = new BranchParticipantRecord();
        branch.setBusinessChannelCode("100000");
        branch.setParticipantCode("299999991");
        branch.setParticipantBusinessCode("121000003129999999100");
        branch.setBranchType("2");
        branch.setBranchClass("202");
        branch.setFullNameZh("未来承接测试机构");
        branch.setShortNameZh("未来承接");
        branch.setProvinceCode("31");
        branch.setCorporateClass("CC00");
        branch.setBranchStatus("ST01");
        subjectMapper.insertBranch(branch);

        LocalDate today = businessDateProvider.currentDate();
        BusinessSubjectNotificationRequest request = new BusinessSubjectNotificationRequest();
        request.setMessageCode("MEM.004.002");
        request.setChangeType("CC00");
        request.setOriginalParticipantCode("299999991");
        request.setCurrentParticipantCode("100000001");
        request.setEffectiveDate(DATE.format(today.plusDays(5)));
        assertThat(notificationService.send(request).getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(subjectMapper.findBranch("100000", "299999991").getBranchStatus())
            .isEqualTo("ST01");

        request.setChangeType("CC01");
        request.setEffectiveDate(DATE.format(today.plusDays(7)));
        assertThat(notificationService.send(request).getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_branch_relation "
                + "WHERE original_participant_code = '299999991' AND relation_status = 'ACTIVE'",
            Long.class
        )).isEqualTo(1L);

        request.setChangeType("CC02");
        request.setEffectiveDate(DATE.format(today));
        assertThat(notificationService.send(request).getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(subjectMapper.findBranch("100000", "299999991").getBranchStatus())
            .isEqualTo("ST01");
    }

    @Test
    void mem004ValidatesPartiesAndRestoresOnPostponeAndRevoke() {
        BranchParticipantRecord branchA = new BranchParticipantRecord();
        branchA.setBusinessChannelCode("100000");
        branchA.setParticipantCode("299999981");
        branchA.setParticipantBusinessCode("121000003129999998100");
        branchA.setBranchType("2");
        branchA.setBranchClass("202");
        branchA.setFullNameZh("校验测试机构A");
        branchA.setShortNameZh("校验机构A");
        branchA.setProvinceCode("31");
        branchA.setCorporateClass("CC00");
        branchA.setBranchStatus("ST01");
        branchA.setTransactionAccountStatus("ST01");
        branchA.setCustodyAccountStatus("ST01");
        subjectMapper.insertBranch(branchA);

        BranchParticipantRecord branchB = new BranchParticipantRecord();
        branchB.setBusinessChannelCode("100000");
        branchB.setParticipantCode("299999982");
        branchB.setParticipantBusinessCode("121000003129999998200");
        branchB.setBranchType("2");
        branchB.setBranchClass("202");
        branchB.setFullNameZh("校验测试机构B");
        branchB.setShortNameZh("校验机构B");
        branchB.setProvinceCode("31");
        branchB.setCorporateClass("CC00");
        branchB.setBranchStatus("ST01");
        branchB.setTransactionAccountStatus("ST01");
        branchB.setCustodyAccountStatus("ST01");
        subjectMapper.insertBranch(branchB);

        BranchParticipantRecord inactiveBranch = new BranchParticipantRecord();
        inactiveBranch.setBusinessChannelCode("100000");
        inactiveBranch.setParticipantCode("299999983");
        inactiveBranch.setParticipantBusinessCode("121000003129999998300");
        inactiveBranch.setBranchType("2");
        inactiveBranch.setBranchClass("202");
        inactiveBranch.setFullNameZh("已停用测试机构");
        inactiveBranch.setShortNameZh("已停用机构");
        inactiveBranch.setProvinceCode("31");
        inactiveBranch.setCorporateClass("CC00");
        inactiveBranch.setBranchStatus("ST02");
        inactiveBranch.setTransactionAccountStatus("ST02");
        inactiveBranch.setCustodyAccountStatus("ST02");
        subjectMapper.insertBranch(inactiveBranch);

        BranchParticipantRecord canceledBranch = new BranchParticipantRecord();
        canceledBranch.setBusinessChannelCode("100000");
        canceledBranch.setParticipantCode("299999984");
        canceledBranch.setParticipantBusinessCode("121000003129999998400");
        canceledBranch.setBranchType("2");
        canceledBranch.setBranchClass("202");
        canceledBranch.setFullNameZh("已注销测试机构");
        canceledBranch.setShortNameZh("已注销机构");
        canceledBranch.setProvinceCode("31");
        canceledBranch.setCorporateClass("CC00");
        canceledBranch.setBranchStatus("ST03");
        canceledBranch.setTransactionAccountStatus("ST03");
        canceledBranch.setCustodyAccountStatus("ST03");
        subjectMapper.insertBranch(canceledBranch);

        LocalDate today = businessDateProvider.currentDate();

        // 1. 不存在的被承接机构 / 承接机构
        BusinessSubjectNotificationRequest missingOriginal = new BusinessSubjectNotificationRequest();
        missingOriginal.setMessageCode("MEM.004.002");
        missingOriginal.setChangeType("CC00");
        missingOriginal.setOriginalParticipantCode("299999970");
        missingOriginal.setCurrentParticipantCode("100000001");
        missingOriginal.setEffectiveDate(DATE.format(today));
        assertThatThrownBy(() -> notificationService.send(missingOriginal))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("ORIGINAL_BRANCH_NOT_FOUND")
            );

        BusinessSubjectNotificationRequest missingCurrent = new BusinessSubjectNotificationRequest();
        missingCurrent.setMessageCode("MEM.004.002");
        missingCurrent.setChangeType("CC00");
        missingCurrent.setOriginalParticipantCode("299999981");
        missingCurrent.setCurrentParticipantCode("299999971");
        missingCurrent.setEffectiveDate(DATE.format(today));
        assertThatThrownBy(() -> notificationService.send(missingCurrent))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("CURRENT_BRANCH_NOT_FOUND")
            );

        // 2. 承接机构非有效状态 & 原机构已注销
        BusinessSubjectNotificationRequest inactiveCurrent = new BusinessSubjectNotificationRequest();
        inactiveCurrent.setMessageCode("MEM.004.002");
        inactiveCurrent.setChangeType("CC00");
        inactiveCurrent.setOriginalParticipantCode("299999981");
        inactiveCurrent.setCurrentParticipantCode("299999983");
        inactiveCurrent.setEffectiveDate(DATE.format(today));
        assertThatThrownBy(() -> notificationService.send(inactiveCurrent))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("CURRENT_BRANCH_NOT_ACTIVE")
            );

        BusinessSubjectNotificationRequest canceledOriginal = new BusinessSubjectNotificationRequest();
        canceledOriginal.setMessageCode("MEM.004.002");
        canceledOriginal.setChangeType("CC00");
        canceledOriginal.setOriginalParticipantCode("299999984");
        canceledOriginal.setCurrentParticipantCode("100000001");
        canceledOriginal.setEffectiveDate(DATE.format(today));
        assertThatThrownBy(() -> notificationService.send(canceledOriginal))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("ORIGINAL_BRANCH_CANCELED")
            );

        // 3. 建立 A -> B 未来承接关系，检验重复承接与环路拒绝
        BusinessSubjectNotificationRequest aToB = new BusinessSubjectNotificationRequest();
        aToB.setMessageCode("MEM.004.002");
        aToB.setChangeType("CC00");
        aToB.setOriginalParticipantCode("299999981");
        aToB.setCurrentParticipantCode("299999982");
        aToB.setEffectiveDate(DATE.format(today.plusDays(2)));
        notificationService.send(aToB);

        BusinessSubjectNotificationRequest dupOriginal = new BusinessSubjectNotificationRequest();
        dupOriginal.setMessageCode("MEM.004.002");
        dupOriginal.setChangeType("CC00");
        dupOriginal.setOriginalParticipantCode("299999981");
        dupOriginal.setCurrentParticipantCode("100000001");
        dupOriginal.setEffectiveDate(DATE.format(today.plusDays(2)));
        assertThatThrownBy(() -> notificationService.send(dupOriginal))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("ORIGINAL_BRANCH_ALREADY_TAKEN_OVER")
            );

        BusinessSubjectNotificationRequest cycleReq = new BusinessSubjectNotificationRequest();
        cycleReq.setMessageCode("MEM.004.002");
        cycleReq.setChangeType("CC00");
        cycleReq.setOriginalParticipantCode("299999982");
        cycleReq.setCurrentParticipantCode("299999981");
        cycleReq.setEffectiveDate(DATE.format(today.plusDays(2)));
        assertThatThrownBy(() -> notificationService.send(cycleReq))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("BRANCH_RELATION_CYCLE_INVALID")
            );

        // 4. CC01 提前到当日生效 -> 三项状态注销；再 CC01 延后到未来 -> 三项状态恢复
        aToB.setChangeType("CC01");
        aToB.setEffectiveDate(DATE.format(today));
        notificationService.send(aToB);
        BranchParticipantRecord afterEffective = subjectMapper.findBranch("100000", "299999981");
        assertThat(afterEffective.getBranchStatus()).isEqualTo("ST03");
        assertThat(afterEffective.getTransactionAccountStatus()).isEqualTo("ST03");
        assertThat(afterEffective.getCustodyAccountStatus()).isEqualTo("ST03");

        aToB.setChangeType("CC01");
        aToB.setEffectiveDate(DATE.format(today.plusDays(3)));
        notificationService.send(aToB);
        BranchParticipantRecord afterPostpone = subjectMapper.findBranch("100000", "299999981");
        assertThat(afterPostpone.getBranchStatus()).isEqualTo("ST01");
        assertThat(afterPostpone.getTransactionAccountStatus()).isEqualTo("ST01");
        assertThat(afterPostpone.getCustodyAccountStatus()).isEqualTo("ST01");
    }

    @Test
    void mem006RejectsCanceledBranchAndOutputsLeiCodeAndAt02InDownlinkNotifications() {
        String okId = messageIdService.nextParticipantAMessageId();
        String okXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(okId)
            + "<Brinfo><MbrId>100000</MbrId><MainBrId>100000001</MainBrId></Brinfo>"
            + "<InfElmt><Attn>新联系人</Attn></InfElmt>"
            + "<ExtInfs><ExtInf><Name>LEIcode</Name>"
            + "<Value>LEI12345678901234567</Value></ExtInf></ExtInfs>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult maintained = submitUp("MEM.006.001", okId, "100000", okXml);
        assertThat(maintained.getStatus()).as(maintained.getResultMessage()).isEqualTo("COMPLETED");
        List<MessageRecord> generated = messageMapper.findByCorrelationId(maintained.getTraceId());
        for (MessageRecord message : generated) {
            if ("MEM.002.002".equals(message.getMessageCode())
                || "MEM.005.002".equals(message.getMessageCode())) {
                String xml = messageMapper.findPayload(message.getId()).getRawXml();
                assertThat(xml)
                    .contains("<AltrnTp>AT02</AltrnTp>")
                    .contains("<Name>LEIcode</Name>")
                    .contains("<Value>LEI12345678901234567</Value>");
                xsdValidationService.validate(
                    message.getMessageCode(),
                    "D",
                    xml.getBytes(StandardCharsets.UTF_8)
                );
            }
        }

        BranchParticipantRecord canceled = new BranchParticipantRecord();
        canceled.setBusinessChannelCode("100000");
        canceled.setParticipantCode("299999992");
        canceled.setParticipantBusinessCode("121000003129999999200");
        canceled.setBranchType("2");
        canceled.setBranchClass("202");
        canceled.setFullNameZh("已注销测试机构");
        canceled.setShortNameZh("已注销");
        canceled.setProvinceCode("31");
        canceled.setCorporateClass("CC00");
        canceled.setBranchStatus("ST03");
        subjectMapper.insertBranch(canceled);

        String badId = messageIdService.nextParticipantAMessageId();
        String badXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(badId)
            + "<Brinfo><MbrId>100000</MbrId><MainBrId>299999992</MainBrId></Brinfo>"
            + "<InfElmt><Attn>禁止维护</Attn></InfElmt>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult rejected = submitUp("MEM.006.001", badId, "100000", badXml);
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getResultMessage()).contains("已注销机构参与者不允许维护");
    }

    @Test
    void mem007SupplyChainReturnsTicketAccountInNote1AndValidatesEligibilityWithoutBranch() {
        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, soc_code, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES ('109905', 'MT05', '测试供应链平台渠道', 'ACTIVE', '91310000MA1K99050X', "
                + "1, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)"
        );
        String socCode = "91310000MA1K99051X";
        String msgId = messageIdService.nextChannelMessageId("109905", "000000000");
        LocalDate today = businessDateProvider.currentDate();
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(msgId)
            + "<RgstInf><AppBrId>109905</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(today) + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>供应链测试企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpProp><CorpScale>SC02</CorpScale><IndCls>C0000</IndCls>"
            + "<DrAcg>0</DrAcg><IsGr>0</IsGr><CorpTp>CT01</CorpTp><IsTech>0</IsTech></CorpProp>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>供应链测试企业</AcctNm>"
            + "<Acct>6222990500000000001</Acct><AcctSvcr>100000000001</AcctSvcr>"
            + "<AcctType>AT01</AcctType><AcctFctvDt>" + DATE.format(today) + "</AcctFctvDt>"
            + "<AutoClsFlag>1</AutoClsFlag></CorpAcctInf>"
            + "<PsnInf><Name>法人</Name><DocTp>DC01</DocTp><DocNb>310101199001010001</DocNb></PsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";

        InboundResult added = submitUp("MEM.007.001", msgId, "109905", xml);
        assertThat(added.getStatus()).as(added.getResultMessage()).isEqualTo("COMPLETED");
        MessageRecord confirm = messageMapper.findByCorrelationId(added.getTraceId()).stream()
            .filter(message -> "CIM.001.002".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        MessagePayloadRecord payload = messageMapper.findPayload(confirm.getId());
        assertThat(payload.getRawXml()).contains("<Note1>ENT" + socCode + "</Note1>");
        // 验证 generateDownWithId 的传输头 OrigSender=000000、OrigReceiver=109905
        assertThat(payload.getRawHeader().substring(18, 24)).isEqualTo("000000");
        assertThat(payload.getRawHeader().substring(24, 30)).isEqualTo("109905");
        assertThat(confirm.getProcessingStatus()).isIn("GENERATED", "COMPLETED");

        EnterpriseCustomerRecord validated = eligibilityService.validateEnterprise(
            "109905",
            "ENT" + socCode
        );
        assertThat(validated.getSocCode()).isEqualTo(socCode);
    }

    @Test
    void mem007ReactivatesDeletedAccountAndMem008OmitsAutoClsFlagAndRejectsCanceledEnterprise() {
        String socCode = "91310000MA1K99072X";
        String accountNo = "6222990720000000001";
        assertThat(sampleService.addEnterprise(socCode, "账户复用与注销企业", accountNo).getStatus())
            .isEqualTo("COMPLETED");

        // CT01 查询银行渠道不输出 AutoClsFlag，也不输出空 AcctAgentInf
        InboundResult ct01 = sampleService.queryEnterprise(socCode, "CT01");
        assertThat(ct01.getStatus()).isEqualTo("COMPLETED");
        MessageRecord mem009 = messageMapper.findByCorrelationId(ct01.getTraceId()).stream()
            .filter(message -> "MEM.009.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String mem009Xml = messageMapper.findPayload(mem009.getId()).getRawXml();
        assertThat(mem009Xml)
            .doesNotContain("<AutoClsFlag>")
            .doesNotContain("<AcctAgentInf></AcctAgentInf>");
        xsdValidationService.validate(
            "MEM.009.001",
            "D",
            mem009Xml.getBytes(StandardCharsets.UTF_8)
        );

        // 删除后再用 OT01 重新新增同一账户，应成功激活
        assertThat(sampleService.deleteSettlementAccount(socCode, accountNo).getStatus())
            .isEqualTo("COMPLETED");
        String reAddId = messageIdService.nextParticipantAMessageId();
        LocalDate today = businessDateProvider.currentDate();
        String reAddXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(reAddId)
            + "<RgstInf><AppBrId>100000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(today) + "</Dt>"
            + "<ChgCtgy>CC01</ChgCtgy><SubChgCtgy>SC04</SubChgCtgy><SCOperTp>OT02</SCOperTp></BusiInf>"
            + "<CorpAttr><Name>账户复用与注销企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>账户复用与注销企业</AcctNm>"
            + "<Acct>" + accountNo + "</Acct><AcctSvcr>100000000001</AcctSvcr>"
            + "<AcctType>AT01</AcctType><AcctFctvDt>" + DATE.format(today) + "</AcctFctvDt>"
            + "</CorpAcctInf></MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult reactivated = submitUp("MEM.007.001", reAddId, "100000", reAddXml);
        assertThat(reactivated.getStatus()).as(reactivated.getResultMessage()).isEqualTo("COMPLETED");
        EnterpriseSettlementAccountRecord restored =
            subjectMapper.findSettlementAccount(accountNo, "100000000001");
        assertThat(restored.getAccountStatus()).isEqualTo("ACTIVE");

        // 删除账户并注销企业后，禁止再次注销或维护，CT02 返回 REJECTED
        assertThat(sampleService.deleteSettlementAccount(socCode, accountNo).getStatus())
            .isEqualTo("COMPLETED");
        assertThat(sampleService.cancelEnterprise(socCode).getStatus()).isEqualTo("COMPLETED");
        assertThat(sampleService.cancelEnterprise(socCode).getStatus()).isEqualTo("REJECTED");

        InboundResult ct02Canceled = sampleService.queryEnterprise(socCode, "CT02");
        assertThat(ct02Canceled.getStatus()).isEqualTo("REJECTED");
        assertThat(ct02Canceled.getResultMessage()).contains("企业已注销");
    }

    @Test
    void mem013ExitUpdatesAllChannelsForSameSocCode() {
        String socCode = "91310000MA1K99131X";
        assertThat(sampleService.addEnterprise(socCode, "跨渠道有限追索企业", "6222991310000000001").getStatus())
            .isEqualTo("COMPLETED");

        // 在渠道 200000 报备同一企业
        String addBId = messageIdService.nextChannelMessageId("200000", "200000001");
        LocalDate today = businessDateProvider.currentDate();
        String addBXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(addBId)
            + "<RgstInf><AppBrId>200000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(today) + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>跨渠道有限追索企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpProp><CorpScale>SC02</CorpScale><IndCls>C0000</IndCls>"
            + "<DrAcg>0</DrAcg><IsGr>0</IsGr><CorpTp>CT01</CorpTp><IsTech>0</IsTech></CorpProp>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>跨渠道有限追索企业</AcctNm>"
            + "<Acct>6222991310000000002</Acct><AcctSvcr>200000000001</AcctSvcr>"
            + "<AcctType>AT01</AcctType><AcctFctvDt>" + DATE.format(today) + "</AcctFctvDt></CorpAcctInf>"
            + "<PsnInf><Name>法人</Name><DocTp>DC01</DocTp><DocNb>310101199001010001</DocNb></PsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        assertThat(submitUp("MEM.007.001", addBId, "200000", addBXml).getStatus())
            .isEqualTo("COMPLETED");

        assertThat(sendMem013("100000", "ENT" + socCode, "SS01").getStatus()).isEqualTo("COMPLETED");
        assertThat(sendMem013("100000", "ENT" + socCode, "SS02").getStatus()).isEqualTo("COMPLETED");
        assertThat(sendMem013("200000", "ENT" + socCode, "SS02").getStatus()).isEqualTo("COMPLETED");

        jdbcTemplate.update(
            "UPDATE sim_enterprise_supplement SET whitelist_effective_date = ?",
            today
        );
        assertThat(sendMem013("100000", "ENT" + socCode, "SS03").getStatus()).isEqualTo("COMPLETED");

        List<EnterpriseSupplementRecord> all =
            subjectMapper.findSupplementsBySocAndItem(socCode, "LMTREC");
        assertThat(all).hasSize(2);
        assertThat(all).allSatisfy(item -> {
            assertThat(item.getItemStatus()).isEqualTo("EXITED");
            assertThat(item.getWhitelistFlag()).isEqualTo("0");
        });
    }

    @Test
    void pam001PromoteOrdinaryToPrimaryAndCloseGeneratesValidPam004() {
        String socCode = "91310000MA1K99401X";
        String acct1 = "6222994010000000001";
        String acct2 = "6222994010000000002";
        assertThat(sampleService.addEnterprise(socCode, "主动管理闭环企业", acct1).getStatus())
            .isEqualTo("COMPLETED");

        // 追加第二个银行结算账户
        String addAcct2Id = messageIdService.nextParticipantAMessageId();
        LocalDate today = businessDateProvider.currentDate();
        String addAcct2Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(addAcct2Id)
            + "<RgstInf><AppBrId>100000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(today) + "</Dt>"
            + "<ChgCtgy>CC01</ChgCtgy><SubChgCtgy>SC04</SubChgCtgy><SCOperTp>OT02</SCOperTp></BusiInf>"
            + "<CorpAttr><Name>主动管理闭环企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>主动管理闭环企业</AcctNm>"
            + "<Acct>" + acct2 + "</Acct><AcctSvcr>100000000001</AcctSvcr>"
            + "<AcctType>AT01</AcctType><AcctFctvDt>" + DATE.format(today) + "</AcctFctvDt>"
            + "</CorpAcctInf></MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        assertThat(submitUp("MEM.007.001", addAcct2Id, "100000", addAcct2Xml).getStatus())
            .isEqualTo("COMPLETED");

        // 1. 开通主办账户 acct1
        assertThat(submitPam001("1", "1", socCode, acct1, null).getStatus()).isEqualTo("COMPLETED");
        // 2. 新增普通账户 acct2
        assertThat(submitPam001("1", "2", socCode, acct2, null).getStatus()).isEqualTo("COMPLETED");
        // 3. 变更主办账户 acct1 -> acct2（原为普通账户，应平滑提升而非冲突）
        InboundResult changed = submitPam001("2", "1", socCode, acct1, acct2);
        assertThat(changed.getStatus()).as(changed.getResultMessage()).isEqualTo("COMPLETED");

        // 4. 关闭主办账户 acct2，应生成携带停用账户 AcctSts=0 的合法 PAM.004.001
        InboundResult closed = submitPam001("3", "1", socCode, acct2, null);
        assertThat(closed.getStatus()).as(closed.getResultMessage()).isEqualTo("COMPLETED");
        MessageRecord pam004 = messageMapper.findByCorrelationId(closed.getTraceId()).stream()
            .filter(message -> "PAM.004.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String pam004Xml = messageMapper.findPayload(pam004.getId()).getRawXml();
        assertThat(pam004Xml)
            .contains("<Acct>" + acct2 + "</Acct>")
            .contains("<AcctSts>0</AcctSts>");
        xsdValidationService.validate(
            "PAM.004.001",
            "D",
            pam004Xml.getBytes(StandardCharsets.UTF_8)
        );
        ActiveManagementAccountRecord stored =
            subjectMapper.findActiveManagementAccount("100000", "DT02", acct2);
        assertThat(stored.getAccountStatus()).isEqualTo("0");
    }

    @Test
    void dynamicallyOnboardedBankChannelSupportsDuplicateIdempotencyMem013AndPamFlow() {
        LocalDate today = businessDateProvider.currentDate();
        String dynChannel = "108899";
        String dynBranch = "108899001";
        String dynBank = "308290088991";
        String socCode = "91310000MA8899001X";
        String acctNo = "6228899000000000001";

        jdbcTemplate.update(
            "INSERT INTO sim_business_channel "
                + "(channel_code, channel_type, channel_name, channel_status, "
                + "internal_flag, version_no, created_at, updated_at) "
                + "VALUES (?, 'MT01', '动态接入测试银行', 'ACTIVE', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            dynChannel
        );
        BranchParticipantRecord branch = new BranchParticipantRecord();
        branch.setBusinessChannelCode(dynChannel);
        branch.setParticipantCode(dynBranch);
        branch.setParticipantBusinessCode("12" + dynChannel + "31" + dynBranch + "00");
        branch.setBranchType("2");
        branch.setBranchClass("202");
        branch.setFullNameZh("动态接入测试银行总行");
        branch.setShortNameZh("动态银行");
        branch.setProvinceCode("31");
        branch.setCorporateClass("CC00");
        branch.setBranchStatus("ST01");
        branch.setSystemBankCode(dynBank);
        subjectMapper.insertBranch(branch);

        // 1. 新增企业 + 同渠道重放验证返回 DUPLICATE 而非 MESSAGE_ID_CONFLICT
        String addId = messageIdService.nextChannelMessageId(dynChannel, dynBranch);
        String addXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(addId)
            + "<RgstInf><AppBrId>" + dynChannel + "</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(today) + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>动态银行报备企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpProp><CorpScale>SC02</CorpScale><IndCls>C0000</IndCls>"
            + "<DrAcg>0</DrAcg><IsGr>0</IsGr><CorpTp>CT01</CorpTp><IsTech>0</IsTech></CorpProp>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>动态银行报备企业</AcctNm>"
            + "<Acct>" + acctNo + "</Acct><AcctSvcr>" + dynBank + "</AcctSvcr>"
            + "<AcctType>AT01</AcctType><AcctFctvDt>" + DATE.format(today) + "</AcctFctvDt></CorpAcctInf>"
            + "<PsnInf><Name>法人</Name><DocTp>DC01</DocTp><DocNb>310101199001010001</DocNb></PsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult added = submitUp("MEM.007.001", addId, dynChannel, addXml);
        assertThat(added.getStatus()).as(added.getResultMessage()).isEqualTo("COMPLETED");
        MessageRecord saved = messageMapper.findByMessageId(addId);
        assertThat(saved.getSenderChannelCode()).isEqualTo(dynChannel);

        InboundResult replayed = submitUp("MEM.007.001", addId, dynChannel, addXml);
        assertThat(replayed.getStatus()).isEqualTo(InboundResult.STATUS_DUPLICATE);

        // 2. 动态渠道 MEM.013 有限追索签约与确认
        assertThat(sendMem013(dynChannel, "ENT" + socCode, "SS01", "动态银行报备企业").getStatus()).isEqualTo("COMPLETED");
        assertThat(sendMem013(dynChannel, "ENT" + socCode, "SS02", "动态银行报备企业").getStatus()).isEqualTo("COMPLETED");

        // 3. 动态渠道 PAM.001 开通主办账户并校验 PAM.004 的 9 位 PrpserBrId 与 XSD
        String pam1Id = messageIdService.nextChannelMessageId(dynChannel, dynBranch);
        String pam1Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(pam1Id)
            + "<AcmtBizInfo><AcmtOperTp>1</AcmtOperTp><AcmtAcctTp>1</AcmtAcctTp><DistTp>DT02</DistTp></AcmtBizInfo>"
            + "<CorpAttr><Name>动态银行报备企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<AcmtAcctInfo><AppBrId>" + dynChannel + "</AppBrId><AcctNm>动态银行报备企业</AcctNm>"
            + "<Acct>" + acctNo + "</Acct><OpenBrId>" + dynBranch + "</OpenBrId></AcmtAcctInfo>"
            + "<PrpserInfo><PrpserUser>XH01</PrpserUser><PrpserBrId>" + dynBranch + "</PrpserBrId></PrpserInfo>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult pam1 = submitUp("PAM.001.001", pam1Id, dynChannel, pam1Xml);
        assertThat(pam1.getStatus()).as(pam1.getResultMessage()).isEqualTo("COMPLETED");
        MessageRecord pam004 = messageMapper.findByCorrelationId(pam1.getTraceId()).stream()
            .filter(message -> "PAM.004.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String pam004Xml = messageMapper.findPayload(pam004.getId()).getRawXml();
        assertThat(pam004Xml).contains("<PrpserBrId>" + dynBranch + "</PrpserBrId>");
        xsdValidationService.validate("PAM.004.001", "D", pam004Xml.getBytes(StandardCharsets.UTF_8));

        // 4. 动态渠道 PAM.002 MdfTp=1 客户名维护应按发送渠道查找企业而非硬编码机构 A
        String pam2Id = messageIdService.nextChannelMessageId(dynChannel, dynBranch);
        String pam2Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(pam2Id)
            + "<AcmtBizInfo><MdfTp>1</MdfTp></AcmtBizInfo>"
            + "<CorpAttr><Name>动态银行更名后企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<PrpserInfo><PrpserUser>XH01</PrpserUser><PrpserBrId>" + dynBranch + "</PrpserBrId></PrpserInfo>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult pam2 = submitUp("PAM.002.001", pam2Id, dynChannel, pam2Xml);
        assertThat(pam2.getStatus()).as(pam2.getResultMessage()).isEqualTo("COMPLETED");
        assertThat(subjectMapper.findEnterpriseBySoc(dynChannel, socCode).getCustomerName())
            .isEqualTo("动态银行更名后企业");

        // 5. 报文查询按动态新接入渠道号筛选，应命中其上行和下行报文
        Long channelMsgCount = messageMapper.countMatching(
            null, null, null, null, null, null, null, null,
            dynChannel, null, null, null, null
        );
        assertThat(channelMsgCount).isGreaterThanOrEqualTo(5L);
        List<MessageRecord> channelMsgs = messageMapper.findPage(
            0, 20, null, null, null, null, null, null, null, null,
            dynChannel, null, null, null, null
        );
        assertThat(channelMsgs).extracting(MessageRecord::getMessageCode)
            .contains("MEM.007.001", "MEM.013.001", "PAM.001.001", "PAM.002.001");
    }

    private InboundResult sendMem013(String channelCode, String ticketAccount, String value) {
        return sendMem013(channelCode, ticketAccount, value, "跨渠道有限追索企业");
    }

    private InboundResult sendMem013(
        String channelCode,
        String ticketAccount,
        String value,
        String enterpriseName
    ) {
        String id = messageIdService.nextChannelMessageId(channelCode, "000000000");
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(id)
            + "<PsnInf><AppBrId>" + channelCode + "</AppBrId>"
            + "<NoDrtPtcptInf><Name>" + enterpriseName + "</Name><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>" + ticketAccount + "</Acct></CdAcctInf></NoDrtPtcptInf></PsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><BusiItem>LMTREC</BusiItem><BusiValue>" + value + "</BusiValue></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("MEM.013.001", id, channelCode, xml);
    }

    private InboundResult submitPam001(
        String operTp,
        String acctTp,
        String socCode,
        String acctNo,
        String newAcctNo
    ) {
        String id = messageIdService.nextParticipantAMessageId();
        String newNode = newAcctNo == null
            ? ""
            : "<AcmtAcctInfoNew><AppBrId>100000</AppBrId><AcctNm>主动管理闭环企业</AcctNm>"
                + "<Acct>" + newAcctNo + "</Acct><OpenBrId>100000001</OpenBrId></AcmtAcctInfoNew>";
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(id)
            + "<AcmtBizInfo><AcmtOperTp>" + operTp + "</AcmtOperTp>"
            + "<AcmtAcctTp>" + acctTp + "</AcmtAcctTp><DistTp>DT02</DistTp></AcmtBizInfo>"
            + "<CorpAttr><Name>主动管理闭环企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<AcmtAcctInfo><AppBrId>100000</AppBrId><AcctNm>主动管理闭环企业</AcctNm>"
            + "<Acct>" + acctNo + "</Acct><OpenBrId>100000001</OpenBrId></AcmtAcctInfo>"
            + newNode
            + "<PrpserInfo><PrpserUser>测试经办人</PrpserUser><PrpserBrId>100000001</PrpserBrId></PrpserInfo>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("PAM.001.001", id, "100000", xml);
    }

    private InboundResult submitUp(
        String code,
        String messageId,
        String senderChannel,
        String xml
    ) {
        TransportHeader header = headerFactory.outgoing(
            code,
            messageId,
            senderChannel,
            "000000",
            senderChannel,
            "000000",
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    private String msgId(String id) {
        return "<MsgId><Id>" + id + "</Id><CreDtTm>"
            + DATE_TIME.format(LocalDateTime.now()) + "</CreDtTm></MsgId>";
    }
}
