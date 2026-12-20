package com.finance.billsim.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.web.OnboardingController;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 动态 OpenAPI 3.0.3 Schema、面向内网 DeepSeek V4.1 Flash 的 {@code SKILL.md} 操作手册、
 * 标准多文件 Skill 压缩包（{@code skill-bundle.zip}）与零依赖跨平台 CLI 脚本
 * （{@code cpes-ai.ps1} / {@code cpes-ai.sh}）生成服务。
 *
 * <p>每次请求均从 {@link AiToolRegistry}、{@link AiToolProfile} 与当前实时运行环境
 * （营业日、已报备渠道、内外场常用测试账号、门禁与口令开关）动态渲染，确保文档、Schema 与脚本和真实后端接口永远零漂移。
 */
@Service
public class AiSkillAndOpenApiService {
    private final AiToolRegistry toolRegistry;
    private final AiAccessPolicyService accessPolicyService;
    private final OnboardingController onboardingController;
    private final BusinessSubjectMapper businessSubjectMapper;
    private final AiPlaybookService playbookService;
    private final ObjectMapper objectMapper;

    @Autowired
    public AiSkillAndOpenApiService(
        AiToolRegistry toolRegistry,
        AiAccessPolicyService accessPolicyService,
        OnboardingController onboardingController,
        BusinessSubjectMapper businessSubjectMapper,
        AiPlaybookService playbookService,
        ObjectMapper objectMapper
    ) {
        this.toolRegistry = toolRegistry;
        this.accessPolicyService = accessPolicyService;
        this.onboardingController = onboardingController;
        this.businessSubjectMapper = businessSubjectMapper;
        this.playbookService = playbookService;
        this.objectMapper = objectMapper;
    }

    /**
     * 自动从 {@link AiToolRegistry} 生成全量标准 OpenAPI 3.0.3 JSON 文档。
     */
    public Map<String, Object> buildOpenApiSpec(String baseUrl) {
        return buildOpenApiSpec(baseUrl, AiToolProfile.PROFILE_ALL, null);
    }

    /**
     * 按可选角色 Profile 与读写模式裁剪生成 OpenAPI 3.0.3 JSON 文档（含统一响应 Schema、Playbook 与诊断包端点）。
     *
     * @param baseUrl 当前模拟器可访问的基础 URL。
     * @param profile 可选角色视图（all / dev / qa / trade / readonly）。
     * @param accessMode 可选读写模式过滤（READ / CONTROLLED_WRITE）。
     * @return OpenAPI 3.0.3 文档对象树。
     */
    public Map<String, Object> buildOpenApiSpec(String baseUrl, String profile, String accessMode) {
        String cleanBase = stripTrailingSlash(baseUrl);
        String effectiveProfile = AiToolProfile.normalize(profile);
        String modeFilter = accessMode == null ? "" : accessMode.trim().toUpperCase(Locale.ROOT);
        List<AiToolDefinition> allForProfile = toolRegistry.listDefinitionsByProfile(effectiveProfile);
        List<AiToolDefinition> tools = new ArrayList<AiToolDefinition>();
        for (AiToolDefinition def : allForProfile) {
            if (!modeFilter.isEmpty() && !modeFilter.equalsIgnoreCase(def.getAccessMode())) {
                continue;
            }
            tools.add(def);
        }

        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("openapi", "3.0.3");

        Map<String, Object> info = new LinkedHashMap<String, Object>();
        info.put("title", "CPES 电票仿真模拟器 AI 原子工具 API [" + effectiveProfile + "]");
        info.put("version", "1.2.0");
        info.put(
            "description",
            "当前视图：" + AiToolProfile.labelOf(effectiveProfile) + "，共暴露 " + tools.size()
                + " 个 CPES 电票仿真器原子工具（支持按 ?profile=dev|qa|trade|readonly 裁剪以适配限制插件工具数的企业 AI 平台）。"
        );
        root.put("info", info);

        Map<String, Object> server = new LinkedHashMap<String, Object>();
        server.put("url", cleanBase);
        server.put("description", "当前 CPES 电票仿真模拟器实例");
        root.put("servers", Collections.singletonList(server));

        Map<String, Object> paths = new LinkedHashMap<String, Object>();
        for (AiToolDefinition def : tools) {
            Map<String, Object> postOp = new LinkedHashMap<String, Object>();
            postOp.put("operationId", def.getName());
            postOp.put("summary", def.getTitle());
            postOp.put("description", def.getDescription() + "（安全约束：" + def.getSafetyConstraint() + "）");
            postOp.put("tags", Collections.singletonList(def.getCategoryLabel()));

            Map<String, Object> reqContent = new LinkedHashMap<String, Object>();
            Map<String, Object> media = new LinkedHashMap<String, Object>();
            media.put("schema", def.getInputSchema());
            if (!def.getExampleArguments().isEmpty()) {
                media.put("example", def.getExampleArguments());
            }
            reqContent.put("application/json", media);
            Map<String, Object> requestBody = new LinkedHashMap<String, Object>();
            requestBody.put("required", false);
            requestBody.put("content", reqContent);
            postOp.put("requestBody", requestBody);

            Map<String, Object> responses = new LinkedHashMap<String, Object>();
            responses.put("200", refResponseObject("工具执行成功（含 ok/auditId/elapsedMs/summary/data）", "#/components/schemas/AiToolExecutionResult"));
            responses.put("400", refResponseObject("参数校验失败或业务规则拒绝（含 recoveryHint 自愈引导）", "#/components/schemas/AiToolExecutionResult"));
            responses.put("401", refResponseObject("未提供访问口令或口令无效", "#/components/schemas/AiToolExecutionResult"));
            responses.put("403", refResponseObject("AI 接入总开关已关闭、readonly 限制或触及安全红线", "#/components/schemas/AiToolExecutionResult"));
            postOp.put("responses", responses);

            Map<String, Object> pathItem = new LinkedHashMap<String, Object>();
            pathItem.put("post", postOp);
            paths.put("/api/ai/tools/" + def.getName(), pathItem);
        }

        // 将编排剧本与 Markdown 诊断包端点也纳入 OpenAPI（readonly / smart-readonly 或纯 READ 过滤下仅暴露只读诊断包）
        if (!AiToolProfile.isReadOnlyProfile(effectiveProfile) && !"READ".equalsIgnoreCase(modeFilter)) {
            paths.put("/api/ai/playbooks/run", buildPlaybookPathItem());
        }
        if (!"CONTROLLED_WRITE".equalsIgnoreCase(modeFilter)) {
            paths.put("/api/ai/diagnostic-bundle", buildDiagnosticBundlePathItem());
        }
        root.put("paths", paths);

        Map<String, Object> bearer = new LinkedHashMap<String, Object>();
        bearer.put("type", "http");
        bearer.put("scheme", "bearer");
        bearer.put("description", "当模拟器启用 ai.mcp.token 时通过 Bearer 传递访问口令；内网免密模式可留空。");
        Map<String, Object> secSchemes = new LinkedHashMap<String, Object>();
        secSchemes.put("BearerAuth", bearer);
        Map<String, Object> components = new LinkedHashMap<String, Object>();
        components.put("securitySchemes", secSchemes);
        components.put("schemas", buildOpenApiComponentSchemas());
        root.put("components", components);
        if (!accessPolicyService.currentToken().isEmpty()) {
            Map<String, Object> secReq = new LinkedHashMap<String, Object>();
            secReq.put("BearerAuth", Collections.emptyList());
            root.put("security", Collections.singletonList(secReq));
        }
        return root;
    }

    /**
     * 动态生成全量免 MCP 的 AI 操作手册（{@code SKILL.md}）。
     */
    public String buildSkillMarkdown(String baseUrl) {
        return buildSkillMarkdown(baseUrl, AiToolProfile.PROFILE_ALL);
    }

