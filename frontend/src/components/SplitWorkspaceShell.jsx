import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { PAGE_DEFINITIONS, PAGE_GROUPS } from "../constants/labels";
import {
  SPLIT_GOLDEN_PRESETS,
  SPLIT_MIN_VIEWPORT_WIDTH,
  SPLIT_SNAP_POINTS,
  applyMagneticSplit,
} from "../utils/splitWorkspace";
import { FilterCombobox } from "./FilterCombobox";
import "../styles/splitWorkspace.css";

/**
 * 顶栏「⧉ 双屏分屏」触发器与黄金组合快选弹层。
 */
export function SplitModeTrigger({
  active,
  leftPage,
  rightPage,
  onEnableDefault,
  onDisable,
  onApplyPreset,
  onSwap,
}) {
  const [open, setOpen] = useState(false);
  const [viewportWidth, setViewportWidth] = useState(() =>
    typeof window !== "undefined" ? window.innerWidth : 1440,
  );
  const [panelPos, setPanelPos] = useState(null);
  const triggerRef = useRef(null);
  const panelRef = useRef(null);

  useEffect(() => {
    const onResize = () => setViewportWidth(window.innerWidth);
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, []);

  const tooNarrow = viewportWidth < SPLIT_MIN_VIEWPORT_WIDTH;

  useEffect(() => {
    if (tooNarrow && !active && open) {
      setOpen(false);
    }
  }, [tooNarrow, active, open]);

  useEffect(() => {
    if (!open) return undefined;
    const updatePos = () => {
      const rect = triggerRef.current?.getBoundingClientRect();
      if (!rect) return;
      const width = Math.min(368, window.innerWidth - 24);
      const left = Math.max(
        12,
        Math.min(rect.right - width, window.innerWidth - width - 12),
      );
      setPanelPos({ top: rect.bottom + 8, left, width });
    };
    updatePos();
    const onDown = (event) => {
      if (
        !triggerRef.current?.contains(event.target) &&
        !panelRef.current?.contains(event.target)
      ) {
        setOpen(false);
      }
    };
    const onKey = (event) => {
      if (event.key === "Escape") {
        setOpen(false);
      }
    };
    window.addEventListener("resize", updatePos);
    document.addEventListener("mousedown", onDown, true);
    document.addEventListener("keydown", onKey, true);
    return () => {
      window.removeEventListener("resize", updatePos);
      document.removeEventListener("mousedown", onDown, true);
      document.removeEventListener("keydown", onKey, true);
    };
  }, [open]);

  return (
    <>
      <button
        ref={triggerRef}
        type="button"
        className={`ghost split-topbar-btn${active ? " is-active" : ""}`}
        aria-expanded={open}
        aria-pressed={active}
        disabled={tooNarrow && !active}
        data-guide="split-workspace-trigger"
        title={
          tooNarrow
            ? `视口宽度 ≥ ${SPLIT_MIN_VIEWPORT_WIDTH}px 时支持双屏磁吸分屏（当前 ${viewportWidth}px）`
            : active
              ? "当前处于双屏磁吸分屏模式，点击切换黄金组合或退出分屏"
              : "开启双屏磁吸分屏工作台（支持左右并排联调与跨屏联动）"
        }
        onClick={() => setOpen((prev) => !prev)}
      >
        <svg
          width="14"
          height="14"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
          aria-hidden="true"
        >
          <rect x="3" y="4" width="18" height="16" rx="2" />
          <line x1="12" y1="4" x2="12" y2="20" />
        </svg>
        <span>{active ? "双屏中" : "双屏"}</span>
      </button>

      {open &&
        panelPos &&
        createPortal(
          <div
            ref={panelRef}
            className="split-preset-popover"
            data-popup-layer="true"
            role="dialog"
            aria-label="双屏磁吸分屏预设"
            style={{
              top: panelPos.top,
              left: panelPos.left,
              width: panelPos.width,
            }}
          >
            <div className="split-preset-head">
              <div>
                <strong>⧉ 双屏磁吸分屏工作台</strong>
                <small>左右双活并行操作，拖动中轴自动磁吸 35% / 50% / 65%</small>
              </div>
            </div>

            <div className="split-preset-quick">
              {active ? (
                <>
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      onSwap?.();
                      setOpen(false);
                    }}
                  >
                    ⇄ 左右互换
                  </button>
                  <button
                    type="button"
                    className="ghost danger-action"
                    onClick={() => {
                      onDisable?.();
                      setOpen(false);
                    }}
                  >
                    ✕ 退出双屏
                  </button>
                </>
              ) : (
                <button
                  type="button"
                  className="primary"
                  style={{ width: "100%" }}
                  onClick={() => {
                    onEnableDefault?.();
                    setOpen(false);
                  }}
                >
                  ⚡ 以当前页为左屏，立即开启双屏
                </button>
              )}
            </div>

            <div className="split-preset-section-label">联调黄金组合（一键直达）</div>
            <div className="split-preset-list">
              {SPLIT_GOLDEN_PRESETS.map((preset) => {
                const isCurrent =
                  active &&
                  leftPage === preset.left &&
                  rightPage === preset.right;
                return (
                  <button
                    key={preset.id}
                    type="button"
                    className={`split-preset-item${isCurrent ? " is-current" : ""}`}
                    onClick={() => {
                      onApplyPreset?.(preset);
                      setOpen(false);
                    }}
                  >
                    <div className="split-preset-item-top">
                      <strong>{preset.label}</strong>
                      {isCurrent && <span className="split-preset-tag">当前</span>}
                    </div>
                    <small>{preset.desc}</small>
                  </button>
                );
              })}
            </div>
          </div>,
          document.body,
        )}
    </>
  );
}

