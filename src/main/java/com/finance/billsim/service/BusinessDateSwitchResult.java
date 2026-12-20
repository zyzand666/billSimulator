package com.finance.billsim.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 一次切日的执行结果。
 *
 * <p><b>职责契约：</b>业务边界：本类只承载切日前后日期、切日历史号、通知统计和幂等标记，
 * 不保存报文正文或日终运行明细。
 * <p><b>结构说明：</b>`alreadySwitched=true` 表示目标日期已经生效，本次没有重复写历史或下发通知；
 * `notificationStatus` 与切日历史表保持一致。
 * <p><b>关键不变量：</b>`toDate` 必须等于或晚于 `fromDate`；未成功切日时不得返回 `alreadySwitched=false`。
 */
@Data
public class BusinessDateSwitchResult {
    private Long switchId;
    private LocalDate fromDate;
    private LocalDate toDate;
    private String fromStatus;
    private String toStatus;
    private String switchMode;
    private String operatorId;
    private String reason;
    private int notificationCount;
    private int skippedChannelCount;
    private String notificationStatus;
    private int statusNotificationCount;
    private boolean alreadySwitched;
    private List<String> messageIds = new ArrayList<String>();
}
