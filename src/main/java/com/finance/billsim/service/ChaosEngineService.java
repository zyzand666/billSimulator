package com.finance.billsim.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.ChaosEventRecord;
import com.finance.billsim.domain.ChaosRuleRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.persistence.mapper.ChaosMapper;
import com.finance.billsim.persistence.mapper.DownlinkRoutingMapper;
import com.finance.billsim.web.ChaosRuleCreateRequest;
import com.finance.billsim.web.PublicControlExtensionRequest;
import com.finance.billsim.web.PublicControlMessageRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CPES 混沌工程故障注入核心引擎。
 *
 * <p><b>职责契约：</b>负责七大金融级混沌故障规则的创建、五重安全护栏校验、作用域精确匹配、
 * TTL 自动过期与命中上限熔断、一键全局紧急熔断、事件审计留痕及渠道突袭执行。
 * <p><b>关键不变量：</b>
 * <ol>
 *   <li>严禁无界全局规则：必须绑定至少一个渠道、工作站或 30 位票据包号；</li>
 *   <li>严禁永久规则：TTL 强制在 30 至 1800 秒之间，到期自动失效；</li>
 *   <li>命中上限保护：默认 20 次、上限 100 次，达到后自动置为 {@code EXHAUSTED}；</li>
 *   <li>全局总开关 {@code chaos.global.enabled} 持久化于 {@code sim_runtime_parameter}，
 *       关闭或触发 {@code emergencyStop} 后瞬时零命中。</li>
 * </ol>
 */
