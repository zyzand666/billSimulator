package com.finance.billsim.service;

import lombok.Value;

/**
 * 渠道登录/退出页面操作结果。
 *
 * <p><b>职责契约：</b>业务边界：本类区分统一入站处理结果和 CCM006 下行投递结果，
 * 不把“已生成 CCM006”表述为“渠道已收到”。
 * <p><b>结构说明：</b>字段包括渠道、会话状态、CCM005/CCM006 报文标识、处理结果码、
 * 投递模式（INTERNAL/DOWNLINK）和发送状态。
 * <p><b>关键不变量：</b>`deliveryMode=INTERNAL` 时 `sendStatus=NOT_REQUIRED`；
 * `deliveryMode=DOWNLINK` 时 `sendStatus=PENDING` 或实际投递状态。
 */
@Value
public class ChannelSessionActionResult {
    String channelCode;
    String sessionStatus;
    Long messageInstanceId;
    String traceId;
    String messageCode;
    String status;
    String resultMessage;
    String ccm005MessageId;
    String ccm006MessageId;
    Long ccm006InstanceId;
    String ccm006ProcessCode;
    String ccm006ProcessMessage;
    String deliveryMode;
    String sendStatus;
}
