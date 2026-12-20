package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.BillFreezeRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 冻结和解除冻结事件持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insert`、`findByBillId`、`findLatestActive`、`markActiveReleased`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface BillFreezeMapper {
    /**
     * 向数据库写入`insert`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insert(BillFreezeRecord record);

    /**
     * 从数据库读取`BillId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回票据冻结记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<BillFreezeRecord> findByBillId(@Param("billId") Long billId);

    /**
     * 从数据库读取`LatestActive`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回匹配的 `BillFreezeRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BillFreezeRecord findLatestActive(@Param("billId") Long billId);

    /**
     * 按 SQL 条件更新`ActiveReleased`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     */
    void markActiveReleased(@Param("billId") Long billId);
}
