package com.finance.billsim.web;

import lombok.Data;

/**
 * 压测运行中动态调整目标 TPS 的请求。
 */
@Data
public class LoadTestRateUpdateRequest {
    /** 新的目标发送速率（TPS，0=不限速全速，1~500=精确限流）。 */
    private Integer targetTps;
}
