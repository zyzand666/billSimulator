package com.finance.billsim.service;

import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 在营业日按配置时间触发当天全部日终任务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `LOGGER`、`policy`、`batchService`、`businessDateService`、`clock`；主要入口包括 `DayEndScheduler`、`runDaily`。
 * <p><b>关键不变量：</b>自动日终只在自然日为营业日（周一至周五）时触发；周六、周日或开关关闭时直接返回，
 * 不创建日终运行、不进入日终阶段、不下发状态通知，避免在周末把下一营业日提前收口。
 */
@Component
public class DayEndScheduler {
    private static final Logger LOGGER = LoggerFactory.getLogger(DayEndScheduler.class);

    private final SchedulerRuntimePolicy policy;
    private final DayEndBatchService batchService;
    private final BusinessDateService businessDateService;
    private final Clock clock;

    /**
     * 构造 `DayEndScheduler` 并保存运行期协作者。注入内容包括：调度开关策略，用于
     * 在每次 cron 触发时读取当前开关；batch业务组件，用于完成对应的校验、编排或持久化；
     * 业务日期服务，用于按自然日判断营业日；统一业务时钟，用于取触发当天的自然日。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param policy 自动任务运行时开关。
     * @param batchService batch业务组件。
     * @param businessDateService 票交所业务日期服务，提供营业日判断。
     * @param clock 统一业务时钟，时区固定为 `Asia/Shanghai`。
     */
    public DayEndScheduler(
        SchedulerRuntimePolicy policy,
        DayEndBatchService batchService,
        BusinessDateService businessDateService,
        Clock clock
    ) {
        this.policy = policy;
        this.batchService = batchService;
        this.businessDateService = businessDateService;
        this.clock = clock;
    }

    /**
     * 按 Cron 触发当天自动日终。
     *
     * <p>实现要点：开关关闭或触发当天不是营业日时立即返回；批次内部继续隔离任务和明细异常。
     * 周末跳过后，周五切日进入的下一营业日不会被周六、周日的自动任务提前收口。
     */
    @Scheduled(
        cron = "${simulator.day-end.cron:0 58 23 * * *}",
        zone = "${simulator.day-end.zone:Asia/Shanghai}"
    )
    /**
     * 按业务不变量处理`runDaily`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：只读取开关和自然日，营业日判断不访问数据库；周六、周日直接返回。
     */
    public void runDaily() {
        if (!policy.isDayEndEnabled()) {
            return;
        }
        LocalDate actualDate = LocalDate.now(clock);
        if (!businessDateService.isBusinessDay(actualDate)) {
            LOGGER.info("Skip automatic day-end: {} is not a business day", actualDate);
            return;
        }
        try {
            batchService.runAutomatic();
        } catch (Exception exception) {
            LOGGER.error("Automatic day-end trigger failed", exception);
        }
    }
}
