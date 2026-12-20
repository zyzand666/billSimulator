package com.finance.billsim.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 公共控制 CCM.010 查复弹窗使用的可查复下行 CCM.009 业务查询摘要视图。
 *
 * <p><b>职责契约：</b>接口边界：本类把已转发给查复方的下行 CCM.009 原报文标识、
 * 查询方（Qryr）、查复方（Rspnr）、原查询日期（QryDt）、原查询书号（QryId）、
 * 原查询正文（Cnts）及是否已查复状态汇总给前端，便于查复弹窗完整回显规范要素并执行
 * 日期与查复方联动校验；不修改任何报文或状态。
 */
@Data
public class PublicControlDownlinkQueryView {
    private Long id;
    private String messageId;
    private LocalDateTime messageCreatedAt;
    private String senderChannelCode;
    private String senderParticipantCode;
    private String receiverChannelCode;
    private String receiverParticipantCode;
    private LocalDate queryDate;
    private String queryId;
    private String queryContent;
    private boolean replied;
    private Long replyMessageInstanceId;
    private LocalDateTime createdAt;
}
