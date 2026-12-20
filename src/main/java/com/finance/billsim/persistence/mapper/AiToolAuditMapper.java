package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.AiToolAuditRecord;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * AI 工具调用审计持久化 Mapper（对应 {@code sim_ai_tool_audit}）。
 *
 * <p>遵循跨 PostgreSQL 16 / 达梦 DM8 / GaussDB / H2 可移植 SQL 约束，
 * 分页统一采用标准 {@code OFFSET ... ROWS FETCH NEXT ... ROWS ONLY} 语法。
 */
@Mapper
public interface AiToolAuditMapper {

    /**
     * 写入单条 AI 工具调用审计记录。
     *
     * @param record 待持久化的审计记录对象。
     */
    void insertAudit(AiToolAuditRecord record);

    /**
     * 按通道类型、工具名、结果状态与关键字分页查询 AI 审计流。
     *
     * @param channelType 调用通道过滤条件，可为空。
     * @param toolName 工具名称精确过滤条件，可为空。
     * @param resultStatus 执行状态过滤条件，可为空。
     * @param keyword 模糊检索关键字（匹配工具名、结果摘要或入参片段），可为空。
     * @param offset 分页偏移量。
     * @param limit 单页最大返回条数。
     * @return 按主键倒序排列的审计记录列表。
     */
    List<AiToolAuditRecord> findAuditPage(
        @Param("channelType") String channelType,
        @Param("toolName") String toolName,
        @Param("resultStatus") String resultStatus,
        @Param("keyword") String keyword,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    /**
     * 统计满足筛选条件的 AI 审计记录总数。
     *
     * @param channelType 调用通道过滤条件，可为空。
     * @param toolName 工具名称精确过滤条件，可为空。
     * @param resultStatus 执行状态过滤条件，可为空。
     * @param keyword 模糊检索关键字，可为空。
     * @return 符合条件的记录总数。
     */
    long countAudit(
        @Param("channelType") String channelType,
        @Param("toolName") String toolName,
        @Param("resultStatus") String resultStatus,
        @Param("keyword") String keyword
    );

    /**
     * 统计指定时间点之后产生的审计调用总量。
     *
     * @param since 起始时间戳（含）。
     * @return 该时间点之后的调用次数。
     */
    long countSince(@Param("since") LocalDateTime since);

    /**
     * 统计指定时间点之后特定结果状态的审计调用次数。
     *
     * @param since 起始时间戳（含）。
     * @param resultStatus 结果状态码（如 {@code SUCCESS} / {@code ERROR} / {@code DENIED}）。
     * @return 符合条件的调用次数。
     */
    long countStatusSince(
        @Param("since") LocalDateTime since,
        @Param("resultStatus") String resultStatus
    );
}
