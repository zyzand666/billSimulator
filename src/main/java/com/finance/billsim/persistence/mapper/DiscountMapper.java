package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.DiscountRedemptionRecord;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 贴现、回购赎回及贴现清算通知持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertDiscount`、`findDiscountByBusinessCaseId`、`findDiscountById`、`findActiveRepoDiscountForUpdate`、`findRepoDiscountByIdForUpdate`、`updateDiscountStatus`、`updateDiscountSettlement`、`markDiscountRedeemed`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface DiscountMapper {
    /**
     * 向数据库写入贴现记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertDiscount(DiscountRecord record);

    /**
     * 从数据库读取`DiscountByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `DiscountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DiscountRecord findDiscountByBusinessCaseId(@Param("businessCaseId") Long businessCaseId);

    /**
     * 从数据库读取`DiscountById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `DiscountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DiscountRecord findDiscountById(@Param("id") Long id);

    /**
     * 按票据包号读取最近一笔贴现关系，供或有追偿通知定位贴现行和贴现保证人。
     *
     * <p>实现要点：同一票据可能先贴现后回购，按主键倒序取最近一笔；不限制业务状态，
     * 以便清算失败时即使贴现关系已结束仍能追溯历史当事人。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回最近一笔贴现记录；未命中时返回 `null`。
     */
    DiscountRecord findLatestDiscountByPackage(@Param("packageNo") String packageNo);

    /**
     * 按票据主键读取最近一笔已生效或已完成的贴现关系。
     *
     * <p>实现要点：只返回 ACTIVE/COMPLETED/SETTLED 状态，避免把刚落库、尚未签收的
     * 贴现申请当作已贴现票据；同一子票可能多次贴现时按主键倒序取最近一笔。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回最近一笔有效贴现记录；未命中时返回 `null`。
     */
    DiscountRecord findLatestCompletedDiscountByBillId(@Param("billId") Long billId);

    /**
     * 从数据库读取`ActiveRepoDiscountForUpdate`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回匹配的 `DiscountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DiscountRecord findActiveRepoDiscountForUpdate(@Param("packageNo") String packageNo);

    /**
     * 从数据库读取`RepoDiscountByIdForUpdate`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `DiscountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DiscountRecord findRepoDiscountByIdForUpdate(@Param("id") Long id);

    /**
     * 按 SQL 条件更新贴现状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updateDiscountStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 按 SQL 条件更新贴现结算字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param clearingOrderNo 清算orderno号码。
     * @param settlementStatus 结算状态码。
     * @param settlementResultCode 结算结果代码字符串值，具体格式由对应协议字段约束。
     * @param settlementFailureCode 结算失败代码字符串值，具体格式由对应协议字段约束。
     * @param settlementNoticeMessageInstanceId 结算通知相关报文实例数据库主键。
     * @param settlementCompletedAt 结算completedat业务时间。
     */
    void updateDiscountSettlement(
        @Param("id") Long id,
        @Param("clearingOrderNo") String clearingOrderNo,
        @Param("settlementStatus") String settlementStatus,
        @Param("settlementResultCode") String settlementResultCode,
        @Param("settlementFailureCode") String settlementFailureCode,
        @Param("settlementNoticeMessageInstanceId") Long settlementNoticeMessageInstanceId,
        @Param("settlementCompletedAt") LocalDateTime settlementCompletedAt
    );

    /**
     * 按 SQL 条件更新`DiscountRedeemed`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void markDiscountRedeemed(
        @Param("id") Long id,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 从数据库读取`RepoDiscountsDueBefore`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param date 日期业务日期。
     *
     * @return 返回贴现记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<DiscountRecord> findRepoDiscountsDueBefore(@Param("date") LocalDate date);

    List<DiscountRecord> findRepoDiscountsDueBeforeLimited(
        @Param("date") LocalDate date,
        @Param("limit") int limit
    );

    /**
     * 按 SQL 条件更新`DiscountOverdue`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     */
    void markDiscountOverdue(@Param("id") Long id);

    /**
     * 向数据库写入赎回记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertRedemption(DiscountRedemptionRecord record);

    /**
     * 从数据库读取`RedemptionByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `DiscountRedemptionRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    /**
     * 按票据包号加行锁查询所有活跃回购贴现记录，支持拆包多笔回购按区间匹配。
     *
     * @param packageNo 票据包号。
     * @return 活跃回购贴现列表。
     */
    List<DiscountRecord> findActiveRepoDiscountsForUpdate(@Param("packageNo") String packageNo);

    /**
     * 按贴现记录主键查询关联的回购赎回记录。
     *
     * @param discountId 贴现记录主键。
     * @return 最近一条赎回记录；不存在时返回 null。
     */
    DiscountRedemptionRecord findRedemptionByDiscountId(@Param("discountId") Long discountId);

    DiscountRedemptionRecord findRedemptionByBusinessCaseId(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 按 SQL 条件更新赎回状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updateRedemptionStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );
}
