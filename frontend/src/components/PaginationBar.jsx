import { useId } from "react";
import { MESSAGE_PAGE_SIZE_OPTIONS } from "../constants/labels";
import { FilterCombobox } from "./FilterCombobox";

export function PaginationBar({
  total,
  page,
  pageSize,
  onPageChange,
  onPageSizeChange,
  pageSizeOptions = MESSAGE_PAGE_SIZE_OPTIONS,
  hasNext,
  hasPrev,
  totalExact = true,
  anchorMode = false,
  onFirst,
  onPrev,
  onNext,
  onLast,
  children,
  className = "",
}) {
  const selectId = useId();
  const pageCount = Math.max(1, Math.ceil(total / pageSize));
  const rangeStart = total === 0 ? 0 : page * pageSize + 1;
  const rangeEnd = Math.min((page + 1) * pageSize, total);
  const canPrev = typeof hasPrev === "boolean" ? hasPrev : page > 0;
  const canNext = typeof hasNext === "boolean" ? hasNext : page + 1 < pageCount;
  const disableFirst = !anchorMode && !canPrev && page === 0;
  const disableLast = !canNext;
  return (
    <div className={`pagination-bar ${className}`.trim()}>
      <div className="pagination-summary">
        {children ?? (
          <>
            <span>共 {total}{totalExact ? "" : "+"} 条</span>
            <small>
              当前 {rangeStart}-{rangeEnd}
            </small>
          </>
        )}
      </div>
      <div className="pagination-actions">
        <div className="pagination-size">
          <span>每页</span>
          <FilterCombobox
            id={`pagination-size-${selectId.replace(/[^a-zA-Z0-9_-]/g, "")}`}
            ariaLabel="每页条数"
            compact
            includeEmpty={false}
            fieldClassName="pagination-size-combobox"
            value={String(pageSize)}
            onChange={(nextValue) => onPageSizeChange(Number(nextValue))}
            options={pageSizeOptions.map((size) => ({
              value: String(size),
              primary: `${size} 条`,
            }))}
          />
        </div>
        <button
          type="button"
          className="ghost"
          disabled={disableFirst}
          onClick={() => (onFirst ? onFirst() : onPageChange(0))}
        >
          首页
        </button>
        <button
          type="button"
          className="ghost"
          disabled={!canPrev}
          onClick={() => (onPrev ? onPrev() : onPageChange(Math.max(0, page - 1)))}
        >
          上一页
        </button>
        <span className="pagination-current">
          {anchorMode
            ? "锚点视图"
            : !totalExact && !canNext
              ? "末页"
              : `${page + 1} / ${pageCount}${totalExact ? "" : "+"}`}
        </span>
        <button
          type="button"
          className="ghost"
          disabled={!canNext}
          onClick={() =>
            onNext ? onNext() : onPageChange(Math.min(pageCount - 1, page + 1))
          }
        >
          下一页
        </button>
        <button
          type="button"
          className="ghost"
          disabled={disableLast}
          onClick={() => (onLast ? onLast() : onPageChange(pageCount - 1))}
        >
          末页
        </button>
      </div>
    </div>
  );
}
