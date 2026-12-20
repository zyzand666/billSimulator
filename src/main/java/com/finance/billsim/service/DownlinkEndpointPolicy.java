package com.finance.billsim.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

/**
 * 下行回调地址运行时路由策略与连通性探测服务。
 *
 * <p><b>职责契约：</b>管理全局默认下行地址覆盖与按 6 位渠道代码区分的下行回调地址，
 * 持久化到 {@code sim_runtime_parameter}，供 Outbox 入队、投递与管理页实时读取，无需重启服务。
 * <p><b>结构说明：</b>支持三级解析优先级：按渠道覆盖地址 &gt; 运行时全局默认地址 &gt; 启动配置
 * {@code TICKET_SYSTEM_DOWNLINK_URL}；同时提供轻量化 HTTP 探测接口验证目标服务网络可达性。
 * <p><b>关键不变量：</b>仅允许 {@code http://} 或 {@code https://} 协议且包含主机的回调地址；
 * 渠道覆盖键必须为 6 位数字渠道代码；配置落库失败时不得污染内存缓存。
 */
@Service
public class DownlinkEndpointPolicy {
    static final String KEY_DEFAULT_URL = "downlink.endpoint.default";
    static final String KEY_CHANNEL_PREFIX = "downlink.endpoint.channel.";
    static final String KEY_CHANNEL_URLS = "downlink.endpoint.channels";
    private static final Pattern CHANNEL_PATTERN = Pattern.compile("^[0-9]{6}$");
    private static final TypeReference<Map<String, String>> MAP_TYPE =
        new TypeReference<Map<String, String>>() {};

    private final RuntimeParameterStore store;
    private final SimulatorProperties properties;
    private final BusinessSubjectMapper subjectMapper;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private ObjectProvider<DownlinkSmartRoutingService> smartRoutingProvider;

    @Autowired(required = false)
    public void setSmartRoutingProvider(ObjectProvider<DownlinkSmartRoutingService> smartRoutingProvider) {
        this.smartRoutingProvider = smartRoutingProvider;
    }

    private DownlinkSmartRoutingService smartRoutingService() {
        return smartRoutingProvider == null ? null : smartRoutingProvider.getIfAvailable();
    }

