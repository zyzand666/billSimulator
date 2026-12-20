/**
 * 主查询表单中的子票区间范围输入。
 *
 * <p>两个输入框分别绑定子票区间的起始序号下限和截止序号上限：输入框前缀 `≥`、`≤`
 * 直接表达比较方向，标签上的“含边界”说明端点有效，输入框下方实时回显当前生效的
 * 区间条件，避免用户误解为“区间相交”查询。
 * <p>输入值允许省略前导零；留空表示该方向不限制。
 */
import { useState } from "react";

function isSubrangeReversed(start, end) {
  if (!start || !end) return false;
  if (!/^\d+$/.test(start) || !/^\d+$/.test(end)) return false;
  try {
    return BigInt(start) > BigInt(end);
  } catch {
    return Number(start) > Number(end);
  }
}

export function SubrangeRangeFields({
  idPrefix,
  filters,
  onChange,
  label = "子票区间",
}) {
  const [truncatedHint, setTruncatedHint] = useState(false);
  const start = String(filters.subrangeStart ?? "").trim();
  const end = String(filters.subrangeEnd ?? "").trim();
  const sanitizeDigits = (raw) => {
    const digits = String(raw ?? "").replace(/\D+/g, "");
    if (digits.length > 18) {
      setTruncatedHint(true);
    } else {
      setTruncatedHint(false);
    }
    return digits.slice(0, 18);
  };
  const applyRangeInput = (raw, targetField) => {
    if (/[,，\-～~]/.test(raw)) {
      const parts = raw.split(/[,，\-～~]+/).map(sanitizeDigits);
      if (parts[0]) onChange("subrangeStart", parts[0]);
      if (parts[1]) onChange("subrangeEnd", parts[1]);
      return;
    }
    onChange(targetField, sanitizeDigits(raw));
  };
  const handleStartChange = (event) => {
    applyRangeInput(event.target.value, "subrangeStart");
  };
  const handleEndChange = (event) => {
    applyRangeInput(event.target.value, "subrangeEnd");
  };
  const reversed = isSubrangeReversed(start, end);
  return (
    <div className="filter-field subrange-filter-field">
      <span className="subrange-label">
        <span>{label}</span>
        <small
          className="subrange-scope"
          title="只返回子票区间起始号大于等于起点号、截止号小于等于终点号的记录，起止端点均包含"
        >
          含边界
        </small>
      </span>
      <div className="subrange-range" role="group" aria-label="子票区间范围">
        <label
          className="subrange-input"
          htmlFor={`${idPrefix}-subrange-start`}
          title="子票区间起始号必须大于等于该值，留空表示不限"
        >
          <span className="subrange-affix" aria-hidden="true">
            ≥
          </span>
          <input
            id={`${idPrefix}-subrange-start`}
            className="mono"
            aria-label="子票区间起始号下限（大于等于）"
            aria-invalid={reversed || undefined}
            value={filters.subrangeStart ?? ""}
            onChange={handleStartChange}
            placeholder="起点号"
            autoComplete="off"
            inputMode="numeric"
          />
        </label>
        <span className="subrange-range-separator" aria-hidden="true">
          ～
        </span>
        <label
          className="subrange-input"
          htmlFor={`${idPrefix}-subrange-end`}
          title="子票区间截止号必须小于等于该值，留空表示不限"
        >
          <span className="subrange-affix" aria-hidden="true">
            ≤
          </span>
          <input
            id={`${idPrefix}-subrange-end`}
            className="mono"
            aria-label="子票区间截止号上限（小于等于）"
            aria-invalid={reversed || undefined}
            value={filters.subrangeEnd ?? ""}
            onChange={handleEndChange}
            placeholder="终点号"
            autoComplete="off"
            inputMode="numeric"
          />
        </label>
      </div>
      <span
        className={`subrange-clause${reversed ? " is-warn" : ""}`}
        role={reversed ? "alert" : undefined}
        title="查询口径：区间起 ≥ 起点号，区间止 ≤ 终点号，两个端点都包含在内"
      >
        {reversed
          ? "起点号大于终点号，请核对子票区间范围"
          : truncatedHint
            ? "超过 18 位数字已自动截断至前 18 位"
            : `区间起 ≥ ${start || "起点号"} · 区间止 ≤ ${end || "终点号"}`}
      </span>
    </div>
  );
}
