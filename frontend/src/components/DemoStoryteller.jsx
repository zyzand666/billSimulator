import { useCallback, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  DEMO_STORYBOARDS,
  clampStepIndex,
  resolveStoryboardById,
} from "../constants/demoStoryboards";
import "../styles/demoStoryteller.css";

/**
 * 演示激光笔透明 Canvas 层（绯红色荧光点 + 柔滑余晖尾迹，零阻挡底层点击）。
 */
function LaserPointerCanvas({ active }) {
  const canvasRef = useRef(null);

  useEffect(() => {
    if (!active) return undefined;
    const canvas = canvasRef.current;
    if (!canvas) return undefined;
    const ctx = canvas.getContext("2d");
    if (!ctx) return undefined;

    const trail = [];
    let rafId = 0;

    const resize = () => {
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      canvas.width = Math.floor(window.innerWidth * dpr);
      canvas.height = Math.floor(window.innerHeight * dpr);
      canvas.style.width = `${window.innerWidth}px`;
      canvas.style.height = `${window.innerHeight}px`;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };
    resize();

    const onMove = (event) => {
      trail.push({ x: event.clientX, y: event.clientY, t: performance.now() });
      if (trail.length > 22) trail.shift();
    };

    const draw = () => {
      const now = performance.now();
      ctx.clearRect(0, 0, window.innerWidth, window.innerHeight);

      while (trail.length > 0 && now - trail[0].t > 260) {
        trail.shift();
      }

      if (trail.length > 1) {
        for (let i = 1; i < trail.length; i += 1) {
          const prev = trail[i - 1];
          const curr = trail[i];
          const age = Math.max(0, 1 - (now - curr.t) / 260);
          ctx.beginPath();
          ctx.moveTo(prev.x, prev.y);
          ctx.lineTo(curr.x, curr.y);
          ctx.strokeStyle = `rgba(244, 63, 94, ${(age * 0.65).toFixed(3)})`;
          ctx.lineWidth = Math.max(1.5, age * 6);
          ctx.lineCap = "round";
          ctx.stroke();
        }
      }

      if (trail.length > 0) {
        const head = trail[trail.length - 1];
        const glow = ctx.createRadialGradient(
          head.x,
          head.y,
          1,
          head.x,
          head.y,
          18,
        );
        glow.addColorStop(0, "rgba(255, 240, 244, 0.98)");
        glow.addColorStop(0.28, "rgba(244, 63, 94, 0.85)");
        glow.addColorStop(1, "rgba(244, 63, 94, 0)");
        ctx.beginPath();
        ctx.arc(head.x, head.y, 18, 0, Math.PI * 2);
        ctx.fillStyle = glow;
        ctx.fill();
      }

      rafId = window.requestAnimationFrame(draw);
    };

    window.addEventListener("resize", resize);
    window.addEventListener("mousemove", onMove, { passive: true });
    rafId = window.requestAnimationFrame(draw);
    return () => {
      window.cancelAnimationFrame(rafId);
      window.removeEventListener("resize", resize);
      window.removeEventListener("mousemove", onMove);
    };
  }, [active]);

  if (!active) return null;
  return (
    <canvas
      ref={canvasRef}
      className="demo-laser-canvas"
      aria-hidden="true"
    />
  );
}

/**
 * 动态 SVG 聚光灯遮罩：实时追踪目标元素的边界矩形，切出圆角高亮窗口。
 */
