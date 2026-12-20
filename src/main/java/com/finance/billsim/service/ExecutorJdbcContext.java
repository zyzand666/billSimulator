package com.finance.billsim.service;

import java.sql.Connection;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.transaction.Transaction;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * MyBatis 拦截器单连接复用上下文。
 *
 * <p><b>职责契约：</b>当上层调用未处于 Spring {@code @Transactional} 事务中（例如高并发压测发射或
 * 异步投递线程直调 Mapper）时，MyBatis {@code SqlSessionTemplate} 已经从主 Hikari 连接池借出了
 * 一条物理连接。若同步拦截器直接通过注入的 {@link JdbcTemplate} 访问数据库，将在原连接尚未归还前
 * 再次向连接池申请第二条连接；一旦并发线程数达到或超过连接池上限（如 16 并发线程 vs 12 连接池），
 * 必然触发全池饥饿死锁（30s 超时）。
 *
 * <p>本类通过复用到当前线程的 {@link Executor#getTransaction()} 物理连接（以
 * {@link SingleConnectionDataSource} 且 {@code suppressClose = true} 封装），保证每个工作线程在
 * 任意并发度下最多只占用 1 条数据库连接，彻底根除连接池饥饿死锁。
 */
public final class ExecutorJdbcContext {
    private static final ThreadLocal<JdbcTemplate> ACTIVE_TEMPLATE = new ThreadLocal<JdbcTemplate>();

    private ExecutorJdbcContext() {
    }

    /**
     * 解析当前应使用的 {@link JdbcTemplate}：非事务拦截器上下文内复用 MyBatis 当前连接，
     * 其余场景返回默认注入的 {@code fallback}（在 Spring 事务内天然复用事务连接）。
     */
    public static JdbcTemplate resolve(JdbcTemplate fallback) {
        JdbcTemplate bound = ACTIVE_TEMPLATE.get();
        return bound != null ? bound : fallback;
    }

    /**
     * 在非 Spring 事务场景下，将 MyBatis {@link Executor} 当前持有的连接绑定到当前线程。
     */
    public static Scope enterIfNonTransactional(Object executorTarget) {
        if (!(executorTarget instanceof Executor)
            || ACTIVE_TEMPLATE.get() != null
            || TransactionSynchronizationManager.isActualTransactionActive()) {
            return Scope.NOOP;
        }
        try {
            Transaction tx = ((Executor) executorTarget).getTransaction();
            if (tx == null) {
                return Scope.NOOP;
            }
            Connection conn = tx.getConnection();
            if (conn == null || conn.isClosed()) {
                return Scope.NOOP;
            }
            ACTIVE_TEMPLATE.set(new JdbcTemplate(new SingleConnectionDataSource(conn, true)));
            return Scope.CLEAR;
        } catch (Exception ignored) {
            return Scope.NOOP;
        }
    }

    public enum Scope implements AutoCloseable {
        NOOP {
            @Override
            public void close() {
            }
        },
        CLEAR {
            @Override
            public void close() {
                ACTIVE_TEMPLATE.remove();
            }
        }
    }
}
