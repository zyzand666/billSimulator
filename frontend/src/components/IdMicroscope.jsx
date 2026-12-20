import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { parseSubrangeNumbers } from "../utils/subrange";
import "../styles/idMicroscope.css";

const SLICE_THEMES = {
  sky: {
    bg: "rgba(56, 189, 248, 0.14)",
    border: "rgba(56, 189, 248, 0.45)",
    label: "#7dd3fc",
  },
  emerald: {
    bg: "rgba(16, 185, 129, 0.14)",
    border: "rgba(52, 211, 153, 0.45)",
    label: "#6ee7b7",
  },
  indigo: {
    bg: "rgba(129, 140, 248, 0.15)",
    border: "rgba(129, 140, 248, 0.48)",
    label: "#a5b4fc",
  },
  amber: {
    bg: "rgba(245, 158, 11, 0.14)",
    border: "rgba(251, 191, 36, 0.48)",
    label: "#fcd34d",
  },
  rose: {
    bg: "rgba(244, 63, 94, 0.18)",
    border: "rgba(251, 113, 133, 0.68)",
    label: "#fda4af",
  },
  slate: {
    bg: "rgba(148, 163, 184, 0.14)",
    border: "rgba(148, 163, 184, 0.42)",
    label: "#cbd5e1",
  },
};

function isValidYmd(ymd) {
  if (!/^\d{8}$/.test(ymd)) return false;
  const y = Number(ymd.slice(0, 4));
  const m = Number(ymd.slice(4, 6));
  const d = Number(ymd.slice(6, 8));
  if (y < 2000 || y > 2100 || m < 1 || m > 12 || d < 1 || d > 31) return false;
  const dt = new Date(Date.UTC(y, m - 1, d));
  return (
    dt.getUTCFullYear() === y &&
    dt.getUTCMonth() === m - 1 &&
    dt.getUTCDate() === d
  );
}

function parseMsgIdSlices(raw) {
  const value = String(raw ?? "").trim();
  if (!value || value === "-") return null;
  if (!/^\d{33}$/.test(value)) {
    return {
      title: "报文标识号（MsgId）切片",
      badge: `非标准 33 位（当前 ${value.length} 位）`,
      warning: true,
      slices: [
        {
          val: value.length > 40 ? `${value.slice(0, 38)}…` : value,
          meta: "CPES 规范要求 33 位纯数字",
          theme: "rose",
        },
      ],
    };
  }
  const channel = value.slice(0, 6);
  const participant = value.slice(6, 15);
  const dateRaw = value.slice(15, 23);
  const seq = value.slice(23, 33);
  const dateOk = isValidYmd(dateRaw);
  const dateLabel = dateOk
    ? `${dateRaw.slice(0, 4)}-${dateRaw.slice(4, 6)}-${dateRaw.slice(6, 8)}`
    : "日期格式异常";

  return {
    title: "33 位报文标识号（MsgId）显微切片",
    badge: dateOk ? "结构合规 · 33 位" : "日期段异常",
    warning: !dateOk,
    slices: [
      {
        val: channel,
        meta: channel === "000000" ? "发起渠道 · 票交所" : "发起渠道 [0..5]",
        theme: "sky",
      },
      {
        val: participant,
        meta:
          participant === "000000000"
            ? "参与者 · 渠道级占位"
            : "机构参与者 [6..14]",
        theme: "emerald",
      },
      {
        val: dateRaw,
        meta: `业务日期 · ${dateLabel}`,
        theme: dateOk ? "indigo" : "rose",
      },
      {
        val: seq,
        meta: "10 位日内流水 [23..32]",
        theme: "amber",
      },
    ],
  };
}

