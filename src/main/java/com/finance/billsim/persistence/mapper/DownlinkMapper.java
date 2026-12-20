package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.DownlinkActionRecord;
import com.finance.billsim.domain.DownlinkPlanRecord;
import com.finance.billsim.domain.DownlinkTaskRecord;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 下行计划、下行任务视图和人工操作审计持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertPlan`、`findPlanByIdempotencyKey`、`findPlanById`、`findPlansByBusinessCase`、`findPlansByRootMessage`、`findTaskById`、`findTaskPage`、`findPlanTasks`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface DownlinkMapper {
    /**
     * 向数据库写入`Plan`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertPlan(DownlinkPlanRecord record);

    /**
     * 从数据库读取`PlanByIdempotencyKey`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param idempotencyKey idempotencykey字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `DownlinkPlanRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DownlinkPlanRecord findPlanByIdempotencyKey(
        @Param("idempotencyKey") String idempotencyKey
    );

    /**
     * 从数据库读取`PlanById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `DownlinkPlanRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DownlinkPlanRecord findPlanById(@Param("id") Long id);

    /**
     * 从数据库读取`PlansByBusinessCase`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回downlinkplan记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DownlinkPlanRecord> findPlansByBusinessCase(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 从数据库读取`PlansByRootMessage`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param rootMessageInstanceId 根相关报文实例数据库主键。
     *
     * @return 返回downlinkplan记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DownlinkPlanRecord> findPlansByRootMessage(
        @Param("rootMessageInstanceId") Long rootMessageInstanceId
    );

    /**
     * 从数据库读取`TaskById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `DownlinkTaskRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DownlinkTaskRecord findTaskById(@Param("id") Long id);

    /**
     * 按报文实例主键查询关联的全部异步下行任务（点对点返回 1 条，全市场广播扇出返回多条）。
     *
     * @param messageInstanceId 报文实例主键。
     * @return 关联的下行任务视图列表。
     */
    List<DownlinkTaskRecord> findTasksByMessageInstanceId(
        @Param("messageInstanceId") Long messageInstanceId
    );

    /**
     * 从数据库读取`TaskPage`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param sendStatus send状态码。
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号。
     * @param targetParticipantCode target相关直接参与者代码。
     * @param businessDate 业务日期业务日期。
     * @param packageNo 30 位 CPES 票据包号片段，按包含关系匹配。
     * @param subrangeStart 子票区间起始序号下限，空表示不限。
     * @param subrangeEnd 子票区间截止序号上限，空表示不限。
     *
     * @return 返回downlink任务记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DownlinkTaskRecord> findTaskPage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("sendStatus") String sendStatus,
        @Param("taskType") String taskType,
        @Param("messageCode") String messageCode,
        @Param("targetParticipantCode") String targetParticipantCode,
        @Param("businessDate") LocalDate businessDate,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("errorKeyword") String errorKeyword,
        @Param("messageId") String messageId
    );

    /**
     * 从数据库读取`PlanTasks`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param planId plan业务标识。
     *
     * @return 返回downlink任务记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DownlinkTaskRecord> findPlanTasks(@Param("planId") Long planId);

    /**
     * 从数据库读取任务集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param sendStatus send状态码。
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号。
     * @param targetParticipantCode target相关直接参与者代码或名称片段。
     * @param businessDate 业务日期业务日期。
     * @param packageNo 30 位 CPES 票据包号片段，按包含关系匹配。
     * @param subrangeStart 子票区间起始序号下限，空表示不限。
     * @param subrangeEnd 子票区间截止序号上限，空表示不限。
     * @param errorKeyword 错误码或失败原因模糊关键词。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    long countTasks(
        @Param("sendStatus") String sendStatus,
        @Param("taskType") String taskType,
        @Param("messageCode") String messageCode,
        @Param("targetParticipantCode") String targetParticipantCode,
        @Param("businessDate") LocalDate businessDate,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("errorKeyword") String errorKeyword,
        @Param("messageId") String messageId
    );

    /**
     * 统计全部下行任务的发送状态分布。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；按发送状态分组计数的 SQL 在映射文件中执行。
     *
     * @return 返回状态名称和状态数量组成的映射列表。
     */
    List<java.util.Map<String, Object>> countTaskStatuses();

    /**
     * 统计当前检索条件（不含发送状态条件）下的下行任务发送状态分布。
     *
     * <p>实现要点：用于顶部状态芯片与按条件一键重发失败按钮展示实时计数。
     *
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号片段。
     * @param targetParticipantCode 目标机构代码或名称片段。
     * @param businessDate 业务日期。
     * @param packageNo 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param errorKeyword 错误码或失败原因模糊关键词。
     *
     * @return 返回状态名称和状态数量组成的映射列表。
     */
    List<java.util.Map<String, Object>> countFilteredTaskStatuses(
        @Param("taskType") String taskType,
        @Param("messageCode") String messageCode,
        @Param("targetParticipantCode") String targetParticipantCode,
        @Param("businessDate") LocalDate businessDate,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("errorKeyword") String errorKeyword,
        @Param("messageId") String messageId
    );

    /**
     * 查询下行任务中出现过的目标机构代码及名称，供筛选下拉候选使用。
     *
     * <p>实现要点：关联 `sim_branch_participant` 解析简称或全称，未登记时名称为空。
     *
     * @return 返回包含 `target_code` 和 `target_name` 的映射列表。
     */
    List<java.util.Map<String, Object>> findDistinctTargets();

    /**
     * 查询全部下行任务关联的报文编号去重集合，供“报文号”下拉筛选使用。
     *
     * <p>实现要点：只读取 `sim_outbox` 关联到的报文实例编号，因此结果天然限定为下行报文，
     * 不会混入只在上行链路出现的报文编号；不受分页和当前筛选条件影响。
     *
     * @return 返回下行报文的报文编号列表；空集合表示还没有任何下行任务。
     */
    List<String> findDistinctMessageCodes();

    /**
     * 查询最老的待发送或等待重试任务的计划时间，用于积压时长指标。
     *
     * <p>实现要点：只统计 `PENDING` 和 `RETRY_WAIT`，不加载任务详情；无积压时返回 null。
     *
     * @return 最老待发送任务的计划时间。
     */
    LocalDateTime findOldestPendingScheduledAt();

    /**
     * 按可选筛选条件查询一批发送失败且所属计划未取消的任务，用于管理员批量重发。
     *
     * <p>实现要点：按任务主键倒序优先重发最新失败任务，避免历史积压抢占当次联调批次。
     *
     * @param limit 本次最多返回的任务数。
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号片段。
     * @param targetParticipantCode 目标机构代码或名称片段。
     * @param businessDate 业务日期。
     * @param packageNo 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param errorKeyword 错误码或失败原因模糊关键词。
     *
     * @return 返回发送失败任务列表；空集合表示没有可重发任务。
     */
    List<DownlinkTaskRecord> findFailedTasks(
        @Param("limit") int limit,
        @Param("taskType") String taskType,
        @Param("messageCode") String messageCode,
        @Param("targetParticipantCode") String targetParticipantCode,
        @Param("businessDate") LocalDate businessDate,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("errorKeyword") String errorKeyword
    );

    /**
     * 完成`reschedule`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param scheduledAt scheduledat业务时间。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param now now业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int reschedule(
        @Param("id") Long id,
        @Param("scheduledAt") LocalDateTime scheduledAt,
        @Param("reason") String reason,
        @Param("now") LocalDateTime now
    );

    /**
     * 将发送失败任务重新置为待发送，保留原报文和发送尝试记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；条件更新只命中未被计划取消的 `FAILED` 任务。
     *
     * @param id 业务记录数据库主键。
     * @param scheduledAt 人工重发时间。
     * @param reason 人工重发原因。
     * @param now 当前业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int requeueFailed(
        @Param("id") Long id,
        @Param("scheduledAt") LocalDateTime scheduledAt,
        @Param("reason") String reason,
        @Param("now") LocalDateTime now
    );

    /**
     * 完成任务对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param now now业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int cancelTask(
        @Param("id") Long id,
        @Param("reason") String reason,
        @Param("now") LocalDateTime now
    );

    /**
     * 完成`PlanTasks`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param planId plan业务标识。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param now now业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    /**
     * 将单条已失败下行任务置为已取消，用于历史失败积压的批量清理。
     *
     * @param id 待发送箱主键。
     * @param reason 清理取消原因。
     * @param now 操作时间。
     *
     * @return 受影响行数。
     */
    int cancelFailedTask(
        @Param("id") Long id,
        @Param("reason") String reason,
        @Param("now") LocalDateTime now
    );

    int cancelPlanTasks(
        @Param("planId") Long planId,
        @Param("reason") String reason,
        @Param("now") LocalDateTime now
    );

    /**
     * 按 SQL 条件更新`PlanStatus`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param planStatus plan状态码。
     * @param completedAt completedat业务时间。
     * @param now now业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updatePlanStatus(
        @Param("id") Long id,
        @Param("planStatus") String planStatus,
        @Param("completedAt") LocalDateTime completedAt,
        @Param("now") LocalDateTime now
    );

    /**
     * 完成`refreshPlanStatus`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param now now业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int refreshPlanStatus(
        @Param("id") Long id,
        @Param("now") LocalDateTime now
    );

    /**
     * 向数据库写入`Action`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertAction(DownlinkActionRecord record);

    /**
     * 从数据库读取`Actions`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param outboxId 待发送箱业务标识。
     *
     * @return 返回downlinkaction记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DownlinkActionRecord> findActions(@Param("outboxId") Long outboxId);

    /**
     * 从数据库读取`Attempts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param outboxId 待发送箱业务标识。
     *
     * @return 返回deliveryattempt记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DeliveryAttemptRecord> findAttempts(@Param("outboxId") Long outboxId);
}
