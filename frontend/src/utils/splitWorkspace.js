/**
 * 双屏磁吸分屏工作台（Magnetic Split Workspace）纯逻辑与预设配置。
 */

export const SPLIT_MIN_PERCENT = 28;
export const SPLIT_MAX_PERCENT = 72;
export const SPLIT_SNAP_POINTS = [35, 50, 65];
export const SPLIT_SNAP_THRESHOLD = 2.4;
export const SPLIT_MIN_VIEWPORT_WIDTH = 1180;

const RATIO_STORAGE_KEY = "ui-split-workspace-ratio-v1";
const RIGHT_PAGE_STORAGE_KEY = "ui-split-workspace-right-v1";

/**
 * 6 套高频 CPES 联调黄金分屏组合。
 */
export const SPLIT_GOLDEN_PRESETS = [
  {
    id: "init-downlinks",
    label: "业务发起 ＋ 异步下行",
    desc: "左侧发起电票业务，右侧秒盯下行投递与血缘染色",
    left: "business-initiation",
    right: "downlinks",
    ratio: 50,
  },
  {
    id: "init-messages",
    label: "业务发起 ＋ 报文查询",
    desc: "左侧发起业务，右侧实时核验完整上下行报文",
    left: "business-initiation",
    right: "messages",
    ratio: 50,
  },
  {
    id: "trade-bills",
    label: "转贴现 ＋ 票据查询",
    desc: "左侧报价成交，右侧即时查验持票人与质押状态",
    left: "trade-transfer",
    right: "bills",
    ratio: 50,
  },
  {
    id: "messages-downlinks",
    label: "报文查询 ＋ 异步下行",
    desc: "报文流与外部 HTTP 回调投递并排对照排障",
    left: "messages",
    right: "downlinks",
    ratio: 50,
  },
  {
    id: "ccm-messages",
    label: "公共控制 ＋ 报文查询",
    desc: "发 CCM 广播/登录/证书并同步核验响应报文",
    left: "public-control",
    right: "messages",
    ratio: 50,
  },
  {
    id: "factory-bills",
    label: "场景造票 ＋ 票据查询",
    desc: "左侧一键造票，右侧直接检视票样与拆票星图",
    left: "scenario-factory",
    right: "bills",
    ratio: 50,
  },
];

/**
 * 计算磁吸分屏比例：钳制在 [28%, 72%]，靠近 35% / 50% / 65% 时自动磁吸停靠。
 */
export function applyMagneticSplit(
  rawPercent,
  snapPoints = SPLIT_SNAP_POINTS,
  threshold = SPLIT_SNAP_THRESHOLD,
) {
  const num = Number(rawPercent);
  const clamped = Number.isFinite(num)
    ? Math.min(SPLIT_MAX_PERCENT, Math.max(SPLIT_MIN_PERCENT, num))
    : 50;
  for (const point of snapPoints) {
    if (Math.abs(clamped - point) <= threshold) {
      return { percent: point, snappedAt: point };
    }
  }
  return {
    percent: Math.round(clamped * 10) / 10,
    snappedAt: null,
  };
}

/**
 * 根据当前左屏页面推荐最佳互补右屏页面（保证不与左屏重复）。
 */
export function resolveDefaultRightPage(leftPage, validPageIds = []) {
  const preferredMap = {
    "business-initiation": "downlinks",
    "trade-transfer": "bills",
    rediscount: "bills",
    "scenario-factory": "bills",
    "public-control": "messages",
    security: "messages",
    "chaos-studio": "downlinks",
    "load-test": "downlinks",
    messages: "downlinks",
    downlinks: "messages",
    bills: "messages",
    exceptions: "messages",
    "day-end": "reconciliation",
    reconciliation: "day-end",
  };
  const validSet = new Set(validPageIds);
  const preferred = preferredMap[leftPage];
  if (preferred && preferred !== leftPage && (validSet.size === 0 || validSet.has(preferred))) {
    return preferred;
  }
  const fallbacks = ["downlinks", "messages", "bills"];
  for (const candidate of fallbacks) {
    if (candidate !== leftPage && (validSet.size === 0 || validSet.has(candidate))) {
      return candidate;
    }
  }
  return validPageIds.find((id) => id !== leftPage) || "messages";
}

export function readStoredSplitRatio() {
  try {
    const raw = window.localStorage.getItem(RATIO_STORAGE_KEY);
    if (!raw) return 50;
    const { percent } = applyMagneticSplit(Number(raw), [], 0);
    return percent;
  } catch {
    return 50;
  }
}

export function writeStoredSplitRatio(ratio) {
  try {
    window.localStorage.setItem(RATIO_STORAGE_KEY, String(ratio));
  } catch {
    // 忽略隐私模式存储限制
  }
}

export function readStoredRightPage() {
  try {
    return window.localStorage.getItem(RIGHT_PAGE_STORAGE_KEY) || "";
  } catch {
    return "";
  }
}

export function writeStoredRightPage(pageId) {
  try {
    if (pageId) {
      window.localStorage.setItem(RIGHT_PAGE_STORAGE_KEY, pageId);
    }
  } catch {
    // 忽略
  }
}
