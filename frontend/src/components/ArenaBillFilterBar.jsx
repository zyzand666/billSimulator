import { formatAmount } from "../utils/formatters";

export const EMPTY_ARENA_BILL_FILTER = {
  keyword: "",
  billType: "ALL",
  remBucket: "ALL",
  backOnly: false,
  sort: "due_asc",
};

const SORT_LABELS = {
  due_asc: "到期日↑",
  amt_desc: "金额↓",
  amt_asc: "金额↑",
};

const NEXT_SORT = {
  due_asc: "amt_desc",
  amt_desc: "amt_asc",
  amt_asc: "due_asc",
};

function calcRemDays(businessDate, dueDate) {
  if (!businessDate || !dueDate) return null;
  const s = new Date(`${businessDate}T00:00:00Z`);
  const e = new Date(`${dueDate}T00:00:00Z`);
  if (Number.isNaN(s.getTime()) || Number.isNaN(e.getTime())) return null;
  return Math.max(1, Math.round((e - s) / 86400000));
}

/**
 * 按关键字、票种、剩余期限、回头票和排序规则筛选双屏票池。
 */
export function filterArenaBills(bills, filter, businessDate) {
  const f = filter || EMPTY_ARENA_BILL_FILTER;
  const kw = String(f.keyword || "").trim().toLowerCase();

  const filtered = (bills || []).filter((b) => {
    if (f.billType !== "ALL" && b.billType !== f.billType) return false;
    if (f.backOnly && !b.backEndorsed) return false;
    if (f.remBucket !== "ALL") {
      const rem = calcRemDays(businessDate, b.dueDate);
      if (rem == null) return false;
      if (f.remBucket === "LE30" && rem > 30) return false;
      if (f.remBucket === "LE90" && rem > 90) return false;
      if (f.remBucket === "GT90" && rem <= 90) return false;
    }
    if (kw) {
      const hit =
        String(b.packageNo || "").toLowerCase().includes(kw) ||
        String(b.acceptorName || "").toLowerCase().includes(kw) ||
        String(b.drawerName || "").toLowerCase().includes(kw) ||
        String(b.subrange || "").toLowerCase().includes(kw) ||
        String(b.id ?? "").includes(kw);
      if (!hit) return false;
    }
    return true;
  });

  const sorted = [...filtered];
  if (f.sort === "due_asc") {
    sorted.sort((a, b) => String(a.dueDate || "9999-99-99").localeCompare(String(b.dueDate || "9999-99-99")));
  } else if (f.sort === "amt_desc") {
    sorted.sort((a, b) => Number(b.faceAmount || 0) - Number(a.faceAmount || 0));
  } else if (f.sort === "amt_asc") {
    sorted.sort((a, b) => Number(a.faceAmount || 0) - Number(b.faceAmount || 0));
  }
  return sorted;
}

/**
 * 样式 1 统一票池内嵌筛选条（包号/承兑人搜索 + 票种分段 + 剩期分段 + 回头票快筛 + 排序 + 命中统计）。
 */
export function ArenaBillFilterBar({
  idPrefix,
  filter,
  onChange,
  onReset,
  totalCount,
  filteredBills,
}) {
  const f = filter || EMPTY_ARENA_BILL_FILTER;
  const hasActiveFilter = Boolean(
    f.keyword || f.billType !== "ALL" || f.remBucket !== "ALL" || f.backOnly,
  );
  const matchedAmt = (filteredBills || []).reduce(
    (sum, b) => sum + Number(b.faceAmount || 0),
    0,
  );

  return (
    <div className="arena-bill-filter-bar">
      <div className="arena-bill-filter-controls">
        <div className="arena-filter-search-wrap">
          <input
            id={`${idPrefix}-bill-search`}
            className="arena-filter-search mono"
            value={f.keyword}
            onChange={(e) => onChange({ ...f, keyword: e.target.value })}
            placeholder="搜 30 位包号 / 承兑人 / #ID"
            autoComplete="off"
          />
          {f.keyword && (
            <button
              type="button"
              className="arena-filter-clear-x"
              aria-label="清空搜索关键字"
              onClick={() => onChange({ ...f, keyword: "" })}
            >
              ×
            </button>
          )}
        </div>

        <div className="arena-filter-seg" role="radiogroup" aria-label="票据种类筛选">
          {[
            ["ALL", "全部"],
            ["AC01", "银票"],
            ["AC02", "商票"],
          ].map(([key, label]) => (
            <button
              key={key}
              type="button"
              role="radio"
              aria-checked={f.billType === key}
              className={`arena-filter-seg-btn${f.billType === key ? " is-active" : ""}`}
              onClick={() => onChange({ ...f, billType: key })}
            >
              {label}
            </button>
          ))}
        </div>

        <div className="arena-filter-seg" role="radiogroup" aria-label="剩余期限筛选">
          {[
            ["ALL", "不限期"],
            ["LE30", "≤30天"],
            ["LE90", "≤90天"],
            ["GT90", ">90天"],
          ].map(([key, label]) => (
            <button
              key={key}
              type="button"
              role="radio"
              aria-checked={f.remBucket === key}
              className={`arena-filter-seg-btn${f.remBucket === key ? " is-active" : ""}`}
              onClick={() => onChange({ ...f, remBucket: key })}
            >
              {label}
            </button>
          ))}
        </div>

        <button
          type="button"
          className={`arena-filter-chip${f.backOnly ? " is-danger-active" : ""}`}
          onClick={() => onChange({ ...f, backOnly: !f.backOnly })}
        >
          仅回头票
        </button>

        <button
          type="button"
          className="arena-filter-sort-btn"
          title="点击切换票池排序方式"
          onClick={() => onChange({ ...f, sort: NEXT_SORT[f.sort] || "due_asc" })}
        >
          排序：{SORT_LABELS[f.sort] || "到期日↑"}
        </button>
      </div>

      <div className="arena-bill-filter-summary">
        <span className="mono">
          命中 <b>{filteredBills.length}</b> / {totalCount} 张 · 合计{" "}
          <b style={{ color: "#1e5aa8" }}>¥{formatAmount(matchedAmt)}</b>
        </span>
        {hasActiveFilter ? (
          <button type="button" className="arena-filter-reset-link" onClick={onReset}>
            重置筛选
          </button>
        ) : (
          <span>点击票据行即带入下方工单</span>
        )}
      </div>
    </div>
  );
}
