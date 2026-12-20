package com.finance.billsim.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 票交所业务日期与切日任务的运行参数。
 *
 * <p><b>职责契约：</b>配置边界：本类只描述切日最大可推进天数，不保存业务日期状态；
 * 业务日期以数据库 `sim_business_date` 为唯一权威。
 * <p><b>结构说明：</b>切日不再有独立自动调度器，统一作为日终任务
 * `BUSINESS_DATE_SWITCH` 跟随日终批处理执行；本类只保留切日安全上限。
 * <p><b>关键不变量：</b>切日不得绕过日终收口任务；最大推进天数必须为正数。
 */
@Data
@ConfigurationProperties(prefix = "simulator.business-date")
public class BusinessDateProperties {
    private int maxSwitchDays = 366;
}
