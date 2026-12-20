package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkLineageRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.DownlinkRoutingMapper;
import java.net.URI;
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
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 同渠道多开发者下行染色与智能分流核心服务。
 *
 * <p>四级决策链（单条人工改派优先于以下四级）：
 * <ol>
 *   <li>票据包认领（{@code BILL_CLAIM}）：按 30 位票据包号（+ 可选渠道）路由到认领人工作站；</li>
 *   <li>业务血缘自动染色（{@code LINEAGE}）：按 {@code business_case_id} / {@code root_message_instance_id}
 *       追踪发起工作站 IP，回推到发起人工作站回调地址；</li>
 *   <li>同渠道报文/业务类型分流规则（{@code PATTERN}）：按渠道 + 报文号通配模式（同时匹配下行报文号与原报文号）
 *       + 业务类型按优先级匹配；</li>
 *   <li>渠道专属地址 / 全局默认地址 / 启动配置默认地址兜底（{@link DownlinkEndpointPolicy}）。</li>
 * </ol>
 */
@Service
public class DownlinkSmartRoutingService {
    private static final Logger LOGGER = LoggerFactory.getLogger(DownlinkSmartRoutingService.class);
    static final String KEY_SMART_ENABLED = "downlink.smart-routing.enabled";
    public static final String RULE_TYPE_PATTERN = "PATTERN";
    public static final String RULE_TYPE_BILL_CLAIM = "BILL_CLAIM";
    public static final String ALL_CHANNELS = "*";
    /** Outbox route_override_url 哨兵值：强制跳过认领/血缘/分流规则，实时解析到渠道专属或全局默认回调地址。 */
    public static final String OVERRIDE_DEFAULT_CHANNEL = "__DEFAULT_CHANNEL__";
    public static final String MATCH_TYPE_UI_DEFAULT_CHANNEL = "UI_DEFAULT_CHANNEL";

    private static final Pattern CHANNEL_PATTERN = Pattern.compile("^[0-9]{6}$");
    private static final Pattern PACKAGE_NO_PATTERN = Pattern.compile("^[0-9]{10,40}$");
    private static final String BROADCAST_CHANNEL = "999999";
    private static final Set<String> RECEIPT_CONFIRMATION_CODES = new HashSet<String>(Arrays.asList(
        "CIM.001.002",
        "CES.010.002",
        "CCM.006.002",
        "PKM.002.001",
        "MEM.009.001",
        "MEM.012.001"
    ));
    private static final Map<String, Set<String>> BUSINESS_TYPE_ALIASES = buildBusinessTypeAliases();
    private static final Map<String, String> BUSINESS_TYPE_CODE_PATTERNS = buildBusinessTypeCodePatterns();

    private final DownlinkRoutingMapper routingMapper;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final RuntimeParameterStore parameterStore;
    private final SequenceSource sequenceSource;
    private final BusinessSubjectMapper subjectMapper;
    private final SimulatorProperties properties;

    public DownlinkSmartRoutingService(
        DownlinkRoutingMapper routingMapper,
        DownlinkEndpointPolicy endpointPolicy,
        RuntimeParameterStore parameterStore,
        SequenceSource sequenceSource,
        BusinessSubjectMapper subjectMapper,
        SimulatorProperties properties
    ) {
        this.routingMapper = routingMapper;
        this.endpointPolicy = endpointPolicy;
        this.parameterStore = parameterStore;
        this.sequenceSource = sequenceSource;
        this.subjectMapper = subjectMapper;
        this.properties = properties;
    }

    public boolean isSmartRoutingEnabled() {
        String raw = parameterStore.find(KEY_SMART_ENABLED);
        if (raw == null || raw.trim().isEmpty()) {
            return true;
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        return !"false".equals(trimmed) && !"0".equals(trimmed) && !"off".equals(trimmed);
    }

    public Map<String, Object> setSmartRoutingEnabled(boolean enabled) {
        parameterStore.put(KEY_SMART_ENABLED, enabled ? "true" : "false");
        return snapshot("");
    }

    public Map<String, Object> snapshot(String currentClientIp) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("smartRoutingEnabled", isSmartRoutingEnabled());
        out.put("currentClientIp", DevLaneContext.normalizeIp(currentClientIp));
        out.put("workstations", routingMapper.findAllWorkstations());
        out.put("patternRules", routingMapper.findAllRules(RULE_TYPE_PATTERN));
        out.put("billClaims", routingMapper.findAllRules(RULE_TYPE_BILL_CLAIM));
        out.put("recentLineages", routingMapper.findRecentLineages(40));
        return out;
    }

    // ==================== 工作站名片 ====================

    @Transactional
    public DevWorkstationRecord saveWorkstation(
        Long id,
        String devName,
        String workstationIp,
        String channelCode,
        String callbackUrl,
        Boolean lineageEnabled,
        Boolean enabled,
        String remark
    ) {
        String cleanName = requireText(devName, "WORKSTATION_NAME_REQUIRED", "请填写开发者姓名或工作站名称", 64);
        String cleanIp = DevLaneContext.normalizeIp(workstationIp);
        if (cleanIp.length() > 64) {
            throw new BusinessValidationException("WORKSTATION_IP_INVALID", "工作站 IP 长度不能超过 64 字符");
        }
        String cleanChannel = normalizeChannelOrWildcard(channelCode);
        String cleanUrl = normalizeRequiredUrl(callbackUrl);
        int lineageFlag = lineageEnabled == null || lineageEnabled ? 1 : 0;
        int enabledFlag = enabled == null || enabled ? 1 : 0;
        String cleanRemark = trimOrNull(remark, 200);

        DevWorkstationRecord record;
        if (id != null) {
            record = routingMapper.findWorkstationById(id);
            if (record == null) {
                throw new BusinessValidationException("WORKSTATION_NOT_FOUND", "工作站名片不存在 #" + id);
            }
            record.setDevName(cleanName);
            record.setWorkstationIp(cleanIp.isEmpty() ? null : cleanIp);
            record.setChannelCode(cleanChannel);
            record.setCallbackUrl(cleanUrl);
            record.setLineageEnabled(lineageFlag);
            record.setEnabled(enabledFlag);
            record.setRemark(cleanRemark);
            routingMapper.updateWorkstation(record);
            return routingMapper.findWorkstationById(id);
        }

        record = new DevWorkstationRecord();
        record.setId(sequenceSource.next("DEV_WORKSTATION_ID"));
        record.setDevName(cleanName);
        record.setWorkstationIp(cleanIp.isEmpty() ? null : cleanIp);
        record.setChannelCode(cleanChannel);
        record.setCallbackUrl(cleanUrl);
        record.setLineageEnabled(lineageFlag);
        record.setEnabled(enabledFlag);
        record.setRemark(cleanRemark);
        routingMapper.insertWorkstation(record);
        return routingMapper.findWorkstationById(record.getId());
    }

