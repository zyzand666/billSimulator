package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.OutboxRecord;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 事务性下行发件箱和投递尝试持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insert`、`findDue`、`claim`、`countOwnedClaim`、`markSent`、`markRetry`、`markFailed`、`insertDeliveryAttempt`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface OutboxMapper {
    /**
     * 向数据库写入`insert`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insert(OutboxRecord record);

    /**
     * 从数据库读取到期，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param now now业务时间。
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回待发送箱记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<OutboxRecord> findDue(
        @Param("now") LocalDateTime now,
        @Param("limit") int limit
    );

    /**
     * 按 SQL 条件更新`claim`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param lockOwner 当前抢占 Outbox 发送权的唯一工作者标识。
     * @param lockUntil 发送权租约的截止时间。
     * @param now now业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int claim(
        @Param("id") Long id,
        @Param("lockOwner") String lockOwner,
        @Param("lockUntil") LocalDateTime lockUntil,
        @Param("now") LocalDateTime now
    );

    /**
     * 从数据库读取`OwnedClaim`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param lockOwner 当前抢占 Outbox 发送权的唯一工作者标识。
     * @param now now业务时间。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countOwnedClaim(
        @Param("id") Long id,
        @Param("lockOwner") String lockOwner,
        @Param("now") LocalDateTime now
    );

    /**
     * 按 SQL 条件更新`Sent`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param now now业务时间。
     */
    void markSent(
        @Param("id") Long id,
        @Param("now") LocalDateTime now
    );

    /**
     * 原子同步回调地址并标记 Outbox 为 {@code SENT}（避免压测发射期拆成两次 UPDATE 引发双倍拦截器开销）。
     */
    void markSentWithEndpoint(
        @Param("id") Long id,
        @Param("endpointUrl") String endpointUrl,
        @Param("now") LocalDateTime now
    );

    /**
     * 仅当当前任务仍为 `CLAIMED` 且归属指定 `lockOwner` 时标记为 `SENT`。
     *
     * @param id 业务记录数据库主键。
     * @param lockOwner 当前持有发送权的工作者标识。
     * @param now 更新时间。
     *
     * @return 受影响行数。
     */
    int markSentOwned(
        @Param("id") Long id,
        @Param("lockOwner") String lockOwner,
        @Param("now") LocalDateTime now
    );

    /**
     * 按 SQL 条件更新`Retry`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param retryCount retrycount数值，用于方法中的计数、序号或状态判断。
     * @param nextRetryAt 下一个retryat业务时间。
     * @param errorCode error代码字符串值，具体格式由对应协议字段约束。
     * @param errorMessage error报文字符串值，具体格式由对应协议字段约束。
     * @param now now业务时间。
     */
    void markRetry(
        @Param("id") Long id,
        @Param("retryCount") int retryCount,
        @Param("nextRetryAt") LocalDateTime nextRetryAt,
        @Param("errorCode") String errorCode,
        @Param("errorMessage") String errorMessage,
        @Param("now") LocalDateTime now
    );

    /**
     * 仅当当前任务仍为 `CLAIMED` 且归属指定 `lockOwner` 时标记为 `RETRY_WAIT`。
     *
     * @param id 业务记录数据库主键。
     * @param lockOwner 当前持有发送权的工作者标识。
     * @param retryCount 已重试次数。
     * @param nextRetryAt 下次重试时间。
     * @param errorCode 错误码。
     * @param errorMessage 错误摘要。
     * @param now 更新时间。
     *
     * @return 受影响行数。
     */
    int markRetryOwned(
        @Param("id") Long id,
        @Param("lockOwner") String lockOwner,
        @Param("retryCount") int retryCount,
        @Param("nextRetryAt") LocalDateTime nextRetryAt,
        @Param("errorCode") String errorCode,
        @Param("errorMessage") String errorMessage,
        @Param("now") LocalDateTime now
    );

    /**
     * 仅当当前任务仍为 `CLAIMED` 且归属指定 `lockOwner` 时将其无损延后重排（不增加重试计数，供混沌 DELAY / REORDER 使用）。
     *
     * @param id 业务记录数据库主键。
     * @param lockOwner 当前持有发送权的工作者标识。
     * @param nextRetryAt 延后至下次允许投递的时间。
     * @param reasonCode 延后原因码。
     * @param reasonMessage 延后原因说明。
     * @param now 更新时间。
     *
     * @return 受影响行数。
     */
    int deferOwned(
        @Param("id") Long id,
        @Param("lockOwner") String lockOwner,
        @Param("nextRetryAt") LocalDateTime nextRetryAt,
        @Param("reasonCode") String reasonCode,
        @Param("reasonMessage") String reasonMessage,
        @Param("now") LocalDateTime now
    );

    /**
     * 按 SQL 条件更新失败字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param errorCode error代码字符串值，具体格式由对应协议字段约束。
     * @param errorMessage error报文字符串值，具体格式由对应协议字段约束。
     * @param now now业务时间。
     */
    void markFailed(
        @Param("id") Long id,
        @Param("errorCode") String errorCode,
        @Param("errorMessage") String errorMessage,
        @Param("now") LocalDateTime now
    );

    /**
     * 原子同步回调地址并标记 Outbox 为 {@code FAILED}（避免压测发射期拆成两次 UPDATE）。
     */
    void markFailedWithEndpoint(
        @Param("id") Long id,
        @Param("endpointUrl") String endpointUrl,
        @Param("errorCode") String errorCode,
        @Param("errorMessage") String errorMessage,
        @Param("now") LocalDateTime now
    );

    /**
     * 仅当当前任务仍为 `CLAIMED` 且归属指定 `lockOwner` 时标记为 `FAILED`。
     *
     * @param id 业务记录数据库主键。
     * @param lockOwner 当前持有发送权的工作者标识。
     * @param errorCode 错误码。
     * @param errorMessage 错误摘要。
     * @param now 更新时间。
     *
     * @return 受影响行数。
     */
    int markFailedOwned(
        @Param("id") Long id,
        @Param("lockOwner") String lockOwner,
        @Param("errorCode") String errorCode,
        @Param("errorMessage") String errorMessage,
        @Param("now") LocalDateTime now
    );

    /**
     * 向数据库写入`DeliveryAttempt`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    /**
     * 更新待发送箱任务的实际回调地址，便于热切回调地址后同步展示最新投递目标。
     *
     * @param id 业务记录数据库主键。
     * @param endpointUrl 更新后的回调地址。
     * @param now 更新时间。
     */
    void updateEndpointUrl(
        @Param("id") Long id,
        @Param("endpointUrl") String endpointUrl,
        @Param("now") LocalDateTime now
    );

    void updateRouteResolution(
        @Param("id") Long id,
        @Param("endpointUrl") String endpointUrl,
        @Param("routeMatchType") String routeMatchType,
        @Param("routeMatchLabel") String routeMatchLabel,
        @Param("now") LocalDateTime now
    );

    int updateRouteOverrideAndRequeue(
        @Param("id") Long id,
        @Param("routeOverrideUrl") String routeOverrideUrl,
        @Param("endpointUrl") String endpointUrl,
        @Param("routeMatchType") String routeMatchType,
        @Param("routeMatchLabel") String routeMatchLabel,
        @Param("scheduledAt") LocalDateTime scheduledAt,
        @Param("reason") String reason,
        @Param("now") LocalDateTime now
    );

    void insertDeliveryAttempt(DeliveryAttemptRecord record);

    /**
     * 取消尚未发射的压测蓄水 Outbox 任务，防止后续被误发。
     */
    int cancelStagedOutbox(
        @Param("id") Long id,
        @Param("reason") String reason,
        @Param("now") LocalDateTime now
    );
}
