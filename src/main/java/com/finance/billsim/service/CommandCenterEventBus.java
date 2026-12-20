package com.finance.billsim.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 指挥大屏实时态势 SSE 事件总线。
 *
 * <p><b>职责契约：</b>面向指挥大屏广播真实报文脉冲事件、自动驾驶演练状态与保活心跳；
 * 所有推送均在数据库事务提交后异步非阻塞完成，绝不阻塞或回滚主业务事务。
 * <p><b>结构说明：</b>维护线程安全的 {@link SseEmitter} 订阅表和最近 80 条脉冲的环形队列；
 * 任一客户端连接异常只摘除该连接本身。
 * <p><b>关键不变量：</b>不在主业务线程向外抛出 IO 异常；处于活动事务内调用发布时必须通过
 * {@link TransactionSynchronization#afterCommit()} 延迟推送，防止回滚事务产生幽灵粒子。
 */
@Service
public class CommandCenterEventBus {
    private static final int MAX_RECENT_PULSES = 80;

    private final BusinessDateService businessDateService;
    private final Clock clock;
    private final CopyOnWriteArrayList<ViewerSubscriber> subscribers =
        new CopyOnWriteArrayList<ViewerSubscriber>();
    private final Deque<CommandCenterPulseEvent> recentPulses =
        new ConcurrentLinkedDeque<CommandCenterPulseEvent>();
    private final AtomicLong sequence = new AtomicLong(0L);

    /**
     * 构造指挥大屏 SSE 事件总线。
     *
     * @param businessDateService 业务日期服务，用于握手快照携带当前营业日和阶段。
     * @param clock 统一时钟。
     */
    public CommandCenterEventBus(BusinessDateService businessDateService, Clock clock) {
        this.businessDateService = businessDateService;
        this.clock = clock;
    }

    /**
     * 为浏览器客户端建立指挥大屏实时脉冲订阅。
     *
     * @param clientIp 客户端 IP 地址，仅用于统计在线大屏端数。
     *
     * @return 已注册并完成握手的 {@link SseEmitter}。
     */
    public SseEmitter subscribe(String clientIp) {
        SseEmitter emitter = new SseEmitter(0L);
        ViewerSubscriber subscriber = new ViewerSubscriber(
            emitter,
            clientIp == null ? "unknown" : clientIp
        );
        subscribers.add(subscriber);
        emitter.onCompletion(() -> subscribers.remove(subscriber));
        emitter.onTimeout(() -> subscribers.remove(subscriber));
        emitter.onError(throwable -> subscribers.remove(subscriber));
        try {
            Map<String, Object> handshake = new LinkedHashMap<String, Object>();
            handshake.put("connected", true);
            handshake.put("activeViewers", subscribers.size());
            handshake.put("businessDate", safeBusinessDate());
            handshake.put("systemStatus", safeSystemStatus());
            handshake.put("serverTime", LocalDateTime.now(clock).toString());
            emitter.send(SseEmitter.event().name("connected").data(handshake));
        } catch (IOException | IllegalStateException exception) {
            subscribers.remove(subscriber);
            emitter.complete();
        }
        return emitter;
    }

    /**
     * 在当前事务提交后发布一条报文脉冲；若当前不在事务中则立即发布。
     *
     * @param direction 报文方向（U / D）。
     * @param messageCode CPES 报文编号。
     * @param messageId 报文标识号。
     * @param messageInstanceId 报文实例主键。
     * @param sourceChannel 发送方 6 位渠道。
     * @param targetChannel 接收方 6 位渠道。
     * @param packageNo 关联票据包号。
     * @param subrange 关联子票区间。
     * @param outcome 展示态结果分类。
     * @param errorCode 错误码。
     * @param amount 关联金额。
     * @param summary 一句话摘要。
     */
    public void publishPulseAfterCommit(
        String direction,
        String messageCode,
        String messageId,
        Long messageInstanceId,
        String sourceChannel,
        String targetChannel,
        String packageNo,
        String subrange,
        String outcome,
        String errorCode,
        BigDecimal amount,
        String summary
    ) {
        Runnable emitTask = () -> emitPulse(
            direction,
            messageCode,
            messageId,
            messageInstanceId,
            sourceChannel,
            targetChannel,
            packageNo,
            subrange,
            outcome,
            errorCode,
            amount,
            summary
        );
        if (TransactionSynchronizationManager.isSynchronizationActive()
            && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    emitTask.run();
                }
            });
            return;
        }
        emitTask.run();
    }

    /**
     * 广播自动驾驶演练运行状态变更。
     *
     * @param autopilotSnapshot 自动驾驶状态快照。
     */
    public void publishAutopilotState(Map<String, Object> autopilotSnapshot) {
        if (autopilotSnapshot == null || subscribers.isEmpty()) {
            return;
        }
        broadcast("autopilot", autopilotSnapshot);
    }

    /**
     * 定时发送 SSE 心跳事件，防止内网代理或负载均衡空闲断开长连接。
     */
    @Scheduled(fixedDelayString = "${simulator.command-center.heartbeat-ms:25000}")
    public void sendHeartbeat() {
        if (subscribers.isEmpty()) {
            return;
        }
        Map<String, Object> beat = new LinkedHashMap<String, Object>();
        beat.put("serverTime", LocalDateTime.now(clock).toString());
        beat.put("activeViewers", subscribers.size());
        beat.put("businessDate", safeBusinessDate());
        beat.put("systemStatus", safeSystemStatus());
        broadcast("heartbeat", beat);
    }

    /**
     * 读取内存环形队列中最近产生的报文脉冲。
     *
     * @param limit 最大返回条数。
     *
     * @return 按时间倒序排列的脉冲列表。
     */
    public List<CommandCenterPulseEvent> recentPulses(int limit) {
        int bounded = Math.max(1, Math.min(limit, MAX_RECENT_PULSES));
        List<CommandCenterPulseEvent> result = new ArrayList<CommandCenterPulseEvent>(bounded);
        for (CommandCenterPulseEvent event : recentPulses) {
            result.add(event);
            if (result.size() >= bounded) {
                break;
            }
        }
        return result;
    }

    /**
     * 返回当前在线的大屏 SSE 订阅数量。
     *
     * @return 活跃连接数。
     */
    public int activeViewerCount() {
        return subscribers.size();
    }

    private void emitPulse(
        String direction,
        String messageCode,
        String messageId,
        Long messageInstanceId,
        String sourceChannel,
        String targetChannel,
        String packageNo,
        String subrange,
        String outcome,
        String errorCode,
        BigDecimal amount,
        String summary
    ) {
        CommandCenterPulseEvent event = new CommandCenterPulseEvent(
            sequence.incrementAndGet(),
            LocalDateTime.now(clock).toString(),
            direction == null ? "U" : direction,
            messageCode == null ? "UNKNOWN" : messageCode,
            messageId,
            messageInstanceId,
            normalizeChannel(sourceChannel),
            normalizeChannel(targetChannel),
            packageNo,
            subrange,
            outcome == null ? "SUCCESS" : outcome,
            errorCode,
            amount,
            summary
        );
        recentPulses.addFirst(event);
        while (recentPulses.size() > MAX_RECENT_PULSES) {
            recentPulses.pollLast();
        }
        if (!subscribers.isEmpty()) {
            broadcast("pulse", event);
        }
    }

    private void broadcast(String eventName, Object payload) {
        List<ViewerSubscriber> stale = new ArrayList<ViewerSubscriber>();
        for (ViewerSubscriber subscriber : subscribers) {
            try {
                subscriber.emitter.send(SseEmitter.event().name(eventName).data(payload));
            } catch (IOException | IllegalStateException exception) {
                stale.add(subscriber);
            }
        }
        if (!stale.isEmpty()) {
            subscribers.removeAll(stale);
            for (ViewerSubscriber subscriber : stale) {
                try {
                    subscriber.emitter.complete();
                } catch (RuntimeException ignored) {
                    // 失效连接收口异常直接忽略。
                }
            }
        }
    }

    private String normalizeChannel(String channel) {
        if (channel == null) {
            return "000000";
        }
        String trimmed = channel.trim();
        return trimmed.isEmpty() ? "000000" : trimmed;
    }

    private String safeBusinessDate() {
        try {
            return businessDateService.currentDate().toString();
        } catch (RuntimeException exception) {
            return "";
        }
    }

    private String safeSystemStatus() {
        try {
            Object status = businessDateService.status().get("systemStatus");
            return status == null ? "SS00" : String.valueOf(status);
        } catch (RuntimeException exception) {
            return "SS00";
        }
    }

    private static final class ViewerSubscriber {
        private final SseEmitter emitter;
        private final String clientIp;

        private ViewerSubscriber(SseEmitter emitter, String clientIp) {
            this.emitter = emitter;
            this.clientIp = clientIp;
        }
    }
}