function SpotlightOverlay({ active, selector }) {
  const [rect, setRect] = useState(null);

  useEffect(() => {
    if (!active || !selector) {
      setRect(null);
      return undefined;
    }
    let cancelled = false;
    let timer = 0;

    const measure = () => {
      if (cancelled) return;
      const candidates = String(selector)
        .split(",")
        .map((s) => s.trim())
        .filter(Boolean);
      let el = null;
      for (const sel of candidates) {
        const found = document.querySelector(sel);
        if (found) {
          const box = found.getBoundingClientRect();
          if (box.width > 20 && box.height > 20) {
            el = found;
            break;
          }
        }
      }
      if (!el) {
        setRect(null);
        return;
      }
      const box = el.getBoundingClientRect();
      const pad = 8;
      // 避免遮罩切口与底部导演控制坞重叠
      const dockGuard = Math.max(120, window.innerHeight - 138);
      const top = Math.max(6, box.top - pad);
      const left = Math.max(6, box.left - pad);
      const right = Math.min(window.innerWidth - 6, box.right + pad);
      const bottom = Math.min(dockGuard, box.bottom + pad);
      const width = Math.max(0, right - left);
      const height = Math.max(0, bottom - top);
      if (width < 24 || height < 24) {
        setRect(null);
        return;
      }
      setRect((prev) =>
        prev &&
        Math.abs(prev.left - left) < 2 &&
        Math.abs(prev.top - top) < 2 &&
        Math.abs(prev.width - width) < 2 &&
        Math.abs(prev.height - height) < 2
          ? prev
          : { left, top, width, height },
      );
    };

    let rafId = 0;
    const scheduleMeasure = () => {
      if (rafId) return;
      rafId = window.requestAnimationFrame(() => {
        rafId = 0;
        measure();
      });
    };
    const observer = new MutationObserver(scheduleMeasure);
    observer.observe(document.body, { childList: true, subtree: false });

    measure();
    timer = window.setInterval(measure, 320);
    window.addEventListener("resize", measure);
    window.addEventListener("scroll", measure, true);
    return () => {
      cancelled = true;
      observer.disconnect();
      if (rafId) window.cancelAnimationFrame(rafId);
      window.clearInterval(timer);
      window.removeEventListener("resize", measure);
      window.removeEventListener("scroll", measure, true);
    };
  }, [active, selector]);

  if (!active || !rect) return null;

  return (
    <div className="demo-spotlight-layer" aria-hidden="true">
      <svg className="demo-spotlight-svg" width="100%" height="100%">
        <defs>
          <mask id="demo-spotlight-mask">
            <rect x="0" y="0" width="100%" height="100%" fill="white" />
            <rect
              x={rect.left}
              y={rect.top}
              width={rect.width}
              height={rect.height}
              rx="14"
              ry="14"
              fill="black"
            />
          </mask>
        </defs>
        <rect
          x="0"
          y="0"
          width="100%"
          height="100%"
          fill="rgba(6, 14, 28, 0.56)"
          mask="url(#demo-spotlight-mask)"
        />
      </svg>
      <div
        className="demo-spotlight-frame"
        style={{
          left: rect.left,
          top: rect.top,
          width: rect.width,
          height: rect.height,
        }}
      />
    </div>
  );
}

/**
 * 一键「对外汇报剧场模式」（Demo Storyteller）。
 */
