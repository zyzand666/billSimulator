package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DayEndCandidate;
import com.finance.billsim.domain.DayEndItemRecord;
import com.finance.billsim.domain.DayEndRunRecord;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 日终运行、明细、候选对象和状态推进的持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertRun`、`findRunById`、`findRunByIdForUpdate`、`findRunByAutoKey`、`findNextRunNo`、`findRuns`、`countRuns`、`startRun`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface DayEndMapper {
    /**
     * 向数据库写入`Run`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertRun(DayEndRunRecord record);

    /**
     * 从数据库读取`RunById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `DayEndRunRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DayEndRunRecord findRunById(@Param("id") Long id);

    /**
     * 从数据库读取`RunByIdForUpdate`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `DayEndRunRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DayEndRunRecord findRunByIdForUpdate(@Param("id") Long id);

    /**
     * 从数据库读取`RunByAutoKey`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param autoKey 自动key字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `DayEndRunRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DayEndRunRecord findRunByAutoKey(@Param("autoKey") String autoKey);

    /**
     * 从数据库读取`NextRunNo`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param jobCode job代码字符串值，具体格式由对应协议字段约束。
     * @param businessDate 业务日期业务日期。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int findNextRunNo(
        @Param("jobCode") String jobCode,
        @Param("businessDate") LocalDate businessDate
    );

    /**
     * 从数据库读取`Runs`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param jobCode job代码字符串值，具体格式由对应协议字段约束。
     * @param businessDate 业务日期业务日期。
     * @param runStatus run状态码。
     * @param keyword 运行号、触发原因或失败原因中的模糊关键字。
     * @param attention 是否只看失败或部分失败的运行。
     *
     * @return 返回dayendrun记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DayEndRunRecord> findRuns(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("jobCode") String jobCode,
        @Param("businessDate") LocalDate businessDate,
        @Param("runStatus") String runStatus,
        @Param("keyword") String keyword,
        @Param("attention") boolean attention
    );

    /**
     * 从数据库读取`Runs`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param jobCode job代码字符串值，具体格式由对应协议字段约束。
     * @param businessDate 业务日期业务日期。
     * @param runStatus run状态码。
     * @param keyword 运行号、触发原因或失败原因中的模糊关键字。
     * @param attention 是否只看失败或部分失败的运行。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    long countRuns(
        @Param("jobCode") String jobCode,
        @Param("businessDate") LocalDate businessDate,
        @Param("runStatus") String runStatus,
        @Param("keyword") String keyword,
        @Param("attention") boolean attention
    );

    /**
     * 查询指定业务日期每个任务最新一次运行，供日终看板使用。
     *
     * <p>实现要点：同一任务同一天可能有多次人工触发或重跑，只返回 id 最大的运行；
     * 没有运行的任务不返回，由服务层按任务编码补齐空节点。
     *
     * @param businessDate 需要聚合看板的业务日期，不能为空。
     *
     * @return 每个任务最新运行列表；空集合表示当日没有运行。
     */
    List<DayEndRunRecord> findLatestRunsForBusinessDate(
        @Param("businessDate") LocalDate businessDate
    );

    /**
     * 完成`startRun`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param startedAt startedat业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int startRun(
        @Param("id") Long id,
        @Param("startedAt") LocalDateTime startedAt
    );

    /**
     * 按 SQL 条件更新`RunTotal`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param totalCount totalcount数值，用于方法中的计数、序号或状态判断。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateRunTotal(@Param("id") Long id, @Param("totalCount") int totalCount);

    /**
     * 完成`refreshRunCounts`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int refreshRunCounts(@Param("id") Long id);

    /**
     * 完成`finishRun`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param lastError lasterror字符串值，具体格式由对应协议字段约束。
     * @param finishedAt finishedat业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int finishRun(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("lastError") String lastError,
        @Param("finishedAt") LocalDateTime finishedAt
    );

    /**
     * 完成请求撤销对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int requestCancel(@Param("id") Long id);

    /**
     * 从数据库读取`CancelRequested`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int findCancelRequested(@Param("id") Long id);

    /**
     * 向数据库写入明细记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertItem(DayEndItemRecord record);

    /**
     * 从数据库读取`Items`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param runId run业务标识。
     *
     * @return 返回dayend明细记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DayEndItemRecord> findItems(@Param("runId") Long runId);

    List<DayEndItemRecord> findItemsPage(
        @Param("runId") Long runId,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    long countItems(@Param("runId") Long runId);

    /**
     * 从数据库读取`RetryItems`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param runId run业务标识。
     *
     * @return 返回dayend明细记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DayEndItemRecord> findRetryItems(@Param("runId") Long runId);

    /**
     * 按 SQL 条件更新明细字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param startedAt startedat业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int claimItem(
        @Param("id") Long id,
        @Param("startedAt") LocalDateTime startedAt
    );

    /**
     * 完成明细对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param messageInstanceId 报文instance业务标识。
     * @param completedAt completedat业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int completeItem(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("resultCode") String resultCode,
        @Param("resultMessage") String resultMessage,
        @Param("messageInstanceId") Long messageInstanceId,
        @Param("completedAt") LocalDateTime completedAt
    );

    /**
     * 从数据库读取`DueBillCandidates`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessDate 业务日期业务日期。
     * @param expiryDueDate 业务日期次日，用于筛选到期前一日作废票据。
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回dayendcandidate结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DayEndCandidate> findDueBillCandidates(
        @Param("businessDate") LocalDate businessDate,
        @Param("expiryDueDate") LocalDate expiryDueDate,
        @Param("limit") int limit
    );

    /**
     * 从数据库读取`PromptPaymentCandidates`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessDate 业务日期业务日期。
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回dayendcandidate结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DayEndCandidate> findPromptPaymentCandidates(
        @Param("businessDate") LocalDate businessDate,
        @Param("limit") int limit
    );

    /**
     * 查询到期日当天需要自动发起提示付款的票据候选。
     *
     * <p>包含商票、银票/财票以及冻结/止付票据；冻结/止付由业务层转成需应答分支，
     * 不能在候选查询阶段直接排除。
     *
     * @param businessDate 业务日期业务日期。
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回到期自动提示付款候选列表。
     */
    List<DayEndCandidate> findMaturityPromptCandidates(
        @Param("businessDate") LocalDate businessDate,
        @Param("limit") int limit
    );

    /**
     * 从数据库读取`QueuedClearingCandidates`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回dayendcandidate结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DayEndCandidate> findQueuedClearingCandidates(@Param("limit") int limit);

    /**
     * 查询截至指定业务日期仍未应答的提示付款申请。
     *
     * <p>实现要点：只取 `PROMPT_PAYMENT` 且业务状态待应答、付款状态 APPLIED 的记录，
     * 并按付款记录的 `settlement_date`（申请/结算业务日期）判断是否已到日终，不使用实际时间列。
     *
     * @param businessDate 日终业务日期，只处理申请业务日期不晚于该日期的记录。
     * @param limit 单次最大处理条数。
     *
     * @return 返回待自动拒付的候选列表。
     */
    List<DayEndCandidate> findPromptPaymentAutoRejectCandidates(
        @Param("businessDate") LocalDate businessDate,
        @Param("limit") int limit
    );

    /**
     * 查询日终需要清退的未应答业务案例。
     *
     * <p>覆盖保证、质押、质押解除、贴现和追索同意清偿；到期前一日或申请当日日终清退。
     *
     * @param businessDate 日终业务日期。
     * @param expiryDueDate 到期前一日（businessDate + 1）。
     * @param limit 单次上限。
     * @return 返回待清退业务案例候选。
     */
    List<DayEndCandidate> findPendingBusinessCandidates(
        @Param("businessDate") LocalDate businessDate,
        @Param("expiryDueDate") LocalDate expiryDueDate,
        @Param("nextDayStart") LocalDateTime nextDayStart,
        @Param("limit") int limit
    );

    /**
     * 从数据库读取`BillByIdForUpdate`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `BillRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BillRecord findBillByIdForUpdate(@Param("id") Long id);

    /**
     * 按 SQL 条件把到期票据推进为「已到期」并写入逾期标志，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：按票交所口径，到期日当日日终未结清即逾期；同一语句同时写入到期状态、
     * 逾期标志和逾期日期，逾期日期取票据自身的到期日，避免补跑时使用运行日期。
     *
     * @param id 业务记录数据库主键。
     * @param versionNo 票据乐观锁版本号。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int markBillMaturedAndOverdue(
        @Param("id") Long id,
        @Param("versionNo") Long versionNo
    );
}
