package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 高内聚精简 MCP 工具视图注册器（{@code profile=smart}，共 30 个工具：15 纯只读 + 15 受控写；
 * {@code profile=smart-readonly} 仅暴露前 15 个纯只读工具）。
 *
 * <p><b>职责契约：</b>在不削弱底层 76 个原子工具任何能力、且 100% 兼容旧工具名的前提下，
 * 将高度同构的只读查询族与同对象控制族按业务领域聚合为 17 个高内聚门面工具（11 只读 + 6 受控写），
 * 并与 13 个高频旗舰原子工具（4 只读 + 9 受控写）共同组成 30 工具 {@code smart} 推荐视图：
 * <ul>
 *   <li>工具数严格控制在 Cursor 40 工具红线以内，Schema 上下文开销下降约 60%；</li>
 *   <li>严格读写分离：全部 15 个只读工具带 {@code readOnlyHint=true}，包含混沌/工作站/造票/调期候选只读查询（{@code cpes_smart_query_ops}），支持免弹窗放行与 {@code smart-readonly} 安全视图；</li>
 *   <li>深度防呆：全部 17 个聚合门面均支持参数双向别名兼容、缺省路由自动推断、{@code filters}/{@code payload} 完整透传、
 *       防静默空返、防高危误清场，并全量接入 {@code recoveryHint} 自愈引导；</li>
 *   <li>所有聚合工具均透明委派底层已验证原子工具，避免重复实现并保持单次调用单条审计记录。</li>
 * </ul>
 */
@Component
public class AiSmartToolCatalog {
    private static final String CAT_ENV = "ENV_AND_ACCESS";
    private static final String CAT_BILLS = "BILLS_AND_GRAPHS";
    private static final String CAT_MESSAGES = "MESSAGES_AND_DIAGNOSIS";
    private static final String CAT_LEDGERS = "TRADES_AND_LEDGERS";
    private static final String CAT_SCENARIO = "SCENARIO_AND_TIMEWARP";
    private static final String CAT_CHAOS = "CHAOS_AND_PROTOCOL";

    private static final List<String> CHAOS_CONFIG_FLAT_KEYS = Arrays.asList(
        "minDelayMs", "maxDelayMs", "delayMs", "holdMs", "holdMessageCodes",
        "repeatCount", "intervalMs", "failTimes", "httpStatus", "returnHttpStatus",
        "strikeType", "afterHitCount", "errorCode", "errorMessage", "rejectMode",
        "probabilityPercent"
    );

    /** {@code profile=smart} 视图暴露的 30 个高内聚工具顺序清单（15 READ + 15 CONTROLLED_WRITE）。 */
    public static final List<String> SMART_TOOL_ORDER = Collections.unmodifiableList(Arrays.asList(
        // 15 READ（严格纯只读，全部 readOnlyHint=true）
        "cpes_smart_environment",
        "cpes_smart_inspect_channel",
        "cpes_smart_query_subjects",
        "cpes_query_bills",
        "cpes_smart_inspect_bill",
        "cpes_query_business_initiation_candidates",
        "cpes_smart_query_messages",
        "cpes_diagnose_trace",
        "cpes_wait_and_assert",
        "cpes_smart_query_ledger",
        "cpes_smart_query_day_end",
        "cpes_smart_load_test_query",
        "cpes_smart_query_ops",
        "cpes_smart_knowledge",
        "cpes_smart_protocol_tools",
        // 15 CONTROLLED_WRITE
        "cpes_create_scenario_bill",
        "cpes_smart_scenario_runs",
        "cpes_smart_time_warp",
        "cpes_load_test_create_run",
        "cpes_load_test_control",
        "cpes_initiate_business",
        "cpes_trade_and_rediscount_action",
        "cpes_smart_approve_and_clear",
        "cpes_smart_ops_recover",
        "cpes_smart_workstation_routing",
        "cpes_smart_chaos",
        "cpes_channel_security_onboarding",
        "cpes_manage_business_subjects",
        "cpes_send_raw_inbound",
        "cpes_run_playbook"
    ));

    /** {@code profile=smart-readonly} 视图暴露的 15 个纯只读高内聚工具顺序清单。 */
    public static final List<String> SMART_READONLY_TOOL_ORDER = Collections.unmodifiableList(
        SMART_TOOL_ORDER.subList(0, 15)
    );

    private final AiPersonalContextService personalContextService;
    private final MessageMapper messageMapper;
    private final PaymentMapper paymentMapper;
    private final BusinessMapper businessMapper;
    private final AiExtendedErgonomicsService extendedErgonomicsService;

    @Autowired
    public AiSmartToolCatalog(
        AiPersonalContextService personalContextService,
        MessageMapper messageMapper,
        PaymentMapper paymentMapper,
        BusinessMapper businessMapper,
        AiExtendedErgonomicsService extendedErgonomicsService
    ) {
        this.personalContextService = personalContextService;
        this.messageMapper = messageMapper;
        this.paymentMapper = paymentMapper;
        this.businessMapper = businessMapper;
        this.extendedErgonomicsService = extendedErgonomicsService;
    }

    /**
     * 将全部 17 个高内聚聚合工具及旗舰工具在 {@code smart} 视图下的精简/对齐定义注册到 {@link AiToolRegistry}。
     *
     * @param registry 统一工具注册表。
     */
    void registerAll(AiToolRegistry registry) {
        registerSmartReadTools(registry);
        registerSmartWriteTools(registry);
        registerSmartDefinitionOverrides(registry);
    }

