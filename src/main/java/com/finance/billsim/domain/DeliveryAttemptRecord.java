package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * Outbox 单次 HTTP 投递尝试记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`outboxId`、`attemptNo`、`startedAt`、`finishedAt`、`resultStatus`、`httpStatus`、`responseSummary`、`errorCode`、`errorMessage`、`durationMs`、`createdAt`等 12 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class DeliveryAttemptRecord {
    private Long id;
    private Long outboxId;
    private Integer attemptNo;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private String resultStatus;
    private Integer httpStatus;
    private String responseSummary;
    private String errorCode;
    private String errorMessage;
    private Long durationMs;
    /** 本次投递实际发往的 HTTP 回调地址快照（V65）。 */
    private String endpointUrl;
    /** 本次投递命中的四级路由类型快照（V65）。 */
    private String routeMatchType;
    /** 本次投递命中的四级路由可读说明快照（V65）。 */
    private String routeMatchLabel;
    /**
     * 投递尝试记录的入库时间，对应 {@code sim_delivery_attempt.created_at}，
     * 供下行任务详情展示与排查使用。
     */
    private LocalDateTime createdAt;
}
