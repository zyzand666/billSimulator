package com.finance.billsim.persistence;

import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.service.ExecutorJdbcContext;
import com.finance.billsim.service.MessageQuerySyncService;
import com.finance.billsim.service.MessageSubjectDisplayCache;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.springframework.stereotype.Component;

/**
 * MyBatis 报文宽表同步与名称内存补齐拦截器。
 *
 * <p><b>职责契约：</b>
 * <ul>
 *   <li>拦截 {@link Executor#update}：在报文、载荷、Outbox、下行计划及主体主数据写入时自动维护
 *       {@code sim_message} 检索宽表列、{@code sim_message_stats} 分桶计数、水位线版本号与展示字典缓存，
 *       覆盖所有业务服务、批量脚本及直调 Mapper 的集成测试；</li>
 *   <li>拦截 {@link Executor#query}：为所有返回 {@link MessageRecord} 的查询在进程内存 O(1) 补齐
 *       收发方渠道号、全称与简称，彻底消灭 SQL 中 10 个主数据关联子查询。</li>
 * </ul>
 */
@Component
@Intercepts({
    @Signature(
        type = Executor.class,
        method = "update",
        args = { MappedStatement.class, Object.class }
    ),
    @Signature(
        type = Executor.class,
        method = "query",
        args = { MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class }
    ),
    @Signature(
        type = Executor.class,
        method = "query",
        args = {
            MappedStatement.class,
            Object.class,
            RowBounds.class,
            ResultHandler.class,
            CacheKey.class,
            BoundSql.class
        }
    )
})
public class MessageQuerySyncInterceptor implements Interceptor {
    private static final String MAPPER_PREFIX = "com.finance.billsim.persistence.mapper.";

    private final MessageQuerySyncService syncService;
    private final MessageSubjectDisplayCache displayCache;

    public MessageQuerySyncInterceptor(
        MessageQuerySyncService syncService,
        MessageSubjectDisplayCache displayCache
    ) {
        this.syncService = syncService;
        this.displayCache = displayCache;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        String methodName = invocation.getMethod().getName();
        if ("query".equals(methodName)) {
            return handleQuery(invocation);
        }
        return handleUpdate(invocation);
    }

    @SuppressWarnings("unchecked")
    private Object handleQuery(Invocation invocation) throws Throwable {
        Object result = invocation.proceed();
        if (result instanceof List<?>) {
            List<?> rows = (List<?>) result;
            if (!rows.isEmpty() && rows.get(0) instanceof MessageRecord) {
                List<MessageRecord> messageRecords = new ArrayList<MessageRecord>(rows.size());
                for (Object item : rows) {
                    if (item instanceof MessageRecord) {
                        messageRecords.add((MessageRecord) item);
                    }
                }
                if (!messageRecords.isEmpty()) {
                    displayCache.enrichAll(messageRecords);
                }
            }
        }
        return result;
    }