/**
 * 双屏磁吸分屏主容器：左窗格 + 磁吸分隔轨 + 右窗格。
 */
export function SplitWorkspaceShell({
  leftPage,
  rightPage,
  splitRatio = 50,
  onSplitRatioChange,
  onChangeLeftPage,
  onChangeRightPage,
  onSwapPanes,
  onCloseSplit,
  leftContent,
  rightContent,
}) {
  const containerRef = useRef(null);
  const dragCleanupRef = useRef(null);
  const [dragging, setDragging] = useState(false);
  const [snappedPoint, setSnappedPoint] = useState(null);

  useEffect(
    () => () => {
      dragCleanupRef.current?.();
    },
    [],
  );

  const pageOptions = useMemo(
    () =>
      PAGE_DEFINITIONS.map((page) => ({
        value: page.id,
        primary: page.label,
        secondary: `${PAGE_GROUPS[page.group] ?? "模块"} · ${page.description || page.id}`,
      })),
    [],
  );

  const handleDividerPointerDown = useCallback(
    (event) => {
      if (event.button !== 0) return;
      if (event.target.closest("button")) return;
      event.preventDefault();
      const container = containerRef.current;
      if (!container) return;
      dragCleanupRef.current?.();
      setDragging(true);
      document.body.classList.add("is-split-resizing");

      const updateFromClientX = (clientX) => {
        const rect = container.getBoundingClientRect();
        if (!rect.width) return;
        const rawPct = ((clientX - rect.left) / rect.width) * 100;
        const { percent, snappedAt } = applyMagneticSplit(rawPct);
        setSnappedPoint(snappedAt);
        onSplitRatioChange?.(percent);
      };

      const onMove = (moveEvent) => {
        updateFromClientX(moveEvent.clientX);
      };
      const cleanup = () => {
        setDragging(false);
        setSnappedPoint(null);
        document.body.classList.remove("is-split-resizing");
        window.removeEventListener("mousemove", onMove);
        window.removeEventListener("mouseup", cleanup);
        window.removeEventListener("blur", cleanup);
        dragCleanupRef.current = null;
      };
      dragCleanupRef.current = cleanup;
      window.addEventListener("mousemove", onMove);
      window.addEventListener("mouseup", cleanup);
      window.addEventListener("blur", cleanup);
    },
    [onSplitRatioChange],
  );

  const leftDef = PAGE_DEFINITIONS.find((p) => p.id === leftPage);
  const rightDef = PAGE_DEFINITIONS.find((p) => p.id === rightPage);

  return (
    <div
      ref={containerRef}
      className={`split-workspace-shell${dragging ? " is-dragging" : ""}`}
      data-guide="split-workspace-shell"
    >
      {/* 拖动时顶部的磁吸刻度标尺（35% / 50% / 65%） */}
      {dragging && (
        <div className="split-snap-ruler" aria-hidden="true">
          {SPLIT_SNAP_POINTS.map((point) => (
            <span
              key={point}
              className={`split-snap-tick${
                snappedPoint === point ? " is-snapped" : ""
              }`}
              style={{ left: `${point}%` }}
            >
              {point}%
            </span>
          ))}
        </div>
      )}

      {/* 左窗格 */}
      <div
        className="split-pane is-left"
        style={{ flex: `0 0 calc(${splitRatio}% - 6px)` }}
        data-split-pane="left"
        data-split-page={leftPage}
      >
        <div className="split-pane-bar">
          <span className="split-pane-badge is-left">左屏</span>
          <FilterCombobox
            id="split-left-page-select"
            ariaLabel="选择左屏页面"
            value={leftPage}
            onChange={(nextId) => {
              if (!nextId || nextId === leftPage) return;
              if (nextId === rightPage) {
                onSwapPanes?.();
                return;
              }
              onChangeLeftPage?.(nextId);
            }}
            options={pageOptions}
            includeEmpty={false}
            compact
            searchable
            searchPlaceholder="搜索模块名称…"
            fieldClassName="split-pane-combobox"
          />
          <span className="split-pane-desc" title={leftDef?.description}>
            {leftDef?.description}
          </span>
        </div>
        <div className="split-pane-body">{leftContent}</div>
      </div>

      {/* 中央磁吸分隔轨 */}
      <div
        className={`split-divider${dragging ? " is-dragging" : ""}${
          snappedPoint !== null ? " is-snapped" : ""
        }`}
        role="separator"
        aria-orientation="vertical"
        aria-label="拖动调节双屏宽度比例，靠近 35%/50%/65% 自动磁吸，双击恢复 50:50"
        aria-valuenow={Math.round(splitRatio)}
        aria-valuemin={28}
        aria-valuemax={72}
        aria-valuetext={`${Math.round(splitRatio)}% : ${Math.round(100 - splitRatio)}%`}
        tabIndex={0}
        onMouseDown={handleDividerPointerDown}
        onDoubleClick={() => onSplitRatioChange?.(50)}
        onKeyDown={(event) => {
          if (event.key === "ArrowLeft") {
            event.preventDefault();
            onSplitRatioChange?.(applyMagneticSplit(splitRatio - 5, [], 0).percent);
          } else if (event.key === "ArrowRight") {
            event.preventDefault();
            onSplitRatioChange?.(applyMagneticSplit(splitRatio + 5, [], 0).percent);
          } else if (event.key === "Home" || event.key === "Enter") {
            event.preventDefault();
            onSplitRatioChange?.(50);
          }
        }}
      >
        <div className="split-divider-rail" />
        <div className="split-divider-grip" title="拖动调节比例 · 双击重置 50:50">
          <span />
          <span />
          <span />
        </div>
        {dragging && (
          <div className="split-ratio-pill mono">
            {Math.round(splitRatio)}% : {Math.round(100 - splitRatio)}%
            {snappedPoint !== null ? " ✦ 磁吸" : ""}
          </div>
        )}
        <button
          type="button"
          className="split-divider-swap"
          title="左右屏互换"
          aria-label="左右屏互换"
          onClick={(event) => {
            event.stopPropagation();
            onSwapPanes?.();
          }}
        >
          ⇄
        </button>
      </div>

      {/* 右窗格 */}
      <div
        className="split-pane is-right"
        data-split-pane="right"
        data-split-page={rightPage}
      >
        <div className="split-pane-bar">
          <span className="split-pane-badge is-right">右屏</span>
          <FilterCombobox
            id="split-right-page-select"
            ariaLabel="选择右屏页面"
            value={rightPage}
            onChange={(nextId) => {
              if (!nextId || nextId === rightPage) return;
              if (nextId === leftPage) {
                onSwapPanes?.();
                return;
              }
              onChangeRightPage?.(nextId);
            }}
            options={pageOptions}
            includeEmpty={false}
            compact
            searchable
            searchPlaceholder="搜索模块名称…"
            fieldClassName="split-pane-combobox"
          />
          <span className="split-pane-desc" title={rightDef?.description}>
            {rightDef?.description}
          </span>
          <div className="split-pane-bar-actions">
            <button
              type="button"
              className="ghost split-pane-close-btn"
              title="退出双屏分屏模式"
              onClick={onCloseSplit}
            >
              关闭右屏 ✕
            </button>
          </div>
        </div>
        <div className="split-pane-body">{rightContent}</div>
      </div>
    </div>
  );
}
