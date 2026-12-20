package com.finance.billsim.config;

import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.RuntimeParameterStore;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 贸易信息登记（CIM.031/CIM.032）的校验强度参数。
 *
 * <p><b>职责契约：</b>配置边界：本类只维护“贸易背景校验模式”和“跟单信息上限”两个
 * 运行参数及其持久化，不执行任何贸易信息校验；贸易信息服务读取当前快照决定是否
 * 执行可选规则。
 * <p><b>结构说明：</b>模式分三档：{@code OFF} 只做报文结构、票据存在和重复登记冲突；
 * {@code BASIC} 追加跟单信息规则；{@code STRICT} 追加买卖双方、子票区间、登记日期、
 * 供应链门禁和查询权限。默认 {@code OFF}，模拟器以联调可用优先。
 * 参数保存在 {@code sim_runtime_parameter}，键为 {@code trade.validation.mode} 和
 * {@code trade.validation.documentLimit}，数据库值在首次读取时懒加载。
 * <p><b>关键不变量：</b>数据库写入失败时不得发布内存值；上限只允许收紧到 1–200，
 * 不得放宽到规范上限之上。
 */
@Service
public class TradeBackgroundPolicy {
    /** 最松模式：只保留结构性校验。 */
    public static final String MODE_OFF = "OFF";
    /** 标准模式：追加跟单信息规则。 */
    public static final String MODE_BASIC = "BASIC";
    /** 严格模式：按票交所口径校验。 */
    public static final String MODE_STRICT = "STRICT";

    private static final String MODE_KEY = "trade.validation.mode";
    private static final String LIMIT_KEY = "trade.validation.documentLimit";
    private static final List<String> MODES = Arrays.asList(
        MODE_OFF,
        MODE_BASIC,
        MODE_STRICT
    );
    private static final int MIN_LIMIT = 1;
    private static final int MAX_LIMIT = 200;
    private static final int DEFAULT_LIMIT = 200;

    private final RuntimeParameterStore store;
    private final TransactionTemplate transactionTemplate;
    private final Object monitor = new Object();
    private volatile String mode;
    private volatile int documentLimit;
    private volatile boolean loaded;

    /**
     * 保存配置默认值，数据库值在首次读取时懒加载（供单元测试直接构造）。
     *
     * @param store 运行参数数据库存储。
     * @param configuredMode 未保存参数时的默认模式。
     * @param configuredLimit 未保存参数时的默认跟单信息上限。
     */
    public TradeBackgroundPolicy(
        RuntimeParameterStore store,
        String configuredMode,
        int configuredLimit
    ) {
        this(store, configuredMode, configuredLimit, null);
    }

    /**
     * 保存配置默认值并装配事务模板，保证内存值只在数据库事务提交成功后发布。
     *
     * <p>实现要点：构造阶段只应用 {@code simulator.trade-validation.*} 默认值并做
     * 取值归一化，不访问数据库，保证 Flyway 迁移完成后再读取参数表。
     *
     * @param store 运行参数数据库存储。
     * @param configuredMode 未保存参数时的默认模式。
     * @param configuredLimit 未保存参数时的默认跟单信息上限。
     * @param transactionManager Spring 事务管理器；单测可为 null。
     */
    @Autowired
    public TradeBackgroundPolicy(
        RuntimeParameterStore store,
        @Value("${simulator.trade-validation.mode:OFF}") String configuredMode,
        @Value("${simulator.trade-validation.document-limit:200}")
        int configuredLimit,
        PlatformTransactionManager transactionManager
    ) {
        this.store = store;
        this.transactionTemplate = transactionManager == null
            ? null
            : new TransactionTemplate(transactionManager);
        this.mode = normalizeMode(configuredMode, MODE_OFF);
        this.documentLimit = normalizeLimit(configuredLimit);
    }

