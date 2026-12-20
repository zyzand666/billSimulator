import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { createPortal } from "react-dom";

const WEEKDAYS = ["一", "二", "三", "四", "五", "六", "日"];
const MONTHS = [
  "1月",
  "2月",
  "3月",
  "4月",
  "5月",
  "6月",
  "7月",
  "8月",
  "9月",
  "10月",
  "11月",
  "12月",
];

const BusinessDateContext = createContext({
  businessDate: "",
  actualDate: "",
});

/**
 * 提供全局票交所当前业务日与自然日，供任意页面的 DatePicker 自动高亮业务日并提供快捷选择。
 *
 * @param {{ businessDate?: string, actualDate?: string, children: import("react").ReactNode }} props 组件属性。
 */
export function BusinessDateProvider({ businessDate, actualDate, children }) {
  const ctx = useMemo(
    () => ({
      businessDate: businessDate || "",
      actualDate: actualDate || "",
    }),
    [businessDate, actualDate],
  );
  return (
    <BusinessDateContext.Provider value={ctx}>
      {children}
    </BusinessDateContext.Provider>
  );
}

/**
 * 读取全局票交所业务日期与自然日上下文。
 */
export function useBusinessDate() {
  return useContext(BusinessDateContext);
}

function parseIsoDate(value) {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    return null;
  }
  const [y, m, d] = value.split("-").map(Number);
  const date = new Date(y, m - 1, d);
  if (
    date.getFullYear() !== y ||
    date.getMonth() !== m - 1 ||
    date.getDate() !== d
  ) {
    return null;
  }
  return date;
}

