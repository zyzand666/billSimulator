package com.finance.billsim.service;

import com.finance.billsim.domain.DayEndRunRecord;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 切日管理编排：必要时先补跑日终收口任务，再调用切日状态机。
 *
 * <p><b>职责契约：</b>应用边界：本类组合日终批处理和切日状态机，供管理端和自动调度器复用；
 * 不直接写数据库、不组装报文。
 * <p><b>结构说明：</b>`switchBusinessDate` 先找出缺失的收口任务并补跑，再执行切日；
 * 返回切日结果和本次补跑的日终运行。
 * <p><b>关键不变量：</b>补跑的收口任务失败时不得继续切日；切日状态机仍是唯一推进业务日期的入口。
 */
@Service
public class BusinessDateAdminService {
    private final BusinessDateService businessDateService;
    private final BusinessDateSwitchService switchService;
    private final DayEndBatchService dayEndBatchService;
    private final DayEndExecutionCoordinator executionCoordinator;

    /**
     * 构造切日管理编排服务。
     *
     * <p>实现要点：保存业务日期、切日状态机、日终批处理与互斥协调器，构造器不执行数据库操作。
     *
     * @param businessDateService 业务日期服务。
     * @param switchService 切日状态机。
     * @param dayEndBatchService 日终批处理服务。
     * @param executionCoordinator 日终与营业日互斥协调器。
     */
    public BusinessDateAdminService(
        BusinessDateService businessDateService,
        BusinessDateSwitchService switchService,
        DayEndBatchService dayEndBatchService,
        DayEndExecutionCoordinator executionCoordinator
    ) {
        this.businessDateService = businessDateService;
        this.switchService = switchService;
        this.dayEndBatchService = dayEndBatchService;
        this.executionCoordinator = executionCoordinator;
    }

    /**
     * 执行切日，必要时先补跑缺失的日终收口任务。
     *
     * <p>实现要点：在互斥协调器内完成缺失收口任务检查、补跑和切日，防止并发触发重复补跑。
     *
     * @param targetDate 目标业务日期；为空时取下一个营业日。
     * @param reason 切日原因，必填并写入切日历史。
     * @param runClosingJobs 是否补跑缺失的日终收口任务。
     * @param mode 切日模式：`MANUAL` 或 `AUTO`。
     * @param operator 操作人或任务标识。
     *
     * @return 返回切日结果、补跑运行和最新业务日期状态。
     */
    public Map<String, Object> switchBusinessDate(
        LocalDate targetDate,
        String reason,
        boolean runClosingJobs,
        String mode,
        String operator
    ) {
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_SWITCH_REASON_REQUIRED",
                "切日原因不能为空"
            );
        }
        return executionCoordinator.runExclusive(
            "营业日切换",
            () -> doSwitchBusinessDate(targetDate, reason, runClosingJobs, mode, operator)
        );
    }

    /**
     * 在互斥协调锁内执行缺失收口补跑与切日状态机推进。
     *
     * @param targetDate 目标业务日期。
     * @param reason 切日原因。
     * @param runClosingJobs 是否补跑缺失任务。
     * @param mode 切日模式。
     * @param operator 操作人。
     *
     * @return 切日响应摘要。
     */
    private Map<String, Object> doSwitchBusinessDate(
        LocalDate targetDate,
        String reason,
        boolean runClosingJobs,
        String mode,
        String operator
    ) {
        LocalDate current = businessDateService.currentDate();
        List<DayEndRunRecord> closingRuns = new ArrayList<DayEndRunRecord>();
        if (runClosingJobs) {
            List<String> missing = switchService.missingClosingJobCodes(current);
            if (!missing.isEmpty()) {
                closingRuns = dayEndBatchService.trigger(current, missing, reason.trim());
            }
        }
        BusinessDateSwitchResult result = switchService.switchTo(
            targetDate,
            mode,
            operator,
            reason.trim(),
            null
        );
        Map<String, Object> response = new LinkedHashMap<String, Object>();
        response.put("fromDate", result.getFromDate());
        response.put("toDate", result.getToDate());
        response.put("fromStatus", result.getFromStatus());
        response.put("toStatus", result.getToStatus());
        response.put("switchId", result.getSwitchId());
        response.put("switchMode", result.getSwitchMode());
        response.put("alreadySwitched", result.isAlreadySwitched());
        response.put("notificationCount", result.getNotificationCount());
        response.put("skippedChannelCount", result.getSkippedChannelCount());
        response.put("notificationStatus", result.getNotificationStatus());
        response.put("messageIds", result.getMessageIds());
        response.put("closingRuns", closingRuns);
        response.put("businessDate", businessDateService.status());
        return response;
    }
}
