package com.finance.billsim.config;

import com.finance.billsim.service.RuntimeParameterStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 管理人工联调时可动态调整的入站报文校验参数。
 *
 * <p><b>职责契约：</b>配置边界：本类只维护测试参数和数据库持久化，不执行报文业务校验；
 * 协议解析器和入站门禁读取当前快照决定是否执行可选校验。
 * <p><b>结构说明：</b>核心状态为报文长度与摘要校验开关、企业信息报备校验开关、
 * 渠道登录门禁开关、表格数据字号、全站字号偏移和资源监控刷新间隔；参数保存在
 * `sim_runtime_parameter` 表，键沿用原 properties 键名。数据库值在首次读取时懒加载，
 * 表缺省或参数缺失时使用 `@Value` 默认值。
 * <p><b>关键不变量：</b>数据库写入失败时不得静默修改内存值；保存失败必须向调用方暴露。
 */
@Service
public class InboundValidationPolicy {
    private static final String VALIDATE_MESSAGE_LENGTH_KEY =
        "inbound.validation.validateMessageLength";
    private static final String VALIDATE_REPORTED_ENTERPRISE_KEY =
        "inbound.validation.validateReportedEnterprise";
    private static final String VERIFY_INBOUND_SIGNATURE_KEY =
        "inbound.validation.verifyInboundSignature";
    private static final String REQUIRE_CERTIFICATE_BINDING_KEY =
        "inbound.validation.requireCertificateBinding";
    private static final String REQUIRE_LOGIN_KEY = "inbound.validation.requireLogin";
    private static final String REQUIRE_PKM_REGISTRATION_KEY =
        "inbound.validation.requirePkmRegistration";
    private static final String TABLE_FONT_SIZE_KEY = "display.tableFontSize";
    private static final String FONT_OFFSET_KEY = "display.fontOffsetPx";
    private static final String MONITOR_INTERVAL_KEY = "display.monitorIntervalSeconds";
    private static final int MIN_TABLE_FONT_SIZE = 13;
    private static final int MAX_TABLE_FONT_SIZE = 16;
    private static final int MIN_FONT_OFFSET = -1;
    private static final int MAX_FONT_OFFSET = 3;
    private static final int DEFAULT_MONITOR_INTERVAL = 5;
    private static final int[] MONITOR_INTERVAL_OPTIONS = {3, 5, 10, 30};

    private final RuntimeParameterStore store;
    private final Object monitor = new Object();
    private volatile boolean validateMessageLength;
    private volatile boolean validateReportedEnterprise;
    private volatile boolean verifyInboundSignature;
    private volatile boolean requireCertificateBinding;
    private volatile boolean requireLogin;
    private volatile boolean requirePkmRegistration;
    private volatile int tableFontSize;
    private volatile int fontOffsetPx;
    private volatile int monitorIntervalSeconds;
    private volatile boolean loaded;

    /**
     * 兼容既有 8 参测试调用的构造器，数字证书绑定门禁默认关闭。
     *
     * @param store 运行参数数据库存储。
     * @param configuredDefault 未保存参数时的是否校验报文长度默认值。
     * @param configuredReportedEnterpriseDefault 未保存参数时的企业报备校验默认值。
     * @param configuredTableFontSize 未保存参数时的表格数据字号默认值。
     * @param configuredFontOffset 未保存参数时的全站字号偏移默认值。
     * @param configuredMonitorInterval 未保存参数时的资源监控刷新间隔默认值（秒）。
     * @param configuredRequireLogin 未保存参数时是否开启渠道登录门禁的默认值。
     * @param configuredRequirePkmRegistration 未保存参数时是否开启 PKM 公钥登记门禁的默认值。
     */
    public InboundValidationPolicy(
        RuntimeParameterStore store,
        boolean configuredDefault,
        boolean configuredReportedEnterpriseDefault,
        int configuredTableFontSize,
        int configuredFontOffset,
        int configuredMonitorInterval,
        boolean configuredRequireLogin,
        boolean configuredRequirePkmRegistration
    ) {
        this(
            store,
            configuredDefault,
            configuredReportedEnterpriseDefault,
            configuredTableFontSize,
            configuredFontOffset,
            configuredMonitorInterval,
            false,
            configuredRequireLogin,
            configuredRequirePkmRegistration
        );
    }

