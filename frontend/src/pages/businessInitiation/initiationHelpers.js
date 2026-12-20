import { STATUS_LABELS } from "../../constants/labels";
import { formatSubrange } from "../../utils/subrange";

export const INITIATION_STATUS_LABELS = {
  ...STATUS_LABELS,
  PENDING: "待处理",
  WAITING: "等待应答",
  SKIPPED: "已跳过",
};

export function initiationStatusLabel(status) {
  return INITIATION_STATUS_LABELS[status] ?? status ?? "-";
}

export function appendSubrangeParams(params, subrange) {
  const parts = String(subrange ?? "")
    .split(/[,-]/)
    .map((v) => v.trim())
    .filter((v) => /^\d+$/.test(v));
  if (parts.length === 2) {
    params.set("subrangeStart", parts[0]);
    params.set("subrangeEnd", parts[1]);
  }
}

export const SPLIT_BUSINESSES = ["ENDORSEMENT", "DISCOUNT", "PLEDGE", "PLEDGE_RELEASE"];
export const DISCOUNT_YEAR_DAYS = 360;

export const INITIATION_FAVORITES_KEY = "bill-sim-initiation-favorites-v1";
export const INITIATION_COLLAPSED_KEY = "bill-sim-initiation-collapsed-v1";
export const INITIATION_ONLY_ELIGIBLE_KEY = "bill-sim-initiation-only-eligible-v1";
export const DEFAULT_FAVORITE_CODES = [
  "THREE_IN_ONE",
  "ENDORSEMENT",
  "DISCOUNT",
  "PROMPT_PAYMENT",
];

export const INITIATION_GROUPS = [
  {
    id: "issue",
    order: "01",
    name: "出票与签发",
    shortHint: "源头签发",
    desc: "新票登记、提示承兑、提示收票与快捷三合一",
    codes: ["THREE_IN_ONE", "ISSUE", "ACCEPTANCE", "COLLECTION"],
  },
  {
    id: "circulate",
    order: "02",
    name: "流通与融资",
    shortHint: "活跃流转",
    desc: "背书转让、买断贴现、质押解质押与标记管理",
    codes: [
      "ENDORSEMENT",
      "DISCOUNT",
      "PLEDGE",
      "PLEDGE_RELEASE",
      "TRANSFERABILITY_REVOKE",
    ],
  },
  {
    id: "settle",
    order: "03",
    name: "到期与清偿",
    shortHint: "资金结清",
    desc: "到期提示付款、主动付款、追索通知与同意清偿",
    codes: [
      "PROMPT_PAYMENT",
      "ACTIVE_PAYMENT",
      "RECOURSE_NOTICE",
      "RECOURSE_SETTLEMENT",
    ],
  },
  {
    id: "control",
    order: "04",
    name: "撤销与风控",
    shortHint: "异常处置",
    desc: "未收票撤票、待签收业务撤销与司法冻结解冻",
    codes: ["BILL_WITHDRAW", "GENERAL_CANCEL", "BILL_FREEZE"],
  },
];

export const INITIATION_GROUP_BY_CODE = Object.fromEntries(
  INITIATION_GROUPS.flatMap((group) => group.codes.map((code) => [code, group.id])),
);

export function loadStoredJson(key, fallback) {
  try {
    const raw = window.localStorage.getItem(key);
    return raw ? JSON.parse(raw) : fallback;
  } catch {
    return fallback;
  }
}

export function saveStoredJson(key, value) {
  try {
    window.localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // 忽略无痕模式或受限存储异常
  }
}

export function shortMessageBadge(definition) {
  if (!definition) return "";
  if (definition.code === "THREE_IN_ONE") return "NES.001→003";
  return definition.messageCode ?? "";
}

export function isDefinitionEligible(definition) {
  if (!definition) return false;
  if (!definition.requiresBill) return true;
  if (typeof definition.eligibleBillCount !== "number") return true;
  return definition.eligibleBillCount > 0;
}

export function matchesSearchKeyword(definition, keyword) {
  const needle = String(keyword ?? "").trim().toLowerCase();
  if (!needle) return true;
  const compactNeedle = needle.replace(/\./g, "");
  const msg = String(definition.messageCode ?? "").toLowerCase();
  const compactMsg = msg.replace(/\./g, "");
  const name = String(definition.name ?? "").toLowerCase();
  const desc = String(definition.description ?? "").toLowerCase();
  const code = String(definition.code ?? "").toLowerCase();
  return (
    name.includes(needle) ||
    msg.includes(needle) ||
    compactMsg.includes(compactNeedle) ||
    desc.includes(needle) ||
    code.includes(needle)
  );
}

