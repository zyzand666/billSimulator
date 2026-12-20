package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.CancellationRecord;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 撤销类业务记录持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insert`、`findPage`、`count`、`findById`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface CancellationMapper {
    /**
     * 向数据库写入`insert`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insert(CancellationRecord record);

    /**
     * 从数据库读取`Page`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param businessDate 业务日期业务日期。
     * @param cancelType 撤销类型代码。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param status 需要写入或查询的业务状态。
     *
     * @return 返回cancellation记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<CancellationRecord> findPage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("businessDate") LocalDate businessDate,
        @Param("cancelType") String cancelType,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("status") String status,
        @Param("messageId") String messageId,
        @Param("reasonKeyword") String reasonKeyword
    );

    /**
     * 按筛选条件统计撤销记录总条数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 与分页查询共用筛选条件。
     *
     * @param businessDate 业务日期。
     * @param cancelType 撤销类型代码。
     * @param packageNo 30 位 CPES 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param status 结果状态码。
     * @param messageId 撤销报文消息 ID 片段。
     * @param reasonKeyword 原因码或原因说明关键词。
     *
     * @return 返回匹配记录总条数。
     */
    long count(
        @Param("businessDate") LocalDate businessDate,
        @Param("cancelType") String cancelType,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("status") String status,
        @Param("messageId") String messageId,
        @Param("reasonKeyword") String reasonKeyword
    );

    /**
     * 统计当前基础检索条件（不含状态条件）下各撤销结果状态的分布条数。
     *
     * <p>实现要点：用于页面顶部快捷状态芯片展示实时计数。
     *
     * @param businessDate 业务日期。
     * @param cancelType 撤销类型代码。
     * @param packageNo 30 位 CPES 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param messageId 撤销报文消息 ID 片段。
     * @param reasonKeyword 原因码或原因说明关键词。
     *
     * @return 返回按状态分组的计数行列表。
     */
    List<Map<String, Object>> countStatusSummary(
        @Param("businessDate") LocalDate businessDate,
        @Param("cancelType") String cancelType,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("messageId") String messageId,
        @Param("reasonKeyword") String reasonKeyword
    );

    /**
     * 从数据库读取`Id`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `CancellationRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    CancellationRecord findById(@Param("id") Long id);

    /**
     * 按业务案例查询撤销记录。
     *
     * <p>实现要点：用于不得转让撤销的待应答流程，在 CIM.004 返回后回写结果。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的撤销记录；未命中时返回 `null`。
     */
    CancellationRecord findByBusinessCaseId(@Param("businessCaseId") Long businessCaseId);

    /**
     * 更新不得转让撤销记录的最终结果。
     *
     * <p>实现要点：只更新状态、原因和完成时间，不改变撤销类型和票据关联。
     *
     * @param id 撤销记录主键。
     * @param status 最终状态，例如 SUCCEEDED、REJECTED。
     * @param reasonCode 撤销结果原因代码，例如 CANCEL_SUCCEEDED。
     * @param reasonText 撤销结果的可读说明。
     * @param newBillStatus 撤销后的票据状态。
     */
    void updateResult(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("reasonCode") String reasonCode,
        @Param("reasonText") String reasonText,
        @Param("newBillStatus") String newBillStatus
    );
}
