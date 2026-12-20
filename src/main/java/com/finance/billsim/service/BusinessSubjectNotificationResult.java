package com.finance.billsim.service;

import java.util.Collections;
import java.util.List;
import lombok.Value;

/**
 * 业务主体通知的发送结果。
 *
 * <p><b>职责契约：</b>业务边界：本类区分全市场广播（`BROADCAST`）、本机内部模拟（`INTERNAL`）
 * 和定向外部下行（`DOWNLINK`）三种结果，不把“已登记下行任务”表述为“已发送成功”。
 * <p><b>结构说明：</b>字段包括主报文实例、接收渠道（广播为 `999999`）、投递模式、发送状态、
 * 扇出 Outbox 任务清单，以及 MEM005 联动广播 MEM002 时的配套报文与任务信息。
 * <p><b>关键不变量：</b>无外部下行任务时 `sendStatus` 为 `NOT_REQUIRED`、`outboxIds` 为空；
 * 有外部下行任务时 `outboxId` 为首条任务号、`outboxIds` 为全部去重扇出任务号。
 */
@Value
public class BusinessSubjectNotificationResult {
    String messageCode;
    String messageId;
    Long messageInstanceId;
    String deliveryMode;
    String status;
    String targetChannelCode;
    Long outboxId;
    List<Long> outboxIds;
    String sendStatus;
    String resultMessage;
    String companionMessageCode;
    String companionMessageId;
    Long companionMessageInstanceId;
    List<Long> companionOutboxIds;

    /**
     * 构造无联动报文且单任务的兼容结果。
     */
    public BusinessSubjectNotificationResult(
        String messageCode,
        String messageId,
        Long messageInstanceId,
        String deliveryMode,
        String status,
        String targetChannelCode,
        Long outboxId,
        String sendStatus,
        String resultMessage
    ) {
        this(
            messageCode,
            messageId,
            messageInstanceId,
            deliveryMode,
            status,
            targetChannelCode,
            outboxId,
            outboxId == null
                ? Collections.<Long>emptyList()
                : Collections.singletonList(outboxId),
            sendStatus,
            resultMessage,
            null,
            null,
            null,
            Collections.<Long>emptyList()
        );
    }

    /**
     * 构造包含完整扇出任务清单与可选联动报文的结果。
     */
    public BusinessSubjectNotificationResult(
        String messageCode,
        String messageId,
        Long messageInstanceId,
        String deliveryMode,
        String status,
        String targetChannelCode,
        Long outboxId,
        List<Long> outboxIds,
        String sendStatus,
        String resultMessage,
        String companionMessageCode,
        String companionMessageId,
        Long companionMessageInstanceId,
        List<Long> companionOutboxIds
    ) {
        this.messageCode = messageCode;
        this.messageId = messageId;
        this.messageInstanceId = messageInstanceId;
        this.deliveryMode = deliveryMode;
        this.status = status;
        this.targetChannelCode = targetChannelCode;
        this.outboxId = outboxId;
        this.outboxIds = outboxIds == null
            ? Collections.<Long>emptyList()
            : outboxIds;
        this.sendStatus = sendStatus;
        this.resultMessage = resultMessage;
        this.companionMessageCode = companionMessageCode;
        this.companionMessageId = companionMessageId;
        this.companionMessageInstanceId = companionMessageInstanceId;
        this.companionOutboxIds = companionOutboxIds == null
            ? Collections.<Long>emptyList()
            : companionOutboxIds;
    }
}