    /**
     * 返回当前校验模式。
     *
     * <p>实现要点：首次读取时从参数表加载，之后直接读取 volatile 运行值。
     *
     * @return {@code OFF}/{@code BASIC}/{@code STRICT} 之一。
     */
    public String getMode() {
        ensureLoaded();
        return mode;
    }

    /**
     * 判断当前是否为最松模式。
     *
     * @return 最松模式返回 true。
     */
    public boolean isOff() {
        return MODE_OFF.equals(getMode());
    }

    /**
     * 判断当前是否为标准模式。
     *
     * @return 标准模式返回 true。
     */
    public boolean isBasic() {
        return MODE_BASIC.equals(getMode());
    }

    /**
     * 判断当前是否为严格模式。
     *
     * @return 严格模式返回 true。
     */
    public boolean isStrict() {
        return MODE_STRICT.equals(getMode());
    }

    /**
     * 返回当前跟单信息上限。
     *
     * @return 1–200 之间的上限值。
     */
    public int getDocumentLimit() {
        ensureLoaded();
        return documentLimit;
    }

    /**
     * 返回全部可配置模式的视图，供参数配置页渲染下拉框。
     *
     * @return 模式列表，顺序为最松到最严。
     */
    public List<String> modes() {
        return MODES;
    }

    /**
     * 一次保存模式和上限。
     *
     * <p>实现要点：先校验全部入参，再在同一事务内写两个键，写入成功后才发布内存值；
     * 任一入参非法时抛出 {@code TRADE_VALIDATION_PARAMETER_INVALID}，不写库。
     *
     * @param newMode 目标模式。
     * @param newLimit 目标跟单信息上限。
     */
    public void setAll(String newMode, int newLimit) {
        ensureLoaded();
        String normalizedMode = requireMode(newMode);
        int normalizedLimit = requireLimit(newLimit);
        // 在事务外加锁，确保两个参数先在同一数据库事务内提交成功后，再原子更新内存缓存。
        synchronized (monitor) {
            if (transactionTemplate == null) {
                store.put(MODE_KEY, normalizedMode);
                store.put(LIMIT_KEY, String.valueOf(normalizedLimit));
            } else {
                transactionTemplate.executeWithoutResult(status -> {
                    store.put(MODE_KEY, normalizedMode);
                    store.put(LIMIT_KEY, String.valueOf(normalizedLimit));
                });
            }
            mode = normalizedMode;
            documentLimit = normalizedLimit;
        }
    }

    /**
     * 首次访问时从数据库加载参数。
     *
     * <p>实现要点：双重检查锁保证只加载一次；数据库缺键或格式非法时保持当前默认值；
     * 加载异常直接抛出，避免页面显示未初始化状态。
     */
    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (monitor) {
            if (loaded) {
                return;
            }
            mode = normalizeMode(store.find(MODE_KEY), mode);
            documentLimit = normalizeLimit(intValue(LIMIT_KEY, documentLimit));
            loaded = true;
        }
    }

    private String requireMode(String value) {
        String normalized = normalizeMode(value, null);
        if (normalized == null) {
            throw new BusinessValidationException(
                "TRADE_VALIDATION_PARAMETER_INVALID",
                "贸易背景校验模式必须为 OFF、BASIC 或 STRICT：" + value
            );
        }
        return normalized;
    }

    private int requireLimit(int value) {
        if (value < MIN_LIMIT || value > MAX_LIMIT) {
            throw new BusinessValidationException(
                "TRADE_VALIDATION_PARAMETER_INVALID",
                "跟单信息上限必须在 " + MIN_LIMIT + "–" + MAX_LIMIT + " 之间：" + value
            );
        }
        return value;
    }

    private static String normalizeMode(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        return MODES.contains(normalized) ? normalized : fallback;
    }

    private static int normalizeLimit(int value) {
        if (value < MIN_LIMIT) {
            return MIN_LIMIT;
        }
        return Math.min(value, DEFAULT_LIMIT);
    }

    private int intValue(String key, int fallback) {
        String value = store.find(key);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }
}