    private Object handleUpdate(Invocation invocation) throws Throwable {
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

        // 非 Spring 事务场景下复用当前 MyBatis Executor 物理连接，防止高并发下向 HikariCP 申请第二条连接导致池死锁。
        try (ExecutorJdbcContext.Scope ignored = ExecutorJdbcContext.enterIfNonTransactional(invocation.getTarget())) {
            // 写前预处理：补齐 sim_message 宽表列或捕获原状态。
            String previousStatus = null;
            Long statusTargetId = null;
            if ("MessageMapper.insert".equals(tail) && param instanceof MessageRecord) {
                syncService.prepareForInsert((MessageRecord) param);
            } else if ("MessageMapper.updateStatus".equals(tail)
                || "MessageMapper.markProcessed".equals(tail)) {
                statusTargetId = extractLong(param, "id");
                previousStatus = syncService.readProcessingStatus(statusTargetId);
            }

            Object result = invocation.proceed();

            // 写后同步：与原始写操作共享同一条物理连接。
            if ("MessageMapper.insert".equals(tail) && param instanceof MessageRecord) {
                syncService.afterInsert((MessageRecord) param);
            } else if ("MessageMapper.insertPayload".equals(tail)
                && param instanceof MessagePayloadRecord) {
                syncService.afterInsertPayload((MessagePayloadRecord) param);
            } else if ("MessageMapper.updateStatus".equals(tail)
                || "MessageMapper.markProcessed".equals(tail)) {
                syncService.afterStatusUpdate(
                    statusTargetId,
                    previousStatus,
                    extractString(param, "status"),
                    extractString(param, "processingResultCode")
                );
            } else if ("MessageMapper.attachBusinessReference".equals(tail)) {
                syncService.afterAttachBusinessReference(
                    extractLong(param, "id"),
                    extractString(param, "businessPackageNo"),
                    extractString(param, "businessSubrange")
                );
            } else if ("OutboxMapper.insert".equals(tail) && param instanceof OutboxRecord) {
                syncService.syncDeliverySummaryByMessageId(((OutboxRecord) param).getMessageInstanceId());
            } else if (isOutboxIdMutation(tail)) {
                syncService.syncDeliverySummaryByOutboxId(extractLong(param, "id"));
            } else if ("DownlinkMapper.cancelPlanTasks".equals(tail)) {
                syncService.syncDeliverySummaryByPlanId(extractLong(param, "planId"));
            }

            return result;
        }
    }

    private static boolean isHandledMutation(String tail) {
        return "MessageMapper.insert".equals(tail)
            || "MessageMapper.insertPayload".equals(tail)
            || "MessageMapper.updateStatus".equals(tail)
            || "MessageMapper.markProcessed".equals(tail)
            || "MessageMapper.attachBusinessReference".equals(tail)
            || "OutboxMapper.insert".equals(tail)
            || isOutboxIdMutation(tail)
            || "DownlinkMapper.cancelPlanTasks".equals(tail);
    }

    private static boolean isOutboxIdMutation(String tail) {
        return "OutboxMapper.claim".equals(tail)
            || "OutboxMapper.markSent".equals(tail)
            || "OutboxMapper.markSentWithEndpoint".equals(tail)
            || "OutboxMapper.markSentOwned".equals(tail)
            || "OutboxMapper.markRetry".equals(tail)
            || "OutboxMapper.markRetryOwned".equals(tail)
            || "OutboxMapper.deferOwned".equals(tail)
            || "OutboxMapper.markFailed".equals(tail)
            || "OutboxMapper.markFailedWithEndpoint".equals(tail)
            || "OutboxMapper.markFailedOwned".equals(tail)
            || "OutboxMapper.updateEndpointUrl".equals(tail)
            || "OutboxMapper.updateRouteResolution".equals(tail)
            || "OutboxMapper.updateRouteOverrideAndRequeue".equals(tail)
            || "OutboxMapper.cancelStagedOutbox".equals(tail)
            || "DownlinkMapper.reschedule".equals(tail)
            || "DownlinkMapper.requeueFailed".equals(tail)
            || "DownlinkMapper.cancelFailedTask".equals(tail)
            || "DownlinkMapper.cancelTask".equals(tail);
    }

    private static Long extractLong(Object param, String key) {
        if (param instanceof Long) {
            return (Long) param;
        }
        if (param instanceof Number) {
            return ((Number) param).longValue();
        }
        if (param instanceof Map<?, ?>) {
            Object val = ((Map<?, ?>) param).get(key);
            if (val instanceof Number) {
                return ((Number) val).longValue();
            }
        }
        return null;
    }

    private static String extractString(Object param, String key) {
        if (param instanceof String) {
            return (String) param;
        }
        if (param instanceof Map<?, ?>) {
            Object val = ((Map<?, ?>) param).get(key);
            return val == null ? null : String.valueOf(val);
        }
        return null;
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
