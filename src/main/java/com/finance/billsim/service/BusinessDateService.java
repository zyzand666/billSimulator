package com.finance.billsim.service;

import com.finance.billsim.config.BusinessDateProperties;
import com.finance.billsim.domain.BusinessDateState;
import com.finance.billsim.domain.BusinessDateSwitchRecord;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 票交所业务日期的唯一读取入口和进程内缓存。
 *
 * <p><b>职责契约：</b>业务边界：本类只回答“当前票交所业务日期是什么”以及下一营业日是什么，
 * 不执行切日、不生成报文、不修改日终运行。
 * <p><b>结构说明：</b>`currentDate` 首次从 `sim_business_date` 读取并缓存；`state` 每次读取数据库，
 * 供右上角和日终页展示；切日成功后由切日服务调用 `acceptNewDate` 刷新缓存。
 * <p><b>关键不变量：</b>业务日期不得取服务器自然日；缓存未命中时必须回退数据库；下一营业日只跳过周末。
 */
@Service
public class BusinessDateService implements BusinessDateProvider {
    private final BusinessDateStore store;
    private final BusinessDateProperties properties;
    private final BusinessCalendarService calendarService;
    private final Clock clock;
    private final Object monitor = new Object();
    private final ThreadLocal<LocalDate> transactionDateSnapshot =
        new ThreadLocal<LocalDate>();

    private volatile CachedState cachedState;

    /**
     * 构造业务日期服务（无日历表依赖，供不涉及 CCM.001 日历的单元测试使用）。
     *
     * @param store 业务日期状态持久化服务。
     * @param properties 自动切日和最大推进天数配置。
     * @param clock 实际时间时钟，用于首次初始化。
     */
    public BusinessDateService(
        BusinessDateStore store,
        BusinessDateProperties properties,
        Clock clock
    ) {
        this(store, properties, null, clock);
    }

    /**
     * 构造业务日期服务并注入 CCM.001 营业日日历服务。
     *
     * @param store 业务日期状态持久化服务。
     * @param properties 自动切日和最大推进天数配置。
     * @param calendarService CCM.001 营业日与节假日日历服务。
     * @param clock 实际时间时钟，用于首次初始化。
     */
    @org.springframework.beans.factory.annotation.Autowired
    public BusinessDateService(
        BusinessDateStore store,
        BusinessDateProperties properties,
        BusinessCalendarService calendarService,
        Clock clock
    ) {
        this.store = store;
        this.properties = properties;
        this.calendarService = calendarService;
        this.clock = clock;
    }

    /**
     * 为当前业务事务绑定一致的营业日快照，防止日切瞬间同一笔事务混用新旧营业日。
     *
     * <p>实现要点：支持嵌套调用，若当前线程已绑定快照则复用外层快照，返回是否为最外层绑定。
     *
     * @return 最外层绑定返回 true，调用方必须在 `finally` 中调用 {@link #clearTransactionSnapshot(boolean)}。
     */
    public boolean beginTransactionSnapshot() {
        if (transactionDateSnapshot.get() != null) {
            return false;
        }
        transactionDateSnapshot.set(currentLiveDate());
        return true;
    }

    /**
     * 释放当前线程绑定的事务级营业日快照。
     *
     * @param ownedByCaller 仅当 {@link #beginTransactionSnapshot()} 返回 true 时清理。
     */
    public void clearTransactionSnapshot(boolean ownedByCaller) {
        if (ownedByCaller) {
            transactionDateSnapshot.remove();
        }
    }

    /**
     * 返回当前票交所业务日期。
     *
     * <p>实现要点：若当前线程已绑定事务级营业日快照则优先返回快照，否则读取不可变进程缓存；
     * 缓存为空时读取数据库并初始化；绝不直接返回自然日。
     *
     * @return 当前业务日期。
     */
    @Override
    public LocalDate currentDate() {
        LocalDate snapshot = transactionDateSnapshot.get();
        if (snapshot != null) {
            return snapshot;
        }
        return currentLiveDate();
    }