    /**
     * 兼容既有 9 参测试调用的构造器，入站报文验签默认开启。
     *
     * @param store 运行参数数据库存储。
     * @param configuredDefault 未保存参数时的是否校验报文长度默认值。
     * @param configuredReportedEnterpriseDefault 未保存参数时的企业报备校验默认值。
     * @param configuredTableFontSize 未保存参数时的表格数据字号默认值。
     * @param configuredFontOffset 未保存参数时的全站字号偏移默认值。
     * @param configuredMonitorInterval 未保存参数时的资源监控刷新间隔默认值（秒）。
     * @param configuredRequireCertificateBinding 未保存参数时是否开启数字证书绑定门禁的默认值。
     * @param configuredRequireLogin 未保存参数时是否开启渠道登录门禁的默认值。
     * @param configuredRequirePkmRegistration 未保存参数时是否开启 PKM 公钥登记门禁的默认值。
     */
    public InboundValidationPolicy(
        RuntimeParameterStore store,
        boolean configuredDefault,
        boolean configuredReportedEnterpriseDefault,
        int configuredTableFontSize,
        int configuredFontOffset,
        int configuredMonitorInterval,
        boolean configuredRequireCertificateBinding,
        boolean configuredRequireLogin,
        boolean configuredRequirePkmRegistration
    ) {
        this(
            store,
            configuredDefault,
            configuredReportedEnterpriseDefault,
            true,
            configuredTableFontSize,
            configuredFontOffset,
            configuredMonitorInterval,
            configuredRequireCertificateBinding,
            configuredRequireLogin,
            configuredRequirePkmRegistration
        );
    }

    /**
     * 保存配置默认值，数据库值在首次读取时懒加载。
     *
     * <p>实现要点：构造阶段只应用 `@Value` 默认值并做范围裁剪，不访问数据库；
     * 这样 Flyway 迁移和数据库连接就绪后再读取 `sim_runtime_parameter`。
     *
     * @param store 运行参数数据库存储。
     * @param configuredDefault 未保存参数时的是否校验报文长度默认值。
     * @param configuredReportedEnterpriseDefault 未保存参数时的企业报备校验默认值。
     * @param configuredVerifyInboundSignature 未保存参数时是否校验入站报文签名的默认值。
     * @param configuredTableFontSize 未保存参数时的表格数据字号默认值。
     * @param configuredFontOffset 未保存参数时的全站字号偏移默认值。
     * @param configuredMonitorInterval 未保存参数时的资源监控刷新间隔默认值（秒）。
     * @param configuredRequireCertificateBinding 未保存参数时是否开启数字证书绑定门禁的默认值。
     * @param configuredRequireLogin 未保存参数时是否开启渠道登录门禁的默认值。
     * @param configuredRequirePkmRegistration 未保存参数时是否开启 PKM 公钥登记门禁的默认值。
     */
    @Autowired
    public InboundValidationPolicy(
        RuntimeParameterStore store,
        @Value("${simulator.inbound-validation.validate-message-length:true}")
        boolean configuredDefault,
        @Value("${simulator.inbound-validation.validate-reported-enterprise:true}")
        boolean configuredReportedEnterpriseDefault,
        @Value("${simulator.inbound-validation.verify-inbound-signature:true}")
        boolean configuredVerifyInboundSignature,
        @Value("${simulator.display.table-font-size:15}")
        int configuredTableFontSize,
        @Value("${simulator.display.font-offset-px:0}")
        int configuredFontOffset,
        @Value("${simulator.display.monitor-interval-seconds:5}")
        int configuredMonitorInterval,
        @Value("${simulator.inbound-validation.require-certificate-binding:true}")
        boolean configuredRequireCertificateBinding,
        @Value("${simulator.inbound-validation.require-login:true}")
        boolean configuredRequireLogin,
        @Value("${simulator.inbound-validation.require-pkm-registration:true}")
        boolean configuredRequirePkmRegistration
    ) {
        this.store = store;
        this.validateMessageLength = configuredDefault;
        this.validateReportedEnterprise = configuredReportedEnterpriseDefault;
        this.verifyInboundSignature = configuredVerifyInboundSignature;
        this.requireCertificateBinding = configuredRequireCertificateBinding;
        this.requireLogin = configuredRequireLogin;
        this.requirePkmRegistration = configuredRequirePkmRegistration;
        this.tableFontSize = clampTableFontSize(configuredTableFontSize);
        this.fontOffsetPx = clampFontOffset(configuredFontOffset);
        this.monitorIntervalSeconds = normalizeMonitorInterval(
            configuredMonitorInterval
        );
    }

