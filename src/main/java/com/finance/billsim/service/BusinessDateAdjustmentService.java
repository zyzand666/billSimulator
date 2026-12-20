package com.finance.billsim.service;

import com.finance.billsim.domain.BusinessDateState;
import com.finance.billsim.domain.BusinessDateSwitchRecord;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 票交所业务日期和系统状态的手工调整服务。
 *
 * <p><b>职责契约：</b>业务边界：本类允许管理员把系统日期和 `SS00/SS01` 状态调整到任意目标，
 * 包括向前、向后或只改状态；每次实际变化都发送 `CCM.004.002` 系统状态变更通知，
 * 并写入切日/调整历史。它不执行日终收口任务，也不替代严格的 `BUSINESS_DATE_SWITCH` 切日流程。
 * <p><b>结构说明：</b>状态行加锁后校验目标，先发通知再条件更新状态和历史；日期不变时只更新时间状态字段，
 * 不覆盖 `previous_business_date`。
 * <p><b>关键不变量：</b>日期和状态都未变化时不发报文、不写历史；任一步失败时状态、历史、通知一起回滚。
 */
@Service
public class BusinessDateAdjustmentService {
    private static final String MANUAL_ADJUST = "MANUAL_ADJUST";
    private static final String DEFAULT_OPERATOR = "ADMIN";

    private final BusinessDateStore store;
    private final BusinessDateService businessDateService;
    private final BusinessDateNoticeService noticeService;
    private final DayEndExecutionCoordinator executionCoordinator;
    private final BusinessSubjectMessageService subjectMessageService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * 构造手工调整服务（测试兼容重载，不注入业务主体服务时跳过到期承接关系自动生效）。
     */
    public BusinessDateAdjustmentService(
        BusinessDateStore store,
        BusinessDateService businessDateService,
        BusinessDateNoticeService noticeService,
        DayEndExecutionCoordinator executionCoordinator,
        PlatformTransactionManager transactionManager,
        Clock clock
    ) {
        this(
            store,
            businessDateService,
            noticeService,
            executionCoordinator,
            null,
            transactionManager,
            clock
        );
    }

    /**
     * 构造手工调整服务。
     *
     * @param store 业务日期持久化服务。
     * @param businessDateService 业务日期缓存服务。
     * @param noticeService 系统状态通知下发器。
     * @param executionCoordinator 日终与营业日互斥协调器。
     * @param subjectMessageService 业务主体主数据服务，手工推进业务日期时触发到期承接关系自动生效。
     * @param transactionManager Spring 事务管理器。
     * @param clock 实际时间时钟。
     */
    @Autowired
    public BusinessDateAdjustmentService(
        BusinessDateStore store,
        BusinessDateService businessDateService,
        BusinessDateNoticeService noticeService,
        DayEndExecutionCoordinator executionCoordinator,
        BusinessSubjectMessageService subjectMessageService,
        PlatformTransactionManager transactionManager,
        Clock clock
    ) {
        this.store = store;
        this.businessDateService = businessDateService;
        this.noticeService = noticeService;
        this.executionCoordinator = executionCoordinator;
        this.subjectMessageService = subjectMessageService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * 手工调整业务日期和系统状态，允许向前、向后或只改状态。
     *
     * <p>实现要点：在非阻塞互斥协调器下开启事务，避免在日终批处理执行期间被其他管理员中途切回 `SS00` 或改写营业日。
     *
     * <p>失败语义：目标日期为空、状态非法、原因、日终占用或冲突时抛出 BusinessValidationException，
     * 不改变当前业务日期和状态。
     *
     * @param targetDate 目标业务日期；为空时保持当前日期。
     * @param targetStatus 目标系统状态：`SS00` 营业阶段或 `SS01` 日终阶段。
     * @param operator 操作人。
     * @param reason 调整原因。
     *
     * @return 返回调整前后的日期、状态、通知数量和调整历史号。
     */
    public BusinessDateSwitchResult adjust(
        LocalDate targetDate,
        String targetStatus,
        String operator,
        String reason
    ) {
        return executionCoordinator.runExclusive(
            "手工调整营业日",
            () -> transactionTemplate.execute(
                status -> doAdjust(targetDate, targetStatus, operator, reason)
            )
        );
    }

    /**
     * 在数据库事务内完成营业日与系统状态更新。
     *
     * @param targetDate 目标营业日。
     * @param targetStatus 目标系统状态。
     * @param operator 操作人。
     * @param reason 调整原因。
     *
     * @return 调整结果。
     */
    private BusinessDateSwitchResult doAdjust(
        LocalDate targetDate,
        String targetStatus,
        String operator,
        String reason
    ) {
        String normalizedReason = requireText(
            reason,
            "BUSINESS_DATE_ADJUST_REASON_REQUIRED",
            "手工调整原因不能为空"
        );
        String normalizedStatus = requireStatus(targetStatus);
        BusinessDateState state = store.lockState();
        if (state == null || state.getBusinessDate() == null) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_STATE_MISSING",
                "票交所业务日期状态不存在，无法手工调整"
            );
        }
        LocalDate fromDate = state.getBusinessDate();
        String fromStatus = BusinessDateService.normalizeStatus(
            state.getSystemStatus()
        );
        LocalDate toDate = targetDate == null ? fromDate : targetDate;
        if (fromDate.equals(toDate) && fromStatus.equals(normalizedStatus)) {
            return unchanged(fromDate, fromStatus, operator, normalizedReason);
        }