    /**
     * 动态生成支持按角色 Profile 裁剪的 AI 操作手册（{@code SKILL.md}），注入实时环境地址、营业日、
     * 意图路由决策表、实时内外场测试账号速查卡、多步 SOP 配方与工具目录。
     */
    @SuppressWarnings("unchecked")
    public String buildSkillMarkdown(String baseUrl, String profile) {
        String cleanBase = stripTrailingSlash(baseUrl);
        String effectiveProfile = AiToolProfile.normalize(profile);
        Map<String, Object> env = onboardingController.onboarding();
        List<AiToolDefinition> tools = toolRegistry.listDefinitionsByProfile(effectiveProfile);
        boolean tokenRequired = !accessPolicyService.currentToken().isEmpty();
        String profileQuery = AiToolProfile.PROFILE_ALL.equals(effectiveProfile) ? "" : "?profile=" + effectiveProfile;

        StringBuilder sb = new StringBuilder();
        sb.append("---\n");
        sb.append("name: cpes-bill-simulator").append(AiToolProfile.PROFILE_ALL.equals(effectiveProfile) ? "" : "-" + effectiveProfile).append("\n");
        sb.append("description: 驱动 CPES 电票仿真模拟器完成全维度台账查询、一键场景造票、单票时空机调期、协议/SM2/XML/公式辅助、多步 Playbook 编排、混沌故障注入演练与实景因果泳道根因诊断（当前视图：")
            .append(AiToolProfile.labelOf(effectiveProfile)).append("）。\n");
        sb.append("---\n\n");
        sb.append("# CPES 电票仿真模拟器 AI 操作手册（SKILL.md）\n\n");

        sb.append("## 1. 实时环境上下文与 MCP 接入端点\n\n");
        sb.append("- **模拟器地址 (`baseUrl`)**：`").append(cleanBase).append("`\n");
        sb.append("- **环境标识**：`").append(env.get("environmentName")).append("` | **当前工具视图**：`").append(AiToolProfile.labelOf(effectiveProfile)).append("`（共 ").append(tools.size()).append(" 个工具）\n");
        sb.append("- **当前票交所营业日**：`").append(env.get("businessDate")).append("`（系统状态：`").append(env.get("systemStatus")).append("`）\n");
        sb.append("- **访问口令状态**：").append(tokenRequired ? "已启用口令校验（请设置环境变量 `CPES_AI_TOKEN` 或传 `-Token`）" : "内网免密直连").append("\n");
        sb.append("- **MCP Streamable HTTP**：`POST ").append(cleanBase).append("/mcp").append(profileQuery).append("`（支持 `?profile=smart|smart-readonly|all|dev|qa|trade|readonly` 裁剪工具集降低 Token 消耗）\n");
        sb.append("- **MCP Legacy SSE**：`GET ").append(cleanBase).append("/mcp/sse").append(profileQuery).append("` + `POST ").append(cleanBase).append("/mcp/messages?sessionId=<id>`\n");
        sb.append("- **OpenAPI 3.0.3 Schema**：`GET ").append(cleanBase).append("/api/ai/openapi.json").append(profileQuery).append("`\n");
        sb.append("- **标准 Skill 压缩包**：`GET ").append(cleanBase).append("/api/ai/skill-bundle.zip").append(profileQuery).append("`\n");
        sb.append("- **内置 MCP Resources**：`cpes://live/environment`、`cpes://live/channels`、`cpes://live/enterprises`、`cpes://live/pending-tasks`、`cpes://live/load-test`、`cpes://live/my-context`、`cpes://kb/{docId}`、`cpes://schema/{up|down}/{messageCode}`、`cpes://appendix2/{categoryCode}`、`cpes://rules/{topic}`\n");
        sb.append("- **内置 MCP Prompts（12 个）**：`cpes_wish_make_bills`、`cpes_implement_message`、`cpes_diagnose_issue`、`cpes_downlink_callback_debug`、`cpes_review_compliance`、`cpes_design_test_plan`、`cpes_onboard_channel`、`cpes_trade_and_rediscount_walkthrough`、`cpes_reconciliation_audit`、`cpes_regression_suite_builder`、`cpes_load_test_orchestrate`、`cpes_explain_business_flow`\n\n");

        // 实时外部渠道速查
        List<Map<String, Object>> extChannels = env.get("externalChannels") instanceof List
            ? (List<Map<String, Object>>) env.get("externalChannels")
            : Collections.<Map<String, Object>>emptyList();
        if (!extChannels.isEmpty()) {
            sb.append("### 当前已报备外部渠道速查\n\n");
            sb.append("| 渠道号 | 渠道名称 | 门禁就绪 | 有效回调地址 | 示例企业 |\n");
            sb.append("| --- | --- | --- | --- | --- |\n");
            for (Map<String, Object> ch : extChannels) {
                Map<String, Object> gate = ch.get("gateStatus") instanceof Map
                    ? (Map<String, Object>) ch.get("gateStatus")
                    : Collections.<String, Object>emptyMap();
                List<Map<String, Object>> ents = ch.get("enterprises") instanceof List
                    ? (List<Map<String, Object>>) ch.get("enterprises")
                    : Collections.<Map<String, Object>>emptyList();
                String entLabel = ents.isEmpty() ? "-" : String.valueOf(ents.get(0).get("customerName"));
                sb.append("| `").append(ch.get("channelCode")).append("` | ")
                    .append(ch.get("channelName")).append(" | ")
                    .append(Boolean.TRUE.equals(gate.get("businessReady")) ? "就绪" : "受限（建议先体检或代签造票）").append(" | `")
                    .append(ch.get("effectiveDownlinkUrl") == null ? "未配置" : ch.get("effectiveDownlinkUrl")).append("` | ")
                    .append(entLabel).append(" |\n");
            }
            sb.append("\n");
        }

        // 实时账号与核心枚举速查卡片
        appendLiveAccountsAndEnumsCard(sb);

        // 意图 -> 工具路由决策表（smart / smart-readonly 视图自动对齐聚合工具名）
        if (AiToolProfile.isSmartFamily(effectiveProfile)) {
            appendSmartSkillGuide(sb, cleanBase);
        } else {
        sb.append("## 2. 意图 → 工具快速路由决策表（首选链路）\n\n");
        sb.append("| 用户意图 / 场景 | 首选原子工具 / 链路 | 关键注意事项 |\n");
        sb.append("| --- | --- | --- |\n");
        sb.append("| 一句话/批量/组合造测试票 | `cpes_create_scenario_bill(wishText=...)` 或 `presetCode=COMPOSABLE_RECIPE` | 先 `dryRun=true` 预演；交付外部优先 `externalPolicy=INTERNAL_BUILD_HANDOFF` |\n");
        sb.append("| 大批量压测造票 / 下行洪峰发射 | `cpes_load_test_catalog` → `cpes_load_test_create_run` → `cpes_load_test_query` / `cpes_load_test_control` | 支持 1~5000 条蓄水开闸、动态调 TPS、暂停/急停与 `LOCAL_SINK` 内置靶机演练 |\n");
        sb.append("| 发起贴现/背书/质押/解质押/提示付款/追索 | `cpes_query_business_initiation_candidates(businessCode=...)` → `cpes_initiate_business` | 已知 `billId` 可省发起方自动反推；未指对手方传 `autoSelectReceiver=true` |\n");
        sb.append("| 转贴现/回购/再贴现全链路 | `cpes_query_trade_eligible_bills(action=...)` → `cpes_calculate_cpes_formula` → `cpes_trade_and_rediscount_action` | 金额/利息/收益率务必用公式工具核验，避免浮点误差 |\n");
        sb.append("| 测试到期/逾期/回购赎回窗口 | `cpes_time_warp_bill(packageNo=..., dueOffsetDays=1|0|-1)` | **严禁改全局营业日**，一律用单票时空机 |\n");
        sb.append("| 排查“报文失败/卡住/收不到回调” | `cpes_diagnose_trace` → `cpes_check_channel_readiness` → `cpes_workstation_claim_bill(DRY_RUN)` → `cpes_query_downlink_endpoints(probe=true)` | `cpes_diagnose_trace` 已内置聚合待办/DVP 排队/Outbox/门禁/混沌 |\n");
        sb.append("| 写 CPES 报文组装/解析代码 | `cpes_protocol_assistant(SCHEMA/SAMPLE/VALIDATE)` + `cpes_kb_search` + `cpes_kb_lookup_appendix_code` | 上下行 XSD 严格隔离；第 0 字节必须紧凑 `<?xml version=\"1.0\" encoding=\"UTF-8\"?>` |\n");
        sb.append("| 排查 XML 节点差异 / XSD 顺序错 | `cpes_diff_xml(compareWithSample=true, messageCode=..., ignoreValues=true)` | 自动检出缺失节点、多余节点与 `<xs:sequence>` 标签顺序偏差 |\n");
        sb.append("| 排查 191B 报头 / SM2 / PKCS#7 验签 | `cpes_protocol_crypto_helper(DECODE_HEADER / ENCODE_HEADER / VERIFY_SIGNATURE / SIGN_PREVIEW)` | 精确区分证书未绑定、空白格式化干扰与私钥不匹配 |\n");
        sb.append("| 批量串联多步测试并自动清理 | `cpes_run_playbook`（或 `POST /api/ai/playbooks/run`） | 支持嵌套 `{{lastBillId}}`、`saveAs`、`assert` 负向断言与 `finallySteps` 兜底清理 |\n");
        sb.append("| 等待异步清算/下行/签收完成 | `cpes_wait_and_assert(targetType=BILL_STATE|DOWNLINK_SENT|MESSAGE_ARRIVED|APPROVAL_PENDING)` | 单次调用服务端轮询 1~15 秒，省去多轮人工轮询 |\n\n");

        sb.append("## 3. 面向 AI 助手的核心操作守则（必读）\n\n");
        sb.append("1. **先查后操作**：回答业务状态或排查问题前，优先调用只读查询工具（`cpes_query_bills`、`cpes_inspect_bill` 大拆包用 `compact=true`、`cpes_query_messages`、`cpes_query_protocol_failures`、`cpes_diagnose_trace`、`cpes_check_channel_readiness`）核实事实，禁止猜测票号或错误码。\n");
        sb.append("2. **许愿式/自由组合造票与外部协同策略**：调用 `cpes_create_scenario_bill` 时，既可直接传自然语言 `wishText`（如「出3张50万银票，出票人A，背书2手，回头票，拆包3笔，明日到期」），也可传 `presetCode=COMPOSABLE_RECIPE` + `quantity` + 三方主体 + 有序 `steps` 数组（支持 `ENDORSE`/`SPLIT`/`BACK_ENDORSE`/`PLEDGE`/`PLEDGE_RELEASE`/`DISCOUNT_BUYOUT`/`DISCOUNT_REPO`/`TIME_WARP`/`DISHONOR`/`FREEZE`），传 `dryRun=true` 可先预演校验。若交付外部系统且对方未实现前置签收，优先用 `externalPolicy=INTERNAL_BUILD_HANDOFF` 或 `PROXY_AUTO_SIGN`，避免 `WAIT_REAL_EXTERNAL` 死等；如任务停在 `WAITING_EXTERNAL`，可随时调 `cpes_resume_scenario_with_proxy` 一键接管续跑。\n");
        sb.append("3. **严禁污染全局营业日**：测试到期提示付款、逾期、追索或回购解押时，一律使用单票时空机 `cpes_time_warp_bill` 平移单票日期，禁止尝试修改全局营业日。\n");
        sb.append("4. **混沌演练安全闭环**：调用 `cpes_chaos_inject_rule` 时必须显式指定 `targetChannelCode` / `targetWorkstationId` / `targetPackageNo` 至少一项作用域，TTL 不得超过 1800 秒；演练结束后**必须主动调用 `cpes_chaos_clear_rules`** 清理现场（推荐用 `cpes_run_playbook` 的 `finallySteps` 保证清理）。\n");
        sb.append("5. **权威规范知识库、协议校验与真实入站联调**：编写或排错 CPES 代码前，可先用 `cpes_kb_search` / `cpes_kb_read_section` 检索并精读内置 311 份官方 V1.4 接口分册/附录/业务指南原文，用 `cpes_kb_lookup_appendix_code` 查《附录2》全量官方 CDS 码表，用 `cpes_protocol_assistant`（`SCHEMA`/`SAMPLE`/`VALIDATE`）、`cpes_diff_xml`、`cpes_protocol_crypto_helper` 及 `cpes_query_rules_and_flows` 核对规则。真实投递 59 类报文可用 `cpes_send_raw_inbound`（支持 `autoWrapHeader=true`、`autoGenerateMsgId=true` 与 `autoSign=PTCPT_NAKED|PKCS7`）。\n");
        sb.append("6. **工作站防串台与新渠道入网**：多人共用渠道时，优先使用 `cpes_manage_workstation` 绑定开发者个人工作站名片并用 `cpes_workstation_claim_bill` / `cpes_manage_smart_routing_rules` 管理票据包认领与分流规则，禁止修改共享渠道默认回调；渠道未过三级门禁时，可用 `cpes_channel_security_onboarding` 一键完成证书绑定、登录与 PKM 登记，或用 `cpes_manage_business_subjects` 报备主体。\n");
        sb.append("7. **单步业务发起与交易/再贴现防呆铁律**：发起贴现/背书/质押/提示付款等单步业务时，优先调 `cpes_query_business_initiation_candidates(businessCode=...)` 获取 `readyToCallArguments`，或传 `billId` 由 `cpes_initiate_business` 自动反推持票企业票据账号（切勿把 9 位直连行号 `currentHolderParticipantCode` 填作企业持票账号；贴现接收方须为银行/财务公司 9 位机构代码，未指定对手方可传 `autoSelectReceiver=true` 或 `receiverKeyword`）。若写工具返回 `ok=false`，直接读取响应中的 `recoveryHint` 修正重试。\n\n");

        // 多步 SOP 实战配方
        sb.append("## 4. 标准多步 SOP 实战配方（Recipes）\n\n");
        sb.append("- **配方 A · 新渠道四步入网防串台**：`cpes_check_channel_readiness` → `cpes_channel_security_onboarding(ANNOUNCE_CERT → LOGIN → PKM_REGISTER)` → `cpes_manage_workstation(CREATE, bindCurrentClientIp=true)` → `cpes_trigger_sample_downlink(CIM.018.001)` 验证回调。\n");
        sb.append("- **配方 B · 质押式回购 / 转贴现成交与精度校验**：`cpes_create_scenario_bill(TRADE_READY_PACKAGE)` → `cpes_calculate_cpes_formula(BT02, ...)` → `cpes_trade_and_rediscount_action(DIALOGUE_INITIATE, autoRespond=true)` → `cpes_query_trades(ledger=deals, packageNo=...)`。\n");
        sb.append("- **配方 C · 混沌压测 + 兜底零残留**：调用 `cpes_run_playbook(presetName=\"CHAOS_DUPLICATE_CLEANUP\")` 或自定义剧本在 `finallySteps` 中挂 `cpes_chaos_clear_rules`。\n");
        sb.append("- **配方 D · 纯聊天窗口导出排错诊断包**：调用 `POST ").append(cleanBase).append("/api/ai/diagnostic-bundle`（传 `{\"target\":\"<MsgId或包号>\"}`）或 `cpes_diagnose_trace(includeMarkdown=true)`。\n\n");

        }

        sb.append("## 5. 第 2 档免 MCP 零依赖 CLI 速查\n\n");
        sb.append("### Windows PowerShell 5.1（支持 `-BodyFile` / `-XmlFile` 规避引号转义）\n```powershell\n");
        sb.append("# 下载零依赖脚本（仅需执行一次）\n");
        sb.append("Invoke-WebRequest \"").append(cleanBase).append("/api/ai/cli/cpes-ai.ps1\" -OutFile cpes-ai.ps1\n\n");
        sb.append("# 常用快捷子命令\n");
        sb.append("./cpes-ai.ps1 overview\n");
        sb.append("./cpes-ai.ps1 make-bill -Wish \"出2张50万银票 背书2手 出票人回头 拆包3笔 明日到期\"\n");
        sb.append("./cpes-ai.ps1 candidates -Action DISCOUNT\n");
        sb.append("./cpes-ai.ps1 initiate-business -Action DISCOUNT -BillId 1\n");
        sb.append("./cpes-ai.ps1 calc-formula -Action PLEDGED_REPO -Amount 1000000\n");
        sb.append("./cpes-ai.ps1 diff-xml -MessageCode NES.006.001 -XmlFile req.xml\n");
        sb.append("./cpes-ai.ps1 run-playbook -File playbook.json\n");
        sb.append("./cpes-ai.ps1 diagnose -Target <33位MsgId或30位包号>\n\n");
        sb.append("# 通用万能调用（支持文件传入复杂 JSON）\n");
        sb.append("./cpes-ai.ps1 call cpes_query_trades -BodyFile args.json\n");
        sb.append("```\n\n");

        sb.append("### Linux / macOS / Git Bash（支持 `@file.json` 传文件）\n```bash\n");
        sb.append("curl -sSL \"").append(cleanBase).append("/api/ai/cli/cpes-ai.sh\" -o cpes-ai.sh && chmod +x cpes-ai.sh\n");
        sb.append("./cpes-ai.sh overview\n");
        sb.append("./cpes-ai.sh run-playbook @playbook.json\n");
        sb.append("./cpes-ai.sh call cpes_query_bills '{\"size\":10}'\n");
        sb.append("```\n\n");

        sb.append("## 6. 当前视图可用原子工具目录（共 ").append(tools.size()).append(" 个）\n\n");
        sb.append("| 工具名 | 分组 | 读写 | 能力说明 | CLI 快捷提示 |\n");
        sb.append("| --- | --- | --- | --- | --- |\n");
        for (AiToolDefinition def : tools) {
            sb.append("| `").append(def.getName()).append("` | ")
                .append(def.getCategoryLabel()).append(" | ")
                .append(AiToolDefinition.ACCESS_READ.equals(def.getAccessMode()) ? "只读" : "受控写").append(" | ")
                .append(def.getDescription().replace("|", "/")).append(" | `")
                .append(def.getCliHint().replace("|", "/")).append("` |\n");
        }
        sb.append("\n> 也可直接调用 `POST ").append(cleanBase).append("/api/ai/tools/{toolName}`（JSON 请求体与上述 Schema 一致），或调用 `POST ").append(cleanBase).append("/api/ai/playbooks/run` 一次串联执行多步剧本。\n");
        return sb.toString();
    }