function parsePackageNoSlices(raw, subrange) {
  const value = String(raw ?? "").trim();
  if (!value || value === "-") return null;
  if (!/^\d{30}$/.test(value)) {
    return {
      title: "票据包号显微切片",
      badge: `当前 ${value.length} 位`,
      warning: value.length !== 30,
      slices: [{ val: value, meta: "标准 CPES 包号为 30 位数字", theme: "slate" }],
      subrangeSummary: null,
    };
  }
  const typeDigit = value[0];
  const typeDesc =
    typeDigit === "5"
      ? "电银/财票 AC01"
      : typeDigit === "6"
        ? "电商票 AC02"
        : `类型位 ${typeDigit}`;
  const bankSeg = value.slice(1, 13);
  const dateRaw = value.slice(13, 21);
  const seq = value.slice(21, 29);
  const check = value.slice(29, 30);
  const dateOk = isValidYmd(dateRaw);
  const dateText = dateOk
    ? `${dateRaw.slice(0, 4)}-${dateRaw.slice(4, 6)}-${dateRaw.slice(6, 8)}`
    : "出票日段";

  let subrangeSummary = null;
  const parsedRange = parseSubrangeNumbers(subrange);
  if (parsedRange) {
    const start = Number(parsedRange.start);
    const end = Number(parsedRange.end);
    if (Number.isFinite(start) && Number.isFinite(end) && end >= start) {
      const units = start === 0 && end === 0 ? 0 : end - start + 1;
      const yuan = (units * 0.01).toLocaleString("zh-CN", {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
      });
      subrangeSummary = {
        rangeText: `${start.toLocaleString()} ~ ${end.toLocaleString()}`,
        unitsText: `${units.toLocaleString()} 张标准票`,
        amountText: `¥${yuan}`,
      };
    }
  }

  return {
    title: "30 位 CPES 票据包号显微切片",
    badge: "等分化电票 · 30 位",
    warning: false,
    slices: [
      { val: typeDigit, meta: `类型 · ${typeDesc}`, theme: "sky" },
      { val: bankSeg, meta: "承兑/行号段 [1..12]", theme: "emerald" },
      { val: dateRaw, meta: `出票日 · ${dateText}`, theme: dateOk ? "indigo" : "amber" },
      { val: seq, meta: "8 位包流水 [21..28]", theme: "amber" },
      { val: check, meta: "校验 [29]", theme: "slate" },
    ],
    subrangeSummary,
  };
}

/**
 * 测量触发区域的真实视觉包围盒。
 * `.id-micro-trigger` 是行内 span，包裹多行折行的 inline-block（如 `<button>` 原报文链接）时，
 * span 自身的 getBoundingClientRect() 往往只覆盖基线最后一行；取自身与所有后代可见元素的并集，
 * 才能拿到完整的上下左右边界，避免悬浮切片压在触发文字上。
 */
function getTriggerRect(el) {
  const selfRect = el.getBoundingClientRect();
  const rects = [];
  if (selfRect.width > 0 || selfRect.height > 0) {
    rects.push(selfRect);
  }
  const descendants = el.querySelectorAll("*");
  for (let i = 0; i < descendants.length; i += 1) {
    const childRect = descendants[i].getBoundingClientRect();
    if (childRect.width > 0 || childRect.height > 0) {
      rects.push(childRect);
    }
  }
  if (rects.length === 0) {
    return selfRect;
  }
  let top = rects[0].top;
  let bottom = rects[0].bottom;
  let left = rects[0].left;
  let right = rects[0].right;
  for (let i = 1; i < rects.length; i += 1) {
    if (rects[i].top < top) top = rects[i].top;
    if (rects[i].bottom > bottom) bottom = rects[i].bottom;
    if (rects[i].left < left) left = rects[i].left;
    if (rects[i].right > right) right = rects[i].right;
  }
  return {
    top,
    bottom,
    left,
    right,
    width: right - left,
    height: bottom - top,
  };
}

/**
 * 33 位 MsgId / 30 位票据包号“显微切片”悬浮卡包裹器。
 * 平时保持原样渲染，悬停 140ms 后通过 Portal 浮出暗夜玻璃切片解剖卡（实测尺寸定位，零遮挡、不裁切）。
 */
