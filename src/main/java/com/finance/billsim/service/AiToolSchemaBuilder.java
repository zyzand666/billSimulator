package com.finance.billsim.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 面向 MCP {@code inputSchema} 与 OpenAPI 3.0 的轻量化 JSON Schema 构建器。
 *
 * <p>确保全部统一原子工具的参数结构具备统一、严格且对 DeepSeek 等大模型友好的中文说明、
 * 枚举约束与必填项标注，无需引入额外第三方 Schema 依赖。
 */
public final class AiToolSchemaBuilder {
    private final Map<String, Object> properties = new LinkedHashMap<String, Object>();
    private final List<String> required = new ArrayList<String>();
    private boolean allowAdditionalProperties = false;

    private AiToolSchemaBuilder() {
    }

    /**
     * 创建一个新的对象型 JSON Schema 构建器。
     *
     * @return 空构建器实例。
     */
    public static AiToolSchemaBuilder object() {
        return new AiToolSchemaBuilder();
    }

    /**
     * 允许顶层额外未声明属性（适用于支持扁平别名归集的高宽容聚合门面，如混沌注入）。
     *
     * @return 当前构建器，支持链式调用。
     */
    public AiToolSchemaBuilder allowAdditionalProperties() {
        this.allowAdditionalProperties = true;
        return this;
    }

    /**
     * 添加字符串类型属性。
     *
     * @param name 属性名。
     * @param description 面向 AI 模型的中文参数说明。
     * @param isRequired 是否必填。
     * @return 当前构建器，支持链式调用。
     */
    public AiToolSchemaBuilder stringProp(String name, String description, boolean isRequired) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "string");
        prop.put("description", description);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加带枚举约束的字符串属性。
     *
     * @param name 属性名。
     * @param description 面向 AI 模型的中文参数说明。
     * @param enumValues 允许取值枚举列表。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder enumProp(
        String name,
        String description,
        List<String> enumValues,
        boolean isRequired
    ) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "string");
        prop.put("description", description);
        if (enumValues != null && !enumValues.isEmpty()) {
            prop.put("enum", new ArrayList<String>(enumValues));
        }
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加整数类型属性。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder intProp(String name, String description, boolean isRequired) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "integer");
        prop.put("description", description);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加数值（小数/金额）类型属性。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder numberProp(String name, String description, boolean isRequired) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "number");
        prop.put("description", description);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加布尔类型属性。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder boolProp(String name, String description, boolean isRequired) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "boolean");
        prop.put("description", description);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加嵌套对象类型属性（如混沌规则的 {@code config} 参数）。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder objectProp(String name, String description, boolean isRequired) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "object");
        prop.put("description", description);
        prop.put("additionalProperties", true);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加带结构化子属性定义的嵌套对象属性（保留 {@code additionalProperties=true} 以兼容扩展字段）。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param nestedSchema 由 {@link #build()} 或 {@link #allowAdditionalProperties()} 构造的子对象 Schema。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder objectProp(
        String name,
        String description,
        Map<String, Object> nestedSchema,
        boolean isRequired
    ) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "object");
        prop.put("description", description);
        if (nestedSchema != null && nestedSchema.get("properties") != null) {
            prop.put("properties", nestedSchema.get("properties"));
        }
        if (nestedSchema != null && nestedSchema.get("required") != null) {
            prop.put("required", nestedSchema.get("required"));
        }
        prop.put("additionalProperties", true);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加数值数组属性（如拆包金额列表 {@code splitAmounts}）。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder numberArrayProp(String name, String description, boolean isRequired) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "array");
        prop.put("description", description);
        Map<String, Object> items = new LinkedHashMap<String, Object>();
        items.put("type", "number");
        prop.put("items", items);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加字符串数组属性（如逐笔拆包业务序列 {@code splitOperations}）。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder stringArrayProp(String name, String description, boolean isRequired) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "array");
        prop.put("description", description);
        Map<String, Object> items = new LinkedHashMap<String, Object>();
        items.put("type", "string");
        prop.put("items", items);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 添加对象数组属性（如自由组合造票有序步骤列表 {@code steps}）。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder objectArrayProp(String name, String description, boolean isRequired) {
        return objectArrayProp(name, description, null, isRequired);
    }

    /**
     * 添加带结构化元素 Schema 的对象数组属性（显著降低大模型拼错嵌套字段名概率）。
     *
     * @param name 属性名。
     * @param description 参数说明。
     * @param itemSchema 可选元素对象 Schema（含 {@code properties}/{@code required}）。
     * @param isRequired 是否必填。
     * @return 当前构建器。
     */
    public AiToolSchemaBuilder objectArrayProp(
        String name,
        String description,
        Map<String, Object> itemSchema,
        boolean isRequired
    ) {
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("type", "array");
        prop.put("description", description);
        Map<String, Object> items = new LinkedHashMap<String, Object>();
        items.put("type", "object");
        if (itemSchema != null && itemSchema.get("properties") != null) {
            items.put("properties", itemSchema.get("properties"));
        }
        if (itemSchema != null && itemSchema.get("required") != null) {
            items.put("required", itemSchema.get("required"));
        }
        items.put("additionalProperties", true);
        prop.put("items", items);
        properties.put(name, prop);
        if (isRequired) {
            required.add(name);
        }
        return this;
    }

    /**
     * 构造最终符合 JSON Schema 规范的不可变映射。
     *
     * @return JSON Schema 映射对象。
     */
    public Map<String, Object> build() {
        Map<String, Object> schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        schema.put("properties", new LinkedHashMap<String, Object>(properties));
        if (!required.isEmpty()) {
            schema.put("required", new ArrayList<String>(required));
        }
        schema.put("additionalProperties", allowAdditionalProperties);
        return schema;
    }

    /**
     * 快捷构造字符串枚举列表。
     *
     * @param values 枚举值数组。
     * @return 字符串列表。
     */
    public static List<String> enums(String... values) {
        return Arrays.asList(values);
    }

    /**
     * 快捷构造键值对示例入参映射。
     *
     * @param pairs 交替排列的键值参数。
     * @return 有序示例映射。
     */
    public static Map<String, Object> example(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        if (pairs != null) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                map.put(String.valueOf(pairs[i]), pairs[i + 1]);
            }
        }
        return map;
    }
}
