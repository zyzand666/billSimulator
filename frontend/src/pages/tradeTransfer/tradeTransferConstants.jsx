import { BILL_TYPE_LABELS } from "../../constants/labels";
import { formatAmount } from "../../utils/formatters";
import { formatSubrange } from "../../utils/subrange";


export const TRADE_SCOPE_LABELS = {
  TS01: "全市场 (TS01)",
  TS02: "系统内 (TS02)",
  TS03: "外部市场 (TS03)",
};

export const BUSI_TYPE_LABELS = {
  BT01: "转贴现",
  BT02: "质押式回购",
  BT03: "买断式回购",
  RBT01: "再贴现买断",
  RBT02: "再贴现质押",
};

export const DIRECTION_LABELS = {
  TDD01: "买入",
  TDD02: "卖出",
  CRD01: "逆回购",
  CRD02: "正回购",
};

export const TRADE_TYPE_LABELS = {
  TT01: "询价成交",
  TT02: "匿名点击",
  TT03: "点击成交",
  TT04: "应急成交",
};

export const QUOTE_STATUS_LABELS = {
  SENT: "已发送",
  RECEIVED: "待应答",
  ACCEPTED: "已成交",
  TERMINATED: "已终止",
  PARTIALLY_FILLED: "部分成交",
  FILLED: "全部成交",
  VOIDED: "已撤销",
  CANCELED: "已撤销",
  MATCHED: "已匹配待提票",
  COMPLETED: "已完成",
  MATURED: "已到期",
  FAILED: "失败",
  CLEARING: "清算中",
  DS01: "已成交",
  DS02: "成交失败",
  DS03: "已撮合待提票",
  DS05: "超时终止",
};

export const TENOR_CODE_OPTIONS = [
  { value: "TM001", primary: "1天", secondary: "TM001", label: "TM001 · 1天", days: 1 },
  { value: "TM007", primary: "7天", secondary: "TM007", label: "TM007 · 7天", days: 7 },
  { value: "TM014", primary: "14天", secondary: "TM014", label: "TM014 · 14天", days: 14 },
  { value: "TM030", primary: "30天", secondary: "TM030", label: "TM030 · 30天", days: 30 },
  { value: "TM090", primary: "90天", secondary: "TM090", label: "TM090 · 90天", days: 90 },
  { value: "TM180", primary: "180天", secondary: "TM180", label: "TM180 · 180天", days: 180 },
  { value: "TM270", primary: "270天", secondary: "TM270", label: "TM270 · 270天", days: 270 },
  { value: "TM360", primary: "360天", secondary: "TM360", label: "TM360 · 360天", days: 360 },
];

export const CREDIT_TYPE_OPTIONS = [
  { value: "201", primary: "政策性银行", secondary: "201", label: "201 · 政策性银行" },
  { value: "202", primary: "国有商业银行", secondary: "202", label: "202 · 国有商业银行" },
  { value: "203", primary: "股份制商业银行", secondary: "203", label: "203 · 股份制商业银行" },
  { value: "204", primary: "外资银行", secondary: "204", label: "204 · 外资银行" },
  { value: "205", primary: "城市商业银行", secondary: "205", label: "205 · 城市商业银行" },
  { value: "206", primary: "农商行和农合行", secondary: "206", label: "206 · 农商行和农合行" },
  { value: "207", primary: "村镇银行", secondary: "207", label: "207 · 村镇银行" },
  { value: "208", primary: "农村信用社", secondary: "208", label: "208 · 农村信用社" },
  { value: "301", primary: "财务公司", secondary: "301", label: "301 · 财务公司" },
];

export const BT01_INQUIRY_TENOR_OPTIONS = [
  { value: "TM000", primary: "0天起", secondary: "TM000", label: "TM000 · 0天起" },
  { value: "TM030", primary: "30天", secondary: "TM030", label: "TM030 · 30天" },
  { value: "TM090", primary: "90天", secondary: "TM090", label: "TM090 · 90天" },
  { value: "TM180", primary: "180天", secondary: "TM180", label: "TM180 · 180天" },
  { value: "TM270", primary: "270天", secondary: "TM270", label: "TM270 · 270天" },
  { value: "TM360", primary: "360天", secondary: "TM360", label: "TM360 · 360天" },
];

