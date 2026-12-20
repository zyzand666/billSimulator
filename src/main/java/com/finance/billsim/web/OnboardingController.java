package com.finance.billsim.web;

import com.finance.billsim.config.BusinessWindowPolicy;
import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.config.TradeBackgroundPolicy;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.ChannelOperatingStatusRecord;
import com.finance.billsim.domain.ChannelSessionRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkLineageRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.ChannelSessionMapper;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.ChannelCertificateService;
import com.finance.billsim.service.ChannelOperatingStatusService;
import com.finance.billsim.service.DevLaneContext;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import com.finance.billsim.service.DvpClearingPolicy;
import com.finance.billsim.service.SecurityKeyService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 联调接入速查卡只读接口。
 *
 * <p><b>职责契约：</b>只读聚合当前环境的入站接口规范、下行四级染色分流状态、本机工作站识别、
 * 门禁与窗口开关、DVP 清算策略、外部联调主体速查表以及最小 CCM.005 登录报文样例，供新接入开发/测试
 * 快速完成首笔端到端联调，不修改任何业务或系统状态。
 */
@RestController
@RequestMapping("/api/system")
public class OnboardingController {
    private static final DateTimeFormatter COMPACT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final SimulatorProperties properties;
    private final BusinessDateService businessDateService;
    private final InboundValidationPolicy validationPolicy;
    private final BusinessWindowPolicy windowPolicy;
    private final TradeBackgroundPolicy tradeBackgroundPolicy;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final DownlinkSmartRoutingService smartRoutingService;
    private final DvpClearingPolicy dvpClearingPolicy;
    private final BusinessSubjectMapper subjectMapper;
    private final ChannelOperatingStatusService operatingStatusService;
    private final ChannelCertificateService certificateService;
    private final ChannelSessionMapper sessionMapper;
    private final SecurityKeyService securityKeyService;
    private final Clock clock;

    /**
     * 构造接入速查卡控制器并注入只读依赖。
     *
     * @param properties 模拟器静态运行参数。
     * @param businessDateService 业务日期服务。
     * @param validationPolicy 入站与安全门禁策略。
     * @param windowPolicy 营业窗口与结算截止策略。
     * @param tradeBackgroundPolicy 贸易背景校验策略。
     * @param endpointPolicy 下行回调兜底路由策略。
     * @param smartRoutingService 下行四级染色与智能分流服务。
     * @param dvpClearingPolicy DVP 资金清算模拟策略。
     * @param subjectMapper 业务主体映射，用于汇总外部联调主体速查信息。
     * @param operatingStatusService CCM.014 渠道运行状态服务。
     * @param certificateService CCM.013 渠道数字证书注册表服务。
     * @param sessionMapper CCM.005 渠道登录会话查询接口。
     * @param securityKeyService PKM.003 渠道加密公钥服务。
     * @param clock 统一业务时钟，用于校验证书有效期。
     */
    public OnboardingController(
        SimulatorProperties properties,
        BusinessDateService businessDateService,
        InboundValidationPolicy validationPolicy,
        BusinessWindowPolicy windowPolicy,
        TradeBackgroundPolicy tradeBackgroundPolicy,
        DownlinkEndpointPolicy endpointPolicy,
        DownlinkSmartRoutingService smartRoutingService,
        DvpClearingPolicy dvpClearingPolicy,
        BusinessSubjectMapper subjectMapper,
        ChannelOperatingStatusService operatingStatusService,
        ChannelCertificateService certificateService,
        ChannelSessionMapper sessionMapper,
        SecurityKeyService securityKeyService,
        Clock clock
    ) {
        this.properties = properties;
        this.businessDateService = businessDateService;
        this.validationPolicy = validationPolicy;
        this.windowPolicy = windowPolicy;
        this.tradeBackgroundPolicy = tradeBackgroundPolicy;
        this.endpointPolicy = endpointPolicy;
        this.smartRoutingService = smartRoutingService;
        this.dvpClearingPolicy = dvpClearingPolicy;
        this.subjectMapper = subjectMapper;
        this.operatingStatusService = operatingStatusService;
        this.certificateService = certificateService;
        this.sessionMapper = sessionMapper;
        this.securityKeyService = securityKeyService;
        this.clock = clock;
    }

    /**
     * 无参便捷重载（不含调用方 IP 识别，供内部调用与测试复用）。
     *
     * @return 当前环境的接入速查快照。
     */
    public Map<String, Object> onboarding() {
        return onboarding(null);
    }