    /**
     * 返回当前是否比较输入报文头声明的正文长度与 SHA-256。
     *
     * <p>实现要点：首次读取时从数据库加载全部参数，之后直接读取 volatile 运行值。
     *
     * @return 开启校验返回 true，否则返回 false。
     */
    public boolean isValidateMessageLength() {
        ensureLoaded();
        return validateMessageLength;
    }

    /**
     * 更新并持久化参数；数据库写入成功后才替换内存运行值。
     *
     * <p>实现要点：先确保已加载其他参数，再在同一监视器内写入参数表，最后发布新的
     * volatile 值；数据库异常会直接抛给管理 API。
     *
     * @param enabled 是否开启报文长度与摘要校验。
     */
    public void setValidateMessageLength(boolean enabled) {
        ensureLoaded();
        synchronized (monitor) {
            store.put(VALIDATE_MESSAGE_LENGTH_KEY, String.valueOf(enabled));
            validateMessageLength = enabled;
        }
    }

    /**
     * 返回当前是否执行企业、机构和账户报备准入校验。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     * @return 开启企业信息报备校验返回 true。
     */
    public boolean isValidateReportedEnterprise() {
        ensureLoaded();
        return validateReportedEnterprise;
    }

    /**
     * 更新并持久化企业信息报备校验开关。
     *
     * <p>实现要点：先写参数表，成功后再发布内存值。
     * @param enabled 是否执行企业信息报备校验。
     */
    public void setValidateReportedEnterprise(boolean enabled) {
        ensureLoaded();
        synchronized (monitor) {
            store.put(
                VALIDATE_REPORTED_ENTERPRISE_KEY,
                String.valueOf(enabled)
            );
            validateReportedEnterprise = enabled;
        }
    }

    /**
     * 返回当前是否对 CCM.013.002、PKM.001.001 和 PKM.003.001 执行密码学验签。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值；关闭后跳过三类入站报文的
     * PKCS#7 / SM2 裸签验签，便于无加密机/签名服务器的内网联调环境完成安全握手流程。
     *
     * @return 开启入站报文验签返回 true。
     */
    public boolean isVerifyInboundSignature() {
        ensureLoaded();
        return verifyInboundSignature;
    }

    /**
     * 更新并持久化入站报文验签开关。
     *
     * <p>实现要点：先写参数表，成功后再发布内存值。
     *
     * @param enabled 是否对 CCM.013 / PKM.001 / PKM.003 执行密码学验签。
     */
    public void setVerifyInboundSignature(boolean enabled) {
        ensureLoaded();
        synchronized (monitor) {
            store.put(VERIFY_INBOUND_SIGNATURE_KEY, String.valueOf(enabled));
            verifyInboundSignature = enabled;
        }
    }

    /**
     * 返回当前是否要求渠道先通过 CCM.013.002 绑定生效中的数字证书。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     *
     * @return 开启数字证书绑定门禁返回 true。
     */
    public boolean isRequireCertificateBinding() {
        ensureLoaded();
        return requireCertificateBinding;
    }

