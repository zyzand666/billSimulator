package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.domain.ProtocolFailureSummary;
import com.finance.billsim.domain.ProtocolReprocessAttemptRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 场景规则、命中记录、审批任务和协议失败持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `findMatchingScenarioRule`、`incrementScenarioRuleHit`、`insertScenarioHit`、`findScenarioRules`、`insertScenarioRule`、`updateScenarioRuleEnabled`、`findScenarioRuleByName`、`updateScenarioRulePolicy`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface SimulationMapper {
    /**
     * 从数据库读取`MatchingScenarioRule`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param messageCode CPES 报文编号。
     * @param businessType 票据业务类型或报文业务类别。
     * @param counterpartyChannelCode counterparty相关 CPES 渠道代码。
     * @param amount 需要按金融精度处理的金额。
     *
     * @return 返回匹配的 `ScenarioRuleRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ScenarioRuleRecord findMatchingScenarioRule(
        @Param("messageCode") String messageCode,
        @Param("businessType") String businessType,
        @Param("counterpartyChannelCode") String counterpartyChannelCode,
        @Param("amount") BigDecimal amount
    );

    /**
     * 按 SQL 条件更新`ScenarioRuleHit`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：带 `max_hits` 上限保护，防止高并发下命中次数超过规则上限。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 受影响行数，0 表示已被并发耗尽上限。
     */
    int incrementScenarioRuleHit(@Param("id") Long id);

    /**
     * 向数据库写入`ScenarioHit`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param scenarioRuleId 场景规则业务标识。
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param businessCaseId 业务案例主键。
     * @param matchedAction matchedaction字符串值，具体格式由对应协议字段约束。
     * @param executeAt 执行at业务时间。
     * @param outcome 结果字符串值，具体格式由对应协议字段约束。
     */
    void insertScenarioHit(
        @Param("scenarioRuleId") Long scenarioRuleId,
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId,
        @Param("businessCaseId") Long businessCaseId,
        @Param("matchedAction") String matchedAction,
        @Param("executeAt") LocalDateTime executeAt,
        @Param("outcome") String outcome
    );

    /**
     * 从数据库读取`ScenarioRules`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回场景规则记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ScenarioRuleRecord> findScenarioRules();

    /**
     * 向数据库写入场景规则记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param rule 需要新增或更新的场景规则。
     */
    void insertScenarioRule(ScenarioRuleRecord rule);

    /**
     * 按 SQL 条件更新`ScenarioRuleEnabled`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param enabled 场景规则是否启用。
     */
    void updateScenarioRuleEnabled(
        @Param("id") Long id,
        @Param("enabled") Integer enabled
    );

    /**
     * 从数据库读取场景规则名称，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param ruleName 规则名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `ScenarioRuleRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ScenarioRuleRecord findScenarioRuleByName(@Param("ruleName") String ruleName);

    /**
     * 按 SQL 条件更新`ScenarioRulePolicy`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param ruleName 规则名称字符串值，具体格式由对应协议字段约束。
     * @param action action字符串值，具体格式由对应协议字段约束。
     * @param priority priority数值，用于方法中的计数、序号或状态判断。
     */
    void updateScenarioRulePolicy(
        @Param("ruleName") String ruleName,
        @Param("action") String action,
        @Param("priority") Integer priority
    );

    /**
     * 向数据库写入审批任务记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param task 任务对象，类型为 `ApprovalTaskRecord`，作为“insertApprovalTask”处理的输入。
     */
    void insertApprovalTask(ApprovalTaskRecord task);

    /**
     * 按 SQL 条件更新审批任务字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param scenarioRuleId 场景规则业务标识。
     * @param action action字符串值，具体格式由对应协议字段约束。
     * @param actionMode actionmode字符串值，具体格式由对应协议字段约束。
     * @param actionStatus action状态码。
     * @param executeAt 执行at业务时间。
     * @param completedAt completedat业务时间。
     */
    void resetApprovalTask(
        @Param("id") Long id,
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId,
        @Param("scenarioRuleId") Long scenarioRuleId,
        @Param("action") String action,
        @Param("actionMode") String actionMode,
        @Param("actionStatus") String actionStatus,
        @Param("executeAt") LocalDateTime executeAt,
        @Param("completedAt") LocalDateTime completedAt
    );

    /**
     * 从数据库读取`ApprovalTaskById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `ApprovalTaskRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ApprovalTaskRecord findApprovalTaskById(@Param("id") Long id);

    /**
     * 从数据库读取审批任务业务案例，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `ApprovalTaskRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ApprovalTaskRecord findApprovalTaskByBusinessCase(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 从数据库读取到期审批任务集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param now now业务时间。
     *
     * @return 返回审批任务记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ApprovalTaskRecord> findDueApprovalTasks(@Param("now") LocalDateTime now);

    /**
     * 从数据库读取`PendingApprovals`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> findPendingApprovals();

    /**
     * 统计当前待人工处理的审批任务条数（纯索引计数，避免为红标统计拉取全量明细）。
     *
     * @return 待审批任务总数。
     */
    long countPendingApprovals();

    /**
     * 按 SQL 条件更新审批任务状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param lastError lasterror字符串值，具体格式由对应协议字段约束。
     */
    void updateApprovalTaskStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("lastError") String lastError
    );

    /**
     * 使用条件状态更新把到期定时待办从 `SCHEDULED` 原子抢占为 `EXECUTING`。
     *
     * <p>实现要点：仅当当前状态为 `SCHEDULED` 时才更新并返回 1，避免定时器和人工审批并发重复执行。
     *
     * @param id 人工审批待办主键。
     *
     * @return 受影响行数；1 表示抢占成功，0 表示已被其他线程处理。
     */
    int claimScheduledApprovalTask(@Param("id") Long id);

    /**
     * 使用条件状态更新把人工可处理待办原子抢占为 `EXECUTING`。
     *
     * <p>实现要点：仅允许 `PENDING`/`SCHEDULED`/`WAITING_RESPONSE` 状态进入执行，防止多人同时点击审批重复发应答。
     *
     * @param id 人工审批待办主键。
     *
     * @return 受影响行数；1 表示抢占成功，0 表示任务已关闭或正在执行。
     */
    int claimManualApprovalTask(@Param("id") Long id);

    /**
     * 完成审批任务对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param lastError lasterror字符串值，具体格式由对应协议字段约束。
     */
    void completeApprovalTask(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("lastError") String lastError
    );

    /**
     * 向数据库写入`ProtocolFailure`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param failure 失败对象，类型为 `ProtocolFailureRecord`，作为“insertProtocolFailure”处理的输入。
     */
    void insertProtocolFailure(ProtocolFailureRecord failure);

    /**
     * 从数据库读取`RecentProtocolFailures`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回protocol失败记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ProtocolFailureRecord> findRecentProtocolFailures(@Param("limit") int limit);

    /**
     * 按条件分页读取协议异常记录，不返回大体积二进制原始传输字节。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param messageCode CPES 报文编号。
     * @param originalMessageCode 当前处理的原报文编号。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param failureStage 异常发生阶段（HEADER/XSD/XML/PROTOCOL/SYSTEM）。
     * @param resolutionStatus 补收状态码或待补收分组 `UNRESOLVED`。
     * @param errorKeyword 错误码或异常原因模糊关键词。
     * @param channelCode 6 位渠道代码，匹配报文头发送方或接收方渠道。
     * @param timeFrom 接收时间下界（含）。
     * @param timeToExclusive 接收时间上界（不含）。
     *
     * @return 返回协议异常记录分页结果；空集合表示查询成功但无匹配记录。
     */
    List<ProtocolFailureRecord> findProtocolFailurePage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("failureStage") String failureStage,
        @Param("resolutionStatus") String resolutionStatus,
        @Param("errorKeyword") String errorKeyword,
        @Param("channelCode") String channelCode,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 统计匹配筛选条件的协议异常总条数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 与分页查询共用筛选条件。
     *
     * @param messageCode CPES 报文编号。
     * @param originalMessageCode 当前处理的原报文编号。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param failureStage 异常发生阶段（HEADER/XSD/XML/PROTOCOL/SYSTEM）。
     * @param resolutionStatus 补收状态码或待补收分组 `UNRESOLVED`。
     * @param errorKeyword 错误码或异常原因模糊关键词。
     * @param channelCode 6 位渠道代码，匹配报文头发送方或接收方渠道。
     * @param timeFrom 接收时间下界（含）。
     * @param timeToExclusive 接收时间上界（不含）。
     *
     * @return 返回匹配记录总条数。
     */
    Long countProtocolFailures(
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("failureStage") String failureStage,
        @Param("resolutionStatus") String resolutionStatus,
        @Param("errorKeyword") String errorKeyword,
        @Param("channelCode") String channelCode,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 汇总基础检索条件下的异常总数、待补收数和各异常阶段条数。
     *
     * <p>实现要点：不包含阶段和补收状态快捷芯片条件，使切换芯片时其余芯片计数保持可读。
     *
     * @param messageCode CPES 报文编号。
     * @param originalMessageCode 当前处理的原报文编号。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param errorKeyword 错误码或异常原因模糊关键词。
     * @param channelCode 6 位渠道代码，匹配报文头发送方或接收方渠道。
     * @param timeFrom 接收时间下界（含）。
     * @param timeToExclusive 接收时间上界（不含）。
     *
     * @return 返回协议异常汇总对象。
     */
    ProtocolFailureSummary summarizeProtocolFailures(
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("errorKeyword") String errorKeyword,
        @Param("channelCode") String channelCode,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 从数据库读取`ProtocolFailureById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `ProtocolFailureRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ProtocolFailureRecord findProtocolFailureById(@Param("id") Long id);

    /**
     * 向数据库写入`ProtocolReprocessAttempt`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param attempt attempt对象，类型为 `ProtocolReprocessAttemptRecord`，作为“insertProtocolReprocessAttempt”处理的输入。
     */
    void insertProtocolReprocessAttempt(ProtocolReprocessAttemptRecord attempt);

    /**
     * 从数据库读取`ProtocolReprocessAttempts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param protocolFailureId protocol失败业务标识。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countProtocolReprocessAttempts(
        @Param("protocolFailureId") Long protocolFailureId
    );

    /**
     * 按 SQL 条件更新`ProtocolFailureReprocessed`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param resolutionStatus resolution状态码。
     */
    void markProtocolFailureReprocessed(
        @Param("id") Long id,
        @Param("resolutionStatus") String resolutionStatus
    );

    /**
     * 从数据库读取`ProtocolReprocessAttempts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param protocolFailureId protocol失败业务标识。
     *
     * @return 返回protocolreprocessattempt记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ProtocolReprocessAttemptRecord> findProtocolReprocessAttempts(
        @Param("protocolFailureId") Long protocolFailureId
    );

    /**
     * 从数据库读取`RecentProtocolReprocessAttempts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回protocolreprocessattempt记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ProtocolReprocessAttemptRecord> findRecentProtocolReprocessAttempts(
        @Param("limit") int limit
    );
}
