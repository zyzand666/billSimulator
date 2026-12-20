package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 根据同机构标志和场景规则决定自动、人工、延迟或拒绝。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `simulationMapper`、`properties`、`clock`、`normalizeAction`、`isImmediate`；主要入口包括 `ApprovalPolicyService`、`plan`、`findTask`、`markTaskRunning`、`markTaskFailed`、`completeTask`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ApprovalPolicyService {
    private final SimulationMapper simulationMapper;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 `ApprovalPolicyService` 并保存运行期协作者。注入内容包括：simulation持久化接口，用于读取或写入相关表、properties对象，类型为 `SimulatorProperties`，作为“ApprovalPolicyService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“ApprovalPolicyService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public ApprovalPolicyService(
        SimulationMapper simulationMapper,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.simulationMapper = simulationMapper;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 根据审批策略、场景规则和业务类别确定当前待办的动作与执行时间。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessType 票据业务类型或报文业务类别。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“plan”处理的输入。
     * @param counterpartyChannelCode counterparty相关 CPES 渠道代码。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回 `ApprovalDecision` 类型的处理结果。
     */
    @Transactional
    public ApprovalDecision plan(
        MessageRecord source,
        ParsedXmlMessage request,
        String businessType,
        BusinessCaseRecord businessCase,
        String counterpartyChannelCode,
        boolean sameParticipant
    ) {
        // 外部动态报备渠道必须等待其通过回调接口返回真实应答，场景规则和虚拟机构策略不得覆盖路由边界。
        // 即使交易双方同属该外部渠道（如本行两家企业之间的收票、背书、质押、清偿），也必须由外部票据系统真实签收。
        // 配置的机构 A 是内置联调被测主体，允许由人工待办或策略在本地模拟签收，与动态报备渠道区分。
        if (ScenarioExecutionContext.isForceExternalWait()
            && !properties.isInternalSimulatedTarget(counterpartyChannelCode)) {
            return new ApprovalDecision(
                false,
                false,
                null,
                null,
                "EXTERNAL_WAIT"
            );
        }
        if (properties.isExternalCallbackChannel(counterpartyChannelCode)
            && !properties.isParticipantAChannel(counterpartyChannelCode)) {
            return new ApprovalDecision(
                false,
                false,
                null,
                null,
                "EXTERNAL_WAIT"
            );
        }
        String action;
        String actionMode;
        int delaySeconds = 0;
        ScenarioRuleRecord rule = null;
        String forcedScenarioAction = ScenarioExecutionContext.forcedVirtualAction();
        // 自动应答总开关关闭时，所有需要对方签收的业务统一进入人工待办；
        // 此时不再匹配自动接受、自动拒绝、延迟或无响应场景规则，避免撤销测试被自动处理抢先推进。
        if (forcedScenarioAction != null && !forcedScenarioAction.trim().isEmpty()) {
            action = normalizeAction(forcedScenarioAction);
            actionMode = "SCENARIO_FACTORY";
        } else if (!isAutoRespondEnabled()) {
            action = "MANUAL";
            actionMode = "MANUAL";
        } else {
            rule = matchScenarioRule(
                source.getMessageCode(),
                businessType,
                counterpartyChannelCode,
                request.getTradeSumAmount() != null
                    ? request.getTradeSumAmount() : request.getPackageAmount()
            );
            if (rule != null) {
                action = normalizeAction(rule.getAction());
                actionMode = "SCENARIO";
                delaySeconds = rule.getDelaySeconds() == null ? 0 : rule.getDelaySeconds();
            } else if (properties.isDefaultResponseAutoAccept()) {
                action = "AUTO_ACCEPT";
                actionMode = "DEFAULT";
            } else if (sameParticipant
                || properties.isParticipantAChannel(counterpartyChannelCode)) {
                action = "MANUAL";
                actionMode = "MANUAL";
            } else {
                action = properties.isEndorsementAutoAccept()
                    ? "AUTO_ACCEPT"
                    : "AUTO_REJECT";
                actionMode = "DEFAULT";
            }
        }

        boolean immediate = isImmediate(action, delaySeconds);
        String taskStatus = immediate
            ? "COMPLETED"
            : ("NO_RESPONSE".equals(action) ? "WAITING_RESPONSE"
                : (delaySeconds > 0 ? "SCHEDULED" : "PENDING"));
        LocalDateTime executeAt = delaySeconds > 0
            ? LocalDateTime.now(clock).plusSeconds(delaySeconds)
            : null;

        ApprovalTaskRecord task =
            simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        if (task == null) {
            task = new ApprovalTaskRecord();
            task.setBusinessCaseId(businessCase.getId());
            task.setApplicationMessageInstanceId(source.getId());
            task.setScenarioRuleId(rule == null ? null : rule.getId());
            task.setAction(action);
            task.setActionMode(actionMode);
            task.setActionStatus(taskStatus);
            task.setExecuteAt(executeAt);
            task.setCompletedAt(immediate ? LocalDateTime.now(clock) : null);
            simulationMapper.insertApprovalTask(task);
        } else {
            simulationMapper.resetApprovalTask(
                task.getId(),
                source.getId(),
                rule == null ? null : rule.getId(),
                action,
                actionMode,
                taskStatus,
                executeAt,
                immediate ? LocalDateTime.now(clock) : null
            );
            task.setApplicationMessageInstanceId(source.getId());
            task.setAction(action);
            task.setActionStatus(taskStatus);
        }

        if (rule != null) {
            simulationMapper.insertScenarioHit(
                rule.getId(),
                source.getId(),
                businessCase.getId(),
                action,
                executeAt,
                taskStatus
            );
        }
        return new ApprovalDecision(
            immediate,
            "AUTO_ACCEPT".equals(action),
            task,
            rule,
            action
        );
    }

    /**
     * 读取任务，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param taskId 人工审批待办标识。
     *
     * @return 返回匹配的 `ApprovalTaskRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    public ApprovalTaskRecord findTask(Long taskId) {
        return simulationMapper.findApprovalTaskById(taskId);
    }

    /**
     * 使用原子状态条件将到期定时任务标记为执行中。
     *
     * <p>实现要点：仅当任务仍处于 `SCHEDULED` 时才更新成功，防止定时调度与人工审批并发重复触发。
     *
     * @param taskId 人工审批待办标识。
     *
     * @return 抢占成功返回 true，已被其他线程处理返回 false。
     */
    public boolean tryClaimScheduledTask(Long taskId) {
        return simulationMapper.claimScheduledApprovalTask(taskId) == 1;
    }

    /**
     * 使用原子状态条件将人工待办抢占为执行中。
     *
     * <p>实现要点：仅允许 `PENDING`/`SCHEDULED`/`WAITING_RESPONSE` 状态抢占成功，
     * 防止多人同时点击审批按钮或与定时任务撞车。
     *
     * @param taskId 人工审批待办标识。
     *
     * @return 抢占成功返回 true。
     */
    public boolean tryClaimManualTask(Long taskId) {
        return simulationMapper.claimManualApprovalTask(taskId) == 1;
    }

    /**
     * 更新任务运行中相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param taskId 人工审批待办标识。
     */
    public void markTaskRunning(Long taskId) {
        simulationMapper.updateApprovalTaskStatus(taskId, "EXECUTING", null);
    }

    /**
     * 匹配可用场景规则并按需原子递增命中次数。
     *
     * <p>实现要点：高频默认策略规则（`DEFAULT_RESPONSE_*` 且无 `max_hits`）不更新 `sim_scenario_rule.hit_count`，
     * 避免并发上行报文在单行规则记录上产生热点行锁串行化；有 `max_hits` 限制的规则使用条件更新防超发，
     * 若被并发耗尽则重新匹配下一条规则。
     *
     * @param messageCode CPES 报文编号。
     * @param businessType 业务类型。
     * @param counterpartyChannelCode 对手方渠道代码。
     * @param amount 票据金额。
     *
     * @return 命中的场景规则；无匹配时返回 null。
     */
    private ScenarioRuleRecord matchScenarioRule(
        String messageCode,
        String businessType,
        String counterpartyChannelCode,
        java.math.BigDecimal amount
    ) {
        for (int attempt = 0; attempt < 5; attempt++) {
            ScenarioRuleRecord candidate = simulationMapper.findMatchingScenarioRule(
                messageCode,
                businessType,
                counterpartyChannelCode,
                amount
            );
            if (candidate == null) {
                return null;
            }
            boolean isUnlimitedDefaultPolicy = candidate.getMaxHits() == null
                && candidate.getRuleName() != null
                && candidate.getRuleName().startsWith("DEFAULT_RESPONSE_");
            if (isUnlimitedDefaultPolicy) {
                return candidate;
            }
            int updated = simulationMapper.incrementScenarioRuleHit(candidate.getId());
            if (updated > 0 || candidate.getMaxHits() == null) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * 更新任务失败相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param taskId 人工审批待办标识。
     * @param error error字符串值，具体格式由对应协议字段约束。
     */
    public void markTaskFailed(Long taskId, String error) {
        simulationMapper.updateApprovalTaskStatus(taskId, "FAILED", error);
    }

    /**
     * 更新任务相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param taskId 人工审批待办标识。
     * @param status 需要写入或查询的业务状态。
     */
    public void completeTask(Long taskId, String status) {
        simulationMapper.completeApprovalTask(taskId, status, null);
    }

    /**
     * 确定`Action`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param action action字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String normalizeAction(String action) {
        if ("AUTO_ACCEPT".equals(action)
            || "AUTO_REJECT".equals(action)
            || "CLEARING_FAIL".equals(action)
            || "CLEARING_QUEUE".equals(action)
            || "MANUAL".equals(action)
            || "NO_RESPONSE".equals(action)) {
            return action;
        }
        throw new IllegalArgumentException("不支持的仿真动作：" + action);
    }

    /**
     * 判断自动应答总开关是否开启。
     *
     * <p>实现要点：读取全局场景规则 DEFAULT_RESPONSE_GLOBAL；规则缺失时默认开启，
     * 只有动作明确为 AUTO_ACCEPT 且规则启用时才视为自动应答。
     *
     * @return 自动应答开启返回 true，否则返回 false。
     */
    private boolean isAutoRespondEnabled() {
        ScenarioRuleRecord globalRule = simulationMapper.findScenarioRuleByName(
            ResponsePolicyService.GLOBAL_RULE_NAME
        );
        return globalRule == null
            || ("AUTO_ACCEPT".equals(globalRule.getAction())
                && Integer.valueOf(1).equals(globalRule.getEnabled()));
    }

    /**
     * 判断`isImmediate`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param action action字符串值，具体格式由对应协议字段约束。
     * @param delaySeconds delayseconds数值，用于方法中的计数、序号或状态判断。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean isImmediate(String action, int delaySeconds) {
        return delaySeconds == 0
            && ("AUTO_ACCEPT".equals(action)
                || "AUTO_REJECT".equals(action)
                || "CLEARING_FAIL".equals(action)
                || "CLEARING_QUEUE".equals(action));
    }
}