export function IdMicroscope({
  kind = "msgId",
  value,
  subrange = null,
  underline = false,
  children,
}) {
  const [open, setOpen] = useState(false);
  const [coords, setCoords] = useState(null);
  const triggerRef = useRef(null);
  const popoverRef = useRef(null);
  const timerRef = useRef(null);

  const parsed = useMemo(() => {
    if (kind === "packageNo") return parsePackageNoSlices(value, subrange);
    return parseMsgIdSlices(value);
  }, [kind, value, subrange]);

  useEffect(() => () => clearTimeout(timerRef.current), []);

  const reposition = useCallback(() => {
    const triggerEl = triggerRef.current;
    const popoverEl = popoverRef.current;
    if (!triggerEl || !popoverEl) return;

    const triggerRect = getTriggerRect(triggerEl);
    const popRect = popoverEl.getBoundingClientRect();
    const popWidth = Math.ceil(popRect.width);
    const popHeight = Math.ceil(popRect.height);

    const edge = 12;
    const gap = 10;
    const viewportWidth = window.innerWidth;
    const viewportHeight = window.innerHeight;

    const left = Math.max(
      edge,
      Math.min(triggerRect.left, viewportWidth - popWidth - edge),
    );

    const spaceAbove = triggerRect.top - edge;
    const spaceBelow = viewportHeight - triggerRect.bottom - edge;

    let top;
    let placement = "top";
    if (spaceAbove >= popHeight + gap) {
      top = triggerRect.top - popHeight - gap;
      placement = "top";
    } else if (spaceBelow >= popHeight + gap) {
      top = triggerRect.bottom + gap;
      placement = "bottom";
    } else if (spaceAbove >= spaceBelow) {
      top = Math.max(edge, triggerRect.top - popHeight - gap);
      placement = "top";
    } else {
      top = Math.min(
        Math.max(edge, viewportHeight - popHeight - edge),
        triggerRect.bottom + gap,
      );
      placement = "bottom";
    }

    setCoords({ top, left, placement });
  }, []);

  useLayoutEffect(() => {
    if (!open || !parsed) {
      setCoords(null);
      return;
    }
    reposition();
  }, [open, parsed, reposition]);

  useEffect(() => {
    if (!open) return undefined;
    const handleDismiss = () => {
      clearTimeout(timerRef.current);
      setOpen(false);
    };
    window.addEventListener("scroll", handleDismiss, true);
    window.addEventListener("resize", handleDismiss);
    return () => {
      window.removeEventListener("scroll", handleDismiss, true);
      window.removeEventListener("resize", handleDismiss);
    };
  }, [open]);

  if (!parsed) {
    return <>{children}</>;
  }

  const handleEnter = () => {
    clearTimeout(timerRef.current);
    timerRef.current = setTimeout(() => {
      setCoords(null);
      setOpen(true);
    }, 140);
  };

  const handleLeave = () => {
    clearTimeout(timerRef.current);
    setOpen(false);
  };

  return (
    <span
      ref={triggerRef}
      className={`id-micro-trigger${underline ? " has-underline" : ""}`}
      onMouseEnter={handleEnter}
      onMouseLeave={handleLeave}
      onClickCapture={handleLeave}
    >
      {children}
      {open &&
        createPortal(
          <div
            ref={popoverRef}
            className={`id-micro-popover${coords ? " is-positioned" : ""}`}
            data-placement={coords?.placement ?? "top"}
            style={
              coords
                ? { top: coords.top, left: coords.left }
                : { top: 0, left: 0, visibility: "hidden" }
            }
            role="tooltip"
          >
            <div className="id-micro-head">
              <span className="id-micro-title">
                <span className="id-micro-dot" aria-hidden="true" />
                {parsed.title}
              </span>
              <span className={parsed.warning ? "id-micro-warn" : ""}>
                {parsed.badge}
              </span>
            </div>
            <div className="id-micro-slices">
              {parsed.slices.map((s, idx) => {
                const t = SLICE_THEMES[s.theme] ?? SLICE_THEMES.slate;
                return (
                  <div
                    key={idx}
                    className="id-micro-slice"
                    style={{
                      "--slice-bg": t.bg,
                      "--slice-border": t.border,
                      "--slice-label": t.label,
                    }}
                  >
                    <span className="id-micro-slice-val">{s.val}</span>
                    <span className="id-micro-slice-meta">{s.meta}</span>
                  </div>
                );
              })}
            </div>
            {parsed.subrangeSummary && (
              <div className="id-micro-subrange">
                <span>
                  子票区间 <span className="mono">{parsed.subrangeSummary.rangeText}</span>
                  {" · "}
                  {parsed.subrangeSummary.unitsText}
                </span>
                <strong>{parsed.subrangeSummary.amountText}</strong>
              </div>
            )}
          </div>,
          document.body,
        )}
    </span>
  );
}
