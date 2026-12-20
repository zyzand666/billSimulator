package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.PaymentXmlParser;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 提示付款与主动付款业务、审批和清算编排。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `paymentParser`、`paymentMapper`、`simulationMapper`、`businessMapper`、`subjectMapper`、`messageMapper`、`orchestrationService`、`approvalPolicyService`；主要入口包括 `PaymentService`、`supports`、`handle`、`applyPromptResponse`、`findPaymentByBusinessCase`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class PaymentService implements MessageHandler {
    private final PaymentXmlParser paymentParser;
    private final PaymentMapper paymentMapper;
    private final SimulationMapper simulationMapper;
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final ApprovalMapper approvalMapper;
    private final MessageMapper messageMapper;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final PaymentClearingService clearingService;
    private final RecourseService recourseService;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final CommonNotificationService commonNotificationService;
    private final DvpClearingPolicy dvpClearingPolicy;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `PaymentService` 并保存运行期协作者。注入内容包括：协议解析组件，负责把报文安全转换为统一字段模型、付款持久化接口，用于读取或写入相关表、simulation持久化接口，用于读取或写入相关表、业务持久化接口，用于读取或写入相关表、主体持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、清算业务组件，用于完成对应的校验、编排或持久化、追索业务组件，用于完成对应的校验、编排或持久化、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“PaymentService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param paymentParser 协议解析组件，负责把报文安全转换为统一字段模型。
     * @param paymentMapper 付款持久化接口，用于读取或写入相关表。
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param subjectMapper 主体持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param clearingService 清算业务组件，用于完成对应的校验、编排或持久化。
     * @param recourseService 追索业务组件，用于完成对应的校验、编排或持久化。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param commonNotificationService 统一 CIM.018/CIM.019 通知服务。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“PaymentService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public PaymentService(
        PaymentXmlParser paymentParser,
        PaymentMapper paymentMapper,
        SimulationMapper simulationMapper,
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        ApprovalMapper approvalMapper,
        MessageMapper messageMapper,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        PaymentClearingService clearingService,
        RecourseService recourseService,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        CommonNotificationService commonNotificationService,
        DvpClearingPolicy dvpClearingPolicy,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.paymentParser = paymentParser;
        this.paymentMapper = paymentMapper;
        this.simulationMapper = simulationMapper;
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.approvalMapper = approvalMapper;
        this.messageMapper = messageMapper;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.clearingService = clearingService;
        this.recourseService = recourseService;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.commonNotificationService = commonNotificationService;
        this.dvpClearingPolicy = dvpClearingPolicy;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 判断当前处理器是否负责指定的 CPES 报文编号。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    @Override
    public boolean supports(String messageCode) {
        return "NES.011.001".equals(messageCode) || "NES.016.001".equals(messageCode);
    }

    /**
     * 分发提示付款和主动付款；业务失败时生成对应通用确认。成功路径继续编排审批、DVP 清算请求、结算结果和票据结清。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param originalMessageCode 当前处理的原报文编号。
     *
     * @return 返回处理结果说明。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        // 付款失败仍需按实际发送机构返回 CIM001，避免调用方只看到 HTTP 错误。
        String receiver = orchestrationService.applicantChannel(
            source,
            properties.getParticipantA().getChannelCode()
        );
        try {
            if ("NES.011.001".equals(originalMessageCode)) {
                return handlePrompt(source, request);
            }
            if ("NES.016.001".equals(originalMessageCode)) {
                return handleActive(source, request);
            }
            throw new BusinessValidationException(
                "PAYMENT_MESSAGE_UNSUPPORTED",
                "不支持的付款报文：" + originalMessageCode
            );
        } catch (BusinessValidationException exception) {
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                receiver,
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getCode() + ": " + exception.getMessage();
        }
    }

    /**
     * 处理提示付款指令，校验票据、金额和 DVP 清算条件并进入后续确认流程。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回处理结果说明。
     */
    private String handlePrompt(MessageRecord source, ParsedXmlMessage request) {
        PaymentInstruction instruction = paymentParser.parse(request);
        // 锁住票据并先校验完整区间和金额，防止并发付款或部分付款覆盖状态。
        BillRecord bill = orchestrationService.lockBillByPackageAndSubrange(
            instruction.getPackageNo(),
            instruction.getSubrange()
        );
        validatePromptInstruction(instruction, bill);
        // 一张票据只能存在一条在途付款：重复提示付款会改变清算责任和状态基线。
        if (paymentMapper.findActivePaymentByBill(bill.getId()) != null) {
            throw new BusinessValidationException(
                "PAYMENT_ALREADY_IN_PROGRESS",
                "票据已有在途付款业务"
            );
        }

        String acceptorChannel = bill.getAcceptorChannelCode();
        String acceptorIdentifier = bill.getAcceptorParticipantIdentifier();
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            instruction.getApplicantChannelCode()
        );
        PledgeRecord activePledge = resolveActivePledge(bill);
        String receiverChannel = activePledge == null
            ? bill.getCurrentHolderChannelCode()
            : activePledge.getPledgeeChannelCode();
        String receiverIdentifier = activePledge == null
            ? bill.getCurrentHolderParticipantIdentifier()
            : activePledge.getPledgeeParticipantIdentifier();
        boolean sameParticipant = applicantChannel.equals(acceptorChannel);
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            "PROMPT_PAYMENT",
            "PROMPT_PAYMENT:" + bill.getPackageNo() + ":" + request.getMessageId(),
            acceptorChannel
        );
        PaymentRecord payment = buildPayment(
            source,
            instruction,
            bill,
            businessCase,
            "PROMPT",
            receiverChannel,
            receiverIdentifier,
            acceptorChannel,
            acceptorIdentifier
        );
        // 先落付款主记录，再推进票据状态，使后续报文和清算都能引用同一业务对象。
        paymentMapper.insertPayment(payment);

        // 提示付款受理只占用票据，最终权属要等 DVP 清算成功后才改变。
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            bill.getBillStatus(),
            "处理中",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "PROMPT_PAYMENT_APPLIED",
            "exchange-simulator"
        );
        orchestrationService.generateReceiptConfirmation(
            source,
            request,
            acceptorChannel,
            "提示付款申请已受理"
        );
        orchestrationService.generateForwardAndDetail(
            source,
            request,
            bill,
            businessCase,
            acceptorChannel,
            sameParticipant
        );

        ApprovalDecision decision = approvalPolicyService.plan(
            source,
            request,
            "PROMPT_PAYMENT",
            businessCase,
            acceptorChannel,
            sameParticipant
        );
        if (!decision.isImmediate()) {
            // 同机构人工、跨机构虚拟审批未到执行时间时保持待签收，不能提前发起清算。
            orchestrationService.updateBusinessCase(
                businessCase,
                "ACCEPTANCE_PENDING",
                "WAIT_PAYMENT_RESPONSE"
            );
            orchestrationService.markProcessed(
                source,
                "APPLICATION_ACCEPTED",
                "PROMPT_PAYMENT_APPLIED",
                properties.getSuccessCode()
            );
            return sameParticipant
                ? "same participant: prompt payment waiting for manual response"
                : "approval waiting: " + decision.getReason();
        }

        boolean restricted = isFrozenOrStopped(bill)
            || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()));
        boolean signerAccepted = ("AUTO_ACCEPT".equals(decision.getReason())
            || "CLEARING_FAIL".equals(decision.getReason())
            || "CLEARING_QUEUE".equals(decision.getReason()))
            && !restricted;
        ApprovalOrchestrationService.VirtualApprovalResult response =
            orchestrationService.generateVirtualApproval(
                source,
                request,
                businessCase,
                acceptorChannel,
                acceptorIdentifier,
                "PROMPT_PAYMENT_RESPONSE",
                "PROMPT_PAYMENT:" + request.getMessageId(),
                signerAccepted,
                "承兑人同意付款",
                "承兑人拒绝付款"
            );
        paymentMapper.updatePaymentStatus(
            payment.getId(),
            signerAccepted ? "ACCEPTED" : "REJECTED",
            response.getFinalResponse().getId(),
            signerAccepted ? null : properties.getRejectCode(),
            signerAccepted ? null : "承兑人拒绝付款"
        );
        payment.setResponseMessageInstanceId(response.getFinalResponse().getId());
        if (!signerAccepted) {
            // 拒绝付款必须恢复原票据状态，否则票据会永久停在“处理中”。
            LocalDate businessDate = businessDateProvider.currentDate();
            restoreBill(source, payment, bill, false, businessDate);
            boolean earlyPrompt = businessDate.isBefore(bill.getDueDate());
            boolean billRestricted = Integer.valueOf(1).equals(bill.getFrozenFlag())
                || Integer.valueOf(1).equals(bill.getStopPaymentFlag())
                || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()));
            String recourseResult = (!earlyPrompt && !billRestricted)
                ? recourseService.startAutomaticRefusalRecourse(source, bill)
                : null;
            orchestrationService.updateBusinessCase(
                businessCase,
                "REJECTED",
                "PROMPT_PAYMENT_REJECTED"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                "PROMPT_PAYMENT_REJECTED",
                properties.getRejectCode()
            );
            return recourseResult == null
                ? "rejected by acceptor"
                : "rejected by acceptor; recourse=" + recourseResult;
        }

        String outcome = null;
        if ("CLEARING_FAIL".equals(decision.getReason())) {
            outcome = PaymentClearingService.FAILED;
        } else if ("CLEARING_QUEUE".equals(decision.getReason())) {
            outcome = PaymentClearingService.QUEUED;
        }
        String requestedOutcome = request.getExtensions().get("ClearingOutcome");
        // 场景扩展允许联调显式模拟清算失败或排队，但仍复用正式清算状态机。
        if (PaymentClearingService.FAILED.equals(requestedOutcome)
            || PaymentClearingService.QUEUED.equals(requestedOutcome)
            || PaymentClearingService.SUCCEEDED.equals(requestedOutcome)) {
            outcome = requestedOutcome;
        }
        if (outcome == null) {
            outcome = dvpClearingPolicy.consumeOutcomeForPayment();
        }
        PaymentClearingService.PaymentClearingResult clearing = clearingService.start(
            source,
            payment,
            outcome,
            false
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            settlementBusinessStatus(clearing.getResultCode()),
            clearing.getResultCode()
        );
        orchestrationService.markProcessed(
            source,
            "COMPLETED",
            clearing.getResultCode(),
            clearing.getResultCode().endsWith("COMPLETED")
                ? properties.getSuccessCode()
                : properties.getRejectCode()
        );
        return clearing.getResultMessage();
    }

    /**
     * 处理主动付款指令，校验付款账户和票据区间后编排审批与清算。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回处理结果说明。
     */
    private String handleActive(MessageRecord source, ParsedXmlMessage request) {
        PaymentInstruction instruction = paymentParser.parse(request);
        // 若票据存在在途提示付款，先按 sim_business_case -> sim_bill 顺序加锁，避免与 CIM.004/CIM.002/日终拒付死锁。
        BillRecord previewBill = businessMapper.findBillByPackageNo(instruction.getPackageNo());
        if (previewBill != null) {
            PaymentRecord previewExisting = paymentMapper.findActivePaymentByBill(previewBill.getId());
            if (previewExisting != null && previewExisting.getBusinessCaseId() != null) {
                businessMapper.findBusinessCaseByIdForUpdate(previewExisting.getBusinessCaseId());
            }
        }
        BillRecord bill = orchestrationService.lockBillByPackageAndSubrange(
            instruction.getPackageNo(),
            instruction.getSubrange()
        );
        validateActiveInstruction(source, instruction, bill);

        PaymentRecord existing = paymentMapper.findActivePaymentByBill(bill.getId());
        if (existing != null) {
            if ("APPLIED".equals(existing.getPaymentStatus())) {
                paymentMapper.updatePaymentStatus(
                    existing.getId(),
                    "REJECTED",
                    null,
                    "SF00",
                    "承兑人主动付款替代在途提示付款"
                );
                BusinessCaseRecord oldCase = businessMapper.findBusinessCaseById(
                    existing.getBusinessCaseId()
                );
                if (oldCase != null) {
                    orchestrationService.updateBusinessCase(
                        oldCase,
                        "REJECTED",
                        "SUPERSEDED_BY_ACTIVE_PAYMENT"
                    );
                }
                ApprovalTaskRecord oldTask =
                    simulationMapper.findApprovalTaskByBusinessCase(
                        existing.getBusinessCaseId()
                    );
                if (oldTask != null) {
                    simulationMapper.completeApprovalTask(
                        oldTask.getId(),
                        "COMPLETED",
                        "主动付款替代在途提示付款"
                    );
                }
                notifySupersededPromptPayment(bill, existing, oldCase);
            } else {
                throw new BusinessValidationException(
                    "PAYMENT_ALREADY_IN_PROGRESS",
                    "票据已有在途付款业务，不能重复发起主动付款"
                );
            }
        }

        PledgeRecord activePledge = resolveActivePledge(bill);
        String receiverChannel = activePledge == null
            ? bill.getCurrentHolderChannelCode()
            : activePledge.getPledgeeChannelCode();
        String receiverIdentifier = activePledge == null
            ? bill.getCurrentHolderParticipantIdentifier()
            : activePledge.getPledgeeParticipantIdentifier();
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            "ACTIVE_PAYMENT",
            "ACTIVE_PAYMENT:" + bill.getPackageNo() + ":" + request.getMessageId(),
            receiverChannel
        );
        PaymentRecord payment = buildPayment(
            source,
            instruction,
            bill,
            businessCase,
            "ACTIVE",
            receiverChannel,
            receiverIdentifier,
            instruction.getPayerChannelCode(),
            instruction.getPayerIdentifier()
        );
        paymentMapper.insertPayment(payment);
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            bill.getBillStatus(),
            "处理中",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "ACTIVE_PAYMENT_APPLIED",
            "acceptor"
        );
        generateActivePaymentConfirmation(source, request);
        String outcome = null;
        String outcomeParameter = request.getExtensions().get("ClearingOutcome");
        if (PaymentClearingService.FAILED.equals(outcomeParameter)
            || PaymentClearingService.QUEUED.equals(outcomeParameter)
            || PaymentClearingService.SUCCEEDED.equals(outcomeParameter)) {
            outcome = outcomeParameter;
        }
        if (outcome == null) {
            outcome = dvpClearingPolicy.consumeOutcomeForPayment();
        }
        PaymentClearingService.PaymentClearingResult clearing = clearingService.start(
            source,
            payment,
            outcome,
            true
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            settlementBusinessStatus(clearing.getResultCode()),
            clearing.getResultCode()
        );
        orchestrationService.markProcessed(
            source,
            "COMPLETED",
            clearing.getResultCode(),
            clearing.getResultCode().endsWith("COMPLETED")
                ? properties.getSuccessCode()
                : properties.getRejectCode()
        );
        return clearing.getResultMessage();
    }

    /**
     * 承兑人发起主动付款替代在途提示付款时，生成 CIM.018/NT05 拒付结果通知。
     *
     * <p>实现要点：规范要求票交所对在途提示付款做拒付处理，并通知持票人和承兑人；
     * 原报文标识取原提示付款申请报文或其业务案例根报文。没有可追踪原报文时跳过通知，
     * 不阻断主动付款主流程。
     *
     * @param bill 当前票据，作为 NT05 的票据关联和原始业务上下文。
     * @param superseded 被替代的在途提示付款记录，提供收付款渠道和原申请报文。
     * @param oldCase 原提示付款业务案例，用于回退业务案例根报文。
     */
    private void notifySupersededPromptPayment(
        BillRecord bill,
        PaymentRecord superseded,
        BusinessCaseRecord oldCase
    ) {
        MessageRecord source = null;
        if (superseded.getApplicationMessageInstanceId() != null) {
            source = messageMapper.findById(
                superseded.getApplicationMessageInstanceId()
            );
        }
        if (source == null
            && oldCase != null
            && oldCase.getRootMessageInstanceId() != null) {
            source = messageMapper.findById(oldCase.getRootMessageInstanceId());
        }
        if (source == null) {
            return;
        }
        commonNotificationService.notifyBusiness(
            source,
            bill,
            "NT05",
            null,
            "SU01",
            null,
            "CP07",
            null,
            "承兑人发起主动付款，票交所对在途提示付款做拒付处理",
            "active-payment-supersede:" + superseded.getId(),
            superseded.getReceiverChannelCode(),
            superseded.getPayerChannelCode()
        );
    }

    /**
     * 更新提示应答相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“applyPromptResponse”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“applyPromptResponse”处理的输入。
     * @param accepted 业务对手方是否接受当前申请。
     * @param canceled 是否canceled的开关。
     *
     * @return 返回规范化后的字符串结果。
     */
    @Transactional
    public String applyPromptResponse(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        boolean accepted,
        boolean canceled
    ) {
        return applyPromptResponse(
            source,
            request,
            businessCase,
            bill,
            accepted,
            canceled,
            false
        );
    }

    /**
     * 应用提示付款应答；到期自动提示付款需要同时向持票人和付款责任方发送清算结果。
     *
     * <p>实现要点：按付款记录更新应答状态；拒付时恢复票据并生成追索，同意时进入清算状态机。
     *
     * @param source 应答报文或自动发起通知。
     * @param request 原申请报文；自动发起时可为空。
     * @param businessCase 提示付款业务案例，提供付款记录关联。
     * @param bill 当前票据，用于恢复状态或发起清算。
     * @param accepted 是否同意付款。
     * @param canceled 是否撤回；撤回只恢复票据，不发起拒付追索。
     * @param notifyBothParties 是否向收付款双方都发送 CAS.001.002。
     *
     * @return 清算或拒付结果代码。
     */
    @Transactional
    public String applyPromptResponse(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        boolean accepted,
        boolean canceled,
        boolean notifyBothParties
    ) {
        return applyPromptResponse(
            source,
            request,
            businessCase,
            bill,
            accepted,
            canceled,
            notifyBothParties,
            businessDateProvider.currentDate()
        );
    }

    /**
     * 按指定业务日期应用提示付款应答。
     *
     * <p>实现要点：日终自动拒付必须使用日终业务日期判断票据是否已到期，
     * 避免补跑历史业务日期时把票据恢复成错误的已到期/已收票状态；其余流程与默认重载一致。
     *
     * @param source 应答报文或自动发起通知。
     * @param request 原申请报文；自动发起时可为空。
     * @param businessCase 提示付款业务案例，提供付款记录关联。
     * @param bill 当前票据，用于恢复状态或发起清算。
     * @param accepted 是否同意付款。
     * @param canceled 是否撤回；撤回只恢复票据，不发起拒付追索。
     * @param notifyBothParties 是否向收付款双方都发送 CAS.001.002。
     * @param businessDate 业务日期，用于判断票据是否已到期并恢复正确状态。
     *
     * @return 清算或拒付结果代码。
     */
    @Transactional
    public String applyPromptResponse(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        boolean accepted,
        boolean canceled,
        boolean notifyBothParties,
        LocalDate businessDate
    ) {
        return applyPromptResponse(
            source,
            request,
            businessCase,
            bill,
            accepted,
            canceled,
            notifyBothParties,
            businessDate,
            PaymentClearingService.SUCCEEDED
        );
    }

    /**
     * 按指定业务日期与清算结果应用提示付款应答（供延迟 CLEARING_FAIL/CLEARING_QUEUE 任务透传）。
     *
     * @param source 应答报文或自动发起通知。
     * @param request 原申请报文；自动发起时可为空。
     * @param businessCase 提示付款业务案例。
     * @param bill 当前票据。
     * @param accepted 是否同意付款。
     * @param canceled 是否撤回。
     * @param notifyBothParties 是否向收付款双方发送 CAS.001.002。
     * @param businessDate 业务日期。
     * @param clearingOutcome 期望模拟的清算结果（SUCCEEDED/FAILED/QUEUED）。
     * @return 清算或拒付结果代码。
     */
    @Transactional
    public String applyPromptResponse(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        boolean accepted,
        boolean canceled,
        boolean notifyBothParties,
        LocalDate businessDate,
        String clearingOutcome
    ) {
        PaymentRecord payment =
            paymentMapper.findPaymentByBusinessCase(businessCase.getId());
        if (payment == null) {
            throw new BusinessValidationException(
                "PAYMENT_RECORD_NOT_FOUND",
                "提示付款记录不存在"
            );
        }
        paymentMapper.updatePaymentStatus(
            payment.getId(),
            accepted ? "ACCEPTED" : (canceled ? "CANCELED" : "REJECTED"),
            source == null ? null : source.getId(),
            accepted ? null : (canceled ? "CANCELED" : properties.getRejectCode()),
            accepted ? null : (canceled ? "申请人撤回" : "承兑人拒绝付款")
        );
        payment.setResponseMessageInstanceId(source == null ? null : source.getId());
        if (!accepted) {
            restoreBill(source, payment, bill, canceled, businessDate);
            if (source == null) {
                return canceled ? "PROMPT_PAYMENT_CANCELED" : "PROMPT_PAYMENT_REJECTED";
            }
            if (canceled) {
                return "PROMPT_PAYMENT_CANCELED";
            }
            boolean earlyPrompt = businessDate.isBefore(bill.getDueDate());
            boolean billRestricted = Integer.valueOf(1).equals(bill.getFrozenFlag())
                || Integer.valueOf(1).equals(bill.getStopPaymentFlag())
                || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()));
            if (earlyPrompt || billRestricted) {
                return "PROMPT_PAYMENT_REJECTED";
            }
            String recourseResult =
                recourseService.startAutomaticRefusalRecourse(source, bill);
            return "PROMPT_PAYMENT_REJECTED; recourse=" + recourseResult;
        }
        String effectiveOutcome = clearingOutcome == null
            ? PaymentClearingService.SUCCEEDED
            : clearingOutcome;
        PaymentClearingService.PaymentClearingResult result = clearingService.start(
            source,
            payment,
            effectiveOutcome,
            false,
            notifyBothParties
        );
        return result.getResultCode();
    }

    /**
     * 为到期自动提示付款创建付款主记录；该业务没有 NES.011.001 申请报文，
     * 因此申请报文实例外键保持为空，由自动发起链路生成的 CIM.018 作为后续追踪根。
     *
     * @param bill 已到期票据。
     * @param businessCase 自动发起业务案例。
     *
     * @return 已持久化的付款记录。
     */
    /**
     * 按业务案例主键查询关联提示付款对应的票据主键，供 CIM.004/CIM.002 精准锁子票。
     *
     * @param businessCaseId 业务案例主键。
     * @return 票据主键；不存在时返回 null。
     */
    Long findBillIdByBusinessCase(Long businessCaseId) {
        PaymentRecord payment = paymentMapper.findPaymentByBusinessCase(businessCaseId);
        return payment == null ? null : payment.getBillId();
    }

    @Transactional
    public PaymentRecord createMaturityPromptPayment(
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        PledgeRecord activePledge = resolveActivePledge(bill);
        String receiverChannel = activePledge == null
            ? bill.getCurrentHolderChannelCode()
            : activePledge.getPledgeeChannelCode();
        String receiverIdentifier = activePledge == null
            ? bill.getCurrentHolderParticipantIdentifier()
            : activePledge.getPledgeeParticipantIdentifier();
        EnterpriseCustomerRecord receiverEnterprise = subjectMapper.findEnterpriseByIdentifier(
            receiverChannel,
            receiverIdentifier
        );
        EnterpriseSettlementAccountRecord account = firstActiveAccount(receiverEnterprise);
        PaymentInstruction instruction = new PaymentInstruction();
        instruction.setAccountName(account == null ? null : account.getAccountName());
        instruction.setAccountNo(account == null ? null : account.getAccountNo());
        instruction.setOpenBranchId(account == null ? null : account.getOpenBankId());
        PaymentRecord payment = buildPayment(
            null,
            instruction,
            bill,
            businessCase,
            "PROMPT",
            receiverChannel,
            receiverIdentifier,
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantIdentifier()
        );
        paymentMapper.insertPayment(payment);
        return payment;
    }

    /**
     * 按票据主键精准匹配活跃质押记录（兼容拆包多质押），供提示付款与主动付款收款方解析复用。
     *
     * @param bill 当前票据。
     * @return 匹配的活跃质押记录；不存在时返回 null。
     */
    PledgeRecord resolveActivePledge(BillRecord bill) {
        if (bill == null) {
            return null;
        }
        java.util.List<PledgeRecord> active =
            approvalMapper.findActivePledgesForUpdate(bill.getPackageNo());
        if (active == null || active.isEmpty()) {
            return null;
        }
        for (PledgeRecord candidate : active) {
            if (bill.getId() != null && bill.getId().equals(candidate.getBillId())) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * 应用到期自动提示付款的应答结果；无需应答的银票/财票直接按同意处理。
     *
     * @param source 应答报文或自动发起通知；无需应答票据可为空。
     * @param businessCase 自动发起业务案例。
     * @param bill 票据。
     * @param accepted 是否同意付款。
     *
     * @return 清算或拒付结果代码。
     */
    @Transactional
    public String applyMaturityPromptResponse(
        MessageRecord source,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        boolean accepted
    ) {
        return applyPromptResponse(
            source,
            null,
            businessCase,
            bill,
            accepted,
            false,
            true
        );
    }

    /**
     * 校验`PromptInstruction`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param instruction instruction对象，类型为 `PaymentInstruction`，作为“validatePromptInstruction”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validatePromptInstruction”处理的输入。
     */
    private void validatePromptInstruction(
        PaymentInstruction instruction,
        BillRecord bill
    ) {
        validateCommonSettlement(instruction, bill);
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "提示付款票据不存在");
        }
        if (!"ME02".equals(bill.getMediaCode())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
        if (!"BC13".equals(instruction.getBusinessCategory())) {
            throw new BusinessValidationException(
                "PAYMENT_CATEGORY_INVALID",
                "业务种类必须为 BC13 提示付款"
            );
        }
        PledgeRecord activePledge = resolveActivePledge(bill);
        if (activePledge != null) {
            if (businessDateProvider.currentDate().isBefore(bill.getDueDate())) {
                throw new BusinessValidationException(
                    "PLEDGED_PAYMENT_BEFORE_DUE",
                    "质押票据到期前不能发起提示付款"
                );
            }
            if (!activePledge.getPledgeeChannelCode().equals(
                instruction.getApplicantChannelCode()
            ) || !activePledge.getPledgeeParticipantIdentifier().equals(
                instruction.getApplicantIdentifier()
            )) {
                throw new BusinessValidationException(
                    "PLEDGED_PAYMENT_APPLICANT_INVALID",
                    "质押票据到期后必须以质权人名义发起提示付款"
                );
            }
        } else if (instruction.getApplicantChannelCode() == null
            || !instruction.getApplicantChannelCode()
                .equals(bill.getCurrentHolderChannelCode())
            || !instruction.getApplicantIdentifier()
                .equals(bill.getCurrentHolderParticipantIdentifier())) {
            throw new BusinessValidationException(
                "PAYMENT_APPLICANT_NOT_HOLDER",
                "提示付款申请人必须为当前持票人"
            );
        }
        validateApplicantSettlementAccount(
            instruction,
            instruction.getApplicantChannelCode(),
            instruction.getApplicantIdentifier(),
            "提示付款申请人"
        );
        // 冻结/止付票据允许发起提示付款，但只能由承兑人应答拒绝；具体拒绝在
        // CIM.004 应答和虚拟应答分支处理，发起环节不能阻断。

        LocalDate today = businessDateProvider.currentDate();
        boolean early = today.isBefore(bill.getDueDate());
        if (early) {
            if (!"已收票".equals(bill.getBillStatus())
                || !("可流通".equals(bill.getCirculationFlag())
                    || "不可转让".equals(bill.getCirculationFlag()))) {
                throw new BusinessValidationException(
                    "PROMPT_PAYMENT_STATE_INVALID",
                    "提前提示付款要求已收票且未质押票据"
                );
            }
        } else if (!"已到期".equals(bill.getBillStatus())
            && !"已收票".equals(bill.getBillStatus())
            && !"已拒付".equals(bill.getBillStatus())) {
            throw new BusinessValidationException(
                "PROMPT_PAYMENT_STATE_INVALID",
                "到期或期后提示付款要求票据已到期"
            );
        }
    }

    /**
     * 校验`ActiveInstruction`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param instruction instruction对象，类型为 `PaymentInstruction`，作为“validateActiveInstruction”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateActiveInstruction”处理的输入。
     */
    private void validateActiveInstruction(
        MessageRecord source,
        PaymentInstruction instruction,
        BillRecord bill
    ) {
        validateCommonSettlement(instruction, bill);
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "主动付款票据不存在");
        }
        if (businessDateProvider.currentDate().isBefore(bill.getDueDate())) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_NOT_DUE",
                "主动付款只能对到期后未结清票据发起"
            );
        }
        if (!"已到期".equals(bill.getBillStatus())
            && !"已拒付".equals(bill.getBillStatus())
            && !"已收票".equals(bill.getBillStatus())) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_STATE_INVALID",
                "票据状态不允许主动付款：" + bill.getBillStatus()
            );
        }
        if ("已结清".equals(bill.getBillStatus()) || isFrozenOrStopped(bill)) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_STATE_INVALID",
                "已结清、冻结或止付票据不能主动付款"
            );
        }
        if (Integer.valueOf(1).equals(bill.getOverdueFlag())) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_OVERDUE",
                "已逾期票据不能发起主动付款"
            );
        }
        if (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus())) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_RISK_BILL",
                "风险票据不能发起主动付款"
            );
        }
        if ("待赎回".equals(bill.getBillStatus())
            || "待赎回".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_REPO_NOT_REDEEMED",
                "再贴现质押式回购未赎回票据不能发起主动付款"
            );
        }
        PaymentRecord latestPayment = paymentMapper.findLatestPaymentByBill(bill.getId());
        boolean hasPromptPayment = latestPayment != null
            && ("PROMPT".equals(latestPayment.getPaymentType())
                || "ACTIVE".equals(latestPayment.getPaymentType()));
        if (!hasPromptPayment) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_WITHOUT_PROMPT",
                "主动付款前必须已发起过到期提示付款申请"
            );
        }
        boolean activePromptPayment = "PROMPT".equals(latestPayment.getPaymentType())
            && ("APPLIED".equals(latestPayment.getPaymentStatus())
                || "ACCEPTED".equals(latestPayment.getPaymentStatus())
                || "CLEARING_QUEUED".equals(latestPayment.getPaymentStatus()));
        if ("处理中".equals(bill.getCirculationFlag()) && !activePromptPayment) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_OTHER_IN_FLIGHT",
                "票据存在其他在途业务，不能发起主动付款"
            );
        }
        if (!instruction.getPayerChannelCode().equals(bill.getAcceptorChannelCode())
            || !instruction.getPayerIdentifier()
                .equals(bill.getAcceptorParticipantIdentifier())) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_PAYER_INVALID",
                "主动付款人必须为票据承兑人"
            );
        }
        validateApplicantSettlementAccount(
            instruction,
            instruction.getPayerChannelCode(),
            instruction.getPayerIdentifier(),
            "主动付款人"
        );
        PledgeRecord activePledge = resolveActivePledge(bill);
        String expectedReceiverChannel = activePledge == null
            ? bill.getCurrentHolderChannelCode()
            : activePledge.getPledgeeChannelCode();
        String expectedReceiverIdentifier = activePledge == null
            ? bill.getCurrentHolderParticipantIdentifier()
            : activePledge.getPledgeeParticipantIdentifier();
        if (!instruction.getReceiverChannelCode().equals(expectedReceiverChannel)
            || !instruction.getReceiverIdentifier().equals(expectedReceiverIdentifier)) {
            throw new BusinessValidationException(
                "ACTIVE_PAYMENT_RECEIVER_INVALID",
                activePledge == null
                    ? "主动付款收款人必须为当前持票人"
                    : "质押票据主动付款收款人必须为当前质权人"
            );
        }
    }

    /**
     * 校验付款只能采用 DVP 全额清算、使用当前业务日期和完整票据包，并核对整包子区间金额、标准金额与票据主档一致。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param instruction instruction对象，类型为 `PaymentInstruction`，作为“validateCommonSettlement”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateCommonSettlement”处理的输入。
     */
    private void validateCommonSettlement(
        PaymentInstruction instruction,
        BillRecord bill
    ) {
        if (bill == null) {
            return;
        }
        if (!"ME02".equals(bill.getMediaCode())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
        if (!"ST01".equals(instruction.getSettlementMode())
            || !"CT01".equals(instruction.getClearingType())) {
            throw new BusinessValidationException(
                "PAYMENT_SETTLEMENT_MODE_INVALID",
                "提示付款和主动付款必须为 DVP/ST01 全额清算/CT01"
            );
        }
        LocalDate today = businessDateProvider.currentDate();
        if (!today.equals(instruction.getBusinessDate())
            || !today.equals(instruction.getSettlementDate())) {
            throw new BusinessValidationException(
                "PAYMENT_DATE_INVALID",
                "申请日期和结算日期必须为当前工作日期"
            );
        }
        // 当前系统只模拟全额整包提示付款，不按子票区间部分付款。
        if (instruction.getPackageAmount() == null
            || bill.getFaceAmount() == null
            || instruction.getPackageAmount().compareTo(bill.getFaceAmount()) != 0
            || instruction.getSettlementAmount() == null
            || instruction.getSettlementAmount().compareTo(bill.getFaceAmount()) != 0) {
            throw new BusinessValidationException(
                "PAYMENT_AMOUNT_INVALID",
                "票据金额和结算金额必须等于持票整包金额"
            );
        }
        if (!fullRange(bill).equals(instruction.getSubrange())) {
            throw new BusinessValidationException(
                "PAYMENT_SUBRANGE_INVALID",
                "付款业务必须提交完整子票区间"
            );
        }
        if (bill.getStandardAmount() != null
            && (instruction.getStandardAmount() == null
                || instruction.getStandardAmount()
                    .compareTo(bill.getStandardAmount()) != 0)) {
            throw new BusinessValidationException(
                "PAYMENT_STANDARD_AMOUNT_INVALID",
                "标准金额与票据主档不一致"
            );
        }
    }

    /**
     * 生成付款所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param instruction instruction对象，类型为 `PaymentInstruction`，作为“buildPayment”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“buildPayment”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“buildPayment”处理的输入。
     * @param paymentType 付款类型代码。
     * @param receiverChannel 接收报文的参与机构渠道代码。
     * @param receiverIdentifier receiver相关主体识别代码。
     * @param payerChannel payer渠道字符串值，具体格式由对应协议字段约束。
     * @param payerIdentifier payer相关主体识别代码。
     *
     * @return 返回读取、创建或更新后的 `PaymentRecord` 记录。
     */
    private PaymentRecord buildPayment(
        MessageRecord source,
        PaymentInstruction instruction,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        String paymentType,
        String receiverChannel,
        String receiverIdentifier,
        String payerChannel,
        String payerIdentifier
    ) {
        PaymentRecord payment = new PaymentRecord();
        payment.setBusinessCaseId(businessCase.getId());
        payment.setApplicationMessageInstanceId(source == null ? null : source.getId());
        payment.setPaymentType(paymentType);
        payment.setBillId(bill.getId());
        payment.setPackageNo(bill.getPackageNo());
        payment.setSubrange(fullRange(bill));
        payment.setPaymentAmount(bill.getFaceAmount());
        payment.setStandardAmount(bill.getStandardAmount());
        payment.setSettlementMode("ST01");
        payment.setClearingType("CT01");
        payment.setSettlementDate(businessDateProvider.currentDate());
        payment.setOriginalBillStatus(bill.getBillStatus());
        payment.setOriginalCirculationFlag(bill.getCirculationFlag());
        payment.setPaymentStatus("APPLIED");
        fillEnterpriseSide(
            payment,
            true,
            payerChannel,
            payerIdentifier
        );
        fillEnterpriseSide(payment, false, receiverChannel, receiverIdentifier);
        if ("PROMPT".equals(paymentType)) {
            if (instruction.getAccountName() != null) {
                payment.setReceiverAccountName(instruction.getAccountName());
            }
            if (instruction.getAccountNo() != null) {
                payment.setReceiverAccountNo(instruction.getAccountNo());
            }
            if (instruction.getOpenBranchId() != null
                && !instruction.getOpenBranchId().trim().isEmpty()) {
                payment.setReceiverOpenBranchId(instruction.getOpenBranchId());
            }
        } else if ("ACTIVE".equals(paymentType)) {
            if (instruction.getAccountName() != null) {
                payment.setPayerAccountName(instruction.getAccountName());
            }
            if (instruction.getAccountNo() != null) {
                payment.setPayerAccountNo(instruction.getAccountNo());
            }
            if (instruction.getOpenBranchId() != null
                && !instruction.getOpenBranchId().trim().isEmpty()) {
                payment.setPayerOpenBranchId(instruction.getOpenBranchId());
            }
        }
        return payment;
    }

    /**
     * 校验企业付款/收款账户必须属于报文申请人本人。
     *
     * <p>金融机构发起时规范不要求填写资金账户，因此仅在主体能解析为企业时校验；
     * 企业必须填写账户，且账号、户名、开户行与报备的结算账户一致。
     *
     * @param instruction 付款指令。
     * @param channelCode 主体渠道。
     * @param identifier 主体识别代码。
     * @param role 角色名称。
     */
    private void validateApplicantSettlementAccount(
        PaymentInstruction instruction,
        String channelCode,
        String identifier,
        String role
    ) {
        EnterpriseCustomerRecord enterprise =
            subjectMapper.findEnterpriseByIdentifier(channelCode, identifier);
        if (enterprise == null) {
            return;
        }
        if (instruction.getAccountNo() == null
            || instruction.getAccountNo().trim().isEmpty()) {
            throw new BusinessValidationException(
                "PAYMENT_ACCOUNT_REQUIRED",
                role + "为企业时必须填写资金账户信息"
            );
        }
        EnterpriseSettlementAccountRecord account = subjectMapper.findSettlementAccount(
            instruction.getAccountNo(),
            instruction.getOpenBranchId()
        );
        if (account == null) {
            for (EnterpriseSettlementAccountRecord candidate
                : subjectMapper.findSettlementAccounts()) {
                if (enterprise.getId().equals(candidate.getEnterpriseId())
                    && instruction.getAccountNo().equals(candidate.getAccountNo())) {
                    account = candidate;
                    break;
                }
            }
        }
        if (account == null
            || !enterprise.getId().equals(account.getEnterpriseId())
            || !"ACTIVE".equals(account.getAccountStatus())) {
            throw new BusinessValidationException(
                "PAYMENT_ACCOUNT_MISMATCH",
                role + "资金账户不是本企业有效结算账户"
            );
        }
        if (instruction.getAccountName() != null
            && !instruction.getAccountName().equals(account.getAccountName())) {
            throw new BusinessValidationException(
                "PAYMENT_ACCOUNT_NAME_MISMATCH",
                role + "资金账户户名与报备信息不一致"
            );
        }
    }

    /**
     * 按企业主体识别代码补齐参与方名称、账户和渠道信息。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“fillEnterpriseSide”处理的输入。
     * @param payer 是否payer的开关。
     * @param channelCode CPES 参与机构渠道代码。
     * @param identifier 企业或参与主体的唯一识别代码。
     */
    private void fillEnterpriseSide(
        PaymentRecord payment,
        boolean payer,
        String channelCode,
        String identifier
    ) {
        EnterpriseCustomerRecord enterprise =
            subjectMapper.findEnterpriseByIdentifier(channelCode, identifier);
        BranchParticipantRecord institution = enterprise == null
            ? subjectMapper.findBranch(channelCode, identifier)
            : null;
        EnterpriseSettlementAccountRecord account = firstActiveAccount(enterprise);
        if (payer) {
            payment.setPayerChannelCode(channelCode);
            payment.setPayerParticipantCode(participantCode(channelCode));
            payment.setPayerSubjectIdentifier(identifier);
            payment.setPayerSocCode(
                enterprise != null
                    ? enterprise.getSocCode()
                    : institution == null ? null : institution.getSocCode()
            );
            payment.setPayerAccountName(
                account != null
                    ? account.getAccountName()
                    : institution == null ? null : institution.getFullNameZh()
            );
            payment.setPayerAccountNo(
                account != null
                    ? account.getAccountNo()
                    : institution == null ? null : institution.getParticipantCode()
            );
            payment.setPayerOpenBranchId(
                account != null
                    ? account.getOpenBankId()
                    : institution == null ? null : institution.getSystemBankCode()
            );
        } else {
            payment.setReceiverChannelCode(channelCode);
            payment.setReceiverParticipantCode(participantCode(channelCode));
            payment.setReceiverSubjectIdentifier(identifier);
            payment.setReceiverSocCode(
                enterprise != null
                    ? enterprise.getSocCode()
                    : institution == null ? null : institution.getSocCode()
            );
            payment.setReceiverAccountName(
                account != null
                    ? account.getAccountName()
                    : institution == null ? null : institution.getFullNameZh()
            );
            payment.setReceiverAccountNo(
                account != null
                    ? account.getAccountNo()
                    : institution == null ? null : institution.getParticipantCode()
            );
            payment.setReceiverOpenBranchId(
                account != null
                    ? account.getOpenBankId()
                    : institution == null ? null : institution.getSystemBankCode()
            );
        }
    }

    /**
     * 确定主动账户的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“firstActiveAccount”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `EnterpriseSettlementAccountRecord` 记录。
     */
    private EnterpriseSettlementAccountRecord firstActiveAccount(
        EnterpriseCustomerRecord enterprise
    ) {
        if (enterprise == null) {
            return null;
        }
        for (EnterpriseSettlementAccountRecord account : subjectMapper.findSettlementAccounts()) {
            if (enterprise.getId().equals(account.getEnterpriseId())
                && "ACTIVE".equals(account.getAccountStatus())) {
                return account;
            }
        }
        return null;
    }

    /**
     * 处理票据的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“restoreBill”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“restoreBill”处理的输入。
     * @param canceled 是否canceled的开关。
     */
    /**
     * 按原付款记录恢复票据状态和流通标志。
     *
     * <p>实现要点：以业务日期判断票据是否已到期；已到期票据恢复为「已到期/托收在途」，
     * 未到期票据恢复申请前的状态和流通标志。日终自动拒付必须传入日终业务日期。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param payment 付款记录，提供申请前状态和流通标志。
     * @param bill 待恢复的原票据，提供当前权属和版本信息。
     * @param canceled 是否申请人撤回；true 时状态事件为撤回，false 为拒付。
     * @param businessDate 用于判断票据是否已到期的业务日期，日终自动拒付传日终日期。
     */
    private void restoreBill(
        MessageRecord source,
        PaymentRecord payment,
        BillRecord bill,
        boolean canceled,
        LocalDate businessDate
    ) {
        boolean matured = !businessDate.isBefore(bill.getDueDate());
        String status = matured ? "已到期" : payment.getOriginalBillStatus();
        // 附录6第60行：提示付款申请撤回恢复原流通标志；仅拒付且已到期时置为托收在途。
        String flag = canceled
            ? payment.getOriginalCirculationFlag()
            : (matured ? "托收在途" : payment.getOriginalCirculationFlag());
        orchestrationService.transitionBill(
            source,
            bill,
            businessMapper.findBusinessCaseById(payment.getBusinessCaseId()),
            status,
            flag,
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            canceled ? "PROMPT_PAYMENT_CANCELED" : "PROMPT_PAYMENT_REJECTED",
            "payment-response"
        );
    }

    /**
     * 生成主动付款确认所需的业务对象、XML 片段或执行结果，并保存报文实例。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void generateActivePaymentConfirmation(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            "主动付款申请已受理",
            null
        );
        String payerChannel = orchestrationService.applicantChannel(
            source,
            properties.getParticipantB().getChannelCode()
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            payerChannel,
            payerChannel,
            properties.getExchangeChannelCode(),
            "D"
        );
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            properties.isParticipantAChannel(payerChannel) ? "EX_TO_A"
                : (properties.isExternalCallbackChannel(payerChannel)
                    ? "EX_TO_EXT" : "EX_TO_B"),
            properties.isExternalCallbackChannel(payerChannel) ? "GENERATED" : "COMPLETED"
        );
        outboxService.enqueueToA(confirmation, 1);
    }

    /**
     * 把清算结果映射为业务案例和付款记录可识别的状态码。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String settlementBusinessStatus(String resultCode) {
        if ("CLEARING_QUEUED".equals(resultCode)) {
            return "CLEARING_QUEUED";
        }
        if ("PAYMENT_REJECTED".equals(resultCode)) {
            return "REJECTED";
        }
        return "COMPLETED";
    }

    /**
     * 按票据金额包含的一分钱单位数生成从 1 开始、包含终点的完整子票区间。
     *
     * <p>实现要点：按 0.01 元单位精确解析或组装包含端点的子票区间，不进行舍入。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“fullRange”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String fullRange(BillRecord bill) {
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return "0";
        }
        return String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }

    /**
     * 判断`isFrozenOrStopped`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“isFrozenOrStopped”处理的输入。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean isFrozenOrStopped(BillRecord bill) {
        return Integer.valueOf(1).equals(bill.getFrozenFlag())
            || Integer.valueOf(1).equals(bill.getStopPaymentFlag());
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回参与者代码。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantCode(String channelCode) {
        return orchestrationService.participantCode(channelCode);
    }

    /**
     * 读取付款业务案例，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `PaymentRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    public PaymentRecord findPaymentByBusinessCase(Long businessCaseId) {
        return paymentMapper.findPaymentByBusinessCase(businessCaseId);
    }
}
