package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.Cim018Notification;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.DayEndCandidate;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.protocol.CommonNotificationXmlWriter;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 到期自动提示付款编排。
 *
 * <p>票交所在到期日自动发起提示付款：商票、冻结/止付票据生成 CIM.018、CIM.003、
 * CIM.004、CIM.001、CIM.004 应答链；未冻结/止付的银票、财票跳过应答链，直接进入清算。
 * 清算结果通过 CAS.001.002 同时通知持票人和付款责任方。本流程没有 NES.011.001 申请报文。
 */
@Service
public class MaturityPromptPaymentService {
    private static final Logger LOGGER = LoggerFactory.getLogger(
        MaturityPromptPaymentService.class
    );
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final BusinessMapper businessMapper;
    private final PaymentMapper paymentMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final DayEndMapper dayEndMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final CommonNotificationXmlWriter notificationXmlWriter;
    private final OutboxService outboxService;
    private final PaymentService paymentService;
    private final CommonNotificationService notificationService;
    private final ApprovalOrchestrationService orchestrationService;
    private final Cim025Assembler cim025Assembler;
    private final FileGenerationService fileGenerationService;
    private final DayEndExecutionCoordinator executionCoordinator;
    private final SimulatorProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    @Value("${simulator.day-end.max-items-per-run:1000}")
    private int maxItemsPerRun;

