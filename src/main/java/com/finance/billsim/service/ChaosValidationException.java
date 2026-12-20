package com.finance.billsim.service;

/**
 * 混沌工程规则参数或安全护栏校验异常（HTTP 层固定映射为 {@code 400 Bad Request}）。
 */
public class ChaosValidationException extends RuntimeException {
    private final String code;

    public ChaosValidationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
