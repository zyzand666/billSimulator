package com.finance.billsim.service;

import java.time.LocalDateTime;
import lombok.Value;

/**
 * 渠道上送 CCM.013.002 后的处理结果和 CIM.001.002 确认。
 *
 * <p><b>职责契约：</b>接口边界：本类把上行报文处理状态、验签后的证书信息、证书注册结果和
 * 票交所通用业务确认汇总给公共控制页面，不重新解释业务状态，也不返回证书私钥。
 * <p><b>结构说明：</b>{@code messageInstanceId}、{@code messageId} 和 {@code processingStatus}
 * 描述上行 CCM013；{@code certificateStatus}、{@code certificateFingerprint} 等来自注册表；
 * {@code confirmationMessageInstanceId}、{@code confirmationMessageId}、
 * {@code confirmationResultCode} 和 {@code confirmationResultMessage} 描述 CIM001 确认。
 * <p><b>关键不变量：</b>成功和失败都必须返回确认报文标识；证书状态只反映注册表实际写入结果，
 * 不能因为报文已生成就把失败说成绑定成功。
 */
@Value
public class Ccm013AnnouncementResult {
    String messageCode;
    Long messageInstanceId;
    String messageId;
    String processingStatus;
    String resultMessage;
    String channelCode;
    String changeType;
    String certificateStatus;
    String certificateSerial;
    String certificateSubject;
    String certificateFingerprint;
    LocalDateTime certificateValidFrom;
    LocalDateTime certificateValidTo;
    Integer signatureLength;
    Long confirmationMessageInstanceId;
    String confirmationMessageId;
    String confirmationProcessingStatus;
    String confirmationResultCode;
    String confirmationResultMessage;
    Long autoDownlinkMessageInstanceId;
    String autoDownlinkMessageId;
}
