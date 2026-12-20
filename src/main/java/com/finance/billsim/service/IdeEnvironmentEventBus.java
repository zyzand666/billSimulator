package com.finance.billsim.service;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 面向 IntelliJ IDEA 插件的共享环境变更事件广播总线（SSE）。
 *
 * <p><b>职责契约：</b>只负责向已订阅的 IDE 客户端广播高危环境变更（切业务日、日终完成、
 * 全局门禁开关、默认应答策略、营业窗口/截止时点）以及按 6 位渠道过滤的专属告警（强制退登、
 * 渠道故障、回调地址变更）；不修改业务数据，推送失败不影响主业务事务。
 * <p><b>结构说明：</b>内部维护线程安全的订阅者列表与最近 50 条事件环形缓存，支持 SSE 实时流与
 * 最近事件拉取兜底。
 * <p><b>关键不变量：</b>任何单个客户端断线或写失败只会摘除该订阅者，绝不向主业务线程抛出异常。
 */
@Service
public class IdeEnvironmentEventBus {
    private static final int MAX_RECENT_EVENTS = 50;

    private final BusinessDateService businessDateService;
    private final Clock clock;
    private final CopyOnWriteArrayList<Subscriber> subscribers =
        new CopyOnWriteArrayList<Subscriber>();
    private final Deque<IdeEnvironmentEvent> recentEvents =
        new ConcurrentLinkedDeque<IdeEnvironmentEvent>();
    private final AtomicLong sequence = new AtomicLong(0L);

    /**
     * 构造 IDE 环境变更事件总线。
     *
     * @param businessDateService 业务日期服务，用于补充当前业务日和系统状态快照。
     * @param clock 统一时钟。
     */
    public IdeEnvironmentEventBus(BusinessDateService businessDateService, Clock clock) {
        this.businessDateService = businessDateService;
        this.clock = clock;
    }

