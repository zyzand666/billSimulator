import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  buildAnnularSectorPath,
  buildArcPath,
  clampMenuCenter,
  polarToCartesian,
  resolveSectorFromVector,
} from "../utils/radialMenuGeometry";
import "../styles/radialPieMenu.css";

const OUTER_RADIUS = 124;
const INNER_RADIUS = 50;
const DEADZONE_RADIUS = 40;
const HOVER_MAX_RADIUS = OUTER_RADIUS + 56;
const CANVAS_SIZE = OUTER_RADIUS * 2 + 28;
const CENTER = CANVAS_SIZE / 2;
const GAP_DEG = 2.6;

/**
 * 判断右键事件是否应放行给浏览器原生上下文菜单：
 * - 按住 Shift / Ctrl / Meta / Alt 键时放行原生菜单；
 * - 用户当前已拖选了一段文本（准备复制局部字符）时放行原生菜单；
 * - 点击在输入控件或可编辑区域内时不抢占交互。
 */
export function shouldBypassRadialMenu(event) {
  if (!event) return true;
  if (event.shiftKey || event.ctrlKey || event.metaKey || event.altKey) {
    return true;
  }
  const tag = event.target?.tagName;
  if (
    tag === "INPUT" ||
    tag === "TEXTAREA" ||
    tag === "SELECT" ||
    event.target?.isContentEditable
  ) {
    return true;
  }
  const selection =
    typeof window !== "undefined" ? window.getSelection?.() : null;
  if (selection && String(selection.toString() || "").trim().length > 0) {
    return true;
  }
  return false;
}

/**
 * 金融仪表星环菜单内置矢量图标（16×16 细线工程风格）。
 */
function RadialIcon({ name }) {
  const common = {
    width: 17,
    height: 17,
    viewBox: "0 0 24 24",
    fill: "none",
    stroke: "currentColor",
    strokeWidth: "1.9",
    strokeLinecap: "round",
    strokeLinejoin: "round",
    "aria-hidden": "true",
  };
  switch (name) {
    case "detail":
      return (
        <svg {...common}>
          <rect x="4" y="3" width="16" height="18" rx="2" />
          <path d="M8 8h8" />
          <path d="M8 12h8" />
          <path d="M8 16h5" />
        </svg>
      );
    case "specimen":
      return (
        <svg {...common}>
          <rect x="2" y="5" width="20" height="14" rx="2.5" />
          <path d="M2 10h20" />
          <path d="M6 15h4" />
          <circle cx="17" cy="14.5" r="2" />
        </svg>
      );
    case "starmap":
      return (
        <svg {...common}>
          <circle cx="6" cy="6" r="2.4" />
          <circle cx="18" cy="7" r="2.4" />
          <circle cx="12" cy="18" r="2.4" />
          <path d="M8.2 6.8 15.6 7" />
          <path d="M7.2 8.2 10.8 15.8" />
          <path d="M16.8 9.2 13.2 15.8" />
        </svg>
      );
    case "claim":
      return (
        <svg {...common}>
          <path d="M12 17v5" />
          <path d="M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V17h14v-1.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V6a1 1 0 0 1 1-1h1V3H7v2h1a1 1 0 0 1 1 1Z" />
        </svg>
      );
    case "recourse":
      return (
        <svg {...common}>
          <path d="M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0Z" />
          <path d="M12 9v4" />
          <path d="M12 17h.01" />
        </svg>
      );
    case "trace":
      return (
        <svg {...common}>
          <path d="M13 2 3 14h8l-1 8 10-12h-8l1-8Z" />
        </svg>
      );
    case "diff":
      return (
        <svg {...common}>
          <rect x="3" y="4" width="7" height="16" rx="1.5" />
          <rect x="14" y="4" width="7" height="16" rx="1.5" />
          <path d="M10 9h4" />
          <path d="M10 15h4" />
        </svg>
      );
    case "bill":
      return (
        <svg {...common}>
          <rect x="3" y="5" width="18" height="14" rx="2" />
          <path d="M7 9h10" />
          <path d="M7 13h6" />
        </svg>
      );
    case "message":
      return (
        <svg {...common}>
          <rect x="3" y="5" width="18" height="14" rx="2" />
          <path d="m3 7 9 6 9-6" />
        </svg>
      );
    case "download":
      return (
        <svg {...common}>
          <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
          <path d="m7 10 5 5 5-5" />
          <path d="M12 15V3" />
        </svg>
      );
    case "copy":
      return (
        <svg {...common}>
          <rect x="9" y="9" width="11" height="11" rx="2" />
          <path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1" />
        </svg>
      );
    case "resend":
      return (
        <svg {...common}>
          <path d="M21 12a9 9 0 1 1-2.64-6.36L21 8" />
          <path d="M21 3v5h-5" />
        </svg>
      );
    case "clock":
      return (
        <svg {...common}>
          <circle cx="12" cy="12" r="9" />
          <path d="M12 7v5l3 2" />
        </svg>
      );
    case "cancel":
      return (
        <svg {...common}>
          <circle cx="12" cy="12" r="9" />
          <path d="m15 9-6 6" />
          <path d="m9 9 6 6" />
        </svg>
      );
    case "xml":
      return (
        <svg {...common}>
          <path d="m8 8-4 4 4 4" />
          <path d="m16 8 4 4-4 4" />
          <path d="m14 4-4 16" />
        </svg>
      );
    default:
      return (
        <svg {...common}>
          <circle cx="12" cy="12" r="5" />
        </svg>
      );
  }
}

