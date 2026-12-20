package com.finance.billsim.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 数据库兼容模式和默认 schema 配置。
 *
 * <p><b>职责契约：</b>配置边界：本类只描述进程级参数或装配基础组件，不承载票据业务状态；配置值缺失时应使用明确缺省值或在启动阶段快速失败。
 * <p><b>结构说明：</b>可配置字段包括 `vendor`、`schema`；缺省值应适合本地仿真，同时允许生产部署覆盖。
 * <p><b>关键不变量：</b>敏感凭据不得写入日志；运行参数应可通过外部配置覆盖。
 */
@Data
@Component
@ConfigurationProperties(prefix = "simulator.database")
public class DatabaseCompatibilityProperties {
    private String vendor = "postgresql";
    private String schema = "bill_simulator";
}
