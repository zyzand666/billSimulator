package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 收发报文实例、对话关系和处理状态索引。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`messageCode`、`messageVersion`、`direction`、`logicalDirection`、`transportMessageId`、`transportReferenceId`、`messageId`、`messageCreatedAt`、`originalMessageId`等 35 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class MessageRecord {
    private Long id;
    private String messageCode;
    private String messageVersion;
    private String direction;
    private String logicalDirection;
    private String transportMessageId;
    private String transportReferenceId;
    private String messageId;
    private LocalDateTime messageCreatedAt;
    private String originalMessageId;
    private String originalMessageCode;
    private LocalDateTime originalCreatedAt;
    private String correlationId;
    private Long rootMessageId;
    private Long parentMessageId;
    private Long businessCaseId;
    private String businessKey;
    private String businessPackageNo;
    private String businessSubrange;
    /** 冗余票据种类（AC01 银票 / AC02 商票），避免列表筛选回表 sim_bill。 */
    private String billType;
    /** 数值化子票区间起号，支持范围索引比较。 */
    private Long subrangeStartNo;
    /** 数值化子票区间止号，支持范围索引比较。 */
    private Long subrangeEndNo;
    private String senderParticipantCode;
    private String receiverParticipantCode;
    private String senderChannelCode;
    private String receiverChannelCode;
    private String senderDisplayName;
    private String receiverDisplayName;
    private String senderShortName;
    private String receiverShortName;
    private String businessResultStatus;
    private String businessSubtype;
    /** 全市场广播标记（1 表示全市场广播，0 表示非广播）。 */
    private Integer isBroadcast;
    /** 反转后的票据包号，用于三库通用的尾号前缀索引秒查。 */
    private String packageNoRev;
    /** 反转后的消息 ID，用于三库通用的尾号前缀索引秒查。 */
    private String messageIdRev;
    /** 反转后的原消息 ID，用于三库通用的尾号前缀索引秒查。 */
    private String originalMessageIdRev;
    private String businessInitiatorCode;
    private String counterpartyCode;
    private String messageOrigin;
    private String processingStatus;
    private String processingResultCode;
    private String externalResultCode;
    private String sendStatus;
    /** 主下行 Outbox 任务的目标回调地址（只读联查字段）。 */
    private String deliveryEndpointUrl;
    /** 主下行 Outbox 任务的四级路由命中类型（只读联查字段）。 */
    private String deliveryRouteMatchType;
    /** 主下行 Outbox 任务的四级路由命中说明（只读联查字段）。 */
    private String deliveryRouteMatchLabel;
    /** 关联的下行 Outbox 任务总数（全市场广播扇出时大于 1，只读联查字段）。 */
    private Integer deliveryTargetCount;
    /** 下行交付模式：ASYNC_OUTBOX / INTERNAL / DEDUP_MERGED / SYNC_RESPONSE（只读联查字段）。 */
    private String deliveryMode;
    private Long scenarioId;
    /** 统一事件时间（COALESCE(received_at, created_at)），用于直接命中时间复合索引。 */
    private LocalDateTime eventTime;
    private LocalDateTime receivedAt;
    private LocalDateTime processedAt;
    private LocalDateTime completedAt;
    private Long versionNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
