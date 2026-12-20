package com.finance.billsim.web;

import com.finance.billsim.config.DayEndProperties;
import com.finance.billsim.service.SchedulerRuntimePolicy;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 自动任务运行时开关接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：只读写日终、到期提示付款的运行时开关，不直接执行
 * 日终或提示付款业务；实际业务仍由调度器在 cron 触发时调用。
 * <p><b>结构说明：</b>GET 返回开关和当前 cron；POST 修改开关并持久化到 `sim_runtime_parameter` 表。
 * <p><b>关键不变量：</b>保存失败必须返回错误，不得向页面报告未生效的成功状态。
 */
@RestController
@RequestMapping("/api/config/automation")
public class AutomationConfigController {
    private final SchedulerRuntimePolicy policy;
    private final DayEndProperties dayEndProperties;
    private final String maturityPromptCron;
    private final String maturityPromptZone;

    /**
     * 构造自动任务配置控制器。
     *
     * <p>实现要点：只保存开关策略、日终配置和 cron 展示值，不读取数据库。
     *
     * @param policy 自动任务运行时开关。
     * @param dayEndProperties 日终配置，用于展示 cron。
     * @param maturityPromptCron 到期提示付款 cron。
     * @param maturityPromptZone 到期提示付款时区。
     */
    @Autowired
    public AutomationConfigController(
        SchedulerRuntimePolicy policy,
        DayEndProperties dayEndProperties,
        @Value("${simulator.maturity-prompt.cron:0 0 10 * * *}")
        String maturityPromptCron,
        @Value("${simulator.maturity-prompt.zone:Asia/Shanghai}")
        String maturityPromptZone
    ) {
        this.policy = policy;
        this.dayEndProperties = dayEndProperties;
        this.maturityPromptCron = maturityPromptCron;
        this.maturityPromptZone = maturityPromptZone;
    }

    /**
     * 查询自动任务开关和当前调度时间。
     *
     * <p>实现要点：读取策略对象的当前开关，并拼接日终与到期提示的 cron/时区。
     *
     * @return 自动任务配置快照。
     */
    @GetMapping
    public Map<String, Object> settings() {
        return response();
    }

    /**
     * 更新日终自动调度开关。
     *
     * <p>实现要点：调用策略服务写入参数表，保存成功后返回最新快照。
     *
     * @param enabled 是否开启日终自动调度。
     *
     * @return 保存后的配置快照。
     */
    @PostMapping("/day-end")
    public Map<String, Object> updateDayEnd(
        @RequestParam("enabled") boolean enabled
    ) {
        policy.setDayEndEnabled(enabled);
        return response();
    }

    /**
     * 更新到期提示付款自动调度开关。
     *
     * <p>实现要点：调用策略服务写入参数表，保存成功后返回最新快照。
     *
     * @param enabled 是否开启到期提示付款自动调度。
     *
     * @return 保存后的配置快照。
     */
    @PostMapping("/maturity-prompt")
    public Map<String, Object> updateMaturityPrompt(
        @RequestParam("enabled") boolean enabled
    ) {
        policy.setMaturityPromptEnabled(enabled);
        return response();
    }

    /**
     * 组装自动任务配置响应。
     *
     * <p>实现要点：读取当前开关和 cron/时区，字段名与前端参数配置页保持一致。
     *
     * @return 自动任务配置快照。
     */
    private Map<String, Object> response() {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("dayEndEnabled", policy.isDayEndEnabled());
        result.put("maturityPromptEnabled", policy.isMaturityPromptEnabled());
        result.put("dayEndCron", dayEndProperties.getCron());
        result.put("dayEndZone", dayEndProperties.getZone());
        result.put("maturityPromptCron", maturityPromptCron);
        result.put("maturityPromptZone", maturityPromptZone);
        return result;
    }
}
