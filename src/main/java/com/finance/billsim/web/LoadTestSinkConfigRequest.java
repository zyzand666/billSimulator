package com.finance.billsim.web;

import lombok.Data;

/**
 * 内置压测靶机回环接口（/api/load-test/sink）的模拟参数配置请求。
 */
@Data
public class LoadTestSinkConfigRequest {
    /** 模拟单次处理延迟（毫秒，0~2000，默认 5）。 */
    private Integer simulatedDelayMs;
    /** 模拟随机延迟抖动（毫秒，0~1000，默认 5）。 */
    private Integer jitterMs;
    /** 模拟失败率（百分比 0~100，默认 0，命中时返回 HTTP 503）。 */
    private Integer failureRatePercent;
}
