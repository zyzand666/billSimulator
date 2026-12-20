/**
 * CPES 混沌故障注入台（方案 A）场景目录、强度档位、人话摘要与靶标持久化辅助模块。
 *
 * <p>职责契约：将后端 7 类混沌故障与 6 个官方预置剧本组织为「按测试意图分类 + 三档强度 + 业务报文标签」
 * 的前端目录，并生成实时自然语言规则预览与符合 `/api/chaos/rules` 契约的配置负载。
 */

export const CHAOS_SCOPE_STORAGE_KEY = "bill-sim-chaos-scope-v1";

export const CHAOS_CATEGORIES = [
  { id: "ALL", label: "全部场景", dot: "" },
  { id: "idempotent", label: "幂等与乱序", dot: "#7c3aed" },
  { id: "network", label: "弱网与瞬断", dot: "#d97706" },
  { id: "inbound", label: "超时与拒收", dot: "#dc2626" },
  { id: "strike", label: "渠道断联", dot: "#334155" },
];

export const CHAOS_MESSAGE_TAGS = [
  { pattern: "CIM.004.*", label: "业务应答 (CIM.004)" },
  { pattern: "CAS.001.*", label: "清算通知 (CAS.001)" },
  { pattern: "NES.*", label: "出票/背书/贴现 (NES.*)" },
  { pattern: "CES.*", label: "票据交易/再贴现 (CES.*)" },
  { pattern: "CIM.001.*", label: "通用确认回执 (CIM.001)" },
  { pattern: "*", label: "全部报文 (*)" },
];

export const TTL_QUICK_VALUES = [60, 180, 300, 600, 1800];

export const DIRECTION_OPTIONS = [
  { value: "OUTBOUND", primary: "下行投递（Outbox）", secondary: "OUTBOUND · 延迟/乱序/重复/瞬断/渠道突袭" },
  { value: "INBOUND", primary: "上行入站（/exchange/inbound）", secondary: "INBOUND · 假超时/强制拒收" },
];

export const OUTBOUND_FAULT_OPTIONS = [
  { value: "DELAY", primary: "下行网络延迟", secondary: "DELAY · 无损延后 Outbox 投递" },
  { value: "REORDER", primary: "报文乱序投递", secondary: "REORDER · 扣留指定报文让后续报文抢先到达" },
  { value: "DUPLICATE", primary: "幂等重复轰炸", secondary: "DUPLICATE · 同 MsgId 连续投递 N 次" },
  { value: "DROP_OR_FAIL", primary: "瞬断/抖动重试", secondary: "DROP_OR_FAIL · 前 N 次模拟 5xx 失败后放行" },
  { value: "CHANNEL_STRIKE", primary: "渠道突袭中断", secondary: "CHANNEL_STRIKE · 旁路触发 CCM.007 强退或 CCM.014 故障" },
];

export const INBOUND_FAULT_OPTIONS = [
  { value: "GHOST_TIMEOUT", primary: "上行假超时（已落库）", secondary: "GHOST_TIMEOUT · 真实落库后延迟返回 504" },
  { value: "FORCE_REJECT", primary: "强制业务/协议拒收", secondary: "FORCE_REJECT · 注入指定错误码或拒绝 CIM.001" },
];

export const ALL_FAULT_FILTER_OPTIONS = [
  ...OUTBOUND_FAULT_OPTIONS,
  ...INBOUND_FAULT_OPTIONS,
];

export const STATUS_FILTER_OPTIONS = [
  { value: "ACTIVE", primary: "生效中", secondary: "ACTIVE" },
  { value: "DISABLED", primary: "已停用", secondary: "DISABLED" },
  { value: "EXPIRED", primary: "已过期（TTL）", secondary: "EXPIRED" },
  { value: "EXHAUSTED", primary: "已耗尽（命中上限）", secondary: "EXHAUSTED" },
];

export const HTTP_FAIL_STATUS_OPTIONS = [
  { value: "502", primary: "HTTP 502 Bad Gateway", secondary: "可重试网关错误（默认）" },
  { value: "504", primary: "HTTP 504 Gateway Timeout", secondary: "可重试网关超时" },
  { value: "503", primary: "HTTP 503 Service Unavailable", secondary: "可重试服务不可用" },
  { value: "500", primary: "HTTP 500 Internal Error", secondary: "可重试内部错误" },
  { value: "429", primary: "HTTP 429 Too Many Requests", secondary: "可重试限流" },
  { value: "408", primary: "HTTP 408 Request Timeout", secondary: "可重试请求超时" },
];

