package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 一次切日的审计记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存切日前后的业务日期、切日模式和通知结果，
 * 不保存报文正文；报文正文仍由 `sim_message` 和载荷表保存。
 * <p><b>结构说明：</b>`switchMode` 取 `MANUAL`、`AUTO`、`DAY_END`、`MANUAL_ADJUST`；
 * `fromStatus/toStatus` 取 `SS00` 营业阶段或 `SS01` 日终阶段。
 * <p><b>关键不变量：</b>`fromDate/toDate` 和 `fromStatus/toStatus` 必须记录实际发生的变更；
 * 只有状态或日期至少一项变化时才允许写入本记录。
 */
@Data
public class BusinessDateSwitchRecord {
    private Long id;
    private LocalDate fromDate;
    private LocalDate toDate;
    private String fromStatus;
    private String toStatus;
    private String switchMode;
    private String operatorId;
    private String switchReason;
    private String dayEndRunIds;
    private Integer notificationCount;
    private String notificationStatus;
    private LocalDateTime switchedAt;
    private LocalDateTime createdAt;
}