    /**
     * 读取实时（不经事务快照）的当前营业日。
     *
     * @return 当前实时业务日期。
     */
    private LocalDate currentLiveDate() {
        CachedState current = cachedState;
        if (current != null && current.businessDate != null) {
            return current.businessDate;
        }
        return loadAndCache().businessDate;
    }

    /**
     * 返回当前系统状态。
     *
     * <p>实现要点：`SS00` 营业阶段、`SS01` 日终阶段；缓存为空时读取数据库。
     *
     * @return 返回当前系统状态。
     */
    public String currentStatus() {
        CachedState current = cachedState;
        if (current != null && current.systemStatus != null) {
            return current.systemStatus;
        }
        return loadAndCache().systemStatus;
    }

    /**
     * 从数据库重新加载业务日期并刷新缓存。
     *
     * <p>实现要点：在同一锁内读取状态行并整体发布不可变快照，避免日期与状态撕裂读。
     *
     * @return 返回刷新后的业务日期。
     */
    public LocalDate refresh() {
        synchronized (monitor) {
            BusinessDateState state = loadState();
            CachedState updated = new CachedState(
                state.getBusinessDate(),
                normalizeStatus(state.getSystemStatus())
            );
            cachedState = updated;
            return updated.businessDate;
        }
    }

    /**
     * 切日事务提交后接受新业务日期。
     *
     * <p>实现要点：只更新进程内缓存，不写数据库；调用方必须已提交切日事务。
     *
     * @param businessDate 新业务日期。
     */
    public void acceptNewDate(LocalDate businessDate) {
        if (businessDate == null) {
            throw new IllegalArgumentException("业务日期不能为空");
        }
        synchronized (monitor) {
            String status = cachedState == null ? "SS00" : cachedState.systemStatus;
            cachedState = new CachedState(businessDate, status);
        }
    }

    /**
     * 手工调整或切日事务提交后接受新的日期和状态。
     *
     * <p>实现要点：在锁内一次性发布 `(businessDate, systemStatus)` 不可变快照，消除撕裂读。
     *
     * @param businessDate 新业务日期。
     * @param systemStatus 新系统状态。
     */
    public void acceptNewState(LocalDate businessDate, String systemStatus) {
        if (businessDate == null) {
            throw new IllegalArgumentException("业务日期不能为空");
        }
        synchronized (monitor) {
            cachedState = new CachedState(businessDate, normalizeStatus(systemStatus));
        }
    }

    /**
     * 读取业务日期状态行，并在需要时初始化。
     *
     * <p>实现要点：每次读取数据库并同步不可变进程缓存，保证右上角徽标能看到其他实例推进后的日期。
     *
     * @return 返回状态行。
     */
    public BusinessDateState state() {
        BusinessDateState state = loadState();
        synchronized (monitor) {
            cachedState = new CachedState(
                state.getBusinessDate(),
                normalizeStatus(state.getSystemStatus())
            );
        }
        return state;
    }

    /**
     * 双重检查加载数据库营业日与系统状态并发布不可变快照。
     *
     * @return 已发布的不可变快照。
     */
    private CachedState loadAndCache() {
        synchronized (monitor) {
            if (cachedState == null) {
                BusinessDateState state = loadState();
                cachedState = new CachedState(
                    state.getBusinessDate(),
                    normalizeStatus(state.getSystemStatus())
                );
            }
            return cachedState;
        }
    }

    private static final class CachedState {
        private final LocalDate businessDate;
        private final String systemStatus;

        private CachedState(LocalDate businessDate, String systemStatus) {
            this.businessDate = businessDate;
            this.systemStatus = systemStatus;
        }
    }

    /**
     * 返回自然日，仅用于前端提示“业务日期是否落后自然日”和审计对照。
     *
     * <p>实现要点：只读取注入时钟，不修改业务日期，也不写数据库。
     *
     * @return 服务器当前自然日。
     */
    public LocalDate actualDate() {
        return LocalDate.now(clock);
    }

    /**
     * 返回当前业务日期的下一个营业日。
     *
     * <p>实现要点：先读取当前业务日期，再委托带参重载跳过周末。
     *
     * @return 下一个周一至周五。
     */
    public LocalDate nextBusinessDate() {
        return nextBusinessDate(currentDate());
    }

