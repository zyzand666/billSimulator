package com.finance.billsim.config;

import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.RuntimeParameterStore;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 报文发起时间窗口的运行参数策略。
 *
 * <p><b>职责契约：</b>配置边界：本类只维护日间处理窗口和结算截止时点两个运行参数及数据库
 * 持久化，不执行报文业务校验；{@code BusinessWindowService} 在每次入站校验时读取当前快照。
 * <p><b>结构说明：</b>日间窗口保存为单键 {@code business.window.daytime}（值形如
 * {@code 08:00-23:00}），结算截止时点保存为 {@code business.window.cutoff}；两者都写入
 * {@code sim_runtime_parameter}。按报文编号的覆盖键 {@code business.window.cutoff.<报文号>}
 * 仍然优先，供个别报文单独调整截止时点。数据库值在首次读取时懒加载，缺省或格式错误
 * 时回退到 {@code simulator.business.window.*} 配置默认值。
 * <p><b>关键不变量：</b>开始时间必须早于结束时间；数据库写入成功后才替换内存值；
 * 保存失败必须抛给调用方，不得向页面报告未生效的成功状态。
 */
@Service
public class BusinessWindowPolicy {
    /** 对外展示和参数页使用的时分格式。 */
    public static final DateTimeFormatter CLOCK_FORMAT =
        DateTimeFormatter.ofPattern("HH:mm");

    private static final String DAYTIME_KEY = "business.window.daytime";
    private static final String CUTOFF_KEY = "business.window.cutoff";
    private static final String CUTOFF_PREFIX = "business.window.cutoff.";
    private static final LocalTime DEFAULT_DAYTIME_START = LocalTime.of(8, 0);
    private static final LocalTime DEFAULT_DAYTIME_END = LocalTime.of(23, 0);
    private static final LocalTime DEFAULT_CUTOFF = LocalTime.of(23, 0);

    private final RuntimeParameterStore store;
    private final Object monitor = new Object();
    private volatile WindowRange daytimeWindow;
    private volatile LocalTime settlementCutoff;
    private volatile boolean loaded;

    /**
     * 不可变的日间处理起止时间快照，保证并发读取开始与结束时间不会出现撕裂读。
     */
    public static final class WindowRange {
        private final LocalTime start;
        private final LocalTime end;

        /**
         * 构造不可变窗口区间。
         *
         * @param start 开始时间。
         * @param end 结束时间。
         */
        public WindowRange(LocalTime start, LocalTime end) {
            this.start = start;
            this.end = end;
        }

        /**
         * 返回开始时间。
         *
         * @return 开始时间。
         */
        public LocalTime getStart() {
            return start;
        }

        /**
         * 返回结束时间。
         *
         * @return 结束时间。
         */
        public LocalTime getEnd() {
            return end;
        }

        /**
         * 格式化为 {@code HH:mm-HH:mm} 展示文本。
         *
         * @return 窗口文本。
         */
        public String formatText() {
            return format(start) + "-" + format(end);
        }
    }

    /**
     * 保存配置默认值，数据库值在首次读取时懒加载。
     *
     * <p>实现要点：构造阶段只解析 {@code simulator.business.window.*} 默认值并做格式回退，
     * 不访问数据库；这样 Flyway 迁移和数据库连接就绪后再读取运行参数表。
     *
     * @param store 运行参数数据库存储。
     * @param configuredDaytimeStart 未保存参数时的日间处理开始时间，格式 HH:mm。
     * @param configuredDaytimeEnd 未保存参数时的日间处理结束时间，格式 HH:mm。
     * @param configuredCutoff 未保存参数时的结算截止时点，格式 HH:mm。
     */
    @Autowired
    public BusinessWindowPolicy(
        RuntimeParameterStore store,
        @Value("${simulator.business.window.daytime-start:08:00}")
        String configuredDaytimeStart,
        @Value("${simulator.business.window.daytime-end:23:00}")
        String configuredDaytimeEnd,
        @Value("${simulator.business.window.settlement-cutoff:23:00}")
        String configuredCutoff
    ) {
        this.store = store;
        this.daytimeWindow = new WindowRange(
            parseOrDefault(configuredDaytimeStart, DEFAULT_DAYTIME_START),
            parseOrDefault(configuredDaytimeEnd, DEFAULT_DAYTIME_END)
        );
        this.settlementCutoff = parseOrDefault(configuredCutoff, DEFAULT_CUTOFF);
    }

