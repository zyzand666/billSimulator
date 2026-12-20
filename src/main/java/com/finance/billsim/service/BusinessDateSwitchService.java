package com.finance.billsim.service;

import com.finance.billsim.config.BusinessDateProperties;
import com.finance.billsim.domain.BusinessDateState;
import com.finance.billsim.domain.BusinessDateSwitchRecord;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 票交所切日状态机。
 *
 * <p><b>职责契约：</b>业务边界：本类负责锁定业务日期状态、校验日终收口任务、下发营业日调整通知、
 * 条件更新业务日期并写入切日历史；不执行五个日终收口任务本身。
 * <p><b>结构说明：</b>`switchTo` 是唯一改变业务日期的入口；`missingClosingJobCodes` 供日终任务和管理端预检；
 * 状态更新与通知、历史写入处于同一事务。
 * <p><b>关键不变量：</b>只有当前业务日期的六个收口任务全部成功后才能切日；切日只能前进；
 * 同一目标日期重复切日幂等；切日失败不得改变业务日期。
 */
@Service
public class BusinessDateSwitchService {
    private static final String DEFAULT_OPERATOR = "SYSTEM";

    private final BusinessDateStore store;
    private final BusinessDateService businessDateService;
    private final BusinessDateNoticeService noticeService;
    private final BusinessDateProperties properties;
    private final BusinessSubjectMessageService subjectMessageService;
    private final Clock clock;

    /**
     * 构造切日状态机（测试兼容重载，不注入业务主体服务时跳过到期承接关系自动生效）。
     *
     * @param store 业务日期持久化服务。
     * @param businessDateService 业务日期缓存服务。
     * @param noticeService 切日通知下发器。
     * @param properties 切日配置，包括最大推进天数。
     * @param clock 实际时间时钟。
     */
    public BusinessDateSwitchService(
        BusinessDateStore store,
        BusinessDateService businessDateService,
        BusinessDateNoticeService noticeService,
        BusinessDateProperties properties,
        Clock clock
    ) {
        this(store, businessDateService, noticeService, properties, null, clock);
    }

    /**
     * 构造切日状态机。
     *
     * <p>实现要点：保存持久化、缓存、通知、配置、业务主体承接生效服务和时钟协作者，构造器不执行切日。
     *
     * @param store 业务日期持久化服务。
     * @param businessDateService 业务日期缓存服务。
     * @param noticeService 切日通知下发器。
     * @param properties 切日配置，包括最大推进天数。
     * @param subjectMessageService 业务主体主数据服务，切日时触发到期承接关系自动生效。
     * @param clock 实际时间时钟。
     */
    @Autowired
    public BusinessDateSwitchService(
        BusinessDateStore store,
        BusinessDateService businessDateService,
        BusinessDateNoticeService noticeService,
        BusinessDateProperties properties,
        BusinessSubjectMessageService subjectMessageService,
        Clock clock
    ) {
        this.store = store;
        this.businessDateService = businessDateService;
        this.noticeService = noticeService;
        this.properties = properties;
        this.subjectMessageService = subjectMessageService;
        this.clock = clock;
    }

