package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.DiscountLedgerRecord;
import com.finance.billsim.domain.DiscountLedgerSummary;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 贴现台账跨表只读查询持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `findPage`、`count`、`summarize`、`findById`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface DiscountLedgerMapper {
    /**
     * 从数据库读取`Page`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param dateFrom 日期from业务日期。
     * @param dateTo 日期至业务日期。
     * @param businessCategory 票据业务类别。
     * @param businessStatus 业务案例的最新状态。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param applicantParticipantCode applicant相关直接参与者代码。
     * @param investorParticipantCode investor相关直接参与者代码。
     * @param clearingOrderNo 清算orderno号码。
     *
     * @return 返回贴现ledger记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DiscountLedgerRecord> findPage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("dateFrom") LocalDate dateFrom,
        @Param("dateTo") LocalDate dateTo,
        @Param("businessCategory") String businessCategory,
        @Param("businessStatus") String businessStatus,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("applicantParticipantCode") String applicantParticipantCode,
        @Param("investorParticipantCode") String investorParticipantCode,
        @Param("clearingOrderNo") String clearingOrderNo
    );

    /**
     * 从数据库读取`count`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param dateFrom 日期from业务日期。
     * @param dateTo 日期至业务日期。
     * @param businessCategory 票据业务类别。
     * @param businessStatus 业务案例的最新状态。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param applicantParticipantCode applicant相关直接参与者代码。
     * @param investorParticipantCode investor相关直接参与者代码。
     * @param clearingOrderNo 清算orderno号码。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    long count(
        @Param("dateFrom") LocalDate dateFrom,
        @Param("dateTo") LocalDate dateTo,
        @Param("businessCategory") String businessCategory,
        @Param("businessStatus") String businessStatus,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("applicantParticipantCode") String applicantParticipantCode,
        @Param("investorParticipantCode") String investorParticipantCode,
        @Param("clearingOrderNo") String clearingOrderNo
    );

    /**
     * 完成`marize`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param dateFrom 日期from业务日期。
     * @param dateTo 日期至业务日期。
     * @param businessCategory 票据业务类别。
     * @param businessStatus 业务案例的最新状态。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param applicantParticipantCode applicant相关直接参与者代码。
     * @param investorParticipantCode investor相关直接参与者代码。
     * @param clearingOrderNo 清算orderno号码。
     *
     * @return 返回 `DiscountLedgerSummary` 类型的处理结果。
     */
    DiscountLedgerSummary summarize(
        @Param("dateFrom") LocalDate dateFrom,
        @Param("dateTo") LocalDate dateTo,
        @Param("businessCategory") String businessCategory,
        @Param("businessStatus") String businessStatus,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("applicantParticipantCode") String applicantParticipantCode,
        @Param("investorParticipantCode") String investorParticipantCode,
        @Param("clearingOrderNo") String clearingOrderNo
    );

    /**
     * 从数据库读取`Id`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `DiscountLedgerRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DiscountLedgerRecord findById(@Param("id") Long id);
}