    /**
     * 返回当前环境的完整接入速查信息。
     *
     * @param request 当前 HTTP 请求，用于从 {@code remoteAddr} 识别调用方工作站 IP。
     * @return 包含入站协议、下行四级分流状态、门禁状态、外部主体速查和最小登录 XML 样例的只读结果。
     */
    @GetMapping("/onboarding")
    public Map<String, Object> onboarding(HttpServletRequest request) {
        Map<String, Object> businessDateStatus = businessDateService.status();
        LocalDate currentDate = businessDateService.currentDate();
        String currentClientIp = resolveClientIp(request);
        Map<String, Object> endpointSnapshot = endpointPolicy.snapshot();
        Map<String, String> channelOverrides = endpointPolicy.channelEndpoints();
        Map<String, Object> smartSnapshot = smartRoutingService.snapshot(currentClientIp);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("environmentName", properties.getEnvironmentName());
        result.put("inboundPath", "/exchange/inbound");
        result.put("inboundContentType", "application/octet-stream");
        result.put("headerLengthBytes", 191);
        result.put("exchangeChannelCode", properties.getExchangeChannelCode());
        result.put("businessDate", currentDate.toString());
        result.put("systemStatus", businessDateStatus.get("systemStatus"));
        result.put("downlink", endpointSnapshot);
        result.put("smartRouting", buildSmartRoutingSummary(smartSnapshot, currentClientIp));

        Map<String, Object> gates = new LinkedHashMap<String, Object>();
        gates.put("validateMessageLength", validationPolicy.isValidateMessageLength());
        gates.put("validateReportedEnterprise", validationPolicy.isValidateReportedEnterprise());
        gates.put("verifyInboundSignature", validationPolicy.isVerifyInboundSignature());
        gates.put("requireCertificateBinding", validationPolicy.isRequireCertificateBinding());
        gates.put("requireLogin", validationPolicy.isRequireLogin());
        gates.put("requirePkmRegistration", validationPolicy.isRequirePkmRegistration());
        gates.put("daytimeStart", BusinessWindowPolicy.format(windowPolicy.getDaytimeStart()));
        gates.put("daytimeEnd", BusinessWindowPolicy.format(windowPolicy.getDaytimeEnd()));
        gates.put("settlementCutoff", BusinessWindowPolicy.format(windowPolicy.getSettlementCutoff()));
        gates.put("tradeValidationMode", tradeBackgroundPolicy.getMode());
        gates.put("dvpClearingOutcome", dvpClearingPolicy.currentOutcome());
        gates.put("dvpAutoResetAfterOne", dvpClearingPolicy.isAutoResetAfterOne());
        result.put("gates", gates);

        List<Map<String, Object>> externalChannels = buildExternalSubjectSummary(
            smartSnapshot,
            channelOverrides
        );
        result.put("externalChannels", externalChannels);

        String sampleChannel = externalChannels.isEmpty()
            ? properties.getParticipantA().getChannelCode()
            : String.valueOf(externalChannels.get(0).get("channelCode"));
        result.put("sampleChannelCode", sampleChannel);
        result.put("sampleCcm005Xml", buildSampleCcm005Xml(sampleChannel, currentDate));
        result.put("headerSegments", buildHeaderSegments());
        return result;
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        return DevLaneContext.normalizeIp(request.getRemoteAddr());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildSmartRoutingSummary(
        Map<String, Object> smartSnapshot,
        String currentClientIp
    ) {
        boolean enabled = !Boolean.FALSE.equals(smartSnapshot.get("smartRoutingEnabled"));
        List<DevWorkstationRecord> workstations = smartSnapshot.get("workstations") instanceof List
            ? (List<DevWorkstationRecord>) smartSnapshot.get("workstations")
            : Collections.<DevWorkstationRecord>emptyList();
        List<DownlinkRouteRuleRecord> patternRules = smartSnapshot.get("patternRules") instanceof List
            ? (List<DownlinkRouteRuleRecord>) smartSnapshot.get("patternRules")
            : Collections.<DownlinkRouteRuleRecord>emptyList();
        List<DownlinkRouteRuleRecord> billClaims = smartSnapshot.get("billClaims") instanceof List
            ? (List<DownlinkRouteRuleRecord>) smartSnapshot.get("billClaims")
            : Collections.<DownlinkRouteRuleRecord>emptyList();
        List<DownlinkLineageRecord> recentLineages = smartSnapshot.get("recentLineages") instanceof List
            ? (List<DownlinkLineageRecord>) smartSnapshot.get("recentLineages")
            : Collections.<DownlinkLineageRecord>emptyList();

        int activeWorkstationCount = 0;
        int lineageWorkstationCount = 0;
        List<Map<String, Object>> matchedWorkstations = new ArrayList<Map<String, Object>>();
        Map<String, Object> primaryWorkstation = null;

        for (DevWorkstationRecord ws : workstations) {
            if (ws == null) {
                continue;
            }
            boolean wsEnabled = Integer.valueOf(1).equals(ws.getEnabled());
            boolean wsLineage = Integer.valueOf(1).equals(ws.getLineageEnabled());
            boolean hasUrl = ws.getCallbackUrl() != null && !ws.getCallbackUrl().trim().isEmpty();
            if (wsEnabled && hasUrl) {
                activeWorkstationCount++;
                if (wsLineage) {
                    lineageWorkstationCount++;
                }
            }
            String wsIp = DevLaneContext.normalizeIp(ws.getWorkstationIp());
            if (!currentClientIp.isEmpty() && currentClientIp.equals(wsIp)) {
                Map<String, Object> card = toWorkstationSummary(ws);
                matchedWorkstations.add(card);
                if (primaryWorkstation == null) {
                    primaryWorkstation = card;
                } else if (!Boolean.TRUE.equals(primaryWorkstation.get("enabled")) && wsEnabled) {
                    primaryWorkstation = card;
                }
            }
        }

        int activePatternRuleCount = countActiveRules(patternRules);
        int activeBillClaimCount = countActiveRules(billClaims);

        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("enabled", enabled);
        summary.put("currentClientIp", currentClientIp);
        summary.put("totalWorkstationCount", workstations.size());
        summary.put("activeWorkstationCount", activeWorkstationCount);
        summary.put("lineageWorkstationCount", lineageWorkstationCount);
        summary.put("activePatternRuleCount", activePatternRuleCount);
        summary.put("activeBillClaimCount", activeBillClaimCount);
        summary.put("recentLineageCount", recentLineages.size());
        summary.put("myWorkstation", primaryWorkstation);
        summary.put("myWorkstations", matchedWorkstations);
        return summary;
    }

    private Map<String, Object> toWorkstationSummary(DevWorkstationRecord ws) {
        Map<String, Object> card = new LinkedHashMap<String, Object>();
        card.put("id", ws.getId());
        card.put("devName", ws.getDevName());
        card.put("workstationIp", ws.getWorkstationIp());
        card.put("channelCode", ws.getChannelCode() == null ? DownlinkSmartRoutingService.ALL_CHANNELS : ws.getChannelCode());
        card.put("callbackUrl", ws.getCallbackUrl());
        card.put("lineageEnabled", Integer.valueOf(1).equals(ws.getLineageEnabled()));
        card.put("enabled", Integer.valueOf(1).equals(ws.getEnabled()));
        return card;
    }

    private int countActiveRules(List<DownlinkRouteRuleRecord> rules) {
        int count = 0;
        for (DownlinkRouteRuleRecord rule : rules) {
            if (isRuleActive(rule)) {
                count++;
            }
        }
        return count;
    }

    private boolean isRuleActive(DownlinkRouteRuleRecord rule) {
        if (rule == null || !Integer.valueOf(1).equals(rule.getEnabled())) {
            return false;
        }
        if (rule.getOverrideEndpointUrl() != null && !rule.getOverrideEndpointUrl().trim().isEmpty()) {
            return true;
        }
        return Integer.valueOf(1).equals(rule.getWorkstationEnabled())
            && rule.getWorkstationCallbackUrl() != null
            && !rule.getWorkstationCallbackUrl().trim().isEmpty();
    }

    private boolean matchesChannel(String ruleChannel, String targetChannel) {
        String clean = ruleChannel == null || ruleChannel.trim().isEmpty()
            ? DownlinkSmartRoutingService.ALL_CHANNELS
            : ruleChannel.trim();
        return DownlinkSmartRoutingService.ALL_CHANNELS.equals(clean) || targetChannel.equals(clean);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> buildExternalSubjectSummary(
        Map<String, Object> smartSnapshot,
        Map<String, String> channelOverrides
    ) {
        boolean smartEnabled = !Boolean.FALSE.equals(smartSnapshot.get("smartRoutingEnabled"));
        List<DevWorkstationRecord> workstations = smartSnapshot.get("workstations") instanceof List
            ? (List<DevWorkstationRecord>) smartSnapshot.get("workstations")
            : Collections.<DevWorkstationRecord>emptyList();
        List<DownlinkRouteRuleRecord> patternRules = smartSnapshot.get("patternRules") instanceof List
            ? (List<DownlinkRouteRuleRecord>) smartSnapshot.get("patternRules")
            : Collections.<DownlinkRouteRuleRecord>emptyList();
        List<DownlinkRouteRuleRecord> billClaims = smartSnapshot.get("billClaims") instanceof List
            ? (List<DownlinkRouteRuleRecord>) smartSnapshot.get("billClaims")
            : Collections.<DownlinkRouteRuleRecord>emptyList();

        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        List<BusinessChannelRecord> channels = subjectMapper.findChannels();
        List<BranchParticipantRecord> branches = subjectMapper.findBranches();
        List<EnterpriseCustomerRecord> enterprises = subjectMapper.findEnterprises();
        List<EnterpriseTicketAccountRecord> ticketAccounts = subjectMapper.findTicketAccounts();
        List<EnterpriseSettlementAccountRecord> settlementAccounts =
            subjectMapper.findSettlementAccounts();
        Map<String, ChannelOperatingStatusRecord> operatingByChannel =
            new LinkedHashMap<String, ChannelOperatingStatusRecord>();
        List<ChannelOperatingStatusRecord> operatingList = operatingStatusService.findAll();
        if (operatingList != null) {
            for (ChannelOperatingStatusRecord op : operatingList) {
                if (op != null && op.getChannelCode() != null) {
                    operatingByChannel.put(op.getChannelCode().trim(), op);
                }
            }
        }
        Map<String, ChannelSessionRecord> sessionsByChannel =
            new LinkedHashMap<String, ChannelSessionRecord>();
        List<ChannelSessionRecord> sessionList = sessionMapper.findAll();
        if (sessionList != null) {
            for (ChannelSessionRecord sess : sessionList) {
                if (sess != null && sess.getChannelCode() != null) {
                    sessionsByChannel.put(sess.getChannelCode().trim(), sess);
                }
            }
        }
        LocalDateTime now = LocalDateTime.now(clock);
        boolean requireCert = validationPolicy.isRequireCertificateBinding();
        boolean requireLogin = validationPolicy.isRequireLogin();
        boolean requirePkm = validationPolicy.isRequirePkmRegistration();

        Map<Long, List<String>> ticketsByEnterprise = new LinkedHashMap<Long, List<String>>();
        if (ticketAccounts != null) {
            for (EnterpriseTicketAccountRecord acct : ticketAccounts) {
                if (acct != null && "ACTIVE".equals(acct.getAccountStatus())) {
                    ticketsByEnterprise
                        .computeIfAbsent(acct.getEnterpriseId(), key -> new ArrayList<String>())
                        .add(acct.getAccountNo());
                }
            }
        }
        Map<Long, List<String>> settlementsByEnterprise = new LinkedHashMap<Long, List<String>>();
        if (settlementAccounts != null) {
            for (EnterpriseSettlementAccountRecord acct : settlementAccounts) {
                if (acct != null && "ACTIVE".equals(acct.getAccountStatus())) {
                    settlementsByEnterprise
                        .computeIfAbsent(acct.getEnterpriseId(), key -> new ArrayList<String>())
                        .add(acct.getAccountNo());
                }
            }
        }

        if (channels == null) {
            return result;
        }
        for (BusinessChannelRecord channel : channels) {
            if (channel == null || channel.getChannelCode() == null) {
                continue;
            }
            String code = channel.getChannelCode().trim();
            if ("000000".equals(code) || properties.isInternalSimulatedTarget(code)) {
                continue;
            }
            String effectiveUrl = endpointPolicy.resolveEndpoint(code);
            String fallbackSource;
            if (channelOverrides != null
                && channelOverrides.get(code) != null
                && !channelOverrides.get(code).trim().isEmpty()) {
                fallbackSource = "CHANNEL_DEFAULT";
            } else if (effectiveUrl != null && !effectiveUrl.trim().isEmpty()) {
                fallbackSource = "GLOBAL_DEFAULT";
            } else {
                fallbackSource = "NONE";
            }

            int chLineageWorkstations = 0;
            int chPatternRules = 0;
            int chBillClaims = 0;
            for (DevWorkstationRecord ws : workstations) {
                if (ws != null
                    && Integer.valueOf(1).equals(ws.getEnabled())
                    && Integer.valueOf(1).equals(ws.getLineageEnabled())
                    && ws.getCallbackUrl() != null
                    && !ws.getCallbackUrl().trim().isEmpty()
                    && matchesChannel(ws.getChannelCode(), code)) {
                    chLineageWorkstations++;
                }
            }
            for (DownlinkRouteRuleRecord rule : patternRules) {
                if (isRuleActive(rule) && matchesChannel(rule.getChannelCode(), code)) {
                    chPatternRules++;
                }
            }
            for (DownlinkRouteRuleRecord claim : billClaims) {
                if (isRuleActive(claim) && matchesChannel(claim.getChannelCode(), code)) {
                    chBillClaims++;
                }
            }

            Map<String, Object> routingSummary = new LinkedHashMap<String, Object>();
            routingSummary.put("lineageWorkstationCount", chLineageWorkstations);
            routingSummary.put("patternRuleCount", chPatternRules);
            routingSummary.put("billClaimCount", chBillClaims);
            routingSummary.put(
                "hasSmartOverride",
                smartEnabled && (chLineageWorkstations > 0 || chPatternRules > 0 || chBillClaims > 0)
            );

            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("channelCode", code);
            item.put("channelName", channel.getChannelName());
            item.put("channelStatus", channel.getChannelStatus());
            item.put("effectiveDownlinkUrl", effectiveUrl);
            item.put("downlinkFallbackSource", fallbackSource);
            item.put("activeRoutingSummary", routingSummary);
            item.put(
                "gateStatus",
                buildChannelGateStatus(
                    code,
                    channel.getChannelStatus(),
                    operatingByChannel.get(code),
                    sessionsByChannel.get(code),
                    now,
                    requireCert,
                    requireLogin,
                    requirePkm
                )
            );

            List<Map<String, String>> channelBranches = new ArrayList<Map<String, String>>();
            if (branches != null) {
                for (BranchParticipantRecord branch : branches) {
                    if (code.equals(branch.getBusinessChannelCode())
                        && channelBranches.size() < 5) {
                        Map<String, String> b = new LinkedHashMap<String, String>();
                        b.put("participantCode", branch.getParticipantCode());
                        b.put("name", branch.getFullNameZh());
                        channelBranches.add(b);
                    }
                }
            }
            item.put("branches", channelBranches);

            List<Map<String, Object>> channelEnterprises = new ArrayList<Map<String, Object>>();
            if (enterprises != null) {
                for (EnterpriseCustomerRecord ent : enterprises) {
                    if (code.equals(ent.getBusinessChannelCode())
                        && "ACTIVE".equals(ent.getCustomerStatus())
                        && channelEnterprises.size() < 5) {
                        Map<String, Object> e = new LinkedHashMap<String, Object>();
                        e.put("customerName", ent.getCustomerName());
                        e.put("socCode", ent.getSocCode());
                        e.put("subjectIdentifier", ent.getSubjectIdentifier());
                        e.put(
                            "ticketAccounts",
                            ticketsByEnterprise.getOrDefault(ent.getId(), new ArrayList<String>())
                        );
                        e.put(
                            "settlementAccounts",
                            settlementsByEnterprise.getOrDefault(ent.getId(), new ArrayList<String>())
                        );
                        channelEnterprises.add(e);
                    }
                }
            }
            item.put("enterprises", channelEnterprises);
            result.add(item);
        }
        return result;
    }

    private Map<String, Object> buildChannelGateStatus(
        String channelCode,
        String channelStatus,
        ChannelOperatingStatusRecord operating,
        ChannelSessionRecord session,
        LocalDateTime now,
        boolean requireCert,
        boolean requireLogin,
        boolean requirePkm
    ) {
        String opStatus = operating == null || operating.getMemSysStatus() == null
            ? "FA01"
            : operating.getMemSysStatus();
        boolean operatingFault = "FA00".equals(opStatus);

        ChannelCertificateRecord activeCert = certificateService.findActive(channelCode);
        String certStatus;
        if (activeCert == null) {
            certStatus = "NOT_BOUND";
        } else if (activeCert.getValidFrom() != null && now.isBefore(activeCert.getValidFrom())) {
            certStatus = "NOT_YET_VALID";
        } else if (activeCert.getValidTo() != null && now.isAfter(activeCert.getValidTo())) {
            certStatus = "EXPIRED";
        } else {
            certStatus = "ACTIVE";
        }
        boolean certificateBlocked = requireCert && !"ACTIVE".equals(certStatus);

        String sessionStatus = session == null || session.getSessionStatus() == null
            ? "LOGGED_OUT"
            : session.getSessionStatus();
        boolean sessionBlocked = requireLogin && !"LOGGED_IN".equals(sessionStatus);

        boolean pkmRegistered = securityKeyService.hasChannelKey(channelCode);
        boolean pkmBlocked = requirePkm && !pkmRegistered;

        boolean channelInactive = channelStatus != null
            && !channelStatus.trim().isEmpty()
            && !"ACTIVE".equalsIgnoreCase(channelStatus.trim());
        boolean businessReady = !channelInactive
            && !operatingFault
            && !certificateBlocked
            && !sessionBlocked
            && !pkmBlocked;

        Map<String, Object> gateStatus = new LinkedHashMap<String, Object>();
        gateStatus.put("operatingStatus", opStatus);
        gateStatus.put("operatingFault", operatingFault);
        gateStatus.put("certificateStatus", certStatus);
        gateStatus.put("certificateBlocked", certificateBlocked);
        gateStatus.put("sessionStatus", sessionStatus);
        gateStatus.put("sessionBlocked", sessionBlocked);
        gateStatus.put("pkmRegistered", pkmRegistered);
        gateStatus.put("pkmBlocked", pkmBlocked);
        gateStatus.put("channelInactive", channelInactive);
        gateStatus.put("businessReady", businessReady);
        return gateStatus;
    }

    private String buildSampleCcm005Xml(String channelCode, LocalDate businessDate) {
        String datePart = COMPACT_DATE.format(businessDate);
        String msgId = channelCode + datePart + "0000000000000000001";
        String dt = businessDate + "T09:00:00.000";
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<Document>\n"
            + "  <MainBody>\n"
            + "    <MsgId>\n"
            + "      <Id>" + msgId + "</Id>\n"
            + "      <CreDtTm>" + dt + "</CreDtTm>\n"
            + "    </MsgId>\n"
            + "    <ActnTp>\n"
            + "      <TpMk>TM00</TpMk>\n"
            + "    </ActnTp>\n"
            + "  </MainBody>\n"
            + "  <PtcptSgntr>SIMULATED</PtcptSgntr>\n"
            + "</Document>";
    }

    private List<Map<String, String>> buildHeaderSegments() {
        List<Map<String, String>> segments = new ArrayList<Map<String, String>>();
        segments.add(segment("1-3", "3", "BeginFlag", "固定 {H:"));
        segments.add(segment("4-5", "2", "Version", "协议版本，如 02"));
        segments.add(segment("6-11", "6", "SenderID", "发送方 6 位业务办理渠道代码"));
        segments.add(segment("12-17", "6", "ReceiverID", "接收方渠道，上行固定 000000"));
        segments.add(segment("18-37", "20", "MsgType", "报文号左对齐右侧补空格，如 CCM.005.002"));
        segments.add(segment("38-70", "33", "MsgId", "33 位报文标识（6位渠道+8位营业日+9位机构/000000000+10位流水）"));
        segments.add(segment("71-103", "33", "OrgnlMsgId", "关联原报文标识，无则补 33 位空格"));
        segments.add(segment("104", "1", "Direction", "U=上行（渠道→票交所），D=下行（票交所→渠道）"));
        segments.add(segment("105-114", "10", "BodyLength", "UTF-8 XML 正文字节数，右对齐左侧补 0"));
        segments.add(segment("115-178", "64", "BodyChecksum", "XML 正文字节的小写 SHA-256 十六进制摘要"));
        segments.add(segment("179-188", "10", "Reserved", "保留位，补空格"));
        segments.add(segment("189-191", "3", "EndFlag", "固定 }\\r\\n（总计 191 字节）"));
        return segments;
    }

    private Map<String, String> segment(
        String offset,
        String length,
        String field,
        String desc
    ) {
        Map<String, String> item = new LinkedHashMap<String, String>();
        item.put("offset", offset);
        item.put("length", length);
        item.put("field", field);
        item.put("description", desc);
        return item;
    }
}
