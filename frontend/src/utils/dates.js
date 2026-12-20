/**
 * 日期与计息天数公共工具（收敛原本在转贴现/再贴现/主体/安全页重复实现的日期函数）。
 */

/**
 * 计算两个 YYYY-MM-DD 日期字符串之间的自然日差（end - start），
 * 缺省按 CPES 计息口径保底返回 >= 1 天；非法或缺失日期返回 null。
 */
export function daysBetween(startDate, endDate, minDays = 1) {
  if (!startDate || !endDate) return null;
  const start = new Date(`${String(startDate).slice(0, 10)}T00:00:00Z`);
  const end = new Date(`${String(endDate).slice(0, 10)}T00:00:00Z`);
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime())) return null;
  return Math.max(minDays, Math.round((end.getTime() - start.getTime()) / 86400000));
}

/**
 * 格式化日期字符串为 YYYY-MM-DD（支持 ISO 时间戳或 8 位紧凑日期）。
 */
export function formatDateValue(value, emptyFallback = "-") {
  if (value === null || value === undefined) return emptyFallback;
  const text = String(value).trim();
  if (!text) return emptyFallback;
  if (/^\d{8}$/.test(text)) {
    return `${text.slice(0, 4)}-${text.slice(4, 6)}-${text.slice(6, 8)}`;
  }
  if (/^\d{4}-\d{2}-\d{2}/.test(text)) {
    return text.slice(0, 10);
  }
  const date = new Date(text);
  if (Number.isNaN(date.getTime())) return text;
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}
