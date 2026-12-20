/**
 * 从 CPES 报文原始 XML 中提取金额字段。
 *
 * <p>报文里的金额以带币种属性的叶子元素出现，例如 `<CdAmt Ccy="CNY">100.00</CdAmt>`、
 * `<SetAmt Ccy="CNY">90.00</SetAmt>` 和 `<DsctInt Ccy="CNY">0.01</DsctInt>`。
 * 详情页需要在元数据上方直接展示交易金额，因此这里按报文协议顺序读取：
 * `CdAmt`（票面/业务金额）优先，其次 `TxnAmt`，最后退化为 `SetAmt`（结算金额）。
 * 结算金额与交易金额不同时作为辅助金额单独展示，避免把贴现实收金额误当业务金额。
 */

const TAG_PATTERN = (tag) =>
  new RegExp(
    `<(?:[A-Za-z0-9_]+:)?${tag}\\b([^>]*)>([^<]*)</(?:[A-Za-z0-9_]+:)?${tag}>`,
    "i",
  );

const NUMERIC_AMOUNT = /^-?\d+(?:\.\d+)?$/;

/**
 * 读取单个金额元素。
 *
 * @param {string} xml 原始 XML 字符串。
 * @param {string} tag 金额元素名，例如 `CdAmt`。
 * @returns {{value: number, currency: string}|null} 金额和币种；不存在或非法时返回 `null`。
 */
function readMoney(xml, tag) {
  const match = TAG_PATTERN(tag).exec(xml);
  if (!match) return null;
  const raw = String(match[2] ?? "").trim();
  if (!NUMERIC_AMOUNT.test(raw)) return null;
  const value = Number(raw);
  if (!Number.isFinite(value)) return null;
  const currency = /Ccy="([A-Za-z]{3})"/.exec(match[1] ?? "")?.[1];
  return { value, currency: (currency ?? "CNY").toUpperCase() };
}

function sameMoney(left, right) {
  return (
    left.currency === right.currency && Math.abs(left.value - right.value) < 1e-9
  );
}

/**
 * 提取报文详情页需要展示的金额集合。
 *
 * @param {string|null|undefined} rawXml 报文原始 XML。
 * @returns {{transactionAmount: {value: number, currency: string}, secondary: Array<{key: string, label: string, money: {value: number, currency: string}}>}|null}
 *   交易金额与辅助金额；报文不含金额时返回 `null`。
 */
export function extractMessageAmounts(rawXml) {
  const xml = String(rawXml ?? "");
  if (!xml) return null;
  const draftAmount = readMoney(xml, "CdAmt");
  const transactionAmountTag = readMoney(xml, "TxnAmt");
  const settlementAmount = readMoney(xml, "SetAmt");
  const discountInterest = readMoney(xml, "DsctInt");
  const transactionAmount =
    draftAmount ?? transactionAmountTag ?? settlementAmount;
  if (!transactionAmount) return null;

  const secondary = [];
  if (settlementAmount && !sameMoney(settlementAmount, transactionAmount)) {
    secondary.push({
      key: "settlementAmount",
      label: "结算金额",
      money: settlementAmount,
    });
  }
  if (discountInterest) {
    secondary.push({
      key: "discountInterest",
      label: "贴现利息",
      money: discountInterest,
    });
  }
  return { transactionAmount, secondary };
}
