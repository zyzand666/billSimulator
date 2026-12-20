package com.finance.billsim.service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 全站多业务域内存水位线服务（零数据库查询）。
 *
 * <p><b>职责契约：</b>为下行监控、协议异常、撤回作废、贸易背景、业务主体、应答策略、
 * 转贴现、再贴现、日终与对账文件等高频轮询页面维护单调递增内存版本号；前端定时轮询前先通过
 * {@code GET /api/system/watermarks} 探测版本号是否变化，空闲期实现数据库 QPS = 0。
 */
@Component
public class DomainWatermarkService {
    public static final String DOMAIN_DOWNLINKS = "downlinks";
    public static final String DOMAIN_EXCEPTIONS = "exceptions";
    public static final String DOMAIN_CANCELLATIONS = "cancellations";
    public static final String DOMAIN_TRADE_INFO = "trade-info";
    public static final String DOMAIN_SUBJECTS = "subjects";
    public static final String DOMAIN_RESPONSE_POLICIES = "response-policies";
    public static final String DOMAIN_TRADES = "trades";
    public static final String DOMAIN_REDISCOUNT = "rediscount";
    public static final String DOMAIN_DAY_END = "day-end";
    public static final String DOMAIN_RECONCILIATION = "reconciliation";

    private final ConcurrentHashMap<String, AtomicLong> versions =
        new ConcurrentHashMap<String, AtomicLong>();

    public DomainWatermarkService() {
        String[] initial = new String[] {
            DOMAIN_DOWNLINKS,
            DOMAIN_EXCEPTIONS,
            DOMAIN_CANCELLATIONS,
            DOMAIN_TRADE_INFO,
            DOMAIN_SUBJECTS,
            DOMAIN_RESPONSE_POLICIES,
            DOMAIN_TRADES,
            DOMAIN_REDISCOUNT,
            DOMAIN_DAY_END,
            DOMAIN_RECONCILIATION
        };
        for (String domain : initial) {
            versions.put(domain, new AtomicLong(1L));
        }
    }

    /** 递增一个或多个业务域的水位线版本（在活跃事务提交后生效，无事务时立即生效）。 */
    public void bump(final String... domains) {
        if (domains == null || domains.length == 0) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
            && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    bumpNow(domains);
                }
            });
            return;
        }
        bumpNow(domains);
    }

    /** 立即递增指定业务域的水位线版本号。 */
    public void bumpNow(String... domains) {
        if (domains == null) {
            return;
        }
        for (String domain : domains) {
            if (domain == null || domain.trim().isEmpty()) {
                continue;
            }
            AtomicLong counter = versions.computeIfAbsent(domain.trim(), k -> new AtomicLong(1L));
            counter.incrementAndGet();
        }
    }

    /** 读取指定业务域集合的当前版本号快照（零数据库访问）。 */
    public Map<String, Long> snapshot(Collection<String> requestedDomains) {
        Map<String, Long> out = new LinkedHashMap<String, Long>();
        if (requestedDomains == null || requestedDomains.isEmpty()) {
            for (Map.Entry<String, AtomicLong> entry : versions.entrySet()) {
                out.put(entry.getKey(), entry.getValue().get());
            }
            return out;
        }
        for (String raw : requestedDomains) {
            if (raw == null || raw.trim().isEmpty()) {
                continue;
            }
            String key = raw.trim();
            AtomicLong counter = versions.computeIfAbsent(key, k -> new AtomicLong(1L));
            out.put(key, counter.get());
        }
        return out;
    }

    /** 读取单个业务域当前版本号。 */
    public long versionOf(String domain) {
        if (domain == null || domain.trim().isEmpty()) {
            return 0L;
        }
        AtomicLong counter = versions.computeIfAbsent(domain.trim(), k -> new AtomicLong(1L));
        return counter.get();
    }
}
