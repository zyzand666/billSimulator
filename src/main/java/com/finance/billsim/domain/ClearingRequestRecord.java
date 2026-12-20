package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * DVP 清算请求及排队、成功或失败结果。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`paymentId`、`deliveryOrderNo`、`requestNo`、`settlementType`、`settlementMode`、`clearingType`、`settlementAmount`、`packageNo`、`subrange`等 18 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class ClearingRequestRecord {
    private Long id;
    private Long paymentId;
    private String deliveryOrderNo;
    private String requestNo;
    private String settlementType;
    private String settlementMode;
    private String clearingType;
    private BigDecimal settlementAmount;
    private String packageNo;
    private String subrange;
    private String debtorParticipantCode;
    private String creditorParticipantCode;
    private String clearingStatus;
    private String resultCode;
    private String failureCode;
    private String failureReason;
    private LocalDateTime queuedAt;
    private LocalDateTime completedAt;
}
