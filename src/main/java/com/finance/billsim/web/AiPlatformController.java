package com.finance.billsim.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.service.AiAccessException;
import com.finance.billsim.service.AiAccessPolicyService;
import com.finance.billsim.service.AiPlaybookService;
import com.finance.billsim.service.AiSkillAndOpenApiService;
import com.finance.billsim.service.AiToolDefinition;
import com.finance.billsim.service.AiToolExecutionResult;
import com.finance.billsim.service.AiToolProfile;
import com.finance.billsim.service.AiToolRegistry;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 双模 AI 接入中心管理与执行 HTTP API（对应设计文档 33 第三期）。
 *
 * <p>覆盖第 1 档 OpenAPI 3.0 导出、第 2 档动态 {@code SKILL.md} 与 PowerShell/Bash CLI 下载、
 * 语义化工具执行（{@code POST /api/ai/tools/{toolName}}）、运行时总开关与访问口令管理、
 * 通用 JSON 演练剧本执行、Markdown 诊断包生成与实时 AI 工具调用审计流查询。
 */
@RestController
@RequestMapping("/api/ai")
public class AiPlatformController {
    private final AiToolRegistry toolRegistry;
    private final AiAccessPolicyService accessPolicyService;
    private final AiSkillAndOpenApiService skillAndOpenApiService;
    private final AiPlaybookService playbookService;
    private final McpServerController mcpServerController;
    private final ObjectMapper objectMapper;

    /**
     * 构造 AI 接入中心控制器。
     */
    public AiPlatformController(
        AiToolRegistry toolRegistry,
        AiAccessPolicyService accessPolicyService,
        AiSkillAndOpenApiService skillAndOpenApiService,
        AiPlaybookService playbookService,
        McpServerController mcpServerController,
        ObjectMapper objectMapper
    ) {
        this.toolRegistry = toolRegistry;
        this.accessPolicyService = accessPolicyService;
        this.skillAndOpenApiService = skillAndOpenApiService;
        this.playbookService = playbookService;
        this.mcpServerController = mcpServerController;
        this.objectMapper = objectMapper;
    }

    /**
     * AI 接入中心首页概览（配置状态、工具统计、两档接入片段与最近 24h 审计统计）。
     *
     * @param profile 可选视图标识（默认 {@code smart} 用于计算当前激活视图统计；原始全量统计仍由 {@code totalToolCount} 保持兼容）。
     * @param request 当前 HTTP 请求（用于推导外部可访问 {@code baseUrl}）。
     * @return 概览视图映射。
     */
    @GetMapping("/overview")
    public Map<String, Object> overview(
        @RequestParam(name = "profile", required = false) String profile,
        HttpServletRequest request
    ) {
        String baseUrl = resolveBaseUrl(request);
        List<AiToolDefinition> defs = toolRegistry.listDefinitions();
        int readCount = 0;
        int writeCount = 0;
        Map<String, Integer> categoryCounts = new LinkedHashMap<String, Integer>();
        for (AiToolDefinition d : defs) {
            if (AiToolDefinition.ACCESS_READ.equals(d.getAccessMode())) {
                readCount++;
            } else {
                writeCount++;
            }
            Integer prev = categoryCounts.get(d.getCategoryLabel());
            categoryCounts.put(d.getCategoryLabel(), prev == null ? 1 : prev + 1);
        }

        List<AiToolDefinition> smartDefs = toolRegistry.listDefinitionsByProfile(AiToolProfile.PROFILE_SMART);
        int smartReadCount = 0;
        int smartWriteCount = 0;
        for (AiToolDefinition d : smartDefs) {
            if (AiToolDefinition.ACCESS_READ.equals(d.getAccessMode())) {
                smartReadCount++;
            } else {
                smartWriteCount++;
            }
        }

        String effectiveProfile = (profile == null || profile.trim().isEmpty())
            ? AiToolProfile.PROFILE_SMART
            : AiToolProfile.normalize(profile);
        List<AiToolDefinition> activeDefs = toolRegistry.listDefinitionsByProfile(effectiveProfile);
        int activeReadCount = 0;
        int activeWriteCount = 0;
        for (AiToolDefinition d : activeDefs) {
            if (AiToolDefinition.ACCESS_READ.equals(d.getAccessMode())) {
                activeReadCount++;
            } else {
                activeWriteCount++;
            }
        }

        Map<String, Object> auditPage = toolRegistry.queryAudit(null, null, null, null, 0, 1);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("baseUrl", baseUrl);
        out.put("config", accessPolicyService.configView());
        out.put("totalToolCount", defs.size());
        out.put("readToolCount", readCount);
        out.put("controlledWriteToolCount", writeCount);
        out.put("smartToolCount", smartDefs.size());
        out.put("smartReadToolCount", smartReadCount);
        out.put("smartWriteToolCount", smartWriteCount);
        out.put("activeProfile", effectiveProfile);
        out.put("activeToolCount", activeDefs.size());
        out.put("activeReadToolCount", activeReadCount);
        out.put("activeWriteToolCount", activeWriteCount);
        out.put("categoryCounts", categoryCounts);
        out.put("activeSseSessions", mcpServerController.activeSseSessionCount());
        out.put("auditStats", auditPage.get("stats"));
        out.put("profiles", AiToolProfile.catalog(defs));
        out.put("playbookPresets", playbookService.listPresetCatalog());
        out.put("endpoints", buildEndpointsSummary(baseUrl));
        out.put("samplePlaybook", playbookService.buildDefaultSamplePlaybook(effectiveProfile));
        return out;
    }

