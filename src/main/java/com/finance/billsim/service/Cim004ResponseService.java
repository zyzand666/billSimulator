package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.config.TradeBackgroundPolicy;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.CancellationRecord;
import com.finance.billsim.domain.CollectionRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.DiscountRedemptionRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.PledgeReleaseRecord;
import com.finance.billsim.domain.RecourseSettlementRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.CancellationMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 人工或参与方业务应答处理并按业务类型推进结果。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`approvalMapper`、`discountMapper`、`recourseMapper`、`messageMapper`、`simulationMapper`、`messageRecorder`、`messageIdService`；主要入口包括 `Cim004ResponseService`、`supports`、`handle`、`signerChannel`、`cancelPendingBusiness`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class Cim004ResponseService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final ApprovalMapper approvalMapper;
    private final CancellationMapper cancellationMapper;
    private final BillSplitService billSplitService;
    private final DiscountMapper discountMapper;
    private final RecourseMapper recourseMapper;
    private final MessageMapper messageMapper;
    private final SimulationMapper simulationMapper;
    private final TradeInfoMapper tradeInfoMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final ApprovalOrchestrationService orchestrationService;
    private final PaymentService paymentService;
    private final DiscountSettlementService discountSettlementService;
    private final RecourseService recourseService;
    private final TradeSupportService tradeSupportService;
    private final GuaranteeAcceptanceNotifier guaranteeAcceptanceNotifier;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final TradeBackgroundPolicy tradeBackgroundPolicy;
    private final DvpClearingPolicy dvpClearingPolicy;
    private final Clock clock;

    /**
     * 构造 `Cim004ResponseService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、审批持久化接口，用于读取或写入相关表、贴现持久化接口，用于读取或写入相关表、追索持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、simulation持久化接口，用于读取或写入相关表、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、付款业务组件，用于完成对应的校验、编排或持久化、贴现结算业务组件，用于完成对应的校验、编排或持久化、追索业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“Cim004ResponseService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param approvalMapper 审批持久化接口，用于读取或写入相关表。
     * @param cancellationMapper 撤销记录持久化接口，用于回写不得转让撤销结果。
     * @param billSplitService 票据拆包服务，用于背书拒绝时合并拆出的业务包。
     * @param discountMapper 贴现持久化接口，用于读取或写入相关表。
     * @param recourseMapper 追索持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param tradeInfoMapper 贸易信息持久化接口，用于供应链提示收票应答前的贸易信息门禁。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param paymentService 付款业务组件，用于完成对应的校验、编排或持久化。
     * @param discountSettlementService 贴现结算业务组件，用于完成对应的校验、编排或持久化。
     * @param recourseService 追索业务组件，用于完成对应的校验、编排或持久化。
     * @param tradeSupportService 交易公开报文协作者，同时用于解析动态报备参与者渠道。
     * @param guaranteeAcceptanceNotifier 承兑保证成功后的出票人通知组件。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“Cim004ResponseService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public Cim004ResponseService(
        BusinessMapper businessMapper,
        ApprovalMapper approvalMapper,
        CancellationMapper cancellationMapper,
        BillSplitService billSplitService,
        DiscountMapper discountMapper,
        RecourseMapper recourseMapper,
        MessageMapper messageMapper,
        SimulationMapper simulationMapper,
        TradeInfoMapper tradeInfoMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        ApprovalOrchestrationService orchestrationService,
        PaymentService paymentService,
        DiscountSettlementService discountSettlementService,
        RecourseService recourseService,
        TradeSupportService tradeSupportService,
        GuaranteeAcceptanceNotifier guaranteeAcceptanceNotifier,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        TradeBackgroundPolicy tradeBackgroundPolicy,
        DvpClearingPolicy dvpClearingPolicy,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.approvalMapper = approvalMapper;
        this.cancellationMapper = cancellationMapper;
        this.billSplitService = billSplitService;
        this.discountMapper = discountMapper;
        this.recourseMapper = recourseMapper;
        this.messageMapper = messageMapper;
        this.simulationMapper = simulationMapper;
        this.tradeInfoMapper = tradeInfoMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.orchestrationService = orchestrationService;
        this.paymentService = paymentService;
        this.discountSettlementService = discountSettlementService;
        this.recourseService = recourseService;
        this.tradeSupportService = tradeSupportService;
        this.guaranteeAcceptanceNotifier = guaranteeAcceptanceNotifier;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.tradeBackgroundPolicy = tradeBackgroundPolicy;
        this.dvpClearingPolicy = dvpClearingPolicy;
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
        return "CIM.004.002".equals(messageCode);
    }

    /**
     * 处理参与方 CIM004 应答。方法定位原申请和业务案例，验证签收机构，应用业务结果、完成审批待办，并生成确认及最终应答。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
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
        // 原始 NES 申请决定待签收业务类型、票据和预期签收机构。
        MessageRecord application = messageMapper.findByMessageId(request.getOriginalMessageId());
        if (application == null || application.getBusinessCaseId() == null) {
            return rejectWithConfirmation(
                source,
                request,
                "原业务申请不存在或尚未建立业务案例"
            );
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(application.getBusinessCaseId());
        // 只有仍处于待签收或等待外部报备渠道应答的案例才接受 CIM004。
        boolean waitingForResponse = businessCase != null
            && ("ACCEPTANCE_PENDING".equals(businessCase.getBusinessStatus())
                || "WAIT_EXTERNAL_RESPONSE".equals(businessCase.getBusinessStatus()));
        if (!waitingForResponse) {
            return rejectWithConfirmation(source, request, "业务不处于待签收状态");
        }
        Long rootMessageId = application.getRootMessageId() == null
            ? application.getId()
            : application.getRootMessageId();
        // CIM004 必须并入原申请对话，后续查询才能从根报文还原完整审批链。
        messageMapper.associateConversation(
            source.getId(),
            application.getCorrelationId(),
            rootMessageId,
            businessCase.getId()
        );
        source.setCorrelationId(application.getCorrelationId());
        source.setRootMessageId(rootMessageId);
        source.setBusinessCaseId(businessCase.getId());

        String signerChannel = request.getSignerChannelCode();
        String signUpMark = request.getSignUpMark();
        if (!"SU00".equals(signUpMark)
            && !"SU01".equals(signUpMark)
            && !"SU02".equals(signUpMark)) {
            return rejectWithConfirmation(
                source,
                request,
                "应答标识必须为 SU00 同意、SU01 拒绝或 SU02 清分失败"
            );
        }
        boolean clearingFailed = "SU02".equals(signUpMark);
        boolean accepted = "SU00".equals(signUpMark);
        // 清分失败时规范允许 SgnPsnInf 为空，此时以传输头发送渠道识别实际应答方。
        String responderChannel = signerChannel == null || signerChannel.trim().isEmpty()
            ? source.getSenderChannelCode()
            : signerChannel;
        String expectedChannel = expectedSignerChannel(businessCase, application);
        // 签收机构由同机构标志决定，任何第三方渠道都不能代替待办机构提交结果。
        if (responderChannel == null
            || expectedChannel == null
            || !expectedChannel.equals(responderChannel)) {
            return rejectWithConfirmation(source, request, "签收机构与待办任务不匹配");
        }
        String signerIdentifier = request.getSignerParticipantIdentifier();
        String expectedIdentifier = businessCase.getSameParticipantFlag() != null
            && businessCase.getSameParticipantFlag() == 1
            ? businessCase.getInitiatorParticipantCode()
            : businessCase.getCounterpartyParticipantCode();
        if (signerIdentifier != null
            && signerIdentifier.matches("[0-9]{9}")
            && expectedIdentifier != null
            && !expectedIdentifier.equals(signerIdentifier)) {
            String resolvedSignerChannel = tradeSupportService.channelForParticipant(signerIdentifier);
            boolean sameDynamicChannel = resolvedSignerChannel != null
                && resolvedSignerChannel.equals(expectedChannel);
            if (!sameDynamicChannel) {
                return rejectWithConfirmation(source, request, "签收主体与待办任务不匹配");
            }
        }

        // 精准锁定待签收业务关联的目标票据（支持拆包子票），避免误锁父包。
        BillRecord bill = lockTargetBill(businessCase, application.getBusinessPackageNo());
        if (bill == null) {
            return rejectWithConfirmation(source, request, "待签收业务关联票据不存在");
        }
        // 规范要求供应链平台票据在提示收票应答前完成出票贸易信息登记；校验放在
        // 应答环节而不是申请环节，避免提前拒绝仍可正常受理的提示收票申请。
        if (accepted
            && tradeBackgroundPolicy.isStrict()
            && "COLLECTION".equals(businessCase.getBusinessType())
            && "CS03".equals(bill.getBillSource())
            && tradeInfoMapper.countActiveByPackageAndBehavior(
                bill.getPackageNo(),
                "BB01"
            ) == 0) {
            return rejectWithConfirmation(
                source,
                request,
                "供应链平台票据提示收票应答前必须完成出票贸易信息登记"
            );
        }
        if (clearingFailed) {
            return handleClearingFailure(
                source,
                request,
                application,
                businessCase,
                bill,
                responderChannel,
                signUpMark,
                request.getSignUpCode()
            );
        }
        if (accepted && isAcceptanceForbidden(bill, businessCase)) {
            return rejectWithConfirmation(
                source,
                request,
                "冻结、止付或风险票据的提示付款只能应答拒绝"
            );
        }
        String resultCode = applyBusinessOutcome(
            source,
            request,
            application,
            bill,
            businessCase,
            accepted,
            false
        );
        String status = accepted ? "COMPLETED" : "REJECTED";
        String businessStatus = accepted ? "COMPLETED" : "REJECTED";
        if ("PROMPT_PAYMENT".equals(businessCase.getBusinessType())) {
            if ("CLEARING_QUEUED".equals(resultCode)) {
                businessStatus = "CLEARING_QUEUED";
            } else if ("PAYMENT_REJECTED".equals(resultCode)) {
                businessStatus = "REJECTED";
            }
        }
        orchestrationService.updateBusinessCase(
            businessCase,
            businessStatus,
            resultCode
        );
        messageMapper.markProcessed(
            application.getId(),
            status,
            resultCode,
            accepted && !"PAYMENT_REJECTED".equals(resultCode)
                ? properties.getSuccessCode()
                : properties.getRejectCode(),
            businessCase.getId()
        );
        messageMapper.markProcessed(
            source.getId(),
            status,
            resultCode,
            accepted && !"PAYMENT_REJECTED".equals(resultCode)
                ? properties.getSuccessCode()
                : properties.getRejectCode(),
            businessCase.getId()
        );

        ApprovalTaskRecord task =
            simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        // CIM004 是待办的最终签收动作，成功后同步完结审批任务并留下虚拟/人工动作证据。
        if (task != null) {
            simulationMapper.completeApprovalTask(task.getId(), status, null);
        }
        // 外部报备渠道提交的是真实业务应答，不能同时登记成模拟器虚拟动作。
        if (!properties.isExternalCallbackChannel(responderChannel)) {
            businessMapper.insertVirtualAction(
                businessCase.getId(),
                resultCode,
                orchestrationService.participantCode(responderChannel),
                application.getId(),
                source.getId(),
                "MANUAL",
                accepted ? "SUCCEEDED" : "REJECTED",
                "MANUAL:" + application.getMessageId()
            );
        }

        if ("RECOURSE".equals(businessCase.getBusinessType())) {
            RecourseSettlementRecord settlement =
                recourseMapper.findSettlementByBusinessCaseId(businessCase.getId());
            if (settlement == null) {
                throw new BusinessValidationException(
                    "RECOURSE_SETTLEMENT_NOT_FOUND",
                    "追索同意清偿记录不存在"
                );
            }
            MessageRecord finalResponse = generateResponseMessages(
                source,
                request,
                application,
                businessCase,
                signerChannel,
                request.getSignerParticipantIdentifier(),
                signUpMark,
                request.getSignUpCode(),
                request.getSignUpNote(),
                responderChannel
            );
            String recourseResult = recourseService.applySettlementDecision(
                source,
                settlement,
                bill,
                businessCase,
                accepted,
                false,
                finalResponse.getId(),
                settlement.getSimulatedClearingOutcome()
            );
            boolean recourseClearingFailed =
                "RECOURSE_CLEARING_FAILED".equals(recourseResult);
            String recourseStatus = accepted && !recourseClearingFailed ? "COMPLETED" : "REJECTED";
            orchestrationService.updateBusinessCase(
                businessCase,
                recourseStatus,
                recourseResult
            );
            messageMapper.markProcessed(
                application.getId(),
                recourseStatus,
                recourseResult,
                accepted && !recourseClearingFailed
                    ? properties.getSuccessCode()
                    : properties.getRejectCode(),
                businessCase.getId()
            );
            messageMapper.markProcessed(
                source.getId(),
                recourseStatus,
                recourseResult,
                accepted && !recourseClearingFailed
                    ? properties.getSuccessCode()
                    : properties.getRejectCode(),
                businessCase.getId()
            );
            return accepted && !recourseClearingFailed
                ? "manual approval accepted"
                : "manual approval rejected";
        }
        // 最终 CIM004 返回给申请方，并作为各业务关系记录的唯一签收结果引用。
        MessageRecord finalResponse = generateResponseMessages(
            source,
            request,
            application,
            businessCase,
            signerChannel,
            request.getSignerParticipantIdentifier(),
            signUpMark,
            request.getSignUpCode(),
            request.getSignUpNote(),
            responderChannel
        );
        if (accepted && "DISCOUNT".equals(businessCase.getBusinessType())) {
            DiscountRecord discount =
                discountMapper.findDiscountByBusinessCaseId(businessCase.getId());
            discountSettlementService.generateSuccessfulSettlement(
                application,
                finalResponse,
                businessCase,
                discount,
                7
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "COMPLETED",
                "DISCOUNT_SETTLED"
            );
        } else if (accepted && "DISCOUNT_REDEMPTION".equals(businessCase.getBusinessType())) {
            DiscountRedemptionRecord redemption =
                discountMapper.findRedemptionByBusinessCaseId(businessCase.getId());
            DiscountRecord discount = redemption == null
                ? null
                : discountMapper.findDiscountById(redemption.getDiscountId());
            if (discount != null && redemption != null) {
                discountSettlementService.generateSuccessfulRedemptionSettlement(
                    application,
                    finalResponse,
                    businessCase,
                    discount,
                    redemption,
                    7
                );
            }
        }
        return accepted ? "manual approval accepted" : "manual approval rejected";
    }

    /**
     * 日终清退仍未应答的业务申请。
     *
     * <p>按规范对保证、质押、质押解除、贴现和追索同意清偿在到期/日终时清退：
     * 恢复票据状态、把业务关系置为 CANCELED，并完结待办。该路径不生成新的业务报文，
     * 只保留状态事件和业务记录供查询。
     *
     * @param businessCase 待清退业务案例。
     * @return 返回清退结果代码。
     */
    @Transactional
    public String expirePendingBusiness(BusinessCaseRecord businessCase) {
        if (businessCase == null
            || (!"ACCEPTANCE_PENDING".equals(businessCase.getBusinessStatus())
                && !"WAIT_EXTERNAL_RESPONSE".equals(businessCase.getBusinessStatus()))) {
            return "PENDING_BUSINESS_NOT_APPLICABLE";
        }
        MessageRecord application = messageMapper.findById(
            businessCase.getRootMessageInstanceId()
        );
        if (application == null) {
            return "PENDING_BUSINESS_APPLICATION_MISSING";
        }
        BillRecord bill = lockTargetBill(businessCase, application.getBusinessPackageNo());
        if (bill == null) {
            return "PENDING_BUSINESS_BILL_MISSING";
        }
        MessageRecord synthetic = new MessageRecord();
        synthetic.setId(application.getId());
        synthetic.setMessageId(application.getMessageId());
        synthetic.setMessageCode(application.getMessageCode());
        synthetic.setMessageCreatedAt(application.getMessageCreatedAt());
        synthetic.setCorrelationId(application.getCorrelationId());
        synthetic.setRootMessageId(application.getRootMessageId());
        synthetic.setBusinessCaseId(businessCase.getId());
        synthetic.setSenderChannelCode(application.getSenderChannelCode());
        synthetic.setSenderParticipantCode(application.getSenderParticipantCode());
        synthetic.setReceiverChannelCode(application.getReceiverChannelCode());
        synthetic.setReceiverParticipantCode(application.getReceiverParticipantCode());
        synthetic.setBusinessPackageNo(application.getBusinessPackageNo());
        synthetic.setBusinessSubrange(application.getBusinessSubrange());
        ParsedXmlMessage request = new ParsedXmlMessage();
        request.setMessageId(application.getMessageId());
        request.setMessageCreatedAt(application.getMessageCreatedAt());
        request.setBusinessDate(businessDateProvider.currentDate());
        String result = applyBusinessOutcome(
            synthetic,
            request,
            application,
            bill,
            businessCase,
            false,
            true
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            "CANCELED",
            "PENDING_BUSINESS_EXPIRED"
        );
        messageMapper.markProcessed(
            application.getId(),
            "CANCELED",
            "PENDING_BUSINESS_EXPIRED",
            properties.getRejectCode(),
            businessCase.getId()
        );
        ApprovalTaskRecord task =
            simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        if (task != null) {
            simulationMapper.completeApprovalTask(task.getId(), "CANCELED", null);
        }
        return "PENDING_BUSINESS_EXPIRED:" + result;
    }

    /**
     * 处理业务受理方提交的清分失败回复。
     *
     * <p>清分失败不是业务拒绝：不推进票据和业务结果，只把失败回复转交原申请方，
     * 保留待签收状态供重新清分或人工处理。规范明确提示付款、贴现赎回、质押解除、
     * 追索同意清偿不允许清分失败。
     *
     * @param source 清分失败回复报文。
     * @param request 已解析的回复字段。
     * @param application 原业务申请报文。
     * @param businessCase 原业务案例。
     * @param bill 原申请关联票据。
     * @param responderChannel 实际提交清分失败的渠道。
     * @param signUpMark 应答标识。
     * @param signUpCode 清分失败原因代码。
     * @return 返回处理结果说明。
     */
    private String handleClearingFailure(
        MessageRecord source,
        ParsedXmlMessage request,
        MessageRecord application,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        String responderChannel,
        String signUpMark,
        String signUpCode
    ) {
        if (signUpCode == null || signUpCode.trim().isEmpty()) {
            return rejectWithConfirmation(
                source,
                request,
                "清分失败必须填写应答结果代码 ExceptionCode"
            );
        }
        if (forbidsClearingFailure(businessCase.getBusinessType())) {
            return rejectWithConfirmation(
                source,
                request,
                businessCase.getBusinessType() + " 不允许清分失败"
            );
        }
        businessMapper.updateBusinessCaseStatus(
            businessCase.getId(),
            businessCase.getBusinessStatus(),
            "CIM004_CLEARING_FAILED"
        );
        messageMapper.markProcessed(
            source.getId(),
            "CLEARING_FAILED",
            "CIM004_CLEARING_FAILED",
            properties.getRejectCode(),
            businessCase.getId()
        );
        generateResponseMessages(
            source,
            request,
            application,
            businessCase,
            null,
            null,
            signUpMark,
            signUpCode,
            request.getSignUpNote(),
            responderChannel
        );
        return "CIM004_CLEARING_FAILED";
    }

    /**
     * 判断当前业务类型是否禁止清分失败回复。
     *
     * @param businessType 业务案例类型。
     * @return 禁止清分失败时返回 true。
     */
    private boolean forbidsClearingFailure(String businessType) {
        return "PROMPT_PAYMENT".equals(businessType)
            || "DISCOUNT_REDEMPTION".equals(businessType)
            || "PLEDGE_RELEASE".equals(businessType)
            || "RECOURSE".equals(businessType);
    }

    /**
     * 判断票据状态是否禁止同意应答。
     *
     * <p>冻结/止付票据对所有待签收业务都只能拒绝；风险票据仅对提示付款要求只能拒绝。
     *
     * @param bill 待签收票据。
     * @param businessCase 业务案例。
     * @return 禁止同意时返回 true。
     */
    private boolean isAcceptanceForbidden(
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        boolean frozen = bill.getFrozenFlag() != null && bill.getFrozenFlag() != 0;
        boolean stopped = bill.getStopPaymentFlag() != null
            && bill.getStopPaymentFlag() != 0;
        if (frozen || stopped) {
            return true;
        }
        boolean risk = bill.getRiskStatus() != null
            && !"RS00".equals(bill.getRiskStatus());
        return risk && "PROMPT_PAYMENT".equals(businessCase.getBusinessType());
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回签收方渠道。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String signerChannel(MessageRecord source) {
        return tradeSupportService.channelForParticipant(
            source.getSenderParticipantCode()
        );
    }

    /**
     * 判断待处理业务条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param application 申请对象，类型为 `MessageRecord`，作为“cancelPendingBusiness”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“cancelPendingBusiness”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“cancelPendingBusiness”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cancelPendingBusiness(
        MessageRecord source,
        ParsedXmlMessage request,
        MessageRecord application,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        return applyBusinessOutcome(
            source,
            request,
            application,
            bill,
            businessCase,
            false,
            true
        );
    }

    /**
     * 更新业务结果相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param application 申请对象，类型为 `MessageRecord`，作为“applyBusinessOutcome”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“applyBusinessOutcome”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“applyBusinessOutcome”处理的输入。
     * @param accepted 业务对手方是否接受当前申请。
     * @param canceled 是否canceled的开关。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String applyBusinessOutcome(
        MessageRecord source,
        ParsedXmlMessage request,
        MessageRecord application,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        boolean accepted,
        boolean canceled
    ) {
        // 每个业务类型自行决定权属、状态和关系表如何变化，公共层统一处理报文和任务。
        String type = businessCase.getBusinessType();
        String rejectedSuffix = canceled ? "CANCELED" : "REJECTED";
        if ("PROMPT_PAYMENT".equals(type)) {
            ApprovalTaskRecord pendingTask =
                simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
            String clearingOutcome = null;
            if (pendingTask != null) {
                if ("CLEARING_FAIL".equals(pendingTask.getAction())) {
                    clearingOutcome = PaymentClearingService.FAILED;
                } else if ("CLEARING_QUEUE".equals(pendingTask.getAction())) {
                    clearingOutcome = PaymentClearingService.QUEUED;
                }
            }
            if (clearingOutcome == null) {
                clearingOutcome = accepted
                    ? dvpClearingPolicy.consumeOutcomeForPayment()
                    : PaymentClearingService.SUCCEEDED;
            }
            return paymentService.applyPromptResponse(
                source,
                request,
                businessCase,
                bill,
                accepted,
                canceled,
                false,
                businessDateProvider.currentDate(),
                clearingOutcome
            );
        }
        if ("COLLECTION".equals(type)) {
            CollectionRecord collection =
                approvalMapper.findCollectionByBusinessCaseId(businessCase.getId());
            if (accepted) {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    "已收票",
                    "EM01".equals(bill.getTransferabilityMark()) ? "不可转让" : "可流通",
                    bill.getTransferabilityMark(),
                    collection.getPayeeParticipantCode(),
                    collection.getPayeeParticipantIdentifier(),
                    collection.getPayeeChannelCode(),
                    "COLLECTION_ACCEPTED",
                    "manual-signer"
                );
                approvalMapper.updateCollectionStatus(collection.getId(), "ACCEPTED", source.getId());
                return "COLLECTION_ACCEPTED";
            }
            restoreBill(
                source,
                bill,
                businessCase,
                "已承兑",
                "待收票",
                "COLLECTION_" + rejectedSuffix
            );
            approvalMapper.updateCollectionStatus(
                collection.getId(),
                rejectedSuffix,
                source.getId()
            );
            return "COLLECTION_" + rejectedSuffix;
        }
        if ("TRANSFERABILITY_REVOKE".equals(type)) {
            CancellationRecord cancellation =
                cancellationMapper.findByBusinessCaseId(businessCase.getId());
            String oldStatus = bill.getBillStatus();
            if (accepted) {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    oldStatus,
                    "可流通",
                    "EM00",
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    "TRANSFERABILITY_REVOKED",
                    "manual-signer"
                );
                if (cancellation != null) {
                    cancellationMapper.updateResult(
                        cancellation.getId(),
                        "SUCCEEDED",
                        "CANCEL_SUCCEEDED",
                        "不得转让标记撤销成功",
                        bill.getBillStatus()
                    );
                }
                return "TRANSFERABILITY_REVOKE_SUCCEEDED";
            }
            restoreBill(
                source,
                bill,
                businessCase,
                oldStatus,
                "不可转让",
                "TRANSFERABILITY_REVOKE_" + rejectedSuffix
            );
            if (cancellation != null) {
                cancellationMapper.updateResult(
                    cancellation.getId(),
                    rejectedSuffix,
                    "TRANSFERABILITY_REVOKE_" + rejectedSuffix,
                    canceled ? "不得转让标记撤销申请已撤销" : "背书人拒绝撤销不得转让标记",
                    oldStatus
                );
            }
            return "TRANSFERABILITY_REVOKE_" + rejectedSuffix;
        }
        if ("GUARANTEE".equals(type)) {
            GuaranteeRecord guarantee =
                approvalMapper.findGuaranteeByBusinessCaseId(businessCase.getId());
            BillRecord target = guarantee.getBillId() == null
                ? bill
                : businessMapper.findBillById(guarantee.getBillId());
            if (target == null) {
                throw new BusinessValidationException(
                    "GUARANTEE_BILL_NOT_FOUND",
                    "保证业务关联票据不存在"
                );
            }
            // 按 CPES 规范：已分包票据拒签/撤销/过期后保持已分包区间，恢复原状态与原流通标志。
            restoreBill(
                source,
                target,
                businessCase,
                guarantee.getOriginalBillStatus(),
                guarantee.getOriginalCirculationFlag(),
                accepted ? "GUARANTEE_ACCEPTED" : "GUARANTEE_" + rejectedSuffix
            );
            approvalMapper.updateGuaranteeStatus(
                guarantee.getId(),
                accepted ? "ACTIVE" : rejectedSuffix,
                source.getId()
            );
            if (accepted) {
                guaranteeAcceptanceNotifier.notifyAccepted(
                    application,
                    businessMapper.findBillById(target.getId()),
                    guarantee,
                    businessCase.getId(),
                    request.getNotes()
                );
            }
            return accepted ? "GUARANTEE_ACCEPTED" : "GUARANTEE_" + rejectedSuffix;
        }
        if ("PLEDGE".equals(type)) {
            PledgeRecord pledge = approvalMapper.findPledgeByBusinessCaseId(businessCase.getId());
            BillRecord target = pledge.getBillId() == null
                ? bill
                : businessMapper.findBillById(pledge.getBillId());
            if (target == null) {
                throw new BusinessValidationException(
                    "PLEDGE_BILL_NOT_FOUND",
                    "质押业务关联票据不存在"
                );
            }
            if (accepted) {
                orchestrationService.transitionBill(
                    source,
                    target,
                    businessCase,
                    "已收票",
                    "已质押",
                    target.getTransferabilityMark(),
                    target.getCurrentHolderParticipantCode(),
                    target.getCurrentHolderParticipantIdentifier(),
                    target.getCurrentHolderChannelCode(),
                    "PLEDGE_ACCEPTED",
                    "manual-signer"
                );
            } else {
                // 按 CPES 规范：已分包票据拒签/撤销/过期后保持已分包区间。
                restoreBill(
                    source,
                    target,
                    businessCase,
                    pledge.getOriginalBillStatus(),
                    pledge.getOriginalCirculationFlag(),
                    "PLEDGE_" + rejectedSuffix
                );
            }
            approvalMapper.updatePledgeStatus(
                pledge.getId(),
                accepted ? "ACTIVE" : rejectedSuffix,
                source.getId()
            );
            return accepted ? "PLEDGE_ACCEPTED" : "PLEDGE_" + rejectedSuffix;
        }
        if ("PLEDGE_RELEASE".equals(type)) {
            PledgeReleaseRecord release =
                approvalMapper.findPledgeReleaseByBusinessCaseId(businessCase.getId());
            PledgeRecord pledge = approvalMapper.findPledgeById(release.getPledgeId());
            if (pledge == null) {
                pledge = approvalMapper.findActivePledgeForUpdate(release.getPackageNo());
            }
            BillRecord target = pledge.getBillId() == null
                ? bill
                : businessMapper.findBillById(pledge.getBillId());
            if (target == null) {
                throw new BusinessValidationException(
                    "PLEDGE_RELEASE_BILL_NOT_FOUND",
                    "质押解除关联票据不存在"
                );
            }
            String currentBillStatus = target.getBillStatus() == null
                ? "已收票"
                : target.getBillStatus();
            boolean matured = "已到期".equals(currentBillStatus)
                || (target.getDueDate() != null
                    && !businessDateProvider.currentDate().isBefore(target.getDueDate()));
            String preReleaseFlag = release.getOriginalCirculationFlag();
            if (!"已质押".equals(preReleaseFlag) && !"托收在途".equals(preReleaseFlag)) {
                preReleaseFlag = matured ? "托收在途" : "已质押";
            }
            if (accepted) {
                BigDecimal released = safeAmount(pledge.getReleasedAmount())
                    .add(release.getReleaseAmount());
                boolean fullyReleased = released.compareTo(pledge.getPledgeAmount()) == 0;
                BillRecord releasedBill = target;
                String finalFlag;
                if (!fullyReleased) {
                    releasedBill = billSplitService.splitForBusiness(
                        target,
                        release.getSubrange(),
                        release.getReleaseAmount(),
                        businessCase.getId()
                    );
                    finalFlag = matured
                        ? "托收在途"
                        : ("EM01".equals(target.getTransferabilityMark()) ? "不可转让" : "可流通");
                } else if (!matured) {
                    finalFlag = pledge.getOriginalCirculationFlag();
                } else {
                    finalFlag = "托收在途";
                }
                orchestrationService.transitionBill(
                    source,
                    releasedBill,
                    businessCase,
                    currentBillStatus,
                    finalFlag,
                    releasedBill.getTransferabilityMark(),
                    releasedBill.getCurrentHolderParticipantCode(),
                    releasedBill.getCurrentHolderParticipantIdentifier(),
                    releasedBill.getCurrentHolderChannelCode(),
                    "PLEDGE_RELEASE_ACCEPTED",
                    "manual-signer"
                );
                if (!fullyReleased) {
                    // 部分解除后高序号剩余区间保持解质押申请前的票据状态与流通标志。
                    orchestrationService.transitionBill(
                        source,
                        target,
                        businessCase,
                        currentBillStatus,
                        preReleaseFlag,
                        target.getTransferabilityMark(),
                        target.getCurrentHolderParticipantCode(),
                        target.getCurrentHolderParticipantIdentifier(),
                        target.getCurrentHolderChannelCode(),
                        "PLEDGE_RELEASE_REMAINDER",
                        "manual-signer"
                    );
                }
                approvalMapper.updatePledgeAfterRelease(
                    pledge.getId(),
                    released,
                    fullyReleased ? "RELEASED" : "ACTIVE",
                    source.getId()
                );
                if (!fullyReleased
                    && target.getRangeStartNo() != null
                    && target.getRangeEndNo() != null) {
                    approvalMapper.updatePledgeSubrange(
                        pledge.getId(),
                        String.format("%012d,%012d", target.getRangeStartNo(), target.getRangeEndNo())
                    );
                }
                approvalMapper.updatePledgeReleaseStatus(
                    release.getId(),
                    "ACCEPTED",
                    source.getId()
                );
                return "PLEDGE_RELEASE_ACCEPTED";
            }
            restoreBill(
                source,
                target,
                businessCase,
                currentBillStatus,
                preReleaseFlag,
                "PLEDGE_RELEASE_" + rejectedSuffix
            );
            approvalMapper.updatePledgeReleaseStatus(
                release.getId(),
                rejectedSuffix,
                source.getId()
            );
            return "PLEDGE_RELEASE_" + rejectedSuffix;
        }
        if ("ACCEPTANCE".equals(type)) {
            if (accepted) {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    "已承兑",
                    "待收票",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    "ACCEPTANCE_ACCEPTED",
                    "manual-signer"
                );
                return "ACCEPTANCE_ACCEPTED";
            }
            restoreBill(
                source,
                bill,
                businessCase,
                "已出票",
                "待收票",
                "ACCEPTANCE_" + rejectedSuffix
            );
            return "ACCEPTANCE_" + rejectedSuffix;
        }
        if ("ENDORSEMENT".equals(type)) {
            EndorsementRecord endorsement =
                businessMapper.findEndorsementByBusinessCaseId(businessCase.getId());
            BillRecord target = endorsement.getBillId() == null
                ? bill
                : businessMapper.findBillById(endorsement.getBillId());
            if (target == null) {
                throw new BusinessValidationException(
                    "ENDORSEMENT_BILL_NOT_FOUND",
                    "背书业务关联票据不存在"
                );
            }
            if (accepted) {
                orchestrationService.transitionBill(
                    source,
                    target,
                    businessCase,
                    target.getBillStatus(),
                    "EM01".equals(endorsement.getTransferabilityMark())
                        ? "不可转让"
                        : "可流通",
                    endorsement.getTransferabilityMark(),
                    endorsement.getEndorseeParticipantCode(),
                    endorsement.getEndorseeParticipantIdentifier(),
                    endorsement.getEndorseeChannelCode(),
                    "ENDORSEMENT_ACCEPTED",
                    "manual-signer"
                );
            } else {
                // 按 CPES 规范：已分包票据拒签/撤销/过期后保持已分包区间。
                restoreBill(
                    source,
                    target,
                    businessCase,
                    target.getBillStatus(),
                    "可流通",
                    "ENDORSEMENT_" + rejectedSuffix
                );
            }
            businessMapper.updateEndorsementStatus(
                endorsement.getId(),
                accepted ? "ACCEPTED" : rejectedSuffix,
                source.getId(),
                accepted ? null : request.getSignUpNote()
            );
            if (accepted) {
                assignBehaviorSeq(endorsement);
            }
            return accepted ? "ENDORSEMENT_ACCEPTED" : "ENDORSEMENT_" + rejectedSuffix;
        }
        if ("DISCOUNT".equals(type)) {
            DiscountRecord discount =
                discountMapper.findDiscountByBusinessCaseId(businessCase.getId());
            BillRecord target = discount.getBillId() == null
                ? bill
                : businessMapper.findBillById(discount.getBillId());
            if (target == null) {
                throw new BusinessValidationException(
                    "DISCOUNT_BILL_NOT_FOUND",
                    "贴现业务关联票据不存在"
                );
            }
            if (accepted) {
                String finalFlag = "BC09".equals(discount.getBusinessCategory())
                    ? "待赎回"
                    : ("EM01".equals(discount.getTransferabilityMark())
                        ? "不可转让"
                        : "可流通");
                orchestrationService.transitionBill(
                    source,
                    target,
                    businessCase,
                    "已收票",
                    finalFlag,
                    discount.getTransferabilityMark(),
                    discount.getInvestorParticipantCode(),
                    discount.getInvestorParticipantIdentifier(),
                    discount.getInvestorChannelCode(),
                    "DISCOUNT_ACCEPTED",
                    "manual-signer"
                );
                discountMapper.updateDiscountStatus(discount.getId(), "ACTIVE", source.getId());
                return "DISCOUNT_ACCEPTED";
            }
            // 按 CPES 规范：已分包票据拒签/撤销/过期后保持已分包区间。
            restoreBill(
                source,
                target,
                businessCase,
                discount.getOriginalBillStatus(),
                discount.getOriginalCirculationFlag(),
                "DISCOUNT_" + rejectedSuffix
            );
            discountMapper.updateDiscountStatus(
                discount.getId(),
                rejectedSuffix,
                source.getId()
            );
            return "DISCOUNT_" + rejectedSuffix;
        }
        if ("DISCOUNT_REDEMPTION".equals(type)) {
            DiscountRedemptionRecord redemption =
                discountMapper.findRedemptionByBusinessCaseId(businessCase.getId());
            DiscountRecord discount = discountMapper.findDiscountById(
                redemption.getDiscountId()
            );
            if (accepted) {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    "已收票",
                    discount.getOriginalCirculationFlag(),
                    bill.getTransferabilityMark(),
                    discount.getOriginalHolderParticipantCode(),
                    discount.getOriginalHolderParticipantIdentifier(),
                    discount.getOriginalHolderChannelCode(),
                    "DISCOUNT_REDEMPTION_ACCEPTED",
                    "manual-signer"
                );
                discountMapper.markDiscountRedeemed(discount.getId(), source.getId());
                discountMapper.updateRedemptionStatus(
                    redemption.getId(),
                    "ACCEPTED",
                    source.getId()
                );
                return "DISCOUNT_REDEMPTION_ACCEPTED";
            }
            restoreBill(
                source,
                bill,
                businessCase,
                bill.getBillStatus(),
                "待赎回",
                "DISCOUNT_REDEMPTION_" + rejectedSuffix
            );
            discountMapper.updateRedemptionStatus(
                redemption.getId(),
                rejectedSuffix,
                source.getId()
            );
            return "DISCOUNT_REDEMPTION_" + rejectedSuffix;
        }
        if ("RECOURSE".equals(type)) {
            if (canceled) {
                RecourseSettlementRecord settlement =
                    recourseMapper.findSettlementByBusinessCaseId(businessCase.getId());
                if (settlement != null) {
                    return recourseService.applySettlementDecision(
                        source,
                        settlement,
                        bill,
                        businessCase,
                        false,
                        true,
                        source == null ? null : source.getId(),
                        null
                    );
                }
                com.finance.billsim.domain.RecourseRecord recourse = application == null
                    ? null
                    : recourseMapper.findRecourseByApplicationMessageInstanceId(application.getId());
                if (recourse != null) {
                    return recourseService.cancelRecourseNotice(
                        source,
                        recourse,
                        bill,
                        businessCase
                    );
                }
            }
            return accepted
                ? "RECOURSE_SETTLEMENT_ACCEPTED"
                : "RECOURSE_SETTLEMENT_" + rejectedSuffix;
        }
        throw new BusinessValidationException(
            "UNSUPPORTED_PENDING_BUSINESS",
            "不支持待签收业务类型：" + type
        );
    }

    /**
     * 给已签收背书分配票据行为流水号。
     *
     * <p>实现要点：签收状态更新后按票据包内已签收背书的数量取号；已有流水号时保持不变。
     *
     * @param endorsement 已签收的背书记录。
     */
    private void assignBehaviorSeq(EndorsementRecord endorsement) {
        if (endorsement.getBehaviorSeq() != null
            && !endorsement.getBehaviorSeq().trim().isEmpty()) {
            return;
        }
        int sequence = businessMapper.countAcceptedEndorsements(
            endorsement.getPackageNo()
        );
        businessMapper.updateEndorsementBehaviorSeq(
            endorsement.getId(),
            String.valueOf(sequence)
        );
    }

    /**
     * 处理票据的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“restoreBill”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“restoreBill”处理的输入。
     * @param billStatus 票据当前业务状态码。
     * @param circulationFlag circulation状态标志。
     * @param eventType 票据状态事件类型。
     */
    private void restoreBill(
        MessageRecord source,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        String billStatus,
        String circulationFlag,
        String eventType
    ) {
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            billStatus,
            circulationFlag,
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            eventType,
            "manual-signer"
        );
    }

    /**
     * 生成应答报文集合所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param application 申请对象，类型为 `MessageRecord`，作为“generateResponseMessages”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“generateResponseMessages”处理的输入。
     * @param signerChannel 签收方渠道；清分失败时为空。
     * @param signerIdentifier 签收方主体识别代码；清分失败时为空。
     * @param signUpMark 应答标识。
     * @param signUpCode 应答结果代码。
     * @param note 业务处理说明或审批意见。
     * @param confirmationChannel 接收 CIM.001 受理确认的渠道。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    private MessageRecord generateResponseMessages(
        MessageRecord source,
        ParsedXmlMessage request,
        MessageRecord application,
        BusinessCaseRecord businessCase,
        String signerChannel,
        String signerIdentifier,
        String signUpMark,
        String signUpCode,
        String note,
        String confirmationChannel
    ) {
        String confirmationId = messageIdService.nextExchangeMessageId();
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xmlWriter.cim001(
                confirmationId,
                LocalDateTime.now(clock),
                source.getMessageId(),
                source.getMessageCreatedAt(),
                properties.getSuccessCode(),
                "签收报文已接收",
                null
            ),
            headerFactory.outgoing(
                "CIM.001.002",
                confirmationId,
                properties.getExchangeChannelCode(),
                confirmationChannel,
                confirmationChannel,
                properties.getExchangeChannelCode(),
                "D"
            ),
            source.getCorrelationId(),
            application.getId(),
            source.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(confirmationChannel),
            "GENERATED"
        );
        if (properties.isExternalCallbackChannel(confirmationChannel)) {
            outboxService.enqueueToA(confirmation, 5);
        }

        String finalId = messageIdService.nextExchangeMessageId();
        String applicantChannel = tradeSupportService.channelForParticipant(
            application.getSenderParticipantCode()
        );
        if (applicantChannel == null) {
            applicantChannel = properties.getParticipantA().getChannelCode();
        }
        MessageRecord finalResponse = messageRecorder.recordGenerated(
            "CIM.004.002",
            xmlWriter.cim004(
                finalId,
                LocalDateTime.now(clock),
                application.getMessageId(),
                application.getMessageCreatedAt(),
                signerChannel,
                signerIdentifier,
                signUpMark,
                signUpCode,
                note,
                request.getSignUpUnconditionalCommitmentMark(),
                true
            ),
            headerFactory.outgoing(
                "CIM.004.002",
                finalId,
                properties.getExchangeChannelCode(),
                applicantChannel,
                applicantChannel,
                signerChannel == null ? confirmationChannel : signerChannel,
                "D"
            ),
            application.getCorrelationId(),
            application.getId(),
            source.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(finalResponse, 6);
        return finalResponse;
    }

    /**
     * 解析本次 CIM004 应使用的签收渠道。
     *
     * <p>实现要点：同机构业务的签收方就是申请方本身，必须按业务案例发起参与者解析实际渠道，
     * 不能把"同机构"等同于配置中的机构 A；非同一机构时以业务案例对手参与者为准。解析不到时
     * 再回退原申请报文的发送参与者与接收参与者，保证历史报文仍可按原链路签收。
     *
     * @param businessCase 待签收业务案例。
     * @param application 原申请报文实例。
     *
     * @return 期望签收渠道；无法解析时返回 null。
     */
    /**
     * 按业务案例类型精确解析并加行锁锁定目标票据（支持拆包子票）。
     *
     * <p>未关联子记录或子记录未保存 billId 时回退按票据包号锁定。
     *
     * @param businessCase 待处理的业务案例。
     * @param packageNo 票据包号。
     * @return 加行锁后的目标票据；不存在时返回 null。
     */
    BillRecord lockTargetBill(BusinessCaseRecord businessCase, String packageNo) {
        Long billId = resolveTargetBillId(businessCase);
        if (billId != null) {
            BillRecord byId = businessMapper.findBillForUpdateById(billId);
            if (byId != null) {
                return byId;
            }
        }
        return businessMapper.findBillForUpdate(packageNo);
    }

    private Long resolveTargetBillId(BusinessCaseRecord businessCase) {
        if (businessCase == null || businessCase.getId() == null) {
            return null;
        }
        String type = businessCase.getBusinessType();
        if ("GUARANTEE".equals(type)) {
            GuaranteeRecord record = approvalMapper.findGuaranteeByBusinessCaseId(businessCase.getId());
            return record == null ? null : record.getBillId();
        }
        if ("PLEDGE".equals(type)) {
            PledgeRecord record = approvalMapper.findPledgeByBusinessCaseId(businessCase.getId());
            return record == null ? null : record.getBillId();
        }
        if ("PLEDGE_RELEASE".equals(type)) {
            PledgeReleaseRecord release =
                approvalMapper.findPledgeReleaseByBusinessCaseId(businessCase.getId());
            if (release != null && release.getPledgeId() != null) {
                PledgeRecord pledge = approvalMapper.findPledgeById(release.getPledgeId());
                return pledge == null ? null : pledge.getBillId();
            }
            return null;
        }
        if ("ENDORSEMENT".equals(type)) {
            EndorsementRecord record =
                businessMapper.findEndorsementByBusinessCaseId(businessCase.getId());
            return record == null ? null : record.getBillId();
        }
        if ("DISCOUNT".equals(type)) {
            DiscountRecord record =
                discountMapper.findDiscountByBusinessCaseId(businessCase.getId());
            return record == null ? null : record.getBillId();
        }
        if ("DISCOUNT_REDEMPTION".equals(type)) {
            DiscountRedemptionRecord redemption =
                discountMapper.findRedemptionByBusinessCaseId(businessCase.getId());
            if (redemption != null && redemption.getDiscountId() != null) {
                DiscountRecord discount = discountMapper.findDiscountById(redemption.getDiscountId());
                return discount == null ? null : discount.getBillId();
            }
            return null;
        }
        if ("PROMPT_PAYMENT".equals(type)) {
            return paymentService.findBillIdByBusinessCase(businessCase.getId());
        }
        if ("TRANSFERABILITY_REVOKE".equals(type)) {
            CancellationRecord cancel =
                cancellationMapper.findByBusinessCaseId(businessCase.getId());
            return cancel == null ? null : cancel.getBillId();
        }
        if ("RECOURSE".equals(type)) {
            RecourseSettlementRecord settlement =
                recourseMapper.findSettlementByBusinessCaseId(businessCase.getId());
            if (settlement != null && settlement.getRecourseId() != null) {
                com.finance.billsim.domain.RecourseRecord recourse =
                    recourseMapper.findRecourseById(settlement.getRecourseId());
                return recourse == null ? null : recourse.getBillId();
            }
            return null;
        }
        return null;
    }

    String expectedSignerChannel(
        BusinessCaseRecord businessCase,
        MessageRecord application
    ) {
        boolean sameParticipant = businessCase.getSameParticipantFlag() != null
            && businessCase.getSameParticipantFlag() == 1;
        String channel = sameParticipant
            ? tradeSupportService.channelForParticipant(
                businessCase.getInitiatorParticipantCode()
            )
            : tradeSupportService.channelForParticipant(
                businessCase.getCounterpartyParticipantCode()
            );
        if (channel != null && !channel.trim().isEmpty()) {
            return channel;
        }
        if (sameParticipant
            && application.getSenderChannelCode() != null
            && !application.getSenderChannelCode().trim().isEmpty()) {
            return application.getSenderChannelCode();
        }
        return tradeSupportService.channelForParticipant(
            application.getReceiverParticipantCode()
        );
    }

    /**
     * 处理确认的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String rejectWithConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String reason
    ) {
        orchestrationService.generateFailureConfirmation(
            source,
            request,
            tradeSupportService.channelForParticipant(
                source.getSenderParticipantCode()
            ),
            "CIM004_REJECTED: " + reason
        );
        return "rejected: " + reason;
    }

    /**
     * 按实际接收渠道确定下行逻辑方向。
     *
     * <p>实现要点：机构 A 映射为 `EX_TO_A`，外部报备渠道映射为 `EX_TO_EXT`，
     * 其余内部虚拟渠道映射为 `EX_TO_B`。
     *
     * @param receiverChannel 实际接收渠道。
     *
     * @return 机构 A 返回 EX_TO_A，外部报备渠道返回 EX_TO_EXT，内部虚拟渠道返回 EX_TO_B。
     */
    private String logicalDirectionTo(String receiverChannel) {
        if (properties.getParticipantA().getChannelCode().equals(receiverChannel)) {
            return "EX_TO_A";
        }
        return properties.isExternalCallbackChannel(receiverChannel)
            ? "EX_TO_EXT"
            : "EX_TO_B";
    }

    /**
     * 确定`Amount`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param amount 需要按金融精度处理的金额。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal safeAmount(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
