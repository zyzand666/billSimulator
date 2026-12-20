package com.finance.billsim.service;

import org.springframework.http.HttpStatus;

/**
 * 双模 AI 接入层的受控访问、鉴权与工具参数异常。
 *
 * <p>携带稳定的错误码与对应的 HTTP 状态码，由全局异常处理器转换为结构化 JSON，
 * 同时供 MCP Server 映射为规范的 JSON-RPC 2.0 错误响应。
 */
public class AiAccessException extends RuntimeException {
    private final HttpStatus httpStatus;
    private final String code;

    /**
     * 构造指定状态码与业务错误码的 AI 接入异常。
     *
     * @param httpStatus 对应的 HTTP 状态码（如 400 / 401 / 403 / 404）。
     * @param code 稳定的机器可读错误码。
     * @param message 面向调用方与排错人员的可读中文说明。
     */
    public AiAccessException(HttpStatus httpStatus, String code, String message) {
        super(message);
        this.httpStatus = httpStatus == null ? HttpStatus.BAD_REQUEST : httpStatus;
        this.code = code == null || code.trim().isEmpty() ? "AI_TOOL_ERROR" : code.trim();
    }

    /**
     * 获取该异常对应的 HTTP 状态码。
     *
     * @return HTTP 状态码枚举。
     */
    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    /**
     * 获取稳定的机器可读错误码。
     *
     * @return 错误码字符串。
     */
    public String getCode() {
        return code;
    }
}