export const GHOST_STATUS_OPTIONS = [
  { value: "504", primary: "HTTP 504 Gateway Timeout", secondary: "典型网关假超时（推荐）" },
  { value: "502", primary: "HTTP 502 Bad Gateway", secondary: "网关中断假超时" },
  { value: "503", primary: "HTTP 503 Service Unavailable", secondary: "服务暂不可用" },
  { value: "408", primary: "HTTP 408 Request Timeout", secondary: "请求超时" },
  { value: "200", primary: "HTTP 200 延迟响应", secondary: "仅拖慢同步响应时间" },
];

export const STRIKE_TYPE_OPTIONS = [
  { value: "CCM007_FORCE_LOGOUT", primary: "CCM.007.002 强制退出登录", secondary: "将已登录渠道会话置为 FORCED_OUT" },
  { value: "CCM014_FAULT", primary: "CCM.014.002 渠道故障广播", secondary: "将目标渠道运行状态置为 FA00（故障）" },
];

export const REJECT_MODE_OPTIONS = [
  { value: "CIM001_REJECT", primary: "生成标准拒绝回执（CIM.001 / CES.010）", secondary: "原报文留痕 REJECTED + 下发拒绝确认（推荐）" },
  { value: "HTTP_400", primary: "HTTP 400 协议层直接阻断", secondary: "不落业务报文，直接返回 HTTP 400 错误体" },
];

export const RULE_STATUS_META = {
  ACTIVE: { label: "生效中", cls: "tone-active" },
  DISABLED: { label: "已停用", cls: "tone-disabled" },
  EXPIRED: { label: "已过期", cls: "tone-expired" },
  EXHAUSTED: { label: "已耗尽", cls: "tone-exhausted" },
};

