package com.finance.billsim.persistence;

import com.finance.billsim.service.InitiationSummaryCache;
import java.util.Properties;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.plugin.Signature;
import org.springframework.stereotype.Component;

/**
 * MyBatis 写操作拦截器：在任意票据/质押/追索/案例/主体主数据写入时自动失效业务发起缓存。
 *
 * <p><b>职责契约：</b>仅监听 {@link Executor#update} 的 MappedStatement 命名空间前缀，不改动 SQL
 * 或执行结果，开销在纳秒级；同时覆盖入站受理、人工审批、日终批处理、场景造数及集成测试等全部写入口。
 */
@Component
@Intercepts({
    @Signature(
        type = Executor.class,
        method = "update",
        args = { MappedStatement.class, Object.class }
    )
})
public class InitiationCacheInvalidationInterceptor implements Interceptor {
    private static final String MAPPER_PREFIX = "com.finance.billsim.persistence.mapper.";
    private final InitiationSummaryCache cache;

    public InitiationCacheInvalidationInterceptor(InitiationSummaryCache cache) {
        this.cache = cache;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        Object result = invocation.proceed();
        Object[] args = invocation.getArgs();
        if (args != null && args.length > 0 && args[0] instanceof MappedStatement) {
            String statementId = ((MappedStatement) args[0]).getId();
            if (statementId != null && statementId.startsWith(MAPPER_PREFIX)) {
                String tail = statementId.substring(MAPPER_PREFIX.length());
                if (tail.startsWith("BusinessSubjectMapper.")) {
                    cache.onAccountsWrite();
                } else if (isPortfolioWrite(tail)) {
                    cache.onPortfolioWrite();
                }
            }
        }
        return result;
    }

    private boolean isPortfolioWrite(String mapperAndMethod) {
        return mapperAndMethod.startsWith("BusinessMapper.")
            || mapperAndMethod.startsWith("ApprovalMapper.")
            || mapperAndMethod.startsWith("RecourseMapper.")
            || mapperAndMethod.startsWith("DiscountMapper.")
            || mapperAndMethod.startsWith("DiscountLedgerMapper.")
            || mapperAndMethod.startsWith("PaymentMapper.")
            || mapperAndMethod.startsWith("BillFreezeMapper.")
            || mapperAndMethod.startsWith("CancellationMapper.")
            || mapperAndMethod.startsWith("TradeMapper.")
            || mapperAndMethod.startsWith("TradeFamilyMapper.")
            || mapperAndMethod.startsWith("RediscountMapper.")
            || mapperAndMethod.startsWith("DayEndMapper.")
            || mapperAndMethod.startsWith("ScenarioFactoryMapper.");
    }

    @Override
    public Object plugin(Object target) {
        return target instanceof Executor ? Plugin.wrap(target, this) : target;
    }

    @Override
    public void setProperties(Properties properties) {
        // 无额外配置属性
    }
}
