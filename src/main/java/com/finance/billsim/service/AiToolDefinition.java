package com.finance.billsim.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一 AI 原子工具元数据定义，供 MCP {@code tools/list}、OpenAPI 3.0 Schema、
 * 动态 {@code SKILL.md} 与前端 AI 接入中心共用。
 */
public class AiToolDefinition {
    public static final String ACCESS_READ = "READ";
    public static final String ACCESS_CONTROLLED_WRITE = "CONTROLLED_WRITE";

    private final String name;
    private final String title;
    private final String category;
    private final String categoryLabel;
    private final String accessMode;
    private final String description;
    private final String safetyConstraint;
    private final String cliHint;
    private final Map<String, Object> inputSchema;
    private final Map<String, Object> exampleArguments;
    private final boolean destructiveHint;
    private final boolean idempotentHint;

    /**
     * 构造不可变的原子工具定义对象。
     *
     * @param name 全局唯一工具名（下划线命名，如 {@code cpes_query_bills}）。
     * @param title 简明中文标题。
     * @param category 领域分组代码。
     * @param categoryLabel 领域分组中文名称。
     * @param accessMode 读写模式（{@code READ} 或 {@code CONTROLLED_WRITE}）。
     * @param description 面向 AI 模型的能力说明与参数使用提示。
     * @param safetyConstraint 该工具的安全护栏说明。
     * @param cliHint 推荐的 CLI 调用简写提示。
     * @param inputSchema 符合 JSON Schema Draft-07/2020-12 的入参结构定义。
     * @param exampleArguments 前端在线试跑与文档展示用的示例入参。
     */
    public AiToolDefinition(
        String name,
        String title,
        String category,
        String categoryLabel,
        String accessMode,
        String description,
        String safetyConstraint,
        String cliHint,
        Map<String, Object> inputSchema,
        Map<String, Object> exampleArguments
    ) {
        this(
            name, title, category, categoryLabel, accessMode, description,
            safetyConstraint, cliHint, inputSchema, exampleArguments,
            deriveDestructiveHint(name, accessMode),
            deriveIdempotentHint(name, accessMode)
        );
    }

    public AiToolDefinition(
        String name,
        String title,
        String category,
        String categoryLabel,
        String accessMode,
        String description,
        String safetyConstraint,
        String cliHint,
        Map<String, Object> inputSchema,
        Map<String, Object> exampleArguments,
        boolean destructiveHint,
        boolean idempotentHint
    ) {
        this.name = name;
        this.title = title;
        this.category = category;
        this.categoryLabel = categoryLabel;
        this.accessMode = accessMode;
        this.description = description;
        this.safetyConstraint = safetyConstraint;
        this.cliHint = cliHint;
        this.inputSchema = inputSchema == null
            ? Collections.<String, Object>emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<String, Object>(inputSchema));
        this.exampleArguments = exampleArguments == null
            ? Collections.<String, Object>emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<String, Object>(exampleArguments));
        this.destructiveHint = destructiveHint;
        this.idempotentHint = idempotentHint;
    }

    private static boolean deriveDestructiveHint(String name, String accessMode) {
        if (ACCESS_READ.equals(accessMode) || name == null) {
            return false;
        }
        return "cpes_chaos_inject_rule".equals(name)
            || "cpes_smart_chaos".equals(name)
            || "cpes_manage_downlink_task".equals(name)
            || "cpes_smart_ops_recover".equals(name)
            || "cpes_manage_workstation".equals(name)
            || "cpes_manage_smart_routing_rules".equals(name)
            || "cpes_smart_workstation_routing".equals(name)
            || "cpes_load_test_control".equals(name)
            || "cpes_send_raw_inbound".equals(name)
            || "cpes_run_playbook".equals(name);
    }

    private static boolean deriveIdempotentHint(String name, String accessMode) {
        if (ACCESS_READ.equals(accessMode)) {
            return true;
        }
        return "cpes_chaos_clear_rules".equals(name);
    }

    public String getName() {
        return name;
    }

    public String getTitle() {
        return title;
    }

    public String getCategory() {
        return category;
    }

    public String getCategoryLabel() {
        return categoryLabel;
    }

    public String getAccessMode() {
        return accessMode;
    }

    public String getDescription() {
        return description;
    }

    public String getSafetyConstraint() {
        return safetyConstraint;
    }

    public String getCliHint() {
        return cliHint;
    }

    public Map<String, Object> getInputSchema() {
        return inputSchema;
    }

    public Map<String, Object> getExampleArguments() {
        return exampleArguments;
    }

    /**
     * 转换为标准 MCP {@code tools/list} 协议所需的精简描述对象。
     *
     * @return 包含 {@code name}、{@code description}、{@code inputSchema} 与注解标记的映射。
     */
    public Map<String, Object> toMcpToolDescriptor() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("name", name);
        out.put("description", "[" + categoryLabel + "/" + (ACCESS_READ.equals(accessMode) ? "只读" : "受控写") + "] " + description);
        out.put("inputSchema", inputSchema);
        Map<String, Object> annotations = new LinkedHashMap<String, Object>();
        annotations.put("title", title);
        annotations.put("readOnlyHint", ACCESS_READ.equals(accessMode));
        annotations.put("destructiveHint", destructiveHint);
        annotations.put("idempotentHint", idempotentHint);
        annotations.put("openWorldHint", false);
        out.put("annotations", annotations);
        return out;
    }

    /**
     * 转换为前端 AI 接入中心与 {@code GET /api/ai/tools} 展示用的完整元数据映射。
     *
     * @return 完整工具描述映射。
     */
    public Map<String, Object> toCatalogView() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("name", name);
        out.put("title", title);
        out.put("category", category);
        out.put("categoryLabel", categoryLabel);
        out.put("accessMode", accessMode);
        out.put("destructiveHint", destructiveHint);
        out.put("idempotentHint", idempotentHint);
        out.put("description", description);
        out.put("safetyConstraint", safetyConstraint);
        out.put("cliHint", cliHint);
        out.put("inputSchema", inputSchema);
        out.put("exampleArguments", exampleArguments);
        return out;
    }
}
