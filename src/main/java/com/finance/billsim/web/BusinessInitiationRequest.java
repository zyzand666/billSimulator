package com.finance.billsim.web;

import java.math.BigDecimal;
import lombok.Data;

/**
 * 业务发起页面提交的请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载业务代码、发起账户、票据、接收方和少量
 * 业务字段；参与者有效性、票据状态、金额和报文组装由服务层校验。
 * <p><b>结构说明：</b>出票登记使用 {@code amount}、{@code dueDate}、{@code splitFlag}、
 * {@code transferabilityMark}、{@code payeeChannelCode/payeeParticipantCode}；贴现使用
 * {@code discountRate}；其他业务以票据主档字段为准。
 * <p><b>关键不变量：</b>请求不得指定报文号、报文标识或发送方向，这些由业务代码决定。
 */
@Data
public class BusinessInitiationRequest {
    private String businessCode;
    private String initiatorChannelCode;
    private String initiatorParticipantCode;
    private Long billId;
    private String receiverChannelCode;
    private String receiverParticipantCode;
    private String payeeChannelCode;
    private String payeeParticipantCode;
    private String businessDate;
    private BigDecimal amount;
    private String dueDate;
    private String splitFlag;
    private String transferabilityMark;
    private BigDecimal discountRate;
    private String settlementMode;
    private String businessCategory;
    private String originalMessageId;
    private String freezeAction;
    private String note;
}