    @Transactional
    public void deleteWorkstation(Long id) {
        if (id == null) {
            return;
        }
        routingMapper.deleteLineagesByWorkstation(id);
        routingMapper.deleteRulesByWorkstation(id);
        routingMapper.deleteWorkstation(id);
    }

    // ==================== 报文/业务类型分流规则 ====================

    @Transactional
    public DownlinkRouteRuleRecord savePatternRule(
        Long id,
        String ruleName,
        String channelCode,
        String messageCodePattern,
        String businessType,
        Long workstationId,
        String overrideEndpointUrl,
        Integer priority,
        Boolean enabled,
        String remark
    ) {
        String cleanChannel = normalizeChannelOrWildcard(channelCode);
        String cleanPattern = trimOrNull(messageCodePattern, 120);
        String cleanBusi = trimOrNull(businessType, 64);
        if (cleanPattern == null && cleanBusi == null) {
            throw new BusinessValidationException(
                "ROUTE_RULE_CONDITION_REQUIRED",
                "报文号模式与业务类型不能同时为空，请至少指定一项分流条件"
            );
        }
        String cleanOverrideUrl = normalizeOptionalUrl(overrideEndpointUrl);
        DevWorkstationRecord ws = resolveTargetWorkstation(workstationId, cleanOverrideUrl);
        cleanChannel = alignChannelWithWorkstation(cleanChannel, ws);
        String autoName = (ruleName != null && !ruleName.trim().isEmpty())
            ? ruleName.trim()
            : buildDefaultPatternRuleName(cleanChannel, cleanBusi, cleanPattern, ws);
        if (autoName.length() > 100) {
            autoName = autoName.substring(0, 100);
        }
        int safePriority = priority == null ? 100 : Math.max(1, Math.min(9999, priority));
        int enabledFlag = enabled == null || enabled ? 1 : 0;
        String cleanRemark = trimOrNull(remark, 200);

        DownlinkRouteRuleRecord record;
        if (id != null) {
            record = routingMapper.findRuleById(id);
            if (record == null || !RULE_TYPE_PATTERN.equals(record.getRuleType())) {
                throw new BusinessValidationException("ROUTE_RULE_NOT_FOUND", "分流规则不存在 #" + id);
            }
            record.setRuleName(autoName);
            record.setChannelCode(cleanChannel);
            record.setMessageCodePattern(cleanPattern);
            record.setBusinessType(cleanBusi);
            record.setWorkstationId(workstationId);
            record.setOverrideEndpointUrl(cleanOverrideUrl.isEmpty() ? null : cleanOverrideUrl);
            record.setPriority(safePriority);
            record.setEnabled(enabledFlag);
            record.setRemark(cleanRemark);
            routingMapper.updateRule(record);
            return routingMapper.findRuleById(id);
        }

        record = new DownlinkRouteRuleRecord();
        record.setId(sequenceSource.next("DOWNLINK_ROUTE_RULE_ID"));
        record.setRuleType(RULE_TYPE_PATTERN);
        record.setRuleName(autoName);
        record.setChannelCode(cleanChannel);
        record.setPackageNo(null);
        record.setMessageCodePattern(cleanPattern);
        record.setBusinessType(cleanBusi);
        record.setWorkstationId(workstationId);
        record.setOverrideEndpointUrl(cleanOverrideUrl.isEmpty() ? null : cleanOverrideUrl);
        record.setPriority(safePriority);
        record.setEnabled(enabledFlag);
        record.setRemark(cleanRemark);
        routingMapper.insertRule(record);
        return routingMapper.findRuleById(record.getId());
    }

    // ==================== 票据包认领 ====================

    @Transactional
    public DownlinkRouteRuleRecord claimBillPackage(
        String packageNo,
        String channelCode,
        Long workstationId,
        String overrideEndpointUrl,
        String remark
    ) {
        String cleanPackageNo = packageNo == null ? "" : packageNo.trim();
        if (!PACKAGE_NO_PATTERN.matcher(cleanPackageNo).matches()) {
            throw new BusinessValidationException(
                "CLAIM_PACKAGE_INVALID",
                "票据包号格式无效，请输入完整数字票据包号"
            );
        }
        String cleanChannel = normalizeChannelOrWildcard(channelCode);
        String cleanOverrideUrl = normalizeOptionalUrl(overrideEndpointUrl);
        DevWorkstationRecord ws = resolveTargetWorkstation(workstationId, cleanOverrideUrl);
        cleanChannel = alignChannelWithWorkstation(cleanChannel, ws);
        String tail = cleanPackageNo.length() > 8
            ? cleanPackageNo.substring(cleanPackageNo.length() - 8)
            : cleanPackageNo;
        String targetLabel = ws != null ? ws.getDevName() : cleanOverrideUrl;
        String ruleName = "认领包尾 " + tail + " → " + targetLabel;
        if (ruleName.length() > 100) {
            ruleName = ruleName.substring(0, 100);
        }
        String cleanRemark = trimOrNull(remark, 200);

        DownlinkRouteRuleRecord existing = routingMapper.findBillClaimByPackageAndChannel(
            cleanPackageNo,
            cleanChannel
        );
        if (existing != null) {
            existing.setRuleName(ruleName);
            existing.setWorkstationId(workstationId);
            existing.setOverrideEndpointUrl(cleanOverrideUrl.isEmpty() ? null : cleanOverrideUrl);
            existing.setEnabled(1);
            existing.setRemark(cleanRemark);
            routingMapper.updateRule(existing);
            return routingMapper.findRuleById(existing.getId());
        }

        DownlinkRouteRuleRecord record = new DownlinkRouteRuleRecord();
        record.setId(sequenceSource.next("DOWNLINK_ROUTE_RULE_ID"));
        record.setRuleType(RULE_TYPE_BILL_CLAIM);
        record.setRuleName(ruleName);
        record.setChannelCode(cleanChannel);
        record.setPackageNo(cleanPackageNo);
        record.setMessageCodePattern(null);
        record.setBusinessType(null);
        record.setWorkstationId(workstationId);
        record.setOverrideEndpointUrl(cleanOverrideUrl.isEmpty() ? null : cleanOverrideUrl);
        record.setPriority(10);
        record.setEnabled(1);
        record.setRemark(cleanRemark);
        routingMapper.insertRule(record);
        return routingMapper.findRuleById(record.getId());
    }

    public List<DownlinkRouteRuleRecord> findBillClaims(String packageNo) {
        String clean = packageNo == null ? "" : packageNo.trim();
        if (clean.isEmpty()) {
            return Collections.emptyList();
        }
        return routingMapper.findBillClaimsByPackageNo(clean);
    }