    /**
     * 返回指定日期的下一个营业日。
     *
     * <p>实现要点：只跳过周六、周日；法定节假日由切日请求显式指定目标日期处理。
     *
     * @param from 起始业务日期。
     *
     * @return 返回晚于 `from` 的第一个周一至周五。
     */
    public LocalDate nextBusinessDate(LocalDate from) {
        LocalDate candidate = from.plusDays(1);
        while (!isBusinessDay(candidate)) {
            candidate = candidate.plusDays(1);
        }
        return candidate;
    }

    /**
     * 判断日期是否为营业日。
     *
     * <p>实现要点：只判断周一至周五；法定节假日由切日请求显式指定目标日期处理。
     *
     * @param date 待判断日期。
     *
     * @return 周一至周五返回 true。
     */
    public boolean isBusinessDay(LocalDate date) {
        if (date == null) {
            return false;
        }
        if (calendarService != null) {
            return !calendarService.isHoliday(date);
        }
        DayOfWeek dayOfWeek = date.getDayOfWeek();
        return dayOfWeek != DayOfWeek.SATURDAY && dayOfWeek != DayOfWeek.SUNDAY;
    }

    /**
     * 构造右上角徽标和系统接口所需的业务日期状态。
     *
     * <p>实现要点：直接读取数据库，保证其他实例切日后本实例轮询能看到新日期；
     * 不返回报文正文，只返回日期、切日审计摘要和最近切日历史。
     *
     * @return 返回业务日期状态。
     */
    public Map<String, Object> status() {
        BusinessDateState state = loadState();
        String normalizedStatus = normalizeStatus(state.getSystemStatus());
        synchronized (monitor) {
            cachedState = new CachedState(state.getBusinessDate(), normalizedStatus);
        }
        LocalDate businessDate = state.getBusinessDate();
        LocalDate actualDate = actualDate();
        List<BusinessDateSwitchRecord> recent = store.findRecentSwitches(5);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("businessDate", businessDate);
        result.put("previousBusinessDate", state.getPreviousBusinessDate());
        result.put("systemStatus", normalizeStatus(state.getSystemStatus()));
        result.put(
            "systemStatusLabel",
            statusLabel(normalizeStatus(state.getSystemStatus()))
        );
        result.put("actualDate", actualDate);
        result.put("nextBusinessDate", nextBusinessDate(businessDate));
        result.put("businessDay", isBusinessDay(businessDate));
        result.put("behindActualDate", businessDate.isBefore(actualDate));
        result.put("lastSwitchAt", state.getLastSwitchAt());
        result.put("lastSwitchBy", state.getLastSwitchBy());
        result.put("lastSwitchReason", state.getLastSwitchReason());
        result.put("maxSwitchDays", properties.getMaxSwitchDays());
        result.put("recentSwitches", recent);
        return result;
    }

    /**
     * 加载状态行；缺失时抛出明确错误，避免静默退回自然日。
     *
     * <p>实现要点：调用持久化服务的初始化逻辑；状态行缺失或日期为空时快速失败。
     *
     * @return 返回状态行。
     */
    private BusinessDateState loadState() {
        BusinessDateState state = store.loadOrInitialize(LocalDate.now(clock));
        if (state == null || state.getBusinessDate() == null) {
            throw new IllegalStateException(
                "票交所业务日期状态不存在，请检查 Flyway 迁移 V34/V35"
            );
        }
        return state;
    }

    /**
     * 规范化系统状态，空值回退为营业阶段。
     *
     * @param status 原始状态。
     *
     * @return 返回 `SS00` 或 `SS01`。
     */
    public static String normalizeStatus(String status) {
        return "SS01".equals(status) ? "SS01" : "SS00";
    }

    /**
     * 返回系统状态中文标签。
     *
     * @param status 系统状态。
     *
     * @return 返回 `营业阶段` 或 `日终阶段`。
     */
    public static String statusLabel(String status) {
        return "SS01".equals(normalizeStatus(status)) ? "日终阶段" : "营业阶段";
    }
}
