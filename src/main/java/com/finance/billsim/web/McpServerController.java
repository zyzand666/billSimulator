package com.finance.billsim.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.service.AiAccessException;
import com.finance.billsim.service.AiAccessPolicyService;
import com.finance.billsim.service.AiPersonalContextService;
import com.finance.billsim.service.AiToolDefinition;
import com.finance.billsim.service.AiToolExecutionResult;
import com.finance.billsim.service.AiToolProfile;
import com.finance.billsim.service.AiToolRegistry;
import com.finance.billsim.service.ChaosEngineService;
import com.finance.billsim.service.CpesKnowledgeBaseService;
import com.finance.billsim.service.CpesRulesKnowledgeService;
import com.finance.billsim.service.DownlinkManagementService;
import com.finance.billsim.service.IdeDictionaryAndSampleService;
import com.finance.billsim.service.LoadTestEngineService;
import com.finance.billsim.service.ManualApprovalService;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 纯 Java 8 原生 Model Context Protocol（MCP）Server 控制器。
 *
 * <p>同时开放两种主流传输模式，零外部 SDK 依赖：
 * <ol>
 *   <li><b>Streamable HTTP</b>：{@code POST /mcp} 与 {@code DELETE /mcp}，直接收发 JSON-RPC 2.0，
 *       适配新版 Cursor / Cline / 各类内网 MCP 网关；</li>
 *   <li><b>Legacy HTTP+SSE</b>：{@code GET /mcp/sse} 建立 SSE 会话并推送 {@code endpoint} 事件，
 *       配合 {@code POST /mcp/messages?sessionId=...} 双向交互，适配旧版 IDE 插件与 Dify/FastGPT。</li>
 * </ol>
 * <p>完整实现 MCP {@code 2024-11-05} / {@code 2025-03-26} 三大核心能力支柱：
 * {@code tools}（{@code tools/list}、{@code tools/call}）、
 * {@code resources}（{@code resources/list}、{@code resources/templates/list}、{@code resources/read}）与
 * {@code prompts}（{@code prompts/list}、{@code prompts/get}），以及 {@code initialize}、
 * {@code notifications/initialized}、{@code ping}。
 */
@RestController
public class McpServerController {
    private static final String PROTOCOL_VERSION = "2024-11-05";
    private static final String SERVER_NAME = "cpes-bill-simulator";
    private static final String SERVER_VERSION = "1.3.0";
    private static final long SSE_TIMEOUT_MS = 30 * 60 * 1000L;
    private static final int MAX_SESSION_PROFILES = 1024;
    private static final int MAX_TOOL_RESPONSE_CHARS = 32_768;
    private static final int MAX_COMPACT_STRING_CHARS = 6_000;
    private static final int MAX_COMPACT_LIST_ITEMS = 25;