    @Transactional
    public void deleteRule(Long id) {
        if (id != null) {
            routingMapper.deleteRule(id);
        }
    }

    @Transactional
    public DownlinkRouteRuleRecord toggleRule(Long id, boolean enabled) {
        DownlinkRouteRuleRecord existing = routingMapper.findRuleById(id);
        if (existing == null) {
            throw new BusinessValidationException("ROUTE_RULE_NOT_FOUND", "分流规则不存在 #" + id);
        }
        existing.setEnabled(enabled ? 1 : 0);
        routingMapper.updateRule(existing);
        return routingMapper.findRuleById(id);
    }

    @Transactional
    public void deleteLineage(Long id) {
        if (id != null) {
            routingMapper.deleteLineage(id);
        }
    }

    @Transactional
    public void clearAllLineages() {
        routingMapper.clearAllLineages();
    }

    // ==================== 血缘自动染色捕获 ====================

    /**
     * 在入站报文处理完成后自动捕获当前请求工作站与业务案例/根报文的血缘关系。
     * 不抛出异常，避免非核心路由留痕影响主业务。
     */
    public void captureLineage(
        Long businessCaseId,
        Long rootMessageInstanceId,
        String sourceChannelCode,
        String sourceMessageCode,
        String businessPackageNo
    ) {
        try {
            if (!isSmartRoutingEnabled() || DevLaneContext.isForceDefaultChannel()) {
                return;
            }
            if (businessCaseId == null && rootMessageInstanceId == null) {
                return;
            }
            DevLaneContext.RequestSource source = DevLaneContext.current();
            if (source == null || source.isEmpty()) {
                return;
            }
            String cleanSourceChannel = normalizeChannelCode(sourceChannelCode);
            if (BROADCAST_CHANNEL.equals(cleanSourceChannel)) {
                return;
            }
            DevWorkstationRecord workstation = matchActiveLineageWorkstation(source, cleanSourceChannel);
            if (workstation == null) {
                return;
            }
            if (businessCaseId != null) {
                if (!cleanSourceChannel.isEmpty()) {
                    if (routingMapper.findLineageByCaseIdAndChannel(businessCaseId, cleanSourceChannel) != null) {
                        return;
                    }
                } else if (routingMapper.findLineageByCaseId(businessCaseId) != null) {
                    return;
                }
            }
            if (businessCaseId == null && rootMessageInstanceId != null) {
                if (!cleanSourceChannel.isEmpty()) {
                    if (routingMapper.findLineageByRootMessageIdAndChannel(rootMessageInstanceId, cleanSourceChannel) != null) {
                        return;
                    }
                } else if (routingMapper.findLineageByRootMessageId(rootMessageInstanceId) != null) {
                    return;
                }
            }
            DownlinkLineageRecord lineage = new DownlinkLineageRecord();
            lineage.setId(sequenceSource.next("DOWNLINK_LINEAGE_ID"));
            lineage.setBusinessCaseId(businessCaseId);
            lineage.setRootMessageInstanceId(rootMessageInstanceId);
            lineage.setWorkstationId(workstation.getId());
            lineage.setSourceIp(
                source.getClientIp().isEmpty()
                    ? (workstation.getWorkstationIp() == null ? "HEADER" : workstation.getWorkstationIp())
                    : source.getClientIp()
            );
            lineage.setSourceChannelCode(cleanSourceChannel.isEmpty() ? null : cleanSourceChannel);
            lineage.setSourceMessageCode(trimOrNull(sourceMessageCode, 32));
            lineage.setBusinessPackageNo(trimOrNull(businessPackageNo, 40));
            routingMapper.insertLineage(lineage);
        } catch (Exception exception) {
            LOGGER.debug("Skip downlink lineage capture due to non-fatal error: {}", exception.getMessage());
        }
    }

    /**
     * 为后续接力入站请求（如 CIM.004 签收、CES.011 交易应答、CIM.002 撤销）单独留存请求级血缘，
     * 使同渠道协作者发起的后续操作其受理确认（CIM.001/CES.010）精准回推给实际触发人，同时不覆盖原业务案例级血缘。
     */
    public void captureRequestLineage(
        Long triggerMessageInstanceId,
        String sourceChannelCode,
        String sourceMessageCode,
        String businessPackageNo
    ) {
        if (triggerMessageInstanceId == null) {
            return;
        }
        captureLineage(null, triggerMessageInstanceId, sourceChannelCode, sourceMessageCode, businessPackageNo);
    }

    public void captureOutboxLineage(MessageRecord message) {
        if (message == null) {
            return;
        }
        Long rootId = message.getRootMessageId() != null ? message.getRootMessageId() : message.getId();
        captureLineage(
            message.getBusinessCaseId(),
            rootId,
            message.getSenderChannelCode(),
            message.getMessageCode(),
            message.getBusinessPackageNo()
        );
    }

    private DevWorkstationRecord matchActiveLineageWorkstation(
        DevLaneContext.RequestSource source,
        String sourceChannel
    ) {
        List<DevWorkstationRecord> candidates = new ArrayList<DevWorkstationRecord>();
        if (!source.getExplicitDevOwner().isEmpty()) {
            candidates.addAll(routingMapper.findEnabledWorkstationsByDevName(source.getExplicitDevOwner()));
            if (candidates.isEmpty()) {
                candidates.addAll(routingMapper.findEnabledWorkstationsByIp(source.getExplicitDevOwner()));
            }
        }
        if (candidates.isEmpty() && !source.getClientIp().isEmpty()) {
            candidates.addAll(routingMapper.findEnabledWorkstationsByIp(source.getClientIp()));
        }
        DevWorkstationRecord wildcardMatch = null;
        for (DevWorkstationRecord ws : candidates) {
            if (ws == null || !Integer.valueOf(1).equals(ws.getEnabled())
                || !Integer.valueOf(1).equals(ws.getLineageEnabled())) {
                continue;
            }
            if (ws.getCallbackUrl() == null || ws.getCallbackUrl().trim().isEmpty()) {
                continue;
            }
            String wsChannel = ws.getChannelCode() == null ? ALL_CHANNELS : ws.getChannelCode().trim();
            if (!sourceChannel.isEmpty() && sourceChannel.equals(wsChannel)) {
                return ws;
            }
            if (ALL_CHANNELS.equals(wsChannel) && wildcardMatch == null) {
                wildcardMatch = ws;
            }
        }
        // 当从模拟器页面发起（sourceChannel 为 000000 或内部虚拟渠道）时，若该 IP 仅绑定了一个具体渠道名片也允许染色
        if (wildcardMatch == null && (sourceChannel.isEmpty() || "000000".equals(sourceChannel)
            || properties.isInternalSimulatedTarget(sourceChannel))) {
            for (DevWorkstationRecord ws : candidates) {
                if (ws != null && Integer.valueOf(1).equals(ws.getEnabled())
                    && Integer.valueOf(1).equals(ws.getLineageEnabled())
                    && ws.getCallbackUrl() != null && !ws.getCallbackUrl().trim().isEmpty()) {
                    return ws;
                }
            }
        }
        return wildcardMatch;
    }