export const CHAOS_SCENARIOS = [
  {
    presetCode: "DUPLICATE_STORM_3X",
    name: "幂等重复轰炸",
    goal: "检验业务系统防重复入账、防重复修改票据状态",
    category: "idempotent",
    direction: "OUTBOUND",
    faultType: "DUPLICATE",
    defaultPattern: "CIM.004.*,CAS.001.*",
    defaultTtl: 300,
    defaultMaxHits: 10,
    summaryTag: "同 MsgId 连发 3 次 · 间隔 200ms",
    keywords: "幂等 重复 防重 入账 轰炸 连击 duplicate cim004 cas001",
    intensities: {
      mild: {
        title: "轻度试探",
        short: "连发 2 次 / 500ms",
        config: { repeatCount: 2, intervalMs: 500 },
      },
      standard: {
        title: "标准演练",
        short: "连发 3 次 / 200ms",
        config: { repeatCount: 3, intervalMs: 200 },
      },
      heavy: {
        title: "极端冲击",
        short: "连发 5 次 / 0ms",
        config: { repeatCount: 5, intervalMs: 0 },
      },
    },
  },
  {
    presetCode: "REORDER_SETTLEMENT",
    name: "清算先于应答乱序",
    goal: "检验 CAS.001 清算通知早于 CIM.004 业务应答到达时的状态机容错",
    category: "idempotent",
    direction: "OUTBOUND",
    faultType: "REORDER",
    defaultPattern: "CIM.004.*",
    defaultTtl: 300,
    defaultMaxHits: 10,
    summaryTag: "扣留 CIM.004 延后 3 秒放行",
    keywords: "乱序 清算 顺序 状态机 扣留 reorder cim004 cas001",
    intensities: {
      mild: {
        title: "轻度试探",
        short: "扣留 1.5 秒",
        config: { holdMessageCodes: "CIM.004.*", holdMs: 1500 },
      },
      standard: {
        title: "标准演练",
        short: "扣留 3 秒",
        config: { holdMessageCodes: "CIM.004.*", holdMs: 3000 },
      },
      heavy: {
        title: "极端冲击",
        short: "扣留 10 秒",
        config: { holdMessageCodes: "CIM.004.*", holdMs: 10000 },
      },
    },
  },
  {
    presetCode: "NETWORK_SLOW_DELAY",
    name: "下行弱网高延迟",
    goal: "检验异步下行回调慢响应、轮询等待及前端超时提示体验",
    category: "network",
    direction: "OUTBOUND",
    faultType: "DELAY",
    defaultPattern: "*",
    defaultTtl: 300,
    defaultMaxHits: 15,
    summaryTag: "无损随机延迟 1~3 秒投递",
    keywords: "延迟 慢 弱网 卡顿 抖动 delay outbox",
    intensities: {
      mild: {
        title: "轻度试探",
        short: "延迟 0.5~1.5 秒",
        config: { minDelayMs: 500, maxDelayMs: 1500 },
      },
      standard: {
        title: "标准演练",
        short: "延迟 1~3 秒",
        config: { minDelayMs: 1000, maxDelayMs: 3000 },
      },
      heavy: {
        title: "极端冲击",
        short: "延迟 5~12 秒",
        config: { minDelayMs: 5000, maxDelayMs: 12000 },
      },
    },
  },
  {
    presetCode: "FLAKY_DROP_RECOVERY",
    name: "下行 502 瞬断抖动",
    goal: "检验网关闪断后 Outbox 退避重试机制与最终一致性恢复",
    category: "network",
    direction: "OUTBOUND",
    faultType: "DROP_OR_FAIL",
    defaultPattern: "*",
    defaultTtl: 300,
    defaultMaxHits: 15,
    summaryTag: "前 2 次模拟 HTTP 502，第 3 次放行",
    keywords: "瞬断 502 503 504 抖动 闪断 重试 恢复 drop fail",
    intensities: {
      mild: {
        title: "轻度试探",
        short: "失败 1 次 (502)",
        config: { failTimes: 1, httpStatus: "502" },
      },
      standard: {
        title: "标准演练",
        short: "失败 2 次 (502)",
        config: { failTimes: 2, httpStatus: "502" },
      },
      heavy: {
        title: "极端冲击",
        short: "失败 4 次 (504)",
        config: { failTimes: 4, httpStatus: "504" },
      },
    },
  },
  {
    presetCode: "GHOST_TIMEOUT_INBOUND",
    name: "上行假超时（已落库）",
    goal: "检验发报超时但票交所已受理时的幂等重发与查复补单机制",
    category: "inbound",
    direction: "INBOUND",
    faultType: "GHOST_TIMEOUT",
    defaultPattern: "NES.*",
    defaultTtl: 300,
    defaultMaxHits: 5,
    summaryTag: "真实落库后延迟 3 秒返回 HTTP 504",
    keywords: "假超时 504 补单 重发 查复 上行 落库 ghost timeout nes",
    intensities: {
      mild: {
        title: "轻度试探",
        short: "延迟 1.5s 返回 504",
        config: { delayMs: 1500, returnHttpStatus: "504" },
      },
      standard: {
        title: "标准演练",
        short: "延迟 3s 返回 504",
        config: { delayMs: 3000, returnHttpStatus: "504" },
      },
      heavy: {
        title: "极端冲击",
        short: "延迟 10s 返回 504",
        config: { delayMs: 10000, returnHttpStatus: "504" },
      },
    },
  },
  {
    presetCode: "FORCE_REJECT_CODE",
    name: "强制票交所拒收码",
    goal: "无需改数据直接注入 PE000010 业务拒收，检验业务回滚与报错展示",
    category: "inbound",
    direction: "INBOUND",
    faultType: "FORCE_REJECT",
    defaultPattern: "NES.*",
    defaultTtl: 300,
    defaultMaxHits: 10,
    summaryTag: "注入 PE000010 + 下发拒绝 CIM.001",
    keywords: "拒收 拒绝 回滚 错误码 PE000010 cim001 ces010 400 reject",
    intensities: {
      mild: {
        title: "轻度试探",
        short: "PE000010 业务回执",
        config: {
          errorCode: "PE000010",
          errorMessage: "混沌演练：强制注入业务拒收码 PE000010",
          rejectMode: "CIM001_REJECT",
        },
      },
      standard: {
        title: "标准演练",
        short: "PE000010 业务回执",
        config: {
          errorCode: "PE000010",
          errorMessage: "混沌演练：强制注入业务拒收码 PE000010",
          rejectMode: "CIM001_REJECT",
        },
      },
      heavy: {
        title: "极端冲击",
        short: "HTTP 400 协议直拒",
        config: {
          errorCode: "PE000010",
          errorMessage: "混沌演练：协议层直接阻断返回 HTTP 400",
          rejectMode: "HTTP_400",
        },
      },
    },
  },
  {
    presetCode: "CHANNEL_STRIKE_LOGOUT",
    name: "渠道强退 / 故障突袭",
    goal: "检验业务进行中被票交所踢下线或置故障后的自动重登与断点恢复",
    category: "strike",
    direction: "OUTBOUND",
    faultType: "CHANNEL_STRIKE",
    defaultPattern: "*",
    defaultTtl: 300,
    defaultMaxHits: 3,
    summaryTag: "命中后旁路下发 CCM.007 强制退登",
    keywords: "踢线 强退 登录 断联 故障 突袭 ccm007 ccm014 fa00 strike",
    intensities: {
      mild: {
        title: "轻度试探",
        short: "第 3 次命中强退",
        config: { strikeType: "CCM007_FORCE_LOGOUT", afterHitCount: 3 },
      },
      standard: {
        title: "标准演练",
        short: "首次命中强退",
        config: { strikeType: "CCM007_FORCE_LOGOUT", afterHitCount: 1 },
      },
      heavy: {
        title: "极端冲击",
        short: "直接置 FA00 故障",
        config: { strikeType: "CCM014_FAULT", afterHitCount: 1 },
      },
    },
  },
];

