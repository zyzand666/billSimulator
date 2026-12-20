package com.finance.billsim.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 渠道会话页面返回对象。
 *
 * <p><b>职责契约：</b>接口边界：本类只汇总渠道主数据、当前会话状态和最近一次 CCM005/006 摘要，
 * 供前端列表和详情展示，不参与登录/退出处理。
 * <p><b>结构说明：</b>未登录过的渠道也会返回一行，`sessionStatus` 固定为 `LOGGED_OUT`，
 * `hasSession` 为 false；`internal` 与下行路由判断保持一致。
 * <p><b>关键不变量：</b>会话状态只能取 `LOGGED_OUT`、`LOGGED_IN`、`FORCED_OUT`；
 * 渠道代码必须是 6 位数字；页面不得根据本对象自行推导报文处理结果。
 */
@Data
public class ChannelSessionView {
    private String channelCode;
    private String channelName;
    private String channelType;
    private String channelStatus;
    private boolean internal;
    private boolean hasSession;
    private String participantCode;
    private String sessionStatus = "LOGGED_OUT";
    private String lastAction;
    private String lastRequestMessageId;
    private Long lastRequestInstanceId;
    private LocalDateTime lastRequestAt;
    private String lastResponseMessageId;
    private Long lastResponseInstanceId;
    private String lastResponseCode;
    private String lastResponseMessage;
    private LocalDateTime loginAt;
    private LocalDateTime logoutAt;
    private LocalDateTime forcedOutAt;
    private LocalDate systemDate;
    private String systemStatus;
    private LocalDateTime updatedAt;
}
