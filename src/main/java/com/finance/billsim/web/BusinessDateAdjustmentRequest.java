package com.finance.billsim.web;

import java.time.LocalDate;
import lombok.Data;

/**
 * 票交所业务日期和系统状态手工调整请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载目标日期、目标状态和调整原因，
 * 日期方向、状态枚举、通知和历史写入由服务层校验。
 * <p><b>结构说明：</b>`businessDate` 为空时保持当前业务日期；`systemStatus` 取 `SS00` 或 `SS01`；
 * `reason` 必填并写入调整历史。
 * <p><b>关键不变量：</b>目标日期允许向前或向后；状态只允许 CCM004 XSD 定义的 `SS00/SS01`。
 */
@Data
public class BusinessDateAdjustmentRequest {
    private LocalDate businessDate;
    private String systemStatus;
    private String reason;
}