    // ==================== 四级智能路由解析 ====================

    public ResolvedRoute resolveRoute(RouteContext ctx) {
        String routingChannel = resolveSixDigitChannel(ctx.getRoutingTarget());
        String manualUrl = ctx.getManualOverrideUrl() == null ? "" : ctx.getManualOverrideUrl().trim();
        if (OVERRIDE_DEFAULT_CHANNEL.equals(manualUrl)) {
            return resolveDefaultChannelRoute(routingChannel, ctx.getRoutingTarget(), true);
        }
        if (!manualUrl.isEmpty()) {
            return new ResolvedRoute(
                manualUrl,
                "MANUAL_OVERRIDE",
                "✋ 人工改派 → " + abbreviateHost(manualUrl),
                null,
                null,
                null
            );
        }

        if (isSmartRoutingEnabled()) {
            // 第 1 级：票据包认领
            ResolvedRoute claimMatch = matchBillClaim(ctx.getPackageNo(), routingChannel);
            if (claimMatch != null) {
                return claimMatch;
            }
            // 第 2 级：血缘自动染色（全市场 999999 广播不参与单人血缘染色，防止劫持其他外部渠道副本）
            if (!ctx.isBroadcast()) {
                ResolvedRoute lineageMatch = matchLineage(
                    ctx.getBusinessCaseId(),
                    ctx.getRootMessageInstanceId(),
                    ctx.getParentMessageInstanceId(),
                    ctx.getMessageCode(),
                    routingChannel
                );
                if (lineageMatch != null) {
                    return lineageMatch;
                }
            }
            // 第 3 级：同渠道报文/业务类型分流规则
            ResolvedRoute patternMatch = matchPatternRule(
                routingChannel,
                ctx.getMessageCode(),
                ctx.getOriginalMessageCode(),
                ctx.getBusinessType()
            );
            if (patternMatch != null) {
                return patternMatch;
            }
        }

        // 第 4 级：现有渠道专属 / 全局默认 / 启动配置兜底
        return resolveDefaultChannelRoute(routingChannel, ctx.getRoutingTarget(), false);
    }

    private ResolvedRoute resolveDefaultChannelRoute(
        String routingChannel,
        String routingTarget,
        boolean uiForced
    ) {
        String fallbackUrl = endpointPolicy.resolveEndpoint(routingTarget);
        if (fallbackUrl == null || fallbackUrl.trim().isEmpty()) {
            return new ResolvedRoute("", "NONE", "未配置回调地址", null, null, null);
        }
        String normalizedFallback = fallbackUrl.trim();
        Map<String, String> channelOverrides = endpointPolicy.channelEndpoints();
        boolean hasChannelOverride = !routingChannel.isEmpty() && channelOverrides.containsKey(routingChannel);
        if (uiForced) {
            String label = hasChannelOverride
                ? "🌐 页面指定默认渠道 (" + routingChannel + ")"
                : "🌐 页面指定全局默认";
            return new ResolvedRoute(
                normalizedFallback,
                MATCH_TYPE_UI_DEFAULT_CHANNEL,
                label,
                null,
                null,
                null
            );
        }
        if (hasChannelOverride) {
            return new ResolvedRoute(
                normalizedFallback,
                "CHANNEL_DEFAULT",
                "🌐 渠道专属 (" + routingChannel + ")",
                null,
                null,
                null
            );
        }
        return new ResolvedRoute(
            normalizedFallback,
            "GLOBAL_DEFAULT",
            "🌐 全局默认回调",
            null,
            null,
            null
        );
    }

    public Map<String, Object> dryRun(
        String channelCode,
        String messageCode,
        String originalMessageCode,
        String businessType,
        String packageNo,
        Long businessCaseId
    ) {
        RouteContext ctx = new RouteContext();
        ctx.setRoutingTarget(channelCode);
        ctx.setMessageCode(messageCode);
        ctx.setOriginalMessageCode(originalMessageCode);
        ctx.setBusinessType(businessType);
        ctx.setPackageNo(packageNo);
        ctx.setBusinessCaseId(businessCaseId);
        ResolvedRoute resolved = resolveRoute(ctx);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("smartRoutingEnabled", isSmartRoutingEnabled());
        out.put("resolvedChannel", resolveSixDigitChannel(channelCode));
        out.put("endpointUrl", resolved.getEndpointUrl());
        out.put("matchType", resolved.getMatchType());
        out.put("matchLabel", resolved.getMatchLabel());
        out.put("workstationId", resolved.getWorkstationId());
        out.put("workstationName", resolved.getWorkstationName());
        out.put("ruleId", resolved.getRuleId());
        return out;
    }

    private ResolvedRoute matchBillClaim(String packageNo, String routingChannel) {
        String cleanPkg = packageNo == null ? "" : packageNo.trim();
        if (cleanPkg.isEmpty()) {
            return null;
        }
        List<DownlinkRouteRuleRecord> claims = routingMapper.findBillClaimsByPackageNo(cleanPkg);
        if (claims == null || claims.isEmpty()) {
            return null;
        }
        DownlinkRouteRuleRecord wildcardCandidate = null;
        for (DownlinkRouteRuleRecord rule : claims) {
            if (!Integer.valueOf(1).equals(rule.getEnabled())) {
                continue;
            }
            if (!isWorkstationChannelCompatible(rule, routingChannel)) {
                continue;
            }
            String url = resolveRuleEndpointUrl(rule);
            if (url.isEmpty()) {
                continue;
            }
            String ruleChannel = rule.getChannelCode() == null ? ALL_CHANNELS : rule.getChannelCode().trim();
            if (!routingChannel.isEmpty() && routingChannel.equals(ruleChannel)) {
                return buildBillClaimRoute(rule, url, cleanPkg);
            }
            if (ALL_CHANNELS.equals(ruleChannel) && wildcardCandidate == null) {
                wildcardCandidate = rule;
            }
        }
        if (wildcardCandidate != null) {
            return buildBillClaimRoute(
                wildcardCandidate,
                resolveRuleEndpointUrl(wildcardCandidate),
                cleanPkg
            );
        }
        return null;
    }

    private ResolvedRoute buildBillClaimRoute(
        DownlinkRouteRuleRecord rule,
        String url,
        String packageNo
    ) {
        String tail = packageNo.length() > 6
            ? packageNo.substring(packageNo.length() - 6)
            : packageNo;
        String targetName = rule.getWorkstationName() != null && !rule.getWorkstationName().isEmpty()
            ? rule.getWorkstationName()
            : abbreviateHost(url);
        return new ResolvedRoute(
            url,
            "BILL_CLAIM",
            "📌 票据认领 → " + targetName + " (包尾 " + tail + ")",
            rule.getWorkstationId(),
            rule.getWorkstationName(),
            rule.getId()
        );
    }

