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
import lombok.Value;
import org.springframework.stereotype.Service;

/**
 * 生成确认、转发、票据详情、虚拟签收和最终应答的公共编排。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`messageMapper`、`messageRecorder`、`messageIdService`、`headerFactory`、`xmlWriter`、`outboxService`、`properties`；主要入口包括 `ApprovalOrchestrationService`、`openCase`、`generateReceiptConfirmation`、`generateReceiptConfirmationTo`、`generateForwardAndDetail`、`generateVirtualApproval`、`generateFailureConfirmation`、`transitionBill`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ApprovalOrchestrationService {
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final TradeSupportService tradeSupportService;
    private final Cim025Assembler cim025Assembler;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 `ApprovalOrchestrationService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“ApprovalOrchestrationService”处理的输入、统一业务时钟，测试可注入固定时间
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
     * @param tradeSupportService 交易公开报文协作者，同时用于解析实际票据系统渠道。
     * @param cim025Assembler 票据详情参与方和历史行为组装器。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“ApprovalOrchestrationService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public ApprovalOrchestrationService(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        TradeSupportService tradeSupportService,
        Cim025Assembler cim025Assembler,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.tradeSupportService = tradeSupportService;
        this.cim025Assembler = cim025Assembler;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 为需要确认或审批的业务创建统一业务案例。方法根据对手机构计算同机构标志，并保存发起方、对手方、当前步骤和根消息，形成后续 CIM003/CIM004/CIM025 的关联中心。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param businessType 票据业务类型或报文业务类别。
     * @param businessKey 业务key字符串值，具体格式由对应协议字段约束。
     * @param counterpartyChannelCode counterparty相关 CPES 渠道代码。
     *
     * @return 返回读取、创建或更新后的 `BusinessCaseRecord` 记录。
     */
    public BusinessCaseRecord openCase(
        MessageRecord source,
        String businessType,
        String businessKey,
        String counterpartyChannelCode
    ) {
        // 实际票据系统渠道可能不是配置中的机构 A；同机构标志按实际申请人判断。
        String applicantChannel = tradeSupportService.ticketSystemChannel(
            source,
            properties.getParticipantA().getChannelCode()
        );
        BusinessCaseRecord businessCase = new BusinessCaseRecord();
        businessCase.setBusinessType(businessType);
        businessCase.setBusinessStatus("APPLICATION_ACCEPTED");
        businessCase.setRootMessageInstanceId(source.getId());
        businessCase.setBusinessKey(businessKey);
        businessCase.setInitiatorParticipantCode(
            tradeSupportService.ticketSystemParticipantCode(
                source,
                properties.getParticipantA().getChannelCode()
            )
        );
        businessCase.setCounterpartyParticipantCode(participantCode(counterpartyChannelCode));
        businessCase.setSameParticipantFlag(
            applicantChannel.equals(counterpartyChannelCode) ? 1 : 0
        );
        businessCase.setCurrentStep("APPLICATION_ACCEPTED");
        businessMapper.insertBusinessCase(businessCase);
        source.setBusinessCaseId(businessCase.getId());
        return businessCase;
    }

    /**
     * 生成受理确认所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param counterpartyChannelCode counterparty相关 CPES 渠道代码。
     * @param note 业务处理说明或审批意见。
     */
    public void generateReceiptConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String counterpartyChannelCode,
        String note
    ) {
        String applicantChannel = tradeSupportService.ticketSystemChannel(
            source,
            properties.getParticipantA().getChannelCode()
        );
        generateReceiptConfirmationTo(
            source,
            request,
            applicantChannel,
            applicantChannel,
            counterpartyChannelCode,
            note
        );
    }

    /**
     * 生成受理确认至所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param receiverChannelCode receiver相关 CPES 渠道代码。
     * @param originalSenderChannelCode originalsender相关 CPES 渠道代码。
     * @param originalReceiverChannelCode originalreceiver相关 CPES 渠道代码。
     * @param note 业务处理说明或审批意见。
     */
    public void generateReceiptConfirmationTo(
        MessageRecord source,
        ParsedXmlMessage request,
        String receiverChannelCode,
        String originalSenderChannelCode,
        String originalReceiverChannelCode,
        String note
    ) {
        // 确认报文只表示原申请已受理，不代表转发报文或最终业务已经成功。
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xmlWriter.cim001(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getSuccessCode(),
                note,
                null
            ),
            outgoingExchangeHeader(
                "CIM.001.002",
                messageId,
                receiverChannelCode,
                originalSenderChannelCode,
                originalReceiverChannelCode
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            properties.getParticipantA().getChannelCode().equals(receiverChannelCode)
                ? "EX_TO_A"
                : (properties.isExternalCallbackChannel(receiverChannelCode)
                    ? "EX_TO_EXT" : "EX_TO_B"),
            "GENERATED"
        );
        if (properties.isExternalCallbackChannel(receiverChannelCode)) {
            outboxService.enqueueToA(confirmation, 1);
        }
    }

    /**
     * 生成 CIM003 业务转发和 CIM025 票据详情。同机构转发回 A，不同机构面向虚拟 B 留痕，并分别保存父子消息关系与待发送任务。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“generateForwardAndDetail”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“generateForwardAndDetail”处理的输入。
     * @param targetChannelCode target相关 CPES 渠道代码。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回 `ForwardMessages` 类型的处理结果。
     */
    public ForwardMessages generateForwardAndDetail(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        String targetChannelCode,
        boolean sameParticipant
    ) {
        // 转发报文携带原申请正文；票据详情单独下发，二者都参与 XSD 强校验。
        String forwardId = messageIdService.nextExchangeMessageId();
        boolean callback =
            properties.isExternalCallbackChannel(targetChannelCode);
        String forwardXml = xmlWriter.cim003(
            forwardId,
            LocalDateTime.now(clock),
            request.getMainBodyXml(),
            originalTag(source.getMessageCode()),
            !sameParticipant,
            bill.getPackageNo(),
            request.getSubrange(),
            request.getPackageAmount(),
            request.getStandardAmount(),
            bill.getBillType(),
            bill.getBillSource(),
            bill.getIssueDate(),
            bill.getDueDate(),
            Collections.<String, String>emptyMap()
        );
        // 转发报文头的原始发送方取本次申请的实际发送渠道，不使用固定机构 A。
        String applicantChannel = applicantChannel(
            source,
            properties.getParticipantA().getChannelCode()
        );
        TransportHeader forwardHeader = headerFactory.outgoing(
            "CIM.003.002",
            forwardId,
            properties.getExchangeChannelCode(),
            targetChannelCode,
            applicantChannel,
            targetChannelCode,
            "D"
        );
        MessageRecord forward = messageRecorder.recordGenerated(
            "CIM.003.002",
            forwardXml,
            forwardHeader,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(targetChannelCode),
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
            request.getPackageAmount(),
            request.getStandardAmount(),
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
        TransportHeader detailHeader = headerFactory.outgoing(
            "CIM.025.001",
            detailId,
            properties.getExchangeChannelCode(),
            targetChannelCode,
            applicantChannel,
            targetChannelCode,
            "D"
        );
        MessageRecord detail = messageRecorder.recordGenerated(
            "CIM.025.001",
            detailXml,
            detailHeader,
            source.getCorrelationId(),
            source.getId(),
            forward.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirectionTo(targetChannelCode),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(detail, 3);
        }
        return new ForwardMessages(forward, detail);
    }

    /**
     * 生成虚拟机构 B 的 CIM004 应答、票交所确认和返回机构 A 的最终结果，同时写入虚拟动作幂等键，确保自动审批可以审计且不会重复执行。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“generateVirtualApproval”处理的输入。
     * @param signerChannelCode 签收方相关 CPES 渠道代码。
     * @param signerParticipantIdentifier 签收方参与者相关主体识别代码。
     * @param actionType 虚拟动作类型。
     * @param idempotencyKey idempotencykey字符串值，具体格式由对应协议字段约束。
     * @param accepted 业务对手方是否接受当前申请。
     * @param successNote 成功note字符串值，具体格式由对应协议字段约束。
     * @param failureNote 失败note字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public VirtualApprovalResult generateVirtualApproval(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessCaseRecord businessCase,
        String signerChannelCode,
        String signerParticipantIdentifier,
        String actionType,
        String idempotencyKey,
        boolean accepted,
        String successNote,
        String failureNote
    ) {
        // 虚拟参与机构的应答按“应答方上行 CIM004 -> 票交所确认 -> 实际票据系统最终结果”留痕。
        String applicantChannel = tradeSupportService.ticketSystemChannel(
            source,
            properties.getParticipantA().getChannelCode()
        );
        String responseId = messageIdService.nextVirtualBMessageId();
        String responseXml = xmlWriter.cim004(
            responseId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            signerChannelCode,
            signerParticipantIdentifier,
            accepted ? "SU00" : "SU01",
            null,
            accepted ? successNote : failureNote,
            null,
            false
        );
        TransportHeader responseHeader = headerFactory.outgoing(
            "CIM.004.002",
            responseId,
            signerChannelCode,
            properties.getExchangeChannelCode(),
            applicantChannel,
            signerChannelCode,
            "U"
        );
        MessageRecord response = messageRecorder.recordGenerated(
            "CIM.004.002",
            responseXml,
            responseHeader,
            source.getCorrelationId(),
            source.getId(),
            null,
            businessCase.getId(),
            "VIRTUAL_B",
            "B_TO_EX",
            "COMPLETED"
        );

        String confirmationId = messageIdService.nextExchangeMessageId();
        String confirmationXml = xmlWriter.cim001(
            confirmationId,
            LocalDateTime.now(clock),
            response.getMessageId(),
            response.getMessageCreatedAt(),
            properties.getSuccessCode(),
            "虚拟参与机构应答报文已接收",
            null
        );
        TransportHeader confirmationHeader = headerFactory.outgoing(
            "CIM.001.002",
            confirmationId,
            properties.getExchangeChannelCode(),
            signerChannelCode,
            signerChannelCode,
            applicantChannel,
            "D"
        );
        messageRecorder.recordGenerated(
            "CIM.001.002",
            confirmationXml,
            confirmationHeader,
            source.getCorrelationId(),
            source.getId(),
            response.getId(),
            businessCase.getId(),
            "EXCHANGE",
            tradeSupportService.logicalDirectionTo(signerChannelCode),
            "COMPLETED"
        );

        String finalId = messageIdService.nextExchangeMessageId();
        String finalXml = xmlWriter.cim004(
            finalId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            signerChannelCode,
            signerParticipantIdentifier,
            accepted ? "SU00" : "SU01",
            null,
            accepted ? successNote : failureNote,
            null,
            true
        );
        TransportHeader finalHeader = headerFactory.outgoing(
            "CIM.004.002",
            finalId,
            properties.getExchangeChannelCode(),
            applicantChannel,
            applicantChannel,
            signerChannelCode,
            "D"
        );
        MessageRecord finalResponse = messageRecorder.recordGenerated(
            "CIM.004.002",
            finalXml,
            finalHeader,
            source.getCorrelationId(),
            source.getId(),
            response.getId(),
            businessCase.getId(),
            "EXCHANGE",
            tradeSupportService.logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(finalResponse, 4);
        businessMapper.insertVirtualAction(
            businessCase.getId(),
            actionType,
            participantCode(signerChannelCode),
            source.getId(),
            response.getId(),
            "AUTO",
            accepted ? "SUCCEEDED" : "REJECTED",
            idempotencyKey
        );
        return new VirtualApprovalResult(response, finalResponse);
    }

    /**
     * 生成失败确认所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param originalReceiverChannelCode originalreceiver相关 CPES 渠道代码。
     * @param reason 拒绝、失败或状态恢复原因。
     */
    public void generateFailureConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalReceiverChannelCode,
        String reason
    ) {
        // 失败回执必须回到失败报文的实际发送渠道；原接收方参数只用于报文头 OrigReceiver。
        String applicantChannel = tradeSupportService.ticketSystemChannel(
            source,
            properties.getParticipantA().getChannelCode()
        );
        String safeOriginalReceiver = originalReceiverChannelCode;
        if (safeOriginalReceiver == null || safeOriginalReceiver.trim().isEmpty()) {
            safeOriginalReceiver = properties.getExchangeChannelCode();
        }
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xmlWriter.cim001(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getFailureCode(),
                reason,
                null
            ),
            outgoingExchangeHeader(
                "CIM.001.002",
                messageId,
                applicantChannel,
                applicantChannel,
                safeOriginalReceiver
            ),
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
            resultCode(reason),
            properties.getFailureCode(),
            source.getBusinessCaseId()
        );
    }

    /**
     * 在同一事务中按乐观锁更新票据状态、流通标志、转让标记和当前持票人。更新成功后追加不可变状态事件；版本冲突表示业务已被其他请求推进。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“transitionBill”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“transitionBill”处理的输入。
     * @param newBillStatus new票据状态码。
     * @param newCirculationFlag newcirculation状态标志。
     * @param newTransferabilityMark newtransferability标记字符串值，具体格式由对应协议字段约束。
     * @param newHolderParticipantCode new持票人相关直接参与者代码。
     * @param newHolderParticipantIdentifier new持票人参与者相关主体识别代码。
     * @param newHolderChannelCode new持票人相关 CPES 渠道代码。
     * @param eventType 票据状态事件类型。
     * @param operatorId operator业务标识。
     */
    public void transitionBill(
        MessageRecord source,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        String newBillStatus,
        String newCirculationFlag,
        String newTransferabilityMark,
        String newHolderParticipantCode,
        String newHolderParticipantIdentifier,
        String newHolderChannelCode,
        String eventType,
        String operatorId
    ) {
        // 使用版本号做乐观锁，避免并发业务同时覆盖票据权属或状态。
        String oldBillStatus = bill.getBillStatus();
        String oldCirculationFlag = bill.getCirculationFlag();
        String oldHolder = bill.getCurrentHolderParticipantCode();
        int updated = businessMapper.updateBillState(
            bill.getId(),
            newBillStatus,
            newCirculationFlag,
            newTransferabilityMark,
            newHolderParticipantCode,
            newHolderParticipantIdentifier,
            newHolderChannelCode,
            bill.getVersionNo()
        );
        if (updated != 1) {
            throw new IllegalStateException("票据状态并发更新失败：" + bill.getPackageNo());
        }
        bill.setBillStatus(newBillStatus);
        bill.setCirculationFlag(newCirculationFlag);
        bill.setTransferabilityMark(newTransferabilityMark);
        bill.setCurrentHolderParticipantCode(newHolderParticipantCode);
        bill.setCurrentHolderParticipantIdentifier(newHolderParticipantIdentifier);
        bill.setCurrentHolderChannelCode(newHolderChannelCode);
        bill.setVersionNo(bill.getVersionNo() + 1);

        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setBusinessCaseId(businessCase == null ? null : businessCase.getId());
        event.setTriggerMessageInstanceId(source == null ? null : source.getId());
        event.setEventType(eventType);
        event.setOldBillStatus(oldBillStatus);
        event.setNewBillStatus(newBillStatus);
        event.setOldCirculationFlag(oldCirculationFlag);
        event.setNewCirculationFlag(newCirculationFlag);
        event.setOldHolderParticipantCode(oldHolder);
        event.setNewHolderParticipantCode(newHolderParticipantCode);
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("SYSTEM");
        event.setOperatorId(operatorId);
        businessMapper.insertBillStateEvent(event);
    }

    /**
     * 更新`Processed`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param status 需要写入或查询的业务状态。
     * @param processingResultCode 处理中结果代码字符串值，具体格式由对应协议字段约束。
     * @param externalResultCode external结果代码字符串值，具体格式由对应协议字段约束。
     */
    public void markProcessed(
        MessageRecord source,
        String status,
        String processingResultCode,
        String externalResultCode
    ) {
        messageMapper.markProcessed(
            source.getId(),
            status,
            processingResultCode,
            externalResultCode,
            source.getBusinessCaseId()
        );
    }

    /**
     * 更新业务案例相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“updateBusinessCase”处理的输入。
     * @param status 需要写入或查询的业务状态。
     * @param step step字符串值，具体格式由对应协议字段约束。
     */
    public void updateBusinessCase(
        BusinessCaseRecord businessCase,
        String status,
        String step
    ) {
        businessMapper.updateBusinessCaseStatus(businessCase.getId(), status, step);
    }

    /**
     * 解析实际票据系统发送渠道，供各业务处理器统一路由确认和最终结果。
     *
     * <p>实现要点：先从报文头发送参与者解析；无法解析时才使用调用方提供的业务渠道
     * 回退值，避免把固定机构 A 当成唯一申请人。
     *
     * @param source 已持久化的上行报文实例。
     * @param fallbackChannel 发送方不可解析时的业务回退渠道。
     *
     * @return 实际票据系统渠道。
     */
    public String applicantChannel(MessageRecord source, String fallbackChannel) {
        return tradeSupportService.ticketSystemChannel(source, fallbackChannel);
    }

    /**
     * 解析实际票据系统参与者代码。
     *
     * <p>实现要点：优先使用报文头已解析的发送参与者代码；缺失时按回退渠道查询
     * 静态机构配置，不把固定机构 A 作为唯一发起方。
     *
     * @param source 已持久化的上行报文实例。
     * @param fallbackChannel 发送方不可解析时的业务回退渠道。
     *
     * @return 实际票据系统参与者代码或渠道代码。
     */
    public String applicantParticipantCode(MessageRecord source, String fallbackChannel) {
        return tradeSupportService.ticketSystemParticipantCode(source, fallbackChannel);
    }

    /**
     * 按实际接收渠道返回逻辑方向。
     *
     * <p>实现要点：接收方为机构 A 时返回 `EX_TO_A`，外部报备渠道返回 `EX_TO_EXT`，
     * 其余内部虚拟渠道返回 `EX_TO_B`。
     *
     * @param receiverChannel 实际接收渠道。
     *
     * @return 逻辑方向代码。
     */
    public String logicalDirectionTo(String receiverChannel) {
        return tradeSupportService.logicalDirectionTo(receiverChannel);
    }

    /**
     * 将渠道代码解析为配置中的机构参与者代码。
     *
     * <p>实现要点：依次匹配机构 A、机构 B 和票交所；未命中静态配置时保留渠道代码本身，
     * 以兼容动态报备渠道。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 参与者代码或原渠道代码。
     */
    /**
     * 按票据包号和子票区间精确加行锁读取票据主档，兼容拆包子票与整包标识 0。
     *
     * @param packageNo 票据包号。
     * @param subrange 子票区间（如 `000000000001,000000050000` 或 `0`）。
     * @return 加行锁后的票据记录；不存在时返回 null。
     */
    public BillRecord lockBillByPackageAndSubrange(String packageNo, String subrange) {
        if (packageNo == null || packageNo.trim().isEmpty()) {
            return null;
        }
        if (subrange != null && subrange.contains(",")) {
            String[] parts = subrange.split(",");
            if (parts.length == 2) {
                try {
                    long start = Long.parseLong(parts[0].trim());
                    long end = Long.parseLong(parts[1].trim());
                    BillRecord exact = businessMapper.findBillForUpdateByPackageAndRange(
                        packageNo,
                        start,
                        end
                    );
                    if (exact != null) {
                        return exact;
                    }
                } catch (NumberFormatException ignored) {
                    // 格式非法交由后续业务校验返回标准错误码。
                }
            }
        }
        return businessMapper.findBillForUpdate(packageNo);
    }

    /**
     * 优先按票据主键加行锁读取票据，主键为空时回退按包号加行锁读取。
     *
     * @param billId 票据主键，可为空。
     * @param packageNo 票据包号。
     * @return 加行锁后的票据记录；不存在时返回 null。
     */
    public BillRecord lockBillByIdOrPackage(Long billId, String packageNo) {
        if (billId != null) {
            BillRecord byId = businessMapper.findBillForUpdateById(billId);
            if (byId != null) {
                return byId;
            }
        }
        return businessMapper.findBillForUpdate(packageNo);
    }

    public String participantCode(String channelCode) {
        return tradeSupportService.participantCodeForChannel(channelCode);
    }

    /**
     * 将配置中的参与者代码还原为实际业务办理渠道。
     *
     * <p>实现要点：机构 A、机构 B 和静态虚拟对手按配置反查；动态报备渠道在消息记录中
     * 通常直接保存渠道代码，因此未命中静态配置时原值返回，不回退虚拟机构 B。
     *
     * @param participantCode 参与者代码或动态渠道代码。
     *
     * @return 返回实际办理渠道代码；空值返回 null。
     */
    public String channelCode(String participantCode) {
        if (participantCode == null || participantCode.trim().isEmpty()) {
            return null;
        }
        if (properties.getParticipantA().getParticipantCode().equals(participantCode)) {
            return properties.getParticipantA().getChannelCode();
        }
        if (properties.getParticipantB().getParticipantCode().equals(participantCode)) {
            return properties.getParticipantB().getChannelCode();
        }
        SimulatorProperties.Participant participant =
            properties.findByParticipantCode(participantCode);
        return participant == null
            ? participantCode
            : participant.getChannelCode();
    }

    /**
     * 判断`isParticipantA`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    public boolean isParticipantA(String channelCode) {
        return properties.getParticipantA().getChannelCode().equals(channelCode);
    }

    /**
     * 从仿真机构配置读取并返回`autoAcceptEnabled`，用于同机构/虚拟机构路由。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    public boolean autoAcceptEnabled() {
        return properties.isEndorsementAutoAccept();
    }

    /**
     * 从仿真机构配置读取并返回`exchangeParticipantCode`，用于同机构/虚拟机构路由。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String exchangeParticipantCode() {
        return properties.getExchangeParticipantCode();
    }

    /**
     * 从仿真机构配置读取并返回`participantBChannelCode`，用于同机构/虚拟机构路由。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String participantBChannelCode() {
        return properties.getParticipantB().getChannelCode();
    }

    /**
     * 从仿真机构配置读取并返回`participantBIdentifier`，用于同机构/虚拟机构路由。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String participantBIdentifier() {
        return properties.getParticipantB().getParticipantCode();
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
     * 根据业务报文编号确定应答中需要引用的原始报文节点名称。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String originalTag(String messageCode) {
        String[] parts = messageCode.split("\\.");
        return parts.length >= 2 ? parts[0] + parts[1] : messageCode.replace(".", "");
    }

    /**
     * 根据业务拒绝原因选择成功、失败或拒绝结果码。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String resultCode(String reason) {
        if (reason == null || reason.isEmpty()) {
            return "BUSINESS_REJECTED";
        }
        int separator = reason.indexOf(':');
        String code = separator < 0 ? reason : reason.substring(0, separator);
        return code.length() <= 32 ? code : code.substring(0, 32);
    }

    /**
     * `ApprovalOrchestrationService` 的内嵌 `ForwardMessages` 类型，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
     * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 内部辅助方法。
     * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
     */
    @Value
    public static class ForwardMessages {
        MessageRecord forward;
        MessageRecord detail;
    }

    /**
     * `ApprovalOrchestrationService` 的内嵌 `VirtualApprovalResult` 处理结果，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
     * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 内部辅助方法。
     * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
     */
    @Value
    public static class VirtualApprovalResult {
        MessageRecord virtualResponse;
        MessageRecord finalResponse;
    }
}
