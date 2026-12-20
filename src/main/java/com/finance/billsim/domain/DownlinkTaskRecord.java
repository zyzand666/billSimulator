package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 下行计划中的单个发送任务及其关联报文视图。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`planId`、`planType`、`planStatus`、`businessDate`、`businessCaseId`、`messageInstanceId`、`messageCode`、`messageId`、`originalMessageId`等 32 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class DownlinkTaskRecord {
    private Long id;
    private Long planId;
    private String planType;
    private String planStatus;
    private LocalDate businessDate;
    private Long businessCaseId;
    private Long messageInstanceId;
    private String messageCode;
    private String messageId;
    private String originalMessageId;
    /**
     * 原报文编号，按 `sim_message.original_message_id` 关联原报文解析，只读；无法解析时为空。
     */
    private String originalMessageCode;
    private String businessPackageNo;
    private String businessSubrange;
    private String targetParticipantCode;
    private String targetParticipantName;
    /**
     * 该下行任务当前记录的实际回调地址（入队或最近一次投递热解析后写入）。
     */
    private String endpointUrl;
    /** 智能分流命中的层级类型（BILL_CLAIM / LINEAGE / RULE_PATTERN / MANUAL_OVERRIDE / CHANNEL_DEFAULT / GLOBAL_DEFAULT）。 */
    private String routeMatchType;
    /** 智能分流命中的可读说明标签。 */
    private String routeMatchLabel;
    /** 单条任务人工改派锁定的回调地址。 */
    private String routeOverrideUrl;
    private String taskType;
    private Integer priority;
    private Integer sequenceNo;
    private Long dependsOnOutboxId;
    private String sendStatus;
    private LocalDateTime scheduledAt;
    private LocalDateTime nextRetryAt;
    private Integer retryCount;
    private Integer maxRetryCount;
    /**
     * 已记录的发送尝试次数（含自动重试和人工重发），由 `sim_delivery_attempt` 汇总，只读。
     */
    private Integer attemptCount;
    private String lastErrorCode;
    private String lastErrorMessage;
    private String cancelReason;
    private LocalDateTime canceledAt;
    private String lastRescheduleReason;
    private LocalDateTime lastRescheduledAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
