package com.finance.billsim.service;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * 日终批处理、到期自动提示付款与营业日调整的进程内互斥协调器。
 *
 * <p><b>职责契约：</b>并发边界：本类只提供非阻塞可重入互斥锁，确保日终运行、到期批量、
 * 切日编排和手工调整营业日不会并发交错执行；同一线程内的嵌套调用（如切日补跑日终或日终调用到期批量）
 * 允许重入，其他线程抢锁失败时立即抛出 {@code DAY_END_BUSY}，避免阻塞 Tomcat 工作线程。
 * <p><b>结构说明：</b>内部持有一把公平 {@link ReentrantLock} 与当前持锁操作名 `activeOperation`；
 * 主要入口为 {@link #runExclusive(String, Supplier)}。
 * <p><b>关键不变量：</b>无论业务成功或异常，已获取的锁必须在 `finally` 中精确释放。
 */
@Service
public class DayEndExecutionCoordinator {
    private final ReentrantLock lock = new ReentrantLock(true);
    private volatile String activeOperation;

    /**
     * 以非阻塞互斥方式执行日终或营业日关键操作。
     *
     * <p>实现要点：使用 {@link ReentrantLock#tryLock()} 立即判定是否空闲；同线程重入直接放行，
     * 跨线程冲突立即抛出 {@code DAY_END_BUSY}（HTTP 409），避免长时间占满 HTTP 线程池。
     *
     * @param operationName 当前操作名称，用于冲突提示。
     * @param action 需要独占执行的业务逻辑。
     * @param <T> 返回值类型。
     *
     * @return 业务执行结果。
     */
    public <T> T runExclusive(String operationName, Supplier<T> action) {
        boolean alreadyHeldByCurrentThread = lock.isHeldByCurrentThread();
        if (!lock.tryLock()) {
            String running = activeOperation;
            String detail = running == null || running.trim().isEmpty()
                ? "日终批处理或营业日切换正在执行中，请稍后重试"
                : "正在执行“" + running + "”，请等待完成后再操作";
            throw new BusinessValidationException("DAY_END_BUSY", detail);
        }
        String previousOperation = activeOperation;
        if (!alreadyHeldByCurrentThread) {
            activeOperation = operationName;
        }
        try {
            return action.get();
        } finally {
            if (!alreadyHeldByCurrentThread) {
                activeOperation = previousOperation;
            }
            lock.unlock();
        }
    }
}