        LocalDateTime changedAt = LocalDateTime.now(clock);
        String normalizedOperator = truncate(defaultOperator(operator), 64);
        String storedReason = truncate(normalizedReason, 500);
        BusinessDateNoticeService.BusinessDateNoticeResult notice =
            noticeService.publish(fromDate, toDate, fromStatus, normalizedStatus);
        long versionNo = state.getVersionNo() == null ? 0L : state.getVersionNo();
        int updated;
        if (fromDate.equals(toDate)) {
            updated = store.updateStatus(
                normalizedStatus,
                versionNo,
                changedAt,
                normalizedOperator,
                storedReason
            );
        } else {
            updated = store.updateState(
                fromDate,
                toDate,
                normalizedStatus,
                versionNo,
                changedAt,
                normalizedOperator,
                storedReason
            );
        }
        if (updated != 1) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_ADJUST_CONFLICT",
                "业务日期状态已被其他操作修改，请刷新后重试"
            );
        }

        BusinessDateSwitchRecord record = new BusinessDateSwitchRecord();
        record.setId(store.nextSwitchId());
        record.setFromDate(fromDate);
        record.setToDate(toDate);
        record.setFromStatus(fromStatus);
        record.setToStatus(normalizedStatus);
        record.setSwitchMode(MANUAL_ADJUST);
        record.setOperatorId(normalizedOperator);
        record.setSwitchReason(storedReason);
        record.setDayEndRunIds(null);
        record.setNotificationCount(notice.getCount());
        record.setNotificationStatus(notice.getStatus());
        record.setSwitchedAt(changedAt);
        record.setCreatedAt(changedAt);
        store.insertSwitch(record);

        if (subjectMessageService != null && toDate.isAfter(fromDate)) {
            subjectMessageService.activateDueBranchRelations(toDate);
        }

        publishCacheAfterCommit(toDate, normalizedStatus);

        BusinessDateSwitchResult result = new BusinessDateSwitchResult();
        result.setSwitchId(record.getId());
        result.setFromDate(fromDate);
        result.setToDate(toDate);
        result.setFromStatus(fromStatus);
        result.setToStatus(normalizedStatus);
        result.setSwitchMode(MANUAL_ADJUST);
        result.setOperatorId(normalizedOperator);
        result.setReason(normalizedReason);
        result.setNotificationCount(notice.getCount());
        result.setSkippedChannelCount(notice.getSkippedCount());
        result.setNotificationStatus(notice.getStatus());
        result.setStatusNotificationCount(notice.getCount());
        result.setMessageIds(notice.getMessageIds());
        result.setAlreadySwitched(false);
        return result;
    }

    /**
     * 构造无变化返回。
     */
    private BusinessDateSwitchResult unchanged(
        LocalDate businessDate,
        String systemStatus,
        String operator,
        String reason
    ) {
        BusinessDateSwitchResult result = new BusinessDateSwitchResult();
        result.setFromDate(businessDate);
        result.setToDate(businessDate);
        result.setFromStatus(systemStatus);
        result.setToStatus(systemStatus);
        result.setSwitchMode(MANUAL_ADJUST);
        result.setOperatorId(truncate(defaultOperator(operator), 64));
        result.setReason(reason);
        result.setNotificationCount(0);
        result.setSkippedChannelCount(0);
        result.setNotificationStatus("SKIPPED");
        result.setStatusNotificationCount(0);
        result.setAlreadySwitched(true);
        return result;
    }

    /**
     * 事务提交后刷新日期和状态缓存。
     */
    private void publishCacheAfterCommit(
        final LocalDate toDate,
        final String toStatus
    ) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    /**
                     * 提交成功后刷新缓存。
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
     * 校验必填原因。
     */
    private String requireText(String value, String code, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new BusinessValidationException(code, message);
        }
        return value.trim();
    }

    /**
     * 校验并规范化系统状态。
     */
    private String requireStatus(String status) {
        String value = status == null ? "" : status.trim().toUpperCase();
        if (!"SS00".equals(value) && !"SS01".equals(value)) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_STATUS_INVALID",
                "系统状态必须为 SS00 营业阶段或 SS01 日终阶段"
            );
        }
        return value;
    }

    private String defaultOperator(String operator) {
        return operator == null || operator.trim().isEmpty()
            ? DEFAULT_OPERATOR
            : operator.trim();
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