    /**
     * 原子读取当前日间处理窗口快照，避免并发更新时读到旧开始时间与新结束时间的组合。
     *
     * @return 不可变日间窗口快照。
     */
    public WindowRange getDaytimeWindow() {
        ensureLoaded();
        return daytimeWindow;
    }

    /**
     * 返回日间处理窗口开始时间。
     *
     * <p>实现要点：首次访问触发懒加载，之后直接读取 volatile 快照。
     *
     * @return 当前配置的开始时间。
     */
    public LocalTime getDaytimeStart() {
        return getDaytimeWindow().getStart();
    }

    /**
     * 返回日间处理窗口结束时间。
     *
     * <p>实现要点：首次访问触发懒加载，之后直接读取 volatile 快照。
     *
     * @return 当前配置的结束时间。
     */
    public LocalTime getDaytimeEnd() {
        return getDaytimeWindow().getEnd();
    }

    /**
     * 返回结算指令默认截止时点。
     *
     * <p>实现要点：首次读取时从参数表加载，之后直接读取 volatile 运行值。
     *
     * @return 当前配置的默认截止时点。
     */
    public LocalTime getSettlementCutoff() {
        ensureLoaded();
        return settlementCutoff;
    }

    /**
     * 返回可直接展示的日间处理窗口文本，例如 {@code 08:00-23:00}。
     *
     * <p>实现要点：先确保参数已加载，再按 {@code HH:mm-HH:mm} 拼接，供页面和错误信息复用。
     *
     * @return 开始时间和结束时间组成的窗口文本。
     */
    public String daytimeWindowText() {
        return getDaytimeWindow().formatText();
    }

    /**
     * 更新并持久化日间处理窗口。
     *
     * <p>实现要点：先校验两个时间非空且开始早于结束，再把窗口写成一个参数键，数据库写入
     * 成功后才发布新的不可变内存快照；格式错误或区间非法时抛出 {@code BUSINESS_WINDOW_INVALID}。
     *
     * @param start 日间处理开始时间。
     * @param end 日间处理结束时间。
     */
    public void setDaytimeWindow(LocalTime start, LocalTime end) {
        ensureLoaded();
        if (start == null || end == null) {
            throw new BusinessValidationException(
                "BUSINESS_WINDOW_INVALID",
                "日间处理开始时间和结束时间不能为空"
            );
        }
        if (!start.isBefore(end)) {
            throw new BusinessValidationException(
                "BUSINESS_WINDOW_INVALID",
                "日间处理开始时间 " + format(start) + " 必须早于结束时间 " + format(end)
            );
        }
        synchronized (monitor) {
            store.put(DAYTIME_KEY, format(start) + "-" + format(end));
            daytimeWindow = new WindowRange(start, end);
        }
    }

    /**
     * 在同一把互斥锁下原子校验并保存日间窗口与结算截止时点，避免并发提交参数互相交错覆盖。
     *
     * @param start 日间处理开始时间。
     * @param end 日间处理结束时间。
     * @param cutoff 结算指令默认截止时点。
     */
    public void setWindowAndCutoff(LocalTime start, LocalTime end, LocalTime cutoff) {
        ensureLoaded();
        if (start == null || end == null || cutoff == null) {
            throw new BusinessValidationException(
                "BUSINESS_WINDOW_INVALID",
                "日间处理窗口和结算截止时点不能为空"
            );
        }
        if (!start.isBefore(end)) {
            throw new BusinessValidationException(
                "BUSINESS_WINDOW_INVALID",
                "日间处理开始时间 " + format(start) + " 必须早于结束时间 " + format(end)
            );
        }
        synchronized (monitor) {
            store.put(DAYTIME_KEY, format(start) + "-" + format(end));
            store.put(CUTOFF_KEY, format(cutoff));
            daytimeWindow = new WindowRange(start, end);
            settlementCutoff = cutoff;
        }
    }