export function defaultConfigFor(faultType) {
  switch (faultType) {
    case "DELAY":
      return { minDelayMs: 1000, maxDelayMs: 3000 };
    case "REORDER":
      return { holdMessageCodes: "CIM.004.*", holdMs: 3000 };
    case "DUPLICATE":
      return { repeatCount: 3, intervalMs: 200 };
    case "DROP_OR_FAIL":
      return { failTimes: 2, httpStatus: "502" };
    case "CHANNEL_STRIKE":
      return { strikeType: "CCM007_FORCE_LOGOUT", afterHitCount: 1 };
    case "GHOST_TIMEOUT":
      return { delayMs: 3000, returnHttpStatus: "504" };
    case "FORCE_REJECT":
      return {
        errorCode: "PE000010",
        errorMessage: "混沌演练：强制注入业务拒收码 PE000010",
        rejectMode: "CIM001_REJECT",
      };
    default:
      return {};
  }
}

export function normalizeUiConfig(faultType, rawConfig) {
  const base = defaultConfigFor(faultType);
  if (!rawConfig || typeof rawConfig !== "object") {
    return base;
  }
  const merged = { ...base, ...rawConfig };
  if (Array.isArray(rawConfig.holdMessageCodes)) {
    merged.holdMessageCodes = rawConfig.holdMessageCodes.join(",");
  }
  if (rawConfig.httpStatus != null) {
    merged.httpStatus = String(rawConfig.httpStatus);
  }
  if (rawConfig.returnHttpStatus != null) {
    merged.returnHttpStatus = String(rawConfig.returnHttpStatus);
  }
  return merged;
}

export function buildConfigForFault(faultType, config = {}) {
  switch (faultType) {
    case "DELAY":
      return {
        minDelayMs: Number(config.minDelayMs ?? 1000),
        maxDelayMs: Number(config.maxDelayMs ?? 3000),
      };
    case "REORDER":
      return {
        holdMessageCodes: String(config.holdMessageCodes || "CIM.004.*")
          .split(/[,;\s]+/)
          .map((s) => s.trim())
          .filter(Boolean),
        holdMs: Number(config.holdMs ?? 3000),
      };
    case "DUPLICATE":
      return {
        repeatCount: Number(config.repeatCount ?? 3),
        intervalMs: Number(config.intervalMs ?? 200),
      };
    case "DROP_OR_FAIL":
      return {
        failTimes: Number(config.failTimes ?? 2),
        httpStatus: Number(config.httpStatus ?? 502),
      };
    case "CHANNEL_STRIKE":
      return {
        strikeType: config.strikeType || "CCM007_FORCE_LOGOUT",
        afterHitCount: Number(config.afterHitCount ?? 1),
      };
    case "GHOST_TIMEOUT":
      return {
        delayMs: Number(config.delayMs ?? 3000),
        returnHttpStatus: Number(config.returnHttpStatus ?? 504),
      };
    case "FORCE_REJECT":
      return {
        errorCode: String(config.errorCode || "PE000010").trim(),
        errorMessage: String(config.errorMessage || "").trim(),
        rejectMode: config.rejectMode || "CIM001_REJECT",
      };
    default:
      return {};
  }
}

