package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.service.SystemMetricsService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 资源监控快照的只读断言。
 *
 * <p><b>职责契约：</b>验证 `SystemMetricsService` 在测试环境也能返回进程、操作系统和连接池指标，
 * 且不因单项不可用而抛异常。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-metrics;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class SystemMetricsServiceTest {
    @Autowired
    private SystemMetricsService metricsService;

    /**
     * 快照必须包含进程基础指标和连接池计数。
     *
     * <p>实现要点：只断言字段存在与取值合理，CPU、内存等易变值不做精确比较。
     */
    @Test
    void snapshotReportsProcessAndPoolMetrics() {
        Map<String, Object> metrics = metricsService.snapshot();

        assertThat(metrics).containsKeys(
            "osName",
            "javaVersion",
            "uptimeSeconds",
            "threadCount",
            "heapUsedMb",
            "processMemoryMb",
            "db"
        );
        assertThat(metrics.get("osName")).isNotNull();
        assertThat(((Number) metrics.get("threadCount")).intValue()).isPositive();

        @SuppressWarnings("unchecked")
        Map<String, Object> db = (Map<String, Object>) metrics.get("db");
        assertThat(db).containsKeys(
            "poolName",
            "maximumPoolSize",
            "active",
            "idle",
            "total",
            "activePeak",
            "activeRecentPeak"
        );
        assertThat(((Number) db.get("maximumPoolSize")).intValue()).isPositive();
        assertThat(((Number) db.get("total")).intValue()).isNotNegative();
    }
}
