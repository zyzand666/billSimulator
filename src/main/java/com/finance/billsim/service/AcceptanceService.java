package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 提示承兑申请、签收及票据状态推进。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`messageMapper`、`messageRecorder`、`messageIdService`、`headerFactory`、`xmlWriter`、`outboxService`、`packageNumberValidator`；主要入口包括 `AcceptanceService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class AcceptanceService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final PackageNumberValidator packageNumberValidator;
    private final ApprovalPolicyService approvalPolicyService;
    private final TradeSupportService tradeSupportService;
    private final Cim025Assembler cim025Assembler;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `AcceptanceService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、协议字段校验组件、审批policy业务组件，用于完成对应的校验、编排或持久化、交易公开报文协作者，同时用于解析实际报文发送渠道、properties对象，类型为 `SimulatorProperties`，作为“AcceptanceService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param packageNumberValidator 协议字段校验组件。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param tradeSupportService 交易公开报文协作者，同时用于解析实际报文发送渠道。
     * @param cim025Assembler 票据详情参与方和历史行为组装器。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“AcceptanceService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public AcceptanceService(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        PackageNumberValidator packageNumberValidator,
        ApprovalPolicyService approvalPolicyService,
        TradeSupportService tradeSupportService,
        Cim025Assembler cim025Assembler,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.packageNumberValidator = packageNumberValidator;
        this.approvalPolicyService = approvalPolicyService;
        this.tradeSupportService = tradeSupportService;
        this.cim025Assembler = cim025Assembler;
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
        return "NES.002.001".equals(messageCode);
    }

    /**
     * 处理提示承兑报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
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
        try {
            BillRecord bill = businessMapper.findBillForUpdate(request.getPackageNo());
            validate(request, bill);
            // “机构 A”只是被测票据系统的代称；实际办理渠道以本条上行报文的发送
            // 渠道为准。发送方无法解析时才回退到报文体中的出票人渠道。
            String applicantChannel = applicantChannel(source, request);
            boolean sameParticipant = applicantChannel.equals(bill.getAcceptorChannelCode());

            BusinessCaseRecord businessCase = new BusinessCaseRecord();
            businessCase.setBusinessType("ACCEPTANCE");
            businessCase.setBusinessStatus("APPLICATION_ACCEPTED");
            businessCase.setRootMessageInstanceId(source.getId());
            businessCase.setBusinessKey("ACCEPTANCE:" + request.getPackageNo() + ":" + request.getMessageId());
            businessCase.setInitiatorParticipantCode(initiatorParticipantCode(source, request));
            businessCase.setCounterpartyParticipantCode(bill.getAcceptorParticipantCode());
            businessCase.setSameParticipantFlag(sameParticipant ? 1 : 0);
            businessCase.setCurrentStep("APPLICATION_ACCEPTED");
            businessMapper.insertBusinessCase(businessCase);
            source.setBusinessCaseId(businessCase.getId());

            applyProcessing(source, bill, businessCase);
            generateConfirmation(source, request, bill, applicantChannel);
            MessageRecord forward = generateForwardAndDetail(source, request, bill, businessCase);

            ApprovalDecision decision = approvalPolicyService.plan(
                source,
                request,
                "ACCEPTANCE",
                businessCase,
                bill.getAcceptorChannelCode(),
                sameParticipant
            );
            if ("EXTERNAL_WAIT".equals(decision.getReason())) {
                businessMapper.updateBusinessCaseStatus(
                    businessCase.getId(),
                    "WAIT_EXTERNAL_RESPONSE",
                    "WAIT_EXTERNAL_ACCEPTANCE"
                );
                messageMapper.markProcessed(
                    source.getId(),
                    "APPLICATION_ACCEPTED",
                    "ACCEPTANCE_FORWARDED_EXTERNAL",
                    properties.getSuccessCode(),
                    businessCase.getId()
                );
                return "forwarded to external participant";
            }
            if (!decision.isImmediate()) {
                businessMapper.updateBusinessCaseStatus(
                    businessCase.getId(),
                    "ACCEPTANCE_PENDING",
                    "WAIT_SAME_PARTICIPANT_SIGNATURE"
                );
                messageMapper.markProcessed(
                    source.getId(),
                    "APPLICATION_ACCEPTED",
                    "ACCEPTANCE_APPLIED",
                    properties.getSuccessCode(),
                    businessCase.getId()
                );
                return sameParticipant
                    ? "same participant: acceptance waiting for manual signature"
                    : "approval waiting: " + decision.getReason();
            }

            return performVirtualAcceptance(
                source,
                bill,
                businessCase,
                forward,
                applicantChannel,
                decision.isAccepted()
            );
        } catch (BusinessValidationException exception) {
            generateFailure(source, request, exception.getCode() + ": " + exception.getMessage());
            return "rejected: " + exception.getMessage();
        }
    }

    private void validateCurrentBusinessDate(ParsedXmlMessage request) {
        if (request.getBusinessDate() == null) {
            throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
        }
        if (!businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_NOT_CURRENT",
                "业务申请日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
    }

    /**
     * 校验`validate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validate”处理的输入。
     */
    private void validate(ParsedXmlMessage request, BillRecord bill) {
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "票据包不存在");
        }
        validateCurrentBusinessDate(request);
        packageNumberValidator.validate(request.getPackageNo(), bill.getBillType());
        if (!"ME02".equals(bill.getMediaCode())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
        if (!"已出票".equals(bill.getBillStatus())
            || !"待收票".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "BILL_STATUS_INVALID",
                "当前票据状态不允许提示承兑：" + bill.getBillStatus() + "/" + bill.getCirculationFlag()
            );
        }
        if (Integer.valueOf(1).equals(bill.getFrozenFlag())
            || Integer.valueOf(1).equals(bill.getStopPaymentFlag())
            || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()))) {
            throw new BusinessValidationException(
                "BILL_RESTRICTED",
                "冻结、止付或风险票据不能办理提示承兑"
            );
        }
        if (request.getBusinessDate() != null
            && bill.getDueDate() != null
            && !request.getBusinessDate().isBefore(bill.getDueDate())) {
            throw new BusinessValidationException(
                "BILL_MATURED",
                "提示承兑必须在票据到期日前发起"
            );
        }
        if (request.getUnconditionalCommitmentMark() != null
            && !"CC00".equals(request.getUnconditionalCommitmentMark())) {
            throw new BusinessValidationException(
                "UNCONDITIONAL_MARK_INVALID",
                "提示承兑无条件付款承诺标识必须为 CC00"
            );
        }
        if (!bill.getDrawerChannelCode().equals(request.getDrawerChannelCode())
            || !bill.getDrawerParticipantIdentifier().equals(request.getDrawerParticipantIdentifier())) {
            throw new BusinessValidationException("DRAWER_MISMATCH", "提示承兑出票人与出票登记不一致");
        }
        if (!bill.getPackageNo().equals(request.getPackageNo())
            || !toString(bill.getFaceAmount()).equals(toString(request.getPackageAmount()))) {
            throw new BusinessValidationException("BILL_BASIC_MISMATCH", "票据包号或金额与出票登记不一致");
        }
        if (!subrangeOf(bill).equals(request.getSubrange())) {
            throw new BusinessValidationException("SUBRANGE_MISMATCH", "子票区间与出票登记不一致");
        }
    }

    /**
     * 更新处理中相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“applyProcessing”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“applyProcessing”处理的输入。
     */
    private void applyProcessing(
        MessageRecord source,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        bill.setPreviousCirculationFlag(bill.getCirculationFlag());
        Long version = bill.getVersionNo();
        int updated = businessMapper.updateBillState(
            bill.getId(),
            "已出票",
            "处理中",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            version
        );
        if (updated != 1) {
            throw new IllegalStateException("票据状态并发更新失败：" + bill.getPackageNo());
        }
        bill.setVersionNo(version + 1);
        // CIM.025 必须下发“申请处理中”的快照，不能继续使用申请前的待收票状态。
        bill.setBillStatus("已出票");
        bill.setCirculationFlag("处理中");
        insertEvent(source, bill, businessCase, "ACCEPTANCE_APPLIED", "已出票", "已出票",
            "待收票", "处理中", bill.getCurrentHolderParticipantCode());
    }

    /**
     * 生成确认所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 当前提示承兑关联的票据主档。
     * @param applicantChannel 实际票据系统发送渠道，作为确认和最终结果的接收方。
     */
    private void generateConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        String applicantChannel
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            "提示承兑申请已受理",
            null
        );
        TransportHeader header = outgoingExchangeHeader(
            "CIM.001.002",
            messageId,
            applicantChannel,
            request.getDrawerChannelCode(),
            bill.getAcceptorChannelCode()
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
            logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 1);
    }

    /**
     * 生成`wardAndDetail`所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“generateForwardAndDetail”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“generateForwardAndDetail”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    private MessageRecord generateForwardAndDetail(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        // 承兑人为机构 A 时由人工待办模拟签收，非 A 渠道由本机自动处理；这里只决定 AutoSend 标志。
        boolean acceptorIsParticipantA = properties.getParticipantA().getChannelCode()
            .equals(bill.getAcceptorChannelCode());
        boolean callback = properties.isExternalCallbackChannel(
            bill.getAcceptorChannelCode()
        );
        String targetChannel = bill.getAcceptorChannelCode();
        String forwardId = messageIdService.nextExchangeMessageId();
        String forwardXml = xmlWriter.cim003(
            forwardId,
            LocalDateTime.now(clock),
            request.getMainBodyXml(),
            "NES002",
            !acceptorIsParticipantA,
            bill.getPackageNo(),
            request.getSubrange(),
            bill.getFaceAmount(),
            bill.getStandardAmount(),
            bill.getBillType(),
            bill.getBillSource(),
            bill.getIssueDate(),
            bill.getDueDate(),
            Collections.<String, String>emptyMap()
        );
        MessageRecord forward = messageRecorder.recordGenerated(
            "CIM.003.002",
            forwardXml,
            outgoingExchangeHeader("CIM.003.002", forwardId, targetChannel,
                request.getDrawerChannelCode(), targetChannel),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(targetChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(forward, 2);
        }

        String detailId = messageIdService.nextExchangeMessageId();
        Cim025Detail detailContent = cim025Assembler.assemble(bill);
        String detailXml = xmlWriter.cim025(
            detailId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            bill.getPackageNo(),
            request.getSubrange(),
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
            detailContent
        );
        MessageRecord detail = messageRecorder.recordGenerated(
            "CIM.025.001",
            detailXml,
            outgoingExchangeHeader("CIM.025.001", detailId, targetChannel,
                request.getDrawerChannelCode(), targetChannel),
            source.getCorrelationId(),
            source.getId(),
            forward.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(targetChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(detail, 3);
        }
        return forward;
    }

    /**
     * 执行`VirtualAcceptance`的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“performVirtualAcceptance”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“performVirtualAcceptance”处理的输入。
     * @param forward 是否为虚拟机构转发链路。
     * @param applicantChannel 实际票据系统发送渠道，作为最终结果接收方。
     * @param accepted 业务对手方是否接受当前申请。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String performVirtualAcceptance(
        MessageRecord source,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        MessageRecord forward,
        String applicantChannel,
        boolean accepted
    ) {
        String responseId = messageIdService.nextVirtualBMessageId();
        String signUpMark = accepted ? "SU00" : "SU01";
        String virtualNote = accepted ? "模拟承兑人同意承兑" : "模拟承兑人拒绝承兑";
        String finalNote = accepted ? "承兑成功" : "承兑拒绝";
        String unconditionalMark = accepted ? "CC00" : null;
        String responseXml = xmlWriter.cim004(
            responseId,
            LocalDateTime.now(clock),
            source.getMessageId(),
            source.getMessageCreatedAt(),
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantCode(),
            signUpMark,
            null,
            virtualNote,
            unconditionalMark,
            false
        );
        MessageRecord response = messageRecorder.recordGenerated(
            "CIM.004.002",
            responseXml,
            headerFactory.outgoing(
                "CIM.004.002",
                responseId,
                bill.getAcceptorChannelCode(),
                properties.getExchangeChannelCode(),
                applicantChannel,
                bill.getAcceptorChannelCode(),
                "U"
            ),
            source.getCorrelationId(),
            source.getId(),
            forward.getId(),
            businessCase.getId(),
            "VIRTUAL_B",
            "B_TO_EX",
            "COMPLETED"
        );

        String confirmId = messageIdService.nextExchangeMessageId();
        messageRecorder.recordGenerated(
            "CIM.001.002",
            xmlWriter.cim001(
                confirmId,
                LocalDateTime.now(clock),
                response.getMessageId(),
                response.getMessageCreatedAt(),
                properties.getSuccessCode(),
                "承兑签收报文已接收",
                null
            ),
            outgoingExchangeHeader("CIM.001.002", confirmId, bill.getAcceptorChannelCode(),
                bill.getAcceptorChannelCode(), applicantChannel),
            source.getCorrelationId(),
            source.getId(),
            response.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(bill.getAcceptorChannelCode()),
            "COMPLETED"
        );

        String finalId = messageIdService.nextExchangeMessageId();
        MessageRecord finalResponse = messageRecorder.recordGenerated(
            "CIM.004.002",
            xmlWriter.cim004(
                finalId,
                LocalDateTime.now(clock),
                source.getMessageId(),
                source.getMessageCreatedAt(),
                bill.getAcceptorChannelCode(),
                bill.getAcceptorParticipantCode(),
                signUpMark,
                null,
                finalNote,
                unconditionalMark,
                true
            ),
            outgoingExchangeHeader("CIM.004.002", finalId,
                applicantChannel,
                applicantChannel, bill.getAcceptorChannelCode()),
            source.getCorrelationId(),
            source.getId(),
            response.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(finalResponse, 4);

        String finalStatus = accepted ? "已承兑" : "已出票";
        String resultCode = accepted ? "ACCEPTANCE_ACCEPTED" : "ACCEPTANCE_REJECTED";
        Long version = bill.getVersionNo();
        int updated = businessMapper.updateBillState(
            bill.getId(),
            finalStatus,
            "待收票",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            version
        );
        if (updated != 1) {
            throw new IllegalStateException("票据状态并发更新失败：" + bill.getPackageNo());
        }
        bill.setVersionNo(version + 1);
        insertEvent(
            source,
            bill,
            businessCase,
            resultCode,
            "已出票",
            finalStatus,
            "处理中",
            "待收票",
            bill.getCurrentHolderParticipantCode()
        );
        businessMapper.updateBusinessCaseStatus(
            businessCase.getId(),
            accepted ? "COMPLETED" : "REJECTED",
            accepted ? "ACCEPTED" : "REJECTED"
        );
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            resultCode,
            accepted ? properties.getSuccessCode() : properties.getRejectCode(),
            businessCase.getId()
        );
        return accepted ? "accepted by virtual participant" : "rejected by virtual participant";
    }

    /**
     * 生成失败所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param reason 拒绝、失败或状态恢复原因。
     */
    private void generateFailure(MessageRecord source, ParsedXmlMessage request, String reason) {
        String id = messageIdService.nextExchangeMessageId();
        String applicantChannel = applicantChannel(source, request);
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xmlWriter.cim001(
                id,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getFailureCode(),
                reason,
                null
            ),
            outgoingExchangeHeader("CIM.001.002", id,
                applicantChannel,
                request.getDrawerChannelCode(), request.getDrawerChannelCode()),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 1);
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            reason,
            properties.getFailureCode(),
            source.getBusinessCaseId()
        );
    }

    /**
     * 新增事件记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“insertEvent”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“insertEvent”处理的输入。
     * @param eventType 票据状态事件类型。
     * @param oldStatus 票据更新前的业务状态。
     * @param newStatus 票据更新后的业务状态。
     * @param oldFlag 票据更新前的流通标志。
     * @param newFlag 票据更新后的流通标志。
     * @param newHolder 票据更新后的当前持票人。
     */
    private void insertEvent(
        MessageRecord source,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        String eventType,
        String oldStatus,
        String newStatus,
        String oldFlag,
        String newFlag,
        String newHolder
    ) {
        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setBusinessCaseId(businessCase.getId());
        event.setTriggerMessageInstanceId(source.getId());
        event.setEventType(eventType);
        event.setOldBillStatus(oldStatus);
        event.setNewBillStatus(newStatus);
        event.setOldCirculationFlag(oldFlag);
        event.setNewCirculationFlag(newFlag);
        event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setNewHolderParticipantCode(newHolder);
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("SYSTEM");
        event.setOperatorId("exchange-simulator");
        businessMapper.insertBillStateEvent(event);
    }

    /**
     * 解析本条上行报文的实际发送渠道，作为提示承兑的票据系统渠道。
     *
     * <p>实现要点：优先从报文头发送参与者解析实际办理渠道；静态机构、动态报备机构和
     * 业务渠道均可解析。发送方缺失或无法解析时才回退到报文体中的出票人渠道，不能
     * 把固定配置的机构 A 当成唯一发送方。
     *
     * @param source 已持久化的原始报文实例。
     * @param request 已解析的上行请求。
     *
     * @return 实际票据系统发送渠道。
     */
    private String applicantChannel(MessageRecord source, ParsedXmlMessage request) {
        String channel = tradeSupportService.channelForParticipant(
            source.getSenderParticipantCode()
        );
        if (channel == null || channel.trim().isEmpty()) {
            channel = request.getDrawerChannelCode();
        }
        return channel;
    }

    /**
     * 解析业务案例发起机构参与者代码。
     *
     * <p>实现要点：优先使用报文头发送参与者代码，缺失时按出票人渠道从静态配置解析；
     * 动态渠道没有静态配置时保留渠道代码，避免回退固定机构 A。
     *
     * @param source 已持久化的原始报文实例。
     * @param request 已解析的上行请求。
     *
     * @return 业务案例发起机构参与者代码。
     */
    private String initiatorParticipantCode(MessageRecord source, ParsedXmlMessage request) {
        String participantCode = source.getSenderParticipantCode();
        if (participantCode != null && !participantCode.trim().isEmpty()) {
            return participantCode;
        }
        SimulatorProperties.Participant participant =
            properties.findByChannelCode(request.getDrawerChannelCode());
        return participant == null
            ? request.getDrawerChannelCode()
            : participant.getParticipantCode();
    }

    /**
     * 按实际接收渠道确定下行逻辑方向。
     *
     * <p>实现要点：机构 A 映射为 `EX_TO_A`，外部报备渠道映射为 `EX_TO_EXT`，其余内部
     * 虚拟渠道映射为 `EX_TO_B`。这里只依据实际接收方，不假设票据系统固定为机构 A。
     *
     * @param receiverChannel 下行报文实际接收渠道。
     *
     * @return 逻辑方向代码。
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
     * 构造票交所下行传输头，补齐方向、报文编号、时间和原始机构信息。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param code 业务或协议结果代码。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param receiverChannel 接收报文的参与机构渠道代码。
     * @param originalSender originalsender字符串值，具体格式由对应协议字段约束。
     * @param originalReceiver originalreceiver字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回已补齐时间、方向和关联信息的传输报文头。
     */
    private TransportHeader outgoingExchangeHeader(
        String code,
        String messageId,
        String receiverChannel,
        String originalSender,
        String originalReceiver
    ) {
        return headerFactory.outgoing(
            code,
            messageId,
            properties.getExchangeChannelCode(),
            receiverChannel,
            originalSender,
            originalReceiver,
            "D"
        );
    }

    /**
     * 从票据主档的起止序号还原 12 位包含端点子票区间。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“subrangeOf”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String subrangeOf(BillRecord bill) {
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return "0";
        }
        return String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }

    /**
     * 把输入转换或比较为`toString`所需的规范形式，不产生额外业务写入。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String toString(java.math.BigDecimal value) {
        return value == null ? null : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }
}