    /**
     * 更新并持久化结算指令默认截止时点。
     *
     * <p>实现要点：空值拒绝，非空时先写参数表，成功后再发布内存值。
     *
     * @param cutoff 结算指令默认截止时点。
     */
    public void setSettlementCutoff(LocalTime cutoff) {
        ensureLoaded();
        if (cutoff == null) {
            throw new BusinessValidationException(
                "BUSINESS_WINDOW_INVALID",
                "结算截止时点不能为空"
            );
        }
        synchronized (monitor) {
            store.put(CUTOFF_KEY, format(cutoff));
            settlementCutoff = cutoff;
        }
    }

    /**
     * 返回指定报文实际使用的结算截止时点。
     *
     * <p>实现要点：先读取按报文编号的覆盖键 {@code business.window.cutoff.<报文号>}，
     * 命中且格式正确时优先使用；否则回退到页面配置的默认截止时点。
     *
     * @param messageCode CPES 报文编号，可为空。
     *
     * @return 该报文使用的截止时点。
     */
    public LocalTime cutoffFor(String messageCode) {
        ensureLoaded();
        if (messageCode != null && !messageCode.trim().isEmpty()) {
            String value = store.find(CUTOFF_PREFIX + messageCode.trim());
            LocalTime override = parse(value);
            if (override != null) {
                return override;
            }
        }
        return settlementCutoff;
    }

    /**
     * 把时分格式化为参数页和错误信息使用的 {@code HH:mm} 文本。
     *
     * <p>实现要点：统一使用 {@code CLOCK_FORMAT}，避免不同调用方产生 8:00 与 08:00 两种写法。
     *
     * @param time 待格式化的时间，不能为空。
     *
     * @return 形如 {@code 08:00} 的文本。
     */
    public static String format(LocalTime time) {
        return time.format(CLOCK_FORMAT);
    }

    /**
     * 解析 {@code HH:mm} 文本，格式非法时返回 null。
     *
     * <p>实现要点：只接受 {@code HH:mm}，空值和格式错误都返回 null，由调用方决定回退值。
     *
     * @param value 待解析的文本。
     *
     * @return 解析成功的时间；空值或格式错误返回 null。
     */
    private static LocalTime parse(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return LocalTime.parse(value.trim(), CLOCK_FORMAT);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    /**
     * 解析配置默认值，非法时回退到内置默认时间。
     *
     * <p>实现要点：复用 {@code parse}，结果为空时返回调用方给定的 fallback。
     *
     * @param value 配置中的时间文本，可为空。
     * @param fallback 解析失败时使用的默认时间。
     *
     * @return 解析成功的时间或回退值。
     */
    private static LocalTime parseOrDefault(String value, LocalTime fallback) {
        LocalTime parsed = parse(value);
        return parsed == null ? fallback : parsed;
    }

    /**
     * 首次访问时从数据库加载两个时间参数。
     *
     * <p>实现要点：双重检查锁保证只加载一次；日间窗口按 {@code 08:00-17:30} 解析，
     * 缺键或格式错误时保持配置默认值；加载失败直接抛出，避免页面显示未初始化状态。
     */
    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (monitor) {
            if (loaded) {
                return;
            }
            LocalTime[] window = parseWindow(store.find(DAYTIME_KEY));
            if (window != null) {
                daytimeWindow = new WindowRange(window[0], window[1]);
            }
            LocalTime storedCutoff = parse(store.find(CUTOFF_KEY));
            if (storedCutoff != null) {
                settlementCutoff = storedCutoff;
            }
            loaded = true;
        }
    }

    /**
     * 解析存储的日间窗口文本，非法区间返回 null。
     *
     * <p>实现要点：按第一个 {@code -} 切分，任一侧非法或开始不早于结束时返回 null。
     *
     * @param value 形如 {@code 08:00-17:30} 的参数值。
     *
     * @return 包含开始和结束时间的数组；格式错误或开始不早于结束时返回 null。
     */
    private static LocalTime[] parseWindow(String value) {
        if (value == null) {
            return null;
        }
        int separator = value.indexOf('-');
        if (separator <= 0 || separator >= value.length() - 1) {
            return null;
        }
        LocalTime start = parse(value.substring(0, separator));
        LocalTime end = parse(value.substring(separator + 1));
        if (start == null || end == null || !start.isBefore(end)) {
            return null;
        }
        return new LocalTime[] {start, end};
    }
}