export const BUSINESS_FLOW_LINKS = {
  THREE_IN_ONE: "NES.001",
  ISSUE: "NES.001",
  ACCEPTANCE: "NES.002",
  COLLECTION: "NES.003",
  ENDORSEMENT: "NES.006",
  DISCOUNT: "NES.007",
  PLEDGE: "NES.009",
  PLEDGE_RELEASE: "NES.010",
  PROMPT_PAYMENT: "NES.011",
  RECOURSE_NOTICE: "NES.012",
  RECOURSE_SETTLEMENT: "NES.013",
  BILL_WITHDRAW: "NES.014",
  TRANSFERABILITY_REVOKE: "NES.015",
  ACTIVE_PAYMENT: "NES.016",
  GENERAL_CANCEL: "CIM.002",
  BILL_FREEZE: "CIM.023",
};

export const NEXT_STEP_SUGGESTIONS = {
  ISSUE: ["ACCEPTANCE", "BILL_WITHDRAW"],
  THREE_IN_ONE: ["ENDORSEMENT", "DISCOUNT", "PLEDGE", "PROMPT_PAYMENT"],
  ACCEPTANCE: ["COLLECTION", "BILL_WITHDRAW"],
  COLLECTION: ["ENDORSEMENT", "DISCOUNT", "PLEDGE", "PROMPT_PAYMENT"],
  ENDORSEMENT: ["ENDORSEMENT", "DISCOUNT", "PLEDGE", "PROMPT_PAYMENT"],
  PLEDGE: ["PLEDGE_RELEASE"],
  PLEDGE_RELEASE: ["ENDORSEMENT", "DISCOUNT", "PROMPT_PAYMENT"],
  TRANSFERABILITY_REVOKE: ["ENDORSEMENT", "DISCOUNT"],
  PROMPT_PAYMENT: ["RECOURSE_NOTICE", "ACTIVE_PAYMENT"],
  RECOURSE_NOTICE: ["RECOURSE_SETTLEMENT", "GENERAL_CANCEL"],
  BILL_FREEZE: ["BILL_FREEZE"],
};

export const RECEIVER_BECOMES_NEXT_INITIATOR = new Set([
  "THREE_IN_ONE",
  "COLLECTION",
  "ENDORSEMENT",
  "PLEDGE",
  "PLEDGE_RELEASE",
]);

