/**
 * 异步下行四级智能路由展示辅助函数：
 * 统一路由命中级别文案、徽标色调、短地址提取与紧凑目标摘要，供报文查询、报文详情、
 * 链路泳道追踪器及异步下行任务页复用。
 */

export const ROUTE_MATCH_TYPE_OPTIONS = [
  { value: "MANUAL_OVERRIDE", primary: "单条人工改派", secondary: "MANUAL_OVERRIDE" },
  { value: "UI_DEFAULT_CHANNEL", primary: "页面指定默认渠道", secondary: "UI_DEFAULT_CHANNEL" },
  { value: "BILL_CLAIM", primary: "票据包认领", secondary: "BILL_CLAIM" },
  { value: "LINEAGE", primary: "业务血缘染色", secondary: "LINEAGE" },
  { value: "RULE_PATTERN", primary: "报文/业务分流规则", secondary: "RULE_PATTERN" },
  { value: "CHANNEL_DEFAULT", primary: "渠道专属回调", secondary: "CHANNEL_DEFAULT" },
  { value: "GLOBAL_DEFAULT", primary: "全局默认回调", secondary: "GLOBAL_DEFAULT" },
  { value: "NONE", primary: "未配置回调地址", secondary: "NONE" },
];

export const ROUTE_MATCH_SHORT_LABELS = {
  MANUAL_OVERRIDE: "改派",
  UI_DEFAULT_CHANNEL: "默认渠道",
  BILL_CLAIM: "认领",
  LINEAGE: "血缘",
  RULE_PATTERN: "规则",
  CHANNEL_DEFAULT: "渠道",
  GLOBAL_DEFAULT: "默认",
  NONE: "未配置",
};

export const ROUTE_MATCH_FULL_LABELS = {
  MANUAL_OVERRIDE: "单条人工改派",
  UI_DEFAULT_CHANNEL: "页面指定默认渠道",
  BILL_CLAIM: "票据包认领",
  LINEAGE: "业务血缘染色",
  RULE_PATTERN: "报文/业务分流规则",
  CHANNEL_DEFAULT: "渠道专属回调",
  GLOBAL_DEFAULT: "全局默认回调",
  NONE: "未配置回调地址",
};

export function routeMatchPillClass(matchType) {
  switch (matchType) {
    case "MANUAL_OVERRIDE":
      return "is-red";
    case "UI_DEFAULT_CHANNEL":
      return "is-blue";
    case "BILL_CLAIM":
      return "is-amber";
    case "LINEAGE":
      return "is-teal";
    case "RULE_PATTERN":
      return "is-indigo";
    case "CHANNEL_DEFAULT":
      return "is-blue";
    case "GLOBAL_DEFAULT":
      return "is-slate";
    case "NONE":
      return "is-red";
    default:
      return "is-slate";
  }
}

/**
 * 将完整 HTTP(S) 回调 URL 压缩为易读的 `host:port`（无法解析时保留截断原文）。
 */
export function abbreviateEndpointUrl(url) {
  const raw = String(url ?? "").trim();
  if (!raw) return "";
  try {
    const parsed = new URL(raw);
    const hostPort = parsed.host || parsed.hostname;
    if (hostPort) return hostPort;
  } catch {
    // 兼容非标准占位 URL
  }
  const stripped = raw.replace(/^https?:\/\//i, "");
  const slashIdx = stripped.indexOf("/");
  const hostPart = slashIdx > 0 ? stripped.slice(0, slashIdx) : stripped;
  return hostPart.length > 26 ? `${hostPart.slice(0, 25)}…` : hostPart;
}

/**
 * 将完整 HTTP(S) 回调 URL 压缩为 `host:port/path`（去掉协议头），便于在列表单元格内直观识别目标地址。
 */
export function abbreviateEndpointWithPath(url) {
  const raw = String(url ?? "").trim();
  if (!raw) return "";
  const stripped = raw.replace(/^https?:\/\//i, "");
  return stripped.length > 34 ? `${stripped.slice(0, 33)}…` : stripped;
}

/**
 * 从后端生成的 `routeMatchLabel`（如 `🎯 血缘染色 → 张三 (10.1.2.3 · Case #12)`）提取工作站名或目标名。
 */
function extractTargetNameFromLabel(label) {
  const text = String(label ?? "").trim();
  if (!text) return "";
  const arrowIdx = text.indexOf("→");
  if (arrowIdx < 0) return "";
  let tail = text.slice(arrowIdx + 1).trim();
  const parenIdx = tail.indexOf("(");
  if (parenIdx > 0) {
    tail = tail.slice(0, parenIdx).trim();
  }
  return tail;
}

/**
 * 为报文列表、对话链、泳道箭头生成紧凑的一行投递目标摘要与完整悬停提示。
 */
export function formatCompactDeliveryTarget({
  endpointUrl,
  routeMatchType,
  routeMatchLabel,
  targetCount = 0,
}) {
  const url = String(endpointUrl ?? "").trim();
  const label = String(routeMatchLabel ?? "").trim();
  const type = String(routeMatchType ?? "").trim().toUpperCase();
  const count = Number(targetCount ?? 0);

  if (count > 1) {
    const primaryHint = label || url ? `（主目标：${label || abbreviateEndpointUrl(url)}）` : "";
    return {
      text: `${count} 个下行目标`,
      shortText: `${count}个目标`,
      tone: "is-blue",
      tooltip: `全市场广播扇出共 ${count} 条外部下行任务${primaryHint}${url ? `\n主目标地址：${url}` : ""}`,
    };
  }

  if (!url && !label && !type) {
    return null;
  }

  const levelPrefix = ROUTE_MATCH_SHORT_LABELS[type] ?? "";
  const targetName = extractTargetNameFromLabel(label);
  const shortHost = abbreviateEndpointUrl(url);

  if (type === "NONE" || (!url && label.includes("未配置"))) {
    return {
      text: "未配置地址",
      shortText: "未配置",
      tone: "is-red",
      tooltip: label || "未配置下行回调地址",
    };
  }

  const coreTarget = targetName || shortHost || label;
  const text = levelPrefix && coreTarget
    ? `${levelPrefix} · ${coreTarget}`
    : coreTarget || levelPrefix;
  const shortText = targetName || shortHost || levelPrefix;
  const tooltipParts = [];
  if (label) {
    tooltipParts.push(`路由命中：${label}`);
  } else if (ROUTE_MATCH_FULL_LABELS[type]) {
    tooltipParts.push(`路由命中：${ROUTE_MATCH_FULL_LABELS[type]}`);
  }
  if (url) {
    tooltipParts.push(`目标地址：${url}`);
  }

  return {
    text,
    shortText,
    tone: routeMatchPillClass(type),
    tooltip: tooltipParts.join("\n") || text,
  };
}
