package com.finance.billsim.service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 业务发起页面的轻量内存快照缓存（事务感知 + 写操作自动失效 + Singleflight）。
 *
 * <p><b>职责契约：</b>缓存边界：只缓存可随时从数据库重建的只读统计与主数据摘要，不持久化、
 * 不改变任何业务状态；所有经过 MyBatis 的票据/质押/追索/案例/主体写操作都会在事务内隔离脏读、
 * 并在事务提交后即时失效缓存，辅以短 TTL 兜底外部直连改库场景。
 */
@Component
public class InitiationSummaryCache {

    private final long ttlMs;
    private final AtomicLong accountsVersion = new AtomicLong(0L);
    private final AtomicLong portfolioVersion = new AtomicLong(0L);

    private final Object accountsLock = new Object();
    private final Object portfolioLock = new Object();

    private volatile CachedEntry<List<BusinessInitiationAccount>> accountsEntry;
    private volatile CachedEntry<PortfolioSnapshot> portfolioEntry;

    private final ThreadLocal<TxDirtyState> txDirtyState = new ThreadLocal<TxDirtyState>();

    public InitiationSummaryCache(
        @Value("${simulator.initiation-cache-ttl-ms:15000}") long ttlMs
    ) {
        this.ttlMs = Math.max(0L, ttlMs);
    }

    /**
     * 读取或计算全量有效发起账户列表。
     *
     * @param loader 未命中缓存时的加载逻辑。
     * @return 返回不可变账户列表。
     */
    public List<BusinessInitiationAccount> getOrLoadAccounts(
        Supplier<List<BusinessInitiationAccount>> loader
    ) {
        if (ttlMs <= 0L || isCurrentTxAccountsDirty()) {
            return loader.get();
        }
        long now = System.currentTimeMillis();
        CachedEntry<List<BusinessInitiationAccount>> cached = accountsEntry;
        if (isFresh(cached, accountsVersion.get(), now)) {
            return cached.value;
        }
        synchronized (accountsLock) {
            now = System.currentTimeMillis();
            long versionBefore = accountsVersion.get();
            cached = accountsEntry;
            if (isFresh(cached, versionBefore, now)) {
                return cached.value;
            }
            List<BusinessInitiationAccount> loaded = Collections.unmodifiableList(loader.get());
            if (!isCurrentTxAccountsDirty() && accountsVersion.get() == versionBefore) {
                accountsEntry = new CachedEntry<List<BusinessInitiationAccount>>(
                    loaded,
                    versionBefore,
                    System.currentTimeMillis()
                );
            }
            return loaded;
        }
    }

    /**
     * 读取或计算全局业务余量与分账户可办票据统计快照。
     *
     * @param loader 未命中缓存时的聚合查询逻辑。
     * @return 返回不可变统计快照。
     */
    public PortfolioSnapshot getOrLoadPortfolio(Supplier<PortfolioSnapshot> loader) {
        if (ttlMs <= 0L || isCurrentTxPortfolioDirty()) {
            return loader.get();
        }
        long now = System.currentTimeMillis();
        CachedEntry<PortfolioSnapshot> cached = portfolioEntry;
        if (isFresh(cached, portfolioVersion.get(), now)) {
            return cached.value;
        }
        synchronized (portfolioLock) {
            now = System.currentTimeMillis();
            long versionBefore = portfolioVersion.get();
            cached = portfolioEntry;
            if (isFresh(cached, versionBefore, now)) {
                return cached.value;
            }
            PortfolioSnapshot loaded = loader.get();
            if (!isCurrentTxPortfolioDirty() && portfolioVersion.get() == versionBefore) {
                portfolioEntry = new CachedEntry<PortfolioSnapshot>(
                    loaded,
                    versionBefore,
                    System.currentTimeMillis()
                );
            }
            return loaded;
        }
    }

    /**
     * 标记票据/质押/追索/在途业务案例发生写操作。
     */
    public void onPortfolioWrite() {
        portfolioVersion.incrementAndGet();
        portfolioEntry = null;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TxDirtyState state = ensureTxSync();
            state.portfolioDirty = true;
        }
    }

    /**
     * 标记机构/企业/票据账户等主体主数据发生写操作。
     */
    public void onAccountsWrite() {
        accountsVersion.incrementAndGet();
        accountsEntry = null;
        portfolioVersion.incrementAndGet();
        portfolioEntry = null;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TxDirtyState state = ensureTxSync();
            state.accountsDirty = true;
            state.portfolioDirty = true;
        }
    }

    /**
     * 立即清空全部缓存。
     */
    public void invalidateAll() {
        accountsVersion.incrementAndGet();
        portfolioVersion.incrementAndGet();
        accountsEntry = null;
        portfolioEntry = null;
    }

    private boolean isFresh(CachedEntry<?> entry, long currentVersion, long now) {
        return entry != null
            && entry.version == currentVersion
            && (now - entry.loadedAtMs) < ttlMs;
    }

    private boolean isCurrentTxAccountsDirty() {
        TxDirtyState state = txDirtyState.get();
        return state != null && state.accountsDirty;
    }

    private boolean isCurrentTxPortfolioDirty() {
        TxDirtyState state = txDirtyState.get();
        return state != null && state.portfolioDirty;
    }

    private TxDirtyState ensureTxSync() {
        TxDirtyState state = txDirtyState.get();
        if (state != null) {
            return state;
        }
        final TxDirtyState created = new TxDirtyState();
        txDirtyState.set(created);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                if (created.accountsDirty) {
                    accountsVersion.incrementAndGet();
                    accountsEntry = null;
                }
                if (created.portfolioDirty) {
                    portfolioVersion.incrementAndGet();
                    portfolioEntry = null;
                }
            }

            @Override
            public void afterCompletion(int status) {
                txDirtyState.remove();
            }
        });
        return created;
    }

    private static final class TxDirtyState {
        private boolean accountsDirty;
        private boolean portfolioDirty;
    }

    private static final class CachedEntry<T> {
        private final T value;
        private final long version;
        private final long loadedAtMs;

        private CachedEntry(T value, long version, long loadedAtMs) {
            this.value = value;
            this.version = version;
            this.loadedAtMs = loadedAtMs;
        }
    }

    /**
     * 不可变业务发起余量统计快照。
     */
    public static final class PortfolioSnapshot {
        private final Map<String, Integer> businessTotals;
        private final Map<String, Map<String, Integer>> accountCountsByBusiness;

        public PortfolioSnapshot(
            Map<String, Integer> businessTotals,
            Map<String, Map<String, Integer>> accountCountsByBusiness
        ) {
            this.businessTotals = Collections.unmodifiableMap(businessTotals);
            this.accountCountsByBusiness = Collections.unmodifiableMap(accountCountsByBusiness);
        }

        public Map<String, Integer> getBusinessTotals() {
            return businessTotals;
        }

        public Map<String, Integer> accountCountsFor(String businessCode) {
            Map<String, Integer> counts = accountCountsByBusiness.get(businessCode);
            return counts == null ? Collections.<String, Integer>emptyMap() : counts;
        }
    }
}
