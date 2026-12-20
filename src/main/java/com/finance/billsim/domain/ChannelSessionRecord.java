package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * CCM.005.002 / CCM.006.002 的渠道会话状态。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存 6 位渠道的当前会话、最近一次登录/退出报文
 * 和最近一次应答摘要，不保存票据、业务案例或 Outbox 状态。
 * <p><b>结构说明：</b>{@code sessionStatus} 取 `LOGGED_OUT`、`LOGGED_IN`、`FORCED_OUT`；
 * `lastAction` 取 `TM00` 登录或 `TM01` 退出；请求/应答报文实例分别关联 `sim_message`。
 * <p><b>关键不变量：</b>同一渠道最多一行；`versionNo` 用于会话行并发更新；登录时间、退出时间
 * 和系统日期/状态必须来自实际处理的 CCM005/006，不由 DTO 自动推导。
 */
@Data
public class ChannelSessionRecord {
    private Long id;
    private String channelCode;
    private String participantCode;
    private String sessionStatus;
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
    private Long versionNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
