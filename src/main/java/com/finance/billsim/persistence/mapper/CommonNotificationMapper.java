package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.CommonNotificationRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 通用业务通知幂等记录的持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `findByIdempotencyKey`、`insert`、`markGenerated`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface CommonNotificationMapper {
    /**
     * 从数据库读取`IdempotencyKey`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param idempotencyKey idempotencykey字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `CommonNotificationRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    CommonNotificationRecord findByIdempotencyKey(
        @Param("idempotencyKey") String idempotencyKey
    );

    /**
     * 向数据库写入`insert`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insert(CommonNotificationRecord record);

    /**
     * 按 SQL 条件更新生成字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param messageInstanceId 报文instance业务标识。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int markGenerated(
        @Param("id") Long id,
        @Param("messageInstanceId") Long messageInstanceId,
        @Param("resultMessage") String resultMessage
    );
}
