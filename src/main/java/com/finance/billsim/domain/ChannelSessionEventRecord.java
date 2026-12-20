package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 渠道登录/退出会话的不可变事件记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只记录一次 CCM.005.002 处理产生的会话事件，
 * 包括请求/应答报文实例、动作类型、系统日期/状态和原因，不承载当前会话状态。
 * <p><b>结构说明：</b>{@code eventType} 取 `LOGIN_SUCCESS`、`LOGOUT_SUCCESS`、
 * `DUPLICATE_LOGIN`、`DUPLICATE_LOGOUT`、`LOGIN_REJECTED`、`LOGOUT_REJECTED`、
 * `FORCED_LOGOUT`、`GATE_REJECT`；`actionType` 取 `TM00`/`TM01`。
 * <p><b>关键不变量：</b>事件只追加不更新；请求和应答报文实例可为空，但成功事件必须能通过
 * 实例标识回溯到原始 CCM005/CCM006 报文。
 */
@Data
public class ChannelSessionEventRecord {
    private Long id;
    private String channelCode;
    private String eventType;
    private String actionType;
    private Long requestInstanceId;
    private Long responseInstanceId;
    private String requestMessageId;
    private String responseMessageId;
    private LocalDate systemDate;
    private String systemStatus;
    private String reason;
    private LocalDateTime createdAt;
}