    /**
     * 更新并持久化数字证书绑定门禁开关。
     *
     * <p>实现要点：先写参数表，成功后再发布内存值。
     *
     * @param enabled 是否要求先通过 CCM.013.002 绑定数字证书。
     */
    public void setRequireCertificateBinding(boolean enabled) {
        ensureLoaded();
        synchronized (monitor) {
            store.put(REQUIRE_CERTIFICATE_BINDING_KEY, String.valueOf(enabled));
            requireCertificateBinding = enabled;
        }
    }

    /**
     * 返回当前是否要求业务报文先通过 CCM.005.002 登录。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     * @return 开启渠道登录门禁返回 true。
     */
    public boolean isRequireLogin() {
        ensureLoaded();
        return requireLogin;
    }

    /**
     * 更新并持久化渠道登录门禁开关。
     *
     * <p>实现要点：先写参数表，成功后再发布内存值。
     * @param enabled 是否要求业务报文先登录。
     */
    public void setRequireLogin(boolean enabled) {
        ensureLoaded();
        synchronized (monitor) {
            store.put(REQUIRE_LOGIN_KEY, String.valueOf(enabled));
            requireLogin = enabled;
        }
    }

    /**
     * 返回当前是否要求业务报文在 PKM.003 公钥登记成功后才可处理。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     *
     * @return 开启 PKM 登记门禁返回 true。
     */
    public boolean isRequirePkmRegistration() {
        ensureLoaded();
        return requirePkmRegistration;
    }

    /**
     * 更新并持久化 PKM 公钥登记门禁开关。
     *
     * <p>实现要点：先写参数表，成功后再发布内存值。
     *
     * @param enabled 是否要求业务报文先完成 PKM.003 登记。
     */
    public void setRequirePkmRegistration(boolean enabled) {
        ensureLoaded();
        synchronized (monitor) {
            store.put(
                REQUIRE_PKM_REGISTRATION_KEY,
                String.valueOf(enabled)
            );
            requirePkmRegistration = enabled;
        }
    }

    /**
     * 返回当前表格数据字号，单位为像素。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     * @return 当前表格数据字号。
     */
    public int getTableFontSize() {
        ensureLoaded();
        return tableFontSize;
    }

    /**
     * 更新并持久化表格数据字号。
     *
     * <p>实现要点：先裁剪到允许范围，再写参数表并发布内存值。
     * @param size 目标表格数据字号。
     */
    public void setTableFontSize(int size) {
        ensureLoaded();
        int normalized = clampTableFontSize(size);
        synchronized (monitor) {
            store.put(TABLE_FONT_SIZE_KEY, String.valueOf(normalized));
            tableFontSize = normalized;
        }
    }

    /**
     * 返回当前全站字号偏移，单位为像素。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     * @return 当前全站字号偏移，范围 -1 至 3 像素。
     */
    public int getFontOffsetPx() {
        ensureLoaded();
        return fontOffsetPx;
    }

    /**
     * 更新并持久化全站字号偏移。
     *
     * <p>实现要点：先裁剪到允许范围，再写参数表并发布内存值。
     * @param offset 目标全站字号偏移，单位像素。
     */
    public void setFontOffsetPx(int offset) {
        ensureLoaded();
        int normalized = clampFontOffset(offset);
        synchronized (monitor) {
            store.put(FONT_OFFSET_KEY, String.valueOf(normalized));
            fontOffsetPx = normalized;
        }
    }

    /**
     * 返回资源监控组件的刷新间隔，单位为秒。
     *
     * <p>实现要点：首次读取时从参数表加载，之后读取 volatile 运行值。
     * @return 当前刷新间隔，只可能为 3、5、10、30 秒。
     */
    public int getMonitorIntervalSeconds() {
        ensureLoaded();
        return monitorIntervalSeconds;
    }

