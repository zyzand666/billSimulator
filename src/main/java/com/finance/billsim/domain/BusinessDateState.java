package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 票交所业务日期状态行。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存当前业务日期、上一次业务日期和最近切日审计信息，
 * 不决定切日目标、不校验日终任务是否完成。
 * <p><b>结构说明：</b>`id` 固定为 1；`systemStatus` 取 CCM.004.002 的 `SS00/SS01`；
 * `versionNo` 用于切日条件更新；`lastSwitch*` 为实际时间留痕。
 * <p><b>关键不变量：</b>业务日期只能由切日或手工调整服务推进；版本号必须与数据库当前值一致才能更新。
 */
@Data
public class BusinessDateState {
    private Long id;
    private LocalDate businessDate;
    private LocalDate previousBusinessDate;
    private String systemStatus;
    private Long versionNo;
    private LocalDateTime lastSwitchAt;
    private String lastSwitchBy;
    private String lastSwitchReason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
