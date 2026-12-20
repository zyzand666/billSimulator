package com.finance.billsim.service;

import java.util.Locale;

/**
 * 当前 HTTP 请求线程绑定的开发者工作站上下文（归一化来源 IP、可选显式 Header 与页面发起下行路由模式）。
 */
public final class DevLaneContext {
    public static final String HEADER_DOWNLINK_ROUTE_MODE = "X-Sim-Downlink-Route-Mode";
    public static final String ROUTE_MODE_AUTO = "AUTO";
    public static final String ROUTE_MODE_DEFAULT_CHANNEL = "DEFAULT_CHANNEL";

    private static final ThreadLocal<RequestSource> HOLDER = new ThreadLocal<RequestSource>();
    private static final ThreadLocal<InboundScope> INBOUND_HOLDER = new ThreadLocal<InboundScope>();

    private DevLaneContext() {
    }

    public static void set(String clientIp, String explicitDevOwner) {
        set(clientIp, explicitDevOwner, ROUTE_MODE_AUTO);
    }

    public static void set(String clientIp, String explicitDevOwner, String downlinkRouteMode) {
        HOLDER.set(new RequestSource(
            normalizeIp(clientIp),
            trimToEmpty(explicitDevOwner),
            normalizeRouteMode(downlinkRouteMode)
        ));
    }

    public static RequestSource current() {
        return HOLDER.get();
    }

    public static boolean isForceDefaultChannel() {
        RequestSource source = HOLDER.get();
        return source != null && source.isForceDefaultChannel();
    }

    public static String normalizeRouteMode(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return ROUTE_MODE_AUTO;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (ROUTE_MODE_DEFAULT_CHANNEL.equals(normalized)) {
            return ROUTE_MODE_DEFAULT_CHANNEL;
        }
        return ROUTE_MODE_AUTO;
    }

    public static InboundScope currentInbound() {
        return INBOUND_HOLDER.get();
    }

    public static InboundScope pushInbound(Long messageInstanceId, String senderChannelCode, String messageCode) {
        InboundScope previous = INBOUND_HOLDER.get();
        INBOUND_HOLDER.set(new InboundScope(messageInstanceId, trimToEmpty(senderChannelCode), trimToEmpty(messageCode)));
        return previous;
    }

    public static void restoreInbound(InboundScope previous) {
        if (previous == null) {
            INBOUND_HOLDER.remove();
        } else {
            INBOUND_HOLDER.set(previous);
        }
    }

    public static void clear() {
        HOLDER.remove();
        INBOUND_HOLDER.remove();
    }

    public static String normalizeIp(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "";
        }
        String ip = raw.trim();
        if (ip.startsWith("::ffff:") || ip.startsWith("::FFFF:")) {
            ip = ip.substring(7);
        }
        if ("::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip)) {
            return "127.0.0.1";
        }
        int scope = ip.indexOf('%');
        if (scope > 0) {
            ip = ip.substring(0, scope);
        }
        return ip.trim();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    public static final class RequestSource {
        private final String clientIp;
        private final String explicitDevOwner;
        private final String downlinkRouteMode;

        public RequestSource(String clientIp, String explicitDevOwner) {
            this(clientIp, explicitDevOwner, ROUTE_MODE_AUTO);
        }

        public RequestSource(String clientIp, String explicitDevOwner, String downlinkRouteMode) {
            this.clientIp = clientIp == null ? "" : clientIp;
            this.explicitDevOwner = explicitDevOwner == null ? "" : explicitDevOwner;
            this.downlinkRouteMode = normalizeRouteMode(downlinkRouteMode);
        }

        public String getClientIp() {
            return clientIp;
        }

        public String getExplicitDevOwner() {
            return explicitDevOwner;
        }

        public String getDownlinkRouteMode() {
            return downlinkRouteMode;
        }

        public boolean isForceDefaultChannel() {
            return ROUTE_MODE_DEFAULT_CHANNEL.equals(downlinkRouteMode);
        }

        public boolean isEmpty() {
            return clientIp.isEmpty() && explicitDevOwner.isEmpty();
        }
    }

    /**
     * 当前入站业务事务对应的真实入站报文上下文（发送渠道与报文主键），
     * 防止在多方协作或后续应答事务中将当前请求 IP 错绑到原申请方渠道。
     */
    public static final class InboundScope {
        private final Long messageInstanceId;
        private final String senderChannelCode;
        private final String messageCode;

        public InboundScope(Long messageInstanceId, String senderChannelCode, String messageCode) {
            this.messageInstanceId = messageInstanceId;
            this.senderChannelCode = senderChannelCode == null ? "" : senderChannelCode;
            this.messageCode = messageCode == null ? "" : messageCode;
        }

        public Long getMessageInstanceId() {
            return messageInstanceId;
        }

        public String getSenderChannelCode() {
            return senderChannelCode;
        }

        public String getMessageCode() {
            return messageCode;
        }
    }
}
