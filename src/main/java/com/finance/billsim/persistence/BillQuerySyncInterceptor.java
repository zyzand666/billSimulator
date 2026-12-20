package com.finance.billsim.persistence;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.service.BillQuerySyncService;
import com.finance.billsim.service.BillSubjectDisplayCache;
import com.finance.billsim.service.ExecutorJdbcContext;
import java.util.List;
import java.util.Map;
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
 * MyBatis 票据宽表物化同步与主体名称缓存失效拦截器。
 *
 * <p><b>职责契约：</b>拦截全部涉及 {@code sim_bill}、{@code sim_endorsement} 及主体主数据的
 * {@link Executor#update} 语句，在同一 Spring 事务内自动维护反转票据包号、回头票物化字段、
 * {@code sim_bill_stats} 16 槽分桶汇总计数、水位线与主体名称缓存，不侵入任何上层业务服务代码。
 */
@Component
@Intercepts({
    @Signature(
        type = Executor.class,
        method = "update",
        args = { MappedStatement.class, Object.class }
    )
})
public class BillQuerySyncInterceptor implements Interceptor {
    private static final String MAPPER_PREFIX = "com.finance.billsim.persistence.mapper.";

    private final BillQuerySyncService syncService;
    private final BillSubjectDisplayCache displayCache;

    public BillQuerySyncInterceptor(
        BillQuerySyncService syncService,
        BillSubjectDisplayCache displayCache
    ) {
        this.syncService = syncService;
        this.displayCache = displayCache;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        Object[] args = invocation.getArgs();
        if (args == null || args.length < 2 || !(args[0] instanceof MappedStatement)) {
            return invocation.proceed();
        }
        String statementId = ((MappedStatement) args[0]).getId();
        if (statementId == null || !statementId.startsWith(MAPPER_PREFIX)) {
            return invocation.proceed();
        }
        String tail = statementId.substring(MAPPER_PREFIX.length());
        Object param = args[1];

        if (tail.startsWith("BusinessSubjectMapper.")) {
            Object result = invocation.proceed();
            displayCache.invalidate();
            return result;
        }
        if (!isHandledMutation(tail)) {
            return invocation.proceed();
        }

        // 非 Spring 事务场景下复用当前 MyBatis Executor 物理连接，防止高并发下连接池饥饿死锁。
        try (ExecutorJdbcContext.Scope ignored = ExecutorJdbcContext.enterIfNonTransactional(invocation.getTarget())) {
            // 写前预处理与旧快照捕获
            BillQuerySyncService.BillStatRow oldSingle = null;
            Long singleBillId = null;
            List<BillQuerySyncService.BillStatRow> oldPackageRows = null;
            String batchPackageNo = null;

            if ("BusinessMapper.insertBill".equals(tail) && param instanceof BillRecord) {
                syncService.prepareForInsert((BillRecord) param);
            } else if (isSingleBillUpdateOrDelete(tail)) {
                singleBillId = extractBillId(tail, param);
                if (singleBillId != null) {
                    oldSingle = syncService.readSnapshotById(singleBillId);
                }
            } else if (isPackageBillUpdate(tail)) {
                batchPackageNo = extractString(param, "packageNo");
                if (batchPackageNo != null && !batchPackageNo.isEmpty()) {
                    oldPackageRows = syncService.readSnapshotsByPackageNo(batchPackageNo);
                }
            }

            Object result = invocation.proceed();

            // 写后同步（共享同一条物理连接）
            if ("BusinessMapper.insertBill".equals(tail) && param instanceof BillRecord) {
                syncService.afterInsert((BillRecord) param);
            } else if ("BusinessMapper.deleteBillById".equals(tail)) {
                syncService.afterBillDeleted(oldSingle);
            } else if (isSingleBillUpdateOrDelete(tail)) {
                syncService.afterBillUpdatedById(singleBillId, oldSingle);
            } else if (isPackageBillUpdate(tail)) {
                syncService.afterBillsUpdatedByPackageNo(batchPackageNo, oldPackageRows);
            } else if ("BusinessMapper.insertEndorsement".equals(tail) && param instanceof EndorsementRecord) {
                EndorsementRecord end = (EndorsementRecord) param;
                if ("ACCEPTED".equalsIgnoreCase(end.getApplicationStatus()) && end.getPackageNo() != null) {
                    syncService.syncBackEndorsementByPackageNo(end.getPackageNo(), true);
                }
            } else if ("BusinessMapper.updateEndorsementStatus".equals(tail)
                || "BusinessMapper.updateEndorsementBehaviorSeq".equals(tail)) {
                Long endorsementId = extractLong(param, "id");
                if (endorsementId != null) {
                    syncService.syncBackEndorsementByEndorsementId(endorsementId);
                }
            }

            return result;
        }
    }

    private static boolean isHandledMutation(String tail) {
        return "BusinessMapper.insertBill".equals(tail)
            || isSingleBillUpdateOrDelete(tail)
            || isPackageBillUpdate(tail)
            || "BusinessMapper.insertEndorsement".equals(tail)
            || "BusinessMapper.updateEndorsementStatus".equals(tail)
            || "BusinessMapper.updateEndorsementBehaviorSeq".equals(tail);
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    @Override
    public void setProperties(Properties properties) {
        // 无需外部属性
    }

    private static boolean isSingleBillUpdateOrDelete(String tail) {
        return "BusinessMapper.updateBillState".equals(tail)
            || "BusinessMapper.updateBillStatusAndRisk".equals(tail)
            || "BusinessMapper.updateBillRangeAndAmount".equals(tail)
            || "BusinessMapper.updateBillRestriction".equals(tail)
            || "BusinessMapper.markBillSettled".equals(tail)
            || "BusinessMapper.deleteBillById".equals(tail)
            || "PaymentMapper.markBillSettled".equals(tail)
            || "DayEndMapper.markBillMaturedAndOverdue".equals(tail)
            || "ScenarioFactoryMapper.updateBillDatesById".equals(tail);
    }

    private static boolean isPackageBillUpdate(String tail) {
        return "PaymentMapper.prepareMaturedBill".equals(tail)
            || "ScenarioFactoryMapper.updateBillDatesByPackageNo".equals(tail);
    }

    private static Long extractBillId(String tail, Object param) {
        if (param instanceof BillRecord) {
            return ((BillRecord) param).getId();
        }
        if (param instanceof Number) {
            return ((Number) param).longValue();
        }
        Long byBillId = extractLong(param, "billId");
        if (byBillId != null) {
            return byBillId;
        }
        return extractLong(param, "id");
    }

    @SuppressWarnings("unchecked")
    private static Long extractLong(Object param, String key) {
        if (param == null) {
            return null;
        }
        if (param instanceof Number) {
            return ((Number) param).longValue();
        }
        if (param instanceof Map<?, ?>) {
            Map<String, Object> map = (Map<String, Object>) param;
            if (!map.containsKey(key)) {
                return null;
            }
            Object value = map.get(key);
            if (value instanceof Number) {
                return ((Number) value).longValue();
            }
            if (value instanceof String && !((String) value).trim().isEmpty()) {
                try {
                    return Long.valueOf(((String) value).trim());
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static String extractString(Object param, String key) {
        if (param == null) {
            return null;
        }
        if (param instanceof String) {
            return (String) param;
        }
        if (param instanceof Map<?, ?>) {
            Map<String, Object> map = (Map<String, Object>) param;
            if (!map.containsKey(key)) {
                return null;
            }
            Object value = map.get(key);
            return value == null ? null : String.valueOf(value);
        }
        return null;
    }
}
