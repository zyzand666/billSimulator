package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.web.BillAdminController;
import com.finance.billsim.web.LoadTestRequest;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * AI 个人联调上下文与自然语言压测意图解析服务。
 *
 * <p><b>职责契约：</b>
 * 1) 基于调用方 IP 实时聚合开发者本机工作站、常用外部渠道、最近活跃票据与近期造票/压测记录，
 *    供 MCP {@code initialize} 指令注入与 {@code cpes://live/my-context} 资源读取；
 * 2) 为 {@code cpes_load_test_create_run} 提供自然语言 {@code wishText} 解析，将口语化压测需求直接转译为标准
 *    {@link LoadTestRequest}，降低 AI 记忆 12 种模板枚举与参数组合的心智负担。
 */
@Service
public class AiPersonalContextService {
    private static final Pattern COUNT_PATTERN = Pattern.compile("(\\d{1,4})\\s*(?:张|笔|条|份|个|包)");
    private static final Pattern TPS_PATTERN = Pattern.compile("(\\d{1,3})\\s*(?:tps|TPS|条/秒|笔/秒)|每秒\\s*(\\d{1,3})");
    private static final Pattern CHANNEL_PATTERN = Pattern.compile("(?:渠道|ch|channel)\\s*[:：=]?\\s*([0-9]{6})|\\b([1-8][0-9]{5})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONCURRENCY_PATTERN = Pattern.compile("(\\d{1,2})\\s*(?:并发|线程)");
    private static final Pattern AMOUNT_WAN_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*万");

    private final DownlinkSmartRoutingService smartRoutingService;
    private final BusinessDateProvider businessDateProvider;
    private final BillAdminController billAdminController;
    private final ScenarioFactoryService scenarioFactoryService;
    private final LoadTestEngineService loadTestEngineService;

    @Autowired
    public AiPersonalContextService(
        DownlinkSmartRoutingService smartRoutingService,
        BusinessDateProvider businessDateProvider,
        BillAdminController billAdminController,
        ScenarioFactoryService scenarioFactoryService,
        LoadTestEngineService loadTestEngineService
    ) {
        this.smartRoutingService = smartRoutingService;
        this.businessDateProvider = businessDateProvider;
        this.billAdminController = billAdminController;
        this.scenarioFactoryService = scenarioFactoryService;
        this.loadTestEngineService = loadTestEngineService;
    }

    /**
     * 按调用方 IP 匹配其已启用的开发者个人工作站名片。
     *
     * @param clientIp 调用方客户端 IP。
     * @return 匹配的工作站名片；未匹配时返回 {@code null}。
     */
    @SuppressWarnings("unchecked")
    public DevWorkstationRecord findMatchedWorkstation(String clientIp) {
        String normalizedIp = DevLaneContext.normalizeIp(clientIp);
        Map<String, Object> snap = smartRoutingService.snapshot(normalizedIp);
        Object raw = snap.get("workstations");
        if (!(raw instanceof List)) {
            return null;
        }
        List<DevWorkstationRecord> enabledList = new ArrayList<DevWorkstationRecord>();
        for (Object item : (List<?>) raw) {
            if (!(item instanceof DevWorkstationRecord)) {
                continue;
            }
            DevWorkstationRecord ws = (DevWorkstationRecord) item;
            if (ws.getEnabled() != null && ws.getEnabled() == 0) {
                continue;
            }
            enabledList.add(ws);
            if (!normalizedIp.isEmpty() && normalizedIp.equals(DevLaneContext.normalizeIp(ws.getWorkstationIp()))) {
                return ws;
            }
        }
        return enabledList.size() == 1 ? enabledList.get(0) : null;
    }

    /**
     * 汇总当前调用方的实时个人联调上下文快照（供 {@code cpes://live/my-context} 与 {@code cpes_smart_environment} 复用）。
     *
     * @param clientIp 调用方客户端 IP。
     * @return 紧凑个人上下文映射。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> buildPersonalContext(String clientIp) {
        String normalizedIp = DevLaneContext.normalizeIp(clientIp);
        DevWorkstationRecord matched = findMatchedWorkstation(normalizedIp);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("clientIp", normalizedIp);
        out.put("businessDate", businessDateProvider.currentDate().toString());

        if (matched != null) {
            Map<String, Object> wsMap = new LinkedHashMap<String, Object>();
            wsMap.put("id", matched.getId());
            wsMap.put("devName", matched.getDevName());
            wsMap.put("workstationIp", matched.getWorkstationIp());
            wsMap.put("channelCode", matched.getChannelCode());
            wsMap.put("callbackUrl", matched.getCallbackUrl());
            wsMap.put("lineageEnabled", matched.getLineageEnabled() == null || matched.getLineageEnabled() != 0);
            out.put("matchedWorkstation", wsMap);
            out.put("preferredChannelCode", matched.getChannelCode());
        } else {
            out.put("matchedWorkstation", null);
            out.put("preferredChannelCode", null);
        }

        // 最近 5 张活跃票据摘要
        List<Map<String, Object>> recentBills = new ArrayList<Map<String, Object>>();
        try {
            Map<String, Object> page = billAdminController.page(
                0, 5, "", "", "", "", "", "", "", null, null, "", null, null, "", "", ""
            );
            Object items = page.get("items");
            if (items instanceof List) {
                for (Object obj : (List<?>) items) {
                    if (obj instanceof BillRecord) {
                        BillRecord b = (BillRecord) obj;
                        Map<String, Object> bm = new LinkedHashMap<String, Object>();
                        bm.put("id", b.getId());
                        bm.put("packageNo", b.getPackageNo());
                        bm.put("billType", b.getBillType());
                        bm.put("faceAmount", b.getFaceAmount());
                        bm.put("billStatus", b.getBillStatus());
                        bm.put("circulationFlag", b.getCirculationFlag());
                        bm.put("dueDate", b.getDueDate() == null ? null : b.getDueDate().toString());
                        bm.put("holderName", b.getCurrentHolderName());
                        recentBills.add(bm);
                    }
                }
            }
        } catch (Exception ignored) {
            // 轻量上下文降级，不阻塞 MCP 握手
        }
        out.put("recentBills", recentBills);

        try {
            Map<String, Object> sRuns = scenarioFactoryService.listRuns(null, null, null, 0, 3);
            out.put("recentScenarioRuns", sRuns.get("items") == null ? Collections.emptyList() : sRuns.get("items"));
        } catch (Exception ignored) {
            out.put("recentScenarioRuns", Collections.emptyList());
        }

        try {
            Map<String, Object> ltRuns = loadTestEngineService.listRuns(null, null, 0, 3);
            out.put("recentLoadTestRuns", ltRuns.get("items") == null ? Collections.emptyList() : ltRuns.get("items"));
        } catch (Exception ignored) {
            out.put("recentLoadTestRuns", Collections.emptyList());
        }
        return out;
    }

    /**
     * 为 MCP {@code initialize} 的 {@code instructions} 生成 1~2 行个人联调画像摘要。
     *
     * @param clientIp 调用方客户端 IP。
     * @return 紧凑中文提示片段。
     */
    @SuppressWarnings("unchecked")
    public String buildCompactInstructionHint(String clientIp) {
        Map<String, Object> ctx = buildPersonalContext(clientIp);
        StringBuilder sb = new StringBuilder();
        sb.append("【当前实时联调画像】营业日=").append(ctx.get("businessDate"));
        Object wsObj = ctx.get("matchedWorkstation");
        if (wsObj instanceof Map) {
            Map<String, Object> ws = (Map<String, Object>) wsObj;
            sb.append("；已自动识别你的本机工作站=#").append(ws.get("id"))
                .append("(").append(ws.get("devName")).append(" · 渠道").append(ws.get("channelCode"))
                .append(" · ").append(ws.get("callbackUrl")).append(")");
        } else {
            sb.append("；当前IP(").append(ctx.get("clientIp")).append(")尚未绑定个人工作站");
        }
        Object billsObj = ctx.get("recentBills");
        if (billsObj instanceof List && !((List<?>) billsObj).isEmpty()) {
            Object first = ((List<?>) billsObj).get(0);
            if (first instanceof Map) {
                Map<String, Object> b = (Map<String, Object>) first;
                sb.append("；最近票据=").append(b.get("packageNo")).append("(").append(b.get("billStatus")).append(")");
            }
        }
        sb.append("。详细上下文可读 Resource cpes://live/my-context。");
        return sb.toString();
    }

    /**
     * 将自然语言压测愿望 {@code wishText} 解析并填充到 {@link LoadTestRequest}（仅填充未显式指定的字段）。
     *
     * @param wishText 自然语言压测需求（如“往我本机压 200 笔待签收背书，50 TPS，先蓄水”）。
     * @param req 目标压测请求对象（已有显式字段优先保留）。
     * @param clientIp 调用方客户端 IP（用于“发到我本机/工作站”自动匹配）。
     * @return 解析摘要（供调用方回显确认）。
     */
    public Map<String, Object> applyLoadTestWishDefaults(String wishText, LoadTestRequest req, String clientIp) {
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        if (wishText == null || wishText.trim().isEmpty() || req == null) {
            return summary;
        }
        String text = wishText.trim();
        String upper = text.toUpperCase(Locale.ROOT);
        summary.put("wishText", text);

        // 1. 推断模式与模板
        boolean burstCue = upper.contains("BURST")
            || upper.contains("CIM.018") || upper.contains("CIM018")
            || upper.contains("CIM.019") || upper.contains("CIM019")
            || upper.contains("CIM.025") || upper.contains("CIM025")
            || upper.contains("CIM.001") || upper.contains("CIM001")
            || upper.contains("CCM.008") || upper.contains("CCM008")
            || text.contains("洪峰") || text.contains("纯下行") || text.contains("混合报文");

        if (req.getMode() == null) {
            req.setMode(burstCue ? LoadTestEngineService.MODE_DOWNLINK_BURST : LoadTestEngineService.MODE_REAL_BUSINESS);
        }

        if (req.getTemplateCode() == null) {
            if (LoadTestEngineService.MODE_DOWNLINK_BURST.equals(req.getMode())) {
                if (upper.contains("CIM025") || upper.contains("CIM.025") || text.contains("信息明细")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_BURST_CIM025);
                } else if (upper.contains("CIM018") || upper.contains("CIM.018") || text.contains("变更通知")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_BURST_CIM018);
                } else if (upper.contains("CIM019") || upper.contains("CIM.019") || text.contains("业务通知")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_BURST_CIM019);
                } else if (upper.contains("CIM001") || upper.contains("CIM.001") || text.contains("通用确认")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_BURST_CIM001);
                } else if (upper.contains("CCM008") || upper.contains("CCM.008") || text.contains("自由格式")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_BURST_CCM008);
                } else {
                    req.setTemplateCode(LoadTestEngineService.TPL_BURST_MIXED);
                }
            } else {
                if (text.contains("背书")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_ENDORSE_PENDING);
                } else if (text.contains("提示付款") || text.contains("到期")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_PROMPT_PAYMENT);
                } else if (text.contains("质押")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_PLEDGE_PENDING);
                } else if (text.contains("贴现")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_DISCOUNT_PENDING);
                } else if (text.contains("持票同步") || text.contains("已收票") || text.contains("现成票")) {
                    req.setTemplateCode(LoadTestEngineService.TPL_READY_HELD_SYNC);
                } else {
                    req.setTemplateCode(LoadTestEngineService.TPL_ISSUE_DELIVERY);
                }
            }
        }

        // 2. 推断量级、TPS、并发
        if (req.getTargetCount() == null) {
            Matcher cm = COUNT_PATTERN.matcher(text);
            if (cm.find()) {
                req.setTargetCount(Integer.valueOf(Integer.parseInt(cm.group(1))));
            }
        }
        if (req.getTargetTps() == null) {
            if (text.contains("不限速") || text.contains("全速")) {
                req.setTargetTps(Integer.valueOf(0));
            } else {
                Matcher tm = TPS_PATTERN.matcher(text);
                if (tm.find()) {
                    String g = tm.group(1) != null ? tm.group(1) : tm.group(2);
                    req.setTargetTps(Integer.valueOf(Integer.parseInt(g)));
                }
            }
        }
        if (req.getConcurrency() == null) {
            Matcher conc = CONCURRENCY_PATTERN.matcher(text);
            if (conc.find()) {
                req.setConcurrency(Integer.valueOf(Integer.parseInt(conc.group(1))));
            }
        }

        // 3. 推断发射方式
        if (req.getFireMode() == null) {
            if (text.contains("自动开闸") || text.contains("自动发射") || text.contains("直接发") || text.contains("立即发")) {
                req.setFireMode(LoadTestEngineService.FIRE_AUTO);
            } else if (text.contains("蓄水") || text.contains("手动开闸")) {
                req.setFireMode(LoadTestEngineService.FIRE_STAGED_BURST);
            }
        }

        // 4. 推断回调目标与渠道
        if (req.getTargetChannelCode() == null) {
            Matcher chm = CHANNEL_PATTERN.matcher(text);
            if (chm.find()) {
                String ch = chm.group(1) != null ? chm.group(1) : chm.group(2);
                if (ch != null && !"000000".equals(ch) && !"999999".equals(ch)) {
                    req.setTargetChannelCode(ch);
                }
            }
        }
        if (req.getDestinationMode() == null) {
            if (text.contains("靶机") || text.contains("回环") || upper.contains("LOCAL_SINK")) {
                req.setDestinationMode(LoadTestEngineService.DEST_LOCAL_SINK);
            } else if (text.contains("本机") || text.contains("工作站") || text.contains("发给我") || text.contains("我这里")) {
                DevWorkstationRecord ws = findMatchedWorkstation(clientIp);
                if (ws != null) {
                    req.setDestinationMode(LoadTestEngineService.DEST_WORKSTATION);
                    req.setWorkstationId(ws.getId());
                    if (req.getTargetChannelCode() == null && ws.getChannelCode() != null && !ws.getChannelCode().trim().isEmpty()) {
                        req.setTargetChannelCode(ws.getChannelCode().trim());
                    }
                    summary.put("autoMatchedWorkstationId", ws.getId());
                } else {
                    req.setDestinationMode(LoadTestEngineService.DEST_LOCAL_SINK);
                    summary.put("workstationFallback", "未匹配到当前IP工作站，已安全回退到 LOCAL_SINK 内置靶机");
                }
            }
        }

        // 5. 推断票据类型/清算方式/金额/入库
        if (req.getBillType() == null) {
            if (text.contains("商票") || upper.contains("AC02")) {
                req.setBillType("AC02");
            } else if (text.contains("银票") || text.contains("财票") || upper.contains("AC01")) {
                req.setBillType("AC01");
            }
        }
        if (req.getSettlementMode() == null) {
            if (upper.contains("DVP") || upper.contains("ST01")) {
                req.setSettlementMode("ST01");
            } else if (upper.contains("FOP") || upper.contains("ST02")) {
                req.setSettlementMode("ST02");
            }
        }
        if (req.getMinAmount() == null && req.getMaxAmount() == null) {
            Matcher am = AMOUNT_WAN_PATTERN.matcher(text);
            if (am.find()) {
                BigDecimal val = new BigDecimal(am.group(1)).multiply(new BigDecimal("10000"));
                req.setMinAmount(val);
                req.setMaxAmount(val);
            }
        }
        if (req.getPersistMessages() == null && (text.contains("入库") || text.contains("留痕"))) {
            req.setPersistMessages(Boolean.TRUE);
        }

        summary.put("resolvedMode", req.getMode());
        summary.put("resolvedTemplateCode", req.getTemplateCode());
        summary.put("resolvedFireMode", req.getFireMode());
        summary.put("resolvedTargetCount", req.getTargetCount());
        summary.put("resolvedTargetTps", req.getTargetTps());
        summary.put("resolvedDestinationMode", req.getDestinationMode());
        summary.put("resolvedTargetChannelCode", req.getTargetChannelCode());
        return summary;
    }
}
