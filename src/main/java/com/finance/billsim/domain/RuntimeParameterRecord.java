package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 运行参数表中的一条键值配置。
 *
 * <p><b>职责契约：</b>数据载体边界：只保存参数键、参数值和最后更新时间，通过 Lombok 提供访问器；
 * 参数取值范围、默认值和业务含义由读取方策略服务解释。
 * <p><b>结构说明：</b>字段包括 `paramKey`、`paramValue`、`updatedAt`；`paramKey` 沿用原运行参数
 * properties 的键名，例如 `inbound.validation.requireLogin`、`scheduler.day-end.enabled`。
 * <p><b>关键不变量：</b>参数键唯一；值为字符串，布尔和整数由策略服务解析，解析失败时回退配置默认值。
 */
@Data
public class RuntimeParameterRecord {
    private String paramKey;
    private String paramValue;
    private LocalDateTime updatedAt;
}
