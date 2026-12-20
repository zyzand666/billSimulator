package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.CancellationRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.CancellationMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 待签收业务撤销及票据状态恢复。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `messageMapper`、`businessMapper`、`simulationMapper`、`messageRecorder`、`messageIdService`、`headerFactory`、`xmlWriter`、`outboxService`；主要入口包括 `Cim002CancelService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class Cim002CancelService implements MessageHandler {
    private static final String CANCEL_TYPE_CIM002 = "CIM002";

    private final MessageMapper messageMapper;
    private final BusinessMapper businessMapper;
    private final SimulationMapper simulationMapper;
    private final CancellationMapper cancellationMapper;
    private final BusinessDateProvider businessDateProvider;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final Cim004ResponseService responseService;
    private final ApprovalOrchestrationService orchestrationService;
    private final DownlinkManagementService downlinkService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 `Cim002CancelService` 并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param cancellationMapper 撤销业务台账持久化接口，用于登记通用业务撤销结果。
     * @param businessDateProvider 票交所业务日期提供器。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param responseService 应答业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param downlinkService downlink业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“Cim002CancelService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public Cim002CancelService(
        MessageMapper messageMapper,
        BusinessMapper businessMapper,
        SimulationMapper simulationMapper,
        CancellationMapper cancellationMapper,
        BusinessDateProvider businessDateProvider,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        Cim004ResponseService responseService,
        ApprovalOrchestrationService orchestrationService,
        DownlinkManagementService downlinkService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.messageMapper = messageMapper;
        this.businessMapper = businessMapper;
        this.simulationMapper = simulationMapper;
        this.cancellationMapper = cancellationMapper;
        this.businessDateProvider = businessDateProvider;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.responseService = responseService;
        this.orchestrationService = orchestrationService;
        this.downlinkService = downlinkService;
        this.properties = properties;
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
        return "CIM.002.002".equals(messageCode);
    }

    /**
     * 处理业务撤销报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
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
        MessageRecord application = messageMapper.findByMessageId(request.getOriginalMessageId());
        if (application == null || application.getBusinessCaseId() == null) {
            return reject(
                source,
                request,
                application,
                null,
                null,
                "CIM002_APPLICATION_NOT_FOUND",
                "原业务申请不存在"
            );
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(application.getBusinessCaseId());
        boolean cancellableStatus = businessCase != null
            && ("ACCEPTANCE_PENDING".equals(businessCase.getBusinessStatus())
                || "WAIT_EXTERNAL_RESPONSE".equals(businessCase.getBusinessStatus())
                || "RECOURSE_NOTIFIED".equals(businessCase.getBusinessStatus()));
        if (!cancellableStatus) {
            return reject(
                source,
                request,
                application,
                businessCase,
                null,
                "CIM002_STATUS_INVALID",
                "原业务不处于可撤销状态"
            );
        }
        if (!isCancellableBusinessType(businessCase.getBusinessType())) {
            return reject(
                source,
                request,
                application,
                businessCase,
                null,
                "CIM002_BUSINESS_TYPE_INVALID",
                "当前业务类型不支持通过 CIM.002 撤销"
            );
        }
        if (source.getSenderParticipantCode() == null
            || !source.getSenderParticipantCode()
                .equals(application.getSenderParticipantCode())) {
            return reject(
                source,
                request,
                application,
                businessCase,
                null,
                "CANCEL_APPLICANT_INVALID",
                "仅原申请机构可以撤销"
            );
        }
        if (request.getApplicantChannelCode() != null
            && !request.getApplicantChannelCode().equals(source.getSenderChannelCode())) {
            return reject(
                source,
                request,
                application,
                businessCase,
                null,
                "CIM002_CHANNEL_MISMATCH",
                "撤销申请人渠道与传输发送渠道不一致"
            );
        }
        BillRecord bill = responseService.lockTargetBill(
            businessCase,
            application.getBusinessPackageNo()
        );
        if (bill == null) {
            return reject(
                source,
                request,
                application,
                businessCase,
                null,
                "CANCEL_BILL_NOT_FOUND",
                "原业务关联票据不存在"
            );
        }

        Long rootMessageId = application.getRootMessageId() == null
            ? application.getId()
            : application.getRootMessageId();
        messageMapper.associateConversation(
            source.getId(),
            application.getCorrelationId(),
            rootMessageId,
            businessCase.getId()
        );
        source.setCorrelationId(application.getCorrelationId());
        source.setRootMessageId(rootMessageId);
        source.setBusinessCaseId(businessCase.getId());

        String oldBillStatus = bill.getBillStatus();
        String resultCode = responseService.cancelPendingBusiness(
            source,
            request,
            application,
            bill,
            businessCase
        );
        BillRecord restoredBill = businessMapper.findBillById(bill.getId());
        String newBillStatus =
            restoredBill == null ? oldBillStatus : restoredBill.getBillStatus();
        downlinkService.cancelPlansForBusinessContext(
            businessCase.getId(),
            application.getRootMessageId() == null
                ? application.getId()
                : application.getRootMessageId(),
            "通用业务撤销：" + request.getOriginalMessageId()
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            "CANCELED",
            resultCode
        );
        messageMapper.markProcessed(
            application.getId(),
            "CANCELED",
            resultCode,
            properties.getRejectCode(),
            businessCase.getId()
        );
        messageMapper.markProcessed(
            source.getId(),
            "CANCELED",
            resultCode,
            properties.getSuccessCode(),
            businessCase.getId()
        );
        ApprovalTaskRecord task =
            simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        if (task != null) {
            simulationMapper.completeApprovalTask(task.getId(), "CANCELED", null);
        }
        recordCancellation(
            source,
            request,
            application,
            businessCase,
            bill,
            "SUCCEEDED",
            resultCode,
            "通用业务撤销成功",
            oldBillStatus,
            newBillStatus
        );
        generateConfirmation(source, request);
        generateCancellationForward(source, application, businessCase);
        return resultCode;
    }

    /**
     * 判断业务类型是否允许通过 CIM.002 通用业务撤销。
     *
     * @param businessType 业务案例类型。
     * @return 允许撤销时返回 true。
     */
    private boolean isCancellableBusinessType(String businessType) {
        return "ACCEPTANCE".equals(businessType)
            || "COLLECTION".equals(businessType)
            || "GUARANTEE".equals(businessType)
            || "PLEDGE".equals(businessType)
            || "PLEDGE_RELEASE".equals(businessType)
            || "ENDORSEMENT".equals(businessType)
            || "DISCOUNT".equals(businessType)
            || "DISCOUNT_REDEMPTION".equals(businessType)
            || "PROMPT_PAYMENT".equals(businessType)
            || "TRANSFERABILITY_REVOKE".equals(businessType)
            || "RECOURSE".equals(businessType);
    }

    /**
     * 向原业务申请接收方转发通用业务撤销报文。
     *
     * <p>规范要求撤销成功后除向撤销申请人返回 CIM.001 确认外，还要向原申请接收方
     * 转发 CIM.002；内部虚拟渠道只留痕，外部报备渠道进入 Outbox。
     *
     * @param source 本次撤销报文。
     * @param application 原业务申请报文。
     * @param businessCase 原业务案例。
     */
    private void generateCancellationForward(
        MessageRecord source,
        MessageRecord application,
        BusinessCaseRecord businessCase
    ) {
        String receiverChannel = responseService.expectedSignerChannel(businessCase, application);
        if (receiverChannel == null
            || receiverChannel.trim().isEmpty()
            || properties.getExchangeChannelCode().equals(receiverChannel)) {
            return;
        }
        String applicantChannel = application.getSenderChannelCode();
        if (applicantChannel == null
            || applicantChannel.trim().isEmpty()
            || application.getSenderParticipantCode() == null) {
            return;
        }
        String forwardId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim002(
            forwardId,
            LocalDateTime.now(clock),
            application.getMessageId(),
            application.getMessageCreatedAt(),
            applicantChannel,
            application.getSenderParticipantCode(),
            "原业务申请已撤销",
            true
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.002.002",
            forwardId,
            properties.getExchangeChannelCode(),
            receiverChannel,
            applicantChannel,
            receiverChannel,
            "D"
        );
        boolean callback = properties.isExternalCallbackChannel(receiverChannel);
        MessageRecord forward = messageRecorder.recordGenerated(
            "CIM.002.002",
            xml,
            header,
            source.getCorrelationId(),
            application.getId(),
            source.getId(),
            businessCase.getId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(receiverChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(forward, 8);
        }
    }

    /**
     * 生成确认所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void generateConfirmation(MessageRecord source, ParsedXmlMessage request) {
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            properties.getParticipantA().getChannelCode()
        );
        String confirmationId = messageIdService.nextExchangeMessageId();
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xmlWriter.cim001(
                confirmationId,
                LocalDateTime.now(clock),
                source.getMessageId(),
                source.getMessageCreatedAt(),
                properties.getSuccessCode(),
                "业务撤销成功",
                null
            ),
            headerFactory.outgoing(
                "CIM.001.002",
                confirmationId,
                properties.getExchangeChannelCode(),
                applicantChannel,
                applicantChannel,
                applicantChannel,
                "D"
            ),
            source.getCorrelationId(),
            source.getRootMessageId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 7);
    }

    /**
     * 处理通用业务撤销的拒绝分支，同时在撤销台账中留痕，便于在撤销业务页面追踪失败原因。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param application 被撤销的原业务申请报文，可能为空。
     * @param businessCase 关联的业务案例，可能为空。
     * @param bill 关联的票据记录，可能为空。
     * @param reasonCode 稳定的拒收原因码。
     * @param reason 可读拒收说明。
     *
     * @return 返回规范化后的拒绝结果字符串。
     */
    private String reject(
        MessageRecord source,
        ParsedXmlMessage request,
        MessageRecord application,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        String reasonCode,
        String reason
    ) {
        String currentStatus = bill == null ? null : bill.getBillStatus();
        recordCancellation(
            source,
            request,
            application,
            businessCase,
            bill,
            "REJECTED",
            reasonCode,
            reason,
            currentStatus,
            currentStatus
        );
        orchestrationService.generateFailureConfirmation(
            source,
            request,
            orchestrationService.applicantChannel(
                source,
                properties.getParticipantA().getChannelCode()
            ),
            "CANCEL_REJECTED: " + reason
        );
        return "rejected: " + reason;
    }

    /**
     * 将 CIM.002 通用业务撤销的处理结果写入 `sim_cancellation` 台账。
     */
    private void recordCancellation(
        MessageRecord source,
        ParsedXmlMessage request,
        MessageRecord application,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        String status,
        String reasonCode,
        String reasonText,
        String oldBillStatus,
        String newBillStatus
    ) {
        CancellationRecord record = new CancellationRecord();
        record.setCancelType(CANCEL_TYPE_CIM002);
        record.setBusinessCaseId(businessCase == null ? null : businessCase.getId());
        record.setTargetMessageInstanceId(application == null ? null : application.getId());
        record.setCancelMessageInstanceId(source.getId());
        record.setBillId(bill == null ? null : bill.getId());
        String packageNo = bill != null
            ? bill.getPackageNo()
            : (application != null && application.getBusinessPackageNo() != null
                ? application.getBusinessPackageNo()
                : (request == null ? null : request.getPackageNo()));
        record.setPackageNo(packageNo);
        record.setBusinessDate(businessDateProvider.currentDate());
        record.setStatus(status);
        record.setReasonCode(reasonCode);
        record.setReasonText(reasonText);
        record.setOldBillStatus(oldBillStatus);
        record.setNewBillStatus(newBillStatus);
        record.setCompletedAt(LocalDateTime.now(clock));
        cancellationMapper.insert(record);
    }
}