export const ACTION_CARDS = [
  {
    key: "CES001",
    code: "CES.001.002",
    title: "转贴现对话报价",
    busiType: "BT01",
    badge: "BT01",
    description: "卖方发起转贴现对话报价（TDD02），支持修改（QuoteOp=1）、成交（CES.003）与终止（CES.012）",
  },
  {
    key: "CES004",
    code: "CES.004.002",
    title: "质押式回购对话报价",
    busiType: "BT02",
    badge: "BT02",
    description: "正回购方发起双期质押回购报价（支持单票/票据包），转发 CES.005、成交 CES.006 并置已质押",
  },
  {
    key: "CES007",
    code: "CES.007.002",
    title: "买断式回购对话报价",
    busiType: "BT03",
    badge: "BT03",
    description: "正回购方发起双期双利率买断回购报价，转发 CES.008、成交 CES.009 并过户首期权属",
  },
  {
    key: "INQUIRY",
    code: "CES.013 / 015 / 017",
    title: "意向询价",
    busiType: "BT01",
    badge: "BT01–03",
    description: "发起转贴现、质押式回购或买断式回购意向询价（不锁票），支持全市场/指定发送与修改撤销",
  },
  {
    key: "CES028",
    code: "CES.028.002",
    title: "转贴现点击成交",
    busiType: "BT01",
    badge: "TT03",
    description: "支持卖出（TDD02）/买入（TDD01）双向挂单、点击应答（CES.030）与剩余撤销（CES.031/032）",
  },
  {
    key: "CES033",
    code: "CES.033.002",
    title: "质押式回购匿名点击",
    busiType: "BT02",
    badge: "TT02",
    description: "发起正/逆回购匿名挂单、撮合成交（CES.034）、提交标的票据（CES.035）与未匹配撤销（CES.036）",
  },
];

export function toneForStatus(status) {
  if (["ACCEPTED", "FILLED", "COMPLETED", "MATURED", "DS01"].includes(status)) {
    return "status-completed";
  }
  if (["TERMINATED", "VOIDED", "CANCELED", "FAILED", "DS02", "DS05"].includes(status)) {
    return "status-rejected";
  }
  return "status-pending";
}

export function formatRatePercent(rate) {
  const text = String(rate ?? "").trim();
  if (!text) return "-";
  const num = Number(text);
  return Number.isFinite(num) ? `${(num * 100).toFixed(4).replace(/\.?0+$/, (m) => (m.startsWith(".") ? ".00" : ""))}%` : "-";
}

export function formatRateShort(rate) {
  const text = String(rate ?? "").trim();
  if (!text) return "-";
  const num = Number(text);
  return Number.isFinite(num) ? `${(num * 100).toFixed(2)}%` : "-";
}

export function addDaysStr(dateStr, offsetDays) {
  if (!dateStr) return "";
  const base = new Date(`${dateStr}T00:00:00Z`);
  if (Number.isNaN(base.getTime())) return dateStr;
  base.setUTCDate(base.getUTCDate() + offsetDays);
  return base.toISOString().slice(0, 10);
}

export function yuanToWan(faceAmount) {
  const num = Number(faceAmount);
  if (!Number.isFinite(num) || num <= 0) return "10.00";
  return Math.max(0.01, num / 10000).toFixed(2);
}

export function renderSelectedBillMeta(bill) {
  if (!bill) return null;
  return (
    <div className="initiation-bill-meta">
      <span>
        <b>票据包号</b>
        <span className="mono">{bill.packageNo}</span>
      </span>
      <span>
        <b>子票区间</b>
        <span className="mono">{formatSubrange(bill.subrange)}</span>
      </span>
      <span>
        <b>票面金额</b>
        <span className="mono">¥{formatAmount(bill.faceAmount)}</span>
      </span>
      <span>
        <b>票据种类</b>
        {BILL_TYPE_LABELS[bill.billType] ?? bill.billType ?? "-"}
      </span>
      <span>
        <b>持票机构</b>
        <span className="mono">
          {bill.holderParticipantCode || "-"}
          {bill.holderChannelCode ? `（渠道 ${bill.holderChannelCode}）` : ""}
        </span>
      </span>
      <span>
        <b>票面到期日</b>
        <span className="mono">{bill.dueDate || "-"}</span>
      </span>
      {bill.backEndorsed && (
        <span>
          <b>风控预警</b>
          <span className="arena-back-pill" title={bill.backEndorseLegalNotice || ""}>
            ↺ 回头票 · {bill.backEndorseLabel || "回头背书"}
          </span>
        </span>
      )}
    </div>
  );
}

