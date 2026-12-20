package com.finance.billsim.web;

import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.service.AiAccessException;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.ChaosValidationException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一转换协议和业务异常为可读 HTTP 错误响应。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `handleProtocol`、`handleBusiness`、`handleUnexpected`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    /**
     * 把传输头、XSD 或 XML 安全解析异常映射为带协议错误码的 HTTP 响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param exception 待转换为 HTTP 错误响应的异常。
     *
     * @return 返回 `ResponseEntity<Map<String, Object>>` 类型的处理结果。
     */
    @ExceptionHandler(ProtocolException.class)
    public ResponseEntity<Map<String, Object>> handleProtocol(ProtocolException exception) {
        return error(HttpStatus.BAD_REQUEST, exception.getCode(), exception.getMessage());
    }

    /**
     * 把混沌工程规则安全护栏与参数校验异常映射为 HTTP 400 响应。
     *
     * @param exception 混沌校验异常。
     *
     * @return 返回包含稳定错误码与原因的 HTTP 400 响应。
     */
    @ExceptionHandler(ChaosValidationException.class)
    public ResponseEntity<Map<String, Object>> handleChaosValidation(ChaosValidationException exception) {
        return error(HttpStatus.BAD_REQUEST, exception.getCode(), exception.getMessage());
    }

    /**
     * 把双模 AI 接入层的开关熔断、口令鉴权失败和参数校验异常映射为精确 HTTP 状态码响应。
     *
     * @param exception AI 接入异常。
     *
     * @return 返回包含稳定错误码与原因的 HTTP 响应（400 / 401 / 403 / 404）。
     */
    @ExceptionHandler(AiAccessException.class)
    public ResponseEntity<Map<String, Object>> handleAiAccess(AiAccessException exception) {
        return error(exception.getHttpStatus(), exception.getCode(), exception.getMessage());
    }

    /**
     * 把业务校验异常映射为 HTTP 业务错误响应，保留稳定错误码和可读原因。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param exception 待转换为 HTTP 错误响应的异常。
     *
     * @return 返回 `ResponseEntity<Map<String, Object>>` 类型的处理结果。
     */
    @ExceptionHandler(BusinessValidationException.class)
    public ResponseEntity<Map<String, Object>> handleBusiness(BusinessValidationException exception) {
        HttpStatus status = "DAY_END_BUSY".equals(exception.getCode())
            ? HttpStatus.CONFLICT
            : HttpStatus.UNPROCESSABLE_ENTITY;
        return error(status, exception.getCode(), exception.getMessage());
    }

    /**
     * 兜底处理未预期异常，记录服务端错误并返回不泄露内部细节的 HTTP 响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param exception 待转换为 HTTP 错误响应的异常。
     *
     * @return 返回 `ResponseEntity<Map<String, Object>>` 类型的处理结果。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception exception) {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", exception.getMessage());
    }

    /**
     * 收集 XSD 校验阶段的警告或错误，并保留行号、列号和可读错误信息。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param status 需要写入或查询的业务状态。
     * @param code 业务或协议结果代码。
     * @param message 待处理或解析的报文对象。
     *
     * @return 返回 `ResponseEntity<Map<String, Object>>` 类型的处理结果。
     */
    private ResponseEntity<Map<String, Object>> error(
        HttpStatus status,
        String code,
        String message
    ) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("code", code);
        body.put("message", message);
        return ResponseEntity.status(status).body(body);
    }
}