export const formatDateInput = (date) => {
  const pad = (value) => String(value).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(
    date.getDate(),
  )}`;
};

export function parseIsoDate(dateText) {
  if (!dateText) return null;
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(dateText).trim());
  if (!match) return null;
  const parsed = new Date(`${match[1]}-${match[2]}-${match[3]}T12:00:00`);
  return Number.isNaN(parsed.getTime()) ? null : parsed;
}

export const plusMonths = (months, baseDate) => {
  const date = parseIsoDate(baseDate);
  if (!date) return "";
  const year = date.getFullYear();
  const monthIndex = date.getMonth() + months;
  const targetYear = year + Math.floor(monthIndex / 12);
  const targetMonth = ((monthIndex % 12) + 12) % 12;
  const lastDay = new Date(targetYear, targetMonth + 1, 0).getDate();
  const clampedDay = Math.min(date.getDate(), lastDay);
  return formatDateInput(new Date(targetYear, targetMonth, clampedDay));
};

export function billOptionKey(bill) {
  if (!bill) return "";
  return bill.originalMessageId
    ? `${bill.id}::${bill.originalMessageId}`
    : String(bill.id);
}

export function isBillSplittable(bill) {
  if (!bill) return true;
  if (bill.splitFlag === 0 || bill.splitFlag === false) return false;
  const range = String(bill.availableSubrange ?? bill.subrange ?? "").trim();
  return range !== "0" && range !== "0,0";
}

export function shiftDays(days, baseDateText) {
  const date = parseIsoDate(baseDateText) ?? new Date();
  date.setDate(date.getDate() + days);
  return formatDateInput(date);
}

export function diffDays(startIso, endIso) {
  const start = parseIsoDate(startIso);
  const end = parseIsoDate(endIso);
  if (!start || !end) return null;
  return Math.round((end.getTime() - start.getTime()) / (24 * 60 * 60 * 1000));
}

export function extractPackageNo(text) {
  const match = /\b(\d{30})\b/.exec(String(text ?? ""));
  return match ? match[1] : "";
}

export function messageSortOrder(definition) {
  if (!definition) return 9999;
  if (definition.code === "THREE_IN_ONE") return -1;
  const code = String(definition.messageCode ?? "");
  const nesMatch = /NES\.(\d+)/.exec(code);
  if (nesMatch) return Number(nesMatch[1]);
  const cimMatch = /CIM\.(\d+)/.exec(code);
  if (cimMatch) return 100 + Number(cimMatch[1]);
  return 999;
}

export function computeSplitPreview(bill, dealAmountText) {
  if (!bill) return null;
  const maxAmt = Number(bill.availableAmount ?? bill.faceAmount);
  const dealAmt = Number(dealAmountText);
  if (!Number.isFinite(maxAmt) || maxAmt <= 0) return null;
  if (!Number.isFinite(dealAmt) || dealAmt <= 0 || dealAmt > maxAmt) {
    return null;
  }
  const std = Number(bill.standardAmount ?? 0.01) || 0.01;
  const remainingAmt = Math.max(0, Math.round((maxAmt - dealAmt) * 100) / 100);
  const isFull = remainingAmt === 0;
  let slicedSubrange = "";
  const rangeText = String(bill.availableSubrange ?? bill.subrange ?? "");
  const rangeMatch = /^(\d{12}),(\d{12})$/.exec(rangeText.trim());
  if (rangeMatch) {
    const startNo = Number(rangeMatch[1]);
    const units = Math.round(dealAmt / std);
    if (units > 0) {
      const endNo = startNo + units - 1;
      slicedSubrange = `${String(startNo).padStart(12, "0")},${String(endNo).padStart(12, "0")}`;
    }
  }
  return {
    isFull,
    dealAmt,
    remainingAmt,
    slicedSubrange,
  };
}

export function computeDiscountPreview(bill, dealAmountText, rateText, businessBaseDate) {
  if (!bill || !businessBaseDate) return null;
  if (String(rateText ?? "").trim() === "") return null;
  const amount = Number(dealAmountText || bill.availableAmount || bill.faceAmount);
  const rate = Number(rateText);
  if (!Number.isFinite(amount) || amount <= 0) return null;
  if (!Number.isFinite(rate) || rate < 0 || rate >= 1) return null;
  const rawDays = bill.dueDate ? diffDays(businessBaseDate, bill.dueDate) : null;
  const days = rawDays === null ? 1 : Math.max(1, rawDays);
  const interest = Math.round(((amount * rate * days) / DISCOUNT_YEAR_DAYS) * 100) / 100;
  const settlement = Math.max(0, Math.round((amount - interest) * 100) / 100);
  return {
    days,
    dueDate: bill.dueDate || "",
    interest,
    settlement,
  };
}

export const accountKey = (account) =>
  account ? `${account.channelCode}|${account.participantCode}` : "";

// 两行式下拉：第一行只要账户名称（displayName 里已带渠道·参与者），第二行给渠道/参与者代码与可发起张数。
export const accountOption = (account) => ({
  value: accountKey(account),
  primary:
    String(account.displayName ?? "").split(" / ")[0] || account.channelCode,
  secondary: `${account.channelCode} · ${account.participantCode}${
    account.internal ? " · 内部模拟" : ""
  }${
    typeof account.eligibleBillCount === "number"
      ? ` · 可发起 ${account.eligibleBillCount} 张`
      : ""
  }`,
});

export const statusClass = (status) => {
  if (["COMPLETED", "SUCCESS"].includes(status)) return "ok";
  if (["REJECTED", "FAILED"].includes(status)) return "danger";
  return "pending";
};

export const INITIATION_PREF_KEY = "bill-sim-initiation-prefs";

export function loadInitiationPrefs() {
  try {
    return JSON.parse(window.sessionStorage.getItem(INITIATION_PREF_KEY) || "{}");
  } catch {
    return {};
  }
}

export function saveInitiationPrefs(prefs) {
  try {
    window.sessionStorage.setItem(INITIATION_PREF_KEY, JSON.stringify(prefs));
  } catch {
    // 忽略无痕模式存储限制
  }
}

