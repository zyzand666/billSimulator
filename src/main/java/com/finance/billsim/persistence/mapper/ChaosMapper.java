package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.ChaosEventRecord;
import com.finance.billsim.domain.ChaosRuleRecord;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 混沌工程故障规则与命中事件持久化 Mapper（对应 {@code sim_chaos_rule} 与 {@code sim_chaos_event}）。
 *
 * <p><b>职责契约：</b>严格遵循跨三库（PostgreSQL 16 / DM8 / GaussDB / H2）可移植 SQL 规范，
 * 只声明持久化读写契约，不承载业务编排决策。
 */
@Mapper
public interface ChaosMapper {

    /** 写入新的混沌故障规则。 */
    void insertRule(ChaosRuleRecord record);

    /** 按主键查询单条混沌规则。 */
    ChaosRuleRecord findRuleById(@Param("id") Long id);

    /** 分页查询混沌规则列表。 */
    List<ChaosRuleRecord> findRules(
        @Param("ruleStatus") String ruleStatus,
        @Param("direction") String direction,
        @Param("faultType") String faultType,
        @Param("targetChannelCode") String targetChannelCode,
        @Param("targetPackageNo") String targetPackageNo,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    /** 统计符合条件的混沌规则总数。 */
    long countRules(
        @Param("ruleStatus") String ruleStatus,
        @Param("direction") String direction,
        @Param("faultType") String faultType,
        @Param("targetChannelCode") String targetChannelCode,
        @Param("targetPackageNo") String targetPackageNo
    );

    /** 查询指定方向当前未过期且未达命中上限的活跃规则。 */
    List<ChaosRuleRecord> findActiveRulesByDirection(
        @Param("direction") String direction,
        @Param("now") LocalDateTime now
    );

    /** 统计当前有效活跃的混沌规则数。 */
    long countActiveRules(@Param("now") LocalDateTime now);

    /** 手动停用指定活跃规则。 */
    int disableRule(
        @Param("id") Long id,
        @Param("now") LocalDateTime now
    );

    /** 紧急熔断：停用全部当前处于 ACTIVE 状态的混沌规则。 */
    int disableAllActive(@Param("now") LocalDateTime now);

    /** 将已过期的活跃规则批量标记为 EXPIRED。 */
    int expireDueRules(@Param("now") LocalDateTime now);

    /** 原子递增命中次数；达到 max_hits 时自动将状态置为 EXHAUSTED。 */
    int incrementHitCount(
        @Param("id") Long id,
        @Param("now") LocalDateTime now
    );

    /** 写入单条混沌命中事件。 */
    void insertEvent(ChaosEventRecord record);

    /** 分页查询混沌命中审计事件。 */
    List<ChaosEventRecord> findEvents(
        @Param("ruleId") Long ruleId,
        @Param("faultType") String faultType,
        @Param("direction") String direction,
        @Param("channelCode") String channelCode,
        @Param("packageNo") String packageNo,
        @Param("messageInstanceId") Long messageInstanceId,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    /** 统计符合条件的混沌命中事件总数。 */
    long countEvents(
        @Param("ruleId") Long ruleId,
        @Param("faultType") String faultType,
        @Param("direction") String direction,
        @Param("channelCode") String channelCode,
        @Param("packageNo") String packageNo,
        @Param("messageInstanceId") Long messageInstanceId
    );

    /** 统计指定时间之后的混沌命中事件数。 */
    long countEventsSince(@Param("since") LocalDateTime since);

    /** 统计指定规则对指定 Outbox 任务的已命中次数（用于防重复延后与 DROP_OR_FAIL 次数判断）。 */
    int countEventsByRuleAndOutbox(
        @Param("ruleId") Long ruleId,
        @Param("outboxTaskId") Long outboxTaskId
    );

    /** 批量按报文实例 ID 列表查询关联的混沌事件（供实景因果泳道展示）。 */
    List<ChaosEventRecord> findEventsByMessageIds(
        @Param("messageIds") List<Long> messageIds
    );

    /** 批量按 Outbox 任务 ID 列表查询关联的混沌事件（供实景因果泳道展示）。 */
    List<ChaosEventRecord> findEventsByOutboxIds(
        @Param("outboxIds") List<Long> outboxIds
    );
}
