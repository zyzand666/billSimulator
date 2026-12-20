package com.finance.billsim.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.Value;

/**
 * 公共控制主动发送结果。
 *
 * <p><b>职责契约：</b>业务边界：本类区分内部本机记录、真实下行队列和全市场广播三种结果，
 * 不把“已登记下行任务”表述为“已发送成功”。
 * <p><b>结构说明：</b>字段包括报文编号、报文标识、报文实例、投递模式、处理状态、
 * 目标渠道（CCM014/CCM013 广播为 `999999`）、首条下行任务号、全部扇出下行任务号列表、
 * 发送状态和可读说明。
 * <p><b>关键不变量：</b>{@code deliveryMode=INTERNAL} 时 {@code sendStatus=NOT_REQUIRED}；
 * {@code deliveryMode=DOWNLINK} 时返回 Outbox 任务号和待发送状态；
 * {@code deliveryMode=BROADCAST} 时 {@code targetChannelCode=999999}，存在外部直连渠道时
 * 按去重后的外部回调地址扇出 1 条或多条 Outbox（{@code outboxId} 兼容指向首条任务，
 * {@code outboxIds} 包含全部扇出任务号），全部为内部渠道时 {@code sendStatus=NOT_REQUIRED}。
 */
@Value
public class PublicControlSendResult {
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

    public PublicControlSendResult(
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
            resultMessage
        );
    }

    public PublicControlSendResult(
        String messageCode,
        String messageId,
        Long messageInstanceId,
        String deliveryMode,
        String status,
        String targetChannelCode,
        Long outboxId,
        List<Long> outboxIds,
        String sendStatus,
        String resultMessage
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
            : Collections.unmodifiableList(new ArrayList<Long>(outboxIds));
        this.sendStatus = sendStatus;
        this.resultMessage = resultMessage;
    }
}