    private void appendSmartSkillGuide(StringBuilder sb, String cleanBase) {
        sb.append("## 2. 意图 → 工具快速路由决策表（smart 视图首选链路）\n\n");
        sb.append("| 用户意图 / 场景 | 首选工具 / 链路 | 关键注意事项 |\n");
        sb.append("| --- | --- | --- |\n");
        sb.append("| 环境全景 / 个人联调画像 / 门禁体检 | `cpes_smart_environment` → `cpes_smart_inspect_channel` | 纯只读免弹窗；`probe=true` 可主动探测回调连通性 |\n");
        sb.append("| 一句话/批量/组合造测试票 | `cpes_create_scenario_bill(wishText=...)`（查模板用 `cpes_smart_query_ops(SCENARIO_PRESETS)`） | 先 `dryRun=true` 预演；交付外部优先 `externalPolicy=INTERNAL_BUILD_HANDOFF` |\n");
        sb.append("| 大批量压测造票 / 下行洪峰发射 | `cpes_smart_load_test_query(CATALOG)` → `cpes_load_test_create_run(wishText=..., waitSeconds=10)` → `cpes_load_test_control` | 支持 1~5000 条蓄水开闸、动态调 TPS、暂停/急停与 `LOCAL_SINK` 内置靶机 |\n");
        sb.append("| 发起贴现/背书/质押/解质押/提示付款/追索 | `cpes_query_business_initiation_candidates(businessCode=...)` → `cpes_initiate_business` | 已知 `billId` 可省发起方自动反推；未指对手方传 `autoSelectReceiver=true` |\n");
        sb.append("| 转贴现/回购/再贴现全链路 | `cpes_smart_query_ledger(TRADE_ELIGIBLE)` → `cpes_smart_protocol_tools(FORMULA)` → `cpes_trade_and_rediscount_action` | 金额/利息/收益率务必用公式工具核验，避免浮点误差 |\n");
        sb.append("| 测试到期/逾期/回购赎回窗口 | `cpes_smart_time_warp(packageNo=..., dueOffsetDays=1|0|-1)`（查候选票用 `cpes_smart_query_ops(TIME_WARP_CANDIDATES)`） | **严禁改全局营业日**，一律用单票时空机 |\n");
        sb.append("| 排查“报文失败/卡住/收不到回调” | `cpes_diagnose_trace` → `cpes_smart_inspect_channel` → `cpes_smart_query_ops(ROUTING_DRY_RUN / CHAOS_RULES)` → `cpes_smart_query_messages(DOWNLINKS)` | 全链路只读免确认弹窗；修复后用 `cpes_smart_ops_recover` 重发/补收 |\n");
        sb.append("| 写 CPES 报文代码 / 查官方流程与码表 | `cpes_smart_protocol_tools(SCHEMA/SAMPLE/VALIDATE/DIFF_XML/CRYPTO)` + `cpes_smart_knowledge(SEARCH/READ/APPENDIX2/RULES)` | 查报文流程必调 `RULES` + `topic=BUSINESS_FLOWS` 零遗漏输出全部报文跳 |\n");
        sb.append("| 混沌演练与批量剧本回归 | `cpes_smart_chaos(INJECT / CLEAR)` + `cpes_run_playbook` | 必须在 `finallySteps` 挂 `cpes_smart_chaos(action=\"CLEAR\", targetChannelCode=...)` |\n");
        sb.append("| 等待异步清算/下行/签收完成 | `cpes_wait_and_assert(targetType=BILL_STATE|DOWNLINK_SENT|MESSAGE_ARRIVED|APPROVAL_PENDING)` | 单次调用服务端轮询 1~15 秒，省去多轮人工轮询 |\n\n");

        sb.append("## 3. 面向 AI 助手的核心操作守则（smart 视图必读）\n\n");
        sb.append("1. **先查后操作（15 工具纯只读免弹窗）**：排查问题前优先调用 15 个纯只读工具（`cpes_smart_environment`、`cpes_smart_inspect_channel`、`cpes_query_bills`、`cpes_smart_inspect_bill`、`cpes_smart_query_messages`、`cpes_smart_query_ledger`、`cpes_smart_query_ops`、`cpes_diagnose_trace`），禁止猜测票号或错误码。\n");
        sb.append("2. **许愿式造票与外部协同**：调 `cpes_create_scenario_bill(wishText=..., claimToCurrentWorkstation=true)`；挂起在 `WAITING_EXTERNAL` 时用 `cpes_smart_scenario_runs(action=\"RESUME_PROXY\", runId=...)` 接管续跑。\n");
        sb.append("3. **严禁污染全局营业日**：测试到期/逾期/追索或回购解押一律使用 `cpes_smart_time_warp`，禁止尝试修改全局营业日。\n");
        sb.append("4. **混沌演练安全闭环**：`cpes_smart_chaos(action=\"INJECT\", ...)` 须显式指定 `targetChannelCode` / `targetWorkstationId` / `targetPackageNo` / `billId` 之一且 TTL≤1800s；结束务必调 `cpes_smart_chaos(action=\"CLEAR\", ...)` 精准清理（推荐放进 `cpes_run_playbook` 的 `finallySteps`）。\n");
        sb.append("5. **权威规范、协议工具箱与入站联调**：查规范/流程/码表用 `cpes_smart_knowledge`；XSD/样例/预检/XML对比/191B+SM2/公式试算用 `cpes_smart_protocol_tools`；投递原始报文用 `cpes_send_raw_inbound`。\n");
        sb.append("6. **工作站防串台与新渠道入网**：查看工作站或试算分流用纯只读 `cpes_smart_query_ops(WORKSTATIONS / ROUTING_DRY_RUN)`，写维护用 `cpes_smart_workstation_routing`；渠道缺门禁用 `cpes_channel_security_onboarding(action=\"AUTO_ONBOARD_ALL\")` 一键补齐。\n");
        sb.append("7. **自愈重试**：当任意工具返回 `ok=false` 时，直接读取返回体中的 `recoveryHint`（已按 smart 视图对齐工具名与候选 ID）修正参数重试。\n\n");

        sb.append("## 4. 标准多步 SOP 实战配方（Recipes · smart 视图）\n\n");
        sb.append("- **配方 A · 新渠道一键入网防串台**：`cpes_smart_inspect_channel` → `cpes_channel_security_onboarding(action=\"AUTO_ONBOARD_ALL\")` → `cpes_smart_workstation_routing(scope=\"WORKSTATION\", action=\"CREATE\", bindCurrentClientIp=true)` → `cpes_smart_ops_recover(action=\"SAMPLE_DOWNLINK\", messageCode=\"CIM.018.001\")`。\n");
        sb.append("- **配方 B · 质押式回购 / 转贴现成交与精度校验**：`cpes_create_scenario_bill(presetCode=\"TRADE_READY_PACKAGE\")` → `cpes_smart_protocol_tools(mode=\"FORMULA\", formulaType=\"BT02\", ...)` → `cpes_trade_and_rediscount_action(action=\"DIALOGUE_INITIATE\", ...)` → `cpes_smart_query_ledger(ledgerType=\"TRADES\", ledger=\"deals\")`。\n");
        sb.append("- **配方 C · 混沌压测 + 兜底零残留**：`cpes_run_playbook(presetName=\"CHAOS_DUPLICATE_CLEANUP\")` 或在 `finallySteps` 挂 `cpes_smart_chaos(action=\"CLEAR\", targetChannelCode=...)`。\n");
        sb.append("- **配方 D · 导出排错诊断包**：`POST ").append(cleanBase).append("/api/ai/diagnostic-bundle` 或 `cpes_diagnose_trace(includeMarkdown=true)`。\n\n");
    }

