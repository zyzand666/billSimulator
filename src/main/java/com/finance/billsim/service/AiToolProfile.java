package com.finance.billsim.service;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * MCP / OpenAPI / Skill 按角色场景裁剪的工具视图配置（Tool Profiles）。
 *
 * <p>解决全量 76 个工具在轻量模型或限制单插件工具数的企业智能体平台（如 Dify / FastGPT）中
 * 上下文膨胀与选工具命中率下降的问题：
 * <ul>
 *   <li>{@code all}：默认全量工具；</li>
 *   <li>{@code readonly}：全量只读安全视图（同时在 MCP {@code tools/call} 阶段硬阻断受控写工具）；</li>
 *   <li>{@code dev}：研发协议与排错视图（规范知识库 + XSD/XML 预检与对比 + 191B/SM2 密码助手 + 公式试算 + 诊断与分流）；</li>
 *   <li>{@code qa}：测试造票与混沌演练视图（造票 + 时空机 + 混沌 + Playbook + 等待断言 + 核心业务发起与台账）；</li>
 *   <li>{@code trade}：票据交易与再贴现视图（转贴现/回购/再贴现全链路 + 公式试算 + 授信水位 + 清算与票据查询）。</li>
 * </ul>
 */
public final class AiToolProfile {
    public static final String PROFILE_ALL = "all";
    public static final String PROFILE_SMART = "smart";
    public static final String PROFILE_SMART_READONLY = "smart-readonly";
    public static final String PROFILE_READONLY = "readonly";
    public static final String PROFILE_DEV = "dev";
    public static final String PROFILE_QA = "qa";
    public static final String PROFILE_TRADE = "trade";

    private static final Set<String> DEV_TOOLS = new HashSet<String>(Arrays.asList(
        "cpes_get_environment_overview",
        "cpes_check_channel_readiness",
        "cpes_query_channel_sessions",
        "cpes_query_system_config_and_runtime",
        "cpes_query_messages",
        "cpes_get_message_detail",
        "cpes_query_message_conversation",
        "cpes_query_protocol_failures",
        "cpes_query_protocol_failure_attempts",
        "cpes_reprocess_protocol_failure",
        "cpes_query_downlinks",
        "cpes_query_downlink_endpoints",
        "cpes_resend_failed_downlink",
        "cpes_diagnose_trace",
        "cpes_protocol_assistant",
        "cpes_protocol_crypto_helper",
        "cpes_diff_xml",
        "cpes_calculate_cpes_formula",
        "cpes_query_rules_and_flows",
        "cpes_kb_search",
        "cpes_kb_read_section",
        "cpes_kb_lookup_appendix_code",
        "cpes_send_raw_inbound",
        "cpes_trigger_sample_downlink",
        "cpes_manage_workstation",
        "cpes_workstation_claim_bill",
        "cpes_manage_smart_routing_rules",
        "cpes_channel_security_onboarding"
    ));

    private static final Set<String> QA_TOOLS = new HashSet<String>(Arrays.asList(
        "cpes_get_environment_overview",
        "cpes_check_channel_readiness",
        "cpes_query_subjects",
        "cpes_query_response_policies",
        "cpes_decide_manual_approval",
        "cpes_query_bills",
        "cpes_inspect_bill",
        "cpes_get_bill_circulation_graph",
        "cpes_get_bill_specimen",
        "cpes_get_recourse_liability_map",
        "cpes_query_recourses",
        "cpes_query_business_initiation_candidates",
        "cpes_initiate_business",
        "cpes_query_messages",
        "cpes_query_protocol_failures",
        "cpes_query_downlinks",
        "cpes_resend_failed_downlink",
        "cpes_diagnose_trace",
        "cpes_wait_and_assert",
        "cpes_list_scenario_presets",
        "cpes_create_scenario_bill",
        "cpes_query_scenario_runs",
        "cpes_resume_scenario_with_proxy",
        "cpes_load_test_catalog",
        "cpes_load_test_query",
        "cpes_load_test_create_run",
        "cpes_load_test_control",
        "cpes_query_time_warp_eligible_bills",
        "cpes_time_warp_bill",
        "cpes_run_playbook",
        "cpes_chaos_list_rules",
        "cpes_chaos_inject_rule",
        "cpes_chaos_clear_rules",
        "cpes_complete_pending_clearing",
        "cpes_query_payments"
    ));