export function mergeScenariosWithPresets(backendPresets = []) {
  const byCode = new Map(
    (Array.isArray(backendPresets) ? backendPresets : []).map((p) => [p.presetCode, p]),
  );
  return CHAOS_SCENARIOS.map((sc) => {
    const bp = byCode.get(sc.presetCode);
    if (!bp) return sc;
    return {
      ...sc,
      defaultPattern: bp.messageCodePattern || sc.defaultPattern,
      defaultTtl: Number(bp.ttlSeconds || sc.defaultTtl),
      defaultMaxHits: Number(bp.maxHits || sc.defaultMaxHits),
      backendDescription: bp.description || "",
      intensities: {
        ...sc.intensities,
        standard: {
          ...sc.intensities.standard,
          config: normalizeUiConfig(sc.faultType, bp.config || sc.intensities.standard.config),
        },
      },
    };
  });
}

export function findScenarioByFaultType(faultType, scenarios = CHAOS_SCENARIOS) {
  return scenarios.find((s) => s.faultType === faultType) || scenarios[0];
}

export function matchesScenarioQuery(scenario, category = "ALL", keyword = "") {
  if (!scenario) return false;
  if (category && category !== "ALL" && scenario.category !== category) {
    return false;
  }
  const needle = String(keyword || "").trim().toLowerCase();
  if (!needle) return true;
  const compact = needle.replace(/\./g, "");
  const haystack = [
    scenario.name,
    scenario.goal,
    scenario.faultType,
    scenario.direction,
    scenario.defaultPattern,
    scenario.summaryTag,
    scenario.keywords,
    scenario.backendDescription || "",
  ]
    .join(" ")
    .toLowerCase();
  const compactHaystack = haystack.replace(/\./g, "");
  return haystack.includes(needle) || compactHaystack.includes(compact);
}

export function parseMessageTagsFromPattern(pattern) {
  const parts = String(pattern || "*")
    .split(/[,;\s]+/)
    .map((s) => s.trim())
    .filter(Boolean);
  if (parts.length === 0) return ["*"];
  return parts;
}

export function toggleMessageTag(currentPattern, clickedPattern) {
  if (clickedPattern === "*") {
    return "*";
  }
  let parts = parseMessageTagsFromPattern(currentPattern).filter((p) => p !== "*");
  if (parts.includes(clickedPattern)) {
    parts = parts.filter((p) => p !== clickedPattern);
  } else {
    parts.push(clickedPattern);
  }
  return parts.length === 0 ? "*" : parts.join(",");
}

export function describePatternHuman(pattern) {
  const parts = parseMessageTagsFromPattern(pattern);
  if (parts.includes("*")) return "全部报文 (*)";
  return parts
    .map((p) => CHAOS_MESSAGE_TAGS.find((t) => t.pattern === p)?.label || p)
    .join("、");
}

export function describeFaultAction(faultType, config = {}) {
  const cfg = normalizeUiConfig(faultType, config);
  switch (faultType) {
    case "DELAY":
      return `无损随机延迟 ${cfg.minDelayMs}~${cfg.maxDelayMs}ms 后投递`;
    case "REORDER":
      return `扣留 ${cfg.holdMessageCodes || "CIM.004.*"} 延后 ${cfg.holdMs}ms 放行，让后续报文抢先到达`;
    case "DUPLICATE":
      return `同一 MsgId 连续重放 ${cfg.repeatCount} 次（间隔 ${cfg.intervalMs}ms）`;
    case "DROP_OR_FAIL":
      return `前 ${cfg.failTimes} 次模拟 HTTP ${cfg.httpStatus} 失败触发退避重试，随后放行`;
    case "CHANNEL_STRIKE": {
      const strikeLabel =
        cfg.strikeType === "CCM014_FAULT"
          ? "CCM.014 渠道故障广播（置为 FA00）"
          : "CCM.007 强制退出登录（FORCED_OUT）";
      return `第 ${cfg.afterHitCount} 次命中时旁路触发 ${strikeLabel}`;
    }
    case "GHOST_TIMEOUT":
      return `业务真实落库后延迟 ${cfg.delayMs}ms 返回 HTTP ${cfg.returnHttpStatus}`;
    case "FORCE_REJECT":
      return cfg.rejectMode === "HTTP_400"
        ? `协议层直接阻断返回 HTTP 400（错误码 ${cfg.errorCode || "PE000010"}）`
        : `注入错误码 ${cfg.errorCode || "PE000010"} 并下发拒绝回执（CIM.001 / CES.010）`;
    default:
      return "按配置执行混沌故障注入";
  }
}

