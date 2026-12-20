package com.finance.billsim.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 统一 AI 演练剧本（JSON Playbook）编排执行引擎。
 *
 * <p>同时服务于 {@code POST /api/ai/playbooks/run} 与 MCP 原子工具 {@code cpes_run_playbook}。
 * 支持：
 * <ul>
 *   <li>最多 20 步主流程 + 5 步 {@code finallySteps} 清理兜底（无论主流程成败均强制执行，如清理混沌规则）；</li>
 *   <li>递归嵌套 {@code Map/List/String} 的 {@code {{var}}} 变量替换；</li>
 *   <li>自动提取 13 类核心上下文变量 + 步骤级 {@code saveAs} 自定义路径变量提取（如 {@code data.bill.id}）；</li>
 *   <li>步骤级 {@code assert} 断言（支持正向/负向 {@code expectOk}、{@code expectErrorCode}、{@code expectContains}、{@code expectFieldEquals}）；</li>
 *   <li>内置常用预置剧本模板（{@code presetName}）与 {@code dryRun=true} 预演校验。</li>
 * </ul>
 */
@Service
public class AiPlaybookService {
    public static final int MAX_PLAYBOOK_STEPS = 20;
    public static final int MAX_FINALLY_STEPS = 5;
    private static final Pattern EXACT_PLACEHOLDER = Pattern.compile("^\\{\\{([A-Za-z0-9_.-]+)\\}\\}$");
    private static final Pattern ANY_PLACEHOLDER = Pattern.compile("\\{\\{([A-Za-z0-9_.-]+)\\}\\}");

    private final ObjectMapper objectMapper;