    /**
     * 读取当前 AI 接入运行时配置（脱敏返回口令状态）。
     *
     * @return 运行时配置映射。
     */
    @GetMapping("/config")
    public Map<String, Object> getConfig() {
        return accessPolicyService.configView();
    }

    /**
     * 更新运行时总开关 {@code ai.mcp.enabled} 与可选访问口令 {@code ai.mcp.token}。
     *
     * @param body 包含 {@code enabled}、{@code token}、{@code clearToken} 的配置载荷。
     * @return 更新后的脱敏配置快照。
     */
    @PutMapping("/config")
    public Map<String, Object> updateConfig(@RequestBody(required = false) Map<String, Object> body) {
        Boolean enabled = null;
        String token = null;
        boolean clearToken = false;
        if (body != null) {
            if (body.containsKey("enabled") && body.get("enabled") != null) {
                enabled = Boolean.TRUE.equals(body.get("enabled"))
                    || "true".equalsIgnoreCase(String.valueOf(body.get("enabled")));
            }
            if (body.containsKey("clearToken")) {
                clearToken = Boolean.TRUE.equals(body.get("clearToken"))
                    || "true".equalsIgnoreCase(String.valueOf(body.get("clearToken")));
            }
            if (body.containsKey("token") && body.get("token") != null) {
                token = String.valueOf(body.get("token"));
            }
        }
        return accessPolicyService.updateConfig(enabled, token, clearToken);
    }

