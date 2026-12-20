package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.CancellationRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.RecourseSettlementRecord;
import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.CancellationMapper;
import com.finance.billsim.persistence.mapper.FileMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.service.BillCancellationSampleService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.DayEndBatchService;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.PendingBusinessExpiryService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.SampleLifecycleService;
import com.finance.billsim.service.SampleRecourseService;
import com.finance.billsim.service.SampleTradeService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 附录6状态流转表 P0 合规修复的端到端回归测试。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-p0-status;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class P0StatusConformanceIntegrationTest {
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    @Autowired
    private SampleLifecycleService sampleLifecycleService;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private SampleRecourseService sampleRecourseService;

    @Autowired
    private SampleTradeService sampleTradeService;

    @Autowired
    private BillCancellationSampleService cancellationSampleService;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private PendingBusinessExpiryService pendingBusinessExpiryService;

    @Autowired
    private DayEndBatchService dayEndBatchService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private BusinessDateService businessDateService;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private SimulatorXmlWriter xmlWriter;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private RecourseMapper recourseMapper;

    @Autowired
    private ApprovalMapper approvalMapper;

    @Autowired
    private CancellationMapper cancellationMapper;

    @Autowired
    private SimulationMapper simulationMapper;

    @Autowired
    private TradeFamilyMapper tradeFamilyMapper;

    @Autowired
    private FileMapper fileMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void p01VoidBeforeDueUsesStandardTerminatedStatusAndPassesCim025Query() {
        LocalDate businessDate = businessDateService.currentDate();
        sampleLifecycleService.issueBankBill();
        BillRecord issued = businessMapper.findFirstBillByStatus("已出票");
        jdbcTemplate.update(
            "UPDATE sim_bill SET due_date = ? WHERE id = ?",
            java.sql.Date.valueOf(businessDate.plusDays(1)),
            issued.getId()
        );

        dayEndBatchService.trigger(
            businessDate,
            Collections.singletonList("BILL_DUE_TRANSITION"),
            "P0-01 到期前一日作废校验"
        );
        // 单任务日终会把系统状态切到 SS01；恢复营业阶段 SS00 并刷新缓存，以便后续 CIM.024 及其他用例在营业阶段执行。
        jdbcTemplate.update("UPDATE sim_business_date SET system_status = 'SS00'");
        businessDateService.refresh();

        BillRecord voided = businessMapper.findBillById(issued.getId());
        assertThat(voided.getBillStatus()).isEqualTo("已终止");
        assertThat(voided.getCirculationFlag()).isEqualTo("已结束");

        InboundResult query = queryBillByCim024(voided);
        assertThat(query.getStatus())
            .as(query.getResultMessage())
            .isEqualTo("COMPLETED");
        MessageRecord cim025 = messageMapper.findByCorrelationId(query.getTraceId())
            .stream()
            .filter(message -> "CIM.025.001".equals(message.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String xml = messageMapper.findPayload(cim025.getId()).getRawXml();
        assertThat(xml)
            .contains("<CdStatus>CS05</CdStatus>")
            .contains("<CdTransFlag>TF0501</CdTransFlag>");
    }

    @Test
    void p02AndP03AcceptsBc14OnStandardMaturedInCollectionBillAndExportsUnpaidFile() {
        LocalDate businessDate = businessDateProvider.currentDate();
        BillRecord bill = sampleRecourseService.createEligibleBill();
        jdbcTemplate.update(
            "UPDATE sim_bill SET due_date = ?, bill_status = ?, circulation_flag = ? WHERE id = ?",
            java.sql.Date.valueOf(businessDate),
            "已到期",
            "托收在途",
            bill.getId()
        );

        List<Map<String, Object>> unpaidRows =
            fileMapper.findPromptPaymentUnpaidData(businessDate);
        assertThat(unpaidRows)
            .anyMatch(row -> bill.getPackageNo().equals(value(row, "package_no")));

        InboundResult notice =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC14");
        assertThat(notice.getStatus())
            .as(notice.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        BillRecord updated = businessMapper.findBillById(bill.getId());
        assertThat(updated.getBillStatus()).isEqualTo("已到期");
        assertThat(updated.getCirculationFlag()).isEqualTo("追索中");
    }

    @Test
    void p04AndP05CancelAndExpireRecourseSettlementUpdateRecordsAndKeepInRecourse() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        InboundResult notice =
            sampleRecourseService.recourseSample(bill.getPackageNo(), "BC15");
        String noticeMsgId = messageMapper.findById(notice.getMessageInstanceId()).getMessageId();

        // 1. 发起 FOP 同意清偿并由原同意清偿申请人（被追索人渠道 200000）发送 CIM.002 撤销
        InboundResult firstSettlement =
            sampleRecourseService.settlementSample(noticeMsgId, false, "ST02");
        assertThat(firstSettlement.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        MessageRecord settlementApp =
            messageMapper.findById(firstSettlement.getMessageInstanceId());
        InboundResult canceled = sendCim002Cancel(
            settlementApp,
            "200000",
            "200000001",
            "P0-05 撤回追索同意清偿"
        );
        assertThat(canceled.getStatus())
            .as(canceled.getResultMessage())
            .isEqualTo("CANCELED");

        RecourseRecord afterCancelRecourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(
                notice.getMessageInstanceId()
            );
        RecourseSettlementRecord afterCancelSettlement =
            recourseMapper.findSettlementByApplicationMessageInstanceId(
                firstSettlement.getMessageInstanceId()
            );
        assertThat(afterCancelRecourse.getRecourseStatus()).isEqualTo("NOTIFIED");
        assertThat(afterCancelSettlement.getSettlementStatus()).isEqualTo("CANCELED");
        BillRecord afterCancelBill = businessMapper.findBillById(bill.getId());
        assertThat(afterCancelBill.getBillStatus()).isEqualTo("已收票");
        assertThat(afterCancelBill.getCirculationFlag()).isEqualTo("追索中");

        // 2. 再次发起 FOP 同意清偿并走日终清退
        InboundResult secondSettlement =
            sampleRecourseService.settlementSample(noticeMsgId, false, "ST02");
        assertThat(secondSettlement.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        String expiryResult = pendingBusinessExpiryService.expire(
            afterCancelRecourse.getBusinessCaseId(),
            businessDateProvider.currentDate()
        );
        assertThat(expiryResult).startsWith("PENDING_BUSINESS_EXPIRED");
        RecourseRecord afterExpireRecourse =
            recourseMapper.findRecourseById(afterCancelRecourse.getId());
        RecourseSettlementRecord afterExpireSettlement =
            recourseMapper.findSettlementByApplicationMessageInstanceId(
                secondSettlement.getMessageInstanceId()
            );
        assertThat(afterExpireRecourse.getRecourseStatus()).isEqualTo("NOTIFIED");
        assertThat(afterExpireSettlement.getSettlementStatus()).isEqualTo("CANCELED");
        assertThat(businessMapper.findBillById(bill.getId()).getCirculationFlag())
            .isEqualTo("追索中");
    }

    @Test
    void p06TransferabilityRevokeEntersProcessingAndRestoresNonTransferableOnRejectOrCancel() {
        responsePolicyService.setAutoRespond(false);
        try {
            sampleLifecycleService.issueBankBill();
            BillRecord issued = businessMapper.findFirstBillByStatus("已出票");
            updateBillState(issued, "已收票", "已质押", "EM01");

            // 非“不可转让”流通标志不得发起不得转让标记撤销
            InboundResult invalidState =
                cancellationSampleService.revokeTransferability(issued.getPackageNo());
            assertThat(invalidState.getStatus()).isEqualTo("REJECTED");
            assertThat(invalidState.getResultMessage())
                .contains("已收票且不可转让");

            // 切回标准“已收票 / 不可转让”后发起，受理期间应转为“处理中”且 CIM.025 携带 TF0302
            BillRecord restricted = updateBillState(
                businessMapper.findBillById(issued.getId()),
                "已收票",
                "不可转让",
                "EM01"
            );
            InboundResult firstAttempt =
                cancellationSampleService.revokeTransferability(restricted.getPackageNo());
            assertThat(firstAttempt.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            BillRecord inProgress = businessMapper.findBillById(restricted.getId());
            assertThat(inProgress.getCirculationFlag()).isEqualTo("处理中");
            MessageRecord cim025 = messageMapper.findByCorrelationId(firstAttempt.getTraceId())
                .stream()
                .filter(message -> "CIM.025.001".equals(message.getMessageCode()))
                .findFirst()
                .orElseThrow(AssertionError::new);
            assertThat(messageMapper.findPayload(cim025.getId()).getRawXml())
                .contains("<CdTransFlag>TF0302</CdTransFlag>");

            // 拒绝应答后必须恢复“不可转让”
            ApprovalTaskRecord rejectTask = pendingTask(restricted.getPackageNo());
            InboundResult rejected =
                manualApprovalService.decide(rejectTask.getId(), false, "拒绝撤销不得转让");
            assertThat(rejected.getStatus()).isEqualTo("REJECTED");
            BillRecord afterReject = businessMapper.findBillById(restricted.getId());
            assertThat(afterReject.getBillStatus()).isEqualTo("已收票");
            assertThat(afterReject.getCirculationFlag()).isEqualTo("不可转让");
            assertThat(afterReject.getTransferabilityMark()).isEqualTo("EM01");

            // 再次发起并用 CIM.002 撤销，必须恢复“不可转让”且撤销台账状态为 CANCELED
            InboundResult secondAttempt =
                cancellationSampleService.revokeTransferability(restricted.getPackageNo());
            assertThat(secondAttempt.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
            assertThat(businessMapper.findBillById(restricted.getId()).getCirculationFlag())
                .isEqualTo("处理中");
            MessageRecord secondApp = messageMapper.findById(secondAttempt.getMessageInstanceId());
            ApprovalTaskRecord cancelTask = simulationMapper.findApprovalTaskByBusinessCase(
                secondApp.getBusinessCaseId()
            );
            InboundResult canceled = manualApprovalService.cancel(cancelTask.getId(), "撤回申请");
            assertThat(canceled.getStatus()).isEqualTo("CANCELED");
            BillRecord afterCancel = businessMapper.findBillById(restricted.getId());
            assertThat(afterCancel.getCirculationFlag()).isEqualTo("不可转让");
            CancellationRecord cancelRec =
                cancellationMapper.findByBusinessCaseId(secondApp.getBusinessCaseId());
            assertThat(cancelRec.getStatus()).isEqualTo("CANCELED");
        } finally {
            responsePolicyService.setAutoRespond(true);
        }
    }

    @Test
    void p07MaturedPledgeReleaseAcceptsInCollectionAndPreservesMaturedStatusOnManualDecision() {
        BillRecord bill = sampleRecourseService.createEligibleBill();
        // 同机构质押以便走手工签收（覆盖 Cim004ResponseService 分支）
        InboundResult pledgeResult = sampleApprovalService.pledge(bill.getPackageNo(), true);
        assertThat(pledgeResult.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        ApprovalTaskRecord pledgeTask = pendingTask(bill.getPackageNo());
        assertThat(manualApprovalService.decide(pledgeTask.getId(), true, "质押签收").getStatus())
            .isEqualTo("COMPLETED");

        // 模拟票据到期且提示付款被拒付，进入规范状态“已到期 / 托收在途”
        LocalDate businessDate = businessDateProvider.currentDate();
        jdbcTemplate.update(
            "UPDATE sim_bill SET due_date = ?, bill_status = ?, circulation_flag = ? WHERE id = ?",
            java.sql.Date.valueOf(businessDate),
            "已到期",
            "托收在途",
            bill.getId()
        );

        PledgeRecord activePledge = approvalMapper.findActivePledgeForUpdate(bill.getPackageNo());
        assertThat(activePledge).isNotNull();

        // 1. 已到期/托收在途允许发起质押解除，受理后变为“已到期 / 处理中”
        InboundResult release1 = sampleApprovalService.release(
            bill.getPackageNo(),
            activePledge.getPledgeeChannelCode(),
            activePledge.getPledgeeParticipantIdentifier()
        );
        assertThat(release1.getStatus())
            .as(release1.getResultMessage())
            .isEqualTo("APPLICATION_ACCEPTED");
        BillRecord pendingRelease = businessMapper.findBillById(bill.getId());
        assertThat(pendingRelease.getBillStatus()).isEqualTo("已到期");
        assertThat(pendingRelease.getCirculationFlag()).isEqualTo("处理中");

        // 2. 人工拒签必须保持“已到期 / 托收在途”，不得倒退为“已收票”
        ApprovalTaskRecord releaseTask1 = pendingTask(bill.getPackageNo());
        InboundResult rejected =
            manualApprovalService.decide(releaseTask1.getId(), false, "拒绝解质押");
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        BillRecord afterReject = businessMapper.findBillById(bill.getId());
        assertThat(afterReject.getBillStatus()).isEqualTo("已到期");
        assertThat(afterReject.getCirculationFlag()).isEqualTo("托收在途");

        // 3. 再次发起并人工同意签收，必须保持“已到期 / 托收在途”且质押状态变为 RELEASED
        InboundResult release2 = sampleApprovalService.release(
            bill.getPackageNo(),
            activePledge.getPledgeeChannelCode(),
            activePledge.getPledgeeParticipantIdentifier()
        );
        assertThat(release2.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        ApprovalTaskRecord releaseTask2 = pendingTask(bill.getPackageNo());
        InboundResult accepted =
            manualApprovalService.decide(releaseTask2.getId(), true, "同意解质押");
        assertThat(accepted.getStatus()).isEqualTo("COMPLETED");
        BillRecord afterAccept = businessMapper.findBillById(bill.getId());
        assertThat(afterAccept.getBillStatus()).isEqualTo("已到期");
        assertThat(afterAccept.getCirculationFlag()).isEqualTo("托收在途");
        PledgeRecord pledge = approvalMapper.findActivePledgeForUpdate(bill.getPackageNo());
        assertThat(pledge).isNull();
    }

    @Test
    void p08AnonymousRepoSubmitTransitionsToPledgedAndRejectsNonCirculatableBills() {
        String packageNo = "500000000000000000000000000001";
        InboundResult matched = sampleTradeService.anonymousRepoQuote(true, false);
        assertThat(matched.getStatus()).isEqualTo("COMPLETED");
        TradeAnonymousQuoteRecord quote = tradeFamilyMapper
            .findAnonymousQuoteByApplicationMessageId(matched.getMessageInstanceId());
        assertThat(quote.getQuoteStatus()).isEqualTo("MATCHED");

        InboundResult submitted = sampleTradeService.anonymousRepoSubmit(
            matched.getMessageInstanceId(),
            packageNo
        );
        assertThat(submitted.getStatus()).isEqualTo("COMPLETED");
        BillRecord pledged = businessMapper.findBillByPackageNo(packageNo);
        assertThat(pledged.getBillStatus()).isEqualTo("已收票");
        assertThat(pledged.getCirculationFlag()).isEqualTo("已质押");

        List<String> eventTypes = jdbcTemplate.queryForList(
            "SELECT event_type FROM sim_bill_state_event WHERE bill_id = ?",
            String.class,
            pledged.getId()
        );
        assertThat(eventTypes)
            .contains("TRADE_ANONYMOUS_BILLS_SUBMITTED", "TRADE_ANONYMOUS_PLEDGED");

        // 已质押票据不可再次用于匿名点击提票
        InboundResult secondMatched = sampleTradeService.anonymousRepoQuote(true, false);
        assertThat(secondMatched.getStatus()).isEqualTo("COMPLETED");
        InboundResult rejected = sampleTradeService.anonymousRepoSubmit(
            secondMatched.getMessageInstanceId(),
            packageNo
        );
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getResultMessage()).contains("已收票且可流通");
    }

    private InboundResult sendCim002Cancel(
        MessageRecord application,
        String applicantChannel,
        String applicantParticipant,
        String note
    ) {
        String messageId = "200000".equals(applicantChannel)
            ? messageIdService.nextVirtualBMessageId()
            : messageIdService.nextParticipantAMessageId();
        String xml = xmlWriter.cim002(
            messageId,
            LocalDateTime.now(),
            application.getMessageId(),
            application.getMessageCreatedAt(),
            applicantChannel,
            applicantParticipant,
            note
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.002.002",
            messageId,
            applicantChannel,
            "000000",
            applicantChannel,
            "000000",
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    private InboundResult queryBillByCim024(BillRecord bill) {
        String messageId = messageIdService.nextParticipantAMessageId();
        String subrange = String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        );
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(LocalDateTime.now()) + "</CreDtTm></MsgId>"
            + "<QryPsnInf><AppBrId>100000</AppBrId>"
            + "<NoDrtPtcptInf><Name>A-CORP</Name><SocCode>A-CORP</SocCode>"
            + "<DistTp>DT01</DistTp><CdAcctInf><Acct>A-CORP</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf></QryPsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiQry><QryType>CQT01</QryType><QryDt>"
            + businessDateProvider.currentDate() + "</QryDt></BusiQry>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount().setScale(2).toPlainString() + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "CIM.024.001",
            messageId,
            "100000",
            "000000",
            "100000",
            "000000",
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    private BillRecord updateBillState(
        BillRecord bill,
        String billStatus,
        String circulationFlag,
        String transferabilityMark
    ) {
        int updated = businessMapper.updateBillState(
            bill.getId(),
            billStatus,
            circulationFlag,
            transferabilityMark,
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            bill.getVersionNo()
        );
        assertThat(updated).isEqualTo(1);
        return businessMapper.findBillById(bill.getId());
    }

    private ApprovalTaskRecord pendingTask(String packageNo) {
        Map<String, Object> row = manualApprovalService.pending().stream()
            .filter(item -> packageNo.equals(value(item, "package_no")))
            .findFirst()
            .orElseThrow(AssertionError::new);
        Long taskId = Long.valueOf(String.valueOf(value(row, "task_id")));
        return simulationMapper.findApprovalTaskById(taskId);
    }

    private Object value(Map<String, Object> row, String key) {
        return row.get(key) != null ? row.get(key) : row.get(key.toUpperCase());
    }
}
