package com.finance.billsim.service;

import com.finance.billsim.domain.BusinessDateState;
import com.finance.billsim.domain.BusinessDateSwitchRecord;
import com.finance.billsim.persistence.mapper.BusinessDateMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 业务日期状态和切日历史的短事务持久化服务。
 *
 * <p><b>职责契约：</b>持久化编排边界：本类只负责状态行读取/初始化、行锁、条件更新和切日历史写入，
 * 不决定切日目标、不校验日终任务、不下发报文。
 * <p><b>结构说明：</b>`loadOrInitialize` 先无事务读取状态行，仅在哨兵日期首次初始化时开启短事务，
 * 避免高频轮询平白占用事务连接；`lockState` 必须在调用方事务内使用；`updateState` 带版本号条件，
 * 受影响行数由切日服务判断。
 * <p><b>关键不变量：</b>初始化只更新哨兵日期；切日更新只允许版本号匹配；任何异常都不得吞掉。
 */
@Service
public class BusinessDateStore {
    private static final LocalDate INITIAL_SENTINEL = LocalDate.of(1900, 1, 1);

    private final BusinessDateMapper mapper;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    /**
     * 构造业务日期持久化服务（供不依赖事务管理器的单元测试使用）。
     *
     * <p>实现要点：保存 Mapper 和实际时间时钟，构造器不访问数据库。
     *
     * @param mapper 业务日期 MyBatis 映射。
     * @param clock 实际时间时钟，用于初始化时间和切日审计时间。
     */
    public BusinessDateStore(BusinessDateMapper mapper, Clock clock) {
        this(mapper, clock, null);
    }

    /**
     * 构造业务日期持久化服务并装配事务模板，仅在哨兵日期首次初始化时开启写事务。
     *
     * @param mapper 业务日期 MyBatis 映射。
     * @param clock 实际时间时钟，用于初始化时间和切日审计时间。
     * @param transactionManager Spring 事务管理器；单测可为空。
     */
    @Autowired
    public BusinessDateStore(
        BusinessDateMapper mapper,
        Clock clock,
        PlatformTransactionManager transactionManager
    ) {
        this.mapper = mapper;
        this.clock = clock;
        this.transactionTemplate = transactionManager == null
            ? null
            : new TransactionTemplate(transactionManager);
    }

    /**
     * 读取业务日期状态；如果仍是哨兵日期，则用实际自然日初始化。
     *
     * <p>实现要点：常规读取不开启数据库事务，减少前端 30 秒轮询的事务与连接开销；
     * 仅在首次命中哨兵日期时进入短事务条件更新，保证并发下最多一个请求生效。
     *
     * @param initialBusinessDate 首次初始化使用的业务日期。
     *
     * @return 返回初始化后的状态行。
     */
    public BusinessDateState loadOrInitialize(LocalDate initialBusinessDate) {
        BusinessDateState state = mapper.findState();
        if (state == null || !INITIAL_SENTINEL.equals(state.getBusinessDate())) {
            return state;
        }
        if (transactionTemplate == null) {
            mapper.initializeState(initialBusinessDate, LocalDateTime.now(clock));
            return mapper.findState();
        }
        return transactionTemplate.execute(status -> {
            mapper.initializeState(initialBusinessDate, LocalDateTime.now(clock));
            return mapper.findState();
        });
    }

    /**
     * 对业务日期状态行加行锁。
     *
     * <p>实现要点：必须在切日事务内调用，锁一直持有到事务提交或回滚。
     *
     * @return 返回被锁定的状态行。
     */
    public BusinessDateState lockState() {
        return mapper.lockState();
    }

    /**
     * 按版本号条件更新业务日期。
     *
     * <p>实现要点：把切日前后的日期、版本号、操作人和原因传给 Mapper，由受影响行数判断并发冲突。
     *
     * @param fromDate 切日前业务日期。
     * @param toDate 新业务日期。
     * @param systemStatus 新系统状态。
     * @param versionNo 旧版本号，必须等于数据库当前值。
     * @param switchedAt 切日实际时间。
     * @param operatorId 操作人或任务标识。
     * @param reason 切日原因，写入状态行和切日历史。
     *
     * @return 返回数据库受影响行数。
     */
    public int updateState(
        LocalDate fromDate,
        LocalDate toDate,
        String systemStatus,
        Long versionNo,
        LocalDateTime switchedAt,
        String operatorId,
        String reason
    ) {
        return mapper.updateState(
            toDate,
            fromDate,
            systemStatus,
            versionNo,
            switchedAt,
            operatorId,
            reason
        );
    }

    /**
     * 只更新系统状态，不改变业务日期。
     *
     * @param systemStatus 新系统状态。
     * @param versionNo 旧版本号。
     * @param changedAt 变更实际时间。
     * @param operatorId 操作人或任务标识。
     * @param reason 变更原因。
     *
     * @return 返回数据库受影响行数。
     */
    public int updateStatus(
        String systemStatus,
        Long versionNo,
        LocalDateTime changedAt,
        String operatorId,
        String reason
    ) {
        return mapper.updateStatus(
            systemStatus,
            versionNo,
            changedAt,
            operatorId,
            reason
        );
    }

    /**
     * 读取下一个切日历史主键。
     *
     * <p>实现要点：在状态行锁内取最大值加一，不依赖数据库自增语法。
     *
     * @return 返回下一个可用主键。
     */
    public Long nextSwitchId() {
        return mapper.nextSwitchId();
    }

    /**
     * 写入切日历史。
     *
     * <p>实现要点：只追加历史记录，不覆盖旧记录。
     *
     * @param record 切日历史记录。
     */
    public void insertSwitch(BusinessDateSwitchRecord record) {
        mapper.insertSwitch(record);
    }

    /**
     * 查询指定业务日期已成功的日终任务编码。
     *
     * <p>实现要点：只返回 `SUCCEEDED` 运行的不同任务编码，供切日前置校验使用。
     *
     * @param businessDate 待检查的日终业务日期。
     *
     * @return 返回已成功任务编码列表。
     */
    public List<String> findSucceededJobCodes(LocalDate businessDate) {
        return mapper.findSucceededJobCodes(businessDate);
    }

    /**
     * 查询最近切日历史。
     *
     * <p>实现要点：按切日时间倒序返回指定条数，条数限制在 1 至 100。
     *
     * @param limit 返回条数，超出范围时自动收敛。
     *
     * @return 返回按切日时间倒序的历史。
     */
    public List<BusinessDateSwitchRecord> findRecentSwitches(int limit) {
        return mapper.findRecentSwitches(Math.max(1, Math.min(limit, 100)));
    }
}