    /**
     * 列出已注册的统一 AI 原子工具及 JSON Schema（支持按角色 {@code profile}、分组与读写模式过滤）。
     */
    @GetMapping("/tools")
    public Map<String, Object> listTools(
        @RequestParam(name = "profile", required = false) String profile,
        @RequestParam(name = "category", required = false) String category,
        @RequestParam(name = "accessMode", required = false) String accessMode
    ) {
        String effectiveProfile = AiToolProfile.normalize(profile);
        String catFilter = category == null ? "" : category.trim();
        String modeFilter = accessMode == null ? "" : accessMode.trim().toUpperCase(Locale.ROOT);
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (AiToolDefinition def : toolRegistry.listDefinitionsByProfile(effectiveProfile)) {
            if (!catFilter.isEmpty() && !catFilter.equalsIgnoreCase(def.getCategory())) {
                continue;
            }
            if (!modeFilter.isEmpty() && !modeFilter.equalsIgnoreCase(def.getAccessMode())) {
                continue;
            }
            items.add(def.toCatalogView());
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("profile", effectiveProfile);
        out.put("total", items.size());
        out.put("tools", items);
        return out;
    }

    /**
     * 语义化统一工具执行入口（供零依赖 CLI、OpenAPI 平台与前端在线试跑共用）。
     *
     * @param toolName 目标原子工具名。
     * @param arguments 入参 JSON 对象。
     * @param channelHeader 可选 {@code X-CPES-AI-Channel} 通道标识头。
     * @param request HTTP 请求对象。
     * @return 执行结果响应实体。
     */
    @PostMapping("/tools/{toolName}")
    public ResponseEntity<Map<String, Object>> invokeTool(
        @PathVariable("toolName") String toolName,
        @RequestBody(required = false) Map<String, Object> arguments,
        @RequestHeader(name = "X-CPES-AI-Channel", required = false) String channelHeader,
        @RequestHeader(name = "X-CPES-AI-Profile", required = false) String profileHeader,
        @RequestParam(name = "profile", required = false) String profileParam,
        HttpServletRequest request
    ) {
        String channelType = resolveRestChannel(channelHeader);
        String clientIp = accessPolicyService.resolveClientIp(request);
        String effectiveProfile = AiToolProfile.normalize(
            (profileParam != null && !profileParam.trim().isEmpty()) ? profileParam : profileHeader
        );
        try {
            accessPolicyService.verifyRequestAccess(request);
        } catch (AiAccessException ex) {
            toolRegistry.recordDeniedAudit(
                channelType,
                toolName,
                clientIp,
                arguments,
                ex.getCode() + ": " + ex.getMessage()
            );
            throw ex;
        }
        AiToolExecutionResult exec = toolRegistry.execute(toolName, arguments, channelType, clientIp, effectiveProfile);
        HttpStatus status = HttpStatus.OK;
        if (!exec.isSuccess()) {
            if ("AI_HARD_DENY".equals(exec.getErrorCode())) {
                status = HttpStatus.FORBIDDEN;
            } else if ("AI_TOOL_NOT_FOUND".equals(exec.getErrorCode())) {
                status = HttpStatus.NOT_FOUND;
            } else if (AiToolRegistry.STATUS_DENIED.equals(exec.getResultStatus())) {
                status = HttpStatus.FORBIDDEN;
            } else {
                status = HttpStatus.BAD_REQUEST;
            }
        }
        return ResponseEntity.status(status).body(exec.toResponseMap());
    }

    /**
     * 导出自动生成的 OpenAPI 3.0.3 JSON 文档（支持按 {@code ?profile=} 与 {@code ?accessMode=} 裁剪导出）。
     */
    @GetMapping(value = "/openapi.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> openApi(
        @RequestParam(name = "profile", required = false) String profile,
        @RequestParam(name = "accessMode", required = false) String accessMode,
        HttpServletRequest request
    ) {
        return skillAndOpenApiService.buildOpenApiSpec(resolveBaseUrl(request), profile, accessMode);
    }

    /**
     * 导出动态生成的 {@code SKILL.md} 操作手册（支持按 {@code ?profile=} 视图裁剪）。
     */
    @GetMapping("/skill.md")
    public ResponseEntity<byte[]> skillMarkdown(
        @RequestParam(name = "profile", required = false) String profile,
        @RequestParam(name = "download", defaultValue = "false") boolean download,
        HttpServletRequest request
    ) {
        String content = skillAndOpenApiService.buildSkillMarkdown(resolveBaseUrl(request), profile);
        return textDownloadResponse(content, "SKILL.md", "text/markdown; charset=UTF-8", download);
    }

    /**
     * 导出标准多文件 Agent Skill 压缩包（含 {@code SKILL.md}、PowerShell/Bash CLI 与参考 JSON）。
     */
    @GetMapping(value = "/skill-bundle.zip", produces = "application/zip")
    public ResponseEntity<byte[]> skillBundleZip(
        @RequestParam(name = "profile", required = false) String profile,
        HttpServletRequest request
    ) {
        String effectiveProfile = AiToolProfile.normalize(profile);
        byte[] zipBytes = skillAndOpenApiService.buildSkillBundleZip(resolveBaseUrl(request), effectiveProfile);
        String filename = "cpes-ai-skill-" + effectiveProfile + ".zip";
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CONTENT_TYPE, "application/zip");
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build());
        return new ResponseEntity<byte[]>(zipBytes, headers, HttpStatus.OK);
    }

    /**
     * 导出 Windows PowerShell 5.1 零依赖 CLI 脚本。
     *
     * @param download 为 {@code true} 时添加附件下载响应头。
     * @param request HTTP 请求对象。
     * @return UTF-8 脚本响应。
     */
    @GetMapping("/cli/cpes-ai.ps1")
    public ResponseEntity<byte[]> powerShellCli(
        @RequestParam(name = "download", defaultValue = "false") boolean download,
        HttpServletRequest request
    ) {
        String content = skillAndOpenApiService.buildPowerShellCli(resolveBaseUrl(request));
        return textDownloadResponse(content, "cpes-ai.ps1", "text/plain; charset=UTF-8", download);
    }

    /**
     * 导出 Linux / macOS / Git Bash 零依赖 CLI 脚本。
     *
     * @param download 为 {@code true} 时添加附件下载响应头。
     * @param request HTTP 请求对象。
     * @return UTF-8 脚本响应。
     */
    @GetMapping("/cli/cpes-ai.sh")
    public ResponseEntity<byte[]> bashCli(
        @RequestParam(name = "download", defaultValue = "false") boolean download,
        HttpServletRequest request
    ) {
        String content = skillAndOpenApiService.buildBashCli(resolveBaseUrl(request));
        return textDownloadResponse(content, "cpes-ai.sh", "text/plain; charset=UTF-8", download);
    }

    /**
     * 分页查询实时 AI 工具调用审计流。
     *
     * @param channelType 调用通道过滤。
     * @param toolName 工具名精确过滤。
     * @param resultStatus 结果状态过滤。
     * @param keyword 模糊搜索关键字。
     * @param page 页码，从 0 开始。
     * @param size 每页条数。
     * @return 分页审计列表与 24h 统计。
     */
    @GetMapping("/audit")
    public Map<String, Object> audit(
        @RequestParam(name = "channelType", required = false) String channelType,
        @RequestParam(name = "toolName", required = false) String toolName,
        @RequestParam(name = "resultStatus", required = false) String resultStatus,
        @RequestParam(name = "keyword", required = false) String keyword,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return toolRegistry.queryAudit(channelType, toolName, resultStatus, keyword, page, size);
    }

    /**
     * 生成可直接粘贴至公司内部纯聊天网页（DeepSeek V4.1 Flash）的 Markdown 诊断包。
     *
     * @param body 包含 {@code target}、{@code messageInstanceId}、{@code failureId} 或 {@code packageNo} 的请求体。
     * @return 包含结构化诊断数据与 {@code markdown} 文本的映射。
     */
    @PostMapping("/diagnostic-bundle")
    public Map<String, Object> diagnosticBundle(@RequestBody(required = false) Map<String, Object> body) {
        String target = body == null || body.get("target") == null ? "" : String.valueOf(body.get("target")).trim();
        String packageNo = body == null || body.get("packageNo") == null ? "" : String.valueOf(body.get("packageNo")).trim();
        Long messageId = parseLong(body == null ? null : body.get("messageInstanceId"));
        Long failureId = parseLong(body == null ? null : body.get("failureId"));
        if (target.isEmpty() && packageNo.isEmpty() && messageId == null && failureId == null) {
            throw new AiAccessException(
                HttpStatus.BAD_REQUEST,
                "DIAGNOSTIC_TARGET_REQUIRED",
                "请输入 33 位 MsgId、30 位票据包号或异常 ID 后再生成诊断包"
            );
        }
        return toolRegistry.diagnoseTarget(target, messageId, failureId, packageNo, true);
    }

    /**
     * 导入并按顺序执行一份可移植 JSON 演练剧本（最多 20 步 + 5 步 finallySteps，支持递归变量、saveAs 与断言）。
     */
    @PostMapping("/playbooks/run")
    public Map<String, Object> runPlaybook(
        @RequestBody(required = false) Map<String, Object> body,
        HttpServletRequest request
    ) {
        String clientIp = accessPolicyService.resolveClientIp(request);
        try {
            accessPolicyService.verifyRequestAccess(request);
        } catch (AiAccessException ex) {
            toolRegistry.recordDeniedAudit(
                AiToolRegistry.CHANNEL_AI_REST,
                "playbook_run",
                clientIp,
                body,
                ex.getCode() + ": " + ex.getMessage()
            );
            throw ex;
        }
        return playbookService.executePlaybook(body, toolRegistry, AiToolRegistry.CHANNEL_AI_REST, clientIp);
    }

    private Map<String, String> buildEndpointsSummary(String baseUrl) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        map.put("mcpStreamableHttp", baseUrl + "/mcp");
        map.put("mcpSse", baseUrl + "/mcp/sse");
        map.put("mcpMessages", baseUrl + "/mcp/messages");
        map.put("openApi", baseUrl + "/api/ai/openapi.json");
        map.put("skillMarkdown", baseUrl + "/api/ai/skill.md");
        map.put("skillBundleZip", baseUrl + "/api/ai/skill-bundle.zip");
        map.put("cliPowerShell", baseUrl + "/api/ai/cli/cpes-ai.ps1");
        map.put("cliBash", baseUrl + "/api/ai/cli/cpes-ai.sh");
        map.put("toolRestPattern", baseUrl + "/api/ai/tools/{toolName}");
        return map;
    }

    private ResponseEntity<byte[]> textDownloadResponse(
        String content,
        String fileName,
        String contentType,
        boolean download
    ) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CONTENT_TYPE, contentType);
        if (download) {
            headers.setContentDisposition(ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build());
        }
        return new ResponseEntity<byte[]>(content.getBytes(StandardCharsets.UTF_8), headers, HttpStatus.OK);
    }

    private String resolveBaseUrl(HttpServletRequest request) {
        if (request == null) {
            return "http://localhost:8080";
        }
        String scheme = request.getScheme();
        String host = request.getServerName();
        int port = request.getServerPort();
        boolean defaultPort = ("http".equalsIgnoreCase(scheme) && port == 80)
            || ("https".equalsIgnoreCase(scheme) && port == 443);
        return scheme + "://" + host + (defaultPort ? "" : ":" + port);
    }

    private static String resolveRestChannel(String header) {
        if (header == null || header.trim().isEmpty()) {
            return AiToolRegistry.CHANNEL_AI_REST;
        }
        String upper = header.trim().toUpperCase(Locale.ROOT);
        if (AiToolRegistry.CHANNEL_AI_CLI.equals(upper)) {
            return AiToolRegistry.CHANNEL_AI_CLI;
        }
        return AiToolRegistry.CHANNEL_AI_REST;
    }

    private static Long parseLong(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        String s = String.valueOf(val).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