    /**
     * 打包导出标准多文件 Agent Skill 压缩包（含 {@code SKILL.md}、跨平台 CLI 与参考配置），一键解压可用。
     */
    public byte[] buildSkillBundleZip(String baseUrl, String profile) {
        String cleanBase = stripTrailingSlash(baseUrl);
        String effectiveProfile = AiToolProfile.normalize(profile);
        String prefix = "cpes-bill-simulator" + (AiToolProfile.PROFILE_ALL.equals(effectiveProfile) ? "" : "-" + effectiveProfile) + "/";
        boolean tokenRequired = !accessPolicyService.currentToken().isEmpty();
        String profileQuery = AiToolProfile.PROFILE_ALL.equals(effectiveProfile) ? "" : "?profile=" + effectiveProfile;

        Map<String, Object> mcpServerDef = new LinkedHashMap<String, Object>();
        mcpServerDef.put("type", "streamable-http");
        mcpServerDef.put("url", cleanBase + "/mcp" + profileQuery);
        if (tokenRequired) {
            mcpServerDef.put("headers", Collections.singletonMap("Authorization", "Bearer <YOUR_AI_TOKEN>"));
        }
        Map<String, Object> mcpJson = Collections.<String, Object>singletonMap(
            "mcpServers",
            Collections.singletonMap("cpes-bill-simulator", mcpServerDef)
        );

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            putZipText(zos, prefix + "SKILL.md", buildSkillMarkdown(cleanBase, effectiveProfile));
            putZipText(zos, prefix + "scripts/cpes-ai.ps1", buildPowerShellCli(cleanBase));
            putZipText(zos, prefix + "scripts/cpes-ai.sh", buildBashCli(cleanBase));
            putZipText(zos, prefix + "references/mcp-config.json", objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(mcpJson));
            putZipText(zos, prefix + "references/sample-playbook.json", objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(playbookService.buildDefaultSamplePlaybook(effectiveProfile)));
        } catch (IOException ex) {
            throw new IllegalStateException("打包 Skill 压缩包失败: " + ex.getMessage(), ex);
        }
        return baos.toByteArray();
    }

    /**
     * 生成 Windows PowerShell 5.1 零依赖 CLI 脚本（仅依赖原生 {@code Invoke-RestMethod}，支持 {@code -BodyFile}/{@code -XmlFile}/{@code -File}）。
     */
    public String buildPowerShellCli(String baseUrl) {
        String cleanBase = stripTrailingSlash(baseUrl);
        StringBuilder sb = new StringBuilder();
        sb.append("<#\n");
        sb.append(".SYNOPSIS\n");
        sb.append("  CPES 电票仿真模拟器零依赖 PowerShell 5.1 AI/联调 CLI（自动从仿真器生成）。\n");
        sb.append("  支持快捷子命令：overview / presets / tools / make-bill / resume-proxy / time-warp / inspect-bill /\n");
        sb.append("  candidates / initiate-business / approve / complete-clearing / query-bills / query-messages /\n");
        sb.append("  query-failures / reprocess-failure / query-downlinks / resend-downlink / trigger-downlink /\n");
        sb.append("  query-subjects / query-trades / trade-eligible / trade-action / check-channel / diagnose /\n");
        sb.append("  wait-assert / chaos-list / chaos-inject / chaos-clear / workstation / claim-bill / onboard-channel /\n");
        sb.append("  send-raw / schema / rules / kb-search / kb-read / kb-code / validate-xml / sample-xml / diff-xml /\n");
        sb.append("  crypto-helper / calc-formula / run-playbook 以及万能调用：./cpes-ai.ps1 call <toolName> '<json>' 或 -BodyFile args.json\n");
        sb.append("#>\n");
        sb.append("param(\n");
        sb.append("    [Parameter(Position = 0)][string]$Command = \"help\",\n");
        sb.append("    [Parameter(Position = 1)][string]$Arg1 = \"\",\n");
        sb.append("    [Parameter(Position = 2)][string]$Arg2 = \"\",\n");
        sb.append("    [string]$BaseUrl = $(if ($env:CPES_SIM_URL) { $env:CPES_SIM_URL } else { \"").append(escapePs(cleanBase)).append("\" }),\n");
        sb.append("    [string]$Token = $(if ($env:CPES_AI_TOKEN) { $env:CPES_AI_TOKEN } else { \"\" }),\n");
        sb.append("    [string]$Profile = \"\",\n");
        sb.append("    [string]$BodyFile = \"\",\n");
        sb.append("    [string]$XmlFile = \"\",\n");
        sb.append("    [string]$File = \"\",\n");
        sb.append("    [string]$Preset = \"READY_SPLITTABLE_BILL\",\n");
        sb.append("    [string]$Wish = \"\",\n");
        sb.append("    [int]$Quantity = 1,\n");
        sb.append("    [double]$Amount = 100000,\n");
        sb.append("    [double]$Rate = 0.025,\n");
        sb.append("    [int]$Days = 30,\n");
        sb.append("    [string]$BillType = \"AC01\",\n");
        sb.append("    [string]$Channel = \"\",\n");
        sb.append("    [string]$ExternalPolicy = \"INTERNAL_ONLY\",\n");
        sb.append("    [string]$SyncMode = \"STOP_BEFORE_LAST_SIGN\",\n");
        sb.append("    [int]$EndorseHops = 2,\n");
        sb.append("    [long]$WorkstationId = 0,\n");
        sb.append("    [long]$RunId = 0,\n");
        sb.append("    [long]$BillId = 0,\n");
        sb.append("    [long]$TaskId = 0,\n");
        sb.append("    [long]$OutboxId = 0,\n");
        sb.append("    [long]$FailureId = 0,\n");
        sb.append("    [long]$ClearingRequestId = 0,\n");
        sb.append("    [string]$PackageNo = \"\",\n");
        sb.append("    [string]$Mode = \"SET_DUE_OFFSET\",\n");
        sb.append("    [int]$DueOffsetDays = 1,\n");
        sb.append("    [int]$DeltaDays = 0,\n");
        sb.append("    [switch]$TriggerPromptPayment,\n");
        sb.append("    [switch]$Compact,\n");
        sb.append("    [string]$Target = \"\",\n");
        sb.append("    [string]$FaultType = \"DUPLICATE\",\n");
        sb.append("    [string]$Direction = \"\",\n");
        sb.append("    [string]$MessagePattern = \"*\",\n");
        sb.append("    [int]$RepeatCount = 3,\n");
        sb.append("    [int]$IntervalMs = 200,\n");
        sb.append("    [int]$DelayMs = 2000,\n");
        sb.append("    [int]$Ttl = 300,\n");
        sb.append("    [int]$MaxHits = 20,\n");
        sb.append("    [long]$RuleId = 0,\n");
        sb.append("    [switch]$EmergencyStopAll,\n");
        sb.append("    [string]$MessageCode = \"\",\n");
        sb.append("    [string]$BillStatus = \"\",\n");
        sb.append("    [string]$SendStatus = \"\",\n");
        sb.append("    [string]$Stage = \"\",\n");
        sb.append("    [string]$Scope = \"enterprises\",\n");
        sb.append("    [string]$Ledger = \"all\",\n");
        sb.append("    [string]$Keyword = \"\",\n");
        sb.append("    [string]$Action = \"\",\n");
        sb.append("    [string]$DevName = \"\",\n");
        sb.append("    [string]$WorkstationIp = \"\",\n");
        sb.append("    [string]$CallbackUrl = \"\",\n");
        sb.append("    [string]$Topic = \"OVERVIEW\",\n");
        sb.append("    [string]$Domain = \"\",\n");
        sb.append("    [string]$DocId = \"\",\n");
        sb.append("    [string]$Code = \"\",\n");
        sb.append("    [int]$SectionIndex = -1,\n");
        sb.append("    [string]$Xml = \"\",\n");
        sb.append("    [int]$Timeout = 5,\n");
        sb.append("    [int]$Page = 0,\n");
        sb.append("    [int]$Size = 20\n");
        sb.append(")\n\n");
        sb.append("$ErrorActionPreference = \"Stop\"\n");
        sb.append("$BaseUrl = $BaseUrl.TrimEnd('/')\n\n");
        sb.append("function Read-TextFileUtf8([string]$Path) {\n");
        sb.append("    return [System.IO.File]::ReadAllText((Resolve-Path $Path).Path, [System.Text.Encoding]::UTF8)\n");
        sb.append("}\n\n");
        sb.append("function Invoke-CpesRawJson([string]$Uri, [string]$JsonText) {\n");
        sb.append("    $headers = @{ \"X-CPES-AI-Channel\" = \"AI_CLI\" }\n");
        sb.append("    if ($Token) { $headers[\"Authorization\"] = \"Bearer $Token\" }\n");
        sb.append("    $raw = if ($JsonText) { $JsonText } else { \"{}\" }\n");
        sb.append("    $bytes = [System.Text.Encoding]::UTF8.GetBytes($raw)\n");
        sb.append("    try {\n");
        sb.append("        $resp = Invoke-RestMethod -Method Post -Uri $Uri -Headers $headers -ContentType \"application/json; charset=utf-8\" -Body $bytes\n");
        sb.append("        $resp | ConvertTo-Json -Depth 12\n");
        sb.append("    } catch {\n");
        sb.append("        if ($_.Exception.Response) {\n");
        sb.append("            $reader = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream(), [System.Text.Encoding]::UTF8)\n");
        sb.append("            $errBody = $reader.ReadToEnd()\n");
        sb.append("            Write-Error \"HTTP Error calling $Uri : $errBody\"\n");
        sb.append("        } else {\n");
        sb.append("            throw\n");
        sb.append("        }\n");
        sb.append("    }\n");
        sb.append("}\n\n");
        sb.append("function Invoke-CpesTool([string]$ToolName, [hashtable]$Body) {\n");
        sb.append("    $json = if ($Body -and $Body.Count -gt 0) { $Body | ConvertTo-Json -Depth 10 -Compress } else { \"{}\" }\n");
        sb.append("    Invoke-CpesRawJson \"$BaseUrl/api/ai/tools/$ToolName\" $json\n");
        sb.append("}\n\n");
        sb.append("if (-not $Xml -and $XmlFile) { $Xml = Read-TextFileUtf8 $XmlFile }\n\n");
        sb.append("switch ($Command.ToLowerInvariant()) {\n");
        sb.append("    \"overview\"         { Invoke-CpesTool \"cpes_get_environment_overview\" @{ includeMetrics = $true } }\n");
        sb.append("    \"presets\"          { Invoke-CpesTool \"cpes_list_scenario_presets\" @{} }\n");
        sb.append("    \"tools\"            {\n");
        sb.append("        $headers = @{}; if ($Token) { $headers[\"Authorization\"] = \"Bearer $Token\" }\n");
        sb.append("        $url = \"$BaseUrl/api/ai/tools\" + $(if ($Profile) { \"?profile=$Profile\" } else { \"\" })\n");
        sb.append("        (Invoke-RestMethod -Method Get -Uri $url -Headers $headers) | ConvertTo-Json -Depth 8\n");
        sb.append("    }\n");
        sb.append("    \"make-bill\"        {\n");
        sb.append("        if ($Wish) {\n");
        sb.append("            $b = @{ wishText = $Wish; quantity = $Quantity }\n");
        sb.append("            if ($Channel) { $b.targetChannelCode = $Channel; $b.externalPolicy = $(if ($ExternalPolicy -ne \"INTERNAL_ONLY\") { $ExternalPolicy } else { \"INTERNAL_BUILD_HANDOFF\" }) }\n");
        sb.append("        } else {\n");
        sb.append("            $b = @{ presetCode = $Preset; quantity = $Quantity; amount = $Amount; billType = $BillType; externalPolicy = $ExternalPolicy; externalSyncMode = $SyncMode; endorseHops = $EndorseHops }\n");
        sb.append("            if ($Channel) { $b.targetChannelCode = $Channel }\n");
        sb.append("        }\n");
        sb.append("        if ($WorkstationId -gt 0) { $b.claimWorkstationId = $WorkstationId }\n");
        sb.append("        Invoke-CpesTool \"cpes_create_scenario_bill\" $b\n");
        sb.append("    }\n");
        sb.append("    \"resume-proxy\"     { Invoke-CpesTool \"cpes_resume_scenario_with_proxy\" @{ runId = $RunId } }\n");
        sb.append("    \"time-warp\"        {\n");
        sb.append("        $b = @{ mode = $Mode; dueOffsetDays = $DueOffsetDays; triggerPromptPayment = [bool]$TriggerPromptPayment }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        if ($BillId -gt 0) { $b.billId = $BillId }\n");
        sb.append("        if ($DeltaDays -ne 0) { $b.deltaDays = $DeltaDays }\n");
        sb.append("        Invoke-CpesTool \"cpes_time_warp_bill\" $b\n");
        sb.append("    }\n");
        sb.append("    \"inspect-bill\"     {\n");
        sb.append("        $b = @{ compact = [bool]$Compact }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        if ($BillId -gt 0) { $b.billId = $BillId }\n");
        sb.append("        Invoke-CpesTool \"cpes_inspect_bill\" $b\n");
        sb.append("    }\n");
        sb.append("    \"candidates\"       {\n");
        sb.append("        $b = @{ limit = $Size }\n");
        sb.append("        if ($Action) { $b.businessCode = $Action }\n");
        sb.append("        if ($BillId -gt 0) { $b.billId = $BillId }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_business_initiation_candidates\" $b\n");
        sb.append("    }\n");
        sb.append("    \"initiate-business\"{\n");
        sb.append("        if ($BodyFile) { Invoke-CpesRawJson \"$BaseUrl/api/ai/tools/cpes_initiate_business\" (Read-TextFileUtf8 $BodyFile) } else {\n");
        sb.append("            $b = @{ businessCode = $(if ($Action) { $Action } else { $Arg1 }); autoSelectReceiver = $true }\n");
        sb.append("            if ($BillId -gt 0) { $b.billId = $BillId }\n");
        sb.append("            if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("            if ($Keyword) { $b.receiverKeyword = $Keyword }\n");
        sb.append("            Invoke-CpesTool \"cpes_initiate_business\" $b\n");
        sb.append("        }\n");
        sb.append("    }\n");
        sb.append("    \"approve\"          { Invoke-CpesTool \"cpes_decide_manual_approval\" @{ taskId = $TaskId; action = $(if ($Action) { $Action } else { \"APPROVE\" }) } }\n");
        sb.append("    \"complete-clearing\"{ Invoke-CpesTool \"cpes_complete_pending_clearing\" @{ clearingRequestId = $ClearingRequestId; success = $true } }\n");
        sb.append("    \"trade-eligible\"   {\n");
        sb.append("        $b = @{ limit = $Size }\n");
        sb.append("        if ($Action) { $b.action = $Action }\n");
        sb.append("        if ($BillId -gt 0) { $b.billId = $BillId }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_trade_eligible_bills\" $b\n");
        sb.append("    }\n");
        sb.append("    \"trade-action\"     {\n");
        sb.append("        if ($BodyFile) { Invoke-CpesRawJson \"$BaseUrl/api/ai/tools/cpes_trade_and_rediscount_action\" (Read-TextFileUtf8 $BodyFile) }\n");
        sb.append("        else { Invoke-CpesRawJson \"$BaseUrl/api/ai/tools/cpes_trade_and_rediscount_action\" $(if ($Arg1) { $Arg1 } else { \"{}\" }) }\n");
        sb.append("    }\n");
        sb.append("    \"query-bills\"      {\n");
        sb.append("        $b = @{ page = $Page; size = $Size }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        if ($BillStatus) { $b.billStatus = $BillStatus }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_bills\" $b\n");
        sb.append("    }\n");
        sb.append("    \"query-messages\"   {\n");
        sb.append("        $b = @{ page = $Page; size = $Size }\n");
        sb.append("        if ($MessageCode) { $b.messageCode = $MessageCode }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        if ($Channel) { $b.channelCode = $Channel }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_messages\" $b\n");
        sb.append("    }\n");
        sb.append("    \"query-failures\"   {\n");
        sb.append("        $b = @{ page = $Page; size = $Size }\n");
        sb.append("        if ($Stage) { $b.failureStage = $Stage }\n");
        sb.append("        if ($Channel) { $b.channelCode = $Channel }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_protocol_failures\" $b\n");
        sb.append("    }\n");
        sb.append("    \"reprocess-failure\"{ Invoke-CpesTool \"cpes_reprocess_protocol_failure\" @{ failureId = $FailureId } }\n");
        sb.append("    \"query-downlinks\"  {\n");
        sb.append("        $b = @{ page = $Page; size = $Size }\n");
        sb.append("        if ($SendStatus) { $b.sendStatus = $SendStatus }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_downlinks\" $b\n");
        sb.append("    }\n");
        sb.append("    \"resend-downlink\"  { Invoke-CpesTool \"cpes_resend_failed_downlink\" @{ outboxId = $OutboxId; reason = \"CLI 重发\" } }\n");
        sb.append("    \"trigger-downlink\" { Invoke-CpesTool \"cpes_trigger_sample_downlink\" @{ messageCode = $(if ($MessageCode) { $MessageCode } else { \"CIM.018.001\" }); targetChannelCode = $Channel; packageNo = $PackageNo } }\n");
        sb.append("    \"query-subjects\"   {\n");
        sb.append("        $b = @{ scope = $Scope; page = $Page; limit = $Size }\n");
        sb.append("        if ($Channel) { $b.channelCode = $Channel }\n");
        sb.append("        if ($Keyword) { $b.keyword = $Keyword }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_subjects\" $b\n");
        sb.append("    }\n");
        sb.append("    \"query-trades\"     {\n");
        sb.append("        $b = @{ ledger = $Ledger; limit = $Size }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_trades\" $b\n");
        sb.append("    }\n");
        sb.append("    \"check-channel\"    { Invoke-CpesTool \"cpes_check_channel_readiness\" @{ channelCode = $Channel } }\n");
        sb.append("    \"diagnose\"         { Invoke-CpesTool \"cpes_diagnose_trace\" @{ target = $(if ($Target) { $Target } else { $PackageNo }); includeMarkdown = $true } }\n");
        sb.append("    \"wait-assert\"      {\n");
        sb.append("        $b = @{ targetType = $(if ($Action) { $Action } else { \"BILL_STATE\" }); timeoutSeconds = $Timeout }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        if ($BillId -gt 0) { $b.billId = $BillId }\n");
        sb.append("        if ($BillStatus) { $b.expectedBillStatus = $BillStatus }\n");
        sb.append("        if ($MessageCode) { $b.messageCode = $MessageCode }\n");
        sb.append("        Invoke-CpesTool \"cpes_wait_and_assert\" $b\n");
        sb.append("    }\n");
        sb.append("    \"chaos-list\"       { Invoke-CpesTool \"cpes_chaos_list_rules\" @{ targetChannelCode = $Channel; includeEvents = $true } }\n");
        sb.append("    \"chaos-inject\"     {\n");
        sb.append("        $cfg = @{}\n");
        sb.append("        if ($FaultType -eq \"DUPLICATE\") { $cfg.repeatCount = $RepeatCount; $cfg.intervalMs = $IntervalMs }\n");
        sb.append("        elseif ($FaultType -eq \"DELAY\") { $cfg.minDelayMs = $DelayMs; $cfg.maxDelayMs = $DelayMs }\n");
        sb.append("        $b = @{ faultType = $FaultType; messageCodePattern = $MessagePattern; ttlSeconds = $Ttl; maxHits = $MaxHits; config = $cfg }\n");
        sb.append("        if ($Direction) { $b.direction = $Direction }\n");
        sb.append("        if ($Channel) { $b.targetChannelCode = $Channel }\n");
        sb.append("        if ($WorkstationId -gt 0) { $b.targetWorkstationId = $WorkstationId }\n");
        sb.append("        if ($PackageNo) { $b.targetPackageNo = $PackageNo }\n");
        sb.append("        Invoke-CpesTool \"cpes_chaos_inject_rule\" $b\n");
        sb.append("    }\n");
        sb.append("    \"chaos-clear\"      {\n");
        sb.append("        $b = @{ emergencyStopAll = [bool]$EmergencyStopAll }\n");
        sb.append("        if ($RuleId -gt 0) { $b.ruleId = $RuleId }\n");
        sb.append("        if ($Channel) { $b.channelCode = $Channel }\n");
        sb.append("        if ($WorkstationId -gt 0) { $b.workstationId = $WorkstationId }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        Invoke-CpesTool \"cpes_chaos_clear_rules\" $b\n");
        sb.append("    }\n");
        sb.append("    \"workstation\"      {\n");
        sb.append("        $b = @{ action = $(if ($Action) { $Action } else { \"LIST\" }) }\n");
        sb.append("        if ($WorkstationId -gt 0) { $b.workstationId = $WorkstationId }\n");
        sb.append("        if ($DevName) { $b.devName = $DevName }\n");
        sb.append("        if ($WorkstationIp) { $b.workstationIp = $WorkstationIp }\n");
        sb.append("        if ($Channel) { $b.channelCode = $Channel }\n");
        sb.append("        if ($CallbackUrl) { $b.callbackUrl = $CallbackUrl }\n");
        sb.append("        Invoke-CpesTool \"cpes_manage_workstation\" $b\n");
        sb.append("    }\n");
        sb.append("    \"claim-bill\"       {\n");
        sb.append("        $b = @{ action = $(if ($PackageNo) { \"CLAIM\" } else { \"LIST\" }) }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        if ($WorkstationId -gt 0) { $b.workstationId = $WorkstationId }\n");
        sb.append("        if ($Channel) { $b.channelCode = $Channel }\n");
        sb.append("        Invoke-CpesTool \"cpes_workstation_claim_bill\" $b\n");
        sb.append("    }\n");
        sb.append("    \"onboard-channel\"  {\n");
        sb.append("        $b = @{ action = $(if ($Action) { $Action } else { \"LOGIN\" }); channelCode = $Channel }\n");
        sb.append("        if ($MessageCode) { $b.messageCode = $MessageCode }\n");
        sb.append("        Invoke-CpesTool \"cpes_channel_security_onboarding\" $b\n");
        sb.append("    }\n");
        sb.append("    \"send-raw\"         {\n");
        sb.append("        $b = @{ payload = $Xml; autoWrapHeader = $true; autoGenerateMsgId = $true }\n");
        sb.append("        if ($Channel) { $b.senderChannelCode = $Channel }\n");
        sb.append("        if ($MessageCode) { $b.messageCode = $MessageCode }\n");
        sb.append("        Invoke-CpesTool \"cpes_send_raw_inbound\" $b\n");
        sb.append("    }\n");
        sb.append("    \"schema\"           {\n");
        sb.append("        $b = @{ mode = \"SCHEMA\"; messageCode = $MessageCode }\n");
        sb.append("        if ($Direction) { $b.direction = $Direction }\n");
        sb.append("        Invoke-CpesTool \"cpes_protocol_assistant\" $b\n");
        sb.append("    }\n");
        sb.append("    \"rules\"            {\n");
        sb.append("        $b = @{ topic = $Topic }\n");
        sb.append("        if ($Domain) { $b.domain = $Domain }\n");
        sb.append("        if ($MessageCode) { $b.messageCode = $MessageCode }\n");
        sb.append("        if ($Keyword) { $b.keyword = $Keyword }\n");
        sb.append("        Invoke-CpesTool \"cpes_query_rules_and_flows\" $b\n");
        sb.append("    }\n");
        sb.append("    \"kb-search\"        {\n");
        sb.append("        $b = @{ query = $(if ($Keyword) { $Keyword } else { $Arg1 }); limit = $Size }\n");
        sb.append("        if ($Domain) { $b.category = $Domain }\n");
        sb.append("        if ($DocId) { $b.docId = $DocId }\n");
        sb.append("        Invoke-CpesTool \"cpes_kb_search\" $b\n");
        sb.append("    }\n");
        sb.append("    \"kb-read\"          {\n");
        sb.append("        $b = @{ mode = $(if ($Mode -and $Mode -ne \"SET_DUE_OFFSET\") { $Mode } elseif ($DocId) { \"OUTLINE\" } else { \"LIST_DOCS\" }) }\n");
        sb.append("        if ($DocId) { $b.docId = $DocId }\n");
        sb.append("        if ($SectionIndex -ge 0) { $b.sectionIndex = $SectionIndex; $b.mode = \"READ\" }\n");
        sb.append("        if ($Keyword) { $b.headingKeyword = $Keyword; $b.mode = \"READ\" }\n");
        sb.append("        Invoke-CpesTool \"cpes_kb_read_section\" $b\n");
        sb.append("    }\n");
        sb.append("    \"kb-code\"          {\n");
        sb.append("        $b = @{ limit = $Size }\n");
        sb.append("        if ($Domain) { $b.categoryCode = $Domain }\n");
        sb.append("        if ($Code) { $b.code = $Code }\n");
        sb.append("        if ($Keyword) { $b.keyword = $Keyword }\n");
        sb.append("        Invoke-CpesTool \"cpes_kb_lookup_appendix_code\" $b\n");
        sb.append("    }\n");
        sb.append("    \"validate-xml\"     { Invoke-CpesTool \"cpes_protocol_assistant\" @{ mode = \"VALIDATE\"; messageCode = $MessageCode; payload = $Xml } }\n");
        sb.append("    \"sample-xml\"       { Invoke-CpesTool \"cpes_protocol_assistant\" @{ mode = \"SAMPLE\"; messageCode = $MessageCode } }\n");
        sb.append("    \"diff-xml\"         { Invoke-CpesTool \"cpes_diff_xml\" @{ leftXml = $Xml; compareWithSample = $true; messageCode = $MessageCode; direction = $Direction; ignoreValues = $true } }\n");
        sb.append("    \"crypto-helper\"    {\n");
        sb.append("        $b = @{ mode = $(if ($Mode -and $Mode -ne \"SET_DUE_OFFSET\") { $Mode } else { \"GENERATE_IDS\" }) }\n");
        sb.append("        if ($Xml) { $b.xml = $Xml }\n");
        sb.append("        if ($Channel) { $b.senderChannelCode = $Channel; $b.channelCode = $Channel }\n");
        sb.append("        if ($MessageCode) { $b.messageCode = $MessageCode }\n");
        sb.append("        if ($PackageNo) { $b.packageNo = $PackageNo }\n");
        sb.append("        Invoke-CpesTool \"cpes_protocol_crypto_helper\" $b\n");
        sb.append("    }\n");
        sb.append("    \"calc-formula\"     {\n");
        sb.append("        $ft = if ($Action) { $Action } else { \"PLEDGED_REPO\" }\n");
        sb.append("        Invoke-CpesTool \"cpes_calculate_cpes_formula\" @{ formulaType = $ft; faceAmount = $Amount; buyAmount = $Amount; annualRate = $Rate; tenorDays = $Days; repoDays = $Days }\n");
        sb.append("    }\n");
        sb.append("    \"run-playbook\"     {\n");
        sb.append("        $srcFile = if ($File) { $File } else { $BodyFile }\n");
        sb.append("        if ($srcFile) { Invoke-CpesRawJson \"$BaseUrl/api/ai/tools/cpes_run_playbook\" (Read-TextFileUtf8 $srcFile) }\n");
        sb.append("        else { Invoke-CpesTool \"cpes_run_playbook\" @{ presetName = $(if ($Arg1) { $Arg1 } else { \"SPLIT_ENDORSE_TIMEWARP\" }) } }\n");
        sb.append("    }\n");
        sb.append("    \"call\"             {\n");
        sb.append("        if (-not $Arg1) { throw \"用法: ./cpes-ai.ps1 call <toolName> '<json>' 或 -BodyFile args.json\" }\n");
        sb.append("        $raw = if ($BodyFile) { Read-TextFileUtf8 $BodyFile } elseif ($Arg2) { $Arg2 } else { \"{}\" }\n");
        sb.append("        Invoke-CpesRawJson \"$BaseUrl/api/ai/tools/$Arg1\" $raw\n");
        sb.append("    }\n");
        sb.append("    default {\n");
        sb.append("        Write-Host \"CPES 电票模拟器零依赖 CLI (目标: $BaseUrl)\"\n");
        sb.append("        Write-Host \"常用命令: overview | presets | tools | make-bill | resume-proxy | time-warp | inspect-bill | candidates | initiate-business | approve | complete-clearing | trade-eligible | trade-action | query-bills | query-messages | query-failures | reprocess-failure | query-downlinks | resend-downlink | trigger-downlink | query-subjects | query-trades | check-channel | diagnose | wait-assert | chaos-list | chaos-inject | chaos-clear | workstation | claim-bill | onboard-channel | send-raw | schema | rules | kb-search | kb-read | kb-code | validate-xml | sample-xml | diff-xml | crypto-helper | calc-formula | run-playbook | call <toolName> '<json>'\"\n");
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }

    /**
     * 生成 Linux / macOS / Git Bash 零依赖 CLI 脚本（仅依赖 {@code curl}，支持 {@code @file.json} 传文件并修复 {@code tools} 口令透传）。
     */
    public String buildBashCli(String baseUrl) {
        String cleanBase = stripTrailingSlash(baseUrl);
        StringBuilder sb = new StringBuilder();
        sb.append("#!/usr/bin/env bash\n");
        sb.append("# CPES 电票仿真模拟器零依赖 Bash CLI（仅依赖 curl，支持 @file.json 传入大载荷）\n");
        sb.append("set -euo pipefail\n\n");
        sb.append("BASE_URL=\"${CPES_SIM_URL:-").append(cleanBase).append("}\"\n");
        sb.append("BASE_URL=\"${BASE_URL%/}\"\n");
        sb.append("TOKEN=\"${CPES_AI_TOKEN:-}\"\n");
        sb.append("CMD=\"${1:-help}\"\n");
        sb.append("shift || true\n\n");
        sb.append("auth_headers() {\n");
        sb.append("  if [ -n \"$TOKEN\" ]; then\n");
        sb.append("    printf '%s\\n' \"Authorization: Bearer $TOKEN\"\n");
        sb.append("  fi\n");
        sb.append("}\n\n");
        sb.append("call_tool() {\n");
        sb.append("  local tool=\"$1\"\n");
        sb.append("  local body=\"${2:-{}}\"\n");
        sb.append("  local auth_args=()\n");
        sb.append("  if [ -n \"$TOKEN\" ]; then\n");
        sb.append("    auth_args=(-H \"Authorization: Bearer $TOKEN\")\n");
        sb.append("  fi\n");
        sb.append("  if [[ \"$body\" == @* ]]; then\n");
        sb.append("    local file_path=\"${body#@}\"\n");
        sb.append("    curl -sS -X POST \"${BASE_URL}/api/ai/tools/${tool}\" \\\n");
        sb.append("      -H \"Content-Type: application/json; charset=utf-8\" \\\n");
        sb.append("      -H \"X-CPES-AI-Channel: AI_CLI\" \\\n");
        sb.append("      ${auth_args[@]+\"${auth_args[@]}\"} \\\n");
        sb.append("      --data-binary \"@${file_path}\"\n");
        sb.append("  else\n");
        sb.append("    curl -sS -X POST \"${BASE_URL}/api/ai/tools/${tool}\" \\\n");
        sb.append("      -H \"Content-Type: application/json; charset=utf-8\" \\\n");
        sb.append("      -H \"X-CPES-AI-Channel: AI_CLI\" \\\n");
        sb.append("      ${auth_args[@]+\"${auth_args[@]}\"} \\\n");
        sb.append("      --data-raw \"$body\"\n");
        sb.append("  fi\n");
        sb.append("  echo \"\"\n");
        sb.append("}\n\n");
        sb.append("case \"$CMD\" in\n");
        sb.append("  overview)          call_tool \"cpes_get_environment_overview\" '{\"includeMetrics\":true}' ;;\n");
        sb.append("  presets)           call_tool \"cpes_list_scenario_presets\" '{}' ;;\n");
        sb.append("  tools)\n");
        sb.append("    PROFILE=\"${1:-}\"\n");
        sb.append("    AUTH_ARGS=()\n");
        sb.append("    if [ -n \"$TOKEN\" ]; then AUTH_ARGS=(-H \"Authorization: Bearer $TOKEN\"); fi\n");
        sb.append("    URL=\"${BASE_URL}/api/ai/tools\"\n");
        sb.append("    if [ -n \"$PROFILE\" ]; then URL=\"${URL}?profile=${PROFILE}\"; fi\n");
        sb.append("    curl -sS ${AUTH_ARGS[@]+\"${AUTH_ARGS[@]}\"} \"$URL\" && echo \"\"\n");
        sb.append("    ;;\n");
        sb.append("  query-bills)       call_tool \"cpes_query_bills\" \"${1:-{\\\"size\\\":20}}\" ;;\n");
        sb.append("  query-messages)    call_tool \"cpes_query_messages\" \"${1:-{\\\"size\\\":20}}\" ;;\n");
        sb.append("  query-failures)    call_tool \"cpes_query_protocol_failures\" \"${1:-{\\\"size\\\":20}}\" ;;\n");
        sb.append("  reprocess-failure) call_tool \"cpes_reprocess_protocol_failure\" \"{\\\"failureId\\\":${1:?请提供异常ID}}\" ;;\n");
        sb.append("  query-downlinks)   call_tool \"cpes_query_downlinks\" \"${1:-{\\\"size\\\":20}}\" ;;\n");
        sb.append("  resend-downlink)   call_tool \"cpes_resend_failed_downlink\" \"{\\\"outboxId\\\":${1:?请提供下行任务ID}}\" ;;\n");
        sb.append("  trigger-downlink)  call_tool \"cpes_trigger_sample_downlink\" \"${1:?请提供JSON参数}\" ;;\n");
        sb.append("  query-subjects)    call_tool \"cpes_query_subjects\" \"${1:-{\\\"scope\\\":\\\"enterprises\\\"}}\" ;;\n");
        sb.append("  query-trades)      call_tool \"cpes_query_trades\" \"${1:-{\\\"ledger\\\":\\\"all\\\"}}\" ;;\n");
        sb.append("  trade-eligible)    call_tool \"cpes_query_trade_eligible_bills\" \"${1:-{\\\"action\\\":\\\"DIALOGUE_INITIATE\\\"}}\" ;;\n");
        sb.append("  trade-action)      call_tool \"cpes_trade_and_rediscount_action\" \"${1:?请提供JSON或@file.json}\" ;;\n");
        sb.append("  candidates)        call_tool \"cpes_query_business_initiation_candidates\" \"{\\\"businessCode\\\":\\\"${1:-DISCOUNT}\\\"}\" ;;\n");
        sb.append("  initiate-business) call_tool \"cpes_initiate_business\" \"${1:?请提供JSON或@file.json}\" ;;\n");
        sb.append("  approve)           call_tool \"cpes_decide_manual_approval\" \"{\\\"taskId\\\":${1:?请提供taskId},\\\"action\\\":\\\"${2:-APPROVE}\\\"}\" ;;\n");
        sb.append("  complete-clearing) call_tool \"cpes_complete_pending_clearing\" \"{\\\"clearingRequestId\\\":${1:?请提供clearingRequestId},\\\"success\\\":true}\" ;;\n");
        sb.append("  check-channel)     call_tool \"cpes_check_channel_readiness\" \"{\\\"channelCode\\\":\\\"${1:-}\\\"}\" ;;\n");
        sb.append("  inspect-bill)      call_tool \"cpes_inspect_bill\" \"{\\\"packageNo\\\":\\\"${1:?请提供30位包号}\\\"}\" ;;\n");
        sb.append("  make-bill)         call_tool \"cpes_create_scenario_bill\" \"${1:-{\\\"presetCode\\\":\\\"READY_SPLITTABLE_BILL\\\",\\\"externalPolicy\\\":\\\"INTERNAL_ONLY\\\"}}\" ;;\n");
        sb.append("  resume-proxy)      call_tool \"cpes_resume_scenario_with_proxy\" \"{\\\"runId\\\":${1:?请提供runId}}\" ;;\n");
        sb.append("  time-warp)         call_tool \"cpes_time_warp_bill\" \"${1:?请提供JSON参数}\" ;;\n");
        sb.append("  diagnose)          call_tool \"cpes_diagnose_trace\" \"{\\\"target\\\":\\\"${1:?请提供MsgId或包号}\\\",\\\"includeMarkdown\\\":true}\" ;;\n");
        sb.append("  wait-assert)       call_tool \"cpes_wait_and_assert\" \"${1:?请提供JSON参数}\" ;;\n");
        sb.append("  chaos-list)        call_tool \"cpes_chaos_list_rules\" '{\"includeEvents\":true}' ;;\n");
        sb.append("  chaos-inject)      call_tool \"cpes_chaos_inject_rule\" \"${1:?请提供JSON参数}\" ;;\n");
        sb.append("  chaos-clear)       call_tool \"cpes_chaos_clear_rules\" \"${1:-{\\\"emergencyStopAll\\\":true}}\" ;;\n");
        sb.append("  workstation)       call_tool \"cpes_manage_workstation\" \"${1:-{\\\"action\\\":\\\"LIST\\\"}}\" ;;\n");
        sb.append("  claim-bill)        call_tool \"cpes_workstation_claim_bill\" \"${1:-{\\\"action\\\":\\\"LIST\\\"}}\" ;;\n");
        sb.append("  onboard-channel)   call_tool \"cpes_channel_security_onboarding\" \"${1:?请提供JSON参数}\" ;;\n");
        sb.append("  send-raw)          call_tool \"cpes_send_raw_inbound\" \"${1:?请提供JSON或@file.json}\" ;;\n");
        sb.append("  schema)            call_tool \"cpes_protocol_assistant\" \"{\\\"mode\\\":\\\"SCHEMA\\\",\\\"messageCode\\\":\\\"${1:?请提供报文号}\\\"}\" ;;\n");
        sb.append("  sample-xml)        call_tool \"cpes_protocol_assistant\" \"{\\\"mode\\\":\\\"SAMPLE\\\",\\\"messageCode\\\":\\\"${1:?请提供报文号}\\\"}\" ;;\n");
        sb.append("  validate-xml)      call_tool \"cpes_protocol_assistant\" \"${1:?请提供JSON或@file.json}\" ;;\n");
        sb.append("  diff-xml)          call_tool \"cpes_diff_xml\" \"${1:?请提供JSON或@file.json}\" ;;\n");
        sb.append("  crypto-helper)     call_tool \"cpes_protocol_crypto_helper\" \"${1:-{\\\"mode\\\":\\\"GENERATE_IDS\\\"}}\" ;;\n");
        sb.append("  calc-formula)      call_tool \"cpes_calculate_cpes_formula\" \"${1:?请提供JSON参数}\" ;;\n");
        sb.append("  run-playbook)      call_tool \"cpes_run_playbook\" \"${1:-{\\\"presetName\\\":\\\"SPLIT_ENDORSE_TIMEWARP\\\"}}\" ;;\n");
        sb.append("  rules)             call_tool \"cpes_query_rules_and_flows\" \"{\\\"topic\\\":\\\"${1:-OVERVIEW}\\\",\\\"keyword\\\":\\\"${2:-}\\\"}\" ;;\n");
        sb.append("  kb-search)         call_tool \"cpes_kb_search\" \"{\\\"query\\\":\\\"${1:?请提供检索词}\\\",\\\"category\\\":\\\"${2:-CORE}\\\"}\" ;;\n");
        sb.append("  kb-read)           call_tool \"cpes_kb_read_section\" \"${1:-{\\\"mode\\\":\\\"LIST_DOCS\\\"}}\" ;;\n");
        sb.append("  kb-code)           call_tool \"cpes_kb_lookup_appendix_code\" \"{\\\"code\\\":\\\"${1:-}\\\",\\\"keyword\\\":\\\"${2:-}\\\"}\" ;;\n");
        sb.append("  call)\n");
        sb.append("    TOOL=\"${1:?用法: ./cpes-ai.sh call <toolName> '<json|@file.json>'}\"\n");
        sb.append("    BODY=\"${2:-{}}\"\n");
        sb.append("    call_tool \"$TOOL\" \"$BODY\"\n");
        sb.append("    ;;\n");
        sb.append("  *)\n");
        sb.append("    echo \"CPES 电票模拟器零依赖 Bash CLI (目标: ${BASE_URL})\"\n");
        sb.append("    echo \"用法: ./cpes-ai.sh <overview|presets|tools|query-bills|query-messages|query-failures|reprocess-failure|query-downlinks|resend-downlink|trigger-downlink|query-subjects|query-trades|trade-eligible|trade-action|candidates|initiate-business|approve|complete-clearing|check-channel|inspect-bill|make-bill|resume-proxy|time-warp|diagnose|wait-assert|chaos-list|chaos-inject|chaos-clear|workstation|claim-bill|onboard-channel|send-raw|schema|sample-xml|validate-xml|diff-xml|crypto-helper|calc-formula|run-playbook|rules|kb-search|kb-read|kb-code|call> [args...]\"\n");
        sb.append("    ;;\n");
        sb.append("esac\n");
        return sb.toString();
    }

    private void appendLiveAccountsAndEnumsCard(StringBuilder sb) {
        sb.append("### 实时账号与核心枚举速查卡片\n\n");
        try {
            List<EnterpriseTicketAccountRecord> tickets = businessSubjectMapper.findTicketAccounts();
            if (tickets != null && !tickets.isEmpty()) {
                sb.append("- **常用已报备企业票据账号（企业角色必填票据账号，勿填 9 位行号）**：\n");
                int shown = 0;
                for (EnterpriseTicketAccountRecord t : tickets) {
                    if (t == null || t.getAccountNo() == null) {
                        continue;
                    }
                    sb.append("  - 渠道 `").append(t.getBusinessChannelCode()).append("` | 票据账号 `")
                        .append(t.getAccountNo()).append("` | 状态 `").append(t.getAccountStatus()).append("`\n");
                    if (++shown >= 4) {
                        break;
                    }
                }
            }
            List<BranchParticipantRecord> branches = businessSubjectMapper.findBranches();
            if (branches != null && !branches.isEmpty()) {
                sb.append("- **常用 9 位直连机构代码（贴现贴入人 / 银票承兑人 / 交易机构）**：\n");
                int shown = 0;
                for (BranchParticipantRecord b : branches) {
                    if (b == null || b.getParticipantCode() == null || "000000000".equals(b.getParticipantCode())) {
                        continue;
                    }
                    sb.append("  - 渠道 `").append(b.getBusinessChannelCode()).append("` | 机构码 `")
                        .append(b.getParticipantCode()).append("` | ").append(b.getFullNameZh()).append("\n");
                    if (++shown >= 5) {
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        sb.append("- **高频 CPES V1.4 枚举速查**：票种 `AC01`=银票/财票、`AC02`=商票；清算 `ST01`=DVP 线上、`ST02`=FOP 线下；交易 `BT01`=转贴现、`BT02`=质押式回购、`BT03`=买断式回购；再贴现 `RBT01`=买断、`RBT02`=质押式；方向 `TDD01`=买入/`TDD02`=卖出、`CRD01`=逆回购/`CRD02`=正回购；质押回购公式 `SetAmt = BuyAmt - PayInt`, `SetAmt2 = BuyAmt`。\n\n");
    }

    private Map<String, Object> buildOpenApiComponentSchemas() {
        Map<String, Object> schemas = new LinkedHashMap<String, Object>();

        Map<String, Object> execProps = new LinkedHashMap<String, Object>();
        execProps.put("ok", simpleSchema("boolean", "本次工具调用是否成功"));
        execProps.put("toolName", simpleSchema("string", "被调用的原子工具名"));
        execProps.put("channelType", simpleSchema("string", "调用通道（MCP_HTTP / MCP_SSE / AI_CLI / AI_REST）"));
        execProps.put("resultStatus", simpleSchema("string", "审计状态：SUCCESS / ERROR / DENIED"));
        execProps.put("auditId", simpleSchema("integer", "sim_ai_tool_audit 审计记录主键"));
        execProps.put("elapsedMs", simpleSchema("integer", "服务端执行耗时（毫秒）"));
        execProps.put("summary", simpleSchema("string", "一句话中文结果摘要"));
        execProps.put("data", simpleSchema("object", "成功时返回的结构化业务载荷"));
        execProps.put("errorCode", simpleSchema("string", "失败时的机器可读错误码"));
        execProps.put("errorMessage", simpleSchema("string", "失败时的中文原因说明"));
        execProps.put("recoveryHint", simpleSchema("object", "失败时附带的 AI 自愈修正指引（含 correctInitiator/validReceivers/readyToCallExample）"));
        Map<String, Object> execSchema = new LinkedHashMap<String, Object>();
        execSchema.put("type", "object");
        execSchema.put("properties", execProps);
        schemas.put("AiToolExecutionResult", execSchema);

        Map<String, Object> playbookProps = new LinkedHashMap<String, Object>();
        playbookProps.put("name", simpleSchema("string", "剧本名称"));
        playbookProps.put("presetName", simpleSchema("string", "可选预置剧本名（SPLIT_ENDORSE_TIMEWARP / CHAOS_DUPLICATE_CLEANUP / TRADE_DIALOGUE_DEAL / CHANNEL_ONBOARDING_CHECK）"));
        playbookProps.put("stopOnError", simpleSchema("boolean", "单步失败是否中止主流程（默认 true）"));
        playbookProps.put("dryRun", simpleSchema("boolean", "仅预检不执行（默认 false）"));
        playbookProps.put("steps", simpleSchema("array", "主流程步骤列表（最多 20 步）"));
        playbookProps.put("finallySteps", simpleSchema("array", "兜底清理步骤列表（最多 5 步）"));
        Map<String, Object> playbookReq = new LinkedHashMap<String, Object>();
        playbookReq.put("type", "object");
        playbookReq.put("properties", playbookProps);
        schemas.put("AiPlaybookRequest", playbookReq);

        Map<String, Object> diagProps = new LinkedHashMap<String, Object>();
        diagProps.put("target", simpleSchema("string", "33 位 MsgId、30 位票据包号或报文主键"));
        diagProps.put("packageNo", simpleSchema("string", "可选 30 位票据包号"));
        diagProps.put("messageInstanceId", simpleSchema("integer", "可选报文实例主键"));
        diagProps.put("failureId", simpleSchema("integer", "可选协议异常主键"));
        Map<String, Object> diagReq = new LinkedHashMap<String, Object>();
        diagReq.put("type", "object");
        diagReq.put("properties", diagProps);
        schemas.put("AiDiagnosticBundleRequest", diagReq);

        return schemas;
    }

    private Map<String, Object> buildPlaybookPathItem() {
        Map<String, Object> op = new LinkedHashMap<String, Object>();
        op.put("operationId", "runAiPlaybook");
        op.put("summary", "执行多步 JSON 演练剧本（Playbook）");
        op.put("description", "顺序编排最多 20 个受控原子工具，支持递归 {{var}} 变量传递、saveAs 路径提取、正/负向 assert 断言与 finallySteps 兜底清理。");
        op.put("tags", Collections.singletonList("造票与时空机"));
        op.put("requestBody", refRequestBody("#/components/schemas/AiPlaybookRequest"));
        Map<String, Object> responses = new LinkedHashMap<String, Object>();
        responses.put("200", responseObject("剧本逐步执行结果与 contextVariables"));
        responses.put("400", refResponseObject("剧本格式或步骤越界错误", "#/components/schemas/AiToolExecutionResult"));
        op.put("responses", responses);
        return Collections.<String, Object>singletonMap("post", op);
    }

    private Map<String, Object> buildDiagnosticBundlePathItem() {
        Map<String, Object> op = new LinkedHashMap<String, Object>();
        op.put("operationId", "generateAiDiagnosticBundle");
        op.put("summary", "生成可粘贴至纯聊天网页的 Markdown 实景诊断包");
        op.put("description", "聚合因果泳道、协议失败、待办审批、DVP 排队、异步 Outbox、渠道门禁与混沌命中为结构化数据与 Markdown 诊断包。");
        op.put("tags", Collections.singletonList("报文与诊断"));
        op.put("requestBody", refRequestBody("#/components/schemas/AiDiagnosticBundleRequest"));
        Map<String, Object> responses = new LinkedHashMap<String, Object>();
        responses.put("200", responseObject("包含 markdown 与结构化诊断数据的报告"));
        responses.put("400", refResponseObject("缺少诊断目标参数", "#/components/schemas/AiToolExecutionResult"));
        op.put("responses", responses);
        return Collections.<String, Object>singletonMap("post", op);
    }

    private static Map<String, Object> simpleSchema(String type, String desc) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("type", type);
        m.put("description", desc);
        return m;
    }

    private static Map<String, Object> refRequestBody(String ref) {
        Map<String, Object> schema = Collections.<String, Object>singletonMap("$ref", ref);
        Map<String, Object> media = Collections.<String, Object>singletonMap("schema", schema);
        Map<String, Object> content = Collections.<String, Object>singletonMap("application/json", media);
        Map<String, Object> rb = new LinkedHashMap<String, Object>();
        rb.put("required", true);
        rb.put("content", content);
        return rb;
    }

    private static Map<String, Object> refResponseObject(String description, String ref) {
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("description", description);
        Map<String, Object> schema = Collections.<String, Object>singletonMap("$ref", ref);
        Map<String, Object> media = Collections.<String, Object>singletonMap("schema", schema);
        res.put("content", Collections.<String, Object>singletonMap("application/json", media));
        return res;
    }

    private Map<String, Object> responseObject(String description) {
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("description", description);
        Map<String, Object> schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        Map<String, Object> media = new LinkedHashMap<String, Object>();
        media.put("schema", schema);
        Map<String, Object> content = new LinkedHashMap<String, Object>();
        content.put("application/json", media);
        res.put("content", content);
        return res;
    }

    private static void putZipText(ZipOutputStream zos, String path, String content) throws IOException {
        ZipEntry entry = new ZipEntry(path);
        zos.putNextEntry(entry);
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static String stripTrailingSlash(String url) {
        if (url == null || url.trim().isEmpty()) {
            return "http://localhost:8080";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String escapePs(String s) {
        return s.replace("\"", "`\"");
    }
}
