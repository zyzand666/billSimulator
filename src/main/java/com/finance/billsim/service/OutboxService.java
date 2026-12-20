package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.DownlinkPlanRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 将生成报文事务性加入外部票据系统统一下行队列。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `outboxMapper`、`downlinkMapper`、`properties`、`clock`、`getOrCreatePlan`、`successorPlanKey`、`planIdempotencyKey`、`rootMessageId`；主要入口包括 `OutboxService`、`enqueueToA`、`enqueueToA`、`enqueueToA`。历史方法名 `enqueueToA` 保留兼容，实际目标取生成报文的接收参与机构。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class OutboxService {
    private final OutboxMapper outboxMapper;
    private final DownlinkMapper downlinkMapper;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;
    private DownlinkSmartRoutingService smartRoutingService;
    private BusinessMapper businessMapper;
    private MessageMapper messageMapper;

    @Autowired(required = false)
    public void setSmartRoutingService(DownlinkSmartRoutingService smartRoutingService) {
        this.smartRoutingService = smartRoutingService;
    }

    @Autowired(required = false)
    public void setBusinessMapper(BusinessMapper businessMapper) {
        this.businessMapper = businessMapper;
    }

    @Autowired(required = false)
    public void setMessageMapper(MessageMapper messageMapper) {
        this.messageMapper = messageMapper;
    }

    /**
     * 构造 `OutboxService` 并保存运行期协作者。
     *
     * @param outboxMapper 待发送箱持久化接口，用于读取或写入相关表。
     * @param downlinkMapper downlink持久化接口，用于读取或写入相关表。
     * @param properties properties对象，类型为 `SimulatorProperties`。
     * @param endpointPolicy 运行时下行回调路由策略。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public OutboxService(
        OutboxMapper outboxMapper,
        DownlinkMapper downlinkMapper,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.outboxMapper = outboxMapper;
        this.downlinkMapper = downlinkMapper;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 发送或登记`A`，并保留投递状态、关联消息和失败信息。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param message 待处理或解析的报文对象。
     * @param sequence sequence数值，用于方法中的计数、序号或状态判断。
     *
     * @return 返回读取、创建或更新后的 `OutboxRecord` 记录。
     */
    @Transactional
    public OutboxRecord enqueueToA(MessageRecord message, int sequence) {
        return enqueueToA(
            message,
            sequence,
            LocalDateTime.now(clock),
            null,
            taskTypeFor(message.getMessageCode()),
            100,
            "IMMEDIATE"
        );
    }

    /**
     * 发送或登记`A`，并保留投递状态、关联消息和失败信息。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param message 待处理或解析的报文对象。
     * @param sequence sequence数值，用于方法中的计数、序号或状态判断。
     * @param scheduledAt scheduledat业务时间。
     *
     * @return 返回读取、创建或更新后的 `OutboxRecord` 记录。
     */
    @Transactional
    public OutboxRecord enqueueToA(
        MessageRecord message,
        int sequence,
        LocalDateTime scheduledAt
    ) {
        return enqueueToA(
            message,
            sequence,
            scheduledAt,
            null,
            taskTypeFor(message.getMessageCode()),
            100,
            "DELAYED"
        );
    }

    /**
     * 发送或登记`A`，并保留投递状态、关联消息和失败信息。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param message 待处理或解析的报文对象。
     * @param sequence sequence数值，用于方法中的计数、序号或状态判断。
     * @param scheduledAt scheduledat业务时间。
     * @param dependsOnOutboxId dependson待发送箱业务标识。
     * @param taskType 任务类型代码。
     * @param priority priority数值，用于方法中的计数、序号或状态判断。
     * @param planType plan类型代码。
     *
     * @return 返回读取、创建或更新后的 `OutboxRecord` 记录。
     */
    @Transactional
    public OutboxRecord enqueueToA(
        MessageRecord message,
        int sequence,
        LocalDateTime scheduledAt,
        Long dependsOnOutboxId,
        String taskType,
        int priority,
        String planType
    ) {
        return enqueueToTarget(
            message,
            targetParticipantCode(message),
            targetParticipantCode(message),
            true,
            sequence,
            scheduledAt,
            dependsOnOutboxId,
            taskType,
            priority,
            planType
        );
    }

    /**
     * 为全市场广播（999999）按外部渠道或广播默认目标登记一条下行 Outbox 任务。
     *
     * <p>实现要点：所有扇出任务共享同一条广播下行计划（以报文接收方 {@code 999999} 归组），
     * 每条任务单独记录自身的目标渠道代码（或默认回退时的 {@code 999999}）并按该目标解析
     * 回调地址，避免被 191 字节报文头的 {@code 999999} 覆盖为全局默认地址。
     *
     * @param message 已持久化的全市场广播报文实例。
     * @param targetChannelCode 目标外部渠道代码（或默认回退时的 {@code 999999}）。
     * @param sequence 广播扇出顺序号。
     *
     * @return 返回登记后的 Outbox 记录。
     */
    @Transactional
    public OutboxRecord enqueueBroadcastTarget(
        MessageRecord message,
        String targetChannelCode,
        int sequence
    ) {
        String target = targetChannelCode == null || targetChannelCode.trim().isEmpty()
            ? targetParticipantCode(message)
            : targetChannelCode.trim();
        return enqueueToTarget(
            message,
            targetParticipantCode(message),
            target,
            false,
            sequence,
            LocalDateTime.now(clock),
            null,
            taskTypeFor(message.getMessageCode()),
            100,
            "IMMEDIATE"
        );
    }

    private OutboxRecord enqueueToTarget(
        MessageRecord message,
        String planTargetCode,
        String targetParticipantCode,
        boolean preferMessageReceiverChannel,
        int sequence,
        LocalDateTime scheduledAt,
        Long dependsOnOutboxId,
        String taskType,
        int priority,
        String planType
    ) {
        if (message == null || message.getId() == null) {
            throw new BusinessValidationException(
                "DOWNLINK_MESSAGE_REQUIRED",
                "下行报文实例必须已经持久化"
            );
        }
        LocalDateTime safeScheduledAt =
            scheduledAt == null ? LocalDateTime.now(clock) : scheduledAt;
        if (properties.isInternalSimulatedTarget(targetParticipantCode)
            || ScenarioExecutionContext.isSuppressExternalOutbox()) {
            return internalSimulationResult(
                message,
                targetParticipantCode,
                sequence,
                safeScheduledAt
            );
        }
        DownlinkPlanRecord plan = getOrCreatePlan(
            message,
            planType,
            planTargetCode
        );
        OutboxRecord outbox = new OutboxRecord();
        outbox.setMessageInstanceId(message.getId());
        outbox.setPlanId(plan.getId());
        outbox.setTaskType(taskType == null || taskType.isEmpty()
            ? taskTypeFor(message.getMessageCode())
            : taskType);
        outbox.setPriority(Math.max(priority, 0));
        outbox.setBusinessDate(plan.getBusinessDate());
        outbox.setTargetParticipantCode(targetParticipantCode);
        outbox.setTargetKind("HTTP");
        // 点对点报文优先使用报文接收渠道匹配渠道专属回调地址；广播扇出任务直接按自身目标渠道解析。
        String routingTarget = preferMessageReceiverChannel
            && message.getReceiverChannelCode() != null
            && !message.getReceiverChannelCode().trim().isEmpty()
            ? message.getReceiverChannelCode().trim()
            : targetParticipantCode;
        boolean forceDefaultChannel = DevLaneContext.isForceDefaultChannel();
        if (smartRoutingService != null) {
            if (!forceDefaultChannel) {
                captureLineageForOutbox(message, plan);
            }
            DownlinkSmartRoutingService.RouteContext ctx = buildRouteContext(message, plan, routingTarget);
            if (forceDefaultChannel) {
                outbox.setRouteOverrideUrl(DownlinkSmartRoutingService.OVERRIDE_DEFAULT_CHANNEL);
                ctx.setManualOverrideUrl(DownlinkSmartRoutingService.OVERRIDE_DEFAULT_CHANNEL);
            }
            DownlinkSmartRoutingService.ResolvedRoute resolved = smartRoutingService.resolveRoute(ctx);
            outbox.setEndpointUrl(resolved.getEndpointUrl());
            outbox.setRouteMatchType(resolved.getMatchType());
            outbox.setRouteMatchLabel(resolved.getMatchLabel());
        } else {
            outbox.setEndpointUrl(endpointPolicy.resolveEndpoint(routingTarget));
        }
        outbox.setSequenceNo(sequence);
        outbox.setDependsOnOutboxId(dependsOnOutboxId);
        boolean stagedForLoadTest = ScenarioExecutionContext.isStageOutboxForLoadTest();
        outbox.setSendStatus(stagedForLoadTest ? "STAGED" : "PENDING");
        outbox.setScheduledAt(safeScheduledAt);
        outbox.setMaxRetryCount(properties.getOutboxMaxRetryCount());
        outboxMapper.insert(outbox);
        if (stagedForLoadTest) {
            ScenarioExecutionContext.notifyStagedOutbox(outbox, message);
        }
        return outbox;
    }

    /**
     * 为内部虚拟目标返回非投递结果，不创建计划或 HTTP Outbox 任务。
     *
     * <p>实现要点：内部虚拟机构由模拟器直接在业务层完成，不能向唯一的票据系统回调地址发送。
     * 返回对象仅用于表达本次业务动作“无需外部投递”，不会持久化到下行队列。
     *
     * @param message 已持久化的内部模拟报文。
     * @param targetParticipantCode 内部目标参与者代码。
     * @param sequence 业务内下行顺序。
     * @param scheduledAt 原计划时间。
     *
     * @return 标记为无需外部投递的临时结果对象。
     */
    private OutboxRecord internalSimulationResult(
        MessageRecord message,
        String targetParticipantCode,
        int sequence,
        LocalDateTime scheduledAt
    ) {
        OutboxRecord result = new OutboxRecord();
        result.setMessageInstanceId(message.getId());
        result.setTargetParticipantCode(targetParticipantCode);
        result.setTargetKind("INTERNAL_SIMULATION");
        result.setSequenceNo(sequence);
        result.setSendStatus("NOT_REQUIRED");
        result.setScheduledAt(scheduledAt);
        return result;
    }

    /**
     * 读取`OrCreatePlan`，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联。
     *
     * @param message 待处理或解析的报文对象。
     * @param planType plan类型代码。
     * @param targetParticipantCode 生成报文的实际接收参与者或动态渠道代码，用于计划幂等。
     *
     * @return 返回读取、创建或更新后的 `DownlinkPlanRecord` 记录。
     */
    private DownlinkPlanRecord getOrCreatePlan(
        MessageRecord message,
        String planType,
        String targetParticipantCode
    ) {
        String key = planIdempotencyKey(message, targetParticipantCode);
        DownlinkPlanRecord existing = downlinkMapper.findPlanByIdempotencyKey(key);
        if (existing != null && "CANCELED".equals(existing.getPlanStatus())) {
            key = successorPlanKey(key, message.getId());
            existing = downlinkMapper.findPlanByIdempotencyKey(key);
        }
        if (existing != null) {
            return existing;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        DownlinkPlanRecord plan = new DownlinkPlanRecord();
        plan.setBusinessCaseId(message.getBusinessCaseId());
        plan.setRootMessageInstanceId(rootMessageId(message));
        plan.setTargetParticipantCode(targetParticipantCode);
        plan.setPlanType(planType == null || planType.isEmpty()
            ? "IMMEDIATE"
            : planType);
        plan.setPlanStatus("ACTIVE");
        plan.setBusinessDate(businessDateProvider.currentDate());
        plan.setPlannedAt(now);
        plan.setIdempotencyKey(key);
        downlinkMapper.insertPlan(plan);
        return plan;
    }

    /**
     * 按业务不变量处理`successorPlanKey`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param baseKey basekey字符串值，具体格式由对应协议字段约束。
     * @param messageInstanceId 报文instance业务标识。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String successorPlanKey(String baseKey, Long messageInstanceId) {
        String suffix = ":NEXT:" + messageInstanceId;
        int baseLength = Math.max(0, 128 - suffix.length());
        String prefix = baseKey.length() <= baseLength
            ? baseKey
            : baseKey.substring(0, baseLength);
        return prefix + suffix;
    }

    /**
     * 按业务不变量处理`planIdempotencyKey`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param message 待处理或解析的报文对象。
     * @param targetParticipantCode 生成报文的实际接收参与者或动态渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String planIdempotencyKey(
        MessageRecord message,
        String targetParticipantCode
    ) {
        String key = "DOWNLINK:"
            + targetParticipantCode
            + ":" + rootMessageId(message)
            + ":" + valueOrNone(message.getBusinessCaseId())
            + ":" + normalize(message.getCorrelationId());
        return key.length() <= 128 ? key : key.substring(0, 128);
    }

    /**
     * 从已生成报文实例取得实际下行目标参与者代码。
     *
     * <p>实现要点：动态报备渠道没有静态参与者映射时，报文记录使用渠道代码作为稳定目标标识；仅在接收方缺失时回退机构 A。
     *
     * @param message 已持久化报文实例。
     *
     * @return 返回实际下行目标参与者代码。
     */
    private String targetParticipantCode(MessageRecord message) {
        String target = message.getReceiverParticipantCode();
        return target == null || target.trim().isEmpty()
            ? properties.getParticipantA().getParticipantCode()
            : target;
    }

    /**
     * 按业务不变量处理`rootMessageId`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param message 待处理或解析的报文对象。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    private Long rootMessageId(MessageRecord message) {
        return message.getRootMessageId() == null
            ? message.getId()
            : message.getRootMessageId();
    }

    /**
     * 按业务不变量处理`taskTypeFor`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String taskTypeFor(String messageCode) {
        if ("CIM.001.002".equals(messageCode) || "CES.010.002".equals(messageCode)) {
            return "CONFIRMATION";
        }
        if ("CIM.003.002".equals(messageCode)
            || (messageCode != null && messageCode.endsWith(".002")
                && ("CES".equals(messageCode.substring(0, 3))
                    || "CPP".equals(messageCode.substring(0, 3))))) {
            return "FORWARD";
        }
        if ("CIM.025.001".equals(messageCode)) {
            return "DETAIL";
        }
        if ("CIM.018.001".equals(messageCode)
            || "CIM.019.001".equals(messageCode)) {
            return "NOTICE";
        }
        if (messageCode != null && messageCode.startsWith("CAS.")) {
            return "NOTICE";
        }
        return "MESSAGE";
    }

    /**
     * 确定`normalize`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String normalize(String value) {
        return value == null || value.trim().isEmpty() ? "NONE" : value.trim();
    }

    /**
     * 按业务不变量处理`valueOrNone`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private void captureLineageForOutbox(MessageRecord message, DownlinkPlanRecord plan) {
        // 999999 全市场广播不得写入单人血缘，避免管理端发起人劫持所有外部渠道的广播副本
        if ("999999".equals(message.getReceiverChannelCode())) {
            return;
        }
        Long rootId = plan != null && plan.getRootMessageInstanceId() != null
            ? plan.getRootMessageInstanceId()
            : rootMessageId(message);
        Long caseId = plan != null && plan.getBusinessCaseId() != null
            ? plan.getBusinessCaseId()
            : message.getBusinessCaseId();
        DevLaneContext.InboundScope inboundScope = DevLaneContext.currentInbound();
        if (inboundScope != null && !inboundScope.getSenderChannelCode().isEmpty()) {
            // 始终以当前入站 HTTP 事务的真实发送渠道与报文主键染色，彻底杜绝跨渠道嫁接对手方 IP
            String triggerChannel = inboundScope.getSenderChannelCode();
            if ("000000".equals(triggerChannel) || properties.isInternalSimulatedTarget(triggerChannel)) {
                return;
            }
            String triggerCode = inboundScope.getMessageCode();
            smartRoutingService.captureLineage(
                caseId,
                rootId,
                triggerChannel,
                triggerCode,
                message.getBusinessPackageNo()
            );
            if (inboundScope.getMessageInstanceId() != null
                && rootId != null
                && !rootId.equals(inboundScope.getMessageInstanceId())) {
                smartRoutingService.captureRequestLineage(
                    inboundScope.getMessageInstanceId(),
                    triggerChannel,
                    triggerCode,
                    message.getBusinessPackageNo()
                );
            }
            return;
        }
        // 管理端直接发起的单渠道下行（如 CCM.001/002/007/013、MEM.005，无上行父报文）：
        // 以目标外部渠道作为 sourceChannel 染色，确保仅作用于该目标渠道
        if (message.getParentMessageId() == null
            && message.getReceiverChannelCode() != null
            && !message.getReceiverChannelCode().trim().isEmpty()
            && !properties.isInternalSimulatedTarget(message.getReceiverChannelCode())) {
            smartRoutingService.captureLineage(
                caseId,
                rootId,
                message.getReceiverChannelCode(),
                message.getMessageCode(),
                message.getBusinessPackageNo()
            );
        }
    }

    private DownlinkSmartRoutingService.RouteContext buildRouteContext(
        MessageRecord message,
        DownlinkPlanRecord plan,
        String routingTarget
    ) {
        DownlinkSmartRoutingService.RouteContext ctx = new DownlinkSmartRoutingService.RouteContext();
        ctx.setRoutingTarget(routingTarget);
        ctx.setMessageCode(message.getMessageCode());
        String origCode = message.getOriginalMessageCode();
        if ((origCode == null || origCode.trim().isEmpty())
            && messageMapper != null
            && message.getOriginalMessageId() != null
            && !message.getOriginalMessageId().trim().isEmpty()) {
            MessageRecord orig = messageMapper.findByMessageId(message.getOriginalMessageId());
            if (orig != null) {
                origCode = orig.getMessageCode();
            }
        }
        ctx.setOriginalMessageCode(origCode);
        Long caseId = plan != null && plan.getBusinessCaseId() != null
            ? plan.getBusinessCaseId()
            : message.getBusinessCaseId();
        ctx.setBusinessCaseId(caseId);
        if (businessMapper != null && caseId != null) {
            BusinessCaseRecord bc = businessMapper.findBusinessCaseById(caseId);
            if (bc != null) {
                ctx.setBusinessType(bc.getBusinessType());
            }
        }
        ctx.setRootMessageInstanceId(
            plan != null && plan.getRootMessageInstanceId() != null
                ? plan.getRootMessageInstanceId()
                : rootMessageId(message)
        );
        ctx.setParentMessageInstanceId(message.getParentMessageId());
        ctx.setBroadcast("999999".equals(message.getReceiverChannelCode()));
        ctx.setPackageNo(message.getBusinessPackageNo());
        return ctx;
    }

    private String valueOrNone(Long value) {
        return value == null ? "NONE" : String.valueOf(value);
    }
}