    private final AiToolRegistry toolRegistry;
    private final AiAccessPolicyService accessPolicyService;
    private final ObjectMapper objectMapper;
    private final CpesKnowledgeBaseService knowledgeBaseService;
    private final CpesRulesKnowledgeService rulesKnowledgeService;
    private final IdeDictionaryAndSampleService dictionaryAndSampleService;
    private final OnboardingController onboardingController;
    private final ChannelSessionController channelSessionController;
    private final BusinessSubjectMapper businessSubjectMapper;
    private final ManualApprovalService manualApprovalService;
    private final PaymentMapper paymentMapper;
    private final DownlinkManagementService downlinkManagementService;
    private final ChaosEngineService chaosEngineService;
    private final LoadTestEngineService loadTestEngineService;
    private final AiPersonalContextService personalContextService;
    private final int serverPort;
    private final Map<String, SseEmitter> sseSessions = new ConcurrentHashMap<String, SseEmitter>();
    private final Map<String, String> sessionProfiles = Collections.synchronizedMap(
        new LinkedHashMap<String, String>(128, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > MAX_SESSION_PROFILES;
            }
        }
    );

    /**
     * 构造原生 MCP Server 控制器（含 Tools、Resources、Prompts 与 Profile 视图隔离）。
     */
    @Autowired
    public McpServerController(
        AiToolRegistry toolRegistry,
        AiAccessPolicyService accessPolicyService,
        ObjectMapper objectMapper,
        CpesKnowledgeBaseService knowledgeBaseService,
        CpesRulesKnowledgeService rulesKnowledgeService,
        IdeDictionaryAndSampleService dictionaryAndSampleService,
        OnboardingController onboardingController,
        ChannelSessionController channelSessionController,
        BusinessSubjectMapper businessSubjectMapper,
        ManualApprovalService manualApprovalService,
        PaymentMapper paymentMapper,
        DownlinkManagementService downlinkManagementService,
        ChaosEngineService chaosEngineService,
        LoadTestEngineService loadTestEngineService,
        AiPersonalContextService personalContextService,
        @Value("${server.port:8080}") int serverPort
    ) {
        this.toolRegistry = toolRegistry;
        this.accessPolicyService = accessPolicyService;
        this.objectMapper = objectMapper;
        this.knowledgeBaseService = knowledgeBaseService;
        this.rulesKnowledgeService = rulesKnowledgeService;
        this.dictionaryAndSampleService = dictionaryAndSampleService;
        this.onboardingController = onboardingController;
        this.channelSessionController = channelSessionController;
        this.businessSubjectMapper = businessSubjectMapper;
        this.manualApprovalService = manualApprovalService;
        this.paymentMapper = paymentMapper;
        this.downlinkManagementService = downlinkManagementService;
        this.chaosEngineService = chaosEngineService;
        this.loadTestEngineService = loadTestEngineService;
        this.personalContextService = personalContextService;
        this.serverPort = serverPort > 0 ? serverPort : 8080;
    }

    /**
     * MCP Streamable HTTP 统一 JSON-RPC 2.0 端点（支持 {@code ?profile=all|dev|qa|trade|readonly} 或 {@code X-CPES-AI-Profile} 头）。
     */
    @PostMapping(value = "/mcp", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> streamableHttp(
        @RequestBody(required = false) Map<String, Object> body,
        @RequestHeader(name = "Mcp-Session-Id", required = false) String sessionId,
        @RequestHeader(name = "X-CPES-AI-Profile", required = false) String profileHeader,
        @RequestParam(name = "profile", required = false) String profileParam,
        HttpServletRequest request
    ) {
        String clientIp = accessPolicyService.resolveClientIp(request);
        verifyAccessOrRecordDenied(request, AiToolRegistry.CHANNEL_MCP_HTTP, "/mcp", clientIp, body);

        if (body == null || body.isEmpty()) {
            return ResponseEntity.badRequest().body(jsonRpcError(null, -32600, "Invalid Request: 请求体为空"));
        }
        String method = body.get("method") == null ? "" : String.valueOf(body.get("method")).trim();
        Object id = body.get("id");
        if (isNotification(method, id)) {
            return ResponseEntity.accepted().build();
        }

        String effectiveSession = (sessionId == null || sessionId.trim().isEmpty())
            ? UUID.randomUUID().toString()
            : sessionId.trim();
        String effectiveProfile = resolveAndRememberProfile(effectiveSession, profileParam, profileHeader);

        Map<String, Object> rpcResponse = handleJsonRpc(body, AiToolRegistry.CHANNEL_MCP_HTTP, clientIp, effectiveProfile);
        HttpHeaders headers = new HttpHeaders();
        headers.add("Mcp-Session-Id", effectiveSession);
        headers.add("X-CPES-AI-Profile", effectiveProfile);
        return new ResponseEntity<Object>(rpcResponse, headers, HttpStatus.OK);
    }

    /**
     * 关闭 Streamable HTTP 会话（符合 MCP Streamable HTTP 规范）。
     *
     * @param sessionId 可选会话 ID。
     * @return HTTP 204 无内容响应。
     */
    @DeleteMapping("/mcp")
    public ResponseEntity<Void> closeStreamableSession(
        @RequestHeader(name = "Mcp-Session-Id", required = false) String sessionId
    ) {
        if (sessionId != null) {
            String key = sessionId.trim();
            sessionProfiles.remove(key);
            SseEmitter emitter = sseSessions.remove(key);
            if (emitter != null) {
                emitter.complete();
            }
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * MCP Legacy HTTP+SSE 建连端点，立刻推送 {@code event: endpoint} 指示消息投递地址（支持 {@code ?profile=...}）。
     */
    @GetMapping(value = "/mcp/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter openSse(
        @RequestParam(name = "profile", required = false) String profileParam,
        @RequestHeader(name = "X-CPES-AI-Profile", required = false) String profileHeader,
        HttpServletRequest request
    ) {
        String clientIp = accessPolicyService.resolveClientIp(request);
        verifyAccessOrRecordDenied(request, AiToolRegistry.CHANNEL_MCP_SSE, "/mcp/sse", clientIp, null);

        String sessionId = UUID.randomUUID().toString();
        String effectiveProfile = resolveAndRememberProfile(sessionId, profileParam, profileHeader);
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        sseSessions.put(sessionId, emitter);
        emitter.onCompletion(() -> { sseSessions.remove(sessionId); sessionProfiles.remove(sessionId); });
        emitter.onTimeout(() -> { sseSessions.remove(sessionId); sessionProfiles.remove(sessionId); });
        emitter.onError(err -> { sseSessions.remove(sessionId); sessionProfiles.remove(sessionId); });

        String tokenParam = accessPolicyService.extractToken(request);
        String endpointUrl = "/mcp/messages?sessionId=" + sessionId
            + (AiToolProfile.PROFILE_ALL.equals(effectiveProfile) ? "" : "&profile=" + effectiveProfile)
            + (tokenParam.isEmpty() ? "" : "&token=" + tokenParam);
        try {
            emitter.send(SseEmitter.event().name("endpoint").data(endpointUrl));
        } catch (IOException ex) {
            sseSessions.remove(sessionId);
            sessionProfiles.remove(sessionId);
            emitter.completeWithError(ex);
        }
        return emitter;
    }

    /**
     * MCP Legacy HTTP+SSE 上行消息端点：处理 JSON-RPC 2.0 并通过对应 SSE 会话推送 {@code event: message}。
     */
    @PostMapping(value = "/mcp/messages", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> sseMessages(
        @RequestParam("sessionId") String sessionId,
        @RequestParam(name = "profile", required = false) String profileParam,
        @RequestHeader(name = "X-CPES-AI-Profile", required = false) String profileHeader,
        @RequestBody(required = false) Map<String, Object> body,
        HttpServletRequest request
    ) {
        String clientIp = accessPolicyService.resolveClientIp(request);
        verifyAccessOrRecordDenied(request, AiToolRegistry.CHANNEL_MCP_SSE, "/mcp/messages", clientIp, body);

        SseEmitter emitter = sseSessions.get(sessionId);
        if (emitter == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(jsonRpcError(null, -32001, "SSE 会话不存在或已超时，请重新连接 GET /mcp/sse"));
        }
        if (body == null || body.isEmpty()) {
            return ResponseEntity.badRequest().body(jsonRpcError(null, -32600, "Invalid Request: 请求体为空"));
        }
        String method = body.get("method") == null ? "" : String.valueOf(body.get("method")).trim();
        Object id = body.get("id");
        if (isNotification(method, id)) {
            return ResponseEntity.accepted().build();
        }

        String effectiveProfile = resolveAndRememberProfile(sessionId, profileParam, profileHeader);
        Object progressToken = extractProgressToken(body);
        if (progressToken != null) {
            sendSseProgressNotification(emitter, progressToken, 0, 1, "开始执行 " + method);
        }
        Map<String, Object> rpcResponse = handleJsonRpc(body, AiToolRegistry.CHANNEL_MCP_SSE, clientIp, effectiveProfile);
        if (progressToken != null) {
            sendSseProgressNotification(emitter, progressToken, 1, 1, "执行完成");
        }
        try {
            String json = objectMapper.writeValueAsString(rpcResponse);
            emitter.send(SseEmitter.event().name("message").data(json));
        } catch (IOException ex) {
            sseSessions.remove(sessionId);
            sessionProfiles.remove(sessionId);
        }
        return ResponseEntity.accepted().body(rpcResponse);
    }

    private String resolveAndRememberProfile(String sessionId, String profileParam, String profileHeader) {
        String raw = (profileParam != null && !profileParam.trim().isEmpty())
            ? profileParam
            : profileHeader;
        if (raw != null && !raw.trim().isEmpty()) {
            String norm = AiToolProfile.normalize(raw);
            if (sessionId != null && !sessionId.isEmpty()) {
                sessionProfiles.put(sessionId, norm);
            }
            return norm;
        }
        if (sessionId != null && sessionProfiles.containsKey(sessionId)) {
            return sessionProfiles.get(sessionId);
        }
        return AiToolProfile.PROFILE_ALL;
    }

    /**
     * 返回当前活跃的 MCP SSE 会话数（供健康监测与概览接口复用）。
     *
     * @return 当前在线 SSE 会话数量。
     */
    public int activeSseSessionCount() {
        return sseSessions.size();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> handleJsonRpc(
        Map<String, Object> body,
        String channelType,
        String clientIp,
        String profile
    ) {
        Object id = body.get("id");
        String method = body.get("method") == null ? "" : String.valueOf(body.get("method")).trim();
        Map<String, Object> params = body.get("params") instanceof Map
            ? (Map<String, Object>) body.get("params")
            : Collections.<String, Object>emptyMap();

        if ("initialize".equals(method)) {
            List<AiToolDefinition> visibleTools = toolRegistry.listDefinitionsByProfile(profile);
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            String clientProtocol = params.get("protocolVersion") == null
                ? PROTOCOL_VERSION
                : String.valueOf(params.get("protocolVersion")).trim();
            String negotiatedVersion = ("2025-06-18".equals(clientProtocol) || "2025-03-26".equals(clientProtocol))
                ? clientProtocol
                : PROTOCOL_VERSION;
            result.put("protocolVersion", negotiatedVersion);

            Map<String, Object> toolsCap = new LinkedHashMap<String, Object>();
            toolsCap.put("listChanged", false);
            Map<String, Object> resourcesCap = new LinkedHashMap<String, Object>();
            resourcesCap.put("subscribe", false);
            resourcesCap.put("listChanged", false);
            Map<String, Object> promptsCap = new LinkedHashMap<String, Object>();
            promptsCap.put("listChanged", false);

            Map<String, Object> capabilities = new LinkedHashMap<String, Object>();
            capabilities.put("tools", toolsCap);
            capabilities.put("resources", resourcesCap);
            capabilities.put("prompts", promptsCap);
            result.put("capabilities", capabilities);

            Map<String, Object> serverInfo = new LinkedHashMap<String, Object>();
            serverInfo.put("name", SERVER_NAME);
            serverInfo.put("version", SERVER_VERSION);
            serverInfo.put("profile", profile);
            result.put("serverInfo", serverInfo);
            String personalHint = personalContextService == null ? "" : "\n" + personalContextService.buildCompactInstructionHint(clientIp);
            boolean isSmart = AiToolProfile.isSmartFamily(profile);
            boolean isReadOnly = AiToolProfile.isReadOnlyProfile(profile);
            String flowToolHint = isSmart
                ? "cpes_smart_knowledge(mode=\"RULES\", topic=\"BUSINESS_FLOWS\", query=... 或 messageCode=...)"
                : "cpes_query_rules_and_flows(topic=\"BUSINESS_FLOWS\", keyword=... 或 messageCode=...)（smart 视图用 cpes_smart_knowledge(mode=\"RULES\", topic=\"BUSINESS_FLOWS\", ...)）";
            String tradeToolHint = isSmart
                ? "先调 cpes_smart_query_ledger(ledgerType=\"TRADE_ELIGIBLE\", action=...) 获取可交易票据与动作模板，再调 cpes_trade_and_rediscount_action；金额/利息/收益率核算用 cpes_smart_protocol_tools(mode=\"FORMULA\", formulaType=...) 避免浮点误差"
                : "先查可交易票据与动作模板（cpes_query_trade_eligible_bills 或 smart 视图的 cpes_smart_query_ledger(TRADE_ELIGIBLE)），再调 cpes_trade_and_rediscount_action；金额/利息/收益率核算优先用公式试算工具避免浮点误差";
            String opsToolHint = isSmart
                ? "；查混沌规则/工作站与路由试算/造票模板与历史/可调期候选优先用纯只读免弹窗的 cpes_smart_query_ops；审批与 DVP 清算推进用 cpes_smart_approve_and_clear，单票调期用 cpes_smart_time_warp，混沌注入与清场用 cpes_smart_chaos，失败下行重发/异常补收用 cpes_smart_ops_recover"
                : "";
            String readOnlyNote = isReadOnly
                ? "\n【只读安全视图提示】当前会话处于纯只读模式，所有受控写工具均已隐藏并在调用阶段硬拦截。"
                : "";
            result.put(
                "instructions",
                "CPES 电票仿真模拟器与权威知识库 MCP Server（当前视图：" + AiToolProfile.labelOf(profile)
                    + "，共 " + visibleTools.size() + " 个工具 + 实时环境/个人画像/KB/规则 Resources + 12 个专家 Prompts）。"
                    + personalHint + readOnlyNote + "\n"
                    + "【核心业务操作铁律（必读，避免账号与参数报错）】\n"
                    + "1. 回答业务报文流程/时序铁律：当用户询问任意票据业务的报文流程、交互顺序或涉及哪些报文时，必须先调 " + flowToolHint + "，该接口与前端「业务流程展示页」100% 同源并覆盖全部 53 条完整逐跳流程；回答时必须按返回 steps 逐条完整列出全部上行申请、受理确认（CIM.001.002/CES.010.002）、转发与票据明细（CIM.003.002/CIM.025.001）、应答与回执（CIM.004.002/CIM.001.002）、清算（CAS.001.002）、关联通知（relatedNotifications）及失败/撤销/特殊分支（failureBranch/extraBranches），严禁合并或省略中间报文！\n"
                    + "2. 发起单步票据业务（贴现 DISCOUNT / 背书 ENDORSEMENT / 质押 PLEDGE / 解质押 PLEDGE_RELEASE / 提示付款 PROMPT_PAYMENT / 追索等）：优先调用 cpes_query_business_initiation_candidates(businessCode=...) 一步获取 roleGuide、可办票据与可直接照抄的 readyToCallArguments；或已知 billId/packageNo 时直接调用 cpes_initiate_business（可省略发起方由服务端自动反推持票企业票据账号/质权人/承兑人，未指定对手方时可传 autoSelectReceiver=true 或 receiverKeyword）。\n"
                    + "3. 账号口径铁律：企业角色（持票人/出票人/收款人/被背书人/质权企业）必须使用企业票据账号（currentHolderParticipantIdentifier），切勿传 9 位托管行号（currentHolderParticipantCode）；贴现贴入人（DISCOUNT 接收方）与银票承兑人必须使用银行/财务公司 9 位机构参与者代码（discountInvestor=true）。\n"
                    + "4. 转贴现/回购/再贴现（CES.*）：" + tradeToolHint + "。\n"
                    + "5. 造票、压测与运维提效：单票/小批量造票用 cpes_create_scenario_bill(wishText=..., claimToCurrentWorkstation=true)；大批量压测造票与下行洪峰用 cpes_load_test_create_run(wishText=..., waitSeconds=10) 一步拿到蓄水/战报，再配合 cpes_load_test_control；渠道入网缺门禁可直接用 cpes_channel_security_onboarding(action=\"AUTO_ONBOARD_ALL\") 一键补齐" + opsToolHint + "。\n"
                    + "6. 自愈重试：当任意工具返回 ok=false 时，优先读取返回 JSON 中的 recoveryHint（内含合法枚举、实时候选 ID、correctInitiator/validReceivers 与可直接照抄的 readyToCallExample），直接据此修正参数重试。"
            );
            return jsonRpcResult(id, result);
        }

        if ("ping".equals(method)) {
            return jsonRpcResult(id, Collections.<String, Object>emptyMap());
        }

        if ("tools/list".equals(method)) {
            List<Map<String, Object>> tools = new ArrayList<Map<String, Object>>();
            for (AiToolDefinition def : toolRegistry.listDefinitionsByProfile(profile)) {
                tools.add(def.toMcpToolDescriptor());
            }
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("tools", tools);
            return jsonRpcResult(id, result);
        }

        if ("tools/call".equals(method)) {
            String toolName = params.get("name") == null ? "" : String.valueOf(params.get("name")).trim();
            Map<String, Object> arguments = params.get("arguments") instanceof Map
                ? (Map<String, Object>) params.get("arguments")
                : Collections.<String, Object>emptyMap();

            if (AiToolProfile.isReadOnlyProfile(profile)) {
                AiToolDefinition targetDef = toolRegistry.findDefinition(toolName);
                if (targetDef != null && !AiToolDefinition.ACCESS_READ.equals(targetDef.getAccessMode())) {
                    String deniedMsg = "当前 MCP 会话处于只读安全视图（" + profile + "），禁止调用受控写工具：" + toolName;
                    Long auditId = toolRegistry.recordDeniedAudit(channelType, toolName, clientIp, arguments, deniedMsg);
                    AiToolExecutionResult denied = new AiToolExecutionResult(
                        auditId, toolName, channelType, false, AiToolRegistry.STATUS_DENIED,
                        deniedMsg, 0L, null, "AI_READONLY_PROFILE_DENIED", deniedMsg
                    );
                    return buildToolCallRpcResult(id, denied);
                }
            }

            AiToolExecutionResult exec = toolRegistry.execute(toolName, arguments, channelType, clientIp, profile);
            return buildToolCallRpcResult(id, exec);
        }

        if ("resources/list".equals(method)) {
            return jsonRpcResult(id, buildResourcesListResult());
        }

        if ("resources/templates/list".equals(method)) {
            return jsonRpcResult(id, buildResourceTemplatesResult());
        }

        if ("resources/read".equals(method)) {
            String uri = params.get("uri") == null ? "" : String.valueOf(params.get("uri")).trim();
            return handleResourceRead(id, uri, clientIp);
        }

        if ("prompts/list".equals(method)) {
            return jsonRpcResult(id, buildPromptsListResult());
        }

        if ("prompts/get".equals(method)) {
            String promptName = params.get("name") == null ? "" : String.valueOf(params.get("name")).trim();
            Map<String, Object> promptArgs = params.get("arguments") instanceof Map
                ? (Map<String, Object>) params.get("arguments")
                : Collections.<String, Object>emptyMap();
            return handlePromptGet(id, promptName, promptArgs, profile);
        }

        return jsonRpcError(id, -32601, "Method not found: " + method);
    }

    private Map<String, Object> buildToolCallRpcResult(Object id, AiToolExecutionResult exec) {
        Map<String, Object> responseMap = exec.toResponseMap();
        String textPayload;
        try {
            textPayload = objectMapper.writeValueAsString(responseMap);
            if (textPayload.length() > MAX_TOOL_RESPONSE_CHARS) {
                int originalChars = textPayload.length();
                responseMap = compactOversizedResponse(responseMap, originalChars);
                textPayload = objectMapper.writeValueAsString(responseMap);
            }
        } catch (Exception ex) {
            textPayload = String.valueOf(responseMap);
        }
        Map<String, Object> contentItem = new LinkedHashMap<String, Object>();
        contentItem.put("type", "text");
        contentItem.put("text", textPayload);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("content", Collections.singletonList(contentItem));
        result.put("structuredContent", responseMap);
        result.put("isError", !exec.isSuccess());
        return jsonRpcResult(id, result);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> compactOversizedResponse(Map<String, Object> original, int originalChars) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>(original);
        Object rawData = copy.get("data");
        if (rawData != null) {
            Object genericTree = objectMapper.convertValue(rawData, Object.class);
            copy.put("data", compactNode(genericTree, 0));
        }
        copy.put("_truncated", Boolean.TRUE);
        copy.put("_originalChars", Integer.valueOf(originalChars));
        copy.put(
            "_truncationHint",
            "单次返回体积超过 " + MAX_TOOL_RESPONSE_CHARS + " 字符已自动精简；请通过分页(page/size)、过滤条件(packageNo/channelCode/filters)或 compact=true 精确下钻。"
        );
        return copy;
    }

    @SuppressWarnings("unchecked")
    private Object compactNode(Object node, int depth) {
        if (node == null || depth > 8) {
            return node;
        }
        if (node instanceof String) {
            String s = (String) node;
            if (s.length() > MAX_COMPACT_STRING_CHARS) {
                int head = MAX_COMPACT_STRING_CHARS / 2;
                int tail = 800;
                return s.substring(0, head)
                    + "\n... [已自动截断，原长 " + s.length() + " 字符] ...\n"
                    + s.substring(Math.max(head, s.length() - tail));
            }
            return s;
        }
        if (node instanceof List) {
            List<?> list = (List<?>) node;
            int total = list.size();
            int limit = Math.min(total, MAX_COMPACT_LIST_ITEMS);
            List<Object> out = new ArrayList<Object>(limit + 1);
            for (int i = 0; i < limit; i++) {
                out.add(compactNode(list.get(i), depth + 1));
            }
            if (total > MAX_COMPACT_LIST_ITEMS) {
                Map<String, Object> marker = new LinkedHashMap<String, Object>();
                marker.put("_omittedItems", Integer.valueOf(total - MAX_COMPACT_LIST_ITEMS));
                marker.put("_totalItems", Integer.valueOf(total));
                out.add(marker);
            }
            return out;
        }
        if (node instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) node).entrySet()) {
                if (e.getKey() != null) {
                    out.put(String.valueOf(e.getKey()), compactNode(e.getValue(), depth + 1));
                }
            }
            return out;
        }
        return node;
    }

    @SuppressWarnings("unchecked")
    private static Object extractProgressToken(Map<String, Object> body) {
        if (body == null || !(body.get("params") instanceof Map)) {
            return null;
        }
        Map<String, Object> params = (Map<String, Object>) body.get("params");
        if (!(params.get("_meta") instanceof Map)) {
            return null;
        }
        return ((Map<String, Object>) params.get("_meta")).get("progressToken");
    }

    private void sendSseProgressNotification(
        SseEmitter emitter,
        Object progressToken,
        int progress,
        int total,
        String message
    ) {
        if (emitter == null || progressToken == null) {
            return;
        }
        try {
            Map<String, Object> p = new LinkedHashMap<String, Object>();
            p.put("progressToken", progressToken);
            p.put("progress", Integer.valueOf(progress));
            p.put("total", Integer.valueOf(total));
            p.put("message", message);
            Map<String, Object> notif = new LinkedHashMap<String, Object>();
            notif.put("jsonrpc", "2.0");
            notif.put("method", "notifications/progress");
            notif.put("params", p);
            emitter.send(SseEmitter.event().name("message").data(objectMapper.writeValueAsString(notif)));
        } catch (Exception ignored) {
            // 进度通知为尽力而为，不阻塞主工具执行
        }
    }

    // ==================== MCP Resources 实现 ====================

    private Map<String, Object> buildResourcesListResult() {
        List<Map<String, Object>> resources = new ArrayList<Map<String, Object>>();
        resources.add(liveResourceDescriptor(
            "cpes://live/environment",
            "当前模拟器实时环境与门禁快照",
            "实时返回当前营业日、系统状态（SS00/SS01）、三级门禁开关、已报备外部渠道与有效回调地址"
        ));
        resources.add(liveResourceDescriptor(
            "cpes://live/channels",
            "全渠道五维就绪度与登录会话快照",
            "实时返回全部业务办理渠道的证书/登录/PKM/故障/回调五维健康矩阵与在线会话列表"
        ));
        resources.add(liveResourceDescriptor(
            "cpes://live/enterprises",
            "内外场常用测试企业与票据账号速查表",
            "实时汇总已报备企业客户、票据账号、所属 6 位渠道及商业银行 9 位机构代码，供直接引用避免猜账号"
        ));
        resources.add(liveResourceDescriptor(
            "cpes://live/pending-tasks",
            "当前挂起待办、排队清算、失败下行与活跃混沌一屏快照",
            "一键观测全站所有待处理阻塞项（sim_approval_task / QUEUED DVP / FAILED Outbox / ACTIVE Chaos）"
        ));
        resources.add(liveResourceDescriptor(
            "cpes://live/load-test",
            "批量压测造票引擎与内置回环靶机实时快照",
            "实时返回最近压测造票/下行洪峰批次列表、内置压测靶机统计与参数、以及量级/TPS 限额配置"
        ));
        resources.add(liveResourceDescriptor(
            "cpes://live/my-context",
            "当前联调者个人工作站、常用渠道与最近活跃票据上下文",
            "基于当前客户端 IP 自动识别已绑定的本机工作站名片、首选外部渠道与最近 5 张活跃票据，供 AI 免追问直达操作"
        ));

        if (knowledgeBaseService != null) {
            resources.addAll(knowledgeBaseService.listMcpResources());
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("resources", resources);
        return out;
    }

    private Map<String, Object> liveResourceDescriptor(String uri, String name, String desc) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("uri", uri);
        m.put("name", name);
        m.put("description", desc);
        m.put("mimeType", "application/json");
        return m;
    }

    private Map<String, Object> buildResourceTemplatesResult() {
        List<Map<String, Object>> templates = new ArrayList<Map<String, Object>>();
        templates.add(resourceTemplate(
            "cpes://kb/{docId}",
            "CPES 官方规范与附录原文",
            "按 docId 读取内置 CPES V1.4 接口分册、附录、业务指南或 Schema Markdown 文档（如 spec/trade、appendix/6-state-transition、guide/knowledge-map）",
            "text/markdown"
        ));
        templates.add(resourceTemplate(
            "cpes://schema/{direction}/{messageCode}",
            "CPES 官方报文完整 XSD 结构化规范与样例",
            "按方向（up 或 down）与报文号（如 NES.006.001 / CIM.031.001 / CES.004.002）读取完整 XSD 字段树与约束",
            "application/json"
        ));
        templates.add(resourceTemplate(
            "cpes://appendix2/{categoryCode}",
            "附录 2 官方 CDS 基础数据码表",
            "按类别代码（如 CDS00001 / CDS00017 / CDS00019 / CDS00021）读取官方完整码值清单",
            "application/json"
        ));
        templates.add(resourceTemplate(
            "cpes://rules/{topic}",
            "CPES 权威业务规则与状态流转专题",
            "按主题（OVERVIEW / PROTOCOL_SPEC / STATE_MACHINE / BUSINESS_FLOWS / VALIDATION_RULES / NOTIFICATION_SCENARIOS / ERROR_CODES）直接读取规则集",
            "application/json"
        ));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("resourceTemplates", templates);
        return out;
    }

    private Map<String, Object> handleResourceRead(Object id, String uri, String clientIp) {
        if (uri == null || uri.isEmpty()) {
            return jsonRpcError(id, -32602, "Invalid params: uri 不能为空");
        }
        try {
            if ("cpes://live/my-context".equals(uri)) {
                String json = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(personalContextService.buildPersonalContext(clientIp));
                return resourceReadResult(id, uri, "application/json", json);
            }
            if ("cpes://live/environment".equals(uri)) {
                String json = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(onboardingController.onboarding());
                return resourceReadResult(id, uri, "application/json", json);
            }
            if ("cpes://live/channels".equals(uri)) {
                Map<String, Object> snap = new LinkedHashMap<String, Object>();
                snap.put("readiness", channelSessionController.readiness());
                snap.put("sessions", channelSessionController.list(null, null));
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(snap);
                return resourceReadResult(id, uri, "application/json", json);
            }
            if ("cpes://live/enterprises".equals(uri)) {
                Map<String, Object> snap = new LinkedHashMap<String, Object>();
                snap.put("enterprises", businessSubjectMapper.findEnterprises());
                snap.put("ticketAccounts", businessSubjectMapper.findTicketAccounts());
                snap.put("branches", businessSubjectMapper.findBranches());
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(snap);
                return resourceReadResult(id, uri, "application/json", json);
            }
            if ("cpes://live/pending-tasks".equals(uri)) {
                Map<String, Object> snap = new LinkedHashMap<String, Object>();
                List<Map<String, Object>> pendingApprovals = manualApprovalService.pending();
                snap.put(
                    "pendingApprovals",
                    pendingApprovals != null && pendingApprovals.size() > 50
                        ? pendingApprovals.subList(0, 50)
                        : pendingApprovals
                );
                snap.put("pendingApprovalTotal", Long.valueOf(manualApprovalService.pendingCount()));
                List<ClearingRequestRecord> queuedClearings = paymentMapper.findClearingRequestsByStatus("QUEUED", 100);
                if (queuedClearings == null) {
                    queuedClearings = Collections.emptyList();
                }
                snap.put("clearingRequests", queuedClearings);
                snap.put("queuedClearingCount", Long.valueOf(paymentMapper.countClearingRequestsByStatus("QUEUED")));
                snap.put("totalClearingCount", Long.valueOf(paymentMapper.countAllClearingRequests()));
                snap.put("failedDownlinks", downlinkManagementService.page(0, 20, "FAILED", "", "", "", null, "", null, null, "", ""));
                snap.put("chaosOverview", chaosEngineService.overview());
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(snap);
                return resourceReadResult(id, uri, "application/json", json);
            }
            if ("cpes://live/load-test".equals(uri)) {
                Map<String, Object> snap = new LinkedHashMap<String, Object>();
                snap.put("catalog", loadTestEngineService.catalog("http://127.0.0.1:" + serverPort));
                snap.put("recentRuns", loadTestEngineService.listRuns(null, null, 0, 10));
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(snap);
                return resourceReadResult(id, uri, "application/json", json);
            }
            if (uri.startsWith("cpes://rules/")) {
                String topic = uri.substring("cpes://rules/".length()).trim();
                Map<String, Object> rules = rulesKnowledgeService.query(topic, "", "", "");
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(rules);
                return resourceReadResult(id, uri, "application/json", json);
            }
            if (uri.startsWith("cpes://kb/")) {
                String docId = uri.substring("cpes://kb/".length()).trim();
                String content = knowledgeBaseService.readFullDocumentById(docId);
                if (content == null) {
                    return jsonRpcError(id, -32002, "Resource not found: " + uri);
                }
                return resourceReadResult(id, uri, "text/markdown", content);
            }
            if (uri.startsWith("cpes://schema/")) {
                String rest = uri.substring("cpes://schema/".length()).trim();
                int slash = rest.indexOf('/');
                if (slash <= 0 || slash >= rest.length() - 1) {
                    return jsonRpcError(id, -32602, "URI 格式应为 cpes://schema/{up|down}/{messageCode}");
                }
                String dir = rest.substring(0, slash).trim().toUpperCase(Locale.ROOT);
                String code = rest.substring(slash + 1).trim();
                String normalizedDir = dir.startsWith("D") ? "D" : "U";
                Map<String, Object> schema = dictionaryAndSampleService.schemaForMessage(code, normalizedDir, true);
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(schema);
                return resourceReadResult(id, uri, "application/json", json);
            }
            if (uri.startsWith("cpes://appendix2/")) {
                String catCode = uri.substring("cpes://appendix2/".length()).trim();
                Map<String, Object> data = knowledgeBaseService.lookupAppendixCode(catCode, "", "", false, 200);
                if (Integer.valueOf(0).equals(data.get("totalMatched"))) {
                    return jsonRpcError(id, -32002, "Appendix-2 category not found: " + catCode);
                }
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(data);
                return resourceReadResult(id, uri, "application/json", json);
            }
            return jsonRpcError(id, -32002, "Unknown resource URI: " + uri);
        } catch (Exception ex) {
            return jsonRpcError(id, -32002, "读取资源失败 [" + uri + "]: " + ex.getMessage());
        }
    }

    private Map<String, Object> resourceReadResult(Object id, String uri, String mimeType, String text) {
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("uri", uri);
        item.put("mimeType", mimeType);
        item.put("text", text);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("contents", Collections.singletonList(item));
        return jsonRpcResult(id, result);
    }

    private Map<String, Object> resourceTemplate(String uriTemplate, String name, String description, String mimeType) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("uriTemplate", uriTemplate);
        m.put("name", name);
        m.put("description", description);
        m.put("mimeType", mimeType);
        return m;
    }

    // ==================== MCP Prompts 实现 ====================

    private Map<String, Object> buildPromptsListResult() {
        List<Map<String, Object>> prompts = new ArrayList<Map<String, Object>>();
        prompts.add(promptDescriptor(
            "cpes_implement_message",
            "按 CPES V1.4 官方规范编写报文组装/解析代码并验证合规性",
            Arrays.asList(
                promptArg("messageCode", "目标 CPES 报文号（如 NES.006.001 / CES.004.002 / CIM.031.001）", true),
                promptArg("direction", "报文方向：U(上行) 或 D(下行)，默认 U", false),
                promptArg("language", "目标开发语言（如 Java / Python / Go），默认 Java", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_diagnose_issue",
            "结合因果泳道、错误码库与官方 V1.4 规范定位联调故障根因",
            Arrays.asList(
                promptArg("target", "33 位 MsgId、30 位票据包号或异常主键", true),
                promptArg("symptom", "可选补充现象描述或被测系统报错日志", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_review_compliance",
            "对照 CPES V1.4 官方规范、状态流转表与业务校验规则审查代码合规性",
            Arrays.asList(
                promptArg("businessScenario", "待审查的业务场景（如 拆包背书 / 质押式回购 / 追索清偿 / 贸易背景登记）", true),
                promptArg("messageCode", "可选关联报文号", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_design_test_plan",
            "为指定票据业务设计正向/边界/负向/混沌测试方案并输出可执行联调剧本",
            Arrays.asList(
                promptArg("businessScenario", "目标业务场景（如 买断贴现 / 匿名点击回购 / 到期提示付款拒付追索）", true),
                promptArg("channelCode", "可选目标外部 6 位渠道号", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_onboard_channel",
            "引导完成新接入渠道三级安全门禁体检、入网办理与个人工作站名片绑定",
            Arrays.asList(
                promptArg("channelCode", "目标 6 位业务办理渠道代码", true),
                promptArg("devName", "可选开发者/工作站名称", false),
                promptArg("callbackUrl", "可选本机下行回调 URL", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_wish_make_bills",
            "内网 AI 一句话许愿式自由组合造票（支持批量、三方主体、背书/回头/拆包/贴现/调期自由叠加）",
            Arrays.asList(
                promptArg("wish", "自然语言造票愿望（如：出3张50万银票，出票人A，承兑人兴业，收票人B，背书2手，回头票，拆包3笔，明日到期）", true),
                promptArg("channelCode", "可选目标外部 6 位交付渠道号", false),
                promptArg("dryRun", "可选：是否先预演确认再执行（true/false，默认 false）", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_downlink_callback_debug",
            "专项排查“收不到下行回调”全链路卡点（门禁 → 智能分流 → Outbox → 混沌 → 连通探针）",
            Arrays.asList(
                promptArg("channelCode", "目标外部 6 位业务办理渠道代码", true),
                promptArg("packageNo", "可选关联 30 位票据包号或 33 位 MsgId", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_trade_and_rediscount_walkthrough",
            "转贴现/回购/再贴现端到端演练与公式/授信水位核验引导",
            Arrays.asList(
                promptArg("businessType", "目标交易类型：BT01(转贴现) / BT02(质押式回购) / BT03(买断式回购) / RBT01(买断再贴现) / RBT02(质押式再贴现)", true),
                promptArg("packageNo", "可选已有合规银票 30 位包号（留空则先自动造一张）", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_reconciliation_audit",
            "日终 6 类批量文件与对账差异溯源巡检指引",
            Arrays.asList(
                promptArg("businessDate", "可选业务日期 yyyy-MM-dd（留空默认当前营业日）", false),
                promptArg("reconciliationId", "可选指定对账运行主键 ID", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_regression_suite_builder",
            "为指定业务域自动编排并执行带断言和 finally 清理的 JSON 回归演练剧本",
            Arrays.asList(
                promptArg("businessDomain", "目标业务域（如 拆包背书 / 质押式回购 / 混沌幂等 / 贸易背景）", true),
                promptArg("executeNow", "是否生成后立即调用 cpes_run_playbook 执行（true/false，默认 false）", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_load_test_orchestrate",
            "批量压测造票与可控 TPS 下行洪峰发射全流程编排指引",
            Arrays.asList(
                promptArg("mode", "压测模式：REAL_BUSINESS_BATCH（真实业务批量造票）或 DOWNLINK_BURST（纯下行洪峰），默认 REAL_BUSINESS_BATCH", false),
                promptArg("targetCount", "目标造票张数或洪峰报文数（1~5000），默认 100", false),
                promptArg("targetTps", "目标发送速率 TPS（0~500，0=不限速），默认 100", false),
                promptArg("channelCode", "可选目标外部 6 位渠道号（演练建议先用 LOCAL_SINK 内置靶机）", false)
            )
        ));
        prompts.add(promptDescriptor(
            "cpes_explain_business_flow",
            "完整逐跳讲解任意 CPES 业务的端到端报文流程（零遗漏含全部回执、转发、清算、通知与异常分支）",
            Arrays.asList(
                promptArg("business", "业务名称或报文号（如 背书 / 贴现 / 质押式回购 / NES.006 / CES.004 / PAM.001 / CCM.013）", true)
            )
        ));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("prompts", prompts);
        return out;
    }

    private Map<String, Object> handlePromptGet(Object id, String name, Map<String, Object> args, String profile) {
        String text;
        String description;
        if ("cpes_implement_message".equals(name)) {
            String msgCode = argOrDefault(args, "messageCode", "NES.006.001");
            String dir = argOrDefault(args, "direction", "U");
            String lang = argOrDefault(args, "language", "Java");
            description = "按 CPES V1.4 规范编写 " + msgCode + " 报文代码";
            text = "请按以下严格步骤帮我用 " + lang + " 编写并验证 CPES 报文 " + msgCode + "（方向：" + dir + "）：\n"
                + "1. 调用 `cpes_protocol_assistant(mode=\"SCHEMA\", messageCode=\"" + msgCode + "\", direction=\"" + dir + "\")` 获取完整 XSD 字段树、可选节点、choice 分支、长度/正则与枚举约束；\n"
                + "2. 调用 `cpes_kb_search(query=\"" + msgCode + "\")` 查阅 V1.4 接口分册原文中关于该报文的业务语义规则与条件必输要求；\n"
                + "3. 调用 `cpes_query_rules_and_flows(topic=\"PROTOCOL_SPEC\")` 确认 191B 定长报头、紧凑 UTF-8 XML 声明与签名规则；\n"
                + "4. 调用 `cpes_protocol_assistant(mode=\"SAMPLE\", messageCode=\"" + msgCode + "\", direction=\"" + dir + "\")` 核对标准合规 XML 样例；\n"
                + "5. 输出结构清晰的 " + lang + " 组装/解析代码，并用 `cpes_protocol_assistant(mode=\"VALIDATE\")` 验证生成的样例 0 违规。";
        } else if ("cpes_diagnose_issue".equals(name)) {
            String target = argOrDefault(args, "target", "<请提供33位MsgId或30位包号>");
            String symptom = argOrDefault(args, "symptom", "无补充");
            description = "端到端定位票据联调异常根因";
            text = "请针对目标 `" + target + "`（现象：" + symptom + "）执行完整根因诊断：\n"
                + "1. 先调用 `cpes_diagnose_trace(target=\"" + target + "\", includeMarkdown=true)` 拉取实景因果泳道、协议失败记录与混沌红标；\n"
                + "2. 如涉及渠道阻断或下行失败，调用 `cpes_check_channel_readiness` 和 `cpes_query_downlinks` 排查三级门禁与投递日志；\n"
                + "3. 结合 `cpes_query_rules_and_flows(topic=\"ERROR_CODES\")` 与 `cpes_kb_search` 对照官方 V1.4 规范给出精确根因与修复步骤。";
        } else if ("cpes_review_compliance".equals(name)) {
            String scenario = argOrDefault(args, "businessScenario", "电票流转");
            String msgCode = argOrDefault(args, "messageCode", "");
            description = "CPES V1.4 合规性代码审查";
            text = "请围绕业务场景「" + scenario + "」" + (msgCode.isEmpty() ? "" : "（报文 " + msgCode + "）") + "审查当前代码与 CPES V1.4 规范的合规性：\n"
                + "1. 调用 `cpes_query_rules_and_flows(topic=\"STATE_MACHINE\")` 与 `cpes_query_rules_and_flows(topic=\"VALIDATION_RULES\")` 核对状态流转、拆包保留与公式校验；\n"
                + "2. 调用 `cpes_kb_search(query=\"" + scenario + "\")` 与 `cpes_kb_lookup_appendix_code` 查验官方分册原文及码值枚举；\n"
                + (msgCode.isEmpty() ? "" : "3. 调用 `cpes_protocol_assistant(mode=\"SCHEMA\", messageCode=\"" + msgCode + "\")` 逐项核对 XML 节点顺序、长度与正则；\n")
                + "最后按「严重违规 / 潜在风险 / 改进建议」分级输出带规范出处的审查清单。";
        } else if ("cpes_design_test_plan".equals(name)) {
            String scenario = argOrDefault(args, "businessScenario", "背书拆包与到期提示付款");
            String ch = argOrDefault(args, "channelCode", "");
            description = "生成票据业务全维度测试方案";
            text = "请为「" + scenario + "」" + (ch.isEmpty() ? "" : "（目标渠道 " + ch + "）") + "设计完整联调测试方案：\n"
                + "1. 调用 `cpes_query_rules_and_flows(topic=\"STATE_MACHINE\")`、`BUSINESS_FLOWS`、`VALIDATION_RULES` 与 `NOTIFICATION_SCENARIOS` 梳理正向与异常分支；\n"
                + "2. 调用 `cpes_list_scenario_presets` 查看可复用的造票模板；\n"
                + "3. 输出包含「正向冒烟 / 拆包与边界 / 负向错误码 / 混沌重放与超时」的测试用例表，并给出可直接通过模拟器 MCP 执行的造票（`cpes_create_scenario_bill`）、调期（`cpes_time_warp_bill`）与混沌演练（`cpes_chaos_inject_rule` + `cpes_chaos_clear_rules`）步骤。";
        } else if ("cpes_onboard_channel".equals(name)) {
            String ch = argOrDefault(args, "channelCode", "<6位渠道号>");
            String devName = argOrDefault(args, "devName", "开发者本机");
            String cb = argOrDefault(args, "callbackUrl", "http://127.0.0.1:8088/callback");
            description = "新渠道入网与个人工作站防串台绑定";
            text = "请协助渠道 `" + ch + "` 完成安全入网与防串台配置：\n"
                + "1. 先调用 `cpes_check_channel_readiness(channelCode=\"" + ch + "\")` 体检当前证书绑定、登录会话、PKM 登记与回调状态；\n"
                + "2. 对缺失门禁依次通过 `cpes_channel_security_onboarding` 办理（`ANNOUNCE_CERT` → `LOGIN` → `PKM_REGISTER`）；\n"
                + "3. 调用 `cpes_manage_workstation(action=\"CREATE\", devName=\"" + devName + "\", channelCode=\"" + ch + "\", callbackUrl=\"" + cb + "\", bindCurrentClientIp=true, lineageEnabled=true)` 绑定个人工作站名片，避免同渠道多人联调回调串台。";
        } else if ("cpes_wish_make_bills".equals(name)) {
            String wish = argOrDefault(args, "wish", "出2张50万银票，背书2手，出票人回头，拆包3笔，明日到期");
            String ch = argOrDefault(args, "channelCode", "");
            String dryRun = argOrDefault(args, "dryRun", "false");
            description = "内网 AI 许愿式自由组合造票";
            text = "请帮我按以下自然语言愿望合成合规 CPES 测试票据：\n"
                + "> 「" + wish + "」" + (ch.isEmpty() ? "" : "（最终交付外部渠道 `" + ch + "`）") + "\n\n"
                + "执行步骤：\n"
                + "1. 如愿望中点名了特定企业或承兑银行，先调用 `cpes_list_scenario_presets` 查看 `allEnterprises` 与 `allBranches` 核实真实账号与渠道；\n"
                + "2. 调用 `cpes_create_scenario_bill`，可直接传 `wishText`（必要时结合 `presetCode=\"COMPOSABLE_RECIPE\"`、`quantity`、`drawer*/acceptor*/payee*` 与有序 `steps` 数组精确表达先后顺序"
                + (ch.isEmpty() ? "" : "，并设置 `targetChannelCode=\"" + ch + "\"`, `externalPolicy=\"INTERNAL_BUILD_HANDOFF\"`")
                + ("true".equalsIgnoreCase(dryRun) ? "，先传 `dryRun=true` 预演给我确认" : "")
                + "）；\n"
                + "3. 造票完成后，汇总汇报全部生成的 30 位票据包号（`packageNos`）、子票张数、持票人、到期日与关键流转轨迹，供我直接联调。";
        } else if ("cpes_downlink_callback_debug".equals(name)) {
            String ch = argOrDefault(args, "channelCode", "<6位渠道号>");
            String pkg = argOrDefault(args, "packageNo", "");
            description = "排查渠道 " + ch + " 下行回调未到达根因";
            text = "请按以下 5 步专项排查渠道 `" + ch + "`" + (pkg.isEmpty() ? "" : "（关联 `" + pkg + "`）") + "收不到下行回调的原因：\n"
                + "1. 调用 `cpes_check_channel_readiness(channelCode=\"" + ch + "\")` 核查三级安全门禁、CCM.014 运行态与有效回调地址；\n"
                + "2. 调用 `cpes_workstation_claim_bill(action=\"DRY_RUN\", channelCode=\"" + ch + "\"" + (pkg.isEmpty() ? "" : ", packageNo=\"" + pkg + "\"") + ")` 确认是否被 V64 个人工作站或票据包认领规则分流到其他本机地址；\n"
                + "3. 调用 `cpes_query_downlinks(targetParticipantCode=\"" + ch + "\", size=15)` 查看 Outbox 投递状态、`endpointUrl` 与 `lastErrorMessage`；\n"
                + "4. 调用 `cpes_chaos_list_rules(ruleStatus=\"ACTIVE\", targetChannelCode=\"" + ch + "\")` 排除人为注入的 DELAY/DROP_OR_FAIL/REORDER 混沌规则（如命中可调 `cpes_chaos_clear_rules` 清理）；\n"
                + "5. 调用 `cpes_query_downlink_endpoints(probe=true, targetChannelCode=\"" + ch + "\")` 执行连通性探针，如回调恢复可调用 `cpes_resend_failed_downlink` 重发。";
        } else if ("cpes_trade_and_rediscount_walkthrough".equals(name)) {
            String bt = argOrDefault(args, "businessType", "BT02");
            String pkg = argOrDefault(args, "packageNo", "");
            description = "演练票据交易/再贴现全链路 (" + bt + ")";
            text = "请带我完成 `" + bt + "` 交易/再贴现端到端演练" + (pkg.isEmpty() ? "（无现成票据，先合成合规银票）" : "（标的包号 `" + pkg + "`）") + "：\n"
                + "1. 如未指定票据，先调用 `cpes_create_scenario_bill(presetCode=\"TRADE_READY_PACKAGE\", amount=500000, externalPolicy=\"INTERNAL_ONLY\")` 合成商业银行持有且期限合规的银票；\n"
                + "2. 调用 `cpes_query_trade_eligible_bills(action=\"" + (bt.startsWith("RBT") ? "REDISCOUNT_APPLY" : "DIALOGUE_INITIATE") + "\", businessType=\"" + bt + "\")` 获取精确 `payloadFields` 与 `readyToCallArguments`（若为再贴现，同时调 `cpes_query_rediscount_quota_summary` 核查余额/月累额水位与受理关系）；\n"
                + "3. 调用 `cpes_calculate_cpes_formula(formulaType=\"" + bt + "\", ...)` 预验 `PayInt`、`SetAmt`/`SetAmt2` 与 `YieldRate`；\n"
                + "4. 调用 `cpes_trade_and_rediscount_action` 执行发起/应答或人行审批，并用 `cpes_query_trades` / `cpes_query_rediscount` 核验成交单与票据终态（质押类应为 `已质押`）。";
        } else if ("cpes_reconciliation_audit".equals(name)) {
            String bizDate = argOrDefault(args, "businessDate", "");
            String reconId = argOrDefault(args, "reconciliationId", "");
            description = "日终批量文件与对账差异审计";
            text = "请对" + (bizDate.isEmpty() ? "当前营业日" : "营业日 `" + bizDate + "`") + "执行批量文件与对账差异巡检：\n"
                + "1. 调用 `cpes_query_day_end_and_files(scope=\"all\"" + (bizDate.isEmpty() ? "" : ", businessDate=\"" + bizDate + "\"") + ")` 检查日终 7 节点状态、6 类批量文件与对账运行结果；\n"
                + "2. 调用 `cpes_query_reconciliation_and_file_meta(" + (bizDate.isEmpty() ? "" : "businessDate=\"" + bizDate + "\"") + ")` 核对外部可下载文件清单；\n"
                + (reconId.isEmpty() ? "3. 若存在差异，取对应 `reconciliationId` 与 `differenceId` 溯源本地报文/票据，并结合 `cpes_diagnose_trace` 定位根因。"
                    : "3. 调 `cpes_query_day_end_and_files(reconciliationId=" + reconId + ")` 查看差异明细并溯源本地报文/票据。");
        } else if ("cpes_regression_suite_builder".equals(name)) {
            String domain = argOrDefault(args, "businessDomain", "拆包背书与混沌幂等");
            String execNow = argOrDefault(args, "executeNow", "false");
            description = "编排可执行 JSON 回归演练剧本 (" + domain + ")";
            text = "请围绕业务域「" + domain + "」设计一份可直接执行的 CPES JSON 回归演练剧本（供 `cpes_run_playbook` 使用）：\n"
                + "1. 剧本最多 20 步 `steps`，充分利用 `{{lastPackageNo}}`、`{{lastBillId}}`、`{{lastQuoteId}}`、`{{lastChaosRuleId}}` 及自定义 `saveAs` 传递上下文；\n"
                + "2. 至少包含 1 个正向校验 `assert`（`expectOk: true` + `expectFieldEquals`）和 1 个负向异常校验 `assert`（`expectOk: false` + `expectErrorCode`）；\n"
                + "3. 如涉及混沌注入，必须在 `finallySteps` 中配置 `cpes_chaos_clear_rules` 兜底清理；\n"
                + ("true".equalsIgnoreCase(execNow)
                    ? "4. 先用 `cpes_run_playbook(dryRun=true, ...)` 预检剧本，确认无误后正式执行并汇总逐步结果。"
                    : "4. 先用 `cpes_run_playbook(dryRun=true, ...)` 校验剧本结构合法性，并把完整 JSON 展示给我确认。");
        } else if ("cpes_load_test_orchestrate".equals(name)) {
            String mode = argOrDefault(args, "mode", "REAL_BUSINESS_BATCH");
            String count = argOrDefault(args, "targetCount", "100");
            String tps = argOrDefault(args, "targetTps", "100");
            String ch = argOrDefault(args, "channelCode", "");
            description = "编排批量压测造票与下行洪峰任务 (" + mode + ")";
            text = "请按以下标准流程编排并管控一次批量压测造票 / 下行洪峰任务（模式：`" + mode + "`，量级：`" + count + "`，速率：`" + tps + " TPS`"
                + (ch.isEmpty() ? "" : "，目标渠道：`" + ch + "`") + "）：\n"
                + "1. 先调用 `cpes_load_test_catalog` 查看全部双模式模板、可用外部渠道、工作站与内置压测回环靶机（`LOCAL_SINK`）现状；\n"
                + "2. 调用 `cpes_load_test_create_run` 创建任务（推荐先用 `fireMode=\"STAGED_BURST\"` 蓄水，演练目标首选 `destinationMode=\"LOCAL_SINK\"`"
                + (ch.isEmpty() ? "" : "，或指定 `targetChannelCode=\"" + ch + "\"`") + "）；\n"
                + "3. 调用 `cpes_load_test_query(runId=...)` 观察准备进度进入 `READY_TO_FIRE` 后，调用 `cpes_load_test_control(action=\"FIRE\", runId=...)` 一键开闸发射；\n"
                + "4. 发射过程中可随时通过 `cpes_load_test_control` 执行 `UPDATE_RATE` 动态调速、`PAUSE`/`RESUME` 暂停恢复或 `STOP` 急停，并用 `cpes_load_test_query(runId=..., includeItems=true, includeSink=true)` 汇总实时 TPS、成功率与 P50/P95/P99 延迟分布；\n"
                + "5. 若需清理压测批次数据，调用 `cpes_load_test_control(action=\"CLEANUP\", runId=...)`。";
        } else if ("cpes_explain_business_flow".equals(name)) {
            String biz = argOrDefault(args, "business", "背书");
            description = "完整逐跳解析业务「" + biz + "」的 CPES 报文交互流程";
            text = "请完整、零遗漏地为我讲解 CPES 业务「" + biz + "」的端到端报文交互流程：\n"
                + "1. 调用 " + (AiToolProfile.isSmartFamily(profile)
                    ? "`cpes_smart_knowledge(mode=\"RULES\", topic=\"BUSINESS_FLOWS\", query=\"" + biz + "\")`"
                    : "`cpes_query_rules_and_flows(topic=\"BUSINESS_FLOWS\", keyword=\"" + biz + "\")`")
                + "；若按报文号查询则同时传入 `messageCode`；\n"
                + "2. 严格按返回结果中 `steps` 的先后顺序，以表格或编号清单**逐条列出全部报文**（包括每一次 `CIM.001.002` / `CES.010.002` 受理回执、`CIM.003.002` 业务转发、`CIM.025.001` 票据详情、`CIM.004.002` 应答与结果转发、`CAS.001.002` 资金清算），写清每一步的方向（上行/下行）、发送方→接收方、精确报文号、关键字段与票据状态变化，**严禁合并或省略中间报文**；\n"
                + "3. 单独列出 `failureBranch`（校验失败/拒签分支）、`extraBranches`（如撤销 `CIM.002.002`、同机构分支、DVP/FOP 差异、日终超时分支）以及自动关联的 `relatedNotifications`（`CIM.018.001` NT / `CIM.019.001` AR 通知）；\n"
                + "4. 如需核对具体 XML 节点或官方分册原文，可继续依据 `relatedKbDocs` 调用知识库或 XSD 助手补充说明。";
        } else {
            return jsonRpcError(id, -32602, "Prompt not found: " + name);
        }

        if (AiToolProfile.isSmartFamily(profile)) {
            text = adaptPromptForSmartProfile(text);
        }

        Map<String, Object> content = new LinkedHashMap<String, Object>();
        content.put("type", "text");
        content.put("text", text);
        Map<String, Object> message = new LinkedHashMap<String, Object>();
        message.put("role", "user");
        message.put("content", content);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("description", description);
        result.put("messages", Collections.singletonList(message));
        return jsonRpcResult(id, result);
    }

    /**
     * 将面向全量视图编写的专家 Prompt 中的旧原子工具名按 {@code smart} 视图 29 工具自动对齐，
     * 避免大模型在 {@code profile=smart} 会话中看到未在 {@code tools/list} 暴露的工具名而产生选工具犹豫。
     */
    private static String adaptPromptForSmartProfile(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        String out = raw;
        out = out.replace("cpes_protocol_assistant(", "cpes_smart_protocol_tools(");
        out = out.replace("cpes_calculate_cpes_formula(", "cpes_smart_protocol_tools(mode=\"FORMULA\", ");
        out = out.replace("cpes_kb_search(", "cpes_smart_knowledge(mode=\"SEARCH\", ");
        out = out.replace("`cpes_kb_search`", "`cpes_smart_knowledge(mode=\"SEARCH\", ...)`");
        out = out.replace("`cpes_kb_lookup_appendix_code`", "`cpes_smart_knowledge(mode=\"APPENDIX2\", ...)`");
        out = out.replace("cpes_query_rules_and_flows(", "cpes_smart_knowledge(mode=\"RULES\", ");
        out = out.replace("cpes_check_channel_readiness(", "cpes_smart_inspect_channel(sections=[\"readiness\",\"endpoints\"], ");
        out = out.replace("`cpes_check_channel_readiness`", "`cpes_smart_inspect_channel`");
        out = out.replace("cpes_query_downlinks(targetParticipantCode=", "cpes_smart_query_messages(scope=\"DOWNLINKS\", channelCode=");
        out = out.replace("cpes_query_downlinks(", "cpes_smart_query_messages(scope=\"DOWNLINKS\", ");
        out = out.replace("`cpes_query_downlinks`", "`cpes_smart_query_messages(scope=\"DOWNLINKS\")`");
        out = out.replace("cpes_query_downlink_endpoints(probe=true, targetChannelCode=", "cpes_smart_inspect_channel(sections=[\"endpoints\"], probe=true, channelCode=");
        out = out.replace("cpes_query_downlink_endpoints(", "cpes_smart_inspect_channel(sections=[\"endpoints\"], ");
        out = out.replace("`cpes_resend_failed_downlink`", "`cpes_smart_ops_recover(action=\"RESEND_DOWNLINK\", outboxId=...)`");
        out = out.replace("`cpes_list_scenario_presets`", "`cpes_smart_query_ops(scope=\"SCENARIO_PRESETS\")`");
        out = out.replace("`cpes_time_warp_bill`", "`cpes_smart_time_warp`");
        out = out.replace("cpes_chaos_list_rules(ruleStatus=\"ACTIVE\", targetChannelCode=", "cpes_smart_query_ops(scope=\"CHAOS_RULES\", status=\"ACTIVE\", channelCode=");
        out = out.replace("cpes_chaos_list_rules(", "cpes_smart_query_ops(scope=\"CHAOS_RULES\", ");
        out = out.replace("`cpes_chaos_inject_rule`", "`cpes_smart_chaos(action=\"INJECT\", ...)`");
        out = out.replace("`cpes_chaos_clear_rules`", "`cpes_smart_chaos(action=\"CLEAR\", ...)`");
        out = out.replace("cpes_manage_workstation(", "cpes_smart_workstation_routing(scope=\"WORKSTATION\", ");
        out = out.replace("cpes_workstation_claim_bill(action=\"DRY_RUN\", ", "cpes_smart_query_ops(scope=\"ROUTING_DRY_RUN\", ");
        out = out.replace("cpes_workstation_claim_bill(", "cpes_smart_workstation_routing(scope=\"CLAIM\", ");
        out = out.replace("cpes_query_trade_eligible_bills(", "cpes_smart_query_ledger(ledgerType=\"TRADE_ELIGIBLE\", ");
        out = out.replace("`cpes_query_rediscount_quota_summary`", "`cpes_smart_query_ledger(ledgerType=\"REDISCOUNT_QUOTA\")`");
        out = out.replace("`cpes_query_trades`", "`cpes_smart_query_ledger(ledgerType=\"TRADES\")`");
        out = out.replace("`cpes_query_rediscount`", "`cpes_smart_query_ledger(ledgerType=\"REDISCOUNT\")`");
        out = out.replace("cpes_query_day_end_and_files(scope=\"all\"", "cpes_smart_query_day_end(scope=\"OVERVIEW\"");
        out = out.replace("cpes_query_day_end_and_files(", "cpes_smart_query_day_end(");
        out = out.replace("cpes_query_reconciliation_and_file_meta(", "cpes_smart_query_day_end(scope=\"FILES_AND_RECON\", ");
        out = out.replace("`cpes_load_test_catalog`", "`cpes_smart_load_test_query(view=\"CATALOG\")`");
        out = out.replace("cpes_load_test_query(", "cpes_smart_load_test_query(");
        return out;
    }

    private Map<String, Object> promptDescriptor(String name, String description, List<Map<String, Object>> arguments) {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("name", name);
        p.put("description", description);
        p.put("arguments", arguments);
        return p;
    }

    private Map<String, Object> promptArg(String name, String description, boolean required) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("name", name);
        a.put("description", description);
        a.put("required", required);
        return a;
    }

    private static String argOrDefault(Map<String, Object> args, String key, String fallback) {
        if (args == null || args.get(key) == null) {
            return fallback;
        }
        String val = String.valueOf(args.get(key)).trim();
        return val.isEmpty() ? fallback : val;
    }

    private void verifyAccessOrRecordDenied(
        HttpServletRequest request,
        String channelType,
        String endpoint,
        String clientIp,
        Map<String, Object> body
    ) {
        try {
            accessPolicyService.verifyRequestAccess(request);
        } catch (AiAccessException ex) {
            toolRegistry.recordDeniedAudit(
                channelType,
                endpoint,
                clientIp,
                body,
                ex.getCode() + ": " + ex.getMessage()
            );
            throw ex;
        }
    }

    private static boolean isNotification(String method, Object id) {
        return id == null || method.startsWith("notifications/");
    }

    private static Map<String, Object> jsonRpcResult(Object id, Object result) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("jsonrpc", "2.0");
        out.put("id", id);
        out.put("result", result);
        return out;
    }

    private static Map<String, Object> jsonRpcError(Object id, int code, String message) {
        Map<String, Object> err = new LinkedHashMap<String, Object>();
        err.put("code", code);
        err.put("message", message);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("jsonrpc", "2.0");
        out.put("id", id);
        out.put("error", err);
        return out;
    }
}