    public MaturityPromptPaymentService(
        BusinessMapper businessMapper,
        PaymentMapper paymentMapper,
        BusinessSubjectMapper subjectMapper,
        DayEndMapper dayEndMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        CommonNotificationXmlWriter notificationXmlWriter,
        OutboxService outboxService,
        PaymentService paymentService,
        CommonNotificationService notificationService,
        ApprovalOrchestrationService orchestrationService,
        Cim025Assembler cim025Assembler,
        FileGenerationService fileGenerationService,
        DayEndExecutionCoordinator executionCoordinator,
        SimulatorProperties properties,
        PlatformTransactionManager transactionManager,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.paymentMapper = paymentMapper;
        this.subjectMapper = subjectMapper;
        this.dayEndMapper = dayEndMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.notificationXmlWriter = notificationXmlWriter;
        this.outboxService = outboxService;
        this.paymentService = paymentService;
        this.notificationService = notificationService;
        this.orchestrationService = orchestrationService;
        this.cim025Assembler = cim025Assembler;
        this.fileGenerationService = fileGenerationService;
        this.executionCoordinator = executionCoordinator;
        this.properties = properties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * 处理业务日期当天所有到期且未结清的票据，并生成日初文件。
     *
     * @param businessDate 业务日期。
     *
     * @return 批次统计。
     */
    public Map<String, Object> processDueBills(LocalDate businessDate) {
        return executionCoordinator.runExclusive(
            "到期自动提示付款批量",
            () -> doProcessDueBills(businessDate)
        );
    }

    /**
     * 在独占协调锁内执行日初文件生成与到期票据逐笔提示付款。
     *
     * @param businessDate 业务日期。
     *
     * @return 批次统计。
     */
    private Map<String, Object> doProcessDueBills(LocalDate businessDate) {
        int failed = 0;
        List<String> failures = new ArrayList<String>();
        // 日初文件必须先反映自动发起前的历史行为，不能被本次清算状态事件污染。
        try {
            fileGenerationService.generateMaturityHistory(
                businessDate,
                "到期自动提示付款日初文件"
            );
        } catch (RuntimeException exception) {
            failed++;
            failures.add("file: " + exception.getMessage());
            LOGGER.warn("Maturity history file generation failed", exception);
        }
        List<DayEndCandidate> candidates = dayEndMapper.findMaturityPromptCandidates(
            businessDate,
            Math.max(1, maxItemsPerRun)
        );
        int processed = 0;
        int skipped = 0;
        for (DayEndCandidate candidate : candidates) {
            try {
                String result = transactionTemplate.execute(
                    status -> processBill(
                        candidate.getBillId(),
                        candidate.getBusinessKey(),
                        businessDate
                    )
                );
                if (result != null && result.startsWith("skipped")) {
                    skipped++;
                } else {
                    processed++;
                }
            } catch (RuntimeException exception) {
                failed++;
                failures.add(candidate.getBusinessKey() + ": " + exception.getMessage());
                LOGGER.warn(
                    "Maturity prompt payment failed for {}",
                    candidate.getBusinessKey(),
                    exception
                );
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("businessDate", businessDate);
        result.put("candidates", candidates.size());
        result.put("processed", processed);
        result.put("skipped", skipped);
        result.put("failed", failed);
        result.put("failures", failures);
        return result;
    }

    /**
     * 处理单张到期票据；已被其他批次占用时跳过，保证重复执行不产生重复付款。
     *
     * @param packageNo 票据包号。
     * @param businessDate 业务日期。
     *
     * @return 处理结果代码。
     */
    @Transactional
    public String processBill(String packageNo, LocalDate businessDate) {
        return processBill(null, packageNo, businessDate);
    }

    /**
     * 按票据主键或包号处理单张到期票据（支持拆包子票与节假日到期顺延）。
     *
     * @param billId 票据主键，可为空（为空时按包号锁定）。
     * @param packageNo 票据包号。
     * @param businessDate 业务日期。
     * @return 处理结果代码。
     */
    @Transactional
    public String processBill(Long billId, String packageNo, LocalDate businessDate) {
        BillRecord bill = billId != null
            ? businessMapper.findBillForUpdateById(billId)
            : businessMapper.findBillForUpdate(packageNo);
        if (bill == null) {
            return "skipped: BILL_NOT_FOUND";
        }
        // 《上海票据交易所业务指南》§7.1.2：到期日遇非营业日顺延至下一营业日发起提示付款。
        if (bill.getDueDate() == null || bill.getDueDate().isAfter(businessDate)) {
            return "skipped: NOT_DUE_TODAY";
        }
        if (bill.getSettledFlag() != null && bill.getSettledFlag() == 1) {
            return "skipped: ALREADY_SETTLED";
        }
        if (Integer.valueOf(1).equals(bill.getOverdueFlag())) {
            return "skipped: ALREADY_OVERDUE";
        }
        if (!"已收票".equals(bill.getBillStatus())
            && !"已到期".equals(bill.getBillStatus())) {
            return "skipped: STATE_" + bill.getBillStatus();
        }
        if ("处理中".equals(bill.getCirculationFlag())
            || "待赎回".equals(bill.getCirculationFlag())
            || "追索中".equals(bill.getCirculationFlag())
            || "已结束".equals(bill.getCirculationFlag())) {
            return "skipped: FLAG_" + bill.getCirculationFlag();
        }
        if (paymentMapper.findActivePaymentByBill(bill.getId()) != null) {
            return "skipped: PAYMENT_IN_PROGRESS";
        }
        String businessKey = bill.getParentBillId() == null
            ? "MATURITY_PROMPT:" + bill.getPackageNo() + ":" + businessDate
            : "MATURITY_PROMPT:" + bill.getPackageNo() + ":" + bill.getId() + ":" + businessDate;
        if (businessMapper.findBusinessCaseByKey(businessKey) != null) {
            return "skipped: ALREADY_INITIATED";
        }

        com.finance.billsim.domain.PledgeRecord activePledge =
            paymentService.resolveActivePledge(bill);
        String presenterChannel = activePledge == null
            ? bill.getCurrentHolderChannelCode()
            : activePledge.getPledgeeChannelCode();
        String presenterIdentifier = activePledge == null
            ? bill.getCurrentHolderParticipantIdentifier()
            : activePledge.getPledgeeParticipantIdentifier();

        BusinessCaseRecord businessCase = new BusinessCaseRecord();
        businessCase.setBusinessType("PROMPT_PAYMENT");
        businessCase.setBusinessStatus("APPLICATION_ACCEPTED");
        businessCase.setBusinessKey(businessKey);
        businessCase.setInitiatorParticipantCode(
            orchestrationService.participantCode(presenterChannel)
        );
        businessCase.setCounterpartyParticipantCode(
            orchestrationService.participantCode(bill.getAcceptorChannelCode())
        );
        businessCase.setSameParticipantFlag(
            presenterChannel.equals(bill.getAcceptorChannelCode()) ? 1 : 0
        );
        businessCase.setCurrentStep("MATURITY_PROMPT_INITIATED");
        businessMapper.insertBusinessCase(businessCase);

        PaymentRecord payment = paymentService.createMaturityPromptPayment(
            bill,
            businessCase
        );
        boolean needsResponse = needsResponse(bill);
        boolean accepted = needsResponse ? acceptedByDefault(bill) : true;
        MessageRecord trigger = null;

        if (needsResponse) {
            trigger = generateNotice(bill, businessCase, businessDate, presenterChannel);
            orchestrationService.transitionBill(
                trigger,
                bill,
                businessCase,
                bill.getBillStatus(),
                "处理中",
                bill.getTransferabilityMark(),
                bill.getCurrentHolderParticipantCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getCurrentHolderChannelCode(),
                "MATURITY_PROMPT_INITIATED",
                "maturity-auto"
            );
        } else {
            orchestrationService.transitionBill(
                null,
                bill,
                businessCase,
                bill.getBillStatus(),
                "处理中",
                bill.getTransferabilityMark(),
                bill.getCurrentHolderParticipantCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getCurrentHolderChannelCode(),
                "MATURITY_PROMPT_INITIATED",
                "maturity-auto"
            );
        }

        String result;
        if (needsResponse) {
            MessageRecord forward = generateForward(
                bill,
                businessCase,
                trigger,
                businessDate,
                presenterChannel,
                presenterIdentifier
            );
            generateDetail(bill, businessCase, trigger, forward, presenterChannel);
            MessageRecord response = generateResponse(
                bill,
                businessCase,
                trigger,
                forward,
                accepted,
                presenterChannel
            );
            if (!accepted) {
                notifyAutomaticPaymentConfirmationRejected(
                    bill,
                    businessCase,
                    forward,
                    businessDate
                );
            }
            generateAck(bill, businessCase, trigger, response);
            generateFinal(bill, businessCase, trigger, response, accepted, presenterChannel);
            result = paymentService.applyMaturityPromptResponse(
                response,
                businessCase,
                bill,
                accepted
            );
        } else {
            result = paymentService.applyMaturityPromptResponse(
                null,
                businessCase,
                bill,
                true
            );
        }
        return "processed: " + result;
    }

    /**
     * 系统自动发起付款确认应答且结果为拒绝时，生成 CIM.018/NT04 通知解付行。
     *
     * <p>实现要点：冻结、止付和风险票据无法由模拟承兑人同意付款，系统自动以审批拒绝
     * `RR05` 应答；原报文标识使用承兑人先前收到的 CIM.003 转发报文标识，应答标识固定为
     * 拒绝 `SU01`。
     *
     * @param bill 已锁定的到期票据，提供票面信息、持票人和解付行渠道。
     * @param businessCase 自动提示付款业务案例，用于生成幂等键。
     * @param forward 承兑人先前收到的 CIM.003 转发报文，作为 NT04 的原报文标识。
     * @param businessDate 日终业务日期，写入 NT04 的 `Dt`。
     */
    private void notifyAutomaticPaymentConfirmationRejected(
        BillRecord bill,
        BusinessCaseRecord businessCase,
        MessageRecord forward,
        LocalDate businessDate
    ) {
        if (forward == null || bill.getAcceptorChannelCode() == null) {
            return;
        }
        notificationService.notifyBusiness(
            forward,
            bill,
            "NT04",
            null,
            "SU01",
            null,
            "RR05",
            "系统自动发起付款确认应答：审批拒绝",
            "冻结、止付或风险票据由系统自动拒绝付款确认",
            businessDate,
            "auto-payment-confirm:" + businessCase.getId(),
            bill.getAcceptorChannelCode()
        );
    }

    /**
     * 商票、冻结/止付票据和风险票据需要承兑人应答；其余银票/财票由票交所自动处理。
     */
    private boolean needsResponse(BillRecord bill) {
        if ("AC02".equals(bill.getBillType())) {
            return true;
        }
        if (bill.getFrozenFlag() != null && bill.getFrozenFlag() == 1) {
            return true;
        }
        if (bill.getStopPaymentFlag() != null && bill.getStopPaymentFlag() == 1) {
            return true;
        }
        return bill.getRiskStatus() != null
            && !"RS00".equals(bill.getRiskStatus());
    }

    private boolean acceptedByDefault(BillRecord bill) {
        if (bill.getFrozenFlag() != null && bill.getFrozenFlag() == 1) {
            return false;
        }
        if (bill.getStopPaymentFlag() != null && bill.getStopPaymentFlag() == 1) {
            return false;
        }
        if (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus())) {
            // 风险票据的提示付款只能由承兑人应答拒绝，不能由模拟器自动同意。
            return false;
        }
        return true;
    }

    /**
     * 生成 CIM.018（NT01），通知持票人票交所已自动发起需应答的提示付款。
     *
     * <p>实现要点：自动提示付款没有 NES.011.001，NT01 的 `OrgnlMsgId` 使用合成的申请标识，
     * `Dt` 使用日终业务日期；生成的 NT01 登记为业务案例根报文，供后续 NT05 追溯。
     *
     * @param bill 已到期票据，提供持票人渠道和票面信息。
     * @param businessCase 自动提示付款业务案例，用于关联报文和登记根报文。
     * @param businessDate 日终业务日期，写入 NT01 的 `Dt` 和合成申请时间。
     *
     * @return 返回已持久化并登记为根报文的 NT01 通知。
     */
    private MessageRecord generateNotice(
        BillRecord bill,
        BusinessCaseRecord businessCase,
        LocalDate businessDate,
        String presenterChannel
    ) {
        String applicationId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime applicationCreatedAt = businessDate.atTime(10, 0);
        Cim018Notification notification = new Cim018Notification();
        notification.setMessageId(messageIdService.nextExchangeMessageId());
        notification.setCreatedAt(now);
        notification.setOriginalMessageId(applicationId);
        notification.setOriginalCreatedAt(applicationCreatedAt);
        notification.setNotificationType("NT01");
        notification.setBusinessDate(businessDate);
        notification.setNote("票据到期，票交所自动发起提示付款");
        notification.setPackageNo(bill.getPackageNo());
        notification.setSubrange(fullRange(bill));
        notification.setAmount(bill.getFaceAmount());
        notification.setStandardAmount(bill.getStandardAmount());
        String xml = notificationXmlWriter.cim018(notification);
        TransportHeader header = headerFactory.outgoing(
            "CIM.018.001",
            notification.getMessageId(),
            properties.getExchangeChannelCode(),
            presenterChannel,
            properties.getExchangeChannelCode(),
            presenterChannel,
            "D"
        );
        MessageRecord message = messageRecorder.recordGenerated(
            "CIM.018.001",
            xml,
            header,
            "MATURITY_PROMPT:" + businessCase.getId(),
            null,
            null,
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(presenterChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(message, 1);
        businessCase.setRootMessageInstanceId(message.getId());
        businessMapper.updateBusinessCaseRootMessage(businessCase.getId(), message.getId());
        // 自动发起申请报文不落库；将合成申请标识记入业务案例步骤，便于追踪。
        orchestrationService.updateBusinessCase(
            businessCase,
            "APPLICATION_ACCEPTED",
            "MATURITY_PROMPT:" + applicationId
        );
        return message;
    }

    /**
     * 生成 CIM.003，向承兑人转发自动发起的提示付款申请（本场景不生成 CIM.025）。
     *
     * <p>实现要点：申请正文和通知报文都使用日终业务日期，创建时间仍使用实际时间。
     *
     * @param bill 已到期票据。
     * @param businessCase 自动提示付款业务案例。
     * @param notice 原始通知报文。
     * @param businessDate 日终运行所属的票交所业务日期。
     *
     * @return 返回生成的 CIM.003 报文。
     */
    private MessageRecord generateForward(
        BillRecord bill,
        BusinessCaseRecord businessCase,
        MessageRecord notice,
        LocalDate businessDate,
        String presenterChannel,
        String presenterIdentifier
    ) {
        String applicationId = originalApplicationId(notice);
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextExchangeMessageId();
        String applicationBody = applicationBody(
            bill,
            applicationId,
            now,
            businessDate,
            presenterChannel,
            presenterIdentifier
        );
        String xml = xmlWriter.cim003(
            messageId,
            now,
            applicationBody,
            "NES011",
            true,
            bill.getPackageNo(),
            fullRange(bill),
            bill.getFaceAmount(),
            bill.getStandardAmount(),
            bill.getBillType(),
            bill.getBillSource(),
            bill.getIssueDate(),
            bill.getDueDate(),
            java.util.Collections.<String, String>emptyMap()
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.003.002",
            messageId,
            properties.getExchangeChannelCode(),
            bill.getAcceptorChannelCode(),
            presenterChannel,
            bill.getAcceptorChannelCode(),
            "D"
        );
        MessageRecord forward = messageRecorder.recordGenerated(
            "CIM.003.002",
            xml,
            header,
            notice.getCorrelationId(),
            notice.getId(),
            notice.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(bill.getAcceptorChannelCode()),
            "GENERATED"
        );
        outboxService.enqueueToA(forward, 2);
        return forward;
    }

    /**
     * 生成 CIM.025，向承兑人下发票据详细信息。
     *
     * <p>实现要点：自动提示付款没有单独落库的 NES.011.001，`OrgnlMsgId` 使用合成申请标识；
     * 详情快照从票据主档、状态事件和历史行为组装，作为 CIM.003 的配套信息下发。
     *
     * @param bill 已到期票据。
     * @param businessCase 自动提示付款业务案例。
     * @param notice 原始通知报文。
     * @param forward 已生成的 CIM.003 转发报文。
     *
     * @return 返回生成的 CIM.025 报文。
     */
    private MessageRecord generateDetail(
        BillRecord bill,
        BusinessCaseRecord businessCase,
        MessageRecord notice,
        MessageRecord forward,
        String presenterChannel
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        Cim025Detail detail = cim025Assembler.assemble(bill);
        String xml = xmlWriter.cim025(
            messageId,
            now,
            originalApplicationId(notice),
            now,
            bill.getPackageNo(),
            fullRange(bill),
            bill.getFaceAmount(),
            bill.getStandardAmount(),
            bill.getBillType(),
            bill.getBillSource(),
            bill.getIssueDate(),
            bill.getDueDate(),
            bill.getBillStatus(),
            bill.getCirculationFlag(),
            bill.getRiskStatus(),
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getTransferabilityMark(),
            detail
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.025.001",
            messageId,
            properties.getExchangeChannelCode(),
            bill.getAcceptorChannelCode(),
            presenterChannel,
            bill.getAcceptorChannelCode(),
            "D"
        );
        MessageRecord response = messageRecorder.recordGenerated(
            "CIM.025.001",
            xml,
            header,
            notice.getCorrelationId(),
            notice.getId(),
            forward.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(bill.getAcceptorChannelCode()),
            "GENERATED"
        );
        outboxService.enqueueToA(response, 3);
        return response;
    }

    private MessageRecord generateResponse(
        BillRecord bill,
        BusinessCaseRecord businessCase,
        MessageRecord notice,
        MessageRecord forward,
        boolean accepted,
        String presenterChannel
    ) {
        String applicationId = originalApplicationId(notice);
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextVirtualBMessageId();
        String xml = xmlWriter.cim004(
            messageId,
            now,
            applicationId,
            now,
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantIdentifier(),
            accepted ? "SU00" : "SU01",
            null,
            accepted ? "承兑人同意付款" : "承兑人拒绝付款",
            null,
            false
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.004.002",
            messageId,
            bill.getAcceptorChannelCode(),
            properties.getExchangeChannelCode(),
            presenterChannel,
            bill.getAcceptorChannelCode(),
            "U"
        );
        return messageRecorder.recordGenerated(
            "CIM.004.002",
            xml,
            header,
            notice.getCorrelationId(),
            notice.getId(),
            forward.getId(),
            businessCase.getId(),
            "VIRTUAL_B",
            "B_TO_EX",
            "COMPLETED"
        );
    }

    private MessageRecord generateAck(
        BillRecord bill,
        BusinessCaseRecord businessCase,
        MessageRecord notice,
        MessageRecord response
    ) {
        String applicationId = originalApplicationId(notice);
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim001(
            messageId,
            now,
            applicationId,
            now,
            properties.getSuccessCode(),
            "自动应答报文已接收",
            null
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            bill.getAcceptorChannelCode(),
            bill.getAcceptorChannelCode(),
            properties.getExchangeChannelCode(),
            "D"
        );
        MessageRecord ack = messageRecorder.recordGenerated(
            "CIM.001.002",
            xml,
            header,
            notice.getCorrelationId(),
            notice.getId(),
            response.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(bill.getAcceptorChannelCode()),
            "COMPLETED"
        );
        outboxService.enqueueToA(ack, 3);
        return ack;
    }

    private MessageRecord generateFinal(
        BillRecord bill,
        BusinessCaseRecord businessCase,
        MessageRecord notice,
        MessageRecord response,
        boolean accepted,
        String presenterChannel
    ) {
        String applicationId = originalApplicationId(notice);
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim004(
            messageId,
            now,
            applicationId,
            now,
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantIdentifier(),
            accepted ? "SU00" : "SU01",
            null,
            accepted ? "承兑人同意付款" : "承兑人拒绝付款",
            null,
            true
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.004.002",
            messageId,
            properties.getExchangeChannelCode(),
            presenterChannel,
            presenterChannel,
            bill.getAcceptorChannelCode(),
            "D"
        );
        MessageRecord finalResponse = messageRecorder.recordGenerated(
            "CIM.004.002",
            xml,
            header,
            notice.getCorrelationId(),
            notice.getId(),
            response.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(presenterChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(finalResponse, 4);
        return finalResponse;
    }

    private String originalApplicationId(MessageRecord notice) {
        if (notice.getOriginalMessageId() != null
            && !notice.getOriginalMessageId().trim().isEmpty()) {
            return notice.getOriginalMessageId();
        }
        return notice.getMessageId();
    }

    /**
     * 自动提示付款的申请正文；该正文只嵌入 CIM.003，不作为 NES.011.001 单独落库。
     *
     * <p>实现要点：`BusiInf/Dt`、业务编号日期和 `SetDate` 使用日终业务日期，`CreDtTm` 使用实际时间。
     *
     * @param bill 已到期票据。
     * @param applicationId 合成申请标识。
     * @param now 实际报文创建时间。
     * @param businessDate 日终运行所属的票交所业务日期。
     *
     * @return 返回嵌入 CIM.003 的申请正文。
     */
    private String applicationBody(
        BillRecord bill,
        String applicationId,
        LocalDateTime now,
        LocalDate businessDate,
        String presenterChannel,
        String presenterIdentifier
    ) {
        EnterpriseCustomerRecord holder = subjectMapper.findEnterpriseByIdentifier(
            presenterChannel,
            presenterIdentifier
        );
        EnterpriseSettlementAccountRecord account = holder == null
            ? null
            : subjectMapper.findActiveSettlementAccountByEnterprise(
                holder.getId(),
                presenterChannel
            );
        String accountName = account == null
            ? (holder == null ? presenterIdentifier : holder.getCustomerName())
            : account.getAccountName();
        String accountNo = account == null
            ? presenterIdentifier
            : account.getAccountNo();
        String branchId = account == null
            ? orchestrationService.participantCode(presenterChannel)
            : orchestrationService.participantCode(account.getBusinessChannelCode());
        StringBuilder body = new StringBuilder();
        body.append("<MsgId><Id>").append(applicationId).append("</Id><CreDtTm>")
            .append(DATE_TIME.format(now)).append("</CreDtTm></MsgId>");
        body.append("<PstPsnInf>")
            .append(SampleParticipantXml.enterprise(
                presenterChannel,
                presenterIdentifier
            ))
            .append("</PstPsnInf>");
        body.append("<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>");
        body.append("<DraftBasicInf><CdNo>").append(bill.getPackageNo())
            .append("</CdNo><CdRange>").append(fullRange(bill)).append("</CdRange>")
            .append("<CdAmt Ccy=\"CNY\">").append(amount(bill.getFaceAmount()))
            .append("</CdAmt>");
        if (bill.getStandardAmount() != null) {
            body.append("<StdAmt Ccy=\"CNY\">")
                .append(amount(bill.getStandardAmount()))
                .append("</StdAmt>");
        }
        body.append("</DraftBasicInf>");
        body.append("<BusiInf><Dt>").append(DATE.format(businessDate))
            .append("</Dt><BusiCategory>BC13</BusiCategory>")
            .append("<BtNoInf><BtNo>AUTO")
            .append(businessDate.toString().replace("-", ""))
            .append("</BtNo></BtNoInf></BusiInf>");
        body.append("<SettleInf><SetMode>ST01</SetMode><ClrTp>CT01</ClrTp>")
            .append("<SetDate>").append(DATE.format(businessDate))
            .append("</SetDate><SetAmt Ccy=\"CNY\">")
            .append(amount(bill.getFaceAmount())).append("</SetAmt>")
            .append("<AcctInf><AcctName>").append(escape(accountName))
            .append("</AcctName><AcctNo>").append(escape(accountNo))
            .append("</AcctNo><BrId>").append(escape(branchId))
            .append("</BrId></AcctInf></SettleInf>");
        return body.toString();
    }

    private String logicalDirectionTo(String channelCode) {
        if (channelCode == null) {
            return "EX_TO_EXT";
        }
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return "EX_TO_A";
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return "EX_TO_B";
        }
        return properties.getExchangeChannelCode().equals(channelCode)
            ? "EX_TO_EX"
            : "EX_TO_EXT";
    }

    private String fullRange(BillRecord bill) {
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return "0";
        }
        return String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        );
    }

    private String amount(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2).toPlainString();
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
