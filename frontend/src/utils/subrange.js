/**
 * 子票区间展示和查询参数规范化。
 *
 * <p>后端和报文使用 12 位补零格式，页面统一展示为不补零的“起始,截止”；
 * 查询条件允许用户直接输入不补零数字。
 */

export function normalizeSubrangeNumber(value) {
  const text = String(value ?? "").trim();
  if (!text) return "";
  return /^\d+$/.test(text) ? text.replace(/^0+(?=\d)/, "") : text;
}

export function formatSubrange(value) {
  if (value === null || value === undefined || value === "") return "";
  const text = String(value).trim();
  if (!text) return "";
  if (text === "0") return "0,0";
  const parts = text.split(",");
  if (parts.length !== 2) return text;
  return `${normalizeSubrangeNumber(parts[0])},${normalizeSubrangeNumber(parts[1])}`;
}

export function formatBillRange(bill) {
  if (!bill) return "";
  const start = bill.rangeStartNo;
  const end = bill.rangeEndNo;
  if ((start === null || start === undefined) && (end === null || end === undefined)) {
    return "0,0";
  }
  return `${normalizeSubrangeNumber(start ?? 0)},${normalizeSubrangeNumber(end ?? 0)}`;
}

export function subrangeQueryValue(value) {
  const text = String(value ?? "").trim();
  if (!text || !/^\d{1,18}$/.test(text)) return "";
  return normalizeSubrangeNumber(text);
}

/**
 * 把 12 位补零的子票区间解析为数值起止。
 *
 * <p>整包标识 `0`、空值和格式异常都返回 `null`，调用方按“包级报文”处理，
 * 不参与区间比较。
 *
 * @param {string|number|null|undefined} value 原始子票区间，形如 `000000040001,000000045000`。
 * @returns {{start: number, end: number}|null} 解析后的区间；无法解析时返回 `null`。
 */
export function parseSubrangeNumbers(value) {
  const text = String(value ?? "").trim();
  if (!text || text === "0") return null;
  const parts = text.split(",");
  if (parts.length !== 2) return null;
  const start = Number(parts[0]);
  const end = Number(parts[1]);
  if (!Number.isFinite(start) || !Number.isFinite(end)) return null;
  return { start, end };
}

/**
 * 以去前导零的方式展示数值起止区间。
 *
 * @param {{start: number, end: number}|null} range 已解析的区间。
 * @returns {string} 形如 `40001,45000` 的展示文本，空区间显示 `0,0`。
 */
export function formatRangePair(range) {
  if (!range) return "0,0";
  return `${normalizeSubrangeNumber(range.start ?? 0)},${normalizeSubrangeNumber(
    range.end ?? 0,
  )}`;
}