export function formatDurationHuman(seconds) {
  const safe = Math.max(0, Math.floor(Number(seconds || 0)));
  if (safe >= 60 && safe % 60 === 0) {
    return `${safe / 60} 分钟`;
  }
  return `${safe} 秒`;
}

export function formatRemaining(seconds) {
  const safe = Math.max(0, Math.floor(Number(seconds || 0)));
  if (safe <= 0) return "00:00";
  const m = Math.floor(safe / 60);
  const s = safe % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

export function describeTargetScope({
  targetWorkstationId,
  targetChannelCode,
  targetPackageNo,
  workstations = [],
  channels = [],
}) {
  const parts = [];
  if (targetWorkstationId) {
    const ws = workstations.find((w) => String(w.id) === String(targetWorkstationId));
    parts.push(ws ? `工作站「${ws.devName}」` : `工作站 #${targetWorkstationId}`);
  }
  if (targetChannelCode && String(targetChannelCode).trim()) {
    const code = String(targetChannelCode).trim();
    const ch = channels.find((c) => c.channelCode === code);
    parts.push(ch?.channelName ? `渠道「${ch.channelName}(${code})」` : `渠道 ${code}`);
  }
  if (targetPackageNo && String(targetPackageNo).trim()) {
    const pkg = String(targetPackageNo).trim();
    const shortPkg = pkg.length > 10 ? `…${pkg.slice(-8)}` : pkg;
    parts.push(`票据包 ${shortPkg}`);
  }
  if (parts.length === 0) {
    return {
      ready: false,
      tone: "missing",
      shortLabel: "未锁定靶标",
      blastText: "⚠ 请先在上方锁定至少 1 项隔离靶标（防止影响同环境其他同事）",
    };
  }
  const shortLabel = parts.join(" + ");
  if (targetPackageNo && String(targetPackageNo).trim()) {
    return {
      ready: true,
      tone: "safe",
      shortLabel,
      blastText: `🎯 精准隔离：仅影响${shortLabel}（含拆分子票），其余流量 100% 正常`,
    };
  }
  if (targetWorkstationId) {
    return {
      ready: true,
      tone: "safe",
      shortLabel,
      blastText: `✓ 安全隔离：仅影响${shortLabel}，不波及同环境其他同事`,
    };
  }
  return {
    ready: true,
    tone: "warn",
    shortLabel,
    blastText: `⚠ 渠道级隔离：将影响${shortLabel}的全部联调流量`,
  };
}

export function buildHumanSummary({
  direction,
  faultType,
  config,
  messageCodePattern,
  ttlSeconds,
  maxHits,
  targetLabel,
}) {
  const dirWord = direction === "INBOUND" ? "发出的上行" : "收到的下行";
  const targetWord = targetLabel || "指定靶标";
  const msgWord = describePatternHuman(messageCodePattern);
  const actionWord = describeFaultAction(faultType, config);
  const durWord = formatDurationHuman(ttlSeconds || 300);
  const hitsWord = Number(maxHits || 10);
  return `接下来 ${durWord} 内，对 ${targetWord} ${dirWord}「${msgWord}」，将执行：${actionWord}；累计命中 ${hitsWord} 次或到期后自动熔断恢复。`;
}

export function loadSavedChaosScope() {
  try {
    const raw = window.localStorage.getItem(CHAOS_SCOPE_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object") return null;
    return {
      scopeMode: ["workstation", "channel", "package"].includes(parsed.scopeMode)
        ? parsed.scopeMode
        : "workstation",
      targetWorkstationId: String(parsed.targetWorkstationId || ""),
      targetChannelCode: String(parsed.targetChannelCode || ""),
      targetPackageNo: String(parsed.targetPackageNo || ""),
    };
  } catch {
    return null;
  }
}

export function saveChaosScope(scope) {
  try {
    window.localStorage.setItem(CHAOS_SCOPE_STORAGE_KEY, JSON.stringify(scope));
  } catch {
    // 忽略无痕模式或受限存储异常
  }
}