    /**
     * 构造下行回调路由策略服务。
     *
     * @param store 运行时参数持久化存储。
     * @param properties 启动期默认配置。
     * @param subjectMapper 业务主体映射，用于从 9 位参与者代码反查 6 位渠道代码。
     * @param restTemplate 用于连通性探测的 HTTP 客户端。
     * @param objectMapper JSON 序列化器，用于读写渠道地址映射。
     */
    public DownlinkEndpointPolicy(
        RuntimeParameterStore store,
        SimulatorProperties properties,
        BusinessSubjectMapper subjectMapper,
        RestTemplate restTemplate,
        ObjectMapper objectMapper
    ) {
        this.store = store;
        this.properties = properties;
        this.subjectMapper = subjectMapper;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 按目标渠道或 9 位机构参与者代码解析当前生效的下行回调地址。
     *
     * <p>实现要点：支持直接传入 6 位渠道代码，也支持传入 9 位参与者代码并自动反查所属渠道；
     * 解析优先级：按渠道专属地址 &gt; 运行时全局默认地址 &gt; 启动配置默认地址。
     *
     * @param targetCode 目标 6 位渠道代码或 9 位机构参与者代码，可为空。
     *
     * @return 生效的回调地址；均未配置时返回空字符串。
     */
    public String resolveEndpoint(String targetCode) {
        Map<String, String> overrides = channelEndpoints();
        String code = normalizeChannel(targetCode);
        if (!code.isEmpty() && !overrides.isEmpty()) {
            String direct = overrides.get(code);
            if (direct != null && !direct.isEmpty()) {
                return direct;
            }
            if (!CHANNEL_PATTERN.matcher(code).matches()) {
                BranchParticipantRecord branch = subjectMapper.findBranchByParticipantCode(code);
                if (branch != null && branch.getBusinessChannelCode() != null) {
                    String byBranch = overrides.get(branch.getBusinessChannelCode().trim());
                    if (byBranch != null && !byBranch.isEmpty()) {
                        return byBranch;
                    }
                }
            }
        }
        return effectiveDefaultUrl();
    }

    /**
     * 判断指定目标渠道或参与者当前是否存在可用的下行回调地址。
     *
     * <p>实现要点：按三级解析优先级（渠道专属 &gt; 运行时全局默认 &gt; 启动默认）实时判断，
     * 供公共控制、会话、自由格式与主体通知等前置校验复用。
     *
     * @param targetCode 目标 6 位渠道代码或 9 位机构参与者代码，可为空。
     *
     * @return 解析出非空回调地址时返回 true。
     */
    public boolean hasEndpointFor(String targetCode) {
        if (!resolveEndpoint(targetCode).isEmpty()) {
            return true;
        }
        DownlinkSmartRoutingService smart = smartRoutingService();
        return smart != null && smart.hasSmartEndpointFor(targetCode);
    }

    /**
     * 判断当前系统是否至少配置了一个可用的下行回调地址（全局默认、渠道专属或智能路由分流）。
     *
     * @return 存在任意可用回调地址时返回 true。
     */
    public boolean hasAnyEndpointConfigured() {
        if (!effectiveDefaultUrl().isEmpty() || !channelEndpoints().isEmpty()) {
            return true;
        }
        DownlinkSmartRoutingService smart = smartRoutingService();
        return smart != null && smart.hasAnySmartEndpointConfigured();
    }

    /**
     * 解析 999999 全市场广播扇出时指定外部渠道的专属地址（优先 L3 智能分流规则，其次 L4 渠道专属地址）。
     *
     * @param channelCode 目标外部 6 位渠道代码。
     * @param messageCode 广播报文编号（如 MEM.001.002 / CCM.001.002 / PKM.004.001）。
     *
     * @return 命中专属路由时返回非空 URL，否则返回空字符串表示可走全局兜底。
     */
    public String resolveBroadcastChannelEndpoint(String channelCode, String messageCode) {
        DownlinkSmartRoutingService smart = smartRoutingService();
        if (smart != null) {
            String smartUrl = smart.resolveBroadcastPatternEndpoint(channelCode, messageCode);
            if (!smartUrl.isEmpty()) {
                return smartUrl;
            }
        }
        String code = normalizeChannel(channelCode);
        if (code.isEmpty()) {
            return "";
        }
        String channelOverride = channelEndpoints().get(code);
        return channelOverride == null ? "" : channelOverride.trim();
    }

    /**
     * 解析 999999 全市场广播的全局兜底回调地址（优先全渠道 * 匹配该报文的 L3 规则，其次全局默认）。
     *
     * @param messageCode 广播报文编号。
     *
     * @return 兜底回调地址，未配置时返回空字符串。
     */
    public String resolveBroadcastFallbackEndpoint(String messageCode) {
        DownlinkSmartRoutingService smart = smartRoutingService();
        if (smart != null) {
            String smartUrl = smart.resolveBroadcastPatternEndpoint("999999", messageCode);
            if (!smartUrl.isEmpty()) {
                return smartUrl;
            }
        }
        return resolveEndpoint("999999");
    }

    /**
     * 返回当前生效的全局默认下行回调地址。
     *
     * @return 优先返回运行时覆盖地址，否则返回启动配置默认地址。
     */
    public String effectiveDefaultUrl() {
        String runtimeDefault = runtimeDefaultUrl();
        if (!runtimeDefault.isEmpty()) {
            return runtimeDefault;
        }
        return startupDefaultUrl();
    }

    /**
     * 返回运行时保存在数据库中的全局默认回调地址。
     *
     * @return 运行时默认地址，未设置时返回空字符串。
     */
    public String runtimeDefaultUrl() {
        String stored = store.find(KEY_DEFAULT_URL);
        return stored == null ? "" : stored.trim();
    }

    /**
     * 返回启动期配置文件或环境变量中的默认回调地址。
     *
     * @return 启动默认地址，未设置时返回空字符串。
     */
    public String startupDefaultUrl() {
        String configured = properties.getDownlinkEndpointUrl();
        return configured == null ? "" : configured.trim();
    }

    /**
     * 返回按渠道代码排序的专属回调地址映射。
     *
     * <p>实现要点：优先按独立键 {@code downlink.endpoint.channel.<6位渠道>} 读取，突破单列
     * VARCHAR(500) 限制；同时兼容旧版 JSON 汇总键 {@code downlink.endpoint.channels}。
     *
     * @return 不可变有序映射，键为 6 位渠道代码，值为回调 URL。
     */
    public Map<String, String> channelEndpoints() {
        Map<String, String> sorted = new TreeMap<String, String>();
        sorted.putAll(readLegacyChannelEndpoints());
        Map<String, String> prefixed = store.findByPrefix(KEY_CHANNEL_PREFIX);
        if (prefixed != null) {
            for (Map.Entry<String, String> entry : prefixed.entrySet()) {
                String key = entry.getKey();
                if (key == null || !key.startsWith(KEY_CHANNEL_PREFIX)) {
                    continue;
                }
                String channel = normalizeChannel(key.substring(KEY_CHANNEL_PREFIX.length()));
                String url = entry.getValue() == null ? "" : entry.getValue().trim();
                if (CHANNEL_PATTERN.matcher(channel).matches() && !url.isEmpty()) {
                    sorted.put(channel, url);
                }
            }
        }
        return Collections.unmodifiableMap(sorted);
    }

    /**
     * 更新运行时全局默认下行回调地址；传空串表示删除运行时覆盖并回退启动默认配置。
     *
     * @param endpointUrl 新的全局默认地址，允许为空字符串。
     *
     * @return 更新后的策略快照。
     */
    public synchronized Map<String, Object> updateDefaultEndpoint(String endpointUrl) {
        String normalized = normalizeOptionalUrl(endpointUrl);
        if (normalized.isEmpty()) {
            store.delete(KEY_DEFAULT_URL);
        } else {
            store.put(KEY_DEFAULT_URL, normalized);
        }
        return snapshot();
    }

    /**
     * 新增或更新指定渠道的专属下行回调地址；地址为空时等同移除该渠道覆盖。
     *
     * @param channelCode 6 位渠道代码。
     * @param endpointUrl 回调地址；为空时移除该渠道覆盖。
     *
     * @return 更新后的策略快照。
     */
    public synchronized Map<String, Object> putChannelEndpoint(
        String channelCode,
        String endpointUrl
    ) {
        String channel = requireValidChannel(channelCode);
        String normalized = normalizeOptionalUrl(endpointUrl);
        migrateLegacyChannelEndpoints(channel);
        if (normalized.isEmpty()) {
            store.delete(channelKey(channel));
        } else {
            store.put(channelKey(channel), normalized);
        }
        return snapshot();
    }

    /**
     * 删除指定渠道的专属回调地址覆盖，使其回退使用全局默认地址。
     *
     * @param channelCode 6 位渠道代码。
     *
     * @return 更新后的策略快照。
     */
    public synchronized Map<String, Object> removeChannelEndpoint(String channelCode) {
        String channel = requireValidChannel(channelCode);
        migrateLegacyChannelEndpoints(channel);
        store.delete(channelKey(channel));
        return snapshot();
    }

    /**
     * 探测指定回调地址或渠道生效地址的网络与 HTTP 连通性。
     *
     * <p>实现要点：使用 {@code OPTIONS} 方法携带 {@code X-Simulator-Probe: 1} 探测，
     * 避免触发接收端业务入库；凡收到明确 HTTP 响应码均视为端口与 HTTP 服务可达，
     * 并明确区分 2xx、405/400（接收端仅支持 POST 属正常可达）与网络超时/拒绝连接。
     *
     * @param targetChannelCode 可选 6 位渠道代码，用于解析生效地址。
     * @param overrideUrl 可选临时待测地址，优先于已保存配置。
     *
     * @return 探测结果映射，包含目标地址、是否可达、HTTP 状态码、耗时毫秒与诊断说明。
     */
    public Map<String, Object> probe(String targetChannelCode, String overrideUrl) {
        String resolvedUrl = (overrideUrl != null && !overrideUrl.trim().isEmpty())
            ? normalizeRequiredUrl(overrideUrl)
            : resolveEndpoint(targetChannelCode);
        if (resolvedUrl.isEmpty()) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "未配置可用的下行回调地址，请先填写全局默认地址或渠道专属地址"
            );
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("url", resolvedUrl);
        result.put("targetChannelCode", normalizeChannel(targetChannelCode));
        long startNanos = System.nanoTime();
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Simulator-Probe", "1");
            ResponseEntity<String> response = restTemplate.exchange(
                resolvedUrl,
                HttpMethod.OPTIONS,
                new HttpEntity<Void>(headers),
                String.class
            );
            long latencyMs = elapsedMillis(startNanos);
            int status = response.getStatusCodeValue();
            result.put("reachable", true);
            result.put("httpStatus", status);
            result.put("latencyMs", latencyMs);
            result.put("summary", "回调端口连通正常（HTTP " + status + "，" + latencyMs + " ms）");
            result.put("error", "");
            return result;
        } catch (RestClientResponseException exception) {
            long latencyMs = elapsedMillis(startNanos);
            int status = exception.getRawStatusCode();
            result.put("reachable", true);
            result.put("httpStatus", status);
            result.put("latencyMs", latencyMs);
            if (status == 405 || status == 400 || status == 415) {
                result.put(
                    "summary",
                    "网络与服务可达（探测返回 HTTP "
                        + status
                        + "，"
                        + latencyMs
                        + " ms；接收端仅接受 POST 报文属正常现象）"
                );
            } else {
                result.put(
                    "summary",
                    "网络可达但服务返回 HTTP " + status + "（" + latencyMs + " ms）"
                );
            }
            result.put("error", abbreviate(exception.getResponseBodyAsString()));
            return result;
        } catch (Exception exception) {
            long latencyMs = elapsedMillis(startNanos);
            result.put("reachable", false);
            result.put("httpStatus", null);
            result.put("latencyMs", latencyMs);
            result.put("summary", "无法连接到回调地址（" + latencyMs + " ms）");
            result.put("error", abbreviate(exception.getMessage()));
            return result;
        }
    }

    /**
     * 导出当前回调路由策略的完整快照。
     *
     * @return 包含生效默认地址、运行时覆盖、启动默认地址与渠道专属映射的结果对象。
     */
    public Map<String, Object> snapshot() {
        Map<String, String> channels = channelEndpoints();
        String effective = effectiveDefaultUrl();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("effectiveDefaultUrl", effective);
        result.put("runtimeDefaultUrl", runtimeDefaultUrl());
        result.put("startupDefaultUrl", startupDefaultUrl());
        result.put("endpointConfigured", !effective.isEmpty() || !channels.isEmpty());
        result.put("channelEndpoints", channels);
        result.put("channelOverrideCount", channels.size());
        return result;
    }

    private Map<String, String> readLegacyChannelEndpoints() {
        String raw = store.find(KEY_CHANNEL_URLS);
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, String> parsed = objectMapper.readValue(raw, MAP_TYPE);
            Map<String, String> sorted = new TreeMap<String, String>();
            if (parsed != null) {
                for (Map.Entry<String, String> entry : parsed.entrySet()) {
                    String channel = normalizeChannel(entry.getKey());
                    String url = entry.getValue() == null ? "" : entry.getValue().trim();
                    if (CHANNEL_PATTERN.matcher(channel).matches() && !url.isEmpty()) {
                        sorted.put(channel, url);
                    }
                }
            }
            return sorted;
        } catch (Exception exception) {
            return Collections.emptyMap();
        }
    }

    private void migrateLegacyChannelEndpoints(String excludedChannel) {
        String raw = store.find(KEY_CHANNEL_URLS);
        if (raw == null) {
            return;
        }
        Map<String, String> legacy = readLegacyChannelEndpoints();
        for (Map.Entry<String, String> entry : legacy.entrySet()) {
            if (entry.getKey().equals(excludedChannel)) {
                continue;
            }
            String existing = store.find(channelKey(entry.getKey()));
            if (existing == null || existing.trim().isEmpty()) {
                store.put(channelKey(entry.getKey()), entry.getValue());
            }
        }
        store.delete(KEY_CHANNEL_URLS);
    }

    private String channelKey(String channelCode) {
        return KEY_CHANNEL_PREFIX + channelCode;
    }

    private String requireValidChannel(String channelCode) {
        String channel = normalizeChannel(channelCode);
        if (!CHANNEL_PATTERN.matcher(channel).matches()) {
            throw new BusinessValidationException(
                "DOWNLINK_CHANNEL_INVALID",
                "渠道代码必须为 6 位数字"
            );
        }
        return channel;
    }

    private String normalizeOptionalUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            return "";
        }
        return normalizeRequiredUrl(rawUrl);
    }

    private String normalizeRequiredUrl(String rawUrl) {
        String trimmed = rawUrl == null ? "" : rawUrl.trim();
        if (trimmed.length() > 500) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_INVALID",
                "回调地址长度不能超过 500 字符"
            );
        }
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                throw new BusinessValidationException(
                    "DOWNLINK_ENDPOINT_INVALID",
                    "回调地址必须以 http:// 或 https:// 开头"
                );
            }
            if (uri.getHost() == null || uri.getHost().trim().isEmpty()) {
                throw new BusinessValidationException(
                    "DOWNLINK_ENDPOINT_INVALID",
                    "回调地址缺少有效主机名"
                );
            }
            return trimmed;
        } catch (IllegalArgumentException exception) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_INVALID",
                "回调地址格式无效：" + exception.getMessage()
            );
        }
    }

    private String normalizeChannel(String channelCode) {
        return channelCode == null ? "" : channelCode.trim();
    }

    private long elapsedMillis(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= 300 ? trimmed : trimmed.substring(0, 300);
    }
}
