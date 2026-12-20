package com.finance.billsim.persistence.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 仿真流水号和票据包号持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `ensureSequence`、`lockValue`、`increment`、`findValue`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface SequenceMapper {
    /**
     * 完成`Sequence`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param sequenceName sequence名称字符串值，具体格式由对应协议字段约束。
     */
    void ensureSequence(@Param("sequenceName") String sequenceName);

    /**
     * 从数据库读取锁定值，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param sequenceName sequence名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    Long lockValue(@Param("sequenceName") String sequenceName);

    /**
     * 按 SQL 条件更新`increment`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param sequenceName sequence名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int increment(@Param("sequenceName") String sequenceName);

    /**
     * 从数据库读取值，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param sequenceName sequence名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    Long findValue(@Param("sequenceName") String sequenceName);
}
