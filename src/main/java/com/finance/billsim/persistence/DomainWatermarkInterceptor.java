package com.finance.billsim.persistence;

import com.finance.billsim.service.DomainWatermarkService;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.plugin.Signature;
import org.springframework.stereotype.Component;

/**
 * MyBatis 写操作域水位线自动递增拦截器。
 *
 * <p><b>职责契约：</b>在不侵入上层业务服务的前提下，拦截所有 MyBatis {@code Executor.update}，
 * 按 Mapper 命名空间自动递增对应业务域的内存版本号，为前端高频轮询提供零 DB 负载变更探针。
 */
@Component
@Intercepts({
    @Signature(
        type = Executor.class,
        method = "update",
        args = { MappedStatement.class, Object.class }
    )
})
public class DomainWatermarkInterceptor implements Interceptor {
    private final DomainWatermarkService watermarkService;

    public DomainWatermarkInterceptor(DomainWatermarkService watermarkService) {
        this.watermarkService = watermarkService;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        Object result = invocation.proceed();
        MappedStatement ms = (MappedStatement) invocation.getArgs()[0];
        String id = ms == null ? "" : ms.getId();
        String tail = extractTail(id);
        if (tail.startsWith("OutboxMapper.") || tail.startsWith("DownlinkMapper.") || tail.startsWith("DownlinkRoutingMapper.")) {
            watermarkService.bump(DomainWatermarkService.DOMAIN_DOWNLINKS);
        } else if (tail.startsWith("SimulationMapper.")) {
            if (tail.contains("ProtocolFailure") || tail.contains("ProtocolReprocess")) {
                watermarkService.bump(DomainWatermarkService.DOMAIN_EXCEPTIONS);
            } else {
                watermarkService.bump(DomainWatermarkService.DOMAIN_RESPONSE_POLICIES);
            }
        } else if (tail.startsWith("CancellationMapper.")) {
            watermarkService.bump(DomainWatermarkService.DOMAIN_CANCELLATIONS);
        } else if (tail.startsWith("TradeInfoMapper.")) {
            watermarkService.bump(DomainWatermarkService.DOMAIN_TRADE_INFO);
        } else if (tail.startsWith("BusinessSubjectMapper.")
            || tail.startsWith("ChannelSessionMapper.")
            || tail.startsWith("ChannelOperatingStatusMapper.")) {
            watermarkService.bump(DomainWatermarkService.DOMAIN_SUBJECTS);
        } else if (tail.startsWith("PaymentMapper.")) {
            watermarkService.bump(
                DomainWatermarkService.DOMAIN_RESPONSE_POLICIES,
                DomainWatermarkService.DOMAIN_TRADES,
                DomainWatermarkService.DOMAIN_REDISCOUNT
            );
        } else if (tail.startsWith("TradeMapper.")) {
            watermarkService.bump(DomainWatermarkService.DOMAIN_TRADES);
        } else if (tail.startsWith("TradeFamilyMapper.")) {
            watermarkService.bump(
                DomainWatermarkService.DOMAIN_TRADES,
                DomainWatermarkService.DOMAIN_REDISCOUNT
            );
        } else if (tail.startsWith("RediscountMapper.")) {
            watermarkService.bump(DomainWatermarkService.DOMAIN_REDISCOUNT);
        } else if (tail.startsWith("BusinessMapper.")) {
            watermarkService.bump(
                DomainWatermarkService.DOMAIN_TRADES,
                DomainWatermarkService.DOMAIN_REDISCOUNT
            );
        } else if (tail.startsWith("DayEndMapper.")) {
            watermarkService.bump(DomainWatermarkService.DOMAIN_DAY_END);
        } else if (tail.startsWith("FileMapper.")) {
            watermarkService.bump(DomainWatermarkService.DOMAIN_RECONCILIATION);
        }
        return result;
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    private static String extractTail(String statementId) {
        if (statementId == null || statementId.isEmpty()) {
            return "";
        }
        int lastDot = statementId.lastIndexOf('.');
        if (lastDot <= 0) {
            return statementId;
        }
        int prevDot = statementId.lastIndexOf('.', lastDot - 1);
        return prevDot < 0 ? statementId : statementId.substring(prevDot + 1);
    }
}
