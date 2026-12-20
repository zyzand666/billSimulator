package com.finance.billsim.web;

import java.time.LocalDate;
import lombok.Data;

/**
 * 切日请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载目标日期、切日原因和是否补跑日终收口任务，
 * 目标日期校验、日终完成校验和通知下发由服务层完成。
 * <p><b>结构说明：</b>`targetDate` 为空表示下一营业日；`runClosingJobs` 默认 true，
 * 便于管理端一键完成“先日终、后切日”。
 * <p><b>关键不变量：</b>原因必填；目标日期不得回退；切日只允许当前业务日期之后。
 */
@Data
public class BusinessDateSwitchRequest {
    private LocalDate targetDate;
    private String reason;
    private boolean runClosingJobs = true;
}