/**
 * 鼠标右键「金融仪表星环菜单」（Radial Pie Menu）。
 *
 * <p>同时支持两种流畅手感：
 * 1. 右键单击展开 → 悬停目标扇区 → 左键点击执行；
 * 2. 右键按住疾划（Flick）→ 拖向目标扇区 → 松开右键直接触发（在中心死区内松手安全取消）。
 */
export function RadialPieMenu({
  open,
  x = 0,
  y = 0,
  title = "",
  subtitle = "",
  items = [],
  onClose,
}) {
  const [activeIndex, setActiveIndex] = useState(-1);
  const openedAtRef = useRef(0);
  const activeIndexRef = useRef(-1);
  activeIndexRef.current = activeIndex;
  const itemsRef = useRef(items);
  itemsRef.current = items;
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  const clamped = useMemo(() => {
    if (!open || typeof window === "undefined") {
      return { x: 0, y: 0 };
    }
    return clampMenuCenter(
      x,
      y,
      OUTER_RADIUS + 14,
      window.innerWidth,
      window.innerHeight,
      16,
    );
  }, [open, x, y]);

  const triggerItem = useCallback((index) => {
    const target = itemsRef.current[index];
    if (!target || target.disabled) return false;
    onCloseRef.current?.();
    target.onSelect?.();
    return true;
  }, []);

  useEffect(() => {
    if (!open) {
      setActiveIndex(-1);
      return undefined;
    }
    openedAtRef.current = Date.now();
    setActiveIndex(-1);

    const handleMouseMove = (event) => {
      const count = itemsRef.current.length;
      if (count === 0) return;
      const dx = event.clientX - clamped.x;
      const dy = event.clientY - clamped.y;
      // 疾划拖拽（按住右键）时沿射线无外径上限；普通悬停远离星环时自动回归中立状态
      const rightHeld = (event.buttons & 2) !== 0;
      const next = resolveSectorFromVector(
        dx,
        dy,
        count,
        DEADZONE_RADIUS,
        rightHeld ? Infinity : HOVER_MAX_RADIUS,
      );
      setActiveIndex((prev) => (prev === next ? prev : next));
    };

    const handleMouseUp = (event) => {
      // 疾划手势：按住右键 > 140ms 拖向扇区并松开右键，直接触发对应动作
      if (event.button === 2) {
        const heldMs = Date.now() - openedAtRef.current;
        const idx = activeIndexRef.current;
        if (heldMs >= 140 && idx >= 0) {
          const target = itemsRef.current[idx];
          if (target && !target.disabled) {
            event.preventDefault();
            triggerItem(idx);
          } else {
            onCloseRef.current?.();
          }
        }
      }
    };

    const handleKeyDown = (event) => {
      const count = itemsRef.current.length;
      if (event.key === "Escape") {
        event.preventDefault();
        event.stopPropagation();
        onCloseRef.current?.();
        return;
      }
      if (event.key >= "1" && event.key <= "9") {
        const idx = Number(event.key) - 1;
        if (idx < count) {
          event.preventDefault();
          event.stopPropagation();
          triggerItem(idx);
        }
        return;
      }
      if (count === 0) return;
      if (event.key === "ArrowRight" || event.key === "ArrowDown") {
        event.preventDefault();
        event.stopPropagation();
        setActiveIndex((prev) => (prev < 0 ? 0 : (prev + 1) % count));
        return;
      }
      if (event.key === "ArrowLeft" || event.key === "ArrowUp") {
        event.preventDefault();
        event.stopPropagation();
        setActiveIndex((prev) =>
          prev < 0 ? count - 1 : (prev - 1 + count) % count,
        );
        return;
      }
      if (event.key === "Enter" || event.key === " ") {
        if (activeIndexRef.current >= 0) {
          event.preventDefault();
          event.stopPropagation();
          triggerItem(activeIndexRef.current);
        }
      }
    };

    const handleScroll = () => {
      // 避免打开瞬间被动滚动抖动误关菜单
      if (Date.now() - openedAtRef.current < 120) return;
      onCloseRef.current?.();
    };
    const handleResize = () => onCloseRef.current?.();

    window.addEventListener("mousemove", handleMouseMove, { passive: true });
    window.addEventListener("mouseup", handleMouseUp);
    document.addEventListener("keydown", handleKeyDown, true);
    window.addEventListener("scroll", handleScroll, true);
    window.addEventListener("resize", handleResize);
    return () => {
      window.removeEventListener("mousemove", handleMouseMove);
      window.removeEventListener("mouseup", handleMouseUp);
      document.removeEventListener("keydown", handleKeyDown, true);
      window.removeEventListener("scroll", handleScroll, true);
      window.removeEventListener("resize", handleResize);
    };
  }, [open, clamped.x, clamped.y, triggerItem]);

  if (!open || items.length === 0) return null;

  const stepDeg = 360 / items.length;
  const safeActiveIndex =
    activeIndex >= 0 && activeIndex < items.length ? activeIndex : -1;
  const activeItem = safeActiveIndex >= 0 ? items[safeActiveIndex] : null;
  const midRadius = (INNER_RADIUS + OUTER_RADIUS) / 2;
  const shortcutTip = items.length > 1 ? `1-${items.length} / Esc` : "Esc";

  return createPortal(
    <div
      className="radial-menu-backdrop"
      role="presentation"
      data-popup-layer="true"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && event.button === 0) {
          onCloseRef.current?.();
        }
      }}
      onContextMenu={(event) => {
        event.preventDefault();
        // 支持在已展开星环时直接右键点击另一条记录，无缝切换目标行
        const backdrop = event.currentTarget;
        const { clientX, clientY } = event;
        const prevPointer = backdrop.style.pointerEvents;
        backdrop.style.pointerEvents = "none";
        const under = document.elementFromPoint(clientX, clientY);
        backdrop.style.pointerEvents = prevPointer;
        const nextRow = under?.closest?.('[data-radial-row="true"]');
        onCloseRef.current?.();
        if (nextRow) {
          window.requestAnimationFrame(() => {
            nextRow.dispatchEvent(
              new MouseEvent("contextmenu", {
                bubbles: true,
                cancelable: true,
                clientX,
                clientY,
                button: 2,
                buttons: 2,
              }),
            );
          });
        }
      }}
    >
      <div
        className="radial-menu-stage"
        role="menu"
        aria-label={`${title || "快捷"}星环操作菜单`}
        style={{
          left: clamped.x,
          top: clamped.y,
          width: CANVAS_SIZE,
          height: CANVAS_SIZE,
        }}
        onContextMenu={(event) => {
          event.preventDefault();
          event.stopPropagation();
        }}
      >
        <svg
          className="radial-menu-svg"
          width={CANVAS_SIZE}
          height={CANVAS_SIZE}
          viewBox={`0 0 ${CANVAS_SIZE} ${CANVAS_SIZE}`}
        >
          {/* 外圈微光刻度轨 */}
          <circle
            className="radial-menu-outer-ring"
            cx={CENTER}
            cy={CENTER}
            r={OUTER_RADIUS + 5}
          />
          {items.map((item, idx) => {
            const centerDeg = idx * stepDeg;
            const startDeg = centerDeg - stepDeg / 2 + GAP_DEG / 2;
            const endDeg = centerDeg + stepDeg / 2 - GAP_DEG / 2;
            const isHovered = idx === safeActiveIndex;
            const tone = item.tone || "cyan";
            const d = buildAnnularSectorPath(
              CENTER,
              CENTER,
              INNER_RADIUS,
              isHovered && !item.disabled ? OUTER_RADIUS + 4 : OUTER_RADIUS,
              startDeg,
              endDeg,
            );
            const rimArc = buildArcPath(
              CENTER,
              CENTER,
              isHovered && !item.disabled ? OUTER_RADIUS + 4 : OUTER_RADIUS,
              startDeg + 1,
              endDeg - 1,
            );
            return (
              <g
                key={item.key}
                role="menuitem"
                aria-disabled={Boolean(item.disabled)}
                className={`radial-sector tone-${tone}${
                  isHovered ? " is-active" : ""
                }${item.disabled ? " is-disabled" : ""}`}
                onMouseEnter={() => setActiveIndex(idx)}
                onClick={(event) => {
                  event.stopPropagation();
                  triggerItem(idx);
                }}
              >
                <path className="radial-sector-fill" d={d} />
                {isHovered && !item.disabled && (
                  <path className="radial-sector-rim" d={rimArc} />
                )}
              </g>
            );
          })}

          {/* 中心盘旋转能量指针弧 */}
          {activeItem && !activeItem.disabled && (
            <path
              className={`radial-hub-pointer tone-${activeItem.tone || "cyan"}`}
              d={buildArcPath(
                CENTER,
                CENTER,
                INNER_RADIUS - 4,
                safeActiveIndex * stepDeg - stepDeg * 0.28,
                safeActiveIndex * stepDeg + stepDeg * 0.28,
              )}
            />
          )}
        </svg>

        {/* 扇区图标与短标签定位层 */}
        {items.map((item, idx) => {
          const pos = polarToCartesian(CENTER, CENTER, midRadius, idx * stepDeg);
          const isHovered = idx === safeActiveIndex;
          const tone = item.tone || "cyan";
          return (
            <button
              key={item.key}
              type="button"
              tabIndex={-1}
              disabled={Boolean(item.disabled)}
              className={`radial-sector-content tone-${tone}${
                isHovered ? " is-active" : ""
              }${item.disabled ? " is-disabled" : ""}`}
              style={{ left: pos.x, top: pos.y }}
              onMouseEnter={() => setActiveIndex(idx)}
              onClick={(event) => {
                event.stopPropagation();
                triggerItem(idx);
              }}
            >
              <span className="radial-sector-icon-wrap">
                <span className="radial-sector-icon">
                  <RadialIcon name={item.icon} />
                </span>
                <span className="radial-sector-num">{idx + 1}</span>
              </span>
              <span className="radial-sector-label">
                {item.shortLabel || item.label}
              </span>
            </button>
          );
        })}

        {/* 中心信息圆盘（兼作安全取消死区） */}
        <button
          type="button"
          className={`radial-hub${
            activeItem && !activeItem.disabled
              ? ` is-engaging tone-${activeItem.tone || "cyan"}`
              : ""
          }`}
          title="点击中心取消（Shift+右键可打开浏览器原菜单）"
          onClick={(event) => {
            event.stopPropagation();
            onCloseRef.current?.();
          }}
        >
          {activeItem ? (
            <>
              <span className="radial-hub-action-name">{activeItem.label}</span>
              <span className="radial-hub-sub">
                {activeItem.disabled
                  ? activeItem.disabledReason || "当前状态不可用"
                  : activeItem.hint || "点击或松手执行"}
              </span>
            </>
          ) : (
            <>
              <span className="radial-hub-title">{title || "快捷操作"}</span>
              {subtitle && <span className="radial-hub-sub mono">{subtitle}</span>}
              <span className="radial-hub-tip">{shortcutTip}</span>
            </>
          )}
        </button>
      </div>
    </div>,
    document.body,
  );
}
