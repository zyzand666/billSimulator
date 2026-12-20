package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.protocol.PaymentXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * DVP 清算请求、排队、成功、失败和票据结清处理。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `paymentMapper`、`businessMapper`、`messageMapper`、`orchestrationService`、`xmlWriter`、`paymentIdService`、`messageIdService`、`messageRecorder`；主要入口包括 `PaymentClearingService`、`start`、`completeQueued`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class PaymentClearingService {
    public static final String SUCCEEDED = "SUCCEEDED";
    public static final String FAILED = "FAILED";
    public static final String QUEUED = "QUEUED";

    private final PaymentMapper paymentMapper;
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final MessageMapper messageMapper;
    private final ApprovalOrchestrationService orchestrationService;
    private final PaymentXmlWriter xmlWriter;
    private final PaymentIdService paymentIdService;
    private final MessageIdService messageIdService;
    private final MessageRecorder messageRecorder;
    private final TransportHeaderFactory headerFactory;
    private final OutboxService outboxService;
    private final CommonNotificationService commonNotificationService;
    private final NotificationTargetResolver targetResolver;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `PaymentClearingService` 并保存运行期协作者。注入内容包括：付款持久化接口，用于读取或写入相关表、业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、orchestration业务组件，用于完成对应的校验、编排或持久化、XML 报文体生成组件，按 XSD 顺序构造字段、付款id业务组件，用于完成对应的校验、编排或持久化、报文id业务组件，用于完成对应的校验、编排或持久化、留痕组件，用于保存报文、状态或协议失败现场、传输报文头工厂，用于生成方向、参与机构和关联报文信息、待发送箱业务组件，用于完成对应的校验、编排或持久化、commonnotification业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“PaymentClearingService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param paymentMapper 付款持久化接口，用于读取或写入相关表。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param subjectMapper 机构参与者主数据接口，用于解析付款方开户行系统行号。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param paymentIdService 付款id业务组件，用于完成对应的校验、编排或持久化。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param commonNotificationService commonnotification业务组件，用于完成对应的校验、编排或持久化。
     * @param targetResolver 通知目标解析器，用于定位贴现行、贴现保证人和保证增信行。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“PaymentClearingService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public PaymentClearingService(
        PaymentMapper paymentMapper,
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        MessageMapper messageMapper,
        ApprovalOrchestrationService orchestrationService,
        PaymentXmlWriter xmlWriter,
        PaymentIdService paymentIdService,
        MessageIdService messageIdService,
        MessageRecorder messageRecorder,
        TransportHeaderFactory headerFactory,
        OutboxService outboxService,
        CommonNotificationService commonNotificationService,
        NotificationTargetResolver targetResolver,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.paymentMapper = paymentMapper;
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.messageMapper = messageMapper;
        this.orchestrationService = orchestrationService;
        this.xmlWriter = xmlWriter;
        this.paymentIdService = paymentIdService;
        this.messageIdService = messageIdService;
        this.messageRecorder = messageRecorder;
        this.headerFactory = headerFactory;
        this.outboxService = outboxService;
        this.commonNotificationService = commonNotificationService;
        this.targetResolver = targetResolver;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 推进开始的清算状态，登记处理结果并按需要结清或恢复票据。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param trigger 触发对象，类型为 `MessageRecord`，作为“start”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“start”处理的输入。
     * @param requestedOutcome requested结果，表示业务处理结果。
     * @param crossChannelNotice 是否cross渠道通知的开关。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @Transactional
    public PaymentClearingResult start(
        MessageRecord trigger,
        PaymentRecord payment,
        String requestedOutcome,
        boolean crossChannelNotice
    ) {
        return start(trigger, payment, requestedOutcome, crossChannelNotice, false);
    }

    /**
     * 启动清算；到期自动提示付款可选择同时向收付款双方发送 CAS.001.002。
     *
     * @param trigger 触发报文，允许为空（无需应答的自动提示付款）。
     * @param payment 付款记录。
     * @param requestedOutcome 清算结果。
     * @param crossChannelNotice 是否使用跨渠道清算结果通知。
     * @param notifyBothParties 是否通知付款方和收款方。
     *
     * @return 清算结果。
     */
    @Transactional
    public PaymentClearingResult start(
        MessageRecord trigger,
        PaymentRecord payment,
        String requestedOutcome,
        boolean crossChannelNotice,
        boolean notifyBothParties
    ) {
        ClearingRequestRecord clearing = new ClearingRequestRecord();
        clearing.setPaymentId(payment.getId());
        String orderNo = paymentIdService.nextClearingOrderNo();
        clearing.setDeliveryOrderNo(orderNo);
        clearing.setRequestNo(orderNo);
        clearing.setSettlementType("RE2011");
        clearing.setSettlementMode("ST01");
        clearing.setClearingType("CT01");
        clearing.setSettlementAmount(payment.getPaymentAmount());
        clearing.setPackageNo(payment.getPackageNo());
        clearing.setSubrange(payment.getSubrange());
        clearing.setDebtorParticipantCode(payment.getPayerParticipantCode());
        clearing.setCreditorParticipantCode(payment.getReceiverParticipantCode());
        clearing.setClearingStatus("REQUESTED");
        paymentMapper.insertClearingRequest(clearing);

        if (QUEUED.equals(requestedOutcome)) {
            clearing.setQueuedAt(LocalDateTime.now(clock));
            paymentMapper.updateClearingStatus(
                clearing.getId(),
                "QUEUED",
                null,
                null,
                "付款方资金账户余额不足，等待资金补足"
            );
            paymentMapper.updatePaymentClearing(
                payment.getId(),
                "CLEARING_QUEUED",
                "SF02",
                "付款方资金账户余额不足，资金进入清算排队"
            );
            MessageRecord notice = generateNotice(
                trigger,
                payment,
                clearing,
                "CAS.002.002",
                xmlWriter.cas002(
                    messageIdService.nextExchangeMessageId(),
                    LocalDateTime.now(clock),
                    payment,
                    clearing
                )
            );
            updateBusinessCase(payment, "CLEARING_QUEUED", "CLEARING_QUEUED");
            return new PaymentClearingResult(
                clearing,
                notice,
                "CLEARING_QUEUED",
                "queued for funds"
            );
        }
        return finish(
            trigger,
            payment,
            clearing,
            requestedOutcome,
            crossChannelNotice,
            notifyBothParties
        );
    }

    /**
     * 更新`Queued`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param clearingRequestId 清算请求业务标识。
     * @param success 是否成功的开关。
     * @param crossChannelNotice 是否cross渠道通知的开关。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @Transactional
    public PaymentClearingResult completeQueued(
        Long clearingRequestId,
        boolean success,
        boolean crossChannelNotice
    ) {
        return completeQueued(
            clearingRequestId,
            success,
            Boolean.valueOf(crossChannelNotice)
        );
    }

    /**
     * 完成排队中的 DVP 清算请求；当 {@code crossChannelNotice} 为空时，按付款类型自动判定
     * （主动付款 {@code ACTIVE} 下发 {@code CAS.016.001}，提示付款 {@code PROMPT} 下发 {@code CAS.001.002}）。
     *
     * @param clearingRequestId 清算请求主键。
     * @param success 是否清算成功。
     * @param crossChannelNotice 是否强制跨渠道清算通知；传 {@code null} 时按付款类型自动判定。
     *
     * @return 清算结果与生成的下行通知报文。
     */
    @Transactional
    public PaymentClearingResult completeQueued(
        Long clearingRequestId,
        boolean success,
        Boolean crossChannelNotice
    ) {
        ClearingRequestRecord initialClearing =
            paymentMapper.findClearingRequestById(clearingRequestId);
        if (initialClearing == null || !"QUEUED".equals(initialClearing.getClearingStatus())) {
            throw new BusinessValidationException(
                "CLEARING_NOT_QUEUED",
                "清算请求不存在或不在排队状态"
            );
        }
        PaymentRecord initialPayment =
            paymentMapper.findPaymentById(initialClearing.getPaymentId());
        if (initialPayment == null) {
            throw new BusinessValidationException(
                "PAYMENT_CONTEXT_MISSING",
                "清算请求关联的付款业务或票据不存在"
            );
        }
        // 统一加锁顺序：sim_business_case -> sim_bill -> sim_payment -> sim_clearing_request，
        // 防止并发完成排队清算导致重复发包、状态反转或 AB-BA 死锁。
        if (initialPayment.getBusinessCaseId() != null) {
            businessMapper.findBusinessCaseByIdForUpdate(initialPayment.getBusinessCaseId());
        }
        BillRecord bill = orchestrationService.lockBillByIdOrPackage(
            initialPayment.getBillId(),
            initialPayment.getPackageNo()
        );
        PaymentRecord payment = paymentMapper.findPaymentByIdForUpdate(initialPayment.getId());
        ClearingRequestRecord clearing =
            paymentMapper.findClearingRequestByIdForUpdate(clearingRequestId);
        if (clearing == null || !"QUEUED".equals(clearing.getClearingStatus())) {
            throw new BusinessValidationException(
                "CLEARING_NOT_QUEUED",
                "清算请求不存在或不在排队状态"
            );
        }
        if (payment == null || bill == null) {
            throw new BusinessValidationException(
                "PAYMENT_CONTEXT_MISSING",
                "清算请求关联的付款业务或票据不存在"
            );
        }
        MessageRecord source = sourceForPayment(null, payment);
        boolean effectiveCrossChannel = crossChannelNotice != null
            ? crossChannelNotice.booleanValue()
            : "ACTIVE".equals(payment.getPaymentType());
        return finish(
            source,
            payment,
            clearing,
            success ? SUCCEEDED : FAILED,
            effectiveCrossChannel,
            false
        );
    }

    /**
     * 推进`finish`的清算状态，登记处理结果并按需要结清或恢复票据。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param trigger 触发对象，类型为 `MessageRecord`，作为“finish”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“finish”处理的输入。
     * @param clearing 清算对象，类型为 `ClearingRequestRecord`，作为“finish”处理的输入。
     * @param outcome 结果字符串值，具体格式由对应协议字段约束。
     * @param crossChannelNotice 是否cross渠道通知的开关。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private PaymentClearingResult finish(
        MessageRecord trigger,
        PaymentRecord payment,
        ClearingRequestRecord clearing,
        String outcome,
        boolean crossChannelNotice,
        boolean notifyBothParties
    ) {
        boolean success = SUCCEEDED.equals(outcome);
        String resultCode = success ? "R20" : "R21";
        String failureCode = success ? null : "SF02";
        String failureReason = success
            ? null
            : "付款方资金账户余额不足，资金结算失败";
        paymentMapper.updateClearingStatus(
            clearing.getId(),
            success ? "SUCCEEDED" : "FAILED",
            resultCode,
            failureCode,
            failureReason
        );
        clearing.setClearingStatus(success ? "SUCCEEDED" : "FAILED");
        clearing.setResultCode(resultCode);
        clearing.setFailureCode(failureCode);
        clearing.setFailureReason(failureReason);

        String messageCode = crossChannelNotice ? "CAS.016.001" : "CAS.001.002";
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = crossChannelNotice
            ? xmlWriter.cas016(
                messageId,
                LocalDateTime.now(clock),
                payment,
                clearing,
                resultCode,
                failureCode,
                failureReason
            )
            : xmlWriter.cas001(
                messageId,
                LocalDateTime.now(clock),
                payment,
                clearing,
                resultCode,
                failureCode,
                failureReason
            );
        MessageRecord notice = generateNotice(
            trigger,
            payment,
            clearing,
            messageCode,
            xml
        );
        if (notifyBothParties
            && !crossChannelNotice
            && payment.getPayerChannelCode() != null
            && !payment.getPayerChannelCode().equals(payment.getReceiverChannelCode())) {
            String payerMessageId = messageIdService.nextExchangeMessageId();
            String payerXml = xmlWriter.cas001(
                payerMessageId,
                LocalDateTime.now(clock),
                payment,
                clearing,
                resultCode,
                failureCode,
                failureReason
            );
            generateNoticeTo(
                trigger,
                payment,
                clearing,
                messageCode,
                payerXml,
                payment.getPayerChannelCode(),
                payment.getPayerParticipantCode(),
                logicalDirectionTo(payment.getPayerChannelCode())
            );
        }
        if (success) {
            settleBill(trigger, payment);
            paymentMapper.updatePaymentClearing(payment.getId(), "COMPLETED", null, null);
            updateBusinessCase(payment, "COMPLETED", "PAYMENT_SETTLED");
            BillRecord settledBill = businessMapper.findBillById(payment.getBillId());
            if (crossChannelNotice) {
                MessageRecord nt10Source = sourceForPayment(trigger, payment);
                if (nt10Source != null) {
                    // NT10 是清算成功通知：应答标识固定为同意 SU00，结算结果填写 R20。
                    commonNotificationService.notifyBusiness(
                        nt10Source,
                        settledBill,
                        "NT10",
                        null,
                        "SU00",
                        resultCode,
                        null,
                        null,
                        "跨渠道清算成功",
                        "clearing:" + clearing.getId(),
                        payment.getReceiverChannelCode()
                    );
                }
            }
            return new PaymentClearingResult(
                clearing,
                notice,
                "PAYMENT_COMPLETED",
                "clearing succeeded"
            );
        }
        restoreBill(trigger, payment);
        BillRecord restoredBill = businessMapper.findBillById(payment.getBillId());
        notifyContingentRecourse(
            trigger,
            payment,
            clearing,
            restoredBill,
            failureReason
        );
        notifySettlementFailure(
            trigger,
            payment,
            clearing,
            restoredBill,
            resultCode,
            failureReason
        );
        paymentMapper.updatePaymentClearing(
            payment.getId(),
            "REJECTED",
            failureCode,
            failureReason
        );
        updateBusinessCase(payment, "REJECTED", "PAYMENT_CLEARING_FAILED");
        return new PaymentClearingResult(
            clearing,
            notice,
            "PAYMENT_REJECTED",
            "clearing failed"
        );
    }

    /**
     * 生成提示付款清算失败后的 CIM.019/AR07 或有追偿通知。
     *
     * <p>实现要点：规范只对到期自动提示付款和承兑人主动付款替代在途提示付款的清算失败
     * 发送 AR07，期前手动提示付款和期后再次发起的提示付款不发送；通知对象为持票人以外的
     * 保证增信行、贴现行和贴现保证人，不能回退为持票人。
     *
     * @param trigger 触发报文，可为空。
     * @param payment 付款记录，提供付款类型和业务案例。
     * @param clearing 本次清算请求，提供幂等键。
     * @param bill 恢复后的票据快照，提供包号和持票人。
     * @param failureReason 清算失败原因，写入 AR07 的备注2。
     */
    private void notifyContingentRecourse(
        MessageRecord trigger,
        PaymentRecord payment,
        ClearingRequestRecord clearing,
        BillRecord bill,
        String failureReason
    ) {
        boolean automaticMaturity = "PROMPT".equals(payment.getPaymentType())
            && payment.getApplicationMessageInstanceId() == null;
        boolean activePayment = "ACTIVE".equals(payment.getPaymentType());
        if (!automaticMaturity && !activePayment) {
            return;
        }
        List<String> targets = targetResolver.contingentRecourseChannels(bill);
        if (targets.isEmpty()) {
            return;
        }
        MessageRecord source = sourceForPayment(trigger, payment);
        commonNotificationService.notifyBillChange(
            source,
            bill,
            payment.getBusinessCaseId(),
            "AR07",
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            null,
            "提示付款清算失败，形成或有追偿",
            failureReason,
            "clearing-failure:" + clearing.getId(),
            targets.toArray(new String[targets.size()])
        );
    }

    /**
     * 生成扣款确认失败后的 CIM.018/NT11 资金清算结果通知。
     *
     * <p>实现要点：仅在资金付款方业务办理机构与结算账户开户行不一致时发送；
     * 应答标识固定为拒绝 `SU01`，结算结果填写清算失败结果代码，通知原业务申请人和应答人。
     *
     * @param trigger 触发报文，可为空。
     * @param payment 付款记录，提供付款方渠道、开户行和收款方渠道。
     * @param clearing 本次清算请求，提供幂等键。
     * @param bill 恢复后的票据快照，作为通知关联票据。
     * @param resultCode 清算结果代码，写入 NT11 的结算结果。
     * @param failureReason 清算失败原因，写入通知备注。
     */
    private void notifySettlementFailure(
        MessageRecord trigger,
        PaymentRecord payment,
        ClearingRequestRecord clearing,
        BillRecord bill,
        String resultCode,
        String failureReason
    ) {
        if (!payerBusinessBankMismatch(payment)) {
            return;
        }
        MessageRecord source = sourceForPayment(trigger, payment);
        if (source == null) {
            return;
        }
        List<String> targets = new java.util.ArrayList<String>();
        addTarget(targets, payment.getPayerChannelCode());
        addTarget(targets, payment.getReceiverChannelCode());
        if (targets.isEmpty()) {
            return;
        }
        commonNotificationService.notifyBusiness(
            source,
            bill,
            "NT11",
            null,
            "SU01",
            resultCode,
            null,
            null,
            "扣款确认失败，业务终止",
            "clearing-nt11:" + clearing.getId(),
            targets.toArray(new String[targets.size()])
        );
    }

    /**
     * 判断付款方业务办理机构与结算账户开户行是否不一致。
     *
     * <p>实现要点：把付款方参与者代码解析为机构主数据中的 12 位系统行号，再与付款记录中的
     * 结算账户开户行比较；主数据缺失或系统行号为空时不判定为不一致，避免把未登记机构误报成
     * 扣款确认失败。
     *
     * @param payment 付款记录，提供付款方渠道、参与者代码和结算账户开户行。
     *
     * @return 两者均存在且系统行号不同时返回 `true`。
     */
    private boolean payerBusinessBankMismatch(PaymentRecord payment) {
        String openBranchId = payment.getPayerOpenBranchId();
        if (openBranchId == null || openBranchId.trim().isEmpty()) {
            return false;
        }
        BranchParticipantRecord branch = payment.getPayerParticipantCode() == null
            ? null
            : subjectMapper.findBranchByParticipantCode(
                payment.getPayerParticipantCode()
            );
        if (branch == null && payment.getPayerChannelCode() != null) {
            branch = subjectMapper.findBranch(
                payment.getPayerChannelCode(),
                payment.getPayerParticipantCode()
            );
        }
        if (branch == null
            || branch.getSystemBankCode() == null
            || branch.getSystemBankCode().trim().isEmpty()) {
            return false;
        }
        return !branch.getSystemBankCode().equals(openBranchId.trim());
    }

    /**
     * 为通知选择可追踪的原报文：优先使用本次触发报文，其次使用付款申请报文或业务案例根报文。
     *
     * <p>实现要点：按触发报文、付款申请报文、业务案例根报文的顺序回退，任一命中即返回；
     * 都缺失时返回 null，由调用方决定是否跳过通知，不能伪造原报文标识。
     *
     * @param trigger 本次触发报文，可为空。
     * @param payment 付款记录，提供申请报文和业务案例关联。
     *
     * @return 返回可用的原报文；均不存在时返回 `null`。
     */
    private MessageRecord sourceForPayment(
        MessageRecord trigger,
        PaymentRecord payment
    ) {
        if (trigger != null) {
            return trigger;
        }
        if (payment.getApplicationMessageInstanceId() != null) {
            MessageRecord application = messageMapper.findById(
                payment.getApplicationMessageInstanceId()
            );
            if (application != null) {
                return application;
            }
        }
        if (payment.getBusinessCaseId() == null) {
            return null;
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseById(payment.getBusinessCaseId());
        if (businessCase == null || businessCase.getRootMessageInstanceId() == null) {
            return null;
        }
        return messageMapper.findById(businessCase.getRootMessageInstanceId());
    }

    /**
     * 向通知目标列表追加非空且未重复的渠道。
     *
     * <p>实现要点：先去首尾空白再判重，空渠道直接忽略，保证 NT11 不会给空目标生成报文。
     *
     * @param targets 通知目标列表。
     * @param channel 待追加渠道。
     */
    private void addTarget(List<String> targets, String channel) {
        if (channel == null || channel.trim().isEmpty()) {
            return;
        }
        String normalized = channel.trim();
        if (!targets.contains(normalized)) {
            targets.add(normalized);
        }
    }

    /**
     * 生成通知所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param trigger 触发对象，类型为 `MessageRecord`，作为“generateNotice”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“generateNotice”处理的输入。
     * @param clearing 清算对象，类型为 `ClearingRequestRecord`，作为“generateNotice”处理的输入。
     * @param messageCode CPES 报文编号。
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    private MessageRecord generateNotice(
        MessageRecord trigger,
        PaymentRecord payment,
        ClearingRequestRecord clearing,
        String messageCode,
        String xml
    ) {
        String targetChannel = payment.getReceiverChannelCode() == null
            || payment.getReceiverChannelCode().trim().isEmpty()
            ? properties.getParticipantA().getChannelCode()
            : payment.getReceiverChannelCode();
        String targetParticipant = payment.getReceiverParticipantCode() == null
            || payment.getReceiverParticipantCode().trim().isEmpty()
            ? targetChannel
            : payment.getReceiverParticipantCode();
        return generateNoticeTo(
            trigger,
            payment,
            clearing,
            messageCode,
            xml,
            targetChannel,
            targetParticipant,
            logicalDirectionTo(targetChannel)
        );
    }

    /**
     * 按指定接收渠道登记清算结果通知；targetChannel 为付款方时用于到期自动提示付款的双向通知。
     */
    private MessageRecord generateNoticeTo(
        MessageRecord trigger,
        PaymentRecord payment,
        ClearingRequestRecord clearing,
        String messageCode,
        String xml,
        String targetChannel,
        String targetParticipant,
        String logicalDirection
    ) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            extractMessageId(xml),
            properties.getExchangeChannelCode(),
            targetChannel,
            targetChannel,
            properties.getExchangeChannelCode(),
            "D"
        );
        String correlationId = trigger == null
            ? "MATURITY_PROMPT:" + payment.getBusinessCaseId()
            : trigger.getCorrelationId();
        Long rootMessageId = trigger == null
            ? null
            : (trigger.getRootMessageId() == null
                ? trigger.getId()
                : trigger.getRootMessageId());
        Long parentMessageId = trigger == null ? null : trigger.getId();
        MessageRecord notice = messageRecorder.recordGenerated(
            messageCode,
            xml,
            header,
            correlationId,
            rootMessageId,
            parentMessageId,
            payment.getBusinessCaseId(),
            "EXCHANGE",
            logicalDirection,
            "GENERATED"
        );
        outboxService.enqueueToA(notice, 8);
        messageMapper.attachBusinessReference(
            notice.getId(),
            payment.getPackageNo(),
            payment.getSubrange(),
            payment.getBusinessCaseId()
        );
        paymentMapper.insertClearingNotice(
            clearing.getId(),
            notice.getId(),
            messageCode,
            clearing.getResultCode(),
            clearing.getFailureCode()
        );
        return notice;
    }

    /**
     * 按实际接收渠道确定下行逻辑方向。
     */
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

    /**
     * 推进`tleBill`的清算状态，登记处理结果并按需要结清或恢复票据。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param trigger 触发对象，类型为 `MessageRecord`，作为“settleBill”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“settleBill”处理的输入。
     */
    private void settleBill(MessageRecord trigger, PaymentRecord payment) {
        BillRecord bill = orchestrationService.lockBillByIdOrPackage(
            payment.getBillId(),
            payment.getPackageNo()
        );
        orchestrationService.transitionBill(
            trigger,
            bill,
            businessMapper.findBusinessCaseById(payment.getBusinessCaseId()),
            "已结清",
            "已结束",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "PAYMENT_CLEARING_SUCCEEDED",
            "payment-clearing"
        );
        paymentMapper.markBillSettled(bill.getId());
    }

    /**
     * 处理票据的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础。
     *
     * @param trigger 触发对象，类型为 `MessageRecord`，作为“restoreBill”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“restoreBill”处理的输入。
     */
    private void restoreBill(MessageRecord trigger, PaymentRecord payment) {
        BillRecord bill = orchestrationService.lockBillByIdOrPackage(
            payment.getBillId(),
            payment.getPackageNo()
        );
        boolean matured = !businessDateProvider.currentDate()
            .isBefore(bill.getDueDate());
        String status = matured ? "已到期" : payment.getOriginalBillStatus();
        // 附录6第179行：主动付款在“已到期/追索中”结算失败时须保持“追索中”，不可降为托收在途。
        String flag = "追索中".equals(payment.getOriginalCirculationFlag())
            ? "追索中"
            : (matured ? "托收在途" : payment.getOriginalCirculationFlag());
        orchestrationService.transitionBill(
            trigger,
            bill,
            businessMapper.findBusinessCaseById(payment.getBusinessCaseId()),
            status,
            flag,
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "PAYMENT_CLEARING_FAILED",
            "payment-clearing"
        );
    }

    /**
     * 更新业务案例相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“updateBusinessCase”处理的输入。
     * @param status 需要写入或查询的业务状态。
     * @param step step字符串值，具体格式由对应协议字段约束。
     */
    private void updateBusinessCase(PaymentRecord payment, String status, String step) {
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseById(payment.getBusinessCaseId());
        if (businessCase != null) {
            orchestrationService.updateBusinessCase(businessCase, status, step);
        }
    }

    /**
     * 从输入内容中解析`MessageId`，并完成类型转换与缺失值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String extractMessageId(String xml) {
        int start = xml.indexOf("<MsgId><Id>");
        if (start < 0) {
            throw new IllegalStateException("清算报文缺少 MsgId/Id");
        }
        start += "<MsgId><Id>".length();
        int end = xml.indexOf("</Id>", start);
        return xml.substring(start, end);
    }

    /**
     * `PaymentClearingService` 的内嵌 `PaymentClearingResult` 处理结果，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
     * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 内部辅助方法。
     * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
     */
    @Value
    public static class PaymentClearingResult {
        ClearingRequestRecord clearing;
        MessageRecord notice;
        String resultCode;
        String resultMessage;
    }
}