function formatIsoDate(date) {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, "0");
  const d = String(date.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

function localTodayIso() {
  return formatIsoDate(new Date());
}

function buildCalendarCells(year, monthIndex, businessDate) {
  const firstOfMonth = new Date(year, monthIndex, 1);
  const startOffset = (firstOfMonth.getDay() + 6) % 7;
  const cells = [];
  for (let i = 0; i < 42; i += 1) {
    const date = new Date(year, monthIndex, 1 - startOffset + i);
    const iso = formatIsoDate(date);
    const dow = date.getDay();
    cells.push({
      iso,
      day: date.getDate(),
      inMonth: date.getMonth() === monthIndex,
      isWeekend: dow === 0 || dow === 6,
      isBusinessDate: Boolean(businessDate) && iso === businessDate,
    });
  }
  return cells;
}

/**
 * 方案 A（金融清透标准版）统一日期选择控件。
 *
 * <p>点击输入框任意区域即在 Portal 浮层中展开自定义日历，自动避让视口边界，
 * 标示当前票交所业务日蓝点并提供「票交所业务日 / 自然今日 / 清空」快捷操作与月份直选。
 */
export function DatePicker({
  id,
  value = "",
  onChange,
  placeholder = "请选择日期",
  disabled = false,
  required = false,
  clearable,
  variant = "default",
  showBusinessBadge,
  ariaLabel,
  className = "",
}) {
  const { businessDate, actualDate } = useContext(BusinessDateContext);
  const todayIso = actualDate || localTodayIso();
  const effectiveClearable = clearable ?? (!required && variant !== "inline");
  const effectiveShowBadge =
    showBusinessBadge ?? (variant !== "inline");

  const normalizedValue = typeof value === "string" ? value.trim() : "";
  const isBusinessSelected =
    Boolean(businessDate) && normalizedValue === businessDate;

  const anchorDate = useMemo(() => {
    return (
      parseIsoDate(normalizedValue) ||
      parseIsoDate(businessDate) ||
      parseIsoDate(todayIso) ||
      new Date()
    );
  }, [normalizedValue, businessDate, todayIso]);

  const [open, setOpen] = useState(false);
  const [monthMode, setMonthMode] = useState(false);
  const [viewYear, setViewYear] = useState(anchorDate.getFullYear());
  const [viewMonth, setViewMonth] = useState(anchorDate.getMonth());
  const [position, setPosition] = useState({ top: 0, left: 0, placedTop: false });

  const triggerRef = useRef(null);
  const popoverRef = useRef(null);

  const updatePosition = useCallback(() => {
    const trigger = triggerRef.current;
    if (!trigger) {
      return;
    }
    const rect = trigger.getBoundingClientRect();
    const scrollHost = trigger.closest(
      ".form-dialog-body, .dialog-card, .side-drawer-body",
    );
    if (scrollHost) {
      const hostRect = scrollHost.getBoundingClientRect();
      if (rect.bottom < hostRect.top || rect.top > hostRect.bottom) {
        setOpen(false);
        return;
      }
    }
    const popWidth = 282;
    const popHeight = 336;
    const margin = 8;
    const spaceBelow = window.innerHeight - rect.bottom;
    const placedTop = spaceBelow < popHeight && rect.top > popHeight;
    const top = placedTop
      ? Math.max(margin, rect.top - popHeight - 6)
      : Math.min(window.innerHeight - popHeight - margin, rect.bottom + 6);
    const left = Math.max(
      margin,
      Math.min(rect.left, window.innerWidth - popWidth - margin),
    );
    setPosition({ top, left, placedTop });
  }, []);

  const openPicker = useCallback(() => {
    if (disabled) {
      return;
    }
    setViewYear(anchorDate.getFullYear());
    setViewMonth(anchorDate.getMonth());
    setMonthMode(false);
    setOpen(true);
  }, [disabled, anchorDate]);

  useLayoutEffect(() => {
    if (!open) {
      return;
    }
    updatePosition();
  }, [open, updatePosition]);

  useEffect(() => {
    if (!open) {
      return undefined;
    }
    const handlePointerDown = (event) => {
      const target = event.target;
      if (
        triggerRef.current?.contains(target) ||
        popoverRef.current?.contains(target)
      ) {
        return;
      }
      setOpen(false);
    };
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        event.preventDefault();
        event.stopPropagation();
        setOpen(false);
        triggerRef.current?.focus();
      }
    };
    const handleReposition = () => updatePosition();

    document.addEventListener("mousedown", handlePointerDown, true);
    window.addEventListener("keydown", handleKeyDown, true);
    window.addEventListener("resize", handleReposition);
    window.addEventListener("scroll", handleReposition, true);
    return () => {
      document.removeEventListener("mousedown", handlePointerDown, true);
      window.removeEventListener("keydown", handleKeyDown, true);
      window.removeEventListener("resize", handleReposition);
      window.removeEventListener("scroll", handleReposition, true);
    };
  }, [open, updatePosition]);

  const emitChange = (nextValue) => {
    if (onChange) {
      onChange(nextValue);
    }
  };

  const handleSelectDate = (iso) => {
    emitChange(iso);
    setOpen(false);
  };

  const handleClear = (event) => {
    event.preventDefault();
    event.stopPropagation();
    emitChange("");
    setOpen(false);
  };

  const shiftMonth = (delta) => {
    let nextMonth = viewMonth + delta;
    let nextYear = viewYear;
    if (nextMonth < 0) {
      nextMonth = 11;
      nextYear -= 1;
    } else if (nextMonth > 11) {
      nextMonth = 0;
      nextYear += 1;
    }
    setViewYear(nextYear);
    setViewMonth(nextMonth);
  };

  const cells = useMemo(
    () => buildCalendarCells(viewYear, viewMonth, businessDate),
    [viewYear, viewMonth, businessDate],
  );

  const rootClass = [
    "dp-root",
    variant === "inline" ? "is-inline" : "",
    open ? "is-open" : "",
    disabled ? "is-disabled" : "",
    className,
  ]
    .filter(Boolean)
    .join(" ");

  return (
    <span className={rootClass}>
      {required && (
        <input
          type="text"
          className="dp-native-validity"
          tabIndex={-1}
          aria-hidden="true"
          required
          value={normalizedValue}
          onChange={() => {}}
        />
      )}
      <button
        ref={triggerRef}
        id={id}
        type="button"
        className={`dp-trigger${open ? " is-open" : ""}${
          normalizedValue ? " has-value" : ""
        }`}
        disabled={disabled}
        aria-label={ariaLabel}
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={(event) => {
          event.preventDefault();
          if (open) {
            setOpen(false);
          } else {
            openPicker();
          }
        }}
        onKeyDown={(event) => {
          if (event.key === "ArrowDown" && !open) {
            event.preventDefault();
            openPicker();
          }
        }}
      >
        <span className="dp-trigger-main">
          <span className="dp-icon" aria-hidden="true">
            <svg
              width="14"
              height="14"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
              strokeLinecap="round"
              strokeLinejoin="round"
            >
              <rect x="3" y="4" width="18" height="18" rx="3" />
              <line x1="16" y1="2" x2="16" y2="6" />
              <line x1="8" y1="2" x2="8" y2="6" />
              <line x1="3" y1="10" x2="21" y2="10" />
            </svg>
          </span>
          <span className="dp-value">
            {normalizedValue || placeholder}
          </span>
          {effectiveShowBadge && isBusinessSelected && (
            <span className="dp-biz-pill">业务日</span>
          )}
        </span>
        {effectiveClearable && normalizedValue && !disabled ? (
          <span
            role="button"
            tabIndex={-1}
            className="dp-clear"
            title="清空日期"
            aria-label="清空日期"
            onClick={handleClear}
          >
            ×
          </span>
        ) : (
          variant !== "inline" && (
            <span className="dp-caret" aria-hidden="true">
              <svg
                width="12"
                height="12"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="2.2"
                strokeLinecap="round"
                strokeLinejoin="round"
              >
                <polyline points="6 9 12 15 18 9" />
              </svg>
            </span>
          )
        )}
      </button>

      {open &&
        typeof document !== "undefined" &&
        createPortal(
          <div
            ref={popoverRef}
            className={`dp-popover${position.placedTop ? " is-top" : ""}`}
            role="dialog"
            data-popup-layer="true"
            aria-label={ariaLabel || "选择日期"}
            style={{ top: `${position.top}px`, left: `${position.left}px` }}
            onClick={(event) => event.stopPropagation()}
          >
            <div className="dp-header">
              <div className="dp-nav-group">
                <button
                  type="button"
                  className="dp-nav-btn"
                  title="上一年"
                  aria-label="上一年"
                  onClick={() => setViewYear((y) => y - 1)}
                >
                  «
                </button>
                {!monthMode && (
                  <button
                    type="button"
                    className="dp-nav-btn"
                    title="上一月"
                    aria-label="上一月"
                    onClick={() => shiftMonth(-1)}
                  >
                    ‹
                  </button>
                )}
              </div>

              <button
                type="button"
                className="dp-title-btn"
                title={monthMode ? "返回日期网格" : "快速选择月份"}
                onClick={() => setMonthMode((prev) => !prev)}
              >
                {monthMode
                  ? `${viewYear}年`
                  : `${viewYear}年 ${viewMonth + 1}月`}
              </button>

              <div className="dp-nav-group">
                {!monthMode && (
                  <button
                    type="button"
                    className="dp-nav-btn"
                    title="下一月"
                    aria-label="下一月"
                    onClick={() => shiftMonth(1)}
                  >
                    ›
                  </button>
                )}
                <button
                  type="button"
                  className="dp-nav-btn"
                  title="下一年"
                  aria-label="下一年"
                  onClick={() => setViewYear((y) => y + 1)}
                >
                  »
                </button>
              </div>
            </div>

            {monthMode ? (
              <div className="dp-month-grid">
                {MONTHS.map((label, index) => (
                  <button
                    key={label}
                    type="button"
                    className={`dp-month-cell${
                      index === viewMonth ? " is-selected" : ""
                    }`}
                    onClick={() => {
                      setViewMonth(index);
                      setMonthMode(false);
                    }}
                  >
                    {label}
                  </button>
                ))}
              </div>
            ) : (
              <>
                <div className="dp-weekdays">
                  {WEEKDAYS.map((dayLabel, idx) => (
                    <span
                      key={dayLabel}
                      className={idx >= 5 ? "is-weekend" : ""}
                    >
                      {dayLabel}
                    </span>
                  ))}
                </div>
                <div className="dp-days">
                  {cells.map((cell) => {
                    const isSelected = normalizedValue === cell.iso;
                    const cellClass = [
                      "dp-day",
                      !cell.inMonth ? "is-muted" : "",
                      cell.inMonth && cell.isWeekend ? "is-weekend" : "",
                      isSelected ? "is-selected" : "",
                      cell.isBusinessDate ? "is-biz" : "",
                    ]
                      .filter(Boolean)
                      .join(" ");
                    return (
                      <button
                        key={cell.iso}
                        type="button"
                        className={cellClass}
                        title={
                          cell.isBusinessDate
                            ? `${cell.iso}（票交所当前业务日）`
                            : cell.iso
                        }
                        onClick={() => handleSelectDate(cell.iso)}
                      >
                        <span>{cell.day}</span>
                        {cell.isBusinessDate && <i className="dp-biz-dot" />}
                      </button>
                    );
                  })}
                </div>
              </>
            )}

            <div className="dp-footer">
              {businessDate ? (
                <button
                  type="button"
                  className="dp-quick-primary"
                  onClick={() => handleSelectDate(businessDate)}
                >
                  票交所业务日
                </button>
              ) : (
                <span />
              )}
              <div className="dp-footer-actions">
                <button
                  type="button"
                  className="dp-quick-link"
                  onClick={() => handleSelectDate(todayIso)}
                >
                  自然今日
                </button>
                {effectiveClearable && (
                  <button
                    type="button"
                    className="dp-quick-link is-muted"
                    onClick={() => handleSelectDate("")}
                  >
                    清空
                  </button>
                )}
              </div>
            </div>
          </div>,
          document.body,
        )}
    </span>
  );
}