    public AiPlaybookService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 执行一份 JSON 演练剧本（支持预置剧本名或自定义 {@code steps} 数组）。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> executePlaybook(
        Map<String, Object> body,
        AiToolRegistry registry,
        String channelType,
        String clientIp
    ) {
        if (body == null) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "PLAYBOOK_STEPS_REQUIRED", "演练剧本请求体不能为空");
        }
        Map<String, Object> effectiveBody = body;
        String presetName = body.get("presetName") == null ? "" : String.valueOf(body.get("presetName")).trim();
        if (!presetName.isEmpty() && !(body.get("steps") instanceof List)) {
            effectiveBody = resolvePresetPlaybook(presetName);
        }

        if (!(effectiveBody.get("steps") instanceof List)) {
            throw new AiAccessException(
                HttpStatus.BAD_REQUEST,
                "PLAYBOOK_STEPS_REQUIRED",
                "JSON 剧本必须包含 steps 数组或合法 presetName（SPLIT_ENDORSE_TIMEWARP / CHAOS_DUPLICATE_CLEANUP / TRADE_DIALOGUE_DEAL / CHANNEL_ONBOARDING_CHECK）"
            );
        }
        List<?> rawSteps = (List<?>) effectiveBody.get("steps");
        if (rawSteps.isEmpty() || rawSteps.size() > MAX_PLAYBOOK_STEPS) {
            throw new AiAccessException(
                HttpStatus.BAD_REQUEST,
                "PLAYBOOK_STEP_LIMIT",
                "演练剧本主步骤数必须在 1 到 " + MAX_PLAYBOOK_STEPS + " 之间"
            );
        }
        List<?> rawFinally = effectiveBody.get("finallySteps") instanceof List
            ? (List<?>) effectiveBody.get("finallySteps")
            : Collections.emptyList();
        if (rawFinally.size() > MAX_FINALLY_STEPS) {
            throw new AiAccessException(
                HttpStatus.BAD_REQUEST,
                "PLAYBOOK_FINALLY_LIMIT",
                "finallySteps 清理步骤数不能超过 " + MAX_FINALLY_STEPS + " 步"
            );
        }

        boolean dryRun = Boolean.TRUE.equals(body.get("dryRun"))
            || "true".equalsIgnoreCase(String.valueOf(body.get("dryRun")));
        if (dryRun) {
            return previewPlaybook(effectiveBody, rawSteps, rawFinally, registry);
        }

        boolean stopOnError = !Boolean.FALSE.equals(effectiveBody.get("stopOnError"));
        Map<String, Object> vars = new LinkedHashMap<String, Object>();
        if (body.get("initialVariables") instanceof Map) {
            vars.putAll((Map<String, Object>) body.get("initialVariables"));
        }

        List<Map<String, Object>> stepResults = new ArrayList<Map<String, Object>>();
        boolean allSucceeded = true;

        for (int i = 0; i < rawSteps.size(); i++) {
            Map<String, Object> stepOut = executeOneStep(
                rawSteps.get(i), i + 1, vars, registry, channelType, clientIp
            );
            stepResults.add(stepOut);
            if (!Boolean.TRUE.equals(stepOut.get("ok"))) {
                allSucceeded = false;
                if (stopOnError) {
                    break;
                }
            }
        }

        List<Map<String, Object>> finallyResults = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < rawFinally.size(); i++) {
            Map<String, Object> finOut = executeOneStep(
                rawFinally.get(i), i + 1, vars, registry, channelType, clientIp
            );
            finallyResults.add(finOut);
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("name", effectiveBody.get("name") == null ? "未命名 AI 演练剧本" : String.valueOf(effectiveBody.get("name")));
        out.put("ok", allSucceeded);
        out.put("executedSteps", stepResults.size());
        out.put("totalSteps", rawSteps.size());
        out.put("contextVariables", vars);
        out.put("steps", stepResults);
        if (!finallyResults.isEmpty()) {
            out.put("finallySteps", finallyResults);
        }
        return out;
    }

    /**
     * 列出内置预置剧本摘要目录。
     */
    public List<Map<String, Object>> listPresetCatalog() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (String name : Arrays.asList("SPLIT_ENDORSE_TIMEWARP", "CHAOS_DUPLICATE_CLEANUP", "TRADE_DIALOGUE_DEAL", "CHANNEL_ONBOARDING_CHECK")) {
            Map<String, Object> p = resolvePresetPlaybook(name);
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("presetName", name);
            item.put("name", p.get("name"));
            item.put("stepCount", ((List<?>) p.get("steps")).size());
            list.add(item);
        }
        return list;
    }

    /**
     * 构造默认演示剧本（供概览与前端预填）。
     */
    public Map<String, Object> buildDefaultSamplePlaybook() {
        return resolvePresetPlaybook("SPLIT_ENDORSE_TIMEWARP");
    }

    /**
     * 按视图构造默认演示剧本（在 {@code smart} 视图下优先使用高内聚聚合工具名）。
     */
    public Map<String, Object> buildDefaultSamplePlaybook(String profile) {
        if (!AiToolProfile.isSmartFamily(profile)) {
            return buildDefaultSamplePlaybook();
        }
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        steps.add(step("1. 内场秒造拆包两手背书真票", "cpes_create_scenario_bill",
            mapOf("presetCode", "SPLIT_MULTI_ENDORSE", "amount", 100000, "externalPolicy", "INTERNAL_ONLY", "options", mapOf("endorseHops", 2))));
        steps.add(step("2. 单票时空机折叠至明日到期（不动全局营业日）", "cpes_smart_time_warp",
            mapOf("packageNo", "{{lastPackageNo}}", "dueOffsetDays", 1)));
        steps.add(step("3. 单票全景透视核验（精简摘要 + 对话链）", "cpes_smart_inspect_bill",
            mapOf("packageNo", "{{lastPackageNo}}", "views", Arrays.asList("summary"), "compact", true)));
        return mapOf("name", "拆包多手背书 + 单票时空机 T-1 演练剧本 (smart)", "stopOnError", true, "steps", steps);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> executeOneStep(
        Object raw,
        int index,
        Map<String, Object> vars,
        AiToolRegistry registry,
        String channelType,
        String clientIp
    ) {
        if (!(raw instanceof Map)) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "PLAYBOOK_STEP_INVALID", "第 " + index + " 步不是合法对象");
        }
        Map<String, Object> step = (Map<String, Object>) raw;
        String tool = step.get("tool") == null ? "" : String.valueOf(step.get("tool")).trim();
        if ("cpes_run_playbook".equals(tool)) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "PLAYBOOK_RECURSION_FORBIDDEN", "演练剧本禁止嵌套递归调用 cpes_run_playbook");
        }
        Map<String, Object> rawArgs = step.get("arguments") instanceof Map
            ? (Map<String, Object>) step.get("arguments")
            : Collections.<String, Object>emptyMap();
        Map<String, Object> resolvedArgs = (Map<String, Object>) resolveVariablesRecursive(rawArgs, vars);

        AiToolExecutionResult exec = registry.execute(tool, resolvedArgs, channelType, clientIp);
        Map<String, Object> respMap = exec.toResponseMap();
        extractContextVariables(exec.getData(), vars);

        // 自定义 saveAs 提取
        if (step.get("saveAs") instanceof Map) {
            Map<String, Object> saveAs = (Map<String, Object>) step.get("saveAs");
            for (Map.Entry<String, Object> entry : saveAs.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    Object extracted = readPath(respMap, String.valueOf(entry.getValue()));
                    if (extracted != null) {
                        vars.put(entry.getKey(), extracted);
                    }
                }
            }
        }

        // 断言评估
        List<String> assertionFailures = evaluateAssertions(step.get("assert"), exec, respMap);
        boolean stepOk = assertionFailures.isEmpty();

        Map<String, Object> stepOut = new LinkedHashMap<String, Object>();
        stepOut.put("stepIndex", index);
        stepOut.put("label", step.get("label") == null ? tool : String.valueOf(step.get("label")));
        stepOut.put("tool", tool);
        stepOut.put("ok", stepOk);
        stepOut.put("toolOk", exec.isSuccess());
        stepOut.put("auditId", exec.getAuditId());
        stepOut.put("elapsedMs", exec.getElapsedMs());
        stepOut.put("summary", exec.getSummary());
        stepOut.put("errorCode", exec.getErrorCode());
        stepOut.put("errorMessage", exec.getErrorMessage());
        if (!assertionFailures.isEmpty()) {
            stepOut.put("assertionFailures", assertionFailures);
        }
        stepOut.put("data", exec.getData());
        return stepOut;
    }

    @SuppressWarnings("unchecked")
    private List<String> evaluateAssertions(Object rawAssert, AiToolExecutionResult exec, Map<String, Object> respMap) {
        List<String> failures = new ArrayList<String>();
        if (!(rawAssert instanceof Map)) {
            if (!exec.isSuccess()) {
                failures.add("工具执行失败 [" + exec.getErrorCode() + "]: " + exec.getErrorMessage());
            }
            return failures;
        }
        Map<String, Object> rule = (Map<String, Object>) rawAssert;
        boolean expectOk = !Boolean.FALSE.equals(rule.get("expectOk"))
            && !"false".equalsIgnoreCase(String.valueOf(rule.get("expectOk")));
        if (exec.isSuccess() != expectOk) {
            failures.add("预期 ok=" + expectOk + "，实际 ok=" + exec.isSuccess()
                + (exec.getErrorCode() != null ? " (" + exec.getErrorCode() + ")" : ""));
        }
        if (rule.get("expectErrorCode") != null && !String.valueOf(rule.get("expectErrorCode")).trim().isEmpty()) {
            String expCode = String.valueOf(rule.get("expectErrorCode")).trim();
            if (!expCode.equalsIgnoreCase(exec.getErrorCode() == null ? "" : exec.getErrorCode())) {
                failures.add("预期 errorCode=" + expCode + "，实际为 " + exec.getErrorCode());
            }
        }
        if (rule.get("expectContains") != null && !String.valueOf(rule.get("expectContains")).trim().isEmpty()) {
            String needle = String.valueOf(rule.get("expectContains")).trim();
            String haystack;
            try {
                haystack = objectMapper.writeValueAsString(respMap);
            } catch (Exception ex) {
                haystack = String.valueOf(respMap);
            }
            if (!haystack.contains(needle)) {
                failures.add("返回结果中未包含预期关键字：" + needle);
            }
        }
        if (rule.get("expectFieldEquals") instanceof Map) {
            Map<String, Object> checks = (Map<String, Object>) rule.get("expectFieldEquals");
            for (Map.Entry<String, Object> e : checks.entrySet()) {
                Object actual = readPath(respMap, e.getKey());
                String actStr = actual == null ? "null" : String.valueOf(actual);
                String expStr = e.getValue() == null ? "null" : String.valueOf(e.getValue());
                if (!expStr.equals(actStr)) {
                    failures.add("字段 " + e.getKey() + " 预期为 " + expStr + "，实际为 " + actStr);
                }
            }
        }
        return failures;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> previewPlaybook(
        Map<String, Object> effectiveBody,
        List<?> rawSteps,
        List<?> rawFinally,
        AiToolRegistry registry
    ) {
        List<Map<String, Object>> plan = new ArrayList<Map<String, Object>>();
        List<String> errors = new ArrayList<String>();
        validateStepList("MAIN", rawSteps, registry, plan, errors);
        validateStepList("FINALLY", rawFinally, registry, plan, errors);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("dryRun", true);
        out.put("valid", errors.isEmpty());
        out.put("name", effectiveBody.get("name") == null ? "未命名 AI 演练剧本" : String.valueOf(effectiveBody.get("name")));
        out.put("mainStepCount", rawSteps.size());
        out.put("finallyStepCount", rawFinally.size());
        out.put("plan", plan);
        out.put("errors", errors);
        return out;
    }

    @SuppressWarnings("unchecked")
    private void validateStepList(
        String phase,
        List<?> steps,
        AiToolRegistry registry,
        List<Map<String, Object>> plan,
        List<String> errors
    ) {
        for (int i = 0; i < steps.size(); i++) {
            Object raw = steps.get(i);
            if (!(raw instanceof Map)) {
                errors.add(phase + " 第 " + (i + 1) + " 步不是合法对象");
                continue;
            }
            Map<String, Object> step = (Map<String, Object>) raw;
            String tool = step.get("tool") == null ? "" : String.valueOf(step.get("tool")).trim();
            AiToolDefinition def = registry.findDefinition(tool);
            if ("cpes_run_playbook".equals(tool)) {
                errors.add(phase + " 第 " + (i + 1) + " 步禁止递归调用 cpes_run_playbook");
            } else if (def == null) {
                errors.add(phase + " 第 " + (i + 1) + " 步引用了未注册工具：" + tool);
            }
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("phase", phase);
            row.put("stepIndex", i + 1);
            row.put("label", step.get("label") == null ? tool : String.valueOf(step.get("label")));
            row.put("tool", tool);
            row.put("registered", def != null);
            row.put("accessMode", def == null ? "UNKNOWN" : def.getAccessMode());
            plan.add(row);
        }
    }

    /**
     * 递归解析 Map / List / String 中的 {@code {{var}}} 占位符。
     */
    @SuppressWarnings("unchecked")
    Object resolveVariablesRecursive(Object node, Map<String, Object> vars) {
        if (node == null || vars.isEmpty()) {
            return node;
        }
        if (node instanceof String) {
            String text = (String) node;
            Matcher exact = EXACT_PLACEHOLDER.matcher(text.trim());
            if (exact.matches()) {
                String key = exact.group(1);
                if (vars.containsKey(key)) {
                    return vars.get(key);
                }
            }
            Matcher any = ANY_PLACEHOLDER.matcher(text);
            StringBuffer sb = new StringBuffer();
            while (any.find()) {
                String key = any.group(1);
                if (vars.containsKey(key) && vars.get(key) != null) {
                    any.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf(vars.get(key))));
                }
            }
            any.appendTail(sb);
            return sb.toString();
        }
        if (node instanceof Map) {
            Map<String, Object> src = (Map<String, Object>) node;
            Map<String, Object> copy = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, Object> e : src.entrySet()) {
                copy.put(e.getKey(), resolveVariablesRecursive(e.getValue(), vars));
            }
            return copy;
        }
        if (node instanceof List) {
            List<?> src = (List<?>) node;
            List<Object> copy = new ArrayList<Object>(src.size());
            for (Object item : src) {
                copy.add(resolveVariablesRecursive(item, vars));
            }
            return copy;
        }
        return node;
    }

    @SuppressWarnings("unchecked")
    private void extractContextVariables(Object data, Map<String, Object> vars) {
        if (data == null) {
            return;
        }
        Map<String, Object> map;
        try {
            map = objectMapper.convertValue(data, Map.class);
        } catch (IllegalArgumentException ex) {
            return;
        }
        if (map == null) {
            return;
        }
        putIfNonEmpty(vars, "lastPackageNo", map.get("packageNo"));
        putIfNonEmpty(vars, "lastMessageId", map.get("messageId"));
        putIfNonEmpty(vars, "lastMessageInstanceId", map.get("messageInstanceId"));
        putIfNonEmpty(vars, "lastQuoteId", map.get("quoteId"));
        putIfNonEmpty(vars, "lastReqId", map.get("reqId"));
        putIfNonEmpty(vars, "lastApplyId", map.get("applyId"));
        putIfNonEmpty(vars, "lastTaskId", map.get("taskId"));
        putIfNonEmpty(vars, "lastClearingRequestId", map.get("clearingRequestId"));
        putIfNonEmpty(vars, "lastOutboxId", map.get("outboxId"));

        if (map.get("bill") instanceof Map) {
            Map<String, Object> bill = (Map<String, Object>) map.get("bill");
            putIfNonEmpty(vars, "lastBillId", bill.get("id"));
            putIfNonEmpty(vars, "lastPackageNo", bill.get("packageNo"));
        }
        if (map.get("summary") instanceof Map) {
            Map<String, Object> summary = (Map<String, Object>) map.get("summary");
            putIfNonEmpty(vars, "lastPackageNo", summary.get("packageNo"));
            putIfNonEmpty(vars, "lastBillId", summary.get("rootBillId"));
            if (summary.get("bill") instanceof Map) {
                Map<String, Object> nestedBill = (Map<String, Object>) summary.get("bill");
                putIfNonEmpty(vars, "lastBillId", nestedBill.get("id"));
                putIfNonEmpty(vars, "lastPackageNo", nestedBill.get("packageNo"));
            }
        }
        if (map.get("run") instanceof Map) {
            Map<String, Object> run = (Map<String, Object>) map.get("run");
            putIfNonEmpty(vars, "lastPackageNo", run.get("packageNo"));
            putIfNonEmpty(vars, "lastRunId", run.get("id"));
            putIfNonEmpty(vars, "lastBillId", run.get("rootBillId"));
        }
        if (map.get("rule") instanceof Map) {
            Map<String, Object> rule = (Map<String, Object>) map.get("rule");
            putIfNonEmpty(vars, "lastChaosRuleId", rule.get("id"));
        }
        if (map.get("workstation") instanceof Map) {
            Map<String, Object> ws = (Map<String, Object>) map.get("workstation");
            putIfNonEmpty(vars, "lastWorkstationId", ws.get("id"));
        }
    }

    private static void putIfNonEmpty(Map<String, Object> vars, String key, Object val) {
        if (val == null) {
            return;
        }
        String s = String.valueOf(val).trim();
        if (!s.isEmpty()) {
            vars.put(key, val);
        }
    }

    @SuppressWarnings("unchecked")
    private Object readPath(Object root, String dotPath) {
        if (root == null || dotPath == null || dotPath.trim().isEmpty()) {
            return null;
        }
        Object current = root;
        String[] segments = dotPath.trim().split("\\.");
        for (String seg : segments) {
            if (current == null) {
                return null;
            }
            int bracket = seg.indexOf('[');
            if (bracket >= 0 && seg.endsWith("]")) {
                String field = seg.substring(0, bracket);
                int idx;
                try {
                    idx = Integer.parseInt(seg.substring(bracket + 1, seg.length() - 1));
                } catch (NumberFormatException ex) {
                    return null;
                }
                if (!field.isEmpty()) {
                    current = readField(current, field);
                }
                if (current instanceof List && idx >= 0 && idx < ((List<?>) current).size()) {
                    current = ((List<?>) current).get(idx);
                } else {
                    return null;
                }
            } else {
                current = readField(current, seg);
            }
        }
        return current;
    }

    @SuppressWarnings("unchecked")
    private Object readField(Object obj, String field) {
        if (obj instanceof Map) {
            return ((Map<String, Object>) obj).get(field);
        }
        try {
            Map<String, Object> converted = objectMapper.convertValue(obj, Map.class);
            return converted == null ? null : converted.get(field);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private Map<String, Object> resolvePresetPlaybook(String presetName) {
        String key = presetName.trim().toUpperCase(Locale.ROOT);
        if ("SPLIT_ENDORSE_TIMEWARP".equals(key)) {
            List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
            steps.add(step("1. 内场秒造拆包两手背书真票", "cpes_create_scenario_bill",
                mapOf("presetCode", "SPLIT_MULTI_ENDORSE", "amount", 100000, "externalPolicy", "INTERNAL_ONLY", "endorseHops", 2)));
            steps.add(step("2. 单票时空机折叠至明日到期（不动全局营业日）", "cpes_time_warp_bill",
                mapOf("packageNo", "{{lastPackageNo}}", "mode", "SET_DUE_OFFSET", "dueOffsetDays", 1)));
            steps.add(step("3. 深度查票与对话链核验（精简模式）", "cpes_inspect_bill",
                mapOf("packageNo", "{{lastPackageNo}}", "compact", true)));
            return mapOf("name", "拆包多手背书 + 单票时空机 T-1 演练剧本", "stopOnError", true, "steps", steps);
        }
        if ("CHAOS_DUPLICATE_CLEANUP".equals(key)) {
            List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
            steps.add(step("1. 注入受控幂等重放混沌规则", "cpes_chaos_inject_rule",
                mapOf("ruleName", "剧本幂等演练", "faultType", "DUPLICATE", "targetChannelCode", "100001", "messageCodePattern", "CIM.004.*", "ttlSeconds", 180,
                    "config", mapOf("repeatCount", 3, "intervalMs", 200))));
            steps.add(step("2. 核验规则已生效", "cpes_chaos_list_rules",
                mapOf("ruleStatus", "ACTIVE", "targetChannelCode", "100001", "includeEvents", false)));
            List<Map<String, Object>> finallySteps = new ArrayList<Map<String, Object>>();
            finallySteps.add(step("兜底清理混沌规则确保零残留", "cpes_chaos_clear_rules",
                mapOf("ruleId", "{{lastChaosRuleId}}")));
            return mapOf("name", "混沌幂等重放注入与自动兜底清理剧本", "stopOnError", true, "steps", steps, "finallySteps", finallySteps);
        }
        if ("TRADE_DIALOGUE_DEAL".equals(key)) {
            List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
            steps.add(step("1. 造一张转贴现合规银票", "cpes_create_scenario_bill",
                mapOf("presetCode", "TRADE_READY_PACKAGE", "amount", 500000, "externalPolicy", "INTERNAL_ONLY")));
            steps.add(step("2. 发起 BT01 转贴现对话报价并自动成交", "cpes_trade_and_rediscount_action",
                mapOf("action", "DIALOGUE_INITIATE", "payload", mapOf("businessType", "BT01", "billId", "{{lastBillId}}", "autoRespond", true))));
            steps.add(step("3. 核验成交单台账", "cpes_query_trades",
                mapOf("ledger", "deals", "packageNo", "{{lastPackageNo}}", "limit", 5)));
            return mapOf("name", "转贴现合规造票 + 对话报价成交闭环剧本", "stopOnError", true, "steps", steps);
        }
        if ("CHANNEL_ONBOARDING_CHECK".equals(key)) {
            List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
            steps.add(step("1. 获取模拟器全景环境快照", "cpes_get_environment_overview", mapOf("includeMetrics", false)));
            steps.add(step("2. 体检全部外部渠道五维门禁与回调地址", "cpes_check_channel_readiness", Collections.<String, Object>emptyMap()));
            steps.add(step("3. 查询最近未处理协议异常", "cpes_query_protocol_failures", mapOf("resolutionStatus", "UNRESOLVED", "size", 10)));
            return mapOf("name", "联调环境与外部渠道健康巡检剧本", "stopOnError", false, "steps", steps);
        }
        throw new AiAccessException(HttpStatus.BAD_REQUEST, "PLAYBOOK_PRESET_NOT_FOUND", "未知预置剧本名：" + presetName);
    }

    private static Map<String, Object> step(String label, String tool, Map<String, Object> arguments) {
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        s.put("label", label);
        s.put("tool", tool);
        s.put("arguments", arguments);
        return s;
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }
}