    /**
     * 建立一条 SSE 订阅连接。
     *
     * @param channelCode 可选的 6 位渠道代码；非空时仅接收全局事件和该渠道的专属告警。
     *
     * @return 已注册的 {@link SseEmitter} 实例。
     */
    public SseEmitter subscribe(String channelCode) {
        String normalizedChannel = normalizeChannel(channelCode);
        SseEmitter emitter = new SseEmitter(0L);
        Subscriber subscriber = new Subscriber(emitter, normalizedChannel);
        subscribers.add(subscriber);
        emitter.onCompletion(() -> subscribers.remove(subscriber));
        emitter.onTimeout(() -> subscribers.remove(subscriber));
        emitter.onError(throwable -> subscribers.remove(subscriber));
        try {
            Map<String, Object> handshake = new LinkedHashMap<String, Object>();
            handshake.put("connected", true);
            handshake.put("channelCode", normalizedChannel);
            handshake.put("currentBusinessDate", safeCurrentDate());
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
     * 广播全局高危环境变更事件给所有订阅者。
     *
     * @param eventType 事件类型代码。
     * @param severity 严重级别（INFO / WARN / CRITICAL）。
     * @param title 气泡标题。
     * @param detail 变更说明。
     *
     * @return 发布后的事件对象。
     */
    public IdeEnvironmentEvent publishGlobal(
        String eventType,
        String severity,
        String title,
        String detail
    ) {
        return publish("GLOBAL", null, eventType, severity, title, detail);
    }

    /**
     * 广播渠道专属告警事件给关注该渠道的订阅者。
     *
     * @param channelCode 受影响的 6 位渠道代码。
     * @param eventType 事件类型代码。
     * @param severity 严重级别（INFO / WARN / CRITICAL）。
     * @param title 气泡标题。
     * @param detail 变更说明。
     *
     * @return 发布后的事件对象。
     */
    public IdeEnvironmentEvent publishChannel(
        String channelCode,
        String eventType,
        String severity,
        String title,
        String detail
    ) {
        return publish("CHANNEL", normalizeChannel(channelCode), eventType, severity, title, detail);
    }

    /**
     * 查询最近的共享环境变更事件列表，供客户端启动同步或断线兜底。
     *
     * @param channelCode 可选的 6 位渠道代码过滤条件。
     * @param limit 返回上限，默认在 1..50 之间。
     *
     * @return 按时间倒序排列的事件列表。
     */
    public List<IdeEnvironmentEvent> recent(String channelCode, int limit) {
        String normalizedChannel = normalizeChannel(channelCode);
        int bounded = Math.max(1, Math.min(limit, MAX_RECENT_EVENTS));
        List<IdeEnvironmentEvent> result = new ArrayList<IdeEnvironmentEvent>();
        for (IdeEnvironmentEvent event : recentEvents) {
            if (matches(event, normalizedChannel)) {
                result.add(event);
                if (result.size() >= bounded) {
                    break;
                }
            }
        }
        return result;
    }

    /**
     * 返回当前活跃的 SSE 订阅连接数（便于监控与测试断言）。
     *
     * @return 活跃连接数。
     */
    public int activeSubscriberCount() {
        return subscribers.size();
    }

    private IdeEnvironmentEvent publish(
        String scope,
        String targetChannelCode,
        String eventType,
        String severity,
        String title,
        String detail
    ) {
        IdeEnvironmentEvent event = new IdeEnvironmentEvent(
            "IDE-" + sequence.incrementAndGet(),
            eventType,
            scope,
            targetChannelCode,
            severity == null ? "WARN" : severity,
            title,
            detail,
            LocalDateTime.now(clock).toString(),
            safeCurrentDate(),
            safeSystemStatus()
        );
        recentEvents.addFirst(event);
        while (recentEvents.size() > MAX_RECENT_EVENTS) {
            recentEvents.pollLast();
        }
        List<Subscriber> dead = new ArrayList<Subscriber>();
        for (Subscriber subscriber : subscribers) {
            if (!matches(event, subscriber.channelCode)) {
                continue;
            }
            try {
                subscriber.emitter.send(
                    SseEmitter.event()
                        .id(event.getEventId())
                        .name("env-change")
                        .data(event)
                );
            } catch (Exception exception) {
                dead.add(subscriber);
            }
        }
        if (!dead.isEmpty()) {
            subscribers.removeAll(dead);
            for (Subscriber subscriber : dead) {
                try {
                    subscriber.emitter.complete();
                } catch (Exception ignored) {
                    // 忽略已断开连接的关闭异常。
                }
            }
        }
        return event;
    }

    private boolean matches(IdeEnvironmentEvent event, String subscriberChannel) {
        if ("GLOBAL".equals(event.getScope())) {
            return true;
        }
        if (subscriberChannel == null || subscriberChannel.isEmpty()) {
            return true;
        }
        return subscriberChannel.equals(event.getTargetChannelCode());
    }

    private String normalizeChannel(String channelCode) {
        return channelCode == null ? "" : channelCode.trim();
    }

    private String safeCurrentDate() {
        try {
            LocalDate date = businessDateService.currentDate();
            return date == null ? "" : date.toString();
        } catch (Exception exception) {
            return "";
        }
    }

    private String safeSystemStatus() {
        try {
            Map<String, Object> status = businessDateService.status();
            Object value = status == null ? null : status.get("systemStatus");
            return value == null ? "SS00" : String.valueOf(value);
        } catch (Exception exception) {
            return "SS00";
        }
    }

    private static final class Subscriber {
        private final SseEmitter emitter;
        private final String channelCode;

        private Subscriber(SseEmitter emitter, String channelCode) {
            this.emitter = emitter;
            this.channelCode = channelCode;
        }
    }

    /**
     * 共享环境变更通知载荷。
     */
    public static final class IdeEnvironmentEvent {
        private final String eventId;
        private final String eventType;
        private final String scope;
        private final String targetChannelCode;
        private final String severity;
        private final String title;
        private final String detail;
        private final String occurredAt;
        private final String currentBusinessDate;
        private final String systemStatus;

        /**
         * 构造一条共享环境变更事件。
         */
        public IdeEnvironmentEvent(
            String eventId,
            String eventType,
            String scope,
            String targetChannelCode,
            String severity,
            String title,
            String detail,
            String occurredAt,
            String currentBusinessDate,
            String systemStatus
        ) {
            this.eventId = eventId;
            this.eventType = eventType;
            this.scope = scope;
            this.targetChannelCode = targetChannelCode;
            this.severity = severity;
            this.title = title;
            this.detail = detail;
            this.occurredAt = occurredAt;
            this.currentBusinessDate = currentBusinessDate;
            this.systemStatus = systemStatus;
        }

        public String getEventId() {
            return eventId;
        }

        public String getEventType() {
            return eventType;
        }

        public String getScope() {
            return scope;
        }

        public String getTargetChannelCode() {
            return targetChannelCode;
        }

        public String getSeverity() {
            return severity;
        }

        public String getTitle() {
            return title;
        }

        public String getDetail() {
            return detail;
        }

        public String getOccurredAt() {
            return occurredAt;
        }

        public String getCurrentBusinessDate() {
            return currentBusinessDate;
        }

        public String getSystemStatus() {
            return systemStatus;
        }
    }
}
