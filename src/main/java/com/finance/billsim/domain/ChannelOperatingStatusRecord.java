package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * CCM.014.002 故障通知维护的渠道运行状态。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存一个 6 位业务办理渠道的当前票交所运行状态
 * 和最近一次状态通知，不保存票据、会话或下行任务。
 * <p><b>结构说明：</b>{@code memSysStatus} 取 `MemSysStatus` 枚举：`FA00` 故障、`FA01` 正常；
 * `lastMessageInstanceId` 和 `lastMessageId` 关联生成 CCM014 的报文实例；
 * `statusChangedAt` 是本次状态写入时间，`versionNo` 用于并发更新。
 * <p><b>关键不变量：</b>同一渠道最多一行；故障状态只能由带 `FA00`/`FA01` 的 CCM014 更新，
 * 不能由登录/退出或业务报文隐式改写。
 */
@Data
public class ChannelOperatingStatusRecord {
    private Long id;
    private String channelCode;
    private String memSysStatus;
    private Long lastMessageInstanceId;
    private String lastMessageId;
    private LocalDateTime statusChangedAt;
    private Long versionNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