@Service
public class ChaosEngineService {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChaosEngineService.class);

    public static final String PARAM_GLOBAL_ENABLED = "chaos.global.enabled";

    public static final String DIR_INBOUND = "INBOUND";
    public static final String DIR_OUTBOUND = "OUTBOUND";

    public static final String FAULT_DELAY = "DELAY";
    public static final String FAULT_REORDER = "REORDER";
    public static final String FAULT_DUPLICATE = "DUPLICATE";
    public static final String FAULT_DROP_OR_FAIL = "DROP_OR_FAIL";
    public static final String FAULT_CHANNEL_STRIKE = "CHANNEL_STRIKE";
    public static final String FAULT_GHOST_TIMEOUT = "GHOST_TIMEOUT";
    public static final String FAULT_FORCE_REJECT = "FORCE_REJECT";

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_DISABLED = "DISABLED";
    public static final String STATUS_EXPIRED = "EXPIRED";
    public static final String STATUS_EXHAUSTED = "EXHAUSTED";

    public static final String STRIKE_CCM007 = "CCM007_FORCE_LOGOUT";
    public static final String STRIKE_CCM014 = "CCM014_FAULT";

    public static final String REJECT_MODE_CIM001 = "CIM001_REJECT";
    public static final String REJECT_MODE_HTTP_400 = "HTTP_400";

    public static final int DEFAULT_TTL_SECONDS = 300;
    public static final int MIN_TTL_SECONDS = 30;
    public static final int MAX_TTL_SECONDS = 1800;
    public static final int DEFAULT_MAX_HITS = 20;
    public static final int MIN_MAX_HITS = 1;
    public static final int MAX_MAX_HITS = 100;

    private static final Pattern CHANNEL_PATTERN = Pattern.compile("^[0-9]{6}$");
    private static final Pattern PACKAGE_PATTERN = Pattern.compile("^[0-9]{10,40}$");

    private static final Set<String> INBOUND_FAULTS = new HashSet<String>(Arrays.asList(
        FAULT_GHOST_TIMEOUT,
        FAULT_FORCE_REJECT
    ));
    private static final Set<String> OUTBOUND_FAULTS = new HashSet<String>(Arrays.asList(
        FAULT_DELAY,
        FAULT_REORDER,
        FAULT_DUPLICATE,
        FAULT_DROP_OR_FAIL,
        FAULT_CHANNEL_STRIKE
    ));
    private static final Set<Integer> ALLOWED_FAIL_STATUSES = new HashSet<Integer>(Arrays.asList(
        408, 429, 500, 502, 503, 504
    ));
    private static final Set<Integer> ALLOWED_GHOST_STATUSES = new HashSet<Integer>(Arrays.asList(
        200, 408, 502, 503, 504
    ));

    private static final Map<String, String> FAULT_LABELS = buildFaultLabels();

    private static final long ACTIVE_RULE_CACHE_TTL_MS = 2_000L;

    private final ChaosMapper chaosMapper;
    private final SequenceSource sequenceSource;
    private final RuntimeParameterStore parameterStore;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AtomicReference<CachedRules> inboundRulesCache = new AtomicReference<CachedRules>();
    private final AtomicReference<CachedRules> outboundRulesCache = new AtomicReference<CachedRules>();
    private DownlinkRoutingMapper downlinkRoutingMapper;
    private PublicControlMessageService publicControlMessageService;

    public ChaosEngineService(
        ChaosMapper chaosMapper,
        SequenceSource sequenceSource,
        RuntimeParameterStore parameterStore,
        ObjectMapper objectMapper,
        Clock clock
    ) {
        this.chaosMapper = chaosMapper;
        this.sequenceSource = sequenceSource;
        this.parameterStore = parameterStore;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Autowired(required = false)
    public void setDownlinkRoutingMapper(DownlinkRoutingMapper downlinkRoutingMapper) {
        this.downlinkRoutingMapper = downlinkRoutingMapper;
    }

    @Autowired(required = false)
    public void setPublicControlMessageService(PublicControlMessageService publicControlMessageService) {
        this.publicControlMessageService = publicControlMessageService;
    }

    // ==================== 全局总开关与定时熔断 ====================

    /** 判断混沌工程全局总开关是否处于开启状态（默认 true）。 */
    public boolean isGlobalEnabled() {
        String raw = parameterStore.find(PARAM_GLOBAL_ENABLED);
        if (raw == null || raw.trim().isEmpty()) {
            return true;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return !"false".equals(normalized) && !"0".equals(normalized) && !"off".equals(normalized);
    }

    /** 切换全局混沌总开关（持久化于 {@code sim_runtime_parameter}）。 */
    public Map<String, Object> setGlobalEnabled(boolean enabled) {
        parameterStore.put(PARAM_GLOBAL_ENABLED, enabled ? "true" : "false");
        invalidateRuleCaches();
        LOGGER.info("Chaos global switch updated to {}", enabled);
        return overview();
    }

    /** 主动失效活跃混沌规则内存缓存。 */
    public void invalidateRuleCaches() {
        inboundRulesCache.set(null);
        outboundRulesCache.set(null);
    }

    /**
     * 判断当前是否存在至少一条生效中的上行（INBOUND）混沌规则（走 2 秒短缓存，常态下零 DB 零工作站查表）。
     */
    public boolean hasActiveInboundRules() {
        if (!isGlobalEnabled()) {
            return false;
        }
        return !getActiveRulesCached(DIR_INBOUND, LocalDateTime.now(clock)).isEmpty();
    }

    /** 后台每 30 秒自动扫描并熔断已过期的活跃混沌规则。 */
    @Scheduled(fixedDelay = 30000L)
    public void scheduledExpireDueRules() {
        try {
            int expired = expireDueRulesNow();
            if (expired > 0) {
                LOGGER.info("Chaos TTL reaper auto-expired {} rule(s)", expired);
            }
        } catch (Exception ex) {
            LOGGER.warn("Chaos TTL reaper encountered error: {}", ex.getMessage());
        }
    }

    /** 立即清理已到期规则并返回过期条数。 */
    public int expireDueRulesNow() {
        int expired = chaosMapper.expireDueRules(LocalDateTime.now(clock));
        if (expired > 0) {
            invalidateRuleCaches();
        }
        return expired;
    }

    // ==================== 管理端查询与控制 API ====================

    /** 混沌工程总控概览（供页面头与全局红条使用）。 */
    public Map<String, Object> overview() {
        LocalDateTime now = LocalDateTime.now(clock);
        chaosMapper.expireDueRules(now);
        boolean globalEnabled = isGlobalEnabled();
        long activeRules = chaosMapper.countActiveRules(now);
        long totalRules = chaosMapper.countRules(null, null, null, null, null);
        long hitsLastHour = chaosMapper.countEventsSince(now.minusHours(1));
        long hitsToday = chaosMapper.countEventsSince(now.toLocalDate().atStartOfDay());
        long totalHits = chaosMapper.countEvents(null, null, null, null, null, null);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("globalEnabled", globalEnabled);
        out.put("activeRuleCount", activeRules);
        out.put("effectiveActiveCount", globalEnabled ? activeRules : 0L);
        out.put("totalRuleCount", totalRules);
        out.put("hitsLastHour", hitsLastHour);
        out.put("hitsToday", hitsToday);
        out.put("totalHits", totalHits);
        out.put("canEmergencyStop", activeRules > 0);
        out.put("serverTime", now.toString());
        out.put("presets", buildPresets());
        return out;
    }

    /**
     * 轻量侧栏红标摘要：仅返回全局总开关与活跃规则数，避免侧栏轮询执行写 UPDATE 或重复查询历史命中统计。
     */
    public Map<String, Object> sidebarBadge() {
        LocalDateTime now = LocalDateTime.now(clock);
        boolean globalEnabled = isGlobalEnabled();
        long activeRules = getActiveRulesCached(DIR_INBOUND, now).size()
            + getActiveRulesCached(DIR_OUTBOUND, now).size();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("globalEnabled", globalEnabled);
        out.put("activeRuleCount", activeRules);
        out.put("effectiveActiveCount", globalEnabled ? activeRules : 0L);
        out.put("canEmergencyStop", activeRules > 0);
        return out;
    }

    /** 创建并激活一条混沌故障规则，严格执行五重安全护栏校验。 */
    @Transactional
    public Map<String, Object> createRule(ChaosRuleCreateRequest request) {
        if (request == null) {
            throw new ChaosValidationException("CHAOS_REQUEST_REQUIRED", "混沌规则创建请求不能为空");
        }
        String faultType = normalizeUpper(request.getFaultType());
        if (faultType.isEmpty() || !FAULT_LABELS.containsKey(faultType)) {
            throw new ChaosValidationException(
                "CHAOS_FAULT_TYPE_INVALID",
                "不支持的混沌故障类型，请从 DELAY / REORDER / DUPLICATE / DROP_OR_FAIL / CHANNEL_STRIKE / GHOST_TIMEOUT / FORCE_REJECT 中选择"
            );
        }

        String direction = normalizeUpper(request.getDirection());
        if (direction.isEmpty()) {
            direction = INBOUND_FAULTS.contains(faultType) ? DIR_INBOUND : DIR_OUTBOUND;
        }
        if (!DIR_INBOUND.equals(direction) && !DIR_OUTBOUND.equals(direction)) {
            throw new ChaosValidationException("CHAOS_DIRECTION_INVALID", "拦截方向仅支持 INBOUND 或 OUTBOUND");
        }
        if (DIR_INBOUND.equals(direction) && !INBOUND_FAULTS.contains(faultType)) {
            throw new ChaosValidationException(
                "CHAOS_FAULT_DIRECTION_MISMATCH",
                "上行（INBOUND）仅支持 GHOST_TIMEOUT 与 FORCE_REJECT，当前故障类型 " + faultType + " 属于下行（OUTBOUND）"
            );
        }
        if (DIR_OUTBOUND.equals(direction) && !OUTBOUND_FAULTS.contains(faultType)) {
            throw new ChaosValidationException(
                "CHAOS_FAULT_DIRECTION_MISMATCH",
                "下行（OUTBOUND）不支持上行故障类型 " + faultType + "，请将方向切换为 INBOUND"
            );
        }

        // 护栏 1：强制作用域隔离
        String targetChannel = trimToNull(request.getTargetChannelCode());
        Long targetWorkstationId = request.getTargetWorkstationId();
        String targetPackageNo = trimToNull(request.getTargetPackageNo());
        if (targetChannel != null && !CHANNEL_PATTERN.matcher(targetChannel).matches()) {
            throw new ChaosValidationException(
                "CHAOS_CHANNEL_INVALID",
                "目标渠道号必须为 6 位数字：" + targetChannel
            );
        }
        if (targetWorkstationId != null) {
            if (targetWorkstationId <= 0L) {
                throw new ChaosValidationException("CHAOS_WORKSTATION_INVALID", "目标工作站 ID 必须为正整数");
            }
            if (downlinkRoutingMapper != null && downlinkRoutingMapper.findWorkstationById(targetWorkstationId) == null) {
                throw new ChaosValidationException(
                    "CHAOS_WORKSTATION_NOT_FOUND",
                    "指定的工作站名片不存在 #" + targetWorkstationId
                );
            }
        }
        if (targetPackageNo != null && !PACKAGE_PATTERN.matcher(targetPackageNo).matches()) {
            throw new ChaosValidationException(
                "CHAOS_PACKAGE_NO_INVALID",
                "目标票据包号必须为 10 至 40 位数字：" + targetPackageNo
            );
        }
        if (targetChannel == null && targetWorkstationId == null && targetPackageNo == null) {
            throw new ChaosValidationException(
                "CHAOS_SCOPE_REQUIRED",
                "共享环境安全护栏：禁止创建无界全局混沌规则，请至少指定「目标渠道」「本机工作站」或「30 位票据包号」之一"
            );
        }

        // 护栏 2：强制 TTL 自动熔断（30~1800 秒）
        int ttlSeconds = request.getTtlSeconds() == null ? DEFAULT_TTL_SECONDS : request.getTtlSeconds();
        if (ttlSeconds < MIN_TTL_SECONDS || ttlSeconds > MAX_TTL_SECONDS) {
            throw new ChaosValidationException(
                "CHAOS_TTL_OUT_OF_RANGE",
                "强制 TTL 自动熔断护栏：有效期必须在 " + MIN_TTL_SECONDS + " 秒至 " + MAX_TTL_SECONDS + " 秒（30 分钟）之间"
            );
        }

        // 护栏 3：命中上限熔断（1~100 次）
        int maxHits = request.getMaxHits() == null ? DEFAULT_MAX_HITS : request.getMaxHits();
        if (maxHits < MIN_MAX_HITS || maxHits > MAX_MAX_HITS) {
            throw new ChaosValidationException(
                "CHAOS_MAX_HITS_OUT_OF_RANGE",
                "命中次数上限必须在 " + MIN_MAX_HITS + " 至 " + MAX_MAX_HITS + " 次之间"
            );
        }

        String messageCodePattern = trimToNull(request.getMessageCodePattern());
        if (messageCodePattern == null) {
            messageCodePattern = "*";
        } else if (messageCodePattern.length() > 120) {
            throw new ChaosValidationException("CHAOS_PATTERN_TOO_LONG", "报文号匹配模式长度不能超过 120 字符");
        }

        Map<String, Object> normalizedConfig = normalizeAndValidateConfig(faultType, request.getConfig());
        String configJson = writeJson(normalizedConfig);

        String ruleName = trimToNull(request.getRuleName());
        if (ruleName == null) {
            ruleName = buildDefaultRuleName(faultType, targetChannel, targetWorkstationId, targetPackageNo);
        }
        if (ruleName.length() > 120) {
            ruleName = ruleName.substring(0, 120);
        }

        String triggerSource = trimToNull(request.getTriggerSource());
        if (triggerSource == null) {
            triggerSource = "WEB_UI";
        } else if (triggerSource.length() > 32) {
            triggerSource = triggerSource.substring(0, 32);
        }
        String remark = trimToNull(request.getRemark());
        if (remark != null && remark.length() > 300) {
            remark = remark.substring(0, 300);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        ChaosRuleRecord record = new ChaosRuleRecord();
        record.setId(sequenceSource.next("CHAOS_RULE_ID"));
        record.setRuleName(ruleName);
        record.setDirection(direction);
        record.setFaultType(faultType);
        record.setRuleStatus(STATUS_ACTIVE);
        record.setTargetChannelCode(targetChannel);
        record.setTargetWorkstationId(targetWorkstationId);
        record.setTargetPackageNo(targetPackageNo);
        record.setMessageCodePattern(messageCodePattern);
        record.setConfigJson(configJson);
        record.setTtlSeconds(ttlSeconds);
        record.setMaxHits(maxHits);
        record.setHitCount(0);
        record.setExpiresAt(now.plusSeconds(ttlSeconds));
        record.setTriggerSource(triggerSource);
        record.setRemark(remark);
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        chaosMapper.insertRule(record);
        invalidateRuleCaches();

        LOGGER.warn(
            "Chaos rule #{} activated: name={}, dir={}, fault={}, scope(ch={}, ws={}, pkg={}), pattern={}, ttl={}s, maxHits={}",
            record.getId(),
            record.getRuleName(),
            record.getDirection(),
            record.getFaultType(),
            record.getTargetChannelCode(),
            record.getTargetWorkstationId(),
            record.getTargetPackageNo(),
            record.getMessageCodePattern(),
            record.getTtlSeconds(),
            record.getMaxHits()
        );
        return toRuleView(record, loadWorkstationNameMap(), now);
    }

    /** 分页查询混沌规则列表。 */
    public Map<String, Object> listRules(
        String ruleStatus,
        String direction,
        String faultType,
        String targetChannelCode,
        String targetPackageNo,
        int page,
        int size
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        chaosMapper.expireDueRules(now);
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(100, size));
        String normStatus = trimToNull(ruleStatus);
        String normDir = trimToNull(direction);
        String normFault = trimToNull(faultType);
        String normCh = trimToNull(targetChannelCode);
        String normPkg = trimToNull(targetPackageNo);

        List<ChaosRuleRecord> rows = chaosMapper.findRules(
            normStatus, normDir, normFault, normCh, normPkg, safePage * safeSize, safeSize
        );
        long total = chaosMapper.countRules(normStatus, normDir, normFault, normCh, normPkg);
        Map<Long, String> wsMap = loadWorkstationNameMap();

        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (ChaosRuleRecord r : rows) {
            items.add(toRuleView(r, wsMap, now));
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", items);
        out.put("total", total);
        out.put("page", safePage);
        out.put("size", safeSize);
        out.put("activeRuleCount", chaosMapper.countActiveRules(now));
        out.put("globalEnabled", isGlobalEnabled());
        out.put("serverTime", now.toString());
        return out;
    }

    /** 手动停用指定规则。 */
    @Transactional
    public Map<String, Object> disableRule(Long id) {
        if (id == null) {
            throw new ChaosValidationException("CHAOS_RULE_ID_REQUIRED", "规则 ID 不能为空");
        }
        ChaosRuleRecord existing = chaosMapper.findRuleById(id);
        if (existing == null) {
            throw new ChaosValidationException("CHAOS_RULE_NOT_FOUND", "混沌规则不存在 #" + id);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        chaosMapper.disableRule(id, now);
        invalidateRuleCaches();
        ChaosRuleRecord updated = chaosMapper.findRuleById(id);
        LOGGER.info("Chaos rule #{} disabled manually", id);
        return toRuleView(updated, loadWorkstationNameMap(), now);
    }

    /** 全局一键紧急熔断：立即停用全部 ACTIVE 规则。 */
    @Transactional
    public Map<String, Object> emergencyStop() {
        LocalDateTime now = LocalDateTime.now(clock);
        chaosMapper.expireDueRules(now);
        int stopped = chaosMapper.disableAllActive(now);
        invalidateRuleCaches();
        LOGGER.warn("Chaos EMERGENCY STOP triggered! Disabled {} active rule(s).", stopped);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("stoppedCount", stopped);
        out.put("activeRuleCount", 0L);
        out.put("serverTime", now.toString());
        out.put("message", stopped > 0
            ? "已紧急熔断全部 " + stopped + " 条活跃混沌规则，流量已恢复正常"
            : "当前无活跃混沌规则");
        return out;
    }

    /** 分页查询混沌命中审计事件。 */
    public Map<String, Object> listEvents(
        Long ruleId,
        String faultType,
        String direction,
        String channelCode,
        String packageNo,
        Long messageInstanceId,
        int page,
        int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(100, size));
        String normFault = trimToNull(faultType);
        String normDir = trimToNull(direction);
        String normCh = trimToNull(channelCode);
        String normPkg = trimToNull(packageNo);

        List<ChaosEventRecord> rows = chaosMapper.findEvents(
            ruleId, normFault, normDir, normCh, normPkg, messageInstanceId, safePage * safeSize, safeSize
        );
        long total = chaosMapper.countEvents(ruleId, normFault, normDir, normCh, normPkg, messageInstanceId);
        Map<Long, String> wsMap = loadWorkstationNameMap();

        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (ChaosEventRecord e : rows) {
            items.add(toEventView(e, wsMap));
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", items);
        out.put("total", total);
        out.put("page", safePage);
        out.put("size", safeSize);
        return out;
    }

    // ==================== 实时拦截匹配与执行辅助 ====================

    /**
     * 匹配当前命中的首条上行（INBOUND）活跃混沌规则。
     *
     * <p>命中前提：全局开关开启、规则未过期、命中次数未耗尽、所有已配置的作用域维度全部匹配且报文号匹配。
     */
    public ChaosRuleRecord matchInboundRule(
        String senderChannelCode,
        Long workstationId,
        String packageNo,
        String messageCode
    ) {
        if (!isGlobalEnabled()) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<ChaosRuleRecord> active = getActiveRulesCached(DIR_INBOUND, now);
        if (active.isEmpty()) {
            return null;
        }
        for (ChaosRuleRecord rule : active) {
            if (matchesRule(rule, senderChannelCode, workstationId, packageNo, messageCode)) {
                return rule;
            }
        }
        return null;
    }

    /**
     * 匹配当前命中的所有下行（OUTBOUND）活跃混沌规则（按创建顺序返回）。
     */
    public List<ChaosRuleRecord> matchOutboundRules(
        String targetChannelCode,
        Long workstationId,
        String packageNo,
        String messageCode
    ) {
        if (!isGlobalEnabled()) {
            return Collections.emptyList();
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<ChaosRuleRecord> active = getActiveRulesCached(DIR_OUTBOUND, now);
        if (active.isEmpty()) {
            return Collections.emptyList();
        }
        List<ChaosRuleRecord> matched = new ArrayList<ChaosRuleRecord>();
        for (ChaosRuleRecord rule : active) {
            if (matchesRule(rule, targetChannelCode, workstationId, packageNo, messageCode)) {
                matched.add(rule);
            }
        }
        return matched;
    }

    private List<ChaosRuleRecord> getActiveRulesCached(String direction, LocalDateTime now) {
        AtomicReference<CachedRules> slot = DIR_INBOUND.equals(direction)
            ? inboundRulesCache
            : outboundRulesCache;
        long nowMs = System.currentTimeMillis();
        CachedRules cached = slot.get();
        List<ChaosRuleRecord> source;
        if (cached != null && nowMs - cached.loadedAtMs < ACTIVE_RULE_CACHE_TTL_MS) {
            source = cached.rules;
        } else {
            List<ChaosRuleRecord> loaded = chaosMapper.findActiveRulesByDirection(direction, now);
            source = loaded == null
                ? Collections.<ChaosRuleRecord>emptyList()
                : Collections.unmodifiableList(new ArrayList<ChaosRuleRecord>(loaded));
            slot.set(new CachedRules(source, nowMs));
        }
        if (source.isEmpty()) {
            return source;
        }
        List<ChaosRuleRecord> alive = new ArrayList<ChaosRuleRecord>(source.size());
        for (ChaosRuleRecord rule : source) {
            if (rule == null || !STATUS_ACTIVE.equals(rule.getRuleStatus())) {
                continue;
            }
            if (rule.getExpiresAt() != null && !rule.getExpiresAt().isAfter(now)) {
                continue;
            }
            int hits = rule.getHitCount() == null ? 0 : rule.getHitCount();
            int max = rule.getMaxHits() == null ? DEFAULT_MAX_HITS : rule.getMaxHits();
            if (hits >= max) {
                continue;
            }
            alive.add(rule);
        }
        return alive;
    }

    private static final class CachedRules {
        final List<ChaosRuleRecord> rules;
        final long loadedAtMs;

        CachedRules(List<ChaosRuleRecord> rules, long loadedAtMs) {
            this.rules = rules;
            this.loadedAtMs = loadedAtMs;
        }
    }

    /** 校验某条规则对给定上下文是否完全命中（所有非空作用域维度均为 AND 关系）。 */
    public boolean matchesRule(
        ChaosRuleRecord rule,
        String channelCode,
        Long workstationId,
        String packageNo,
        String messageCode
    ) {
        if (rule == null || !STATUS_ACTIVE.equals(rule.getRuleStatus())) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (rule.getExpiresAt() != null && !rule.getExpiresAt().isAfter(now)) {
            return false;
        }
        int hits = rule.getHitCount() == null ? 0 : rule.getHitCount();
        int max = rule.getMaxHits() == null ? DEFAULT_MAX_HITS : rule.getMaxHits();
        if (hits >= max) {
            return false;
        }
        if (notBlank(rule.getTargetChannelCode())) {
            if (!rule.getTargetChannelCode().trim().equals(trimToEmpty(channelCode))) {
                return false;
            }
        }
        if (rule.getTargetWorkstationId() != null) {
            if (workstationId == null || !rule.getTargetWorkstationId().equals(workstationId)) {
                return false;
            }
        }
        if (notBlank(rule.getTargetPackageNo())) {
            if (!rule.getTargetPackageNo().trim().equals(trimToEmpty(packageNo))) {
                return false;
            }
        }
        // CHANNEL_STRIKE 自免疫：突袭产生的 CCM.007 / CCM.014 不得再次触发 CHANNEL_STRIKE 规则
        if (FAULT_CHANNEL_STRIKE.equals(rule.getFaultType())
            && ("CCM.007.002".equalsIgnoreCase(trimToEmpty(messageCode))
                || "CCM.014.002".equalsIgnoreCase(trimToEmpty(messageCode)))) {
            return false;
        }
        return matchesMessagePattern(rule.getMessageCodePattern(), messageCode);
    }

    /** 原子扣减规则配额并写入 {@code sim_chaos_event} 审计留痕；若规则已过期或耗尽则返回 null。 */
    public ChaosEventRecord recordHit(
        ChaosRuleRecord rule,
        String channelCode,
        Long workstationId,
        String packageNo,
        String messageCode,
        Long messageInstanceId,
        Long outboxTaskId,
        String actionSummary
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = chaosMapper.incrementHitCount(rule.getId(), now);
        invalidateRuleCaches();
        if (updated == 0) {
            chaosMapper.expireDueRules(now);
            return null;
        }
        ChaosEventRecord event = new ChaosEventRecord();
        event.setId(sequenceSource.next("CHAOS_EVENT_ID"));
        event.setRuleId(rule.getId());
        event.setRuleName(rule.getRuleName());
        event.setDirection(rule.getDirection());
        event.setFaultType(rule.getFaultType());
        event.setChannelCode(trimToNull(channelCode));
        event.setWorkstationId(workstationId);
        event.setPackageNo(trimToNull(packageNo));
        event.setMessageCode(trimToNull(messageCode));
        event.setMessageInstanceId(messageInstanceId);
        event.setOutboxTaskId(outboxTaskId);
        event.setActionSummary(truncate(actionSummary, 500));
        event.setCreatedAt(now);
        chaosMapper.insertEvent(event);
        return event;
    }

    /** 查询指定规则在指定 Outbox 任务上已经命中的次数。 */
    public int countRuleHitsForOutbox(Long ruleId, Long outboxTaskId) {
        if (ruleId == null || outboxTaskId == null) {
            return 0;
        }
        return chaosMapper.countEventsByRuleAndOutbox(ruleId, outboxTaskId);
    }

    /** 按客户端 IP / 显式 Header 解析所属 V64 工作站 ID（用于上行按工作站隔离）。 */
    public Long resolveWorkstationIdFromCurrentRequest(String senderChannelCode) {
        if (downlinkRoutingMapper == null) {
            return null;
        }
        DevLaneContext.RequestSource source = DevLaneContext.current();
        if (source == null || source.isEmpty()) {
            return null;
        }
        List<DevWorkstationRecord> list = downlinkRoutingMapper.findAllWorkstations();
        if (list == null || list.isEmpty()) {
            return null;
        }
        String clientIp = source.getClientIp();
        String explicitOwner = source.getExplicitDevOwner();
        String normChannel = trimToEmpty(senderChannelCode);

        // 先匹配显式 Header，再匹配 IP（优先渠道精确匹配，其次 * 泛匹配）
        DevWorkstationRecord fallback = null;
        for (DevWorkstationRecord ws : list) {
            if (ws == null || ws.getEnabled() == null || ws.getEnabled() != 1) {
                continue;
            }
            boolean channelOk = "*".equals(trimToEmpty(ws.getChannelCode()))
                || normChannel.isEmpty()
                || normChannel.equals(trimToEmpty(ws.getChannelCode()));
            if (!channelOk) {
                continue;
            }
            if (!explicitOwner.isEmpty()
                && (explicitOwner.equalsIgnoreCase(trimToEmpty(ws.getDevName()))
                    || explicitOwner.equals(String.valueOf(ws.getId())))) {
                return ws.getId();
            }
            if (!clientIp.isEmpty() && clientIp.equals(DevLaneContext.normalizeIp(ws.getWorkstationIp()))) {
                if (!normChannel.isEmpty() && normChannel.equals(trimToEmpty(ws.getChannelCode()))) {
                    return ws.getId();
                }
                if (fallback == null) {
                    fallback = ws;
                }
            }
        }
        return fallback != null ? fallback.getId() : null;
    }

    /**
     * 执行 {@code CHANNEL_STRIKE} 旁路渠道突袭（下发真实 {@code CCM.007.002} 强退或 {@code CCM.014.002} 故障通知）。
     *
     * @return 人类可读的突袭结果摘要。
     */
    public String executeChannelStrike(ChaosRuleRecord rule, String targetChannelCode) {
        Map<String, Object> cfg = parseConfig(rule.getConfigJson());
        String strikeType = normalizeUpper(asString(cfg.get("strikeType"), STRIKE_CCM007));
        if (!notBlank(targetChannelCode)) {
            return "渠道突袭跳过：无法解析目标 6 位渠道号";
        }
        if (publicControlMessageService == null) {
            return "渠道突袭跳过：PublicControlMessageService 未就绪";
        }
        try {
            PublicControlMessageRequest req = new PublicControlMessageRequest();
            if (STRIKE_CCM014.equals(strikeType)) {
                req.setMessageCode("CCM.014.002");
                req.setStatusType("FA00");
                req.setNotifiedChannelCodes(Collections.singletonList(targetChannelCode));
                PublicControlExtensionRequest ext = new PublicControlExtensionRequest();
                ext.setName("CHAOS_STRIKE");
                ext.setValue("RULE_" + rule.getId());
                req.setExtensions(Collections.singletonList(ext));
                publicControlMessageService.send(req);
                return "渠道突袭已触发：下发 CCM.014.002 将渠道 " + targetChannelCode + " 置为故障状态（FA00）";
            }
            req.setMessageCode("CCM.007.002");
            req.setTargetChannelCode(targetChannelCode);
            req.setNoticeContent("混沌演练渠道突袭：强制退出登录（规则 #" + rule.getId() + "）");
            publicControlMessageService.send(req);
            return "渠道突袭已触发：下发 CCM.007.002 将渠道 " + targetChannelCode + " 会话强制置为 FORCED_OUT";
        } catch (BusinessValidationException ex) {
            LOGGER.warn("Chaos CHANNEL_STRIKE ({}) skipped for channel {}: {} - {}",
                strikeType, targetChannelCode, ex.getCode(), ex.getMessage());
            return "渠道突袭尝试执行（" + strikeType + " -> " + targetChannelCode + "），受业务前提限制未下发：" + ex.getMessage();
        } catch (Exception ex) {
            LOGGER.warn("Chaos CHANNEL_STRIKE ({}) error for channel {}: {}",
                strikeType, targetChannelCode, ex.getMessage());
            return "渠道突袭执行异常（" + strikeType + " -> " + targetChannelCode + "）：" + ex.getMessage();
        }
    }

    /** 供实景因果泳道批量拉取指定报文 ID 列表关联的混沌事件。 */
    public List<ChaosEventRecord> findEventsByMessageIds(List<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Collections.emptyList();
        }
        return chaosMapper.findEventsByMessageIds(messageIds);
    }

    /** 供实景因果泳道批量拉取指定 Outbox 任务 ID 列表关联的混沌事件。 */
    public List<ChaosEventRecord> findEventsByOutboxIds(List<Long> outboxIds) {
        if (outboxIds == null || outboxIds.isEmpty()) {
            return Collections.emptyList();
        }
        return chaosMapper.findEventsByOutboxIds(outboxIds);
    }

    /** 将混沌事件转为泳道步骤徽标 Map。 */
    public Map<String, Object> toTraceBadge(ChaosEventRecord e) {
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("eventId", e.getId());
        item.put("ruleId", e.getRuleId());
        item.put("ruleName", e.getRuleName());
        item.put("direction", e.getDirection());
        item.put("faultType", e.getFaultType());
        item.put("faultLabel", faultLabel(e.getFaultType()));
        item.put("channelCode", e.getChannelCode());
        item.put("outboxTaskId", e.getOutboxTaskId());
        item.put("actionSummary", e.getActionSummary());
        item.put("createdAt", e.getCreatedAt() != null ? e.getCreatedAt().toString() : null);
        return item;
    }

    /** 解析规则的 configJson 为可安全读取的 Map。 */
    public Map<String, Object> parseConfig(String configJson) {
        if (configJson == null || configJson.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(
                configJson,
                new TypeReference<Map<String, Object>>() { }
            );
            return parsed == null ? Collections.<String, Object>emptyMap() : parsed;
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    /** 匹配单个或多个逗号分隔的通配符报文号模式（支持 `*` 与 `?`，不区分大小写）。 */
    public boolean matchesMessagePattern(String patternText, String messageCode) {
        String raw = trimToNull(patternText);
        if (raw == null || "*".equals(raw)) {
            return true;
        }
        String target = trimToEmpty(messageCode).toUpperCase(Locale.ROOT);
        if (target.isEmpty()) {
            return false;
        }
        String[] parts = raw.split("[,;\\s]+");
        for (String part : parts) {
            String p = part.trim().toUpperCase(Locale.ROOT);
            if (p.isEmpty()) {
                continue;
            }
            if ("*".equals(p)) {
                return true;
            }
            if (wildcardMatch(p, target)) {
                return true;
            }
        }
        return false;
    }

    /** 匹配列表形式的报文号模式（供 REORDER 的 `holdMessageCodes` 使用）。 */
    public boolean matchesAnyPattern(List<String> patterns, String messageCode) {
        if (patterns == null || patterns.isEmpty()) {
            return false;
        }
        for (String p : patterns) {
            if (matchesMessagePattern(p, messageCode)) {
                return true;
            }
        }
        return false;
    }

    public static String faultLabel(String faultType) {
        return FAULT_LABELS.getOrDefault(faultType, faultType);
    }

    public int asInt(Object value, int defaultValue) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String && !((String) value).trim().isEmpty()) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    public String asString(Object value, String defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? defaultValue : s;
    }

    @SuppressWarnings("unchecked")
    public List<String> asStringList(Object value, List<String> defaultList) {
        if (value instanceof List<?>) {
            List<String> out = new ArrayList<String>();
            for (Object item : (List<Object>) value) {
                if (item != null && !String.valueOf(item).trim().isEmpty()) {
                    out.add(String.valueOf(item).trim());
                }
            }
            return out.isEmpty() ? defaultList : out;
        }
        if (value instanceof String && !((String) value).trim().isEmpty()) {
            List<String> out = new ArrayList<String>();
            for (String part : ((String) value).split("[,;\\s]+")) {
                if (!part.trim().isEmpty()) {
                    out.add(part.trim());
                }
            }
            return out.isEmpty() ? defaultList : out;
        }
        return defaultList;
    }

    // ==================== 内部校验、视图与预设模板 ====================

    private Map<String, Object> normalizeAndValidateConfig(String faultType, Map<String, Object> raw) {
        Map<String, Object> src = raw == null ? Collections.<String, Object>emptyMap() : raw;
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (FAULT_DELAY.equals(faultType)) {
            int minDelayMs = asInt(src.get("minDelayMs"), 1000);
            int maxDelayMs = asInt(src.get("maxDelayMs"), Math.max(minDelayMs, 3000));
            if (minDelayMs < 100 || maxDelayMs > 60000 || minDelayMs > maxDelayMs) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "DELAY 参数非法：需满足 100 <= minDelayMs <= maxDelayMs <= 60000"
                );
            }
            out.put("minDelayMs", minDelayMs);
            out.put("maxDelayMs", maxDelayMs);
        } else if (FAULT_REORDER.equals(faultType)) {
            List<String> holdCodes = asStringList(src.get("holdMessageCodes"), Collections.singletonList("CIM.004.*"));
            int holdMs = asInt(src.get("holdMs"), 3000);
            if (holdMs < 200 || holdMs > 60000) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "REORDER 参数非法：holdMs 需在 200 至 60000 毫秒之间"
                );
            }
            out.put("holdMessageCodes", holdCodes);
            out.put("holdMs", holdMs);
        } else if (FAULT_DUPLICATE.equals(faultType)) {
            int repeatCount = asInt(src.get("repeatCount"), 3);
            int intervalMs = asInt(src.get("intervalMs"), 200);
            if (repeatCount < 2 || repeatCount > 5) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "DUPLICATE 参数非法：repeatCount 必须在 2 至 5 次之间"
                );
            }
            if (intervalMs < 0 || intervalMs > 5000) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "DUPLICATE 参数非法：intervalMs 必须在 0 至 5000 毫秒之间"
                );
            }
            out.put("repeatCount", repeatCount);
            out.put("intervalMs", intervalMs);
        } else if (FAULT_DROP_OR_FAIL.equals(faultType)) {
            int failTimes = asInt(src.get("failTimes"), 2);
            int httpStatus = asInt(src.get("httpStatus"), 502);
            if (failTimes < 1 || failTimes > 5) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "DROP_OR_FAIL 参数非法：failTimes 必须在 1 至 5 次之间"
                );
            }
            if (!ALLOWED_FAIL_STATUSES.contains(httpStatus)) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "DROP_OR_FAIL 参数非法：httpStatus 仅支持 408 / 429 / 500 / 502 / 503 / 504"
                );
            }
            out.put("failTimes", failTimes);
            out.put("httpStatus", httpStatus);
        } else if (FAULT_CHANNEL_STRIKE.equals(faultType)) {
            String strikeType = normalizeUpper(asString(src.get("strikeType"), STRIKE_CCM007));
            if (!STRIKE_CCM007.equals(strikeType) && !STRIKE_CCM014.equals(strikeType)) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "CHANNEL_STRIKE 参数非法：strikeType 仅支持 CCM007_FORCE_LOGOUT 或 CCM014_FAULT"
                );
            }
            int afterHitCount = asInt(src.get("afterHitCount"), 1);
            if (afterHitCount < 1 || afterHitCount > 20) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "CHANNEL_STRIKE 参数非法：afterHitCount 必须在 1 至 20 之间"
                );
            }
            out.put("strikeType", strikeType);
            out.put("afterHitCount", afterHitCount);
        } else if (FAULT_GHOST_TIMEOUT.equals(faultType)) {
            int delayMs = asInt(src.get("delayMs"), 3000);
            int returnHttpStatus = asInt(src.get("returnHttpStatus"), 504);
            if (delayMs < 0 || delayMs > 30000) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "GHOST_TIMEOUT 参数非法：delayMs 必须在 0 至 30000 毫秒之间"
                );
            }
            if (!ALLOWED_GHOST_STATUSES.contains(returnHttpStatus)) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "GHOST_TIMEOUT 参数非法：returnHttpStatus 仅支持 504 / 502 / 503 / 408 / 200"
                );
            }
            out.put("delayMs", delayMs);
            out.put("returnHttpStatus", returnHttpStatus);
        } else if (FAULT_FORCE_REJECT.equals(faultType)) {
            String errorCode = asString(src.get("errorCode"), "PE000010");
            String errorMessage = asString(src.get("errorMessage"), "混沌工程注入：强制业务/协议拒收");
            String rejectMode = normalizeUpper(asString(src.get("rejectMode"), REJECT_MODE_CIM001));
            if (errorCode.length() > 32) {
                throw new ChaosValidationException("CHAOS_CONFIG_INVALID", "FORCE_REJECT 错误码长度不能超过 32 字符");
            }
            if (!REJECT_MODE_CIM001.equals(rejectMode) && !REJECT_MODE_HTTP_400.equals(rejectMode)) {
                throw new ChaosValidationException(
                    "CHAOS_CONFIG_INVALID",
                    "FORCE_REJECT rejectMode 仅支持 CIM001_REJECT 或 HTTP_400"
                );
            }
            out.put("errorCode", errorCode);
            out.put("errorMessage", truncate(errorMessage, 200));
            out.put("rejectMode", rejectMode);
        }
        return out;
    }

    private Map<String, Object> toRuleView(
        ChaosRuleRecord r,
        Map<Long, String> wsMap,
        LocalDateTime now
    ) {
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        long remainingSeconds = 0L;
        if (STATUS_ACTIVE.equals(r.getRuleStatus()) && r.getExpiresAt() != null && r.getExpiresAt().isAfter(now)) {
            remainingSeconds = Duration.between(now, r.getExpiresAt()).getSeconds();
        }
        item.put("id", r.getId());
        item.put("ruleName", r.getRuleName());
        item.put("direction", r.getDirection());
        item.put("faultType", r.getFaultType());
        item.put("faultLabel", faultLabel(r.getFaultType()));
        item.put("ruleStatus", r.getRuleStatus());
        item.put("targetChannelCode", r.getTargetChannelCode());
        item.put("targetWorkstationId", r.getTargetWorkstationId());
        item.put("targetWorkstationName", r.getTargetWorkstationId() != null ? wsMap.get(r.getTargetWorkstationId()) : null);
        item.put("targetPackageNo", r.getTargetPackageNo());
        item.put("messageCodePattern", r.getMessageCodePattern());
        item.put("config", parseConfig(r.getConfigJson()));
        item.put("configJson", r.getConfigJson());
        item.put("ttlSeconds", r.getTtlSeconds());
        item.put("remainingSeconds", remainingSeconds);
        item.put("maxHits", r.getMaxHits());
        item.put("hitCount", r.getHitCount());
        item.put("expiresAt", r.getExpiresAt() != null ? r.getExpiresAt().toString() : null);
        item.put("triggerSource", r.getTriggerSource());
        item.put("remark", r.getRemark());
        item.put("createdAt", r.getCreatedAt() != null ? r.getCreatedAt().toString() : null);
        item.put("updatedAt", r.getUpdatedAt() != null ? r.getUpdatedAt().toString() : null);
        return item;
    }

    private Map<String, Object> toEventView(ChaosEventRecord e, Map<Long, String> wsMap) {
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("id", e.getId());
        item.put("ruleId", e.getRuleId());
        item.put("ruleName", e.getRuleName());
        item.put("direction", e.getDirection());
        item.put("faultType", e.getFaultType());
        item.put("faultLabel", faultLabel(e.getFaultType()));
        item.put("channelCode", e.getChannelCode());
        item.put("workstationId", e.getWorkstationId());
        item.put("workstationName", e.getWorkstationId() != null ? wsMap.get(e.getWorkstationId()) : null);
        item.put("packageNo", e.getPackageNo());
        item.put("messageCode", e.getMessageCode());
        item.put("messageInstanceId", e.getMessageInstanceId());
        item.put("outboxTaskId", e.getOutboxTaskId());
        item.put("actionSummary", e.getActionSummary());
        item.put("createdAt", e.getCreatedAt() != null ? e.getCreatedAt().toString() : null);
        return item;
    }

    private Map<Long, String> loadWorkstationNameMap() {
        if (downlinkRoutingMapper == null) {
            return Collections.emptyMap();
        }
        List<DevWorkstationRecord> list = downlinkRoutingMapper.findAllWorkstations();
        if (list == null || list.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, String> map = new HashMap<Long, String>();
        for (DevWorkstationRecord ws : list) {
            if (ws != null && ws.getId() != null) {
                map.put(ws.getId(), ws.getDevName());
            }
        }
        return map;
    }

    private List<Map<String, Object>> buildPresets() {
        List<Map<String, Object>> presets = new ArrayList<Map<String, Object>>();
        presets.add(preset(
            "REORDER_SETTLEMENT",
            "乱序清算冲击",
            "故意扣留 CIM.004 应答 3 秒，让 CAS.001 清算通知早于业务应答到达，检验乱序容错",
            DIR_OUTBOUND,
            FAULT_REORDER,
            "CIM.004.*",
            mapOf("holdMessageCodes", Collections.singletonList("CIM.004.*"), "holdMs", 3000),
            300,
            10
        ));
        presets.add(preset(
            "DUPLICATE_STORM_3X",
            "幂等轰炸 3 连击",
            "同一 33 位 MsgId 下行报文连续投递 3 次，检验业务系统防重复入账与防重复改状态",
            DIR_OUTBOUND,
            FAULT_DUPLICATE,
            "CIM.004.*,CAS.001.*",
            mapOf("repeatCount", 3, "intervalMs", 200),
            300,
            10
        ));
        presets.add(preset(
            "GHOST_TIMEOUT_INBOUND",
            "上行假超时演练",
            "模拟器实际已完成业务落库，但延迟 3 秒返回 HTTP 504，检验外部系统幂等重发与查复补单",
            DIR_INBOUND,
            FAULT_GHOST_TIMEOUT,
            "NES.*",
            mapOf("delayMs", 3000, "returnHttpStatus", 504),
            300,
            5
        ));
        presets.add(preset(
            "FLAKY_DROP_RECOVERY",
            "下行瞬断抖动恢复",
            "前 2 次投递故意模拟 HTTP 502 触发 Outbox 退避重试，第 3 次正常放行检验最终一致性",
            DIR_OUTBOUND,
            FAULT_DROP_OR_FAIL,
            "*",
            mapOf("failTimes", 2, "httpStatus", 502),
            300,
            15
        ));
        presets.add(preset(
            "FORCE_REJECT_CODE",
            "强制异常码拒收",
            "无需改代码直接对上行报文返回指定错误码（PE000010）并下发拒绝 CIM.001，检验失败回滚",
            DIR_INBOUND,
            FAULT_FORCE_REJECT,
            "NES.*",
            mapOf("errorCode", "PE000010", "errorMessage", "混沌演练：强制注入业务拒收码 PE000010", "rejectMode", REJECT_MODE_CIM001),
            300,
            10
        ));
        presets.add(preset(
            "CHANNEL_STRIKE_LOGOUT",
            "渠道强退突袭",
            "业务下行命中后旁路下发 CCM.007.002 强制退出登录，检验重登与断点恢复机制",
            DIR_OUTBOUND,
            FAULT_CHANNEL_STRIKE,
            "*",
            mapOf("strikeType", STRIKE_CCM007, "afterHitCount", 1),
            300,
            3
        ));
        return presets;
    }

    private Map<String, Object> preset(
        String code,
        String name,
        String description,
        String direction,
        String faultType,
        String messageCodePattern,
        Map<String, Object> config,
        int ttlSeconds,
        int maxHits
    ) {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("presetCode", code);
        p.put("name", name);
        p.put("description", description);
        p.put("direction", direction);
        p.put("faultType", faultType);
        p.put("faultLabel", faultLabel(faultType));
        p.put("messageCodePattern", messageCodePattern);
        p.put("config", config);
        p.put("ttlSeconds", ttlSeconds);
        p.put("maxHits", maxHits);
        return p;
    }

    private Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return m;
    }

    private String buildDefaultRuleName(
        String faultType,
        String channel,
        Long wsId,
        String pkg
    ) {
        StringBuilder sb = new StringBuilder(faultLabel(faultType));
        if (channel != null) {
            sb.append(" · 渠道 ").append(channel);
        }
        if (wsId != null) {
            sb.append(" · 工作站 #").append(wsId);
        }
        if (pkg != null) {
            sb.append(" · 票包 ").append(pkg.length() > 12 ? pkg.substring(pkg.length() - 8) : pkg);
        }
        return sb.toString();
    }

    private String writeJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private boolean wildcardMatch(String pattern, String text) {
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '*') {
                regex.append(".*");
            } else if (c == '?') {
                regex.append('.');
            } else if ("\\.^$|()[]{}+".indexOf(c) >= 0) {
                regex.append('\\').append(c);
            } else {
                regex.append(c);
            }
        }
        regex.append('$');
        return Pattern.matches(regex.toString(), text);
    }

    private static Map<String, String> buildFaultLabels() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put(FAULT_DELAY, "下行网络延迟");
        m.put(FAULT_REORDER, "报文乱序投递");
        m.put(FAULT_DUPLICATE, "幂等重复轰炸");
        m.put(FAULT_DROP_OR_FAIL, "瞬断/抖动重试");
        m.put(FAULT_CHANNEL_STRIKE, "渠道突袭中断");
        m.put(FAULT_GHOST_TIMEOUT, "上行假超时（已落库）");
        m.put(FAULT_FORCE_REJECT, "强制业务/协议拒收");
        return m;
    }

    private static String normalizeUpper(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String t = raw.trim();
        return t.isEmpty() ? null : t;
    }

    private static String trimToEmpty(String raw) {
        return raw == null ? "" : raw.trim();
    }

    private static boolean notBlank(String raw) {
        return raw != null && !raw.trim().isEmpty();
    }

    private static String truncate(String raw, int max) {
        if (raw == null) {
            return "";
        }
        return raw.length() <= max ? raw : raw.substring(0, max);
    }
}
