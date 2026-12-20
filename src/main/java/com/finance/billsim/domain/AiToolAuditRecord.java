package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * AI 工具调用审计实体，映射持久化表 {@code sim_ai_tool_audit}。
 *
 * <p>记录来自 MCP Streamable HTTP、MCP SSE、零依赖 CLI 与语义 REST 入口的每一次工具调用，
 * 包含调用通道、工具名、来源 IP、脱敏入参 JSON、执行结果状态、结果摘要与耗时。
 */
@Data
public class AiToolAuditRecord {
    /** 主键标识，由 {@code sim_sequence.AI_TOOL_AUDIT_ID} 分配。 */
    private Long id;
    /** 调用通道类型：{@code MCP_HTTP} / {@code MCP_SSE} / {@code AI_CLI} / {@code AI_REST}。 */
    private String channelType;
    /** 被调用的原子工具名称或受拒访问端点名称。 */
    private String toolName;
    /** 调用方客户端 IP 地址。 */
    private String clientIp;
    /** 经截断保护的调用入参 JSON 字符串。 */
    private String argumentsJson;
    /** 执行结果状态：{@code SUCCESS} / {@code ERROR} / {@code DENIED}。 */
    private String resultStatus;
    /** 可读的执行结果摘要或拒绝原因。 */
    private String resultSummary;
    /** 本次工具调用服务端耗时（毫秒）。 */
    private Long elapsedMs;
    /** 审计记录创建时间。 */
    private LocalDateTime createdAt;
}