    private void registerSmartReadTools(AiToolRegistry registry) {
        // 1. 环境全景 + 运行配置 + 应答策略 + 个人联调画像（4+1 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_environment",
                "环境全景、个人联调画像、运行配置与应答策略一屏查询",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "聚合查询营业日/系统状态、当前调用方个人联调画像（本机工作站/常用渠道/最近票据）、运行参数/数据库方言、默认应答策略/人工待办以及虚拟机构场景规则。默认返回 overview + myContext，按 sections 按需展开。",
                "纯只读查询",
                "call cpes_smart_environment '{\"sections\":[\"overview\",\"myContext\"]}'",
                AiToolSchemaBuilder.object()
                    .stringArrayProp("sections", "可选返回分片数组：overview / myContext / config / policies / scenarioRules（默认 [\"overview\",\"myContext\"]）", false)
                    .boolProp("includeMetrics", "overview 时是否附带 CPU/JVM 指标（默认 false）", false)
                    .boolProp("includePendingApprovals", "policies 时是否附带人工待办列表（默认 true）", false)
                    .stringProp("channelCode", "config 时可选 6 位渠道号（筛选共享环境变更事件）", false)
                    .boolProp("includeCommandCenter", "config 时是否附带全景指挥大屏统计快照（默认 false）", false)
                    .objectProp("filters", "可选扩展透传参数对象", false)
                    .build(),
                AiToolSchemaBuilder.example("sections", Arrays.asList("overview", "myContext"))
            ),
            (args, ch, ip) -> {
                Map<String, Object> merged = mergeFilters(args);
                List<String> sections = stringListOrDefault(merged, "sections", Arrays.asList("overview", "myContext"));
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                List<String> ignored = new ArrayList<String>();
                for (String sec : sections) {
                    String key = normalizeToken(sec);
                    if ("overview".equals(key) || "env".equals(key) || "environment".equals(key)) {
                        Map<String, Object> ovArgs = copyMap(merged);
                        if (!ovArgs.containsKey("includeMetrics")) {
                            ovArgs.put("includeMetrics", Boolean.FALSE);
                        }
                        out.put("overview", registry.invokeInternal("cpes_get_environment_overview", ovArgs, ch, ip));
                    } else if ("mycontext".equals(key) || "context".equals(key) || "me".equals(key)) {
                        out.put("myContext", personalContextService.buildPersonalContext(ip));
                    } else if ("config".equals(key) || "runtime".equals(key) || "params".equals(key)) {
                        out.put("config", registry.invokeInternal("cpes_query_system_config_and_runtime", merged, ch, ip));
                    } else if ("policies".equals(key) || "approvals".equals(key) || "pending".equals(key)) {
                        out.put("policies", registry.invokeInternal("cpes_query_response_policies", merged, ch, ip));
                    } else if ("scenariorules".equals(key) || "rules".equals(key)) {
                        out.put("scenarioRules", registry.invokeInternal("cpes_query_scenario_rules", merged, ch, ip));
                    } else {
                        ignored.add(sec);
                    }
                }
                if (out.isEmpty()) {
                    throw new AiAccessException(
                        HttpStatus.BAD_REQUEST,
                        "AI_ARG_INVALID",
                        "不支持的 sections：" + ignored + "，合法值为 overview / myContext / config / policies / scenarioRules"
                    );
                }
                if (!ignored.isEmpty()) {
                    out.put("_ignoredSections", ignored);
                }
                return out;
            }
        );

        // 2. 渠道五维体检 + 会话 + 证书/PKM + 公共控制 + 回调探针（6 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_inspect_channel",
                "渠道五维门禁体检、登录会话、证书/PKM 与回调探针聚合诊断",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "围绕单个或全部 6 位业务渠道一次查清：三级安全门禁就绪度（readiness）、登录会话与事件（session）、证书/密钥/公共控制总览（security）、PKM 历史版本（pkmHistory，自动把 channelCode 映射为 memberId）、证书注册表/附录2/可查复查询书（publicControl）以及三级下行回调地址与连通性探针（endpoints，传 probe=true 主动探测）。",
                "纯只读查询",
                "call cpes_smart_inspect_channel '{\"channelCode\":\"100596\",\"sections\":[\"readiness\",\"session\",\"endpoints\"]}'",
                AiToolSchemaBuilder.object()
                    .stringProp("channelCode", "可选 6 位业务办理渠道代码；留空查询全市场渠道摘要（pkmHistory 分片需指定渠道号）", false)
                    .stringArrayProp("sections", "按需分片：readiness / session / security / pkmHistory / publicControl / endpoints（默认 [\"readiness\",\"endpoints\"]）", false)
                    .boolProp("probe", "endpoints 分片下是否主动探测回调地址连通性（默认 false）", false)
                    .stringProp("endpointUrl", "endpoints + probe=true 时可选显式回调 URL", false)
                    .enumProp("keyType", "pkmHistory 分片密钥类型：CHANNEL（默认）/ SYSTEM_DELIVERY", AiToolSchemaBuilder.enums("CHANNEL", "SYSTEM_DELIVERY"), false)
                    .enumProp("publicControlView", "publicControl 分片视图：SUMMARY（默认，证书+查询书+基础数据摘要，避免一次吐全量码表）/ ALL / CERTIFICATES / COMMON_DATA / QUERIES", AiToolSchemaBuilder.enums("SUMMARY", "ALL", "CERTIFICATES", "COMMON_DATA", "QUERIES"), false)
                    .stringProp("status", "session 分片列表模式下的会话状态过滤（LOGGED_IN / LOGGED_OUT / FORCED_OUT）", false)
                    .stringProp("keyword", "session 分片渠道代码或名称关键字", false)
                    .intProp("page", "分页页码，默认 0", false)
                    .intProp("size", "每页条数，默认 20", false)
                    .objectProp("filters", "可选扩展透传参数对象", false)
                    .build(),
                AiToolSchemaBuilder.example("sections", Arrays.asList("readiness", "endpoints"))
            ),
            (args, ch, ip) -> {
                Map<String, Object> merged = mergeFilters(args);
                List<String> sections = stringListOrDefault(merged, "sections", Arrays.asList("readiness", "endpoints"));
                String channelCode = firstNonBlankStr(merged, "channelCode", "targetChannelCode", "memberId");
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                List<String> ignored = new ArrayList<String>();
                for (String sec : sections) {
                    String key = normalizeToken(sec);
                    if ("readiness".equals(key) || "gates".equals(key)) {
                        Map<String, Object> rArgs = copyMap(merged);
                        putIfNonBlank(rArgs, "channelCode", channelCode);
                        out.put("readiness", registry.invokeInternal("cpes_check_channel_readiness", rArgs, ch, ip));
                    } else if ("session".equals(key) || "sessions".equals(key)) {
                        Map<String, Object> sArgs = copyMap(merged);
                        putIfNonBlank(sArgs, "channelCode", channelCode);
                        out.put("session", registry.invokeInternal("cpes_query_channel_sessions", sArgs, ch, ip));
                    } else if ("security".equals(key) || "certs".equals(key)) {
                        out.put("security", registry.invokeInternal("cpes_query_security_and_public_control", merged, ch, ip));
                    } else if ("pkmhistory".equals(key) || "pkm".equals(key)) {
                        Map<String, Object> pkmArgs = copyMap(merged);
                        String memberId = channelCode;
                        if (memberId.isEmpty() && personalContextService != null) {
                            memberId = extractPreferredChannel(personalContextService.buildPersonalContext(ip));
                        }
                        if (memberId.isEmpty()) {
                            throw new AiAccessException(
                                HttpStatus.BAD_REQUEST,
                                "AI_ARG_REQUIRED",
                                "查询 pkmHistory 分片需要 6 位渠道号 channelCode（请从 recoveryHint.activeChannelBranches 中选取）"
                            );
                        }
                        pkmArgs.put("memberId", memberId);
                        out.put("pkmHistory", registry.invokeInternal("cpes_query_pkm_key_history", pkmArgs, ch, ip));
                    } else if ("publiccontrol".equals(key) || "ccm".equals(key)) {
                        Map<String, Object> pcArgs = copyMap(merged);
                        String pcView = firstNonBlankStr(merged, "publicControlView", "view", "scope");
                        if (!pcArgs.containsKey("limit") && pcArgs.get("size") != null) {
                            pcArgs.put("limit", pcArgs.get("size"));
                        }
                        String normPc = normalizePublicControlScope(pcView);
                        if ("summary".equals(normPc)) {
                            Map<String, Object> certArgs = copyMap(pcArgs);
                            certArgs.put("scope", "certificates");
                            Map<String, Object> qArgs = copyMap(pcArgs);
                            qArgs.put("scope", "downlinkQueries");
                            Map<String, Object> summaryPc = new LinkedHashMap<String, Object>();
                            Object certRes = registry.invokeInternal("cpes_query_public_control_details", certArgs, ch, ip);
                            Object qRes = registry.invokeInternal("cpes_query_public_control_details", qArgs, ch, ip);
                            if (certRes instanceof Map) {
                                summaryPc.put("certificates", ((Map<?, ?>) certRes).get("certificates"));
                            }
                            if (qRes instanceof Map) {
                                summaryPc.put("downlinkQueries", ((Map<?, ?>) qRes).get("downlinkQueries"));
                            }
                            summaryPc.put("commonDataHint", "如需查看全部 36 类附录 2 公共数据明细，请传 publicControlView=\"COMMON_DATA\" 或使用 cpes_smart_knowledge(mode=\"APPENDIX2\")。");
                            out.put("publicControl", summaryPc);
                        } else {
                            pcArgs.put("scope", normPc);
                            out.put("publicControl", registry.invokeInternal("cpes_query_public_control_details", pcArgs, ch, ip));
                        }
                    } else if ("endpoints".equals(key) || "callback".equals(key) || "probe".equals(key)) {
                        Map<String, Object> epArgs = copyMap(merged);
                        if (!epArgs.containsKey("targetChannelCode") && !channelCode.isEmpty()) {
                            epArgs.put("targetChannelCode", channelCode);
                        }
                        if ("probe".equals(key) && !epArgs.containsKey("probe")) {
                            epArgs.put("probe", Boolean.TRUE);
                        }
                        out.put("endpoints", registry.invokeInternal("cpes_query_downlink_endpoints", epArgs, ch, ip));
                    } else {
                        ignored.add(sec);
                    }
                }
                if (out.isEmpty()) {
                    throw new AiAccessException(
                        HttpStatus.BAD_REQUEST,
                        "AI_ARG_INVALID",
                        "不支持的 sections：" + ignored + "，合法值为 readiness / session / security / pkmHistory / publicControl / endpoints"
                    );
                }
                if (!ignored.isEmpty()) {
                    out.put("_ignoredSections", ignored);
                }
                return out;
            }
        );

        // 3. 业务主体列表 + 准入资格体检 + 主数据变更事件（3 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_query_subjects",
                "业务主体/账户查询、CPES 准入资格校验与主数据变更历史",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "统一查询企业/直参机构/票据账户/结算账户/渠道关系（view=LIST）、校验企业或账号准入资格（view=ELIGIBILITY），或检索 MEM 主数据变更事件历史（view=EVENTS）。自动兼容 camelCase 与 snake_case 维度名（如 ticketAccounts / ticket_accounts）及 size/limit。",
                "纯只读查询",
                "call cpes_smart_query_subjects '{\"view\":\"LIST\",\"scope\":\"enterprises\",\"size\":20}'",
                AiToolSchemaBuilder.object()
                    .enumProp("view", "查询视图：LIST（主体与账户列表，默认）/ ELIGIBILITY（准入资格体检）/ EVENTS（主数据变更事件）", AiToolSchemaBuilder.enums("LIST", "ELIGIBILITY", "EVENTS"), false)
                    .stringProp("scope", "LIST 时范围：summary / enterprises / channels / branches / traders / ticketAccounts / settlementAccounts / relations / activeManagementAccounts / creditQueries", false)
                    .stringProp("channelCode", "按 6 位渠道代码过滤", false)
                    .stringProp("keyword", "名称、账号、社会信用代码或机构代码关键字", false)
                    .intProp("enterpriseId", "LIST 时可选企业主键，传入返回该企业完整档案", false)
                    .stringProp("identifier", "ELIGIBILITY 时的企业识别代码/票据账号/9位机构代码", false)
                    .stringProp("entityType", "EVENTS 时的业务对象类型过滤（ENTERPRISE / BRANCH / CHANNEL / TRADER）", false)
                    .stringProp("messageCode", "EVENTS 时按触发报文号过滤（如 MEM.007.001）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数，默认 20", false)
                    .objectProp("filters", "可选扩展过滤参数（如 EVENTS 下的 entityKey / eventType）", false)
                    .build(),
                AiToolSchemaBuilder.example("view", "LIST", "scope", "enterprises", "size", 10)
            ),
            (args, ch, ip) -> {
                Map<String, Object> merged = mergeFilters(args);
                String rawView = strUpper(merged, "view", "");
                if (rawView.isEmpty()) {
                    rawView = !firstNonBlankStr(merged, "identifier", "participantCode", "accountNo").isEmpty()
                        ? "ELIGIBILITY"
                        : "LIST";
                }
                if ("ELIGIBILITY".equals(rawView) || "CHECK".equals(rawView)) {
                    Map<String, Object> mapped = copyMap(merged);
                    String idf = firstNonBlankStr(merged, "identifier", "participantCode", "accountNo");
                    putIfNonBlank(mapped, "identifier", idf);
                    return registry.invokeInternal("cpes_check_entity_eligibility", mapped, ch, ip);
                }
                if ("EVENTS".equals(rawView) || "HISTORY".equals(rawView)) {
                    return registry.invokeInternal("cpes_query_subject_events", merged, ch, ip);
                }
                if ("LIST".equals(rawView) || "QUERY".equals(rawView)) {
                    Map<String, Object> mapped = copyMap(merged);
                    if (mapped.get("scope") != null) {
                        mapped.put("scope", normalizeSubjectScope(String.valueOf(mapped.get("scope"))));
                    }
                    if (!mapped.containsKey("limit") && mapped.get("size") != null) {
                        mapped.put("limit", mapped.get("size"));
                    }
                    return registry.invokeInternal("cpes_query_subjects", mapped, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 view：" + rawView + "，合法值为 LIST / ELIGIBILITY / EVENTS"
                );
            }
        );

        // 4. 单票深度视图：详情 + 血缘星图 + 仿真票样 + 追索责任地图（4 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_inspect_bill",
                "单票全景透视（状态明细/对话链、流转血缘星图、正背面票样与追索责任地图）",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_READ,
                "围绕指定 billId 或 30 位 packageNo 一次按需拉取多维度视图：summary（单票/整包详情、对话链与可直接照抄的 actionHints）、graph（拆包与流转血缘星图）、specimen（正背面票样）、recourseMap（追索权连带责任地图与拒付预演）。",
                "纯只读查询",
                "call cpes_smart_inspect_bill '{\"packageNo\":\"...\",\"views\":[\"summary\",\"graph\"]}'",
                AiToolSchemaBuilder.object()
                    .intProp("billId", "票据主键 ID（与 packageNo/dealId 二选一）", false)
                    .stringProp("packageNo", "30 位票据包号（与 billId/dealId 二选一）", false)
                    .stringProp("dealId", "可选交易成交单编号（graph 视图优先查交易流转图谱）", false)
                    .stringArrayProp("views", "按需视图：summary / graph / specimen / recourseMap（默认 [\"summary\"]）", false)
                    .enumProp("scope", "graph 视图范围：PACKAGE（全包星图，默认）/ SUB_BILL（单子票）", AiToolSchemaBuilder.enums("PACKAGE", "SUB_BILL"), false)
                    .boolProp("compact", "summary 视图遇到大拆包时返回紧凑摘要（默认 true）", false)
                    .boolProp("includeConversation", "summary 视图是否附带对话链（默认 true，compact=true 时默认截取最近 15 条）", false)
                    .intProp("maxConversation", "summary 视图对话链最多返回最近条数（1~200，compact=true 默认 15）", false)
                    .boolProp("includePackageBills", "summary 视图是否附带同包全部拆分子票列表", false)
                    .boolProp("includeGenealogy", "summary 视图是否附带子票基因谱系摘要", false)
                    .build(),
                AiToolSchemaBuilder.example("views", Arrays.asList("summary"), "compact", true)
            ),
            (args, ch, ip) -> {
                Map<String, Object> mapped = copyMap(args);
                if (!mapped.containsKey("billId") && mapped.get("id") != null) {
                    mapped.put("billId", mapped.get("id"));
                }
                boolean hasDealOnly = !firstNonBlankStr(mapped, "dealId").isEmpty()
                    && firstLong(mapped, "billId") == null
                    && firstNonBlankStr(mapped, "packageNo").isEmpty();
                List<String> views = stringListOrDefault(
                    mapped,
                    "views",
                    Collections.singletonList(hasDealOnly ? "graph" : "summary")
                );
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                List<String> ignored = new ArrayList<String>();
                for (String v : views) {
                    String key = normalizeToken(v);
                    if ("summary".equals(key) || "detail".equals(key) || "info".equals(key)) {
                        Map<String, Object> sumArgs = copyMap(mapped);
                        if (!sumArgs.containsKey("compact")) {
                            sumArgs.put("compact", Boolean.TRUE);
                        }
                        if (!sumArgs.containsKey("includeConversation")) {
                            sumArgs.put("includeConversation", Boolean.TRUE);
                        }
                        if (!sumArgs.containsKey("maxConversation") && isTruthy(sumArgs.get("compact"))) {
                            sumArgs.put("maxConversation", Integer.valueOf(15));
                        }
                        out.put("summary", registry.invokeInternal("cpes_inspect_bill", sumArgs, ch, ip));
                    } else if ("graph".equals(key) || "circulation".equals(key) || "starmap".equals(key)) {
                        out.put("graph", registry.invokeInternal("cpes_get_bill_circulation_graph", mapped, ch, ip));
                    } else if ("specimen".equals(key) || "image".equals(key)) {
                        out.put("specimen", registry.invokeInternal("cpes_get_bill_specimen", mapped, ch, ip));
                    } else if ("recoursemap".equals(key) || "recourse".equals(key)) {
                        out.put("recourseMap", registry.invokeInternal("cpes_get_recourse_liability_map", mapped, ch, ip));
                    } else {
                        ignored.add(v);
                    }
                }
                if (out.isEmpty()) {
                    throw new AiAccessException(
                        HttpStatus.BAD_REQUEST,
                        "AI_ARG_INVALID",
                        "不支持的 views：" + ignored + "，合法值为 summary / graph / specimen / recourseMap"
                    );
                }
                if (!ignored.isEmpty()) {
                    out.put("_ignoredViews", ignored);
                }
                return out;
            }
        );

        // 5. 报文台账 + 详情 + 对话链 + 协议异常/补收历史 + 异步下行 Outbox（6 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_query_messages",
                "报文台账/原始XML、对话链、协议异常与异步下行任务统一查询",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "通过 scope 统一检索报文与投递链路：MESSAGES（报文分页列表）、DETAIL（单条报文原始 XML/191B报头，支持 id / messageInstanceId / 33位 messageId）、CONVERSATION（报文对话链与泳道，自动兼容主键 id、33位 messageId 或 businessCaseId）、FAILURES（协议异常报文与阶段统计）、FAILURE_ATTEMPTS（单条异常补收历史）、DOWNLINKS（异步下行 Outbox 与投递日志，传 id 或 outboxId 查单条详情）。",
                "纯只读查询",
                "call cpes_smart_query_messages '{\"scope\":\"MESSAGES\",\"size\":15}'",
                AiToolSchemaBuilder.object()
                    .enumProp("scope", "查询范围：MESSAGES（默认）/ DETAIL / CONVERSATION / FAILURES / FAILURE_ATTEMPTS / DOWNLINKS", AiToolSchemaBuilder.enums("MESSAGES", "DETAIL", "CONVERSATION", "FAILURES", "FAILURE_ATTEMPTS", "DOWNLINKS"), false)
                    .intProp("id", "DETAIL/CONVERSATION 的报文主键 / FAILURE_ATTEMPTS 的异常主键 / DOWNLINKS 的下行任务主键 outboxId", false)
                    .intProp("businessCaseId", "CONVERSATION 时可选业务案例主键 ID", false)
                    .stringProp("messageId", "33 位报文消息 ID（DETAIL / MESSAGES / CONVERSATION 均可直接传）", false)
                    .stringProp("packageNo", "30 位票据包号过滤", false)
                    .stringProp("messageCode", "报文号过滤（支持简写如 nes006 / cim004）", false)
                    .stringProp("channelCode", "按 6 位渠道号过滤（自动适配 sender/targetChannelCode）", false)
                    .enumProp("direction", "MESSAGES 传输方向：U（上行）/ D（下行）/ B（广播）", AiToolSchemaBuilder.enums("U", "D", "B"), false)
                    .enumProp("failureStage", "FAILURES 异常阶段过滤：HEADER / XSD / XML / PROTOCOL / SYSTEM", AiToolSchemaBuilder.enums("HEADER", "XSD", "XML", "PROTOCOL", "SYSTEM"), false)
                    .stringProp("status", "状态过滤（处理状态 / 异常解决状态 / 下行发送状态）", false)
                    .stringProp("keyword", "错误码、异常原因或投递错误关键字模糊过滤（FAILURES / DOWNLINKS 均生效）", false)
                    .stringProp("timeFrom", "起始日期过滤 yyyy-MM-dd（MESSAGES / FAILURES）", false)
                    .stringProp("timeTo", "截止日期过滤 yyyy-MM-dd（MESSAGES / FAILURES）", false)
                    .boolProp("includeRawXml", "DETAIL 时是否附带 191B+XML 原始传输文本（默认 false）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数，默认 15", false)
                    .objectProp("filters", "可选扩展过滤透传对象（如 MESSAGES 的 originalMessageCode/originalMessageId/sendStatus/deliveryEndpoint/routeMatchType/subrangeStart/subrangeEnd/billType，或 DOWNLINKS 的 taskType/businessDate）", false)
                    .build(),
                AiToolSchemaBuilder.example("scope", "MESSAGES", "size", 10)
            ),
            (args, ch, ip) -> {
                Map<String, Object> mapped = mergeFilters(args);
                String scope = strUpper(mapped, "scope", "");
                if (scope.isEmpty()) {
                    scope = mapped.get("businessCaseId") != null ? "CONVERSATION" : "MESSAGES";
                }
                if ("DETAIL".equals(scope)) {
                    if (!mapped.containsKey("id") && mapped.get("messageInstanceId") != null) {
                        mapped.put("id", mapped.get("messageInstanceId"));
                    }
                    if (!mapped.containsKey("includeRawTransport") && mapped.get("includeRawXml") != null) {
                        mapped.put("includeRawTransport", mapped.get("includeRawXml"));
                    }
                    return registry.invokeInternal("cpes_get_message_detail", mapped, ch, ip);
                }
                if ("CONVERSATION".equals(scope)) {
                    Long dbId = firstLong(mapped, "id", "messageInstanceId");
                    if (dbId == null) {
                        String rawMsgId = firstNonBlankStr(mapped, "messageId");
                        if (!rawMsgId.isEmpty()) {
                            if (rawMsgId.matches("^[0-9]{1,18}$")) {
                                dbId = Long.valueOf(rawMsgId);
                            } else if (messageMapper != null) {
                                MessageRecord found = messageMapper.findByMessageId(rawMsgId);
                                if (found == null) {
                                    throw new AiAccessException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "未找到报文：" + rawMsgId);
                                }
                                dbId = found.getId();
                            }
                        }
                    }
                    if (dbId != null) {
                        mapped.put("messageId", dbId);
                    }
                    return registry.invokeInternal("cpes_query_message_conversation", mapped, ch, ip);
                }
                if ("FAILURES".equals(scope) || "PROTOCOL_FAILURES".equals(scope)) {
                    if (!mapped.containsKey("resolutionStatus") && mapped.get("status") != null) {
                        mapped.put("resolutionStatus", mapped.get("status"));
                    }
                    if (!mapped.containsKey("errorKeyword") && mapped.get("keyword") != null) {
                        mapped.put("errorKeyword", mapped.get("keyword"));
                    }
                    return registry.invokeInternal("cpes_query_protocol_failures", mapped, ch, ip);
                }
                if ("FAILURE_ATTEMPTS".equals(scope) || "ATTEMPTS".equals(scope)) {
                    if (!mapped.containsKey("failureId") && mapped.get("id") != null) {
                        mapped.put("failureId", mapped.get("id"));
                    }
                    if (!mapped.containsKey("limit") && mapped.get("size") != null) {
                        mapped.put("limit", mapped.get("size"));
                    }
                    return registry.invokeInternal("cpes_query_protocol_failure_attempts", mapped, ch, ip);
                }
                if ("DOWNLINKS".equals(scope) || "OUTBOX".equals(scope)) {
                    if (!mapped.containsKey("sendStatus") && mapped.get("status") != null) {
                        mapped.put("sendStatus", mapped.get("status"));
                    }
                    if (!mapped.containsKey("targetParticipantCode") && mapped.get("channelCode") != null) {
                        mapped.put("targetParticipantCode", mapped.get("channelCode"));
                    }
                    if (!mapped.containsKey("errorKeyword") && mapped.get("keyword") != null) {
                        mapped.put("errorKeyword", mapped.get("keyword"));
                    }
                    Long outboxId = firstLong(mapped, "outboxId", "taskId", "id");
                    if (outboxId != null) {
                        mapped.put("outboxId", outboxId);
                    }
                    return registry.invokeInternal("cpes_query_downlinks", mapped, ch, ip);
                }
                if ("MESSAGES".equals(scope) || "LIST".equals(scope)) {
                    if (!mapped.containsKey("processingStatus") && mapped.get("status") != null) {
                        mapped.put("processingStatus", mapped.get("status"));
                    }
                    return registry.invokeInternal("cpes_query_messages", mapped, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 scope：" + scope + "，合法值为 MESSAGES / DETAIL / CONVERSATION / FAILURES / FAILURE_ATTEMPTS / DOWNLINKS"
                );
            }
        );

        // 6. 全业务台账聚合查询（9 合 1：交易/可交易票/再贴现/再贴现水位/贴现/付款清算/贸易信息/撤销/追索）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_query_ledger",
                "全业务台账统一查询（转贴现/回购/再贴现/授信水位/贴现/付款清算/贸易信息/撤销/追索）",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "通过 ledgerType 一站式查询全部 9 类业务台账与筹备数据：TRADES（转贴现/回购报价与成交）、TRADE_ELIGIBLE（可交易电票与动作参数模板）、REDISCOUNT（再贴现申请/授信/受理关系）、REDISCOUNT_QUOTA（人行授信余额与月累额水位）、DISCOUNTS（买断/回购贴现）、PAYMENTS（提示付款/主动付款/DVP清算）、TRADE_INFO（CIM.031贸易背景登记）、CANCELLATIONS（撤票与通用撤销）、RECOURSES（追索与清偿）。自动兼容 id、status、size/limit 与子台账别名。",
                "纯只读查询",
                "call cpes_smart_query_ledger '{\"ledgerType\":\"TRADES\",\"size\":15}'",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "ledgerType",
                        "台账类型（必填）：TRADES / TRADE_ELIGIBLE / REDISCOUNT / REDISCOUNT_QUOTA / DISCOUNTS / PAYMENTS / TRADE_INFO / CANCELLATIONS / RECOURSES",
                        AiToolSchemaBuilder.enums(
                            "TRADES", "TRADE_ELIGIBLE", "REDISCOUNT", "REDISCOUNT_QUOTA",
                            "DISCOUNTS", "PAYMENTS", "TRADE_INFO", "CANCELLATIONS", "RECOURSES"
                        ),
                        true
                    )
                    .stringProp("ledger", "TRADES 子视图（all / quotes / deals / inquiries / clickQuotes / anonymousQuotes / bills / participants，兼容 click / anonymous）", false)
                    .stringProp("action", "TRADE_ELIGIBLE 时的目标交易/再贴现动作（如 DIALOGUE_INITIATE / REDISCOUNT_APPLY）", false)
                    .stringProp("businessType", "交易/贴现类型过滤（BT01/BT02/BT03/RBT01/RBT02/BC08/BC09/BC10）", false)
                    .stringProp("packageNo", "30 位票据包号过滤", false)
                    .stringProp("channelCode", "6 位渠道号或 9 位参与机构代码过滤（传 6 位渠道号时自动反查活跃 9 位行号）", false)
                    .stringProp("status", "业务状态或清算状态过滤", false)
                    .intProp("id", "可选单条台账明细主键（自动映射为 discountId / tradeInfoId / cancellationId / billId）", false)
                    .stringProp("dateFrom", "DISCOUNTS 起始日期过滤 yyyy-MM-dd", false)
                    .stringProp("dateTo", "DISCOUNTS 截止日期过滤 yyyy-MM-dd", false)
                    .stringProp("keyword", "可选通用关键字（TRADE_INFO 自动适配 company，PAYMENTS 自动适配 paymentType）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（TRADES 汇总模式默认 5，其余默认 15）", false)
                    .objectProp("filters", "可选子台账专属过滤透传对象（TRADES: quoteId/dealId；REDISCOUNT: applyId；PAYMENTS: paymentType；TRADE_INFO: billBehavior/company/documentNo；CANCELLATIONS: cancelType/messageId）", false)
                    .build(),
                AiToolSchemaBuilder.example("ledgerType", "TRADES", "size", 10)
            ),
            (args, ch, ip) -> {
                Map<String, Object> mapped = mergeFilters(args);
                String type = normalizeLedgerType(requireStrUpper(mapped, "ledgerType", "台账类型"));
                if (!mapped.containsKey("limit") && mapped.get("size") != null) {
                    mapped.put("limit", mapped.get("size"));
                }
                if ("TRADES".equals(type)) {
                    if (mapped.get("ledger") != null) {
                        mapped.put("ledger", normalizeTradeSubLedger(String.valueOf(mapped.get("ledger"))));
                    }
                    String resolvedBranch = resolveBranchOrChannel(firstNonBlankStr(mapped, "branchCode", "channelCode"));
                    if (!mapped.containsKey("branchCode") && !resolvedBranch.isEmpty()) {
                        mapped.put("branchCode", resolvedBranch);
                    }
                    // 汇总模式未显式指定条数时默认每表 5 条，防止 5 表 × 20 条一次膨胀上下文
                    String subLedger = firstNonBlankStr(mapped, "ledger");
                    if ((subLedger.isEmpty() || "all".equalsIgnoreCase(subLedger)) && mapped.get("limit") == null) {
                        mapped.put("limit", Integer.valueOf(5));
                    }
                    return registry.invokeInternal("cpes_query_trades", mapped, ch, ip);
                }
                if ("TRADE_ELIGIBLE".equals(type)) {
                    if (!mapped.containsKey("billId") && mapped.get("id") != null) {
                        mapped.put("billId", mapped.get("id"));
                    }
                    return registry.invokeInternal("cpes_query_trade_eligible_bills", mapped, ch, ip);
                }
                if ("REDISCOUNT".equals(type)) {
                    String resolvedBranch = resolveBranchOrChannel(firstNonBlankStr(mapped, "branchCode", "channelCode"));
                    if (!mapped.containsKey("branchCode") && !resolvedBranch.isEmpty()) {
                        mapped.put("branchCode", resolvedBranch);
                    }
                    return registry.invokeInternal("cpes_query_rediscount", mapped, ch, ip);
                }
                if ("REDISCOUNT_QUOTA".equals(type)) {
                    String resolvedBranch = resolveBranchOrChannel(firstNonBlankStr(mapped, "branchCode", "channelCode"));
                    if (!mapped.containsKey("branchCode") && !resolvedBranch.isEmpty()) {
                        mapped.put("branchCode", resolvedBranch);
                    }
                    return registry.invokeInternal("cpes_query_rediscount_quota_summary", mapped, ch, ip);
                }
                if ("DISCOUNTS".equals(type)) {
                    if (!mapped.containsKey("discountId") && mapped.get("id") != null) {
                        mapped.put("discountId", mapped.get("id"));
                    }
                    if (!mapped.containsKey("businessStatus") && mapped.get("status") != null) {
                        mapped.put("businessStatus", mapped.get("status"));
                    }
                    if (!mapped.containsKey("businessCategory") && mapped.get("businessType") != null) {
                        mapped.put("businessCategory", mapped.get("businessType"));
                    }
                    return registry.invokeInternal("cpes_query_discounts", mapped, ch, ip);
                }
                if ("PAYMENTS".equals(type)) {
                    if (!mapped.containsKey("clearingStatus") && mapped.get("status") != null) {
                        mapped.put("clearingStatus", mapped.get("status"));
                    }
                    if (!mapped.containsKey("paymentType") && mapped.get("keyword") != null) {
                        mapped.put("paymentType", mapped.get("keyword"));
                    }
                    return registry.invokeInternal("cpes_query_payments", mapped, ch, ip);
                }
                if ("TRADE_INFO".equals(type)) {
                    if (!mapped.containsKey("tradeInfoId") && mapped.get("id") != null) {
                        mapped.put("tradeInfoId", mapped.get("id"));
                    }
                    if (!mapped.containsKey("company") && mapped.get("keyword") != null) {
                        mapped.put("company", mapped.get("keyword"));
                    }
                    return registry.invokeInternal("cpes_query_trade_info", mapped, ch, ip);
                }
                if ("CANCELLATIONS".equals(type)) {
                    if (!mapped.containsKey("cancellationId") && mapped.get("id") != null) {
                        mapped.put("cancellationId", mapped.get("id"));
                    }
                    return registry.invokeInternal("cpes_query_cancellations", mapped, ch, ip);
                }
                if ("RECOURSES".equals(type)) {
                    return registry.invokeInternal("cpes_query_recourses", mapped, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 ledgerType：" + type + "，合法值为 TRADES / TRADE_ELIGIBLE / REDISCOUNT / REDISCOUNT_QUOTA / DISCOUNTS / PAYMENTS / TRADE_INFO / CANCELLATIONS / RECOURSES"
                );
            }
        );

        // 7. 日终批处理 + 运行明细 + 6类文件与对账差异溯源（3 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_query_day_end",
                "日终批处理看板、节点检查点、6类批量文件与对账差异溯源",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "统一查询日终批处理与对账文件：OVERVIEW（日终看板、文件列表、文件在线预览与对账总览）、RUN_DETAIL（单次日终运行检查点与关联文件集，传 runId 自动切换）、FILES_AND_RECON（文件 Schema 规范、外部可下载文件与对账差异溯源，传 differenceId 自动切换）。",
                "纯只读查询",
                "call cpes_smart_query_day_end '{\"scope\":\"OVERVIEW\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("scope", "查询范围：OVERVIEW（默认）/ RUN_DETAIL / FILES_AND_RECON", AiToolSchemaBuilder.enums("OVERVIEW", "RUN_DETAIL", "FILES_AND_RECON"), false)
                    .stringProp("businessDate", "可选业务日期 yyyy-MM-dd", false)
                    .intProp("runId", "RUN_DETAIL 时的日终运行主键 ID（传入时省略 scope 自动切为 RUN_DETAIL）", false)
                    .intProp("fileJobId", "OVERVIEW 时可选批量文件任务主键 ID（传入直接在线预览文件内容）", false)
                    .intProp("reconciliationId", "可选对账运行主键 ID（自动兼容 reconciliationRunId）", false)
                    .intProp("differenceId", "FILES_AND_RECON 时可选差异明细 ID（定位本地关联报文与票据）", false)
                    .stringProp("fileType", "可选文件类型代码过滤", false)
                    .build(),
                AiToolSchemaBuilder.example("scope", "OVERVIEW")
            ),
            (args, ch, ip) -> {
                String scope = strUpper(args, "scope", "");
                if (scope.isEmpty()) {
                    if (args != null && args.get("runId") != null) {
                        scope = "RUN_DETAIL";
                    } else if (args != null && args.get("differenceId") != null) {
                        scope = "FILES_AND_RECON";
                    } else {
                        scope = "OVERVIEW";
                    }
                }
                Map<String, Object> mapped = copyMap(args);
                if ("RUN_DETAIL".equals(scope) || "DETAIL".equals(scope)) {
                    return registry.invokeInternal("cpes_query_day_end_run_detail", mapped, ch, ip);
                }
                if ("FILES_AND_RECON".equals(scope) || "RECON".equals(scope) || "FILES".equals(scope)) {
                    if (!mapped.containsKey("reconciliationRunId") && mapped.get("reconciliationId") != null) {
                        mapped.put("reconciliationRunId", mapped.get("reconciliationId"));
                    }
                    Object metaRes = registry.invokeInternal("cpes_query_reconciliation_and_file_meta", mapped, ch, ip);
                    if (mapped.get("reconciliationId") != null && mapped.get("differenceId") == null && metaRes instanceof Map) {
                        Map<String, Object> enriched = new LinkedHashMap<String, Object>();
                        for (Map.Entry<?, ?> entry : ((Map<?, ?>) metaRes).entrySet()) {
                            if (entry.getKey() != null) {
                                enriched.put(String.valueOf(entry.getKey()), entry.getValue());
                            }
                        }
                        Map<String, Object> reconArgs = copyMap(mapped);
                        reconArgs.put("scope", "reconciliation");
                        enriched.put("reconciliationDetail", registry.invokeInternal("cpes_query_day_end_and_files", reconArgs, ch, ip));
                        return enriched;
                    }
                    return metaRes;
                }
                if ("OVERVIEW".equals(scope) || "ALL".equals(scope) || "PIPELINE".equals(scope)) {
                    mapped.put("scope", "all");
                    return registry.invokeInternal("cpes_query_day_end_and_files", mapped, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 scope：" + scope + "，合法值为 OVERVIEW / RUN_DETAIL / FILES_AND_RECON"
                );
            }
        );

        // 8. 压测目录 + 批次进度 + 明细 + 靶机状态（2 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_load_test_query",
                "压测造票目录模板、批次实时进度/TPS延迟与内置靶机状态查询",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_READ,
                "统一查询批量压测造票引擎：view=CATALOG（全部双模式模板/渠道/工作站/靶机与上限）、RUNS（分页批次列表）、DETAIL（指定 runId 实时进度/TPS/P95/P99，支持 includeItems=true 附带明细）、SINK（仅内置回环靶机统计）。",
                "纯只读查询",
                "call cpes_smart_load_test_query '{\"view\":\"CATALOG\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("view", "查询视图：CATALOG（模板与目录）/ RUNS（批次列表，默认）/ DETAIL（单批次详情）/ SINK（内置靶机统计）", AiToolSchemaBuilder.enums("CATALOG", "RUNS", "DETAIL", "SINK"), false)
                    .intProp("runId", "DETAIL 时的压测批次主键 ID（传入时自动切为 DETAIL）", false)
                    .boolProp("includeItems", "DETAIL 时是否附带逐条明细分页（默认 false）", false)
                    .stringProp("itemStatus", "明细状态过滤：PREPARING / STAGED / SENT / FAILED / CANCELED", false)
                    .enumProp("mode", "RUNS 模式过滤", AiToolSchemaBuilder.enums("REAL_BUSINESS_BATCH", "DOWNLINK_BURST"), false)
                    .stringProp("runStatus", "RUNS 状态过滤：PREPARING / READY_TO_FIRE / FIRING / PAUSED / COMPLETED / STOPPED / FAILED", false)
                    .boolProp("includeSink", "是否顺带返回内置靶机统计（默认 false）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数，默认 10", false)
                    .build(),
                AiToolSchemaBuilder.example("view", "CATALOG")
            ),
            (args, ch, ip) -> {
                String view = strUpper(args, "view", args != null && args.get("runId") != null ? "DETAIL" : "RUNS");
                if ("CATALOG".equals(view) || "TEMPLATE".equals(view) || "TEMPLATES".equals(view)) {
                    return registry.invokeInternal("cpes_load_test_catalog", args, ch, ip);
                }
                if ("SINK".equals(view) || "TARGET".equals(view)) {
                    Map<String, Object> sinkArgs = new LinkedHashMap<String, Object>();
                    sinkArgs.put("includeSink", Boolean.TRUE);
                    sinkArgs.put("size", Integer.valueOf(1));
                    Object res = registry.invokeInternal("cpes_load_test_query", sinkArgs, ch, ip);
                    if (res instanceof Map) {
                        Map<String, Object> out = new LinkedHashMap<String, Object>();
                        out.put("sink", ((Map<?, ?>) res).get("sink"));
                        return out;
                    }
                    return res;
                }
                if ("RUNS".equals(view) || "LIST".equals(view) || "DETAIL".equals(view)) {
                    return registry.invokeInternal("cpes_load_test_query", args, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 view：" + view + "，合法值为 CATALOG / RUNS / DETAIL / SINK"
                );
            }
        );

        // 8b. 演练与运维只读观测（纯只读免确认：混沌规则/造票模板与历史/可调期候选/工作站与路由试算/主体通知目标）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_query_ops",
                "混沌规则、工作站/路由试算、造票模板与历史、可调期候选票纯只读查询",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "严格只读（免写确认弹窗，且在 smart-readonly 视图可用）：统一承接所有运维与演练只读查询：CHAOS_RULES（活跃/历史混沌规则与命中审计）、SCENARIO_PRESETS（全部造票模板/步骤字典与企业/直参行清单）、SCENARIO_RUNS（造票历史与步骤明细，传 runId 查单条）、TIME_WARP_CANDIDATES（支持单票调期的活跃票据包）、WORKSTATIONS（开发者工作站名片、智能分流规则与包认领）、ROUTING_DRY_RUN（指定渠道/包号/报文号回调路由试算）、SUBJECT_TARGETS（MEM.001-005 可选金融机构目标与报备模板）。",
                "纯只读查询，零写副作用",
                "call cpes_smart_query_ops '{\"scope\":\"CHAOS_RULES\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "scope",
                        "查询域（可省略自动推断，默认 CHAOS_RULES）：CHAOS_RULES / SCENARIO_PRESETS / SCENARIO_RUNS / TIME_WARP_CANDIDATES / WORKSTATIONS / ROUTING_DRY_RUN / SUBJECT_TARGETS",
                        AiToolSchemaBuilder.enums(
                            "CHAOS_RULES",
                            "SCENARIO_PRESETS",
                            "SCENARIO_RUNS",
                            "TIME_WARP_CANDIDATES",
                            "WORKSTATIONS",
                            "ROUTING_DRY_RUN",
                            "SUBJECT_TARGETS"
                        ),
                        false
                    )
                    .stringProp("channelCode", "可选 6 位渠道号过滤（CHAOS_RULES / ROUTING_DRY_RUN）", false)
                    .stringProp("packageNo", "可选 30 位票据包号（CHAOS_RULES / SCENARIO_RUNS / WORKSTATIONS 查包认领 / ROUTING_DRY_RUN）", false)
                    .intProp("runId", "SCENARIO_RUNS 单次详情主键 ID（传入且省略 scope 时自动切为 SCENARIO_RUNS）", false)
                    .stringProp("status", "状态过滤（CHAOS_RULES 的 ruleStatus，或 SCENARIO_RUNS 的 runStatus）", false)
                    .enumProp("direction", "CHAOS_RULES 方向过滤：OUTBOUND / INBOUND", AiToolSchemaBuilder.enums("OUTBOUND", "INBOUND"), false)
                    .stringProp("messageCode", "ROUTING_DRY_RUN 时可选下行报文号（如 CIM.004.002）", false)
                    .stringProp("keyword", "TIME_WARP_CANDIDATES 关键字过滤或 SCENARIO_RUNS 的 presetCode", false)
                    .boolProp("includeEvents", "CHAOS_RULES 是否附带命中审计事件（默认 true）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数，默认 20", false)
                    .objectProp("filters", "可选扩展过滤透传对象", false)
                    .build(),
                AiToolSchemaBuilder.example("scope", "CHAOS_RULES")
            ),
            (args, ch, ip) -> {
                Map<String, Object> mapped = mergeFilters(args);
                String scope = normalizeOpsQueryScope(strUpper(mapped, "scope", ""));
                if (scope.isEmpty()) {
                    if (mapped.get("runId") != null) {
                        scope = "SCENARIO_RUNS";
                    } else if (!firstNonBlankStr(mapped, "messageCode").isEmpty()) {
                        scope = "ROUTING_DRY_RUN";
                    } else {
                        scope = "CHAOS_RULES";
                    }
                }
                if ("CHAOS_RULES".equals(scope)) {
                    putIfNonBlank(mapped, "targetChannelCode", firstNonBlankStr(mapped, "targetChannelCode", "channelCode"));
                    putIfNonBlank(mapped, "targetPackageNo", firstNonBlankStr(mapped, "targetPackageNo", "packageNo"));
                    if (!mapped.containsKey("ruleStatus") && mapped.get("status") != null) {
                        mapped.put("ruleStatus", mapped.get("status"));
                    }
                    return registry.invokeInternal("cpes_chaos_list_rules", mapped, ch, ip);
                }
                if ("SCENARIO_PRESETS".equals(scope)) {
                    return registry.invokeInternal("cpes_list_scenario_presets", mapped, ch, ip);
                }
                if ("SCENARIO_RUNS".equals(scope)) {
                    if (!mapped.containsKey("runStatus") && mapped.get("status") != null) {
                        mapped.put("runStatus", mapped.get("status"));
                    }
                    if (!mapped.containsKey("presetCode") && mapped.get("keyword") != null) {
                        mapped.put("presetCode", mapped.get("keyword"));
                    }
                    return registry.invokeInternal("cpes_query_scenario_runs", mapped, ch, ip);
                }
                if ("TIME_WARP_CANDIDATES".equals(scope)) {
                    if (!mapped.containsKey("limit") && mapped.get("size") != null) {
                        mapped.put("limit", mapped.get("size"));
                    }
                    return registry.invokeInternal("cpes_query_time_warp_eligible_bills", mapped, ch, ip);
                }
                if ("WORKSTATIONS".equals(scope)) {
                    String pkg = firstNonBlankStr(mapped, "packageNo");
                    if (!pkg.isEmpty()) {
                        Map<String, Object> claimArgs = copyMap(mapped);
                        claimArgs.put("action", "LIST_CLAIMS_BY_PACKAGE");
                        return registry.invokeInternal("cpes_manage_smart_routing_rules", claimArgs, ch, ip);
                    }
                    Map<String, Object> listArgs = new LinkedHashMap<String, Object>();
                    listArgs.put("action", "LIST");
                    return registry.invokeInternal("cpes_manage_workstation", listArgs, ch, ip);
                }
                if ("ROUTING_DRY_RUN".equals(scope)) {
                    Map<String, Object> dryArgs = copyMap(mapped);
                    dryArgs.put("action", "DRY_RUN");
                    return registry.invokeInternal("cpes_workstation_claim_bill", dryArgs, ch, ip);
                }
                if ("SUBJECT_TARGETS".equals(scope)) {
                    Map<String, Object> subjArgs = new LinkedHashMap<String, Object>();
                    subjArgs.put("action", "LIST_NOTIFICATION_TARGETS");
                    return registry.invokeInternal("cpes_manage_business_subjects", subjArgs, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 scope：" + scope + "，合法值为 CHAOS_RULES / SCENARIO_PRESETS / SCENARIO_RUNS / TIME_WARP_CANDIDATES / WORKSTATIONS / ROUTING_DRY_RUN / SUBJECT_TARGETS"
                );
            }
        );

        // 9. CPES 权威规范知识库 + 附录2码表 + 状态机规则（4 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_knowledge",
                "CPES V1.4 官方规范检索/精读、附录2码表与业务状态机规则",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "一站式查阅内置 311 份 CPES V1.4 官方分册与业务规则：SEARCH（BM25 + CPES 离线语义词表检索，直接支持中文大白话提问、无点报文号与精确码值）、READ（不传 docId 自动列文档目录，传 docId 不传章节自动看大纲，传 heading/sectionIndex/startLine 精读章节）、APPENDIX2（查《附录2》全量 CDS 码值与运行参数，兼容 query/keyword）、RULES（状态机/全部逐跳业务流程/校验规则/通知场景/错误码）。",
                "纯只读查询",
                "call cpes_smart_knowledge '{\"mode\":\"SEARCH\",\"query\":\"票到期拒付后怎么追索\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("mode", "查阅模式（必填）：SEARCH / READ / APPENDIX2 / RULES", AiToolSchemaBuilder.enums("SEARCH", "READ", "APPENDIX2", "RULES"), true)
                    .stringProp("query", "SEARCH / APPENDIX2 / RULES 检索问句或关键词（支持中文大白话、无点报文号如 NES006、XML 标签；自动兼容 keyword）", false)
                    .stringProp("docId", "READ 时的文档 ID（留空自动列目录 LIST_DOCS；仅传 docId 自动输出大纲 OUTLINE）", false)
                    .stringProp("heading", "READ 时可选章节标题关键字（自动映射为 headingKeyword）", false)
                    .enumProp("readMode", "READ 时可选显式子模式：LIST_DOCS / OUTLINE / READ（通常省略自动推断）", AiToolSchemaBuilder.enums("LIST_DOCS", "OUTLINE", "READ"), false)
                    .intProp("sectionIndex", "READ 时可选章节序号", false)
                    .intProp("startLine", "READ 时可选起始行号", false)
                    .intProp("endLine", "READ 时可选截止行号", false)
                    .stringProp("categoryCode", "APPENDIX2 时的类别代码（如 CDS00019 / CDS00021）", false)
                    .stringProp("code", "APPENDIX2 时的精确码值（如 RE1021 / BT02）", false)
                    .boolProp("listCategories", "APPENDIX2 时为 true 返回全部 CDS 类别汇总", false)
                    .stringProp("category", "SEARCH / READ 时可选文档分类过滤（如 CORE / TRADE / MEM / CCM / APPENDIX）", false)
                    .stringProp("topic", "RULES 时的专题：OVERVIEW / PROTOCOL_SPEC / STATE_MACHINE / BUSINESS_FLOWS / VALIDATION_RULES / NOTIFICATION_SCENARIOS / ERROR_CODES", false)
                    .stringProp("domain", "RULES 时可选领域/分组过滤（如 NES / CES_TRADE / SECURITY_GATES / AR / NT）", false)
                    .stringProp("messageCode", "可选按报文号过滤（如 NES.006.001 / CES.004.002）", false)
                    .intProp("maxChars", "READ 时最大返回字符数（500~30000，默认 12000）", false)
                    .intProp("limit", "返回条数上限", false)
                    .objectProp("filters", "可选扩展过滤透传对象", false)
                    .build(),
                AiToolSchemaBuilder.example("mode", "SEARCH", "query", "拆包背书")
            ),
            (args, ch, ip) -> {
                Map<String, Object> mapped = mergeFilters(args);
                String rawMode = requireStrUpper(mapped, "mode", "知识库查阅模式");
                if ("SEARCH".equals(rawMode) || "KB".equals(rawMode)) {
                    if (!mapped.containsKey("query") && mapped.get("keyword") != null) {
                        mapped.put("query", mapped.get("keyword"));
                    }
                    return registry.invokeInternal("cpes_kb_search", mapped, ch, ip);
                }
                if ("READ".equals(rawMode) || "DOC".equals(rawMode) || "DOCS".equals(rawMode)
                    || "LIST_DOCS".equals(rawMode) || "OUTLINE".equals(rawMode)) {
                    if (!mapped.containsKey("headingKeyword") && mapped.get("heading") != null) {
                        mapped.put("headingKeyword", mapped.get("heading"));
                    }
                    String explicitReadMode = strUpper(mapped, "readMode", "");
                    String docId = firstNonBlankStr(mapped, "docId");
                    boolean hasSlice = !firstNonBlankStr(mapped, "headingKeyword", "heading").isEmpty()
                        || mapped.get("sectionIndex") != null
                        || mapped.get("startLine") != null
                        || mapped.get("endLine") != null;
                    String innerMode;
                    if (!explicitReadMode.isEmpty()) {
                        innerMode = explicitReadMode;
                    } else if ("LIST_DOCS".equals(rawMode) || "OUTLINE".equals(rawMode)) {
                        innerMode = rawMode;
                    } else if (docId.isEmpty()) {
                        innerMode = "LIST_DOCS";
                    } else if (!hasSlice) {
                        innerMode = "OUTLINE";
                    } else {
                        innerMode = "READ";
                    }
                    mapped.put("mode", innerMode);
                    return registry.invokeInternal("cpes_kb_read_section", mapped, ch, ip);
                }
                if ("APPENDIX2".equals(rawMode) || "APPENDIX".equals(rawMode) || "CODE".equals(rawMode) || "CODES".equals(rawMode)) {
                    if (!mapped.containsKey("keyword") && mapped.get("query") != null) {
                        mapped.put("keyword", mapped.get("query"));
                    }
                    return registry.invokeInternal("cpes_kb_lookup_appendix_code", mapped, ch, ip);
                }
                if ("RULES".equals(rawMode) || "RULE".equals(rawMode) || "FLOW".equals(rawMode) || "FLOWS".equals(rawMode)) {
                    if (!mapped.containsKey("keyword") && mapped.get("query") != null) {
                        mapped.put("keyword", mapped.get("query"));
                    }
                    if (firstNonBlankStr(mapped, "topic").isEmpty()) {
                        mapped.put("topic", ("FLOW".equals(rawMode) || "FLOWS".equals(rawMode)) ? "BUSINESS_FLOWS" : "OVERVIEW");
                    }
                    return registry.invokeInternal("cpes_query_rules_and_flows", mapped, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 mode：" + rawMode + "，合法值为 SEARCH / READ / APPENDIX2 / RULES"
                );
            }
        );

        // 10. 研发协议工具箱：XSD/样例/预检/字典 + XML Diff + 191B/SM2 密码助手 + 公式试算（4 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_protocol_tools",
                "研发协议工具箱（XSD/样例/预检、XML语义对比、191B/SM2加验签与CPES公式试算）",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "研发联调全能工具箱：SCHEMA（完整XSD字段树）/ SAMPLE（合规XML样例）/ VALIDATE（XSD+头预检，传 xml 或 rawBase64）/ DICTIONARY（全站字典）；DIFF_XML（两条XML或与标准样例语义/顺序对比）；CRYPTO（191B报头编解码、合规标识生成、SM2/PKCS#7验签诊断，配 cryptoAction）；FORMULA（贴现/转贴现/回购/再贴现/拆包高精度 BigDecimal 公式试算，配 formulaType）。",
                "纯只读计算与校验，无写副作用",
                "call cpes_smart_protocol_tools '{\"mode\":\"SAMPLE\",\"messageCode\":\"NES.006.001\",\"direction\":\"U\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("mode", "工具模式（必填）：SCHEMA / SAMPLE / VALIDATE / DICTIONARY / DIFF_XML / CRYPTO / FORMULA", AiToolSchemaBuilder.enums("SCHEMA", "SAMPLE", "VALIDATE", "DICTIONARY", "DIFF_XML", "CRYPTO", "FORMULA"), true)
                    .stringProp("messageCode", "报文号（支持简写如 nes006 / ces004）", false)
                    .enumProp("direction", "报文方向：U（上行）/ D（下行）", AiToolSchemaBuilder.enums("U", "D"), false)
                    .stringProp("xml", "VALIDATE / DIFF_XML / CRYPTO 时的 XML 或 191B+XML 文本", false)
                    .stringProp("rawBase64", "VALIDATE / CRYPTO 时的原始字节 Base64（精确检测 BOM）", false)
                    .stringProp("leftXml", "DIFF_XML 左侧 XML（省略时自动取 xml）", false)
                    .stringProp("rightXml", "DIFF_XML 右侧基准 XML", false)
                    .boolProp("compareWithSample", "DIFF_XML 时与标准样例比对", false)
                    .boolProp("ignoreValues", "DIFF_XML 时仅比对结构与顺序", false)
                    .enumProp("cryptoAction", "CRYPTO 模式动作：DECODE_HEADER / ENCODE_HEADER / GENERATE_IDS / VERIFY_SIGNATURE / SIGN_PREVIEW", AiToolSchemaBuilder.enums("DECODE_HEADER", "ENCODE_HEADER", "GENERATE_IDS", "VERIFY_SIGNATURE", "SIGN_PREVIEW"), false)
                    .enumProp("formulaType", "FORMULA 模式公式类型：DISCOUNT / TRANSFER_DISCOUNT / BT01 / RBT01 / PLEDGED_REPO / BT02 / RBT02 / OUTRIGHT_REPO / BT03 / SUBRANGE", AiToolSchemaBuilder.enums("DISCOUNT", "TRANSFER_DISCOUNT", "BT01", "RBT01", "PLEDGED_REPO", "BT02", "RBT02", "OUTRIGHT_REPO", "BT03", "SUBRANGE"), false)
                    .objectProp("payload", "可选透传额外参数对象（SCHEMA: includeRawXsd；DICTIONARY: keyword；DIFF_XML: leftId/leftMessageId/rightId/rightMessageId；CRYPTO: channelCode/senderChannelCode/receiverChannelCode/participantCode/mainBodyXml/signatureBase64/signatureType/packageNo；FORMULA: faceAmount/sumAmount/buyAmount/annualRate/ratePercent/firstRate/secondRate/tenorDays/adjustDays/repoDays/remainingDaysToDue/settlementDate/dueDate/firstSettleDate/secondSettleDate/bills/subrange/startNo/stdAmt/splitAmounts）", false)
                    .build(),
                AiToolSchemaBuilder.example("mode", "SAMPLE", "messageCode", "NES.006.001", "direction", "U")
            ),
            (args, ch, ip) -> {
                String mode = requireStrUpper(args, "mode", "协议工具模式");
                Map<String, Object> merged = mergePayload(args);
                // 宽容直通：若 AI 直接把 cryptoAction 或 formulaType 写到了 mode，自动纠偏路由
                if (isCryptoSubMode(mode)) {
                    merged.put("cryptoAction", mode);
                    mode = "CRYPTO";
                } else if (isFormulaSubType(mode)) {
                    merged.put("formulaType", mode);
                    mode = "FORMULA";
                }
                if ("SCHEMA".equals(mode) || "SAMPLE".equals(mode) || "VALIDATE".equals(mode) || "DICTIONARY".equals(mode)) {
                    merged.put("mode", mode);
                    if ("VALIDATE".equals(mode)) {
                        String xmlText = firstNonBlankStr(merged, "xml");
                        if (!xmlText.isEmpty()) {
                            merged.put("payload", xmlText);
                        } else if (merged.get("payload") instanceof Map) {
                            merged.remove("payload");
                        }
                    }
                    return registry.invokeInternal("cpes_protocol_assistant", merged, ch, ip);
                }
                if ("DIFF_XML".equals(mode) || "DIFF".equals(mode)) {
                    if (firstNonBlankStr(merged, "leftXml").isEmpty() && !firstNonBlankStr(merged, "xml").isEmpty()) {
                        merged.put("leftXml", merged.get("xml"));
                    }
                    return registry.invokeInternal("cpes_diff_xml", merged, ch, ip);
                }
                if ("CRYPTO".equals(mode)) {
                    String cryptoMode = firstNonBlankStr(merged, "cryptoAction", "action").toUpperCase(Locale.ROOT);
                    if (cryptoMode.isEmpty() && args != null && args.get("payload") instanceof Map) {
                        Object nestedMode = ((Map<?, ?>) args.get("payload")).get("mode");
                        if (nestedMode != null && !String.valueOf(nestedMode).trim().isEmpty()) {
                            cryptoMode = String.valueOf(nestedMode).trim().toUpperCase(Locale.ROOT);
                        }
                    }
                    if (cryptoMode.isEmpty()) {
                        if (!firstNonBlankStr(merged, "rawBase64").isEmpty()) {
                            cryptoMode = "DECODE_HEADER";
                        } else if (!firstNonBlankStr(merged, "senderChannelCode", "channelCode", "packageNo").isEmpty()
                            && firstNonBlankStr(merged, "xml").isEmpty()) {
                            cryptoMode = "GENERATE_IDS";
                        } else {
                            throw new AiAccessException(
                                HttpStatus.BAD_REQUEST,
                                "AI_ARG_REQUIRED",
                                "mode=CRYPTO 时请传入 cryptoAction（合法值：DECODE_HEADER / ENCODE_HEADER / GENERATE_IDS / VERIFY_SIGNATURE / SIGN_PREVIEW）"
                            );
                        }
                    }
                    merged.put("mode", cryptoMode);
                    if (merged.get("payload") instanceof Map) {
                        merged.remove("payload");
                    }
                    return registry.invokeInternal("cpes_protocol_crypto_helper", merged, ch, ip);
                }
                if ("FORMULA".equals(mode)) {
                    String ft = normalizeFormulaType(firstNonBlankStr(merged, "formulaType", "type"));
                    if (ft.isEmpty()) {
                        throw new AiAccessException(
                            HttpStatus.BAD_REQUEST,
                            "AI_ARG_REQUIRED",
                            "mode=FORMULA 时请传入 formulaType（合法值：DISCOUNT / TRANSFER_DISCOUNT / BT01 / RBT01 / PLEDGED_REPO / BT02 / RBT02 / OUTRIGHT_REPO / BT03 / SUBRANGE）"
                        );
                    }
                    merged.put("formulaType", ft);
                    // 常见金融参数别名兼容：amount -> faceAmount / buyAmount, rate -> annualRate, tradeDate -> settlementDate
                    if (merged.get("amount") != null) {
                        if ("PLEDGED_REPO".equals(ft) || "BT02".equals(ft) || "RBT02".equals(ft)) {
                            if (!merged.containsKey("buyAmount")) {
                                merged.put("buyAmount", merged.get("amount"));
                            }
                        } else if (!merged.containsKey("faceAmount")) {
                            merged.put("faceAmount", merged.get("amount"));
                        }
                    }
                    if (merged.get("rate") != null && !merged.containsKey("annualRate") && !merged.containsKey("ratePercent")) {
                        merged.put("annualRate", merged.get("rate"));
                    }
                    if (merged.get("tradeDate") != null && !merged.containsKey("settlementDate")) {
                        merged.put("settlementDate", merged.get("tradeDate"));
                    }
                    return registry.invokeInternal("cpes_calculate_cpes_formula", merged, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 mode：" + mode + "，合法值为 SCHEMA / SAMPLE / VALIDATE / DICTIONARY / DIFF_XML / CRYPTO / FORMULA"
                );
            }
        );
    }

    private void registerSmartWriteTools(AiToolRegistry registry) {
        // 11. 场景造票模板查看、历史查询与代签续跑（3 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_scenario_runs",
                "场景造票模板目录、运行历史查询与挂起任务一键代签续跑",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "配合 cpes_create_scenario_bill 使用：action=RESUME_PROXY（对 WAITING_EXTERNAL 挂起任务一键由模拟器代签续跑，需 runId）；同时兼容 PRESETS/QUERY（纯只读查询推荐优先用免弹窗的 cpes_smart_query_ops(scope=\"SCENARIO_PRESETS\"|\"SCENARIO_RUNS\")）。",
                "受控写操作（仅 RESUME_PROXY 产生协议代签写操作）",
                "call cpes_smart_scenario_runs '{\"action\":\"PRESETS\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("action", "动作（省略默认 QUERY）：PRESETS / QUERY / RESUME_PROXY", AiToolSchemaBuilder.enums("PRESETS", "QUERY", "RESUME_PROXY"), false)
                    .intProp("runId", "QUERY 单次详情或 RESUME_PROXY 时的场景运行主键 ID", false)
                    .stringProp("runStatus", "QUERY 状态筛选（如 WAITING_EXTERNAL / COMPLETED / FAILED）", false)
                    .stringProp("presetCode", "QUERY 模板筛选", false)
                    .stringProp("packageNo", "QUERY 包号筛选", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数，默认 15", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "QUERY", "size", 10)
            ),
            (args, ch, ip) -> {
                String action = strUpper(args, "action", "");
                if (action.isEmpty()) {
                    action = "QUERY";
                }
                if ("PRESETS".equals(action) || "LIST_PRESETS".equals(action) || "TEMPLATES".equals(action)) {
                    return registry.invokeInternal("cpes_list_scenario_presets", args, ch, ip);
                }
                if ("RESUME_PROXY".equals(action) || "RESUME".equals(action) || "PROXY".equals(action)) {
                    return registry.invokeInternal("cpes_resume_scenario_with_proxy", args, ch, ip);
                }
                if ("QUERY".equals(action) || "LIST".equals(action) || "HISTORY".equals(action) || "DETAIL".equals(action)) {
                    return registry.invokeInternal("cpes_query_scenario_runs", args, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 action：" + action + "，合法值为 PRESETS / QUERY / RESUME_PROXY"
                );
            }
        );

        // 12. 单票时空机（含可调期票据检索 + 调期执行，2 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_time_warp",
                "单票时空机（省略票号查可调期候选票，传 billId 或 packageNo 直接平移单票日期）",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "不动全局营业日、仅平移单张活跃票据的出票日/到期日/回购开放日：传入 billId 或 packageNo 与目标偏移（dueOffsetDays=1明日到期/0今日到期/-1昨日逾期，或 deltaDays / targetDueDate）即立即调期；两者均留空兼容返回可调期候选票（纯只读查候选推荐优先用免弹窗的 cpes_smart_query_ops(scope=\"TIME_WARP_CANDIDATES\")）。",
                "受控写操作，仅修改单票日期，严禁改动全局营业日",
                "call cpes_smart_time_warp '{\"packageNo\":\"...\",\"dueOffsetDays\":1}'",
                AiToolSchemaBuilder.object()
                    .intProp("billId", "目标票据主键 ID（与 packageNo 二选一；两者均留空时列出候选票）", false)
                    .stringProp("packageNo", "目标 30 位票据包号（与 billId 二选一；两者均留空时列出候选票）", false)
                    .enumProp("mode", "调期模式（可省略自动推断）：SET_DUE_OFFSET / SHIFT_DAYS / EXACT_DATES", AiToolSchemaBuilder.enums("SET_DUE_OFFSET", "SHIFT_DAYS", "EXACT_DATES"), false)
                    .intProp("dueOffsetDays", "到期日相对当前营业日偏移天数（1=明日到期，0=今日到期，-1=已逾期1天）", false)
                    .intProp("deltaDays", "SHIFT_DAYS 整体平移天数（负数代表往回推近到期）", false)
                    .stringProp("targetIssueDate", "EXACT_DATES 时的出票日 yyyy-MM-dd", false)
                    .stringProp("targetDueDate", "EXACT_DATES 时的到期日 yyyy-MM-dd", false)
                    .intProp("repoOpenOffsetDays", "可选回购式贴现回购开放日偏移天数", false)
                    .intProp("repoDueOffsetDays", "可选回购式贴现回购截止日偏移天数", false)
                    .boolProp("openRepoWindow", "快捷开关：为 true 且未指定 repoOpenOffsetDays 时自动将回购开放日平移至今日(0)", false)
                    .boolProp("triggerPromptPayment", "若调期后已到期，是否立刻触发单票提示付款（默认 false）", false)
                    .boolProp("triggerRepoMaturity", "若调期后回购已逾期，是否立刻触发单票回购解押（默认 false）", false)
                    .stringProp("keyword", "检索候选票时的关键字过滤", false)
                    .intProp("limit", "检索候选票返回条数（默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("limit", 10)
            ),
            (args, ch, ip) -> {
                Map<String, Object> mapped = copyMap(args);
                if (!mapped.containsKey("billId") && mapped.get("id") != null) {
                    mapped.put("billId", mapped.get("id"));
                }
                String pkg = firstNonBlankStr(mapped, "packageNo");
                Long billId = firstLong(mapped, "billId");
                if (pkg.isEmpty() && billId == null) {
                    return registry.invokeInternal("cpes_query_time_warp_eligible_bills", mapped, ch, ip);
                }
                if (isTruthy(mapped.get("openRepoWindow")) && mapped.get("repoOpenOffsetDays") == null) {
                    mapped.put("repoOpenOffsetDays", Integer.valueOf(0));
                }
                return registry.invokeInternal("cpes_time_warp_bill", mapped, ch, ip);
            }
        );

        // 13. 人工审批决策 + DVP 排队清算推进（2 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_approve_and_clear",
                "虚拟机构人工审批决策（同意/拒绝/撤销）与 DVP 排队清算推进",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "统一处理联调卡点中的审批与资金清算：target=APPROVAL（对 sim_approval_task 审批 APPROVE/REJECT/CANCEL，自动兼容 decision/action 与 reason/note）；target=CLEARING（将排队中单笔 DVP 清算推进为成功或失败并触发 CAS.001，支持 clearingRequestId/clearingId 或按 30 位 packageNo 自动定位 QUEUED 清算）。",
                "受控写操作，限定单条待办或单笔清算请求",
                "call cpes_smart_approve_and_clear '{\"target\":\"APPROVAL\",\"taskId\":1,\"decision\":\"APPROVE\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("target", "处理对象（可省略自动推断）：APPROVAL（人工审批）/ CLEARING（DVP排队清算）", AiToolSchemaBuilder.enums("APPROVAL", "CLEARING"), false)
                    .intProp("taskId", "APPROVAL 时的待办主键 ID", false)
                    .enumProp("decision", "APPROVAL 决策（兼容 action）：APPROVE / REJECT / CANCEL", AiToolSchemaBuilder.enums("APPROVE", "REJECT", "CANCEL"), false)
                    .intProp("clearingRequestId", "CLEARING 时的清算请求主键 ID（兼容 clearingId）", false)
                    .intProp("clearingId", "CLEARING 时 clearingRequestId 的别名", false)
                    .stringProp("packageNo", "CLEARING 时可按 30 位票据包号自动匹配排队中(QUEUED)清算请求", false)
                    .enumProp("outcome", "CLEARING 结果（兼容布尔 success）：SUCCESS（默认）/ FAIL", AiToolSchemaBuilder.enums("SUCCESS", "FAIL"), false)
                    .boolProp("success", "CLEARING 布尔结果别名（true=成功 / false=失败）", false)
                    .boolProp("crossChannel", "CLEARING 时可选是否强制跨渠道模式", false)
                    .stringProp("reason", "可选审批备注或原因说明（自动映射为 note）", false)
                    .build(),
                AiToolSchemaBuilder.example("target", "APPROVAL", "taskId", 1, "decision", "APPROVE")
            ),
            (args, ch, ip) -> {
                String target = strUpper(args, "target", "");
                if (target.isEmpty()) {
                    if (args != null && args.get("taskId") != null) {
                        target = "APPROVAL";
                    } else if (args != null && (args.get("clearingRequestId") != null
                        || args.get("clearingId") != null
                        || !firstNonBlankStr(args, "packageNo").isEmpty())) {
                        target = "CLEARING";
                    } else {
                        throw new AiAccessException(
                            HttpStatus.BAD_REQUEST,
                            "AI_ARG_REQUIRED",
                            "缺少必填参数 target（合法值：APPROVAL / CLEARING）"
                        );
                    }
                }
                Map<String, Object> mapped = copyMap(args);
                if ("APPROVAL".equals(target) || "APPROVE".equals(target) || "TASK".equals(target)) {
                    Long taskId = firstLong(mapped, "taskId", "id");
                    if (taskId != null) {
                        mapped.put("taskId", taskId);
                    }
                    String rawDecision = firstNonBlankStr(mapped, "decision", "action").toUpperCase(Locale.ROOT);
                    if ("ACCEPT".equals(rawDecision) || "PASS".equals(rawDecision) || "AGREE".equals(rawDecision)) {
                        rawDecision = "APPROVE";
                    } else if ("DENY".equals(rawDecision) || "REFUSE".equals(rawDecision)) {
                        rawDecision = "REJECT";
                    }
                    if (!rawDecision.isEmpty()) {
                        mapped.put("action", rawDecision);
                    }
                    if (!mapped.containsKey("note") && mapped.get("reason") != null) {
                        mapped.put("note", mapped.get("reason"));
                    }
                    return registry.invokeInternal("cpes_decide_manual_approval", mapped, ch, ip);
                }
                if ("CLEARING".equals(target) || "CLEAR".equals(target) || "DVP".equals(target)) {
                    Long reqId = firstLong(mapped, "clearingRequestId", "clearingId", "id");
                    if (reqId == null) {
                        String pkg = firstNonBlankStr(mapped, "packageNo");
                        if (!pkg.isEmpty() && paymentMapper != null) {
                            reqId = findQueuedClearingIdByPackageNo(pkg);
                            if (reqId == null) {
                                throw new AiAccessException(
                                    HttpStatus.NOT_FOUND,
                                    "QUEUED_CLEARING_NOT_FOUND",
                                    "未找到票据包 " + pkg + " 处于 QUEUED 状态的排队清算请求（请查看 recoveryHint.queuedClearings）"
                                );
                            }
                        }
                    }
                    if (reqId != null) {
                        mapped.put("clearingRequestId", reqId);
                    }
                    if (!mapped.containsKey("success") && mapped.get("outcome") != null) {
                        String outcome = String.valueOf(mapped.get("outcome")).trim().toUpperCase(Locale.ROOT);
                        if ("FAIL".equals(outcome) || "FAILED".equals(outcome) || "FALSE".equals(outcome)) {
                            mapped.put("success", Boolean.FALSE);
                        } else if ("SUCCESS".equals(outcome) || "SUCCEEDED".equals(outcome) || "TRUE".equals(outcome) || "OK".equals(outcome)) {
                            mapped.put("success", Boolean.TRUE);
                        } else {
                            throw new AiAccessException(
                                HttpStatus.BAD_REQUEST,
                                "AI_ARG_INVALID",
                                "不支持的 outcome：" + outcome + "，合法值为 SUCCESS / FAIL"
                            );
                        }
                    }
                    return registry.invokeInternal("cpes_complete_pending_clearing", mapped, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 target：" + target + "，合法值为 APPROVAL / CLEARING"
                );
            }
        );

        // 14. 运维恢复与点对点联调发报（5 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_ops_recover",
                "失败下行重发/改派、协议异常补收与单渠道点对点样例/协同报文",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "聚合 5 类单对象联调恢复与点对点下行动作：RESEND_DOWNLINK（重发失败 Outbox，自动兼容 outboxId/taskId）、MANAGE_DOWNLINK（单条任务改派工作站/改期/取消，配 manageAction=REASSIGN|RESCHEDULE|CANCEL）、REPROCESS_FAILURE（协议异常安全补收，传 failureId）、SAMPLE_DOWNLINK（发送合规 SM2 签名模拟下行，传 channelCode + messageCode）、CCM_COLLAB（发送渠道间 CCM008/CCM009/CCM010 协同报文，配 ccmType/type + senderChannelCode + receiverChannelCode + content）。",
                "受控写操作，严格限定单条任务或单渠道点对点，禁止广播",
                "call cpes_smart_ops_recover '{\"action\":\"RESEND_DOWNLINK\",\"outboxId\":1}'",
                AiToolSchemaBuilder.object()
                    .enumProp("action", "动作（必填）：RESEND_DOWNLINK / MANAGE_DOWNLINK / REPROCESS_FAILURE / SAMPLE_DOWNLINK / CCM_COLLAB", AiToolSchemaBuilder.enums("RESEND_DOWNLINK", "MANAGE_DOWNLINK", "REPROCESS_FAILURE", "SAMPLE_DOWNLINK", "CCM_COLLAB"), true)
                    .intProp("outboxId", "RESEND_DOWNLINK / MANAGE_DOWNLINK 时的下行任务主键（兼容 taskId）", false)
                    .intProp("taskId", "outboxId 的别名", false)
                    .enumProp("manageAction", "MANAGE_DOWNLINK 子动作：REASSIGN / RESCHEDULE / CANCEL", AiToolSchemaBuilder.enums("REASSIGN", "RESCHEDULE", "CANCEL"), false)
                    .intProp("failureId", "REPROCESS_FAILURE 时的协议异常主键", false)
                    .stringProp("channelCode", "SAMPLE_DOWNLINK 的目标 6 位渠道号 / CCM_COLLAB 的发送方 6 位渠道号", false)
                    .stringProp("messageCode", "SAMPLE_DOWNLINK 报文号（如 CIM.018.001 / CAS.001.002）", false)
                    .enumProp("ccmType", "CCM_COLLAB 协同类型（兼容 type）：CCM008 / CCM009 / CCM010", AiToolSchemaBuilder.enums("CCM008", "CCM009", "CCM010"), false)
                    .stringProp("senderChannelCode", "CCM_COLLAB 发送方/查询方/查复方 6 位渠道号", false)
                    .stringProp("receiverChannelCode", "CCM_COLLAB 接收方/查复方 6 位渠道号（发票交所填 000000）", false)
                    .stringProp("content", "CCM_COLLAB 正文内容", false)
                    .intProp("originalQueryInstanceId", "CCM_COLLAB(CCM010) 必填：原下行 CCM.009 报文主键 ID", false)
                    .stringProp("reason", "可选原因说明", false)
                    .objectProp("payload", "可选透传扩展字段（如 workstationId / endpointUrl / scheduledAt / packageNo / queryId 等）", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "RESEND_DOWNLINK", "outboxId", 1)
            ),
            (args, ch, ip) -> {
                String action = requireStrUpper(args, "action", "运维恢复动作");
                Map<String, Object> merged = mergePayload(args);
                if ("RESEND_DOWNLINK".equals(action) || "RESEND".equals(action)) {
                    Long outboxId = firstLong(merged, "outboxId", "taskId", "id");
                    if (outboxId != null) {
                        merged.put("outboxId", outboxId);
                    }
                    return registry.invokeInternal("cpes_resend_failed_downlink", merged, ch, ip);
                }
                if ("MANAGE_DOWNLINK".equals(action)) {
                    Long outboxId = firstLong(merged, "outboxId", "taskId", "id");
                    if (outboxId != null) {
                        merged.put("outboxId", outboxId);
                    }
                    String subAction = firstNonBlankStr(merged, "manageAction", "subAction").toUpperCase(Locale.ROOT);
                    if (subAction.isEmpty() && args != null && args.get("payload") instanceof Map) {
                        Object nestedAct = ((Map<?, ?>) args.get("payload")).get("action");
                        if (nestedAct != null && !String.valueOf(nestedAct).trim().isEmpty()) {
                            subAction = String.valueOf(nestedAct).trim().toUpperCase(Locale.ROOT);
                        }
                    }
                    if (subAction.isEmpty()) {
                        if (merged.get("workstationId") != null || !firstNonBlankStr(merged, "endpointUrl").isEmpty()) {
                            subAction = "REASSIGN";
                        } else if (!firstNonBlankStr(merged, "scheduledAt").isEmpty()) {
                            subAction = "RESCHEDULE";
                        } else {
                            throw new AiAccessException(
                                HttpStatus.BAD_REQUEST,
                                "AI_ARG_REQUIRED",
                                "action=MANAGE_DOWNLINK 时请传入 manageAction（合法值：REASSIGN / RESCHEDULE / CANCEL）"
                            );
                        }
                    }
                    merged.put("action", subAction);
                    return registry.invokeInternal("cpes_manage_downlink_task", merged, ch, ip);
                }
                if ("REPROCESS_FAILURE".equals(action) || "REPROCESS".equals(action)) {
                    Long failureId = firstLong(merged, "failureId", "id");
                    if (failureId != null) {
                        merged.put("failureId", failureId);
                    }
                    return registry.invokeInternal("cpes_reprocess_protocol_failure", merged, ch, ip);
                }
                if ("SAMPLE_DOWNLINK".equals(action) || "SAMPLE".equals(action)) {
                    String targetCh = firstNonBlankStr(merged, "targetChannelCode", "channelCode");
                    putIfNonBlank(merged, "targetChannelCode", targetCh);
                    return registry.invokeInternal("cpes_trigger_sample_downlink", merged, ch, ip);
                }
                if ("CCM_COLLAB".equals(action) || "CCM".equals(action)) {
                    String rawType = firstNonBlankStr(merged, "ccmType", "type", "collabAction", "messageCode");
                    String ccmType = normalizeCcmCollabType(rawType);
                    if (!ccmType.isEmpty()) {
                        merged.put("type", ccmType);
                    }
                    if (firstNonBlankStr(merged, "senderChannelCode").isEmpty() && !firstNonBlankStr(merged, "channelCode").isEmpty()) {
                        merged.put("senderChannelCode", merged.get("channelCode"));
                    }
                    return registry.invokeInternal("cpes_send_ccm_collab_message", merged, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 action：" + action + "，合法值为 RESEND_DOWNLINK / MANAGE_DOWNLINK / REPROCESS_FAILURE / SAMPLE_DOWNLINK / CCM_COLLAB"
                );
            }
        );

        // 15. 工作站名片 + 票据包认领/路由试算 + 智能分流规则（3 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_workstation_routing",
                "开发者工作站名片、票据包认领/路由试算与智能分流规则统一管理",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "同渠道多人防串台一站式管理：scope=WORKSTATION（CREATE/UPDATE/DELETE/LIST 个人工作站名片）、CLAIM（CLAIM/DRY_RUN/LIST 票据包认领与路由试算）、RULES（CREATE_PATTERN_RULE/UPDATE_PATTERN_RULE/TOGGLE_RULE/DELETE_RULE/DELETE_LINEAGE/LIST）。纯只读查看或路由试算推荐优先用免弹窗的 cpes_smart_query_ops(scope=\"WORKSTATIONS\"|\"ROUTING_DRY_RUN\")。",
                "受控写操作，不修改共享渠道全局默认回调地址",
                "call cpes_smart_workstation_routing '{\"scope\":\"WORKSTATION\",\"action\":\"LIST\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("scope", "管理域（可按 action 自动推断）：WORKSTATION / CLAIM / RULES", AiToolSchemaBuilder.enums("WORKSTATION", "CLAIM", "RULES"), false)
                    .stringProp("action", "具体动作（省略默认 LIST）：WORKSTATION(LIST/CREATE/UPDATE/DELETE)、CLAIM(LIST/DRY_RUN/CLAIM)、RULES(LIST/LIST_CLAIMS_BY_PACKAGE/CREATE_PATTERN_RULE/UPDATE_PATTERN_RULE/TOGGLE_RULE/DELETE_RULE/DELETE_LINEAGE)", false)
                    .intProp("workstationId", "目标工作站主键 ID", false)
                    .intProp("ruleId", "RULES 时规则/认领主键 ID", false)
                    .intProp("lineageId", "RULES(DELETE_LINEAGE) 时血缘记录主键 ID", false)
                    .stringProp("channelCode", "目标 6 位渠道号或 * 全渠道", false)
                    .stringProp("packageNo", "目标 30 位票据包号", false)
                    .stringProp("devName", "工作站名称", false)
                    .stringProp("callbackUrl", "本机回调 URL", false)
                    .boolProp("bindCurrentClientIp", "CREATE/UPDATE 时自动绑定当前调用方 IP", false)
                    .objectProp("payload", "可选透传扩展参数（WORKSTATION: workstationIp/lineageEnabled/enabled/remark；CLAIM: messageCode/overrideEndpointUrl；RULES: ruleName/messageCodePattern/businessType/overrideEndpointUrl/priority/enabled/remark）", false)
                    .build(),
                AiToolSchemaBuilder.example("scope", "WORKSTATION", "action", "LIST")
            ),
            (args, ch, ip) -> {
                String scope = strUpper(args, "scope", "");
                Map<String, Object> merged = mergePayload(args);
                String rawAction = strUpper(merged, "action", "");
                if (scope.isEmpty()) {
                    scope = inferRoutingScope(rawAction);
                    if (scope.isEmpty()) {
                        throw new AiAccessException(
                            HttpStatus.BAD_REQUEST,
                            "AI_ARG_REQUIRED",
                            "缺少必填参数 scope（合法值：WORKSTATION / CLAIM / RULES）"
                        );
                    }
                }
                if ("WORKSTATION".equals(scope) || "WS".equals(scope)) {
                    String act = rawAction.isEmpty() ? "LIST" : rawAction;
                    if ("SNAPSHOT".equals(act) || "QUERY".equals(act)) {
                        act = "LIST";
                    } else if ("BIND".equals(act)) {
                        act = "CREATE";
                    } else if ("REMOVE".equals(act)) {
                        act = "DELETE";
                    }
                    merged.put("action", act);
                    return registry.invokeInternal("cpes_manage_workstation", merged, ch, ip);
                }
                if ("CLAIM".equals(scope)) {
                    String act = rawAction.isEmpty() ? "LIST" : rawAction;
                    if ("SNAPSHOT".equals(act) || "QUERY".equals(act)) {
                        act = "LIST";
                    } else if ("TEST".equals(act) || "SIMULATE".equals(act)) {
                        act = "DRY_RUN";
                    } else if ("BIND".equals(act)) {
                        act = "CLAIM";
                    }
                    merged.put("action", act);
                    return registry.invokeInternal("cpes_workstation_claim_bill", merged, ch, ip);
                }
                if ("RULES".equals(scope) || "RULE".equals(scope)) {
                    String act = rawAction.isEmpty() ? "LIST" : rawAction;
                    if ("LIST".equals(act) || "SNAPSHOT".equals(act) || "LIST_CLAIMS".equals(act)) {
                        if (!firstNonBlankStr(merged, "packageNo").isEmpty()) {
                            merged.put("action", "LIST_CLAIMS_BY_PACKAGE");
                            return registry.invokeInternal("cpes_manage_smart_routing_rules", merged, ch, ip);
                        }
                        Map<String, Object> listArgs = new LinkedHashMap<String, Object>();
                        listArgs.put("action", "LIST");
                        return registry.invokeInternal("cpes_manage_workstation", listArgs, ch, ip);
                    }
                    if ("CREATE_RULE".equals(act) || "CREATE".equals(act)) {
                        act = "CREATE_PATTERN_RULE";
                    } else if ("UPDATE_RULE".equals(act) || "UPDATE".equals(act)) {
                        act = "UPDATE_PATTERN_RULE";
                    } else if ("TOGGLE".equals(act)) {
                        act = "TOGGLE_RULE";
                    } else if ("UNCLAIM".equals(act) || "DELETE".equals(act) || "REMOVE_RULE".equals(act)) {
                        act = "DELETE_RULE";
                    } else if ("CLEAR_LINEAGE".equals(act) || "REMOVE_LINEAGE".equals(act)) {
                        act = "DELETE_LINEAGE";
                    }
                    merged.put("action", act);
                    return registry.invokeInternal("cpes_manage_smart_routing_rules", merged, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 scope：" + scope + "，合法值为 WORKSTATION / CLAIM / RULES"
                );
            }
        );

        // 16. 混沌故障演练一体化（查/注入/清理，3 合 1）
        registry.registerSmartTool(
            new AiToolDefinition(
                "cpes_smart_chaos",
                "混沌工程故障演练一站式管理（查询规则与命中、作用域隔离注入、安全清理）",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "统一管理金融级混沌故障：action=INJECT（向指定渠道/工作站/包号或 billId 注入七大真实故障原语：DELAY/REORDER/DUPLICATE/DROP_OR_FAIL/CHANNEL_STRIKE/GHOST_TIMEOUT/FORCE_REJECT，TTL≤1800s，扁平故障参数自动归集至 config）、CLEAR（按 ruleId 或 targetChannelCode/targetWorkstationId/targetPackageNo/billId 精准停用，全局熔断须显式传 emergencyStopAll=true）、LIST（兼容只读查询，纯只读查看规则推荐优先用免弹窗的 cpes_smart_query_ops(scope=\"CHAOS_RULES\")）。",
                "受控写操作：INJECT 强制隔离作用域且 TTL≤1800s；CLEAR 禁止无作用域静默清场",
                "call cpes_smart_chaos '{\"action\":\"LIST\"}'",
                AiToolSchemaBuilder.object()
                    .allowAdditionalProperties()
                    .enumProp("action", "动作（必填）：LIST / INJECT / CLEAR", AiToolSchemaBuilder.enums("LIST", "INJECT", "CLEAR"), true)
                    .enumProp("faultType", "INJECT 七大真实故障原语：DELAY / REORDER / DUPLICATE / DROP_OR_FAIL / CHANNEL_STRIKE / GHOST_TIMEOUT / FORCE_REJECT", AiToolSchemaBuilder.enums("DELAY", "REORDER", "DUPLICATE", "DROP_OR_FAIL", "CHANNEL_STRIKE", "GHOST_TIMEOUT", "FORCE_REJECT"), false)
                    .enumProp("direction", "可选拦截方向（可省略按 faultType 自动推断）：OUTBOUND / INBOUND", AiToolSchemaBuilder.enums("OUTBOUND", "INBOUND"), false)
                    .stringProp("ruleName", "INJECT 规则名称（可选）", false)
                    .stringProp("targetChannelCode", "目标隔离 6 位渠道号（兼容 channelCode）", false)
                    .intProp("targetWorkstationId", "目标隔离工作站 ID（兼容 workstationId）", false)
                    .stringProp("targetPackageNo", "目标隔离 30 位票据包号（兼容 packageNo）", false)
                    .intProp("billId", "INJECT 可选票据主键 ID（未传 targetPackageNo 时自动反查包号作为作用域）", false)
                    .stringProp("messageCodePattern", "报文号匹配模式（如 CIM.004.* / *）", false)
                    .intProp("ttlSeconds", "有效时间秒数（30~1800，默认 300）", false)
                    .intProp("maxHits", "最大命中次数上限（1~100，默认 20）", false)
                    .objectProp("config", "INJECT 故障专属配置对象（也可直接放 payload 中，自动归集）", false)
                    .intProp("ruleId", "CLEAR 指定规则主键 ID", false)
                    .boolProp("emergencyStopAll", "CLEAR 时为 true 才允许全局一键熔断全部活跃混沌规则", false)
                    .objectProp("payload", "可选透传额外参数（如 minDelayMs / maxDelayMs / repeatCount / failTimes / httpStatus / ruleStatus 等）", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "LIST")
            ),
            (args, ch, ip) -> {
                String action = requireStrUpper(args, "action", "混沌动作");
                Map<String, Object> merged = mergePayload(args);
                String targetCh = firstNonBlankStr(merged, "targetChannelCode", "channelCode");
                Long targetWs = firstLong(merged, "targetWorkstationId", "workstationId");
                String targetPkg = firstNonBlankStr(merged, "targetPackageNo", "packageNo");
                if ("LIST".equals(action) || "QUERY".equals(action)) {
                    putIfNonBlank(merged, "targetChannelCode", targetCh);
                    putIfNonBlank(merged, "targetPackageNo", targetPkg);
                    return registry.invokeInternal("cpes_chaos_list_rules", merged, ch, ip);
                }
                if ("INJECT".equals(action) || "CREATE".equals(action)) {
                    putIfNonBlank(merged, "targetChannelCode", targetCh);
                    if (targetWs != null) {
                        merged.put("targetWorkstationId", targetWs);
                    }
                    putIfNonBlank(merged, "targetPackageNo", targetPkg);
                    String rawFault = firstNonBlankStr(merged, "faultType").toUpperCase(Locale.ROOT);
                    if ("TIMEOUT".equals(rawFault)) {
                        merged.put("faultType", "GHOST_TIMEOUT");
                    }
                    packFlatChaosConfig(merged);
                    return registry.invokeInternal("cpes_chaos_inject_rule", merged, ch, ip);
                }
                if ("CLEAR".equals(action) || "STOP".equals(action) || "DELETE".equals(action)) {
                    Long ruleId = firstLong(merged, "ruleId", "id");
                    if (targetPkg.isEmpty() && merged.get("billId") != null && businessMapper != null) {
                        Long billId = firstLong(merged, "billId");
                        if (billId != null) {
                            BillRecord bill = businessMapper.findBillById(billId);
                            if (bill != null && bill.getPackageNo() != null && !bill.getPackageNo().trim().isEmpty()) {
                                targetPkg = bill.getPackageNo().trim();
                            }
                        }
                    }
                    boolean emergencyAll = isTruthy(merged.get("emergencyStopAll"));
                    if (!emergencyAll && ruleId == null && targetCh.isEmpty() && targetWs == null && targetPkg.isEmpty()) {
                        throw new AiAccessException(
                            HttpStatus.BAD_REQUEST,
                            "AI_CHAOS_CLEAR_SCOPE_REQUIRED",
                            "安全防误清拦截：CLEAR 必须指定 ruleId / targetChannelCode / targetWorkstationId / targetPackageNo / billId 之一；若确认要全局清空所有渠道混沌规则，请显式传入 emergencyStopAll=true"
                        );
                    }
                    if (ruleId != null) {
                        merged.put("ruleId", ruleId);
                    }
                    putIfNonBlank(merged, "channelCode", targetCh);
                    if (targetWs != null) {
                        merged.put("workstationId", targetWs);
                    }
                    putIfNonBlank(merged, "packageNo", targetPkg);
                    return registry.invokeInternal("cpes_chaos_clear_rules", merged, ch, ip);
                }
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "AI_ARG_INVALID",
                    "不支持的 action：" + action + "，合法值为 LIST / INJECT / CLEAR"
                );
            }
        );
    }

    /**
     * 为在 {@code smart} 视图暴露的 5 个高频旗舰原子工具注册精简/对齐版元数据定义：
     * <ul>
     *   <li>瘦身 {@code cpes_create_scenario_bill}（34→12 顶层参数 + 结构化 {@code steps}/{@code parties}/{@code options}）
     *       与 {@code cpes_load_test_create_run}（23→11 顶层参数 + 结构化 {@code options}），仍 100% 兼容原有扁平字段；</li>
     *   <li>对齐 {@code cpes_trade_and_rediscount_action}、{@code cpes_send_raw_inbound} 与 {@code cpes_run_playbook}
     *       的描述与结构化步骤 Schema，消除 {@code smart} 视图中对未暴露旧原子工具名的引用。</li>
     * </ul>
     */
    private void registerSmartDefinitionOverrides(AiToolRegistry registry) {
        Map<String, Object> scenarioStepSchema = AiToolSchemaBuilder.object()
            .enumProp(
                "stepType",
                "步骤类型（必填）",
                AiToolSchemaBuilder.enums(
                    "ENDORSE", "SPLIT", "BACK_ENDORSE", "PLEDGE", "PLEDGE_RELEASE",
                    "DISCOUNT_BUYOUT", "DISCOUNT_REPO", "TIME_WARP", "DISHONOR", "FREEZE"
                ),
                true
            )
            .intProp("hops", "ENDORSE 背书手数（1~5）", false)
            .intProp("splitCount", "SPLIT 拆包笔数（1~20）", false)
            .numberArrayProp("splitAmounts", "SPLIT 显式拆包金额数组", false)
            .enumProp("splitBusinessType", "SPLIT 拆包业务类型", AiToolSchemaBuilder.enums("MIXED", "ENDORSEMENT", "PLEDGE", "DISCOUNT"), false)
            .enumProp("splitMode", "SPLIT 拆包拓扑", AiToolSchemaBuilder.enums("REMAINDER_CHAIN", "CASCADE_CHILD"), false)
            .enumProp("backEndorseType", "BACK_ENDORSE 回头票类型", AiToolSchemaBuilder.enums("DRAWER_RETURN", "PRIOR_ENDORSER_RETURN", "ACCEPTOR_RETURN", "MULTI_LOOP"), false)
            .intProp("dueOffsetDays", "TIME_WARP 到期日相对偏移天数（1=明日/0=今日/-1=昨日逾期）", false)
            .boolProp("openRepoWindow", "TIME_WARP/DISCOUNT_REPO 是否开启回购开放日", false)
            .boolProp("tradeReady", "DISCOUNT_BUYOUT 是否直达机构持票可交易态", false)
            .allowAdditionalProperties()
            .build();

        Map<String, Object> scenarioPartiesSchema = AiToolSchemaBuilder.object()
            .stringProp("drawerKeyword", "出票人名称/账号模糊关键字", false)
            .stringProp("drawerChannelCode", "出票人 6 位渠道号", false)
            .stringProp("drawerParticipantCode", "出票人企业票据账号", false)
            .stringProp("acceptorKeyword", "承兑人名称/代码模糊关键字", false)
            .stringProp("acceptorChannelCode", "承兑人 6 位渠道号", false)
            .stringProp("acceptorParticipantCode", "承兑人 9 位机构代码或企业票据账号", false)
            .stringProp("payeeKeyword", "收票人名称/账号模糊关键字", false)
            .stringProp("payeeChannelCode", "收票人 6 位渠道号", false)
            .stringProp("payeeParticipantCode", "收票人企业票据账号", false)
            .allowAdditionalProperties()
            .build();

        Map<String, Object> scenarioOptionsSchema = AiToolSchemaBuilder.object()
            .stringProp("runName", "自定义演练名称", false)
            .enumProp("splitFlag", "是否可拆分：1(默认)/0", AiToolSchemaBuilder.enums("1", "0"), false)
            .intProp("tenorDays", "初始到期天数（1~180，默认 90）", false)
            .enumProp("externalSyncMode", "终态同步模式", AiToolSchemaBuilder.enums("STOP_BEFORE_LAST_SIGN", "SYNC_FINAL_CIM025", "SILENT_PROXY"), false)
            .stringProp("targetParticipantCode", "外部交付目标企业票据账号", false)
            .intProp("endorseHops", "经典模板背书手数（1~5）", false)
            .numberArrayProp("splitAmounts", "拆包金额列表", false)
            .intProp("splitCount", "CUSTOM_MULTI_SPLIT 拆包次数（1~20）", false)
            .enumProp("splitBusinessType", "拆包业务类型", AiToolSchemaBuilder.enums("MIXED", "ENDORSEMENT", "PLEDGE", "DISCOUNT"), false)
            .enumProp("splitMode", "拆包拓扑", AiToolSchemaBuilder.enums("REMAINDER_CHAIN", "CASCADE_CHILD"), false)
            .stringArrayProp("splitOperations", "逐轮拆包业务序列", false)
            .enumProp("backEndorseType", "回头票类型", AiToolSchemaBuilder.enums("DRAWER_RETURN", "PRIOR_ENDORSER_RETURN", "ACCEPTOR_RETURN", "MULTI_LOOP"), false)
            .numberProp("discountRate", "贴现年利率小数", false)
            .enumProp("settlementMode", "清算方式：ST02(FOP)/ST01(DVP)", AiToolSchemaBuilder.enums("ST02", "ST01"), false)
            .intProp("claimWorkstationId", "显式认领工作站 ID", false)
            .allowAdditionalProperties()
            .build();

        registry.registerSmartDefinitionOverride(
            new AiToolDefinition(
                "cpes_create_scenario_bill",
                "许愿式 / 自由组合 / 模板一键造票（支持自然语言 wishText、批量与代签加速）",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "通过真实 CPES 协议引擎合成合规测试票据。推荐直接传自然语言 wishText（如「出2张50万银票，背书2手，回头票，拆包3笔，明日到期」），或传 presetCode + 结构化 steps/parties/options；传 dryRun=true 仅预演不落库。查询可用模板/企业请先用只读工具 cpes_smart_query_ops(scope=\"SCENARIO_PRESETS\")。",
                "强制走真实 XSD 与业务状态机，单次批量上限 20 张；兼容全部历史扁平字段",
                "make-bill -Wish \"出2张50万银票 背书2手 出票人回头 拆包3笔 明日到期\"",
                AiToolSchemaBuilder.object()
                    .allowAdditionalProperties()
                    .stringProp("wishText", "自然语言许愿造票描述（首选，可省略 presetCode）", false)
                    .enumProp(
                        "presetCode",
                        "场景模板代码（传 wishText 或 steps 时可省略，默认 COMPOSABLE_RECIPE）",
                        AiToolSchemaBuilder.enums(
                            "COMPOSABLE_RECIPE", "READY_SPLITTABLE_BILL", "SPLIT_MULTI_ENDORSE",
                            "PLEDGED_ACTIVE", "DISCOUNT_BUYOUT_DONE", "DISCOUNT_REPO_NEAR_DUE",
                            "DUE_TOMORROW_PROMPT", "DISHONORED_FOR_RECOURSE", "TRADE_READY_PACKAGE",
                            "BACK_ENDORSEMENT_LOOP", "CUSTOM_MULTI_SPLIT"
                        ),
                        false
                    )
                    .intProp("quantity", "批量造票张数（1~20，默认 1）", false)
                    .enumProp("billType", "票据种类：AC01(银票/财票，默认) / AC02(商票)", AiToolSchemaBuilder.enums("AC01", "AC02"), false)
                    .numberProp("amount", "单张票面金额（元），默认 100000.00", false)
                    .stringProp("targetChannelCode", "目标外部 6 位渠道号（纯内场留空）", false)
                    .enumProp("externalPolicy", "外部协同策略：INTERNAL_BUILD_HANDOFF / PROXY_AUTO_SIGN / WAIT_REAL_EXTERNAL / INTERNAL_ONLY", AiToolSchemaBuilder.enums("INTERNAL_BUILD_HANDOFF", "PROXY_AUTO_SIGN", "WAIT_REAL_EXTERNAL", "INTERNAL_ONLY"), false)
                    .boolProp("claimToCurrentWorkstation", "为 true 时自动按当前 IP 绑定本机工作站认领所造票据包", false)
                    .boolProp("dryRun", "为 true 时仅解析预演配方不落库（默认 false）", false)
                    .objectArrayProp("steps", "自由组合有序流转步骤数组", scenarioStepSchema, false)
                    .objectProp("parties", "可选三方主体覆盖对象（出票人/承兑人/收票人关键字或账号，亦兼容顶层扁平字段）", scenarioPartiesSchema, false)
                    .objectProp("options", "可选高阶参数对象（拆包/回头/贴现利率/清算方式/同步模式等，亦兼容顶层扁平字段）", scenarioOptionsSchema, false)
                    .build(),
                AiToolSchemaBuilder.example(
                    "wishText", "出2张50万银票，背书2手，出票人回头，拆包3笔，明日到期",
                    "externalPolicy", "INTERNAL_ONLY"
                )
            )
        );

        Map<String, Object> loadTestOptionsSchema = AiToolSchemaBuilder.object()
            .stringProp("runName", "自定义批次名称", false)
            .intProp("concurrency", "并发发射线程数（1~32，默认 16）", false)
            .intProp("prepareConcurrency", "模式 A 准备并行度（1~8）", false)
            .stringProp("targetParticipantCode", "模式 A 目标外部企业票据账号", false)
            .intProp("workstationId", "destinationMode=WORKSTATION 时的工作站 ID", false)
            .stringProp("customEndpointUrl", "destinationMode=CUSTOM_URL 时的回调 URL", false)
            .enumProp("billType", "模式 A 票据种类：AC01/AC02", AiToolSchemaBuilder.enums("AC01", "AC02"), false)
            .numberProp("minAmount", "模式 A 最小票面金额", false)
            .numberProp("maxAmount", "模式 A 最大票面金额", false)
            .intProp("minTenorDays", "模式 A 最小到期天数", false)
            .intProp("maxTenorDays", "模式 A 最大到期天数", false)
            .enumProp("settlementMode", "模式 A 清算方式：ST02/ST01", AiToolSchemaBuilder.enums("ST02", "ST01"), false)
            .boolProp("persistMessages", "模式 B 是否写入 sim_message 台账（默认 false）", false)
            .intProp("payloadKb", "模式 B CCM.008 附件 KB（0~200）", false)
            .allowAdditionalProperties()
            .build();

        registry.registerSmartDefinitionOverride(
            new AiToolDefinition(
                "cpes_load_test_create_run",
                "创建批量压测造票或纯下行报文洪峰发射任务（支持自然语言 wishText 与一键等战报）",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "异步创建批量压测造票（REAL_BUSINESS_BATCH）或纯下行洪峰（DOWNLINK_BURST）任务：推荐直接传 wishText + waitSeconds(1~30) 一步拿到蓄水就绪或完整 TPS/P95/P99 战报；也支持结构化字段精确覆盖。查看模板与靶机状态请用 cpes_smart_load_test_query(view=\"CATALOG\")。",
                "受控写操作：单批次上限 5000 条、TPS 上限 500、并发上限 32；兼容全部历史扁平字段",
                "call cpes_load_test_create_run '{\"wishText\":\"向内置靶机发 20 条 CIM.018 洪峰，先蓄水\",\"waitSeconds\":5}'",
                AiToolSchemaBuilder.object()
                    .allowAdditionalProperties()
                    .stringProp("wishText", "自然语言压测愿望（推荐，如「往我本机压 200 笔待签收背书，50 TPS，先蓄水」）", false)
                    .intProp("waitSeconds", "服务端闭环等待秒数（0~30，默认 0 立即返回）", false)
                    .enumProp("mode", "压测模式：REAL_BUSINESS_BATCH / DOWNLINK_BURST", AiToolSchemaBuilder.enums("REAL_BUSINESS_BATCH", "DOWNLINK_BURST"), false)
                    .enumProp(
                        "templateCode",
                        "压测模板代码（省略由 wishText 推断）",
                        AiToolSchemaBuilder.enums(
                            "ISSUE_DELIVERY_PENDING", "ENDORSE_PENDING_SIGN", "PROMPT_PAYMENT_PENDING",
                            "PLEDGE_PENDING_SIGN", "DISCOUNT_PENDING_SIGN", "READY_HELD_SYNC",
                            "BURST_CIM025", "BURST_CIM018", "BURST_CIM019", "BURST_CIM001", "BURST_CCM008", "BURST_MIXED"
                        ),
                        false
                    )
                    .enumProp("fireMode", "发射模式：STAGED_BURST（先蓄水后开闸，默认）/ AUTO_FIRE（自动开闸）", AiToolSchemaBuilder.enums("STAGED_BURST", "AUTO_FIRE"), false)
                    .intProp("targetCount", "目标造票张数或洪峰报文数（1~5000，默认 100）", false)
                    .intProp("targetTps", "目标速率 TPS（0~500，0=不限速，默认 100）", false)
                    .stringProp("targetChannelCode", "目标外部 6 位渠道号", false)
                    .enumProp("destinationMode", "回调目标：CHANNEL_POLICY / WORKSTATION / LOCAL_SINK / CUSTOM_URL", AiToolSchemaBuilder.enums("CHANNEL_POLICY", "WORKSTATION", "LOCAL_SINK", "CUSTOM_URL"), false)
                    .objectProp("options", "可选高阶参数（并发/金额区间/到期区间/工作站ID/自定义URL/入库开关等，亦兼容顶层扁平字段）", loadTestOptionsSchema, false)
                    .build(),
                AiToolSchemaBuilder.example(
                    "wishText", "向内置靶机发 20 条 CIM.018 洪峰，先蓄水",
                    "waitSeconds", 5
                )
            )
        );

        AiToolDefinition origTrade = registry.findAtomicDefinition("cpes_trade_and_rediscount_action");
        if (origTrade != null) {
            registry.registerSmartDefinitionOverride(
                new AiToolDefinition(
                    origTrade.getName(),
                    origTrade.getTitle(),
                    origTrade.getCategory(),
                    origTrade.getCategoryLabel(),
                    origTrade.getAccessMode(),
                    "通过标准 CES 协议链路执行票据交易与再贴现操作（共 18 项动作）。【推荐调用方式】先调 cpes_smart_query_ledger(ledgerType=\"TRADE_ELIGIBLE\", action=...) 获取该动作精确 payloadFields 与 readyToCallArguments，金额/利息核算先用 cpes_smart_protocol_tools(mode=\"FORMULA\", formulaType=...)；本工具自动从 payload 补救 targetId、补全对手机构与人行受理机构；报错直接读取 recoveryHint 重试。",
                    origTrade.getSafetyConstraint(),
                    origTrade.getCliHint(),
                    origTrade.getInputSchema(),
                    origTrade.getExampleArguments()
                )
            );
        }

        AiToolDefinition origRawInbound = registry.findAtomicDefinition("cpes_send_raw_inbound");
        if (origRawInbound != null) {
            registry.registerSmartDefinitionOverride(
                new AiToolDefinition(
                    origRawInbound.getName(),
                    origRawInbound.getTitle(),
                    origRawInbound.getCategory(),
                    origRawInbound.getCategoryLabel(),
                    origRawInbound.getAccessMode(),
                    "将完整 191B+XML 或纯 XML（配 autoWrapHeader=true / autoGenerateMsgId=true / autoSign=PTCPT_NAKED|PKCS7）送入真实入站引擎 POST /exchange/inbound，支持全部 59 类报文与负向异常联调。发送前可先调 cpes_smart_protocol_tools(mode=\"SAMPLE\"|\"VALIDATE\") 获取或预检合规 XML。",
                    origRawInbound.getSafetyConstraint(),
                    origRawInbound.getCliHint(),
                    origRawInbound.getInputSchema(),
                    origRawInbound.getExampleArguments()
                )
            );
        }

        Map<String, Object> playbookAssertSchema = AiToolSchemaBuilder.object()
            .boolProp("expectOk", "预期该步 ok 结果（true/false，默认 true）", false)
            .stringProp("expectErrorCode", "负向断言时的预期 errorCode", false)
            .stringProp("expectContains", "返回 JSON 中必须包含的关键字", false)
            .objectProp("expectFieldEquals", "点路径精确相等断言，如 {\"data.bill.billStatus\":\"已收票\"}", false)
            .build();
        Map<String, Object> playbookStepSchema = AiToolSchemaBuilder.object()
            .stringProp("label", "步骤可读标签", false)
            .stringProp("tool", "目标工具名（支持全部 smart 30 工具及底层 76 原子工具，禁止递归调 cpes_run_playbook）", true)
            .objectProp("arguments", "工具入参对象（支持 {{lastPackageNo}}/{{lastBillId}}/{{lastChaosRuleId}} 等变量插值）", false)
            .objectProp("saveAs", "自定义路径提取变量映射，如 {\"myBillId\":\"data.summary.bill.id\"}", false)
            .objectProp("assert", "步骤级正向/负向断言规则", playbookAssertSchema, false)
            .build();

        registry.registerSmartDefinitionOverride(
            new AiToolDefinition(
                "cpes_run_playbook",
                "执行多步 JSON 演练剧本（支持变量传递、断言与 finally 清理）",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "一次执行最多 20 步编排剧本 + 最多 5 步 finallySteps 兜底清理（例如在 finallySteps 挂载 cpes_smart_chaos(action=\"CLEAR\", targetChannelCode=...) 确保零残留）。支持 4 套预置剧本（presetName）或自定义 steps，支持 {{lastPackageNo}}/{{lastBillId}}/{{lastQuoteId}}/{{lastChaosRuleId}} 变量替换、saveAs、正向/负向 assert 与 dryRun=true 预演。",
                "受控编排：每一步独立过工具安全护栏与审计，禁止递归调用自身",
                "run-playbook -File playbook.json",
                AiToolSchemaBuilder.object()
                    .stringProp("name", "剧本名称（可选）", false)
                    .enumProp("presetName", "可选预置剧本名（传此项可省略 steps）", AiToolSchemaBuilder.enums("SPLIT_ENDORSE_TIMEWARP", "CHAOS_DUPLICATE_CLEANUP", "TRADE_DIALOGUE_DEAL", "CHANNEL_ONBOARDING_CHECK"), false)
                    .boolProp("stopOnError", "某步断言失败时是否立即中止主流程，默认 true（finallySteps 仍会执行）", false)
                    .boolProp("dryRun", "为 true 时仅校验剧本工具合法性并输出执行计划，不真正执行", false)
                    .objectProp("initialVariables", "可选初始上下文变量键值映射", false)
                    .objectArrayProp("steps", "主流程步骤数组（最多 20 步）", playbookStepSchema, false)
                    .objectArrayProp("finallySteps", "可选兜底清理步骤数组（最多 5 步，无论主流程成败均强制执行）", playbookStepSchema, false)
                    .build(),
                AiToolSchemaBuilder.example("presetName", "SPLIT_ENDORSE_TIMEWARP")
            )
        );
    }

    private Long findQueuedClearingIdByPackageNo(String packageNo) {
        if (packageNo == null || packageNo.trim().isEmpty()) {
            return null;
        }
        List<ClearingRequestRecord> rows = paymentMapper.findClearingRequestsFiltered(packageNo.trim(), "QUEUED", 1);
        if (rows == null || rows.isEmpty() || rows.get(0) == null) {
            return null;
        }
        return rows.get(0).getId();
    }

    @SuppressWarnings("unchecked")
    private static void packFlatChaosConfig(Map<String, Object> merged) {
        Map<String, Object> cfg = new LinkedHashMap<String, Object>();
        if (merged.get("config") instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) merged.get("config")).entrySet()) {
                if (e.getKey() != null) {
                    cfg.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
        }
        if (merged.get("duplicateCount") != null && !cfg.containsKey("repeatCount")) {
            cfg.put("repeatCount", merged.get("duplicateCount"));
        }
        for (String key : CHAOS_CONFIG_FLAT_KEYS) {
            if (merged.get(key) != null && !cfg.containsKey(key)) {
                cfg.put(key, merged.get(key));
            }
        }
        if (!cfg.isEmpty()) {
            merged.put("config", cfg);
        }
    }

    private static String extractPreferredChannel(Map<String, Object> personalCtx) {
        if (personalCtx == null) {
            return "";
        }
        Object v = personalCtx.get("preferredChannelCode");
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String normalizePublicControlScope(String raw) {
        String key = normalizeToken(raw);
        if (key.isEmpty() || "summary".equals(key)) {
            return "summary";
        }
        if ("certificates".equals(key) || "cert".equals(key) || "certs".equals(key)) {
            return "certificates";
        }
        if ("commondata".equals(key) || "appendix2".equals(key) || "ccm002".equals(key)) {
            return "commonData";
        }
        if ("queries".equals(key) || "downlinkqueries".equals(key) || "ccm009".equals(key)) {
            return "downlinkQueries";
        }
        return "all";
    }

    private static String normalizeOpsQueryScope(String raw) {
        String key = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (key.isEmpty()) {
            return "";
        }
        if ("CHAOS".equals(key) || "CHAOS_LIST".equals(key) || "RULES".equals(key)) {
            return "CHAOS_RULES";
        }
        if ("PRESETS".equals(key) || "TEMPLATES".equals(key)) {
            return "SCENARIO_PRESETS";
        }
        if ("RUNS".equals(key) || "SCENARIOS".equals(key)) {
            return "SCENARIO_RUNS";
        }
        if ("TIME_WARP".equals(key) || "TIMEWARP".equals(key) || "WARP_CANDIDATES".equals(key)) {
            return "TIME_WARP_CANDIDATES";
        }
        if ("WORKSTATION".equals(key) || "WS".equals(key) || "ROUTING".equals(key)) {
            return "WORKSTATIONS";
        }
        if ("DRY_RUN".equals(key) || "ROUTE_DRY_RUN".equals(key) || "CLAIM_DRY_RUN".equals(key)) {
            return "ROUTING_DRY_RUN";
        }
        if ("SUBJECTS".equals(key) || "NOTIFICATION_TARGETS".equals(key) || "MEM_TARGETS".equals(key)) {
            return "SUBJECT_TARGETS";
        }
        return key;
    }

    private String resolveBranchOrChannel(String chOrBranch) {
        if (chOrBranch == null || chOrBranch.trim().isEmpty()) {
            return "";
        }
        String trimmed = chOrBranch.trim();
        if (trimmed.matches("^[0-9]{9}$")) {
            return trimmed;
        }
        if (trimmed.matches("^[0-9]{6}$") && extendedErgonomicsService != null) {
            String resolved = extendedErgonomicsService.resolveActiveBranchForChannel(trimmed);
            if (resolved != null && !resolved.trim().isEmpty()) {
                return resolved.trim();
            }
        }
        return "";
    }

    private static String normalizeSubjectScope(String raw) {
        String key = normalizeToken(raw);
        if ("all".equals(key) || "summary".equals(key)) {
            return "summary";
        }
        if ("ticketaccounts".equals(key) || "ticketaccount".equals(key)) {
            return "ticketAccounts";
        }
        if ("settlementaccounts".equals(key) || "settlementaccount".equals(key)) {
            return "settlementAccounts";
        }
        if ("activemanagementaccounts".equals(key)) {
            return "activeManagementAccounts";
        }
        if ("creditqueries".equals(key)) {
            return "creditQueries";
        }
        return raw.trim();
    }

    private static String normalizeLedgerType(String raw) {
        String key = raw.replace('-', '_').replace(' ', '_');
        if ("TRADE".equals(key)) {
            return "TRADES";
        }
        if ("ELIGIBLE".equals(key) || "ELIGIBLE_BILLS".equals(key)) {
            return "TRADE_ELIGIBLE";
        }
        if ("QUOTA".equals(key) || "CREDIT".equals(key)) {
            return "REDISCOUNT_QUOTA";
        }
        if ("DISCOUNT".equals(key)) {
            return "DISCOUNTS";
        }
        if ("PAYMENT".equals(key) || "CLEARING".equals(key)) {
            return "PAYMENTS";
        }
        if ("TRADEINFO".equals(key)) {
            return "TRADE_INFO";
        }
        if ("CANCEL".equals(key) || "CANCELLATION".equals(key)) {
            return "CANCELLATIONS";
        }
        if ("RECOURSE".equals(key)) {
            return "RECOURSES";
        }
        return key;
    }

    private static String normalizeTradeSubLedger(String raw) {
        String key = normalizeToken(raw);
        if ("click".equals(key) || "clickquotes".equals(key)) {
            return "clickQuotes";
        }
        if ("anonymous".equals(key) || "anonymousquotes".equals(key) || "anon".equals(key)) {
            return "anonymousQuotes";
        }
        if ("quote".equals(key)) {
            return "quotes";
        }
        if ("deal".equals(key)) {
            return "deals";
        }
        if ("inquiry".equals(key)) {
            return "inquiries";
        }
        return raw.trim();
    }

    private static boolean isCryptoSubMode(String mode) {
        return "DECODE_HEADER".equals(mode)
            || "ENCODE_HEADER".equals(mode)
            || "GENERATE_IDS".equals(mode)
            || "VERIFY_SIGNATURE".equals(mode)
            || "SIGN_PREVIEW".equals(mode);
    }

    private static boolean isFormulaSubType(String mode) {
        return "DISCOUNT".equals(mode)
            || "TRANSFER_DISCOUNT".equals(mode)
            || "BUYOUT_TRANSFER".equals(mode)
            || "BT01".equals(mode)
            || "RBT01".equals(mode)
            || "PLEDGED_REPO".equals(mode)
            || "BT02".equals(mode)
            || "RBT02".equals(mode)
            || "OUTRIGHT_REPO".equals(mode)
            || "BUYOUT_REPO".equals(mode)
            || "BT03".equals(mode)
            || "SUBRANGE".equals(mode)
            || "SUBRANGE_SPLIT".equals(mode);
    }

    private static String normalizeFormulaType(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if ("BUYOUT_TRANSFER".equals(s) || "TRANSFER".equals(s)) {
            return "TRANSFER_DISCOUNT";
        }
        if ("BUYOUT_REPO".equals(s)) {
            return "OUTRIGHT_REPO";
        }
        if ("SUBRANGE_SPLIT".equals(s) || "SPLIT".equals(s)) {
            return "SUBRANGE";
        }
        if ("REDISCOUNT".equals(s)) {
            return "RBT01";
        }
        return s;
    }

    private static String normalizeCcmCollabType(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace(".", "");
        if (s.startsWith("CCM008") || "FREE_FORMAT".equals(s) || "FREEFORMAT".equals(s)) {
            return "CCM008";
        }
        if (s.startsWith("CCM009") || "QUERY".equals(s)) {
            return "CCM009";
        }
        if (s.startsWith("CCM010") || "REPLY".equals(s)) {
            return "CCM010";
        }
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private static String inferRoutingScope(String action) {
        if ("CREATE_PATTERN_RULE".equals(action) || "UPDATE_PATTERN_RULE".equals(action)
            || "CREATE_RULE".equals(action) || "UPDATE_RULE".equals(action)
            || "TOGGLE_RULE".equals(action) || "DELETE_RULE".equals(action)
            || "DELETE_LINEAGE".equals(action) || "CLEAR_LINEAGE".equals(action)
            || "UNCLAIM".equals(action) || "LIST_CLAIMS_BY_PACKAGE".equals(action)) {
            return "RULES";
        }
        if ("DRY_RUN".equals(action) || "CLAIM".equals(action)) {
            return "CLAIM";
        }
        if ("CREATE".equals(action) || "UPDATE".equals(action) || "DELETE".equals(action)) {
            return "WORKSTATION";
        }
        return "";
    }

    private static Map<String, Object> copyMap(Map<String, Object> args) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (args != null) {
            out.putAll(args);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mergePayload(Map<String, Object> args) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (args != null) {
            out.putAll(args);
            Object p = args.get("payload");
            if (p instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) p).entrySet()) {
                    if (e.getKey() != null && !out.containsKey(String.valueOf(e.getKey()))) {
                        out.put(String.valueOf(e.getKey()), e.getValue());
                    }
                }
            }
        }
        return out;
    }

    private static Map<String, Object> mergeFilters(Map<String, Object> args) {
        Map<String, Object> out = mergePayload(args);
        if (args != null && args.get("filters") instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) args.get("filters")).entrySet()) {
                if (e.getKey() != null && !out.containsKey(String.valueOf(e.getKey()))) {
                    out.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
        }
        return out;
    }

    private static List<String> stringListOrDefault(Map<String, Object> args, String key, List<String> defaults) {
        if (args == null || args.get(key) == null) {
            return defaults;
        }
        Object raw = args.get(key);
        List<String> list = new ArrayList<String>();
        if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                if (item != null && !String.valueOf(item).trim().isEmpty()) {
                    list.add(String.valueOf(item).trim());
                }
            }
        } else {
            String s = String.valueOf(raw).trim();
            if (!s.isEmpty()) {
                for (String part : s.split(",")) {
                    if (!part.trim().isEmpty()) {
                        list.add(part.trim());
                    }
                }
            }
        }
        return list.isEmpty() ? defaults : list;
    }

    private static String normalizeToken(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
    }

    private static String firstNonBlankStr(Map<String, Object> args, String... keys) {
        if (args == null || keys == null) {
            return "";
        }
        for (String key : keys) {
            Object val = args.get(key);
            if (val != null && !(val instanceof Map) && !(val instanceof List)) {
                String s = String.valueOf(val).trim();
                if (!s.isEmpty()) {
                    return s;
                }
            }
        }
        return "";
    }

    private static Long firstLong(Map<String, Object> args, String... keys) {
        if (args == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object val = args.get(key);
            if (val == null) {
                continue;
            }
            if (val instanceof Number) {
                return ((Number) val).longValue();
            }
            String s = String.valueOf(val).trim();
            if (!s.isEmpty()) {
                try {
                    return Long.valueOf(Long.parseLong(s));
                } catch (NumberFormatException ignored) {
                    // continue trying next alias
                }
            }
        }
        return null;
    }

    private static void putIfNonBlank(Map<String, Object> map, String key, String value) {
        if (value != null && !value.trim().isEmpty()) {
            map.put(key, value.trim());
        }
    }

    private static boolean isTruthy(Object val) {
        return Boolean.TRUE.equals(val) || (val != null && "true".equalsIgnoreCase(String.valueOf(val).trim()));
    }

    private static String strUpper(Map<String, Object> args, String key, String defaultVal) {
        if (args == null || args.get(key) == null) {
            return defaultVal;
        }
        String s = String.valueOf(args.get(key)).trim();
        return s.isEmpty() ? defaultVal : s.toUpperCase(Locale.ROOT);
    }

    private static String requireStrUpper(Map<String, Object> args, String key, String label) {
        if (args == null || args.get(key) == null || String.valueOf(args.get(key)).trim().isEmpty()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少必填参数 " + key + "（" + label + "）");
        }
        return String.valueOf(args.get(key)).trim().toUpperCase(Locale.ROOT);
    }
}