    private static final Set<String> TRADE_TOOLS = new HashSet<String>(Arrays.asList(
        "cpes_get_environment_overview",
        "cpes_check_channel_readiness",
        "cpes_query_subjects",
        "cpes_query_response_policies",
        "cpes_decide_manual_approval",
        "cpes_query_bills",
        "cpes_inspect_bill",
        "cpes_get_bill_circulation_graph",
        "cpes_query_trades",
        "cpes_query_trade_eligible_bills",
        "cpes_trade_and_rediscount_action",
        "cpes_query_rediscount",
        "cpes_query_rediscount_quota_summary",
        "cpes_query_discounts",
        "cpes_query_payments",
        "cpes_complete_pending_clearing",
        "cpes_query_trade_info",
        "cpes_calculate_cpes_formula",
        "cpes_create_scenario_bill",
        "cpes_time_warp_bill",
        "cpes_wait_and_assert",
        "cpes_diagnose_trace"
    ));

    private AiToolProfile() {
    }

    /**
     * 规范化外部传入的 profile 标识，未知值回落为 {@code all}。
     */
    public static String normalize(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return PROFILE_ALL;
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (PROFILE_SMART_READONLY.equals(lower) || "smart_readonly".equals(lower)
            || "smart-ro".equals(lower) || "ro-smart".equals(lower)) {
            return PROFILE_SMART_READONLY;
        }
        if (PROFILE_SMART.equals(lower) || "compact".equals(lower) || "recommended".equals(lower)) {
            return PROFILE_SMART;
        }
        if (PROFILE_READONLY.equals(lower) || "read".equals(lower) || "ro".equals(lower)) {
            return PROFILE_READONLY;
        }
        if (PROFILE_DEV.equals(lower) || "protocol".equals(lower)) {
            return PROFILE_DEV;
        }
        if (PROFILE_QA.equals(lower) || "test".equals(lower)) {
            return PROFILE_QA;
        }
        if (PROFILE_TRADE.equals(lower) || "rediscount".equals(lower)) {
            return PROFILE_TRADE;
        }
        return PROFILE_ALL;
    }

    /**
     * 判断指定视图是否属于强制只读安全视图（{@code readonly} 或 {@code smart-readonly}）。
     */
    public static boolean isReadOnlyProfile(String profile) {
        String p = normalize(profile);
        return PROFILE_READONLY.equals(p) || PROFILE_SMART_READONLY.equals(p);
    }

    /**
     * 判断指定视图是否属于高内聚精简视图族（{@code smart} 或 {@code smart-readonly}）。
     */
    public static boolean isSmartFamily(String profile) {
        String p = normalize(profile);
        return PROFILE_SMART.equals(p) || PROFILE_SMART_READONLY.equals(p);
    }

    /**
     * 判断指定工具定义是否属于给定 profile 视图。
     */
    public static boolean matches(String profile, AiToolDefinition def) {
        if (def == null) {
            return false;
        }
        String p = normalize(profile);
        if (PROFILE_ALL.equals(p)) {
            return true;
        }
        if (PROFILE_SMART.equals(p)) {
            return AiSmartToolCatalog.SMART_TOOL_ORDER.contains(def.getName());
        }
        if (PROFILE_SMART_READONLY.equals(p)) {
            return AiSmartToolCatalog.SMART_READONLY_TOOL_ORDER.contains(def.getName())
                && AiToolDefinition.ACCESS_READ.equals(def.getAccessMode());
        }
        if (PROFILE_READONLY.equals(p)) {
            return AiToolDefinition.ACCESS_READ.equals(def.getAccessMode());
        }
        if (PROFILE_DEV.equals(p)) {
            return DEV_TOOLS.contains(def.getName());
        }
        if (PROFILE_QA.equals(p)) {
            return QA_TOOLS.contains(def.getName());
        }
        if (PROFILE_TRADE.equals(p)) {
            return TRADE_TOOLS.contains(def.getName());
        }
        return true;
    }

