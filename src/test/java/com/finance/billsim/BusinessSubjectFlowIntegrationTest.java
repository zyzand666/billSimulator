package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.XsdValidationService;
import com.finance.billsim.service.BusinessEntityEligibilityService;
import com.finance.billsim.service.BusinessSubjectManagementService;
import com.finance.billsim.service.BusinessSubjectQueryService;
import com.finance.billsim.service.BusinessSubjectNotificationResult;
import com.finance.billsim.service.BusinessSubjectNotificationService;
import com.finance.billsim.service.BusinessSubjectNotificationTarget;
import com.finance.billsim.service.BusinessSubjectSampleService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.web.BusinessSubjectNotificationRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.runtime-config-path=target/business-subject-test-runtime.properties",
    "simulator.downlink-endpoint-url=http://127.0.0.1:65535/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-business-subject;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class BusinessSubjectFlowIntegrationTest {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private BusinessSubjectSampleService sampleService;

    @Autowired
    private BusinessSubjectNotificationService notificationService;

    @Autowired
    private OutboxMapper outboxMapper;

    @Autowired
    private BusinessSubjectManagementService managementService;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private BusinessSubjectQueryService queryService;

    @Autowired
    private XsdValidationService xsdValidationService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private InboundValidationPolicy validationPolicy;

    @Autowired
    private BusinessEntityEligibilityService eligibilityService;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void aggregatesEnterpriseDetailWithAccountsAndRecentEvents() {
        InboundResult added = sampleService.addEnterprise(
            "91310000MA1K3D001X",
            "企业报备详情测试有限公司",
            "6222000000000000299"
        );
        assertThat(added.getStatus()).isEqualTo("COMPLETED");
        EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseBySoc(
            "100000",
            "91310000MA1K3D001X"
        );
        assertThat(enterprise).isNotNull();

        Map<String, Object> detail = queryService.enterpriseDetail(enterprise.getId());

        assertThat(detail).containsKeys(
            "enterprise",
            "ticketAccounts",
            "settlementAccounts",
            "events"
        );
        EnterpriseCustomerRecord detailEnterprise =
            (EnterpriseCustomerRecord) detail.get("enterprise");
        assertThat(detailEnterprise.getCustomerName())
            .isEqualTo("企业报备详情测试有限公司");
        assertThat(detailEnterprise.getReportedDate()).isNotNull();
        assertThat((List<?>) detail.get("settlementAccounts")).isNotEmpty();
        assertThat((List<?>) detail.get("events")).isNotEmpty();
        assertThat(queryService.enterpriseDetail(99999999L)).isEmpty();
    }

    @Test
    void receivesMasterDataNotificationsAndProcessesEnterpriseLifecycle() {
        List<InboundResult> notifications = sampleService.sendMasterDataNotifications();
        assertThat(notifications).hasSize(5);
        assertThat(notifications).allMatch(result -> "COMPLETED".equals(result.getStatus()));
        int eventCount = subjectMapper.findEvents(500).size();
        MessagePayloadRecord firstPayload = messageMapper.findPayload(
            notifications.get(0).getMessageInstanceId()
        );
        InboundResult duplicateResult = inboundMessageService.handle(
            firstPayload.getRawTransportBytes()
        );
        assertThat(duplicateResult.getStatus()).isEqualTo(InboundResult.STATUS_DUPLICATE);
        assertThat(subjectMapper.findEvents(500)).hasSize(eventCount);

        InboundResult added = sampleService.addEnterprise(
            "91310000MA1K3C001X",
            "阶段五测试企业有限公司",
            "6222000000000000099"
        );
        assertThat(added.getStatus()).as(added.getResultMessage()).isEqualTo("COMPLETED");
        EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseBySoc(
            "100000",
            "91310000MA1K3C001X"
        );
        assertThat(enterprise).isNotNull();
        assertThat(enterprise.getSubjectIdentifier()).startsWith("ENT");

        InboundResult query = sampleService.queryEnterprise(
            enterprise.getSocCode(),
            "CT02"
        );
        assertThat(query.getStatus()).isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(query.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("MEM.008.001", "MEM.009.001");

        InboundResult duplicate = sampleService.addEnterprise(
            enterprise.getSocCode(),
            enterprise.getCustomerName(),
            "6222000000000000100"
        );
        assertThat(duplicate.getStatus()).isEqualTo("REJECTED");

        InboundResult accountDeleted = sampleService.deleteSettlementAccount(
            enterprise.getSocCode(),
            "6222000000000000099"
        );
        assertThat(accountDeleted.getStatus())
            .as(accountDeleted.getResultMessage())
            .isEqualTo("COMPLETED");
        InboundResult canceled = sampleService.cancelEnterprise(enterprise.getSocCode());
        assertThat(canceled.getStatus())
            .as(canceled.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(subjectMapper.findEnterpriseBySoc(
            "100000",
            enterprise.getSocCode()
        ).getCustomerStatus()).isEqualTo("CANCELED");
    }

    @Test
    void processesCreditQueryAndLimitedRecourseStates() {
        InboundResult credit = sampleService.queryCredit(
            "500000000000000000000000000001",
            "CI04"
        );
        assertThat(credit.getStatus())
            .as(credit.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(credit.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("MEM.011.001", "MEM.012.001");

        assertThat(sampleService.supplement("SS01").getStatus()).isEqualTo("COMPLETED");
        assertThat(sampleService.supplement("SS02").getStatus()).isEqualTo("COMPLETED");

        InboundResult earlyExit = sampleService.supplement("SS03");
        assertThat(earlyExit.getStatus()).isEqualTo("REJECTED");
        // 模拟 T+1：把白名单生效日改为当前业务日后再退出。
        jdbcTemplate.update(
            "UPDATE sim_enterprise_supplement SET whitelist_effective_date = CURRENT_DATE"
        );
        InboundResult exit = sampleService.supplement("SS03");
        assertThat(exit.getStatus()).isEqualTo("COMPLETED");
        assertThat(subjectMapper.findSupplements())
            .anyMatch(item -> "EXITED".equals(item.getItemStatus()));
    }

    @Test
    void deletesEnterpriseAndAllowsTheSameReportToBePushedAgain() {
        String socCode = "91310000MA1K3C009X";
        InboundResult first = sampleService.addEnterprise(
            socCode,
            "可重新报备测试企业",
            "6222000000000000199"
        );
        assertThat(first.getStatus()).as(first.getResultMessage()).isEqualTo("COMPLETED");
        EnterpriseCustomerRecord enterprise =
            subjectMapper.findEnterpriseBySoc("100000", socCode);
        assertThat(enterprise).isNotNull();
        assertThat(subjectMapper.countEnterprisePage("", "", socCode, "", ""))
            .isEqualTo(1);
        assertThat(subjectMapper.findEnterprisePage(0, 50, "", "", socCode, "", ""))
            .extracting(EnterpriseCustomerRecord::getId)
            .containsExactly(enterprise.getId());

        managementService.deleteEnterprise(enterprise.getId());

        assertThat(subjectMapper.findEnterpriseBySoc("100000", socCode)).isNull();
        assertThat(subjectMapper.findTicketAccounts())
            .noneMatch(account -> enterprise.getId().equals(account.getEnterpriseId()));
        assertThat(subjectMapper.findSettlementAccounts())
            .noneMatch(account -> enterprise.getId().equals(account.getEnterpriseId()));

        InboundResult repushed = sampleService.addEnterprise(
            socCode,
            "可重新报备测试企业",
            "6222000000000000199"
        );
        assertThat(repushed.getStatus()).isEqualTo("COMPLETED");
        assertThat(subjectMapper.findEnterpriseBySoc("100000", socCode)).isNotNull();
    }

    @Test
    void rejectsUnreportedEnterpriseAtEveryBillEntry() {
        byte[] payload = unreportedEnterprisePayload();
        InboundResult result = inboundMessageService.handle(payload);
        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(result.getResultMessage()).contains("ENTERPRISE_NOT_REPORTED");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("NES.001.001", "CIM.001.002");
    }

    @Test
    void canSkipReportedEnterpriseGateForManualTesting() {
        validationPolicy.setValidateReportedEnterprise(false);
        try {
            InboundResult result =
                inboundMessageService.handle(unreportedEnterprisePayload());
            assertThat(result.getResultMessage())
                .doesNotContain("ENTERPRISE_NOT_REPORTED");
        } finally {
            validationPolicy.setValidateReportedEnterprise(true);
        }
    }

    @Test
    @Transactional
    void resolvesNineDigitOpenBranchIdToStoredTwelveDigitBankCode() {
        EnterpriseSettlementAccountRecord account =
            new EnterpriseSettlementAccountRecord();
        account.setEnterpriseId(1L);
        account.setBusinessChannelCode("100000");
        account.setAccountName("跨字段长度测试账户");
        account.setAccountNo("10009999999");
        account.setOpenBankId("000000023129");
        account.setAccountType("AT01");
        account.setEffectiveFrom(LocalDate.of(2020, 1, 1));
        account.setRegistrationDate(LocalDate.now());
        account.setBackupClearingFlag("0");
        account.setAccountStatus("ACTIVE");
        subjectMapper.insertSettlementAccount(account);

        EnterpriseCustomerRecord enterprise =
            eligibilityService.validateIndirectParticipant(
                "100000",
                "10009999999",
                ParticipantReference.IdentificationType.BANK_ACCOUNT,
                "000023129"
            );

        assertThat(enterprise.getSocCode()).isEqualTo("91310000MA1K3A001X");
    }

    @Test
    @Transactional
    void resolvesOpenBranchIdFromChannelMasterBeforeApplyingCompatibilityPadding() {
        BranchParticipantRecord branch = new BranchParticipantRecord();
        branch.setBusinessChannelCode("100000");
        branch.setParticipantCode("999999999");
        branch.setBranchType("2");
        branch.setBranchClass("202");
        branch.setFullNameZh("非补零映射测试开户行");
        branch.setBranchStatus("ST01");
        branch.setSystemBankCode("888888888888");
        subjectMapper.insertBranch(branch);

        EnterpriseSettlementAccountRecord account =
            new EnterpriseSettlementAccountRecord();
        account.setEnterpriseId(1L);
        account.setBusinessChannelCode("100000");
        account.setAccountName("非补零映射测试账户");
        account.setAccountNo("10009999998");
        account.setOpenBankId("888888888888");
        account.setAccountType("AT01");
        account.setEffectiveFrom(LocalDate.of(2020, 1, 1));
        account.setRegistrationDate(LocalDate.now());
        account.setBackupClearingFlag("0");
        account.setAccountStatus("ACTIVE");
        subjectMapper.insertSettlementAccount(account);

        EnterpriseCustomerRecord enterprise =
            eligibilityService.validateIndirectParticipant(
                "100000",
                "10009999998",
                ParticipantReference.IdentificationType.BANK_ACCOUNT,
                "999999999"
            );

        assertThat(enterprise.getSocCode()).isEqualTo("91310000MA1K3A001X");
        assertThat(eligibilityService.resolveSettlementBankCode("100000", "999999999"))
            .isEqualTo("888888888888");
        assertThat(eligibilityService.resolveSettlementBankCode("200000", "999999999"))
            .isEqualTo("000999999999");
    }

    @Test
    @Transactional
    void usesResolvedOpeningBranchCodeInBillPackageNumber() {
        BranchParticipantRecord branch = new BranchParticipantRecord();
        branch.setBusinessChannelCode("100000");
        branch.setParticipantCode("999999998");
        branch.setBranchType("2");
        branch.setBranchClass("202");
        branch.setFullNameZh("包号映射测试开户行");
        branch.setBranchStatus("ST01");
        branch.setSystemBankCode("777777777777");
        subjectMapper.insertBranch(branch);

        EnterpriseSettlementAccountRecord account =
            new EnterpriseSettlementAccountRecord();
        account.setEnterpriseId(1L);
        account.setBusinessChannelCode("100000");
        account.setAccountName("包号映射测试账户");
        account.setAccountNo("10009999997");
        account.setOpenBankId("777777777777");
        account.setAccountType("AT01");
        account.setEffectiveFrom(LocalDate.of(2020, 1, 1));
        account.setRegistrationDate(LocalDate.now());
        account.setBackupClearingFlag("0");
        account.setAccountStatus("ACTIVE");
        subjectMapper.insertSettlementAccount(account);

        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, now)
            + "<DwrInf><AppBrId>100000</AppBrId>"
            + "<NoDrtPtcptInf><Name>机构A客户有限公司</Name>"
            + "<SocCode>A-CORP</SocCode><DistTp>DT02</DistTp>"
            + "<BrAcctInf><AcctName>包号映射测试账户</AcctName>"
            + "<Acct>10009999997</Acct><OpenBrId>999999998</OpenBrId>"
            + "</BrAcctInf></NoDrtPtcptInf></DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + DATE.format(now.toLocalDate()) + "</Dt>"
            + "<BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType>"
            + "<CdSource>CS01</CdSource><IssDt>" + DATE.format(now.toLocalDate())
            + "</IssDt><DueDt>" + DATE.format(now.toLocalDate().plusMonths(6))
            + "</DueDt></DraftInf>"
            + "<AcptPsnInf><AppBrId>200000</AppBrId>"
            + "<DrtPtcptInf><PtcptId>200000001</PtcptId></DrtPtcptInf>"
            + "</AcptPsnInf>"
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

        assertThat(result.getStatus())
            .as(result.getResultMessage())
            .isEqualTo("COMPLETED");
        String packageNo = jdbcTemplate.queryForObject(
            "SELECT package_no FROM sim_bill WHERE package_no LIKE '5777777777777%' "
                + "ORDER BY id DESC LIMIT 1",
            String.class
        );
        assertThat(packageNo.substring(1, 13)).isEqualTo("777777777777");
    }

    @Test
    void providesElevenDefaultVirtualSubjectsAcrossThreeChannels() {
        assertThat(subjectMapper.findChannel("100596"))
            .isNotNull()
            .extracting(channel -> channel.getChannelStatus())
            .isEqualTo("ACTIVE");
        assertThat(subjectMapper.findChannel("100597"))
            .isNotNull()
            .extracting(channel -> channel.getChannelStatus())
            .isEqualTo("ACTIVE");
        assertThat(subjectMapper.findChannel("100598"))
            .isNotNull()
            .extracting(channel -> channel.getChannelStatus())
            .isEqualTo("ACTIVE");

        String[][] subjects = {
            {"100596", "000023129", "HH1000000111002000", "10000100001", "000000023129"},
            {"100596", "000023130", "HH1000000111002001", "10000100002", "000000023130"},
            {"100596", "000023131", "HH1000000111002002", "10000100003", "000000023131"},
            {"100596", "000023132", "HH1000000111002003", "10000100004", "000000023132"},
            {"100596", "000023133", "HH1000000111002004", "10000100005", "000000023133"},
            {"100597", "000023229", "HH1000000111003000", "20000100001", "000000023229"},
            {"100597", "000023230", "HH1000000111003001", "20000100002", "000000023230"},
            {"100597", "000023231", "HH1000000111003002", "20000100003", "000000023231"},
            {"100597", "000023232", "HH1000000111003003", "20000100004", "000000023232"},
            {"100597", "000023233", "HH1000000111003004", "20000100005", "000000023233"},
            {"100598", "000023329", "91310000MA1K00598X", "1005980000000001", "000000023329"}
        };
        for (String[] subject : subjects) {
            BranchParticipantRecord branch = subjectMapper.findBranch(
                subject[0],
                subject[1]
            );
            assertThat(branch)
                .as("渠道 %s 机构参与者 %s", subject[0], subject[1])
                .isNotNull();
            assertThat(branch.getBranchStatus()).isEqualTo("ST01");
            assertThat(branch.getBranchType()).isEqualTo("2");
            assertThat(branch.getBranchClass()).isEqualTo("202");
            assertThat(branch.getCorporateClass()).isEqualTo("CC00");
            assertThat(branch.getProvinceCode()).isEqualTo("31");
            assertThat(branch.getParticipantBusinessCode())
                .isEqualTo("12" + subject[0] + "31" + subject[1] + "00");
            assertThat(subjectMapper.findTrader(subject[0], subject[1], "TRADER1"))
                .as("渠道 %s 交易员 %s", subject[0], subject[1])
                .isNotNull()
                .extracting(trader -> trader.getUserStatus())
                .isEqualTo("ACTIVE");
            assertThat(subjectMapper.findEnterpriseBySoc(subject[0], subject[2]))
                .as("渠道 %s 企业 %s", subject[0], subject[2])
                .isNotNull()
                .extracting(enterprise -> enterprise.getCustomerStatus())
                .isEqualTo("ACTIVE");
            assertThat(subjectMapper.findTicketAccount(subject[0], "ENT" + subject[2]))
                .as("渠道 %s 票据账户 %s", subject[0], subject[2])
                .isNotNull()
                .extracting(account -> account.getAccountStatus())
                .isEqualTo("ACTIVE");
            assertThat(subjectMapper.findSettlementAccount(subject[3], subject[4]))
                .as("结算账户 %s/%s", subject[3], subject[4])
                .isNotNull()
                .extracting(account -> account.getAccountStatus())
                .isEqualTo("ACTIVE");
        }
    }

    @Test
    void pagesAndFiltersTheBillLedger() {
        long total = businessMapper.countBillPage(
            "", "", "", "", "", "", "", null, null);
        assertThat(total).isGreaterThan(0L);

        List<BillRecord> firstPage =
            businessMapper.findBillPage(
                0, 2, "", "", "", "", "", "", "", null, null);
        assertThat(firstPage).hasSize((int) Math.min(2L, total));
        BillRecord sample = firstPage.get(0);
        assertThat(sample.getPackageNo()).isNotBlank();
        assertThat(sample.getCreatedAt()).isNotNull();

        BillRecord namedSample = businessMapper.findBillPage(
            0,
            1,
            "500000000000000000000000000001",
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        ).get(0);
        assertThat(namedSample.getDrawerName()).isNotBlank();
        assertThat(namedSample.getAcceptorName()).isNotBlank();
        assertThat(namedSample.getPayeeName()).isNotBlank();
        assertThat(namedSample.getCurrentHolderName()).isNotBlank();
        long drawerNameTotal = businessMapper.countBillPage(
            "",
            "",
            "",
            "",
            namedSample.getDrawerName(),
            "",
            "",
            null,
            null
        );
        assertThat(drawerNameTotal).isGreaterThan(0L);

        String packagePrefix = sample.getPackageNo().substring(0, 8);
        List<BillRecord> packageMatches = businessMapper.findBillPage(
            0,
            20,
            packagePrefix,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        );
        assertThat(packageMatches)
            .isNotEmpty()
            .allMatch(bill -> bill.getPackageNo().startsWith(packagePrefix));

        long statusTotal = businessMapper.countBillPage(
            "",
            "",
            sample.getBillStatus(),
            "",
            "",
            "",
            "",
            null,
            null
        );
        assertThat(statusTotal).isGreaterThan(0L);
        assertThat(
            businessMapper.findBillPage(
                0,
                20,
                "",
                "",
                sample.getBillStatus(),
                "",
                "",
                "",
                "",
                null,
                null
            )
        ).allMatch(bill -> sample.getBillStatus().equals(bill.getBillStatus()));

        long circulationTotal = businessMapper.countBillPage(
            "",
            "",
            "",
            sample.getCirculationFlag(),
            "",
            "",
            "",
            null,
            null
        );
        assertThat(circulationTotal).isGreaterThan(0L);

        List<Map<String, Object>> statusCounts = businessMapper.countBillStatuses();
        assertThat(statusCounts).isNotEmpty();
        Map<String, Object> summary = businessMapper.summarizeBills();
        assertThat(summary.keySet())
            .anyMatch(name -> "total".equalsIgnoreCase(name))
            .anyMatch(name -> "in_circulation_count".equalsIgnoreCase(name));
    }

    @Test
    @Transactional
    void paginatesSettlementAccountsAndReturnsTheirNames() {
        Long total = subjectMapper.countSettlementAccounts("", "", "");
        assertThat(total).isGreaterThanOrEqualTo(10L);

        List<EnterpriseSettlementAccountRecord> firstPage =
            subjectMapper.findSettlementAccountPage(0, 5, "", "", "");
        List<EnterpriseSettlementAccountRecord> secondPage =
            subjectMapper.findSettlementAccountPage(5, 5, "", "", "");

        assertThat(firstPage).hasSize(5);
        assertThat(secondPage).hasSize(5);
        assertThat(firstPage)
            .extracting(EnterpriseSettlementAccountRecord::getAccountName)
            .doesNotContainNull();
        assertThat(firstPage)
            .extracting(EnterpriseSettlementAccountRecord::getId)
            .doesNotContainAnyElementsOf(
                secondPage.stream()
                    .map(EnterpriseSettlementAccountRecord::getId)
                    .collect(java.util.stream.Collectors.toList())
            );
        assertThat(subjectMapper.countSettlementAccounts(
            "100597",
            "",
            ""
        )).isEqualTo(5L);
        assertThat(subjectMapper.countSettlementAccounts(
            "100597",
            "",
            "跨渠道账户3"
        )).isEqualTo(1L);
        assertThat(subjectMapper.countEnterprisePage(
            "100597",
            "跨渠道账户4",
            "HH1000000111003003",
            "ENTHH1000000111003003",
            "ENTHH1000000111003003"
        )).isEqualTo(1L);
    }

    /**
     * 票据账户分页按渠道、账户号和企业名称过滤，并联表带出所属企业名称和社会信用代码。
     */
    @Test
    void pagesTicketAccountsWithEnterpriseNameAndFilters() {
        long total = subjectMapper.countTicketAccounts("100000", "A-", "");
        assertThat(total).isGreaterThanOrEqualTo(5);

        List<EnterpriseTicketAccountRecord> firstPage =
            subjectMapper.findTicketAccountPage(0, 3, "100000", "A-", "");
        assertThat(firstPage).hasSize(3);
        assertThat(firstPage)
            .allMatch(account -> account.getAccountNo().startsWith("A-"));
        assertThat(firstPage)
            .allMatch(account -> "100000".equals(account.getBusinessChannelCode()));
        assertThat(firstPage)
            .allMatch(account -> account.getEnterpriseName() != null
                && !account.getEnterpriseName().isEmpty());

        List<EnterpriseTicketAccountRecord> anyAccount =
            subjectMapper.findTicketAccountPage(0, 1, "", "", "");
        assertThat(anyAccount).hasSize(1);
        String enterpriseName = anyAccount.get(0).getEnterpriseName();
        assertThat(enterpriseName).isNotBlank();
        assertThat(subjectMapper.countTicketAccounts("", "", enterpriseName))
            .isGreaterThanOrEqualTo(1);
    }

    /**
     * 企业定位查询与分页排序一致：目标企业存在时返回 1，并可计算其前面有多少条记录。
     */
    @Test
    void locatesEnterprisePageWithAndWithoutFilters() {
        List<EnterpriseCustomerRecord> all = subjectMapper.findEnterprisePage(
            0,
            200,
            "",
            "",
            "",
            "",
            ""
        );
        assertThat(all).isNotEmpty();
        EnterpriseCustomerRecord target = all.get(all.size() - 1);
        long total = subjectMapper.countEnterprisePage("", "", "", "", "");
        assertThat(total).isGreaterThan(0);

        assertThat(subjectMapper.countEnterprisePageById(
            target.getId(),
            "",
            "",
            "",
            "",
            ""
        )).isEqualTo(1);
        assertThat(subjectMapper.countEnterprisePageById(
            target.getId(),
            "999999",
            "",
            "",
            "",
            ""
        )).isZero();

        long before = subjectMapper.countEnterprisePageBefore(
            target.getId(),
            "",
            "",
            "",
            "",
            ""
        );
        assertThat(before).isGreaterThanOrEqualTo(0).isLessThan(total);
    }

    private byte[] unreportedEnterprisePayload() {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, now)
            + "<DwrInf><AppBrId>100000</AppBrId>"
            + "<NoDrtPtcptInf><SocCode>UNREPORTED-CORP</SocCode>"
            + "<DistTp>DT01</DistTp><CdAcctInf><Acct>UNREPORTED-CORP</Acct>"
            + "</CdAcctInf></NoDrtPtcptInf></DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + DATE.format(now.toLocalDate()) + "</Dt>"
            + "<BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType>"
            + "<CdSource>CS01</CdSource><IssDt>" + DATE.format(now.toLocalDate())
            + "</IssDt><DueDt>" + DATE.format(now.toLocalDate().plusMonths(6))
            + "</DueDt></DraftInf>"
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
        return headerCodec.assemble(
            header,
            body.getBytes(StandardCharsets.UTF_8)
        );
    }

    @Test
    void rejectsUnreportedEndorseeBeforeEndorsementProcessing() {
        BillRecord bill = sampleApprovalService.issueAcceptedBill(false);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, now)
            + "<BedInf><AppBrId>100000</AppBrId>"
            + "<NoDrtPtcptInf><SocCode>A-CORP</SocCode><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>A-CORP</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf></BedInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>000000000001,000000000010</CdRange>"
            + "<CdAmt Ccy=\"CNY\">1000.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">100.00</StdAmt></DraftBasicInf>"
            + "<BusiInf><Dt>" + DATE.format(now.toLocalDate()) + "</Dt>"
            + "<BusiCategory>BC07</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
            + "<BBedInf><AppBrId>200000</AppBrId>"
            + "<NoDrtPtcptInf><SocCode>UNREPORTED-CORP</SocCode>"
            + "<DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>UNREPORTED-CORP</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf></BBedInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.006.001",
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
        assertThat(result.getResultMessage()).contains("ENTERPRISE_NOT_REPORTED");
        assertThat(messageMapper.findByCorrelationId(result.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("NES.006.001", "CIM.001.002");
    }

    @Test
    void opensAndMaintainsActiveAccountManagement() {
        InboundResult opened = sampleService.openPrimaryAccountManagement();
        assertThat(opened.getStatus())
            .as(opened.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(messageMapper.findByCorrelationId(opened.getTraceId()))
            .extracting(MessageRecord::getMessageCode)
            .containsExactlyInAnyOrder("PAM.001.001", "CIM.001.002", "PAM.004.001");
        assertThat(subjectMapper.findActiveManagementAccounts())
            .anyMatch(account -> "1".equals(account.getManagementAccountType()));

        InboundResult permissions =
            sampleService.maintainActiveManagementPermissions("CG01|CG02");
        assertThat(permissions.getStatus())
            .as(permissions.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(subjectMapper.findActiveManagementAccounts())
            .anyMatch(account -> "CG01|CG02".equals(account.getGrantPermissions()));

        InboundResult maintained =
            sampleService.maintainCustomerName("机构A客户维护后有限公司");
        assertThat(maintained.getStatus())
            .as(maintained.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(subjectMapper.findEnterpriseBySoc(
            "100000",
            "91310000MA1K3A001X"
        ).getCustomerName()).isEqualTo("机构A客户维护后有限公司");
    }

    @Test
    void maintainsBranchContactWithReceiptAndParticipantNotifications() {
        InboundResult maintained = sampleService.maintainBranchContact(
            "维护联系人",
            "021-10000088"
        );
        assertThat(maintained.getStatus())
            .as(maintained.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(subjectMapper.findBranch("100000", "100000001").getContactName())
            .isEqualTo("维护联系人");

        List<MessageRecord> messages = messageMapper.findByCorrelationId(
            maintained.getTraceId()
        );
        assertThat(messages)
            .extracting(MessageRecord::getMessageCode)
            .contains("MEM.006.001", "CIM.001.002", "MEM.005.002");
        // MEM.002 广播给全部直连渠道（含动态报备渠道），至少覆盖 100000、200000、100596、100597、100598。
        List<MessageRecord> broadcasts = messages.stream()
            .filter(message -> "MEM.002.002".equals(message.getMessageCode()))
            .collect(java.util.stream.Collectors.toList());
        assertThat(broadcasts.size()).isGreaterThanOrEqualTo(5);
        assertThat(broadcasts)
            .extracting(MessageRecord::getReceiverParticipantCode)
            .contains(
                "100000001",
                "200000001",
                "000023129",
                "000023229",
                "000023329"
            );
        MessageRecord notification = messages.stream()
            .filter(message -> "MEM.002.002".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(messageMapper.findPayload(notification.getId()).getRawXml())
            .contains("<BrTp>2</BrTp>")
            .contains("<BrClss>202</BrClss>")
            .contains("<BrSts>ST01</BrSts>")
            .contains("<PrCd>31</PrCd>")
            .containsPattern("<BrCd>[0-9]{21}</BrCd>");
        // 生成的 MEM.002/MEM.005 必须符合下行 XSD。
        for (MessageRecord message : messages) {
            if ("MEM.002.002".equals(message.getMessageCode())
                || "MEM.005.002".equals(message.getMessageCode())) {
                xsdValidationService.validate(
                    message.getMessageCode(),
                    "D",
                    messageMapper.findPayload(message.getId())
                        .getRawXml()
                        .getBytes(StandardCharsets.UTF_8)
                );
            }
        }
    }

    @Test
    void maintainsBranchEmailAndLeiCodeAndRejectsEmptyChange() {
        String emptyId = messageIdService.nextParticipantAMessageId();
        String emptyBody = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(emptyId, LocalDateTime.now())
            + "<Brinfo><MbrId>100000</MbrId><MainBrId>100000001</MainBrId></Brinfo>"
            + "<InfElmt></InfElmt>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader emptyHeader = headerFactory.outgoing(
            "MEM.006.001", emptyId, "100000", "000000", "100000", "000000", "U"
        );
        InboundResult empty = inboundMessageService.handle(
            headerCodec.assemble(emptyHeader, emptyBody.getBytes(StandardCharsets.UTF_8))
        );
        assertThat(empty.getStatus()).isEqualTo("REJECTED");

        String messageId = messageIdService.nextParticipantAMessageId();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, LocalDateTime.now())
            + "<Brinfo><MbrId>100000</MbrId><MainBrId>100000001</MainBrId></Brinfo>"
            + "<InfElmt><Email>branch@example.test</Email></InfElmt>"
            + "<ExtInfs><ExtInf><Name>LEIcode</Name>"
            + "<Value>12345678901234567890</Value></ExtInf></ExtInfs>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "MEM.006.001", messageId, "100000", "000000", "100000", "000000", "U"
        );
        InboundResult maintained = inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
        assertThat(maintained.getStatus())
            .as(maintained.getResultMessage())
            .isEqualTo("COMPLETED");
        BranchParticipantRecord branch = subjectMapper.findBranch("100000", "100000001");
        assertThat(branch.getEmail()).isEqualTo("branch@example.test");
        assertThat(branch.getLeiCode()).isEqualTo("12345678901234567890");
    }

    @Test
    void maintainsEnterpriseAttachmentsAndReturnsThemInBasicQuery() {
        String socCode = "91310000MA1K3D009X";
        InboundResult added = sampleService.addEnterprise(
            socCode,
            "附件维护测试企业",
            "6222000000000000399"
        );
        assertThat(added.getStatus()).as(added.getResultMessage()).isEqualTo("COMPLETED");
        EnterpriseCustomerRecord enterprise =
            subjectMapper.findEnterpriseBySoc("100000", socCode);
        String messageId = messageIdService.nextParticipantAMessageId();
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(messageId, LocalDateTime.now())
            + "<RgstInf><AppBrId>100000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(LocalDate.now()) + "</Dt>"
            + "<ChgCtgy>CC01</ChgCtgy><SubChgCtgy>SC06</SubChgCtgy>"
            + "<SCOperTp>OT02</SCOperTp></BusiInf>"
            + "<CorpAttr><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<AttInfCol><AttInf><AttType>FT01</AttType>"
            + "<AttBtNo>BATCH000000000000000000000000001</AttBtNo></AttInf>"
            + "<AttInf><AttType>FT02</AttType>"
            + "<AttBtNo>BATCH000000000000000000000000002</AttBtNo></AttInf></AttInfCol>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "MEM.007.001", messageId, "100000", "000000", "100000", "000000", "U"
        );
        InboundResult maintained = inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
        assertThat(maintained.getStatus())
            .as(maintained.getResultMessage())
            .isEqualTo("COMPLETED");
        assertThat(subjectMapper.findAttachmentsByEnterpriseId(enterprise.getId()))
            .extracting("attType")
            .containsExactly("FT01", "FT02");
    }

    @Test
    void masterDataNotificationSampleKeepsParticipantACodesConsistent() {
        // 主数据通知样例必须携带规范代码，避免把机构 A 覆盖成 1/101/CC01。
        sampleService.sendMasterDataNotifications();
        BranchParticipantRecord branch = subjectMapper.findBranch(
            "100000",
            "100000001"
        );
        assertThat(branch.getBranchType()).isEqualTo("2");
        assertThat(branch.getBranchClass()).isEqualTo("202");
        assertThat(branch.getCorporateClass()).isEqualTo("CC00");
        assertThat(branch.getProvinceCode()).isEqualTo("31");
        assertThat(branch.getBranchStatus()).isEqualTo("ST01");
        assertThat(branch.getParticipantBusinessCode())
            .isEqualTo("121000003110000000100");
    }

    @Test
    void sendsSingleChannelAndBranchRelationNotificationsForSubjectPage() {
        InboundResult channel = sampleService.sendChannelNotification();
        assertThat(channel.getStatus()).isEqualTo("COMPLETED");
        assertThat(channel.getMessageCode()).isEqualTo("MEM.001.002");
        assertThat(subjectMapper.findChannel("100000").getClearingMode())
            .isEqualTo("CLE001");

        InboundResult relation = sampleService.sendBranchRelationNotification();
        assertThat(relation.getStatus()).isEqualTo("COMPLETED");
        assertThat(relation.getMessageCode()).isEqualTo("MEM.004.002");
        assertThat(
            subjectMapper.findBranchRelation("CC00", "299999999", "100000001")
        ).isNotNull();
        assertThat(subjectMapper.findEvents(500))
            .anyMatch(event ->
                "MEM.004.002".equals(event.getMessageCode())
                    && "BRANCH_RELATION".equals(event.getEntityType())
                    && "299999999->100000001".equals(event.getEntityKey())
                    && event.getAfterSnapshot().contains("originalParticipantCode")
            );
    }

    @Test
    void listsReportedFinancialInstitutionsAsNotificationTargets() {
        List<BusinessSubjectNotificationTarget> targets = notificationService.targets();

        assertThat(targets)
            .extracting(BusinessSubjectNotificationTarget::getChannelCode)
            .contains("100000", "100596", "100597", "100598", "200000")
            .doesNotContain("000000");
        BusinessSubjectNotificationTarget virtualChannel = targets.stream()
            .filter(target -> "100596".equals(target.getChannelCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(virtualChannel.isInternal()).isTrue();
        assertThat(virtualChannel.getParticipantCount()).isEqualTo(5);
        assertThat(virtualChannel.getChannelType()).isEqualTo("MT01");
        assertThat(virtualChannel.getChannelStatus()).isEqualTo("ST01");
        assertThat(virtualChannel.getClearingMode()).isEqualTo("CLE001");
    }

    @Test
    @Transactional
    void sendsPageInitiatedChannelNotificationAsMarketBroadcast() {
        BusinessSubjectNotificationRequest request = new BusinessSubjectNotificationRequest();
        request.setMessageCode("MEM.001.002");
        request.setChannelCode("100596");
        request.setChangeType("AT02");
        request.setChannelName("页面定制渠道名称");
        request.setChannelType("MT01");
        request.setChannelStatus("ST02");
        request.setClearingBankCode("000000023129");
        request.setClearingMode("CLE002");
        request.setSettlementConfirmation("2");

        BusinessSubjectNotificationResult result = notificationService.send(request);

        assertThat(result.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(result.getTargetChannelCode()).isEqualTo("999999");
        assertThat(result.getStatus()).isEqualTo("GENERATED");
        assertThat(result.getSendStatus()).isEqualTo("PENDING");
        assertThat(result.getOutboxIds()).isNotEmpty();
        MessageRecord generated = messageMapper.findById(result.getMessageInstanceId());
        assertThat(generated.getDirection()).isEqualTo("D");
        assertThat(generated.getReceiverParticipantCode()).isEqualTo("999999");
        BusinessChannelRecord channel = subjectMapper.findChannel("100596");
        assertThat(channel.getChannelName()).isEqualTo("页面定制渠道名称");
        assertThat(channel.getChannelStatus()).isEqualTo("INACTIVE");
        assertThat(channel.getClearingMode()).isEqualTo("CLE002");
        assertThat(channel.getSettlementConfirmation()).isEqualTo("2");
    }

    @Test
    @Transactional
    void sendsPageInitiatedBranchRelationNotificationAsMarketBroadcastWithoutTargetChannel() {
        BusinessSubjectNotificationRequest request = new BusinessSubjectNotificationRequest();
        request.setMessageCode("MEM.004.002");
        request.setChangeType("CC00");
        request.setOriginalParticipantCode("000023129");
        request.setCurrentParticipantCode("000023130");

        BusinessSubjectNotificationResult result = notificationService.send(request);

        assertThat(result.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(result.getTargetChannelCode()).isEqualTo("999999");
        assertThat(result.getStatus()).isEqualTo("GENERATED");
        assertThat(result.getOutboxIds()).isNotEmpty();
        MessageRecord generated = messageMapper.findById(result.getMessageInstanceId());
        assertThat(generated.getReceiverParticipantCode()).isEqualTo("999999");
        assertThat(
            subjectMapper.findBranchRelation("CC00", "000023129", "000023130")
        ).isNotNull();
    }

    @Test
    @Transactional
    void revokesBranchRelationAndCancelsOriginalBranch() {
        BranchParticipantRecord branch = new BranchParticipantRecord();
        branch.setBusinessChannelCode("100000");
        branch.setParticipantCode("299999998");
        branch.setParticipantBusinessCode("299999998000000000001");
        branch.setBranchType("2");
        branch.setBranchClass("202");
        branch.setFullNameZh("待承接测试机构");
        branch.setShortNameZh("待承接");
        branch.setProvinceCode("31");
        branch.setCorporateClass("CC00");
        branch.setBranchStatus("ST01");
        branch.setTransactionAccountStatus("ST01");
        branch.setCustodyAccountStatus("ST01");
        subjectMapper.insertBranch(branch);

        BranchTraderRecord trader = new BranchTraderRecord();
        trader.setBusinessChannelCode("100000");
        trader.setParticipantCode("299999998");
        trader.setUserId("TR998");
        trader.setUserType("UT01");
        trader.setUserRole("UR01");
        trader.setUserName("待承接机构交易员");
        trader.setUserStatus("ACTIVE");
        subjectMapper.insertTrader(trader);

        BusinessSubjectNotificationRequest request = new BusinessSubjectNotificationRequest();
        request.setMessageCode("MEM.004.002");
        request.setChangeType("CC00");
        request.setOriginalParticipantCode("299999998");
        request.setCurrentParticipantCode("100000001");
        BusinessSubjectNotificationResult added = notificationService.send(request);
        assertThat(added.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(added.getTargetChannelCode()).isEqualTo("999999");
        BranchParticipantRecord canceledBranch = subjectMapper.findBranch("100000", "299999998");
        assertThat(canceledBranch.getBranchStatus()).isEqualTo("ST03");
        assertThat(canceledBranch.getTransactionAccountStatus()).isEqualTo("ST03");
        assertThat(canceledBranch.getCustodyAccountStatus()).isEqualTo("ST03");
        assertThat(subjectMapper.findTrader("100000", "299999998", "TR998").getUserStatus())
            .isEqualTo("US04");
        assertThat(subjectMapper.findEvents(500))
            .anyMatch(event ->
                "MEM.004.002".equals(event.getMessageCode())
                    && "BRANCH".equals(event.getEntityType())
                    && "100000:299999998".equals(event.getEntityKey())
                    && "CANCELED".equals(event.getEventType())
            )
            .anyMatch(event ->
                "MEM.004.002".equals(event.getMessageCode())
                    && "TRADER".equals(event.getEntityType())
                    && "100000:299999998:TR998".equals(event.getEntityKey())
                    && "CANCELED".equals(event.getEventType())
            );
        assertThat(
            String.valueOf(
                subjectMapper.findBranchRelation("CC00", "299999998", "100000001")
                    .get("relation_status")
            )
        ).isEqualTo("ACTIVE");

        request.setChangeType("CC02");
        BusinessSubjectNotificationResult revoked = notificationService.send(request);
        assertThat(revoked.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(
            String.valueOf(
                subjectMapper.findBranchRelation("CC00", "299999998", "100000001")
                    .get("relation_status")
            )
        ).isEqualTo("REVOKED");
        BranchParticipantRecord restoredBranch = subjectMapper.findBranch("100000", "299999998");
        assertThat(restoredBranch.getBranchStatus()).isEqualTo("ST01");
        assertThat(restoredBranch.getTransactionAccountStatus()).isEqualTo("ST01");
        assertThat(restoredBranch.getCustodyAccountStatus()).isEqualTo("ST01");
        assertThat(subjectMapper.findTrader("100000", "299999998", "TR998").getUserStatus())
            .isEqualTo("US01");
        assertThat(subjectMapper.findEvents(500))
            .anyMatch(event ->
                "MEM.004.002".equals(event.getMessageCode())
                    && "BRANCH".equals(event.getEntityType())
                    && "100000:299999998".equals(event.getEntityKey())
                    && "UPDATED".equals(event.getEventType())
            )
            .anyMatch(event ->
                "MEM.004.002".equals(event.getMessageCode())
                    && "TRADER".equals(event.getEntityType())
                    && "100000:299999998:TR998".equals(event.getEntityKey())
                    && "UPDATED".equals(event.getEventType())
            );

        assertThatThrownBy(() -> notificationService.send(request))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                exception -> assertThat(exception.getCode())
                    .isEqualTo("BRANCH_RELATION_NOT_FOUND")
            );
    }

    @Test
    @Transactional
    void broadcastsNewExternalChannelAndRelationThroughBroadcastOutbox() {
        BusinessSubjectNotificationRequest request = new BusinessSubjectNotificationRequest();
        request.setMessageCode("MEM.001.002");
        request.setTargetChannelCode("123456");
        request.setChangeType("AT01");
        request.setChannelName("外部联调渠道");
        request.setChannelType("MT01");
        request.setChannelStatus("ST01");
        request.setClearingBankCode("123456789012");
        request.setClearingMode("CLE001");

        BusinessSubjectNotificationResult result = notificationService.send(request);

        assertThat(result.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(result.getTargetChannelCode()).isEqualTo("999999");
        assertThat(result.getStatus()).isEqualTo("GENERATED");
        assertThat(result.getSendStatus()).isEqualTo("PENDING");
        assertThat(result.getOutboxId()).isNotNull();
        BusinessChannelRecord channel = subjectMapper.findChannel("123456");
        assertThat(channel).isNotNull();
        assertThat(channel.getChannelName()).isEqualTo("外部联调渠道");
        MessageRecord generated = messageMapper.findById(result.getMessageInstanceId());
        assertThat(generated.getDirection()).isEqualTo("D");
        assertThat(generated.getProcessingStatus()).isEqualTo("GENERATED");
        assertThat(generated.getReceiverParticipantCode()).isEqualTo("999999");
        assertThat(outboxMapper.findDue(LocalDateTime.now().plusMinutes(5), 100))
            .anyMatch(task ->
                result.getOutboxId().equals(task.getId())
                    && "999999".equals(task.getTargetParticipantCode())
                    && task.getEndpointUrl().contains("65535")
            );
        assertThat(subjectMapper.findEvents(500))
            .anyMatch(event ->
                "MEM.001.002".equals(event.getMessageCode())
                    && "CHANNEL".equals(event.getEntityType())
                    && "123456".equals(event.getEntityKey())
            );

        BranchParticipantRecord originalExt = new BranchParticipantRecord();
        originalExt.setBusinessChannelCode("123456");
        originalExt.setParticipantCode("000023999");
        originalExt.setParticipantBusinessCode("121234563100002399900");
        originalExt.setBranchType("2");
        originalExt.setBranchClass("202");
        originalExt.setFullNameZh("外部联调原机构");
        originalExt.setShortNameZh("外部原机构");
        originalExt.setProvinceCode("31");
        originalExt.setCorporateClass("CC00");
        originalExt.setBranchStatus("ST01");
        originalExt.setTransactionAccountStatus("ST01");
        originalExt.setCustodyAccountStatus("ST01");
        subjectMapper.insertBranch(originalExt);

        BranchParticipantRecord currentExt = new BranchParticipantRecord();
        currentExt.setBusinessChannelCode("123456");
        currentExt.setParticipantCode("000023998");
        currentExt.setParticipantBusinessCode("121234563100002399800");
        currentExt.setBranchType("2");
        currentExt.setBranchClass("202");
        currentExt.setFullNameZh("外部联调承接机构");
        currentExt.setShortNameZh("外部承接机构");
        currentExt.setProvinceCode("31");
        currentExt.setCorporateClass("CC00");
        currentExt.setBranchStatus("ST01");
        currentExt.setTransactionAccountStatus("ST01");
        currentExt.setCustodyAccountStatus("ST01");
        subjectMapper.insertBranch(currentExt);

        BusinessSubjectNotificationRequest relationRequest =
            new BusinessSubjectNotificationRequest();
        relationRequest.setMessageCode("MEM.004.002");
        relationRequest.setChangeType("CC00");
        relationRequest.setOriginalParticipantCode("000023999");
        relationRequest.setCurrentParticipantCode("000023998");
        BusinessSubjectNotificationResult relationResult =
            notificationService.send(relationRequest);
        assertThat(relationResult.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(relationResult.getTargetChannelCode()).isEqualTo("999999");
        assertThat(
            subjectMapper.findBranchRelation("CC00", "000023999", "000023998")
        ).isNotNull();
        assertThat(subjectMapper.findEvents(500))
            .anyMatch(event ->
                "MEM.004.002".equals(event.getMessageCode())
                    && "BRANCH_RELATION".equals(event.getEntityType())
                    && "000023999->000023998".equals(event.getEntityKey())
            );
    }

    @Test
    @Transactional
    void supportsPageInitiatedMem002Mem003BroadcastAndMem005UnicastWithCompanionMem002() {
        // 1. MEM.002.002 全市场广播新增机构参与者
        BusinessSubjectNotificationRequest mem002Req = new BusinessSubjectNotificationRequest();
        mem002Req.setMessageCode("MEM.002.002");
        mem002Req.setChannelCode("100596");
        mem002Req.setParticipantCode("000023199");
        mem002Req.setChangeType("AT01");
        mem002Req.setFullNameZh("浦江商行测试新支行");
        mem002Req.setShortNameZh("浦江新支行");
        mem002Req.setBranchType("2");
        mem002Req.setBranchClass("202");
        mem002Req.setCorporateClass("CC01");
        mem002Req.setProvinceCode("31");
        mem002Req.setBranchStatus("ST01");
        mem002Req.setSystemBankCode("100596000099");

        BusinessSubjectNotificationResult mem002Res = notificationService.send(mem002Req);
        assertThat(mem002Res.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(mem002Res.getTargetChannelCode()).isEqualTo("999999");
        assertThat(mem002Res.getOutboxIds()).isNotEmpty();
        BranchParticipantRecord createdBranch = subjectMapper.findBranch("100596", "000023199");
        assertThat(createdBranch).isNotNull();
        assertThat(createdBranch.getFullNameZh()).isEqualTo("浦江商行测试新支行");
        assertThat(createdBranch.getParticipantBusinessCode()).hasSize(21);

        // 2. MEM.003.002 非平台直连渠道广播新增交易员
        BusinessSubjectNotificationRequest mem003Req = new BusinessSubjectNotificationRequest();
        mem003Req.setMessageCode("MEM.003.002");
        mem003Req.setChannelCode("100596");
        mem003Req.setParticipantCode("000023199");
        mem003Req.setChangeType("AT01");
        mem003Req.setUserId("TR99");
        mem003Req.setUserName("新支行交易员");
        mem003Req.setUserType("UT04");
        mem003Req.setUserRole("UR01");
        mem003Req.setUserStatus("US01");
        mem003Req.setMobile("13800009999");
        mem003Req.setMobilePublicFlag("1");

        BusinessSubjectNotificationResult mem003Res = notificationService.send(mem003Req);
        assertThat(mem003Res.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(mem003Res.getTargetChannelCode()).isEqualTo("999999");
        assertThat(subjectMapper.findTrader("100596", "000023199", "TR99")).isNotNull();

        // 3. MEM.005.002 所属渠道定向（外部渠道 100000）+ 一键联动 MEM.002.002 全市场广播
        BusinessSubjectNotificationRequest mem005Req = new BusinessSubjectNotificationRequest();
        mem005Req.setMessageCode("MEM.005.002");
        mem005Req.setChannelCode("100000");
        mem005Req.setParticipantCode("100000001");
        mem005Req.setChangeType("AT02");
        mem005Req.setOperatorType("OT01");
        mem005Req.setFullNameZh("华东商业银行股份有限公司（场务联动更新）");
        mem005Req.setShortNameZh("华东商行A");
        mem005Req.setBranchAccountName("华东商行内部专户");
        mem005Req.setBranchAccountId("ACCT100000001");
        mem005Req.setFundAccountNo("FUND100000001");
        mem005Req.setAdmin1Id("ADM01");
        mem005Req.setAdmin1Name("场务管理员");
        mem005Req.setAdmin1Status("US01");
        mem005Req.setAlsoBroadcastMem002(Boolean.TRUE);

        BusinessSubjectNotificationResult mem005Res = notificationService.send(mem005Req);
        assertThat(mem005Res.getDeliveryMode()).isEqualTo("DOWNLINK");
        assertThat(mem005Res.getTargetChannelCode()).isEqualTo("100000");
        assertThat(mem005Res.getOutboxId()).isNotNull();
        assertThat(mem005Res.getCompanionMessageCode()).isEqualTo("MEM.002.002");
        assertThat(mem005Res.getCompanionMessageInstanceId()).isNotNull();
        assertThat(mem005Res.getCompanionOutboxIds()).isNotEmpty();
        MessageRecord mem005Msg = messageMapper.findById(mem005Res.getMessageInstanceId());
        assertThat(mem005Msg.getReceiverChannelCode()).isEqualTo("100000");
        MessageRecord mem002CompanionMsg =
            messageMapper.findById(mem005Res.getCompanionMessageInstanceId());
        assertThat(mem002CompanionMsg.getReceiverChannelCode()).isEqualTo("999999");
        BranchParticipantRecord updated = subjectMapper.findBranch("100000", "100000001");
        assertThat(updated.getBranchAccountId()).isEqualTo("ACCT100000001");
        assertThat(updated.getFundAccountNo()).isEqualTo("FUND100000001");
    }

    @Test
    @Transactional
    void mem004OptionallyBroadcastsCompanionMem002CancellationOnlyWhenEffectiveNow() {
        // 1. 未来生效日期：即便勾选联动也不提前广播 MEM002 注销
        BusinessSubjectNotificationRequest futureReq = new BusinessSubjectNotificationRequest();
        futureReq.setMessageCode("MEM.004.002");
        futureReq.setChangeType("CC00");
        futureReq.setOriginalParticipantCode("000023129");
        futureReq.setCurrentParticipantCode("000023130");
        futureReq.setEffectiveDate(LocalDate.now().plusDays(3).toString());
        futureReq.setAlsoBroadcastMem002(Boolean.TRUE);

        BusinessSubjectNotificationResult futureRes = notificationService.send(futureReq);
        assertThat(futureRes.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(futureRes.getCompanionMessageCode()).isNull();
        assertThat(subjectMapper.findBranch("100596", "000023129").getBranchStatus())
            .isEqualTo("ST01");

        // 2. 当日生效：同事务联动全市场广播 MEM.002.002（BrSts=ST03，接收方 999999）
        BusinessSubjectNotificationRequest effectiveReq = new BusinessSubjectNotificationRequest();
        effectiveReq.setMessageCode("MEM.004.002");
        effectiveReq.setChangeType("CC01");
        effectiveReq.setOriginalParticipantCode("000023129");
        effectiveReq.setCurrentParticipantCode("000023130");
        effectiveReq.setEffectiveDate(LocalDate.now().toString());
        effectiveReq.setAlsoBroadcastMem002(Boolean.TRUE);

        BusinessSubjectNotificationResult effectiveRes = notificationService.send(effectiveReq);
        assertThat(effectiveRes.getDeliveryMode()).isEqualTo("BROADCAST");
        assertThat(effectiveRes.getCompanionMessageCode()).isEqualTo("MEM.002.002");
        assertThat(effectiveRes.getCompanionMessageInstanceId()).isNotNull();
        assertThat(effectiveRes.getCompanionOutboxIds()).isNotEmpty();
        MessageRecord companionMsg =
            messageMapper.findById(effectiveRes.getCompanionMessageInstanceId());
        assertThat(companionMsg.getReceiverChannelCode()).isEqualTo("999999");
        String companionXml =
            messageMapper.findPayload(effectiveRes.getCompanionMessageInstanceId()).getRawXml();
        assertThat(companionXml)
            .contains("<BrId>000023129</BrId>")
            .contains("<BrSts>ST03</BrSts>");
        assertThat(subjectMapper.findBranch("100596", "000023129").getBranchStatus())
            .isEqualTo("ST03");
    }

    @Test
    void rejectsInvalidTargetChannelBeforeWriting() {
        BusinessSubjectNotificationRequest request = new BusinessSubjectNotificationRequest();
        request.setMessageCode("MEM.001.002");
        request.setTargetChannelCode("12345");
        request.setChannelName("非法渠道");

        assertThatThrownBy(() -> notificationService.send(request))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                exception -> assertThat(exception.getCode())
                    .isEqualTo("TARGET_CHANNEL_INVALID")
            );
    }

    private String msgId(String messageId, LocalDateTime now) {
        return "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + DATE_TIME.format(now)
            + "</CreDtTm></MsgId>";
    }
}
