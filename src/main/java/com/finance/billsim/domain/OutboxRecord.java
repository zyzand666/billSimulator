package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 事务性下行报文发件箱及发送重试状态。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`messageInstanceId`、`planId`、`taskType`、`priority`、`businessDate`、`targetParticipantCode`、`targetKind`、`endpointUrl`、`sequenceNo`等 26 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class OutboxRecord {
    private Long id;
    private Long messageInstanceId;
    private Long planId;
    private String taskType;
    private Integer priority;
    private LocalDate businessDate;
    private String targetParticipantCode;
    /**
     * 关联下行报文的 6 位接收业务办理渠道代码（由 {@code sim_message.receiver_channel_code} 联查带出，只读）。
     */
    private String receiverChannelCode;
    private String targetKind;
    private String endpointUrl;
    private String routeMatchType;
    private String routeMatchLabel;
    private String routeOverrideUrl;
    /** 关联报文的报文号（findDue 联查只读，供实时智能分流使用）。 */
    private String messageCode;
    /** 关联报文的原报文号（findDue 联查只读，供实时智能分流使用）。 */
    private String originalMessageCode;
    /** 关联业务案例的业务类型（findDue 联查只读，供实时智能分流使用）。 */
    private String businessType;
    /** 关联报文的 30 位票据包号（findDue 联查只读，供票据包认领分流使用）。 */
    private String businessPackageNo;
    /** 关联业务案例主键（findDue 联查只读，供血缘染色使用）。 */
    private Long businessCaseId;
    /** 关联根报文主键（findDue 联查只读，供血缘染色使用）。 */
    private Long rootMessageInstanceId;
    /** 触发本条下行的直接父报文主键（findDue 联查只读，供同渠道接力回执血缘使用）。 */
    private Long parentMessageInstanceId;
    private Integer sequenceNo;
    private Long dependsOnOutboxId;
    private String sendStatus;
    private LocalDateTime scheduledAt;
    private LocalDateTime nextRetryAt;
    private Integer retryCount;
    private Integer maxRetryCount;
    private String lockOwner;
    private LocalDateTime lockUntil;
    private String lastErrorCode;
    private String lastErrorMessage;
    private String cancelReason;
    private LocalDateTime canceledAt;
    private String lastRescheduleReason;
    private LocalDateTime lastRescheduledAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
