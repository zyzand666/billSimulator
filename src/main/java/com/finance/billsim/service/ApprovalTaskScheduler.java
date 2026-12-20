package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 扫描并执行到达执行时间的审批待办。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `LOGGER`、`simulationMapper`、`manualApprovalService`、`approvalPolicyService`、`properties`、`clock`；主要入口包括 `ApprovalTaskScheduler`、`executeDueTasks`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Component
public class ApprovalTaskScheduler {
    private static final Logger LOGGER = LoggerFactory.getLogger(ApprovalTaskScheduler.class);

    private final SimulationMapper simulationMapper;
    private final ManualApprovalService manualApprovalService;
    private final ApprovalPolicyService approvalPolicyService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 `ApprovalTaskScheduler` 并保存运行期协作者。注入内容包括：simulation持久化接口，用于读取或写入相关表、人工审批业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“ApprovalTaskScheduler”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param manualApprovalService 人工审批业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“ApprovalTaskScheduler”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public ApprovalTaskScheduler(
        SimulationMapper simulationMapper,
        ManualApprovalService manualApprovalService,
        ApprovalPolicyService approvalPolicyService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.simulationMapper = simulationMapper;
        this.manualApprovalService = manualApprovalService;
        this.approvalPolicyService = approvalPolicyService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 扫描已到执行时间的审批待办，按场景策略自动完成或保持待人工处理。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     */
    @Scheduled(fixedDelayString = "${simulator.approval-scheduler-interval-ms:1000}")
    public void executeDueTasks() {
        if (!properties.isApprovalSchedulerEnabled()) {
            return;
        }
        List<ApprovalTaskRecord> due =
            simulationMapper.findDueApprovalTasks(LocalDateTime.now(clock));
        for (ApprovalTaskRecord task : due) {
            // 原子抢占 SCHEDULED -> EXECUTING，避免与人工审批或并发调度重复触发同一待办。
            if (!approvalPolicyService.tryClaimScheduledTask(task.getId())) {
                continue;
            }
            try {
                boolean accepted = "AUTO_ACCEPT".equals(task.getAction())
                    || "CLEARING_FAIL".equals(task.getAction())
                    || "CLEARING_QUEUE".equals(task.getAction());
                manualApprovalService.decideScheduled(
                    task.getId(),
                    accepted,
                    accepted ? "延迟自动同意" : "延迟自动拒绝"
                );
            } catch (RuntimeException exception) {
                LOGGER.warn("Approval task {} failed", task.getId(), exception);
                approvalPolicyService.markTaskFailed(task.getId(), exception.getMessage());
            }
        }
    }
}
