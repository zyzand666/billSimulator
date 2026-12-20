package com.finance.billsim.web;

import com.finance.billsim.service.SystemMetricsService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模拟器资源监控只读接口。
 *
 * <p><b>职责契约：</b>HTTP 边界只返回进程、操作系统和连接池的只读快照，不改变任何业务状态，
 * 也不触发数据库查询或下行动作。
 * <p><b>结构说明：</b>对外 HTTP 动作为 `metrics`；字段由 `SystemMetricsService` 组装，
 * 供页面右下角资源监控组件轮询。
 * <p><b>关键不变量：</b>接口无副作用、可重复调用；单项指标不可用时返回 null，不返回 500。
 */
@RestController
@RequestMapping("/api/system")
public class SystemMetricsController {
    private final SystemMetricsService metricsService;

    /**
     * 构造资源监控接口并保存快照服务。
     *
     * <p>实现要点：按依赖倒置原则接收并保存协作对象，构造器不执行采集动作。
     *
     * @param metricsService 资源快照服务。
     */
    public SystemMetricsController(SystemMetricsService metricsService) {
        this.metricsService = metricsService;
    }

    /**
     * 返回当前进程与连接池的资源快照。
     *
     * <p>实现要点：直接返回服务层组装结果，不做二次加工。
     *
     * @return 返回资源指标键值对。
     */
    @GetMapping("/metrics")
    public Map<String, Object> metrics() {
        return metricsService.snapshot();
    }
}