    /**
     * 返回全部可用 Profile 元数据说明（供 AI 接入中心与 SKILL.md 展示）。
     */
    public static List<Map<String, Object>> catalog(List<AiToolDefinition> allDefinitions) {
        Map<String, Object> smartMeta = new LinkedHashMap<String, Object>();
        smartMeta.put("id", PROFILE_SMART);
        smartMeta.put("label", "精简高内聚推荐视图");
        smartMeta.put("description", "30 个高内聚聚合工具（15 纯只读 + 15 受控写），严格读写分离、零能力损失、省 60% Schema Token，Cursor 与内网模型首选");
        smartMeta.put("toolCount", AiSmartToolCatalog.SMART_TOOL_ORDER.size());

        Map<String, Object> smartRoMeta = new LinkedHashMap<String, Object>();
        smartRoMeta.put("id", PROFILE_SMART_READONLY);
        smartRoMeta.put("label", "精简纯只读安全视图");
        smartRoMeta.put("description", "15 个纯只读高内聚聚合工具（含混沌/工作站/造票历史只读查询），零弹窗确认、硬拦截所有写工具，排查/查规范首选");
        smartRoMeta.put("toolCount", AiSmartToolCatalog.SMART_READONLY_TOOL_ORDER.size());

        return Arrays.asList(
            smartMeta,
            smartRoMeta,
            profileMeta(PROFILE_ALL, "全量工具视图", "暴露全部只读与受控写原子工具（兼容全部旧脚本与 Playbook）", allDefinitions),
            profileMeta(PROFILE_DEV, "研发协议与排错视图", "聚焦 V1.4 规范知识库、XSD/XML 预检与对比、191B/SM2 密码助手、公式试算、入站发报与因果诊断", allDefinitions),
            profileMeta(PROFILE_QA, "QA 造票与压测混沌视图", "聚焦场景造票、批量压测造票与下行洪峰、单票时空机、混沌注入清理、Playbook 编排、等待断言与业务流转", allDefinitions),
            profileMeta(PROFILE_TRADE, "票据交易与再贴现视图", "聚焦转贴现/回购/再贴现全链路、人行授信水位、公式试算与 DVP 清算推进", allDefinitions),
            profileMeta(PROFILE_READONLY, "全量只读安全视图", "暴露全部只读原子工具，并在调用阶段硬拦截所有受控写工具", allDefinitions)
        );
    }

    public static String labelOf(String profile) {
        String p = normalize(profile);
        if (PROFILE_SMART.equals(p)) {
            return "精简高内聚推荐视图 (smart)";
        }
        if (PROFILE_SMART_READONLY.equals(p)) {
            return "精简纯只读安全视图 (smart-readonly)";
        }
        if (PROFILE_DEV.equals(p)) {
            return "研发协议与排错视图 (dev)";
        }
        if (PROFILE_QA.equals(p)) {
            return "QA 造票与混沌演练视图 (qa)";
        }
        if (PROFILE_TRADE.equals(p)) {
            return "票据交易与再贴现视图 (trade)";
        }
        if (PROFILE_READONLY.equals(p)) {
            return "全量只读安全视图 (readonly)";
        }
        return "全量工具视图 (all)";
    }

    private static Map<String, Object> profileMeta(
        String id,
        String label,
        String description,
        List<AiToolDefinition> allDefinitions
    ) {
        int count = 0;
        if (allDefinitions != null) {
            for (AiToolDefinition def : allDefinitions) {
                if (matches(id, def)) {
                    count++;
                }
            }
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", id);
        m.put("label", label);
        m.put("description", description);
        m.put("toolCount", count);
        return m;
    }

    public static Set<String> supportedProfiles() {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            PROFILE_SMART, PROFILE_SMART_READONLY, PROFILE_ALL, PROFILE_DEV, PROFILE_QA, PROFILE_TRADE, PROFILE_READONLY
        )));
    }
}