    private ResolvedRoute matchLineage(
        Long businessCaseId,
        Long rootMessageInstanceId,
        Long parentMessageInstanceId,
        String messageCode,
        String routingChannel
    ) {
        DownlinkLineageRecord lineage = null;
        if (isReceiptConfirmation(messageCode)
            && parentMessageInstanceId != null
            && !parentMessageInstanceId.equals(rootMessageInstanceId)) {
            lineage = selectCompatibleLineage(
                routingMapper.findLineagesByRootMessageId(parentMessageInstanceId),
                routingChannel
            );
        }
        if (lineage == null && businessCaseId != null) {
            lineage = selectCompatibleLineage(
                routingMapper.findLineagesByCaseId(businessCaseId),
                routingChannel
            );
        }
        if (lineage == null && rootMessageInstanceId != null) {
            lineage = selectCompatibleLineage(
                routingMapper.findLineagesByRootMessageId(rootMessageInstanceId),
                routingChannel
            );
        }
        if (lineage == null) {
            return null;
        }
        String url = lineage.getWorkstationCallbackUrl().trim();
        String devName = lineage.getWorkstationName() == null
            ? lineage.getSourceIp()
            : lineage.getWorkstationName();
        String ref = lineage.getBusinessCaseId() != null
            ? "Case #" + lineage.getBusinessCaseId()
            : "Msg #" + lineage.getRootMessageInstanceId();
        return new ResolvedRoute(
            url,
            "LINEAGE",
            "🎯 血缘染色 → " + devName + " (" + lineage.getSourceIp() + " · " + ref + ")",
            lineage.getWorkstationId(),
            lineage.getWorkstationName(),
            null
        );
    }

