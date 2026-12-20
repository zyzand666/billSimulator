package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * 待办查询、人工同意、拒绝和撤销操作。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `simulationMapper`、`businessMapper`、`messageMapper`、`inboundMessageService`、`messageIdService`、`headerFactory`、`headerCodec`、`xmlWriter`；主要入口包括 `ManualApprovalService`、`pending`、`decide`、`cancel`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ManualApprovalService {
    private final SimulationMapper simulationMapper;
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final InboundMessageService inboundMessageService;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final SimulatorXmlWriter xmlWriter;
    private final SimulatorProperties properties;
    private final TradeSupportService tradeSupportService;
    private final TradeCounterpartyService tradeCounterpartyService;
    private final TradeClickResponseService tradeClickResponseService;
    private final RediscountService rediscountService;
    private final Clock clock;

    /**
     * 构造 `ManualApprovalService` 并保存运行期协作者。注入内容包括：simulation持久化接口，用于读取或写入相关表、业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、inbound报文业务组件，用于完成对应的校验、编排或持久化、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、XML 报文体生成组件，按 XSD 顺序构造字段、properties对象，类型为 `SimulatorProperties`，作为“ManualApprovalService”处理的输入、交易counterparty业务组件，用于完成对应的校验、编排或持久化、交易点击成交应答业务组件，用于完成对应的校验、编排或持久化、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“ManualApprovalService”处理的输入。
     * @param tradeSupportService 交易公开报文协作者，同时用于解析实际票据系统渠道。
     * @param tradeCounterpartyService 交易counterparty业务组件，用于完成对应的校验、编排或持久化。
     * @param tradeClickResponseService 交易点击成交应答业务组件，用于完成对应的校验、编排或持久化。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public ManualApprovalService(
        SimulationMapper simulationMapper,
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        InboundMessageService inboundMessageService,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        SimulatorXmlWriter xmlWriter,
        SimulatorProperties properties,
        TradeSupportService tradeSupportService,
        TradeCounterpartyService tradeCounterpartyService,
        TradeClickResponseService tradeClickResponseService,
        @Lazy RediscountService rediscountService,
        Clock clock
    ) {
        this.simulationMapper = simulationMapper;
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.inboundMessageService = inboundMessageService;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.xmlWriter = xmlWriter;
        this.properties = properties;
        this.tradeSupportService = tradeSupportService;
        this.tradeCounterpartyService = tradeCounterpartyService;
        this.tradeClickResponseService = tradeClickResponseService;
        this.rediscountService = rediscountService;
        this.clock = clock;
    }

    /**
     * 查询当前待人工处理的审批任务，并组装管理端所需的业务摘要。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<Map<String, Object>> pending() {
        return simulationMapper.findPendingApprovals();
    }

    /**
     * 统计当前待人工处理的审批任务总数（纯索引计数，供全局侧栏红标使用）。
     *
     * @return 待审批任务总数。
     */
    public long pendingCount() {
        return Math.max(0L, simulationMapper.countPendingApprovals());
    }

    /**
     * 应用人工审批决定，完成待办、业务案例和票据状态的后续推进。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param taskId 人工审批待办标识。
     * @param accepted 业务对手方是否接受当前申请。
     * @param note 业务处理说明或审批意见。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult decide(Long taskId, boolean accepted, String note) {
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskById(taskId);
        if (task == null) {
            throw new BusinessValidationException("APPROVAL_TASK_NOT_FOUND", "审批待办不存在");
        }
        String originalStatus = task.getActionStatus();
        if (!"PENDING".equals(originalStatus)
            && !"SCHEDULED".equals(originalStatus)
            && !"WAITING_RESPONSE".equals(originalStatus)) {
            throw new BusinessValidationException("APPROVAL_TASK_CLOSED", "审批待办已处理");
        }
        // 原子抢占任务状态，防止多人同时点击审批或与定时调度并发重复发送应答报文。
        if (simulationMapper.claimManualApprovalTask(taskId) != 1) {
            throw new BusinessValidationException("APPROVAL_TASK_CLOSED", "审批待办已处理或正在处理中");
        }
        try {
            return executeClaimedDecision(task, accepted, note);
        } catch (RuntimeException exception) {
            ApprovalTaskRecord current = simulationMapper.findApprovalTaskById(taskId);
            if (current != null && "EXECUTING".equals(current.getActionStatus())) {
                simulationMapper.updateApprovalTaskStatus(taskId, originalStatus, exception.getMessage());
            }
            throw exception;
        }
    }

    /**
     * 执行已由定时调度原子抢占为 `EXECUTING` 的延迟审批待办。
     *
     * <p>实现要点：只接受已被 `ApprovalTaskScheduler` 抢占为 `EXECUTING` 的任务，
     * 避免原 `decide` 方法因 `EXECUTING` 被误判为已关闭而失败。
     *
     * @param taskId 人工审批待办标识。
     * @param accepted 业务对手方是否接受当前申请。
     * @param note 业务处理说明或审批意见。
     *
     * @return 返回本次处理的统一结果。
     */
    public InboundResult decideScheduled(Long taskId, boolean accepted, String note) {
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskById(taskId);
        if (task == null) {
            throw new BusinessValidationException("APPROVAL_TASK_NOT_FOUND", "审批待办不存在");
        }
        if (!"EXECUTING".equals(task.getActionStatus())) {
            throw new BusinessValidationException("APPROVAL_TASK_CLOSED", "审批待办已处理");
        }
        return executeClaimedDecision(task, accepted, note);
    }

    /**
     * 对已抢占的待办生成并投递对手方应答报文。
     *
     * @param task 已抢占的审批待办记录。
     * @param accepted 是否同意。
     * @param note 审批备注。
     *
     * @return 统一入站处理结果。
     */
    private InboundResult executeClaimedDecision(
        ApprovalTaskRecord task,
        boolean accepted,
        String note
    ) {
        MessageRecord application =
            messageMapper.findById(task.getApplicationMessageInstanceId());
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseById(task.getBusinessCaseId());
        if (application == null || businessCase == null) {
            throw new BusinessValidationException("APPROVAL_CONTEXT_MISSING", "审批业务上下文不完整");
        }
        if ("TRADE_QUOTE".equals(businessCase.getBusinessType())
            || "TRADE_REPO_PLEDGE".equals(businessCase.getBusinessType())
            || "TRADE_REPO_BUYOUT".equals(businessCase.getBusinessType())) {
            return tradeCounterpartyService.respond(application, businessCase, accepted);
        }
        if ("TRADE_CLICK".equals(businessCase.getBusinessType())) {
            return tradeClickResponseService.manualResponse(
                application,
                businessCase,
                accepted
            );
        }
        if ("REDISCOUNT_PLEDGE".equals(businessCase.getBusinessType())
            || "REDISCOUNT_BUYOUT".equals(businessCase.getBusinessType())) {
            return rediscountService.decideApprovalTask(
                task,
                application,
                businessCase,
                accepted,
                note
            );
        }

        boolean sameParticipant = businessCase.getSameParticipantFlag() != null
            && businessCase.getSameParticipantFlag() == 1;
        String applicantChannel = tradeSupportService.channelForParticipant(
            businessCase.getInitiatorParticipantCode()
        );
        if (applicantChannel == null || applicantChannel.trim().isEmpty()) {
            applicantChannel = properties.getParticipantA().getChannelCode();
        }
        // 待签收方是业务案例的对手机构，可能是机构 B，也可能是 100596 这类动态报备渠道。
        // 固定用机构 B 签名会让 CIM004 因“签收机构与待办任务不匹配”被拒，待办永远关不掉。
        String signerChannel;
        String signerIdentifier;
        String responseId;
        if (sameParticipant) {
            signerChannel = applicantChannel;
            signerIdentifier = businessCase.getInitiatorParticipantCode();
            // 同机构签收按实际渠道发号；机构 A 继续使用原有号段，避免与既有报文标识冲突。
            responseId = properties.getParticipantA().getChannelCode().equals(signerChannel)
                ? messageIdService.nextParticipantAMessageId()
                : messageIdService.nextChannelMessageId(
                    signerChannel,
                    signerIdentifier
                );
        } else {
            signerIdentifier = businessCase.getCounterpartyParticipantCode();
            signerChannel = tradeSupportService.channelForParticipant(
                signerIdentifier
            );
            if (signerChannel == null || signerChannel.trim().isEmpty()) {
                signerChannel = properties.getParticipantB().getChannelCode();
                signerIdentifier = properties.getParticipantB().getParticipantCode();
            }
            // 机构 B 继续沿用既有号段，其他渠道按渠道独立号段发号，避免与机构 B 的报文标识冲突。
            responseId = properties.getParticipantB().getParticipantCode().equals(
                signerIdentifier
            )
                ? messageIdService.nextVirtualBMessageId()
                : messageIdService.nextChannelMessageId(
                    signerChannel,
                    signerIdentifier
                );
        }
        String safeNote = note == null || note.trim().isEmpty()
            ? (accepted ? "人工同意签收" : "人工拒绝签收")
            : note.trim();

        String body = xmlWriter.cim004(
            responseId,
            LocalDateTime.now(clock),
            application.getMessageId(),
            application.getMessageCreatedAt(),
            signerChannel,
            signerIdentifier,
            accepted ? "SU00" : "SU01",
            null,
            safeNote,
            null,
            false
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.004.002",
            responseId,
            signerChannel,
            properties.getExchangeChannelCode(),
            applicantChannel,
            signerChannel,
            "U"
        );
        byte[] payload = headerCodec.assemble(
            header,
            body.getBytes(StandardCharsets.UTF_8)
        );
        return inboundMessageService.handle(payload);
    }

    /**
     * 判断撤销条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param taskId 人工审批待办标识。
     * @param note 业务处理说明或审批意见。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult cancel(Long taskId, String note) {
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskById(taskId);
        if (task == null) {
            throw new BusinessValidationException("APPROVAL_TASK_NOT_FOUND", "审批待办不存在");
        }
        MessageRecord application =
            messageMapper.findById(task.getApplicationMessageInstanceId());
        if (application == null) {
            throw new BusinessValidationException("APPROVAL_CONTEXT_MISSING", "审批业务上下文不完整");
        }
        String applicantChannel = tradeSupportService.channelForParticipant(
            application.getSenderParticipantCode()
        );
        if (applicantChannel == null || applicantChannel.trim().isEmpty()) {
            applicantChannel = properties.getParticipantA().getChannelCode();
        }
        String cancellationId = messageIdService.nextChannelMessageId(
            applicantChannel,
            application.getSenderParticipantCode()
        );
        String safeNote = note == null || note.trim().isEmpty()
            ? "申请撤销待签收业务"
            : note.trim();
        String body = xmlWriter.cim002(
            cancellationId,
            LocalDateTime.now(clock),
            application.getMessageId(),
            application.getMessageCreatedAt(),
            applicantChannel,
            application.getSenderParticipantCode(),
            safeNote
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.002.002",
            cancellationId,
            applicantChannel,
            properties.getExchangeChannelCode(),
            applicantChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        byte[] payload = headerCodec.assemble(
            header,
            body.getBytes(StandardCharsets.UTF_8)
        );
        return inboundMessageService.handle(payload);
    }
}
