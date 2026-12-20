package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.BusinessDateState;
import com.finance.billsim.domain.BusinessDateSwitchRecord;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 票交所业务日期状态和切日历史的持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明单行业务日期状态、切日历史和日终完成情况的 SQL；
 * 是否允许切日、下发哪些通知由服务层决定。
 * <p><b>结构说明：</b>核心契约包括 `findState`、`lockState`、`initializeState`、`updateState`、
 * `insertSwitch`、`nextSwitchId`、`findSucceededJobCodes`。
 * <p><b>关键不变量：</b>`lockState` 必须使用行锁；`updateState` 必须带版本号条件；查询不得隐式改变状态。
 */
@Mapper
public interface BusinessDateMapper {
    /**
     * 读取单行业务日期状态。
     *
     * @return 返回状态行；未初始化时可能返回空。
     */
    BusinessDateState findState();

    /**
     * 对业务日期状态行加行锁并读取。
     *
     * @return 返回被锁定的状态行。
     */
    BusinessDateState lockState();

    /**
     * 把哨兵日期初始化为指定业务日期。
     *
     * <p>实现要点：只有当前日期仍为 `1900-01-01` 时才更新，保证并发初始化幂等。
     *
     * @param businessDate 初始化业务日期。
     * @param updatedAt 初始化实际时间。
     *
     * @return 返回数据库受影响行数。
     */
    int initializeState(
        @Param("businessDate") LocalDate businessDate,
        @Param("updatedAt") LocalDateTime updatedAt
    );

    /**
     * 按版本号条件更新业务日期。
     *
     * @param businessDate 新业务日期。
     * @param previousBusinessDate 切日前业务日期。
     * @param systemStatus 新系统状态，`SS00` 营业阶段或 `SS01` 日终阶段。
     * @param versionNo 旧版本号。
     * @param switchedAt 切日实际时间。
     * @param operatorId 操作人或任务标识。
     * @param reason 切日原因。
     *
     * @return 返回数据库受影响行数。
     */
    int updateState(
        @Param("businessDate") LocalDate businessDate,
        @Param("previousBusinessDate") LocalDate previousBusinessDate,
        @Param("systemStatus") String systemStatus,
        @Param("versionNo") Long versionNo,
        @Param("switchedAt") LocalDateTime switchedAt,
        @Param("operatorId") String operatorId,
        @Param("reason") String reason
    );

    /**
     * 只更新系统状态，不改变业务日期。
     *
     * @param systemStatus 新系统状态。
     * @param versionNo 旧版本号。
     * @param changedAt 变更实际时间。
     * @param operatorId 操作人或任务标识。
     * @param reason 变更原因。
     *
     * @return 返回数据库受影响行数。
     */
    int updateStatus(
        @Param("systemStatus") String systemStatus,
        @Param("versionNo") Long versionNo,
        @Param("changedAt") LocalDateTime changedAt,
        @Param("operatorId") String operatorId,
        @Param("reason") String reason
    );

    /**
     * 读取下一个切日历史主键。
     *
     * <p>实现要点：调用方必须已持有业务日期状态行锁，保证同一时刻只有一个切日事务分配主键。
     *
     * @return 返回下一个可用主键。
     */
    Long nextSwitchId();

    /**
     * 写入一条切日历史。
     *
     * @param record 切日历史记录。
     */
    void insertSwitch(BusinessDateSwitchRecord record);

    /**
     * 查询指定业务日期已成功的日终任务编码。
     *
     * @param businessDate 业务日期。
     *
     * @return 返回已成功任务编码列表。
     */
    List<String> findSucceededJobCodes(@Param("businessDate") LocalDate businessDate);

    /**
     * 查询最近切日历史。
     *
     * @param limit 返回条数。
     *
     * @return 返回按切日时间倒序的切日历史。
     */
    List<BusinessDateSwitchRecord> findRecentSwitches(@Param("limit") int limit);
}
