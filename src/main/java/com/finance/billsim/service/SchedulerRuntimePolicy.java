package com.finance.billsim.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 管理日终和到期提示付款自动调度的运行时开关。
 *
 * <p><b>职责契约：</b>只维护两个调度开关及其数据库持久化，不执行日终或提示付款业务；
 * 调度器每次触发时读取当前开关，开关变化不需要重启应用。
 * <p><b>结构说明：</b>开关默认值来自 `simulator.day-end.enabled` 和
 * `simulator.maturity-prompt.enabled`，页面修改后写入 `sim_runtime_parameter` 表；
 * 数据库值在首次读取时懒加载，缺省时使用启动配置默认值。
 * <p><b>关键不变量：</b>数据库写入失败不得修改内存值；保存失败必须向页面明确返回。
 */
@Service
public class SchedulerRuntimePolicy {
    private static final String DAY_END_KEY = "scheduler.day-end.enabled";
    private static final String MATURITY_PROMPT_KEY =
        "scheduler.maturity-prompt.enabled";

    private final RuntimeParameterStore store;
    private final Object monitor = new Object();
    private volatile boolean dayEndEnabled;
    private volatile boolean maturityPromptEnabled;
    private volatile boolean loaded;

    /**
     * 保存配置默认值，数据库开关在首次读取时懒加载。
     *
     * <p>实现要点：只保存协作者和默认值，不访问数据库。
     *
     * @param store 运行参数数据库存储。
     * @param dayEndDefault 日终自动调度默认值。
     * @param maturityPromptDefault 到期提示付款自动调度默认值。
     */
    @Autowired
    public SchedulerRuntimePolicy(
        RuntimeParameterStore store,
        @Value("${simulator.day-end.enabled:true}") boolean dayEndDefault,
        @Value("${simulator.maturity-prompt.enabled:true}")
        boolean maturityPromptDefault
    ) {
        this.store = store;
        this.dayEndEnabled = dayEndDefault;
        this.maturityPromptEnabled = maturityPromptDefault;
    }

    /**
     * 返回日终自动调度是否开启。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     *
     * @return 开启返回 true。
     */
    public boolean isDayEndEnabled() {
        ensureLoaded();
        return dayEndEnabled;
    }

    /**
     * 返回到期提示付款自动调度是否开启。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     *
     * @return 开启返回 true。
     */
    public boolean isMaturityPromptEnabled() {
        ensureLoaded();
        return maturityPromptEnabled;
    }

    /**
     * 更新日终自动调度开关并持久化。
     *
     * <p>实现要点：先写入参数表，成功后再发布内存值；写入失败时开关保持原值。
     *
     * @param enabled 是否开启日终自动调度。
     */
    public void setDayEndEnabled(boolean enabled) {
        ensureLoaded();
        synchronized (monitor) {
            store.put(DAY_END_KEY, String.valueOf(enabled));
            dayEndEnabled = enabled;
        }
    }

    /**
     * 更新到期提示付款自动调度开关并持久化。
     *
     * <p>实现要点：先写入参数表，成功后再发布内存值；写入失败时开关保持原值。
     *
     * @param enabled 是否开启到期提示付款自动调度。
     */
    public void setMaturityPromptEnabled(boolean enabled) {
        ensureLoaded();
        synchronized (monitor) {
            store.put(MATURITY_PROMPT_KEY, String.valueOf(enabled));
            maturityPromptEnabled = enabled;
        }
    }

    /**
     * 首次访问时从数据库加载两个调度开关。
     *
     * <p>实现要点：双重检查锁保证只加载一次；数据库缺键时保留配置默认值。
     */
    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (monitor) {
            if (loaded) {
                return;
            }
            dayEndEnabled = booleanValue(DAY_END_KEY, dayEndEnabled);
            maturityPromptEnabled = booleanValue(
                MATURITY_PROMPT_KEY,
                maturityPromptEnabled
            );
            loaded = true;
        }
    }

    /**
     * 从参数表读取布尔值并在缺失时应用默认值。
     *
     * <p>实现要点：调用运行参数存储按参数键查询，null 时返回 fallback。
     *
     * @param key 运行参数键。
     * @param fallback 键不存在时使用的默认值。
     *
     * @return 解析后的布尔值。
     */
    private boolean booleanValue(String key, boolean fallback) {
        String value = store.find(key);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