    /**
     * 更新并持久化资源监控刷新间隔。
     *
     * <p>实现要点：先归一化到允许档位，再写参数表并发布内存值。
     * @param seconds 目标刷新间隔，单位秒。
     */
    public void setMonitorIntervalSeconds(int seconds) {
        ensureLoaded();
        int normalized = normalizeMonitorInterval(seconds);
        synchronized (monitor) {
            store.put(MONITOR_INTERVAL_KEY, String.valueOf(normalized));
            monitorIntervalSeconds = normalized;
        }
    }

    /**
     * 首次访问时从数据库加载全部参数。
     *
     * <p>实现要点：双重检查锁保证只加载一次；每项以当前默认值为回退，数据库缺键或
     * 格式错误时保持配置默认值；加载失败直接抛出，避免页面显示未初始化状态。
     */
    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (monitor) {
            if (loaded) {
                return;
            }
            validateMessageLength = booleanValue(
                VALIDATE_MESSAGE_LENGTH_KEY,
                validateMessageLength
            );
            validateReportedEnterprise = booleanValue(
                VALIDATE_REPORTED_ENTERPRISE_KEY,
                validateReportedEnterprise
            );
            verifyInboundSignature = booleanValue(
                VERIFY_INBOUND_SIGNATURE_KEY,
                verifyInboundSignature
            );
            requireCertificateBinding = booleanValue(
                REQUIRE_CERTIFICATE_BINDING_KEY,
                requireCertificateBinding
            );
            requireLogin = booleanValue(REQUIRE_LOGIN_KEY, requireLogin);
            requirePkmRegistration = booleanValue(
                REQUIRE_PKM_REGISTRATION_KEY,
                requirePkmRegistration
            );
            tableFontSize = clampTableFontSize(intValue(
                TABLE_FONT_SIZE_KEY,
                tableFontSize
            ));
            fontOffsetPx = clampFontOffset(intValue(
                FONT_OFFSET_KEY,
                fontOffsetPx
            ));
            monitorIntervalSeconds = normalizeMonitorInterval(intValue(
                MONITOR_INTERVAL_KEY,
                monitorIntervalSeconds
            ));
            loaded = true;
        }
    }

    /**
     * 从参数表读取整数值并在缺失或格式错误时应用默认值。
     *
     * <p>实现要点：调用运行参数存储查询字符串，解析失败时返回 fallback。
     * @param key 运行参数键。
     * @param fallback 键不存在或解析失败时使用的默认值。
     *
     * @return 解析后的整数值。
     */
    private int intValue(String key, int fallback) {
        String value = store.find(key);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    /**
     * 将表格数据字号约束在允许的显示范围内。
     *
     * <p>实现要点：只做上下界裁剪，不访问数据库。
     * @param size 用户选择的表格字号，允许 13 至 16 像素。
     *
     * @return 裁剪到 13 至 16 之间的表格字号。
     */
    private int clampTableFontSize(int size) {
        return Math.max(MIN_TABLE_FONT_SIZE, Math.min(MAX_TABLE_FONT_SIZE, size));
    }

    /**
     * 将全站字号偏移约束在允许范围内。
     *
     * <p>实现要点：只做上下界裁剪，不访问数据库。
     * @param offset 用户选择的字号偏移，允许 -1 至 3 像素。
     *
     * @return 裁剪到 -1 至 3 之间的字号偏移。
     */
    private int clampFontOffset(int offset) {
        return Math.max(MIN_FONT_OFFSET, Math.min(MAX_FONT_OFFSET, offset));
    }

    /**
     * 将资源监控刷新间隔约束为允许的档位。
     *
     * <p>实现要点：只接受 3/5/10/30 秒，其他值返回 5 秒。
     * @param seconds 用户选择的刷新间隔，单位秒。
     *
     * @return 允许档位中的刷新间隔。
     */
    private int normalizeMonitorInterval(int seconds) {
        for (int option : MONITOR_INTERVAL_OPTIONS) {
            if (option == seconds) {
                return option;
            }
        }
        return DEFAULT_MONITOR_INTERVAL;
    }

    /**
     * 从参数表读取布尔值并在缺失时应用默认值。
     *
     * <p>实现要点：调用运行参数存储查询字符串，null 时返回 fallback。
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
