package com.finance.billsim.service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 原子工具单次执行的统一返回包，供 MCP Server、语义 REST 接口与剧本执行器消费。
 */
public class AiToolExecutionResult {
    private final Long auditId;
    private final String toolName;
    private final String channelType;
    private final boolean success;
    private final String resultStatus;
    private final String summary;
    private final long elapsedMs;
    private final Object data;
    private final String errorCode;
    private final String errorMessage;
    private final Map<String, Object> recoveryHint;

    /**
     * 构造成功或失败的原子工具执行结果。
     *
     * @param auditId 落库的审计主键。
     * @param toolName 被调用工具名称。
     * @param channelType 调用通道类型。
     * @param success 是否执行成功。
     * @param resultStatus 审计状态码（{@code SUCCESS} / {@code ERROR} / {@code DENIED}）。
     * @param summary 一句话结果摘要。
     * @param elapsedMs 执行耗时（毫秒）。
     * @param data 成功时的结构化返回数据。
     * @param errorCode 失败时的机器可读错误码。
     * @param errorMessage 失败时的可读错误信息。
     */
    public AiToolExecutionResult(
        Long auditId,
        String toolName,
        String channelType,
        boolean success,
        String resultStatus,
        String summary,
        long elapsedMs,
        Object data,
        String errorCode,
        String errorMessage
    ) {
        this(
            auditId,
            toolName,
            channelType,
            success,
            resultStatus,
            summary,
            elapsedMs,
            data,
            errorCode,
            errorMessage,
            null
        );
    }

    /**
     * 构造可携带结构化错误自愈提示的原子工具执行结果。
     *
     * @param auditId 落库的审计主键。
     * @param toolName 被调用工具名称。
     * @param channelType 调用通道类型。
     * @param success 是否执行成功。
     * @param resultStatus 审计状态码（{@code SUCCESS} / {@code ERROR} / {@code DENIED}）。
     * @param summary 一句话结果摘要。
     * @param elapsedMs 执行耗时（毫秒）。
     * @param data 成功时的结构化返回数据。
     * @param errorCode 失败时的机器可读错误码。
     * @param errorMessage 失败时的可读错误信息。
     * @param recoveryHint 失败时面向 AI 模型的自愈修正提示（如正确发起账号、合法对手方候选与示例入参），可为空。
     */
    public AiToolExecutionResult(
        Long auditId,
        String toolName,
        String channelType,
        boolean success,
        String resultStatus,
        String summary,
        long elapsedMs,
        Object data,
        String errorCode,
        String errorMessage,
        Map<String, Object> recoveryHint
    ) {
        this.auditId = auditId;
        this.toolName = toolName;
        this.channelType = channelType;
        this.success = success;
        this.resultStatus = resultStatus;
        this.summary = summary;
        this.elapsedMs = elapsedMs;
        this.data = data;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.recoveryHint = recoveryHint;
    }

    public Long getAuditId() {
        return auditId;
    }

    public String getToolName() {
        return toolName;
    }

    public String getChannelType() {
        return channelType;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getResultStatus() {
        return resultStatus;
    }

    public String getSummary() {
        return summary;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }

    public Object getData() {
        return data;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Map<String, Object> getRecoveryHint() {
        return recoveryHint;
    }

    /**
     * 转换为 HTTP REST 接口统一 JSON 响应结构。
     *
     * @return 包含元数据、数据载荷或错误字段的有序映射。
     */
    public Map<String, Object> toResponseMap() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("ok", success);
        out.put("toolName", toolName);
        out.put("channelType", channelType);
        out.put("resultStatus", resultStatus);
        out.put("auditId", auditId);
        out.put("elapsedMs", elapsedMs);
        out.put("summary", summary);
        if (success) {
            out.put("data", data);
        } else {
            out.put("errorCode", errorCode);
            out.put("errorMessage", errorMessage);
            if (recoveryHint != null && !recoveryHint.isEmpty()) {
                out.put("recoveryHint", recoveryHint);
            }
        }
        return out;
    }
}