export function DemoStoryteller({
  open,
  onClose,
  onNavigateStep,
  onRunStepAction,
  onForgeDemoBill,
}) {
  const [storyboardId, setStoryboardId] = useState(DEMO_STORYBOARDS[0].id);
  const [stepIndex, setStepIndex] = useState(0);
  const [liveMode, setLiveMode] = useState(false);
  const [spotlightOn, setSpotlightOn] = useState(true);
  const [laserOn, setLaserOn] = useState(false);
  const [autoPlay, setAutoPlay] = useState(false);
  const [notesOpen, setNotesOpen] = useState(false);
  const [dockCollapsed, setDockCollapsed] = useState(false);
  const [liveBusy, setLiveBusy] = useState(false);
  const [liveResult, setLiveResult] = useState(null);
  const [liveError, setLiveError] = useState("");
  const lastStepAppliedRef = useRef("");

  const storyboard = resolveStoryboardById(storyboardId);
  const safeIndex = clampStepIndex(storyboard, stepIndex);
  const currentStep = storyboard.steps[safeIndex];
  const totalSteps = storyboard.steps.length;

  const applyStep = useCallback(
    (board, idx, forgedContext = null) => {
      const step = board.steps[clampStepIndex(board, idx)];
      if (!step) return;
      onNavigateStep?.(step);
      if (step.action) {
        // 略微延迟等待目标页挂载后再弹出对应鉴赏弹窗
        window.setTimeout(() => {
          onRunStepAction?.(step.action, forgedContext);
        }, 220);
      }
    },
    [onNavigateStep, onRunStepAction],
  );

  // 打开剧场模式时进入沉浸式 body class，并在切换剧本/幕次时驱动界面
  useEffect(() => {
    if (!open) {
      document.body.classList.remove("is-demo-theater");
      lastStepAppliedRef.current = "";
      setAutoPlay(false);
      setLaserOn(false);
      return undefined;
    }
    document.body.classList.add("is-demo-theater");
    return () => {
      document.body.classList.remove("is-demo-theater");
    };
  }, [open]);

  // 激光笔激活时禁止文本误选并切换演示准星光标
  useEffect(() => {
    const active = Boolean(open && laserOn);
    document.body.classList.toggle("is-demo-laser", active);
    return () => {
      document.body.classList.remove("is-demo-laser");
    };
  }, [open, laserOn]);

  useEffect(() => {
    if (!open || !currentStep) return;
    const key = `${storyboard.id}:${safeIndex}`;
    if (lastStepAppliedRef.current === key) return;
    lastStepAppliedRef.current = key;
    setLiveError("");
    applyStep(storyboard, safeIndex, liveResult);
  }, [open, storyboard, safeIndex, currentStep, applyStep, liveResult]);

  const goNext = useCallback(() => {
    setStepIndex((prev) => (prev + 1 < totalSteps ? prev + 1 : 0));
  }, [totalSteps]);

  const goPrev = useCallback(() => {
    setStepIndex((prev) => (prev > 0 ? prev - 1 : totalSteps - 1));
  }, [totalSteps]);

  // 自动轮播定时器
  useEffect(() => {
    if (!open || !autoPlay) return undefined;
    const timer = window.setInterval(() => {
      setStepIndex((prev) => {
        if (prev + 1 >= totalSteps) {
          setAutoPlay(false);
          return prev;
        }
        return prev + 1;
      });
    }, 8000);
    return () => window.clearInterval(timer);
  }, [open, autoPlay, totalSteps]);

  // 键盘演讲快捷键：Space/Right 下一幕、Left 上一幕、L 激光笔、S 聚光灯、N 备注、Esc 退出
  useEffect(() => {
    if (!open) return undefined;
    const onKeyDown = (event) => {
      const tag = event.target?.tagName;
      if (tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT") return;
      if (event.key === "Escape") {
        // 若有内层弹窗（如票样/星图/泳道）且用户按 Esc，保留先退剧场
        event.preventDefault();
        event.stopPropagation();
        onClose?.();
        return;
      }
      if (event.key === " " || event.key === "ArrowRight") {
        event.preventDefault();
        goNext();
      } else if (event.key === "ArrowLeft") {
        event.preventDefault();
        goPrev();
      } else if (event.key === "l" || event.key === "L") {
        event.preventDefault();
        setLaserOn((prev) => !prev);
      } else if (event.key === "s" || event.key === "S") {
        event.preventDefault();
        setSpotlightOn((prev) => !prev);
      } else if (event.key === "n" || event.key === "N") {
        event.preventDefault();
        setNotesOpen((prev) => !prev);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onClose, goNext, goPrev]);

  const handleRunLiveForge = async () => {
    if (!onForgeDemoBill || liveBusy) return;
    setLiveBusy(true);
    setLiveError("");
    try {
      const forged = await onForgeDemoBill();
      setLiveResult(forged);
    } catch (err) {
      setLiveError(err?.message || "实弹造票执行失败");
    } finally {
      setLiveBusy(false);
    }
  };

  if (!open || !currentStep) return null;

  return createPortal(
    <>
      <SpotlightOverlay
        active={spotlightOn}
        selector={currentStep.spotlightSelector}
      />
      <LaserPointerCanvas active={laserOn} />

      {/* 顶部极简剧场状态条 */}
      <div className="demo-theater-top-pill" role="status">
        <span className="demo-live-dot" aria-hidden="true" />
        <strong>🎬 汇报剧场模式</strong>
        <span className="demo-top-sep">·</span>
        <span>{storyboard.name}</span>
        <span className="demo-top-sep">·</span>
        <span className="mono">
          {safeIndex + 1}/{totalSteps}
        </span>
        <button
          type="button"
          className={`demo-mode-chip${liveMode ? " is-live" : ""}`}
          title={
            liveMode
              ? "当前为实弹演练模式：允许在标有⚡的幕次真实调用造票接口"
              : "当前为只读导览模式（默认零写库）：仅展示现有真实数据"
          }
          onClick={() => setLiveMode((prev) => !prev)}
        >
          {liveMode ? "⚡ 实弹演练" : "🛡 只读导览"}
        </button>
        <button
          type="button"
          className="demo-top-exit"
          onClick={onClose}
          title="退出剧场模式并还原进入前的页面状态（Esc）"
        >
          退出演示
        </button>
      </div>

      {/* 底部导演控制坞 */}
      <section
        className={`demo-director-dock${dockCollapsed ? " is-collapsed" : ""}`}
        role="region"
        aria-label="汇报剧场导演控制坞"
        data-popup-layer="true"
      >
        <div className="demo-dock-head">
          <div className="demo-story-tabs" role="tablist" aria-label="选择汇报剧本">
            {DEMO_STORYBOARDS.map((board) => (
              <button
                key={board.id}
                type="button"
                role="tab"
                aria-selected={board.id === storyboard.id}
                className={`demo-story-tab${
                  board.id === storyboard.id ? " is-active" : ""
                }`}
                onClick={() => {
                  setStoryboardId(board.id);
                  setStepIndex(0);
                  setAutoPlay(false);
                }}
              >
                <span>{board.name}</span>
                <small>{board.badge}</small>
              </button>
            ))}
          </div>

          <div className="demo-dock-tools">
            <button
              type="button"
              className={`demo-tool-btn${spotlightOn ? " is-on" : ""}`}
              title="切换聚光灯聚焦遮罩（快捷键 S）"
              onClick={() => setSpotlightOn((prev) => !prev)}
            >
              🔦 聚光灯
            </button>
            <button
              type="button"
              className={`demo-tool-btn${laserOn ? " is-on is-laser" : ""}`}
              title="开启演示激光笔（快捷键 L）"
              onClick={() => setLaserOn((prev) => !prev)}
            >
              🔴 激光笔
            </button>
            <button
              type="button"
              className={`demo-tool-btn${notesOpen ? " is-on" : ""}`}
              title="展开/收起演示者口播提词（快捷键 N）"
              onClick={() => setNotesOpen((prev) => !prev)}
            >
              🎙 提词
            </button>
            <button
              type="button"
              className={`demo-tool-btn${autoPlay ? " is-on" : ""}`}
              title="每 8 秒自动推进下一幕"
              onClick={() => setAutoPlay((prev) => !prev)}
            >
              {autoPlay ? "⏸ 暂停" : "▶ 自动"}
            </button>
            <button
              type="button"
              className="demo-tool-btn"
              title={dockCollapsed ? "展开字幕栏" : "折叠字幕栏"}
              onClick={() => setDockCollapsed((prev) => !prev)}
            >
              {dockCollapsed ? "▴ 展开" : "▾ 收起"}
            </button>
          </div>
        </div>

        {!dockCollapsed && (
          <div className="demo-dock-body">
            <div className="demo-subtitle-block">
              <div className="demo-subtitle-kicker">
                <span className="demo-chapter-pill">
                  第 {safeIndex + 1}/{totalSteps} 幕 · {currentStep.chapter}
                </span>
                <h3>{currentStep.title}</h3>
                {liveMode && currentStep.liveAction && (
                  <button
                    type="button"
                    className="demo-live-exec-btn"
                    disabled={liveBusy}
                    onClick={handleRunLiveForge}
                  >
                    {liveBusy ? "正在现场造票…" : currentStep.liveAction.label}
                  </button>
                )}
              </div>
              <p className="demo-caption">{currentStep.caption}</p>

              {liveResult?.packageNo && currentStep.liveAction && (
                <div className="demo-live-result mono">
                  ✓ 实弹已签发：包号 {liveResult.packageNo}（后续票样/星图/泳道幕次将自动展示此票）
                </div>
              )}
              {liveError && (
                <div className="demo-live-error" role="alert">
                  {liveError}
                </div>
              )}

              {notesOpen && currentStep.notes && (
                <div className="demo-speaker-notes">
                  <strong>🎙 口播建议：</strong>
                  <span>{currentStep.notes}</span>
                </div>
              )}
            </div>

            <div className="demo-dock-nav">
              <div className="demo-step-dots" aria-label="幕次进度">
                {storyboard.steps.map((step, idx) => (
                  <button
                    key={step.id}
                    type="button"
                    className={`demo-step-dot${
                      idx === safeIndex
                        ? " is-current"
                        : idx < safeIndex
                          ? " is-done"
                          : ""
                    }`}
                    title={`第 ${idx + 1} 幕：${step.title}`}
                    aria-label={`跳至第 ${idx + 1} 幕：${step.title}`}
                    onClick={() => setStepIndex(idx)}
                  />
                ))}
              </div>
              <div className="demo-nav-buttons">
                <button
                  type="button"
                  className="demo-nav-btn"
                  onClick={goPrev}
                >
                  ← 上一幕
                </button>
                <button
                  type="button"
                  className="demo-nav-btn is-primary"
                  onClick={goNext}
                >
                  {safeIndex + 1 >= totalSteps
                    ? "回到第 1 幕 ↺"
                    : "下一幕 (Space) ▶"}
                </button>
              </div>
            </div>
          </div>
        )}
      </section>
    </>,
    document.body,
  );
}