    private DownlinkLineageRecord selectCompatibleLineage(
        List<DownlinkLineageRecord> candidates,
        String routingChannel
    ) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        DownlinkLineageRecord fallback = null;
        for (DownlinkLineageRecord lineage : candidates) {
            if (!isLineageCompatible(lineage, routingChannel)) {
                continue;
            }
            String sourceChannel = lineage.getSourceChannelCode() == null
                ? ""
                : lineage.getSourceChannelCode().trim();
            if (!routingChannel.isEmpty() && routingChannel.equals(sourceChannel)) {
                return lineage;
            }
            if (fallback == null) {
                fallback = lineage;
            }
        }
        return fallback;
    }

    private boolean isLineageCompatible(DownlinkLineageRecord lineage, String routingChannel) {
        if (lineage == null) {
            return false;
        }
        if (!Integer.valueOf(1).equals(lineage.getWorkstationEnabled())
            || !Integer.valueOf(1).equals(lineage.getWorkstationLineageEnabled())) {
            return false;
        }
        String url = lineage.getWorkstationCallbackUrl() == null
            ? ""
            : lineage.getWorkstationCallbackUrl().trim();
        if (url.isEmpty()) {
            return false;
        }
        String wsChannel = lineage.getWorkstationChannelCode() == null
            ? ALL_CHANNELS
            : lineage.getWorkstationChannelCode().trim();
        String sourceChannel = lineage.getSourceChannelCode() == null
            ? ""
            : lineage.getSourceChannelCode().trim();
        if (!routingChannel.isEmpty()) {
            if (BROADCAST_CHANNEL.equals(routingChannel)) {
                return false;
            }
            if (!ALL_CHANNELS.equals(wsChannel) && !wsChannel.equals(routingChannel)) {
                return false;
            }
            if (!sourceChannel.isEmpty()
                && !"000000".equals(sourceChannel)
                && !properties.isInternalSimulatedTarget(sourceChannel)
                && !sourceChannel.equals(routingChannel)) {
                // 任何由某外部渠道触发的血缘，只允许染色该来源外部渠道的下行，杜绝劫持对手外部渠道
                return false;
            }
        }
        return true;
    }

    private boolean isReceiptConfirmation(String messageCode) {
        return messageCode != null && RECEIPT_CONFIRMATION_CODES.contains(messageCode.trim().toUpperCase(Locale.ROOT));
    }

    private ResolvedRoute matchPatternRule(
        String routingChannel,
        String messageCode,
        String originalMessageCode,
        String businessType
    ) {
        List<DownlinkRouteRuleRecord> rules = routingMapper.findEnabledRulesByType(RULE_TYPE_PATTERN);
        if (rules == null || rules.isEmpty()) {
            return null;
        }
        for (DownlinkRouteRuleRecord rule : rules) {
            if (!isWorkstationChannelCompatible(rule, routingChannel)) {
                continue;
            }
            String url = resolveRuleEndpointUrl(rule);
            if (url.isEmpty()) {
                continue;
            }
            String ruleChannel = rule.getChannelCode() == null ? ALL_CHANNELS : rule.getChannelCode().trim();
            if (!ALL_CHANNELS.equals(ruleChannel) && !ruleChannel.equals(routingChannel)) {
                continue;
            }
            if (rule.getBusinessType() != null && !rule.getBusinessType().trim().isEmpty()) {
                if (!matchesBusinessType(
                    rule.getBusinessType().trim(),
                    businessType,
                    messageCode,
                    originalMessageCode
                )) {
                    continue;
                }
            }
            if (rule.getMessageCodePattern() != null && !rule.getMessageCodePattern().trim().isEmpty()) {
                if (!matchesAnyPattern(rule.getMessageCodePattern().trim(), messageCode, originalMessageCode)) {
                    continue;
                }
            }
            String targetName = rule.getWorkstationName() != null && !rule.getWorkstationName().isEmpty()
                ? rule.getWorkstationName()
                : abbreviateHost(url);
            String cond = buildConditionTag(rule);
            return new ResolvedRoute(
                url,
                "RULE_PATTERN",
                "🧭 规则分流 → " + targetName + " (" + cond + ")",
                rule.getWorkstationId(),
                rule.getWorkstationName(),
                rule.getId()
            );
        }
        return null;
    }

    /**
     * 判断指定目标渠道在当前智能路由配置下是否存在可用回调地址（用于前置端点门禁兼容 L1-L3 智能路由）。
     */
    public boolean hasSmartEndpointFor(String targetCode) {
        if (!isSmartRoutingEnabled() || DevLaneContext.isForceDefaultChannel()) {
            return false;
        }
        String routingChannel = resolveSixDigitChannel(targetCode);
        DevLaneContext.RequestSource source = DevLaneContext.current();
        if (source != null && !source.isEmpty()) {
            DevWorkstationRecord ws = matchActiveLineageWorkstation(source, routingChannel);
            if (ws != null) {
                String wsChannel = ws.getChannelCode() == null ? ALL_CHANNELS : ws.getChannelCode().trim();
                if (routingChannel.isEmpty() || ALL_CHANNELS.equals(wsChannel) || wsChannel.equals(routingChannel)) {
                    return true;
                }
            }
        }
        List<DownlinkRouteRuleRecord> rules = routingMapper.findEnabledRulesByType(RULE_TYPE_PATTERN);
        if (rules != null) {
            for (DownlinkRouteRuleRecord rule : rules) {
                if (!isWorkstationChannelCompatible(rule, routingChannel)) {
                    continue;
                }
                if (resolveRuleEndpointUrl(rule).isEmpty()) {
                    continue;
                }
                String ruleChannel = rule.getChannelCode() == null ? ALL_CHANNELS : rule.getChannelCode().trim();
                if (ALL_CHANNELS.equals(ruleChannel) || (!routingChannel.isEmpty() && ruleChannel.equals(routingChannel))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 判断当前智能路由是否配置了至少一条可用的工作站或分流规则。
     */
    public boolean hasAnySmartEndpointConfigured() {
        if (!isSmartRoutingEnabled() || DevLaneContext.isForceDefaultChannel()) {
            return false;
        }
        DevLaneContext.RequestSource source = DevLaneContext.current();
        if (source != null && !source.isEmpty() && matchActiveLineageWorkstation(source, "") != null) {
            return true;
        }
        List<DownlinkRouteRuleRecord> rules = routingMapper.findEnabledRulesByType(RULE_TYPE_PATTERN);
        if (rules != null) {
            for (DownlinkRouteRuleRecord rule : rules) {
                if (!resolveRuleEndpointUrl(rule).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 解析 999999 全市场广播扇出时指定渠道命中的 L3 规则回调地址（不触发 L2 血缘，避免单人劫持广播）。
     */
    public String resolveBroadcastPatternEndpoint(String channelCode, String messageCode) {
        if (!isSmartRoutingEnabled() || DevLaneContext.isForceDefaultChannel()) {
            return "";
        }
        String routingChannel = resolveSixDigitChannel(channelCode);
        ResolvedRoute pattern = matchPatternRule(routingChannel, messageCode, null, null);
        return pattern == null ? "" : pattern.getEndpointUrl();
    }

    private boolean isWorkstationChannelCompatible(DownlinkRouteRuleRecord rule, String routingChannel) {
        if (rule == null || routingChannel == null || routingChannel.isEmpty()) {
            return true;
        }
        if (rule.getWorkstationId() != null
            && Integer.valueOf(1).equals(rule.getWorkstationEnabled())
            && rule.getWorkstationCallbackUrl() != null
            && !rule.getWorkstationCallbackUrl().trim().isEmpty()) {
            String wsChannel = rule.getWorkstationChannelCode() == null
                ? ALL_CHANNELS
                : rule.getWorkstationChannelCode().trim();
            if (!ALL_CHANNELS.equals(wsChannel) && !wsChannel.equals(routingChannel)) {
                return false;
            }
        }
        return true;
    }

    private String alignChannelWithWorkstation(String cleanChannel, DevWorkstationRecord ws) {
        if (ws == null) {
            return cleanChannel;
        }
        String wsChannel = ws.getChannelCode() == null ? ALL_CHANNELS : ws.getChannelCode().trim();
        if (ALL_CHANNELS.equals(wsChannel)) {
            return cleanChannel;
        }
        if (ALL_CHANNELS.equals(cleanChannel)) {
            return wsChannel;
        }
        if (!wsChannel.equals(cleanChannel)) {
            throw new BusinessValidationException(
                "ROUTE_WORKSTATION_CHANNEL_MISMATCH",
                "所选工作站「" + ws.getDevName() + "」仅绑定渠道 " + wsChannel + "，不能配置到其他渠道 " + cleanChannel
            );
        }
        return cleanChannel;
    }

    private String resolveRuleEndpointUrl(DownlinkRouteRuleRecord rule) {
        if (rule.getWorkstationId() != null) {
            if (Integer.valueOf(1).equals(rule.getWorkstationEnabled())
                && rule.getWorkstationCallbackUrl() != null
                && !rule.getWorkstationCallbackUrl().trim().isEmpty()) {
                return rule.getWorkstationCallbackUrl().trim();
            }
            // 工作站被禁用时，若规则本身没有备选覆盖地址则该规则不生效
        }
        return rule.getOverrideEndpointUrl() == null ? "" : rule.getOverrideEndpointUrl().trim();
    }

    private boolean matchesBusinessType(
        String expected,
        String actual,
        String messageCode,
        String originalMessageCode
    ) {
        String normExp = expected.trim().toUpperCase(Locale.ROOT);
        if (actual != null && !actual.trim().isEmpty()) {
            String normAct = actual.trim().toUpperCase(Locale.ROOT);
            if (normExp.equals(normAct)) {
                return true;
            }
            Set<String> aliases = BUSINESS_TYPE_ALIASES.get(normExp);
            if (aliases != null && aliases.contains(normAct)) {
                return true;
            }
            // sim_business_case 对追索通知(NES.012)和追索同意清偿(NES.013)统一记为 RECOURSE，按子报文精确细分
            if ("RECOURSE".equals(normAct)
                && ("RECOURSE_NOTIFICATION".equals(normExp) || "RECOURSE_SETTLEMENT".equals(normExp))) {
                String subPattern = BUSINESS_TYPE_CODE_PATTERNS.get(normExp);
                return subPattern != null && matchesAnyPattern(subPattern, messageCode, originalMessageCode);
            }
            // 已有明确业务类型且不匹配规则预期时不得穿透到报文号兜底表，防止共用报文（如 CIM.018 / NES.011）误匹配
            return false;
        }
        // 仅在无 sim_business_case 行（如 MEM/CCM/PKM/CIM.031/CIM.024/CIM.023）或测算只填报文号时走报文号兜底匹配
        String fallbackPatterns = BUSINESS_TYPE_CODE_PATTERNS.get(normExp);
        if (fallbackPatterns != null
            && matchesAnyPattern(fallbackPatterns, messageCode, originalMessageCode)) {
            return true;
        }
        Set<String> aliases = BUSINESS_TYPE_ALIASES.get(normExp);
        if (aliases != null) {
            for (String alias : aliases) {
                String aliasPattern = BUSINESS_TYPE_CODE_PATTERNS.get(alias);
                if (aliasPattern != null
                    && matchesAnyPattern(aliasPattern, messageCode, originalMessageCode)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean matchesAnyPattern(String rawPattern, String messageCode, String originalMessageCode) {
        String[] tokens = rawPattern.split("[,;\\s]+");
        for (String token : tokens) {
            String clean = token.trim();
            if (clean.isEmpty()) {
                continue;
            }
            if (matchesWildcard(clean, messageCode) || matchesWildcard(clean, originalMessageCode)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesWildcard(String pattern, String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        String p = pattern.trim().toUpperCase(Locale.ROOT);
        String v = value.trim().toUpperCase(Locale.ROOT);
        if ("*".equals(p) || p.equals(v)) {
            return true;
        }
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < p.length(); i++) {
            char ch = p.charAt(i);
            if (ch == '*') {
                regex.append(".*");
            } else if ("\\.^$|?+()[]{}".indexOf(ch) >= 0) {
                regex.append('\\').append(ch);
            } else {
                regex.append(ch);
            }
        }
        regex.append('$');
        return Pattern.matches(regex.toString(), v);
    }

    private String resolveSixDigitChannel(String targetCode) {
        String code = normalizeChannelCode(targetCode);
        if (code.isEmpty()) {
            return "";
        }
        if (CHANNEL_PATTERN.matcher(code).matches()) {
            return code;
        }
        BranchParticipantRecord branch = subjectMapper.findBranchByParticipantCode(code);
        if (branch != null && branch.getBusinessChannelCode() != null) {
            return branch.getBusinessChannelCode().trim();
        }
        return code;
    }

    private DevWorkstationRecord resolveTargetWorkstation(Long workstationId, String overrideUrl) {
        if (workstationId != null) {
            DevWorkstationRecord ws = routingMapper.findWorkstationById(workstationId);
            if (ws == null) {
                throw new BusinessValidationException("WORKSTATION_NOT_FOUND", "所选工作站名片不存在 #" + workstationId);
            }
            return ws;
        }
        if (overrideUrl == null || overrideUrl.trim().isEmpty()) {
            throw new BusinessValidationException(
                "ROUTE_TARGET_REQUIRED",
                "请选择目标工作站名片，或填写自定义回调地址"
            );
        }
        return null;
    }

    private String buildDefaultPatternRuleName(
        String channel,
        String busiType,
        String pattern,
        DevWorkstationRecord ws
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append(ALL_CHANNELS.equals(channel) ? "全渠道" : "渠道" + channel);
        if (busiType != null) {
            sb.append(" · ").append(busiType);
        }
        if (pattern != null) {
            sb.append(" · ").append(pattern);
        }
        if (ws != null) {
            sb.append(" → ").append(ws.getDevName());
        }
        return sb.toString();
    }

    private String buildConditionTag(DownlinkRouteRuleRecord rule) {
        List<String> parts = new ArrayList<String>();
        if (rule.getChannelCode() != null && !ALL_CHANNELS.equals(rule.getChannelCode())) {
            parts.add(rule.getChannelCode());
        }
        if (rule.getBusinessType() != null && !rule.getBusinessType().trim().isEmpty()) {
            parts.add(rule.getBusinessType().trim());
        }
        if (rule.getMessageCodePattern() != null && !rule.getMessageCodePattern().trim().isEmpty()) {
            parts.add(rule.getMessageCodePattern().trim());
        }
        return parts.isEmpty() ? rule.getRuleName() : String.join(" / ", parts);
    }

    private String normalizeChannelOrWildcard(String raw) {
        String clean = raw == null ? "" : raw.trim();
        if (clean.isEmpty() || ALL_CHANNELS.equals(clean)) {
            return ALL_CHANNELS;
        }
        if (!CHANNEL_PATTERN.matcher(clean).matches()) {
            throw new BusinessValidationException(
                "DOWNLINK_CHANNEL_INVALID",
                "渠道代码必须为 6 位数字或 *（全部渠道）"
            );
        }
        return clean;
    }

    private String normalizeChannelCode(String raw) {
        return raw == null ? "" : raw.trim();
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
            throw new BusinessValidationException("DOWNLINK_ENDPOINT_INVALID", "回调地址长度不能超过 500 字符");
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
                throw new BusinessValidationException("DOWNLINK_ENDPOINT_INVALID", "回调地址缺少有效主机名");
            }
            return trimmed;
        } catch (IllegalArgumentException exception) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_INVALID",
                "回调地址格式无效：" + exception.getMessage()
            );
        }
    }

    private String requireText(String raw, String code, String message, int maxLen) {
        String clean = raw == null ? "" : raw.trim();
        if (clean.isEmpty()) {
            throw new BusinessValidationException(code, message);
        }
        return clean.length() <= maxLen ? clean : clean.substring(0, maxLen);
    }

    private String trimOrNull(String raw, int maxLen) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String clean = raw.trim();
        return clean.length() <= maxLen ? clean : clean.substring(0, maxLen);
    }

    private String abbreviateHost(String url) {
        try {
            URI uri = URI.create(url);
            return uri.getPort() > 0 ? uri.getHost() + ":" + uri.getPort() : uri.getHost();
        } catch (Exception ignored) {
            return url;
        }
    }

    private static Map<String, Set<String>> buildBusinessTypeAliases() {
        Map<String, Set<String>> map = new HashMap<String, Set<String>>();
        addAliasGroup(map, "TRADE_QUOTE", "BT01");
        addAliasGroup(map, "TRADE_REPO_PLEDGE", "BT02");
        addAliasGroup(map, "TRADE_REPO_BUYOUT", "BT03");
        addAliasGroup(map, "REDISCOUNT_BUYOUT", "RBT01");
        addAliasGroup(map, "REDISCOUNT_PLEDGE", "RBT02");
        addOneWayAliasGroup(map, "RECOURSE", "RECOURSE_NOTIFICATION", "RECOURSE_SETTLEMENT");
        addAliasGroup(map, "BILL_FREEZE", "STATUS_CHANGE", "FREEZE", "STOP_PAYMENT");
        addOneWayAliasGroup(map, "TRADE_ALL", "TRADE_QUOTE", "TRADE_REPO_PLEDGE", "TRADE_REPO_BUYOUT",
            "TRADE_CLICK", "TRADE_ANONYMOUS", "TRADE_INQUIRY", "BT01", "BT02", "BT03");
        addOneWayAliasGroup(map, "REDISCOUNT_ALL", "REDISCOUNT_PLEDGE", "REDISCOUNT_BUYOUT", "RBT01", "RBT02");
        return map;
    }

    private static Map<String, String> buildBusinessTypeCodePatterns() {
        Map<String, String> map = new HashMap<String, String>();
        map.put("ISSUANCE", "NES.001*");
        map.put("ACCEPTANCE", "NES.002*");
        map.put("COLLECTION", "NES.003*");
        map.put("GUARANTEE", "NES.004*");
        map.put("CREDIT_ENHANCEMENT", "NES.005*");
        map.put("ENDORSEMENT", "NES.006*");
        map.put("DISCOUNT", "NES.007*");
        map.put("DISCOUNT_REDEMPTION", "NES.008*");
        map.put("PLEDGE", "NES.009*");
        map.put("PLEDGE_RELEASE", "NES.010*");
        map.put("PROMPT_PAYMENT", "NES.011*");
        map.put("ACTIVE_PAYMENT", "NES.016*");
        map.put("RECOURSE", "NES.012*,NES.013*");
        map.put("RECOURSE_NOTIFICATION", "NES.012*");
        map.put("RECOURSE_SETTLEMENT", "NES.013*");
        map.put("BILL_WITHDRAW", "NES.014*");
        map.put("TRANSFERABILITY_REVOKE", "NES.015*");
        map.put("BILL_FREEZE", "CIM.023*");
        map.put("GENERAL_CANCEL", "CIM.002*");
        map.put("BILL_INFO_QUERY", "CIM.024*");
        map.put("TRADE_INFO", "CIM.031*,CIM.032*,CIM.033*");
        map.put("TRADE_ALL", "CES.001*,CES.002*,CES.003*,CES.004*,CES.005*,CES.006*,CES.007*,CES.008*,CES.009*,CES.010*,CES.011*,CES.012*,CES.013*,CES.014*,CES.015*,CES.016*,CES.017*,CES.018*,CES.019*,CES.028*,CES.029*,CES.030*,CES.031*,CES.032*,CES.033*,CES.034*,CES.035*,CES.036*,CES.037*");
        map.put("TRADE_QUOTE", "CES.001*,CES.002*,CES.003*");
        map.put("BT01", "CES.001*,CES.002*,CES.003*");
        map.put("TRADE_REPO_PLEDGE", "CES.004*,CES.005*,CES.006*");
        map.put("BT02", "CES.004*,CES.005*,CES.006*");
        map.put("TRADE_REPO_BUYOUT", "CES.007*,CES.008*,CES.009*");
        map.put("BT03", "CES.007*,CES.008*,CES.009*");
        map.put("TRADE_INQUIRY", "CES.013*,CES.014*,CES.015*,CES.016*,CES.017*,CES.018*,CES.019*");
        map.put("TRADE_CLICK", "CES.028*,CES.029*,CES.030*,CES.031*,CES.032*");
        map.put("TRADE_ANONYMOUS", "CES.033*,CES.034*,CES.035*,CES.036*,CES.037*");
        map.put("REDISCOUNT_ALL", "CES.020*,CES.021*,CES.022*,CES.023*,CES.024*,CES.025*,CES.026*,CES.027*");
        map.put("REDISCOUNT_PLEDGE", "CES.020*,CES.021*");
        map.put("RBT02", "CES.020*,CES.021*");
        map.put("REDISCOUNT_BUYOUT", "CES.022*,CES.023*");
        map.put("RBT01", "CES.022*,CES.023*");
        map.put("MEM_SUBJECT", "MEM.*");
        map.put("CCM_CONTROL", "CCM.*");
        map.put("PKM_KEY", "PKM.*");
        return map;
    }

    private static void addAliasGroup(Map<String, Set<String>> map, String key, String... values) {
        Set<String> group = new HashSet<String>();
        group.add(key);
        group.addAll(Arrays.asList(values));
        map.put(key, group);
        for (String v : values) {
            map.put(v, group);
        }
    }

    private static void addOneWayAliasGroup(Map<String, Set<String>> map, String key, String... values) {
        Set<String> group = new HashSet<String>();
        group.add(key);
        group.addAll(Arrays.asList(values));
        map.put(key, group);
    }

    public static final class RouteContext {
        private String routingTarget;
        private String messageCode;
        private String originalMessageCode;
        private String businessType;
        private String packageNo;
        private Long businessCaseId;
        private Long rootMessageInstanceId;
        private Long parentMessageInstanceId;
        private boolean broadcast;
        private String manualOverrideUrl;

        public String getRoutingTarget() {
            return routingTarget;
        }

        public void setRoutingTarget(String routingTarget) {
            this.routingTarget = routingTarget;
        }

        public String getMessageCode() {
            return messageCode;
        }

        public void setMessageCode(String messageCode) {
            this.messageCode = messageCode;
        }

        public String getOriginalMessageCode() {
            return originalMessageCode;
        }

        public void setOriginalMessageCode(String originalMessageCode) {
            this.originalMessageCode = originalMessageCode;
        }

        public String getBusinessType() {
            return businessType;
        }

        public void setBusinessType(String businessType) {
            this.businessType = businessType;
        }

        public String getPackageNo() {
            return packageNo;
        }

        public void setPackageNo(String packageNo) {
            this.packageNo = packageNo;
        }

        public Long getBusinessCaseId() {
            return businessCaseId;
        }

        public void setBusinessCaseId(Long businessCaseId) {
            this.businessCaseId = businessCaseId;
        }

        public Long getRootMessageInstanceId() {
            return rootMessageInstanceId;
        }

        public void setRootMessageInstanceId(Long rootMessageInstanceId) {
            this.rootMessageInstanceId = rootMessageInstanceId;
        }

        public Long getParentMessageInstanceId() {
            return parentMessageInstanceId;
        }

        public void setParentMessageInstanceId(Long parentMessageInstanceId) {
            this.parentMessageInstanceId = parentMessageInstanceId;
        }

        public boolean isBroadcast() {
            return broadcast;
        }

        public void setBroadcast(boolean broadcast) {
            this.broadcast = broadcast;
        }

        public String getManualOverrideUrl() {
            return manualOverrideUrl;
        }

        public void setManualOverrideUrl(String manualOverrideUrl) {
            this.manualOverrideUrl = manualOverrideUrl;
        }
    }

    public static final class ResolvedRoute {
        private final String endpointUrl;
        private final String matchType;
        private final String matchLabel;
        private final Long workstationId;
        private final String workstationName;
        private final Long ruleId;

        public ResolvedRoute(
            String endpointUrl,
            String matchType,
            String matchLabel,
            Long workstationId,
            String workstationName,
            Long ruleId
        ) {
            this.endpointUrl = endpointUrl == null ? "" : endpointUrl;
            this.matchType = matchType;
            this.matchLabel = matchLabel;
            this.workstationId = workstationId;
            this.workstationName = workstationName;
            this.ruleId = ruleId;
        }

        public String getEndpointUrl() {
            return endpointUrl;
        }

        public String getMatchType() {
            return matchType;
        }

        public String getMatchLabel() {
            return matchLabel;
        }

        public Long getWorkstationId() {
            return workstationId;
        }

        public String getWorkstationName() {
            return workstationName;
        }

        public Long getRuleId() {
            return ruleId;
        }
    }
}