    /**
     * 日终批处理开始时进入日终阶段：状态改为 `SS01` 并下发 `CCM.004.002`。
     *
     * <p>实现要点：锁定状态行后校验业务日期；已经是 `SS01` 时直接返回空通知结果，
     * 避免重复日终触发重复下发；状态更新与通知同事务提交。
     *
     * <p>失败语义：状态行缺失、业务日期不是当前业务日期或并发冲突时抛出业务异常，
     * 不改变业务日期和状态。
     *
     * @param businessDate 日终运行所属业务日期。
     * @param reason 进入日终阶段原因，写入最近调整摘要。
     *
     * @return 返回 `CCM.004.002` 通知统计；已是 `SS01` 时返回空统计。
     */
    @Transactional
    public BusinessDateNoticeService.BusinessDateNoticeResult enterDayEndStage(
        LocalDate businessDate,
        String reason
    ) {
        BusinessDateNoticeService.BusinessDateNoticeResult result =
            new BusinessDateNoticeService.BusinessDateNoticeResult();
        BusinessDateState state = store.lockState();
        if (state == null || state.getBusinessDate() == null) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_STATE_MISSING",
                "票交所业务日期状态不存在，无法进入日终阶段"
            );
        }
        if (!state.getBusinessDate().equals(businessDate)) {
            throw new BusinessValidationException(
                "DAY_END_DATE_NOT_CURRENT",
                "日终任务只能对当前票交所业务日期 "
                    + state.getBusinessDate() + " 执行，不能执行 " + businessDate
            );
        }
        String originalStatus = BusinessDateService.normalizeStatus(
            state.getSystemStatus()
        );
        if ("SS01".equals(originalStatus)) {
            return result;
        }
        LocalDateTime changedAt = LocalDateTime.now(clock);
        long versionNo = state.getVersionNo() == null ? 0L : state.getVersionNo();
        String storedReason = truncate(
            reason == null || reason.trim().isEmpty()
                ? "日终批处理进入日终阶段"
                : reason.trim(),
            500
        );
        BusinessDateNoticeService.BusinessDateNoticeResult notice =
            noticeService.publish(
                businessDate,
                businessDate,
                originalStatus,
                "SS01"
            );
        int updated = store.updateStatus(
            "SS01",
            versionNo,
            changedAt,
            DEFAULT_OPERATOR,
            storedReason
        );
        if (updated != 1) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_SWITCH_CONFLICT",
                "业务日期状态已被其他操作修改，请刷新后重试"
            );
        }
        publishCacheAfterCommit(businessDate, "SS01");
        return notice;
    }

    /**
     * 切日到指定目标日期。
     *
     * <p>实现要点：先锁定状态行，再校验目标日期和六个收口任务；通知、状态更新、历史写入同事务提交。
     *
     * <p>失败语义：目标日期为空、回退、非营业日、超出最大推进天数、收口任务未全部成功时抛出
     * BusinessValidationException，业务日期保持不变。
     *
     * @param targetDate 目标业务日期；为空时取下一个营业日。
     * @param mode 切日模式：`MANUAL`、`AUTO` 或 `DAY_END`。
     * @param operator 操作人或任务标识。
     * @param reason 切日原因，必填并写入切日历史。
     * @param runId 关联日终运行号，可为空。
     *
     * @return 返回切日结果。
     */
    @Transactional
    public BusinessDateSwitchResult switchTo(
        LocalDate targetDate,
        String mode,
        String operator,
        String reason,
        Long runId
    ) {
        String normalizedReason = requireText(reason, "BUSINESS_DATE_SWITCH_REASON_REQUIRED", "切日原因不能为空");
        BusinessDateState state = store.lockState();
        if (state == null || state.getBusinessDate() == null) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_STATE_MISSING",
                "票交所业务日期状态不存在，无法切日"
            );
        }
        LocalDate fromDate = state.getBusinessDate();
        String originalStatus = BusinessDateService.normalizeStatus(
            state.getSystemStatus()
        );
        LocalDate toDate = targetDate == null
            ? businessDateService.nextBusinessDate(fromDate)
            : targetDate;
        if (toDate.isBefore(fromDate)) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_TARGET_NOT_FORWARD",
                "切日目标日期不能早于当前业务日期 " + fromDate
            );
        }
        if (toDate.equals(fromDate)) {
            return alreadySwitched(
                fromDate,
                originalStatus,
                mode,
                operator,
                normalizedReason
            );
        }
        if (!businessDateService.isBusinessDay(toDate)) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_TARGET_NOT_BUSINESS_DAY",
                "切日目标日期必须是周一至周五：" + toDate
            );
        }
        long distance = ChronoUnit.DAYS.between(fromDate, toDate);
        int maxDays = Math.max(1, properties.getMaxSwitchDays());
        if (distance > maxDays) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_TARGET_TOO_FAR",
                "单次切日最多推进 " + maxDays + " 天，当前目标相差 " + distance + " 天"
            );
        }
        List<String> missing = missingClosingJobCodes(fromDate);
        if (!missing.isEmpty()) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_CLOSING_NOT_COMPLETED",
                "切日前必须先完成当前业务日的日终任务，未成功："
                    + closingLabels(missing)
            );
        }

        LocalDateTime switchedAt = LocalDateTime.now(clock);
        String normalizedOperator = truncate(defaultOperator(operator), 64);
        String storedReason = truncate(normalizedReason, 500);
        long versionNo = state.getVersionNo() == null ? 0L : state.getVersionNo();
        int statusNotificationCount = 0;
        BusinessDateNoticeService.BusinessDateNoticeResult notice =
            new BusinessDateNoticeService.BusinessDateNoticeResult();

        // 票交所日切是“进入日终”再“切到新营业日”两个状态变更；当前状态不是 SS01 时先补发进入日终通知。
        if (!"SS01".equals(originalStatus)) {
            BusinessDateNoticeService.BusinessDateNoticeResult enteringDayEnd =
                noticeService.publish(fromDate, fromDate, originalStatus, "SS01");
            statusNotificationCount += enteringDayEnd.getCount();
            int statusUpdated = store.updateStatus(
                "SS01",
                versionNo,
                switchedAt,
                normalizedOperator,
                truncate(normalizedReason + "：进入日终阶段", 500)
            );
            if (statusUpdated != 1) {
                throw new BusinessValidationException(
                    "BUSINESS_DATE_SWITCH_CONFLICT",
                    "业务日期状态已被其他操作修改，请刷新后重试"
                );
            }
            versionNo++;
            notice.merge(enteringDayEnd);
        }

        BusinessDateNoticeService.BusinessDateNoticeResult dateNotice =
            noticeService.publish(fromDate, toDate, "SS01", "SS00");
        notice.merge(dateNotice);
        int updated = store.updateState(
            fromDate,
            toDate,
            "SS00",
            versionNo,
            switchedAt,
            normalizedOperator,
            storedReason
        );
        if (updated != 1) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_SWITCH_CONFLICT",
                "业务日期已被其他操作推进，请刷新后重试"
            );
        }
        BusinessDateSwitchRecord record = new BusinessDateSwitchRecord();
        record.setId(store.nextSwitchId());
        record.setFromDate(fromDate);
        record.setToDate(toDate);
        record.setFromStatus(originalStatus);
        record.setToStatus("SS00");
        record.setSwitchMode(normalizeMode(mode));
        record.setOperatorId(normalizedOperator);
        record.setSwitchReason(storedReason);
        record.setDayEndRunIds(runId == null ? null : String.valueOf(runId));
        record.setNotificationCount(notice.getCount());
        record.setNotificationStatus(notice.getStatus());
        record.setSwitchedAt(switchedAt);
        record.setCreatedAt(switchedAt);
        store.insertSwitch(record);

        if (subjectMessageService != null) {
            subjectMessageService.activateDueBranchRelations(toDate);
        }

        publishCacheAfterCommit(toDate, "SS00");

        BusinessDateSwitchResult result = new BusinessDateSwitchResult();
        result.setSwitchId(record.getId());
        result.setFromDate(fromDate);
        result.setToDate(toDate);
        result.setFromStatus(originalStatus);
        result.setToStatus("SS00");
        result.setSwitchMode(record.getSwitchMode());
        result.setOperatorId(record.getOperatorId());
        result.setReason(normalizedReason);
        result.setNotificationCount(notice.getCount());
        result.setSkippedChannelCount(notice.getSkippedCount());
        result.setNotificationStatus(notice.getStatus());
        result.setStatusNotificationCount(statusNotificationCount);
        result.setMessageIds(notice.getMessageIds());
        result.setAlreadySwitched(false);
        return result;
    }

    /**
     * 查询当前业务日期尚未成功的收口任务。
     *
     * <p>实现要点：只检查 `DayEndJobCode.closing()`；切日任务自身不参与前置条件。
     *
     * @param businessDate 待检查的日终业务日期。
     *
     * @return 返回未成功任务编码列表；全部成功时返回空列表。
     */
    public List<String> missingClosingJobCodes(LocalDate businessDate) {
        Set<String> succeeded = new HashSet<String>(
            store.findSucceededJobCodes(businessDate)
        );
        List<String> missing = new ArrayList<String>();
        for (DayEndJobCode job : DayEndJobCode.closing()) {
            if (!succeeded.contains(job.name())) {
                missing.add(job.name());
            }
        }
        return missing;
    }

    /**
     * 把任务编码转换为可读标签。
     *
     * <p>实现要点：按日终任务编码解析中文标签，用于错误信息展示。
     *
     * @param jobCodes 待转换的任务编码列表。
     *
     * @return 返回顿号分隔的中文标签。
     */
    private String closingLabels(List<String> jobCodes) {
        List<String> labels = new ArrayList<String>();
        for (String code : jobCodes) {
            labels.add(DayEndJobCode.parse(code).getLabel());
        }
        return String.join("、", labels);
    }

    /**
     * 判断当前业务日期的收口任务是否全部成功。
     *
     * <p>实现要点：复用未成功任务查询，空列表表示全部成功。
     *
     * @param businessDate 待检查的日终业务日期。
     *
     * @return 全部成功返回 true。
     */
    public boolean closingCompleted(LocalDate businessDate) {
        return missingClosingJobCodes(businessDate).isEmpty();
    }

    /**
     * 构造幂等返回：目标日期已经是当前业务日期。
     *
     * <p>实现要点：不写数据库、不生成报文，返回前后日期相同的成功结果。
     *
     * @param businessDate 当前业务日期。
     * @param systemStatus 当前系统状态。
     * @param mode 切日模式。
     * @param operator 操作人或任务标识。
     * @param reason 切日原因。
     *
     * @return 返回幂等切日结果。
     */
    private BusinessDateSwitchResult alreadySwitched(
        LocalDate businessDate,
        String systemStatus,
        String mode,
        String operator,
        String reason
    ) {
        BusinessDateSwitchResult result = new BusinessDateSwitchResult();
        result.setFromDate(businessDate);
        result.setToDate(businessDate);
        result.setFromStatus(systemStatus);
        result.setToStatus(systemStatus);
        result.setSwitchMode(normalizeMode(mode));
        result.setOperatorId(truncate(defaultOperator(operator), 64));
        result.setReason(reason);
        result.setNotificationCount(0);
        result.setSkippedChannelCount(0);
        result.setNotificationStatus("SKIPPED");
        result.setAlreadySwitched(true);
        return result;
    }

    /**
     * 切日事务提交后刷新进程内业务日期缓存。
     *
     * <p>实现要点：有事务同步时注册 afterCommit 回调，避免回滚后缓存提前变化；否则立即刷新。
     *
     * @param toDate 新业务日期。
     * @param toStatus 新系统状态。
     */
    private void publishCacheAfterCommit(
        final LocalDate toDate,
        final String toStatus
    ) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    /**
                     * 事务提交成功后刷新业务日期和状态缓存。
                     *
                     * <p>实现要点：只在提交成功后调用，回滚时不改变缓存。
                     */
                    @Override
                    public void afterCommit() {
                        businessDateService.acceptNewState(toDate, toStatus);
                    }
                }
            );
            return;
        }
        businessDateService.acceptNewState(toDate, toStatus);
    }

    /**
     * 校验必填文本。
     *
     * <p>实现要点：空值或纯空白时抛出调用方指定的业务错误，否则返回去空白文本。
     *
     * @param value 待校验文本。
     * @param code 校验失败错误码。
     * @param message 校验失败中文说明。
     *
     * @return 返回去空白后的文本。
     */
    private String requireText(String value, String code, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new BusinessValidationException(code, message);
        }
        return value.trim();
    }

    /**
     * 返回默认操作人。
     *
     * <p>实现要点：空值或空白时使用 `SYSTEM`，否则去空白。
     *
     * @param operator 操作人或任务标识。
     *
     * @return 返回可写入历史的操作人。
     */
    private String defaultOperator(String operator) {
        return operator == null || operator.trim().isEmpty()
            ? DEFAULT_OPERATOR
            : operator.trim();
    }

    /**
     * 规范化切日模式。
     *
     * <p>实现要点：只保留 `AUTO` 和 `DAY_END`，其余值统一回退为 `MANUAL`。
     *
     * @param mode 原始切日模式。
     *
     * @return 返回规范化后的切日模式。
     */
    private String normalizeMode(String mode) {
        String value = mode == null ? "" : mode.trim().toUpperCase();
        if ("AUTO".equals(value) || "DAY_END".equals(value)) {
            return value;
        }
        return "MANUAL";
    }

    /**
     * 截断历史字段长度。
     *
     * <p>实现要点：空值原样返回，超长时按数据库列长度截断。
     *
     * @param value 待截断文本。
     * @param maxLength 最大字符数。
     *
     * @return 返回截断后的文本。
     */
    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
