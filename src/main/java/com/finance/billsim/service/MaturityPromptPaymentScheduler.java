package com.finance.billsim.service;

import java.time.LocalDate;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 到期日 10:00 自动触发提示付款批处理。
 *
 * <p>通过 {@code simulator.maturity-prompt.cron} 调整触发时间；开关由页面运行时控制，
 * 关闭时 cron 触发后直接返回。批处理本身按到期日扫描所有未结清票据，重复触发时由
 * 业务案例幂等键保护。
 */
@Component
public class MaturityPromptPaymentScheduler {
    private static final Logger LOGGER = LoggerFactory.getLogger(
        MaturityPromptPaymentScheduler.class
    );

    private final MaturityPromptPaymentService service;
    private final SchedulerRuntimePolicy policy;
    private final BusinessDateProvider businessDateProvider;

    public MaturityPromptPaymentScheduler(
        MaturityPromptPaymentService service,
        SchedulerRuntimePolicy policy,
        BusinessDateProvider businessDateProvider
    ) {
        this.service = service;
        this.policy = policy;
        this.businessDateProvider = businessDateProvider;
    }

    @Scheduled(
        cron = "${simulator.maturity-prompt.cron:0 0 10 * * *}",
        zone = "${simulator.maturity-prompt.zone:Asia/Shanghai}"
    )
    public void run() {
        if (!policy.isMaturityPromptEnabled()) {
            return;
        }
        LocalDate businessDate = businessDateProvider.currentDate();
        Map<String, Object> result = service.processDueBills(businessDate);
        LOGGER.info("Maturity prompt payment batch finished: {}", result);
    }
}
