import { useCallback, useEffect, useId, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  ROUTE_MATCH_FULL_LABELS,
  formatCompactDeliveryTarget,
  routeMatchPillClass,
} from "../utils/downlinkRouting";
import { ellipsizeByUnits, measureVisualUnits } from "../utils/svgText";
import "../styles/traceAndGraph.css";

const FONT_SANS = '"Segoe UI", "Microsoft YaHei", sans-serif';
const FONT_MONO = 'Consolas, "Courier New", monospace';

const LANE_GAP = 270;
const LANE_W = 192;
const LANE_H = 52;
const TOP_Y = 78;
const ROW_H = 68;
const PAD_X = 128;

function clamp01(v) {
  return v < 0 ? 0 : v > 1 ? 1 : v;
}

function stepAccent(step) {
  if (step.stepStatus === "ERROR") return "#b91c1c";
  if (step.stepStatus === "WARN") return "#c27803";
  if (step.category === "NOTIFY") return "#0f766e";
  return "#1e5aa8";
}

function statusPillMeta(step) {
  if (step.stepStatus === "ERROR") {
    return { label: "异常/失败", cls: "is-red" };
  }
  if (step.stepStatus === "WARN") {
    return { label: "处理中/重试", cls: "is-amber" };
  }
  return { label: "处理成功", cls: "is-green" };
}

/**
 * 实景报文链路「泳道追踪器」弹窗：
 * - 基于后端真实落库的报文、Outbox 投递与协议失败记录绘制纯矢量 SVG viewBox 泳道时序图
 * - 支持任意缩放无损清晰、一键全屏沉浸大屏、60fps 光粒链路回放、Outbox 一键重推与 XML 检视
 */
export function MessageTraceSwimlaneModal({
  open,
  messageInstanceId = null,
  businessCaseId = null,
  protocolFailureId = null,
  onClose,
  onOpenMessage,
  copyText,
}) {
  const uid = useId().replace(/:/g, "");
  const stageRef = useRef(null);
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [filterMode, setFilterMode] = useState("ALL");
  const [selectedKey, setSelectedKey] = useState(null);
  const [isFullscreen, setIsFullscreen] = useState(false);

  // 选中报文的懒加载 XML 载荷
  const [payloadCache, setPayloadCache] = useState({});
  const [payloadLoading, setPayloadLoading] = useState(false);
  const [retryingOutboxId, setRetryingOutboxId] = useState(null);
  const [retryFeedback, setRetryFeedback] = useState("");

  // 矢量 viewBox 平移缩放状态
  const [stageSize, setStageSize] = useState({ width: 780, height: 520 });
  const [zoom, setZoom] = useState(1);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const viewRef = useRef({ zoom: 1, pan: { x: 0, y: 0 } });
  const dragRef = useRef(null);

  // 60fps 光粒回放状态
  const [playing, setPlaying] = useState(false);
  const [playProgress, setPlayProgress] = useState(0);
  const progressRef = useRef(0);
  const rafRef = useRef(null);

  const fetchTrace = useCallback(() => {
    let url = null;
    if (messageInstanceId != null) {
      url = `/api/messages/${messageInstanceId}/trace`;
    } else if (businessCaseId != null) {
      url = `/api/business-cases/${businessCaseId}/trace`;
    } else if (protocolFailureId != null) {
      url = `/api/protocol-failures/${protocolFailureId}/trace`;
    }
    if (!url) return;

    let cancelled = false;
    setLoading(true);
    setError("");
    setRetryFeedback("");
    fetch(url)
      .then(async (res) => {
        if (!res.ok) {
          throw new Error(`加载报文链路失败（HTTP ${res.status}）`);
        }
        return res.json();
      })
      .then((body) => {
        if (cancelled) return;
        setData(body);
        const steps = Array.isArray(body?.steps) ? body.steps : [];
        const focus = steps.find((s) => s.isFocus) || steps[0] || null;
        setSelectedKey(focus?.stepKey ?? null);
        setPlayProgress(steps.length);
        progressRef.current = steps.length;
        setLoading(false);
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err?.message || "加载报文链路失败");
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [messageInstanceId, businessCaseId, protocolFailureId]);

  useEffect(() => {
    if (!open) return undefined;
    setFilterMode("ALL");
    setPlaying(false);
    setPayloadCache({});
    return fetchTrace();
  }, [open, fetchTrace]);

  useEffect(() => {
    viewRef.current = { zoom, pan };
  }, [zoom, pan]);

  useEffect(() => {
    if (!open) return undefined;
    const onKeyDown = (e) => {
      if (e.key === "Escape") {
        e.preventDefault();
        e.stopImmediatePropagation();
        if (isFullscreen) {
          setIsFullscreen(false);
        } else {
          onClose?.();
        }
      }
    };
    window.addEventListener("keydown", onKeyDown, true);
    return () => window.removeEventListener("keydown", onKeyDown, true);
  }, [open, isFullscreen, onClose]);

  const lanes = useMemo(
    () => (Array.isArray(data?.lanes) ? data.lanes : []),
    [data],
  );
  const allSteps = useMemo(
    () => (Array.isArray(data?.steps) ? data.steps : []),
    [data],
  );
  const visibleSteps = useMemo(() => {
    if (filterMode === "CORE") {
      return allSteps.filter((s) => s.category === "CORE");
    }
    if (filterMode === "ERR") {
      return allSteps.filter((s) => s.stepStatus !== "OK");
    }
    return allSteps;
  }, [allSteps, filterMode]);

  const selectedStep = useMemo(() => {
    return (
      visibleSteps.find((s) => s.stepKey === selectedKey) ||
      allSteps.find((s) => s.stepKey === selectedKey) ||
      visibleSteps[0] ||
      allSteps[0] ||
      null
    );
  }, [visibleSteps, allSteps, selectedKey]);

  // 选中正常报文时按需懒加载 XML 载荷
  useEffect(() => {
    if (!open || !selectedStep?.messageInstanceId) return;
    const mid = selectedStep.messageInstanceId;
    if (payloadCache[mid]) return;
    let cancelled = false;
    setPayloadLoading(true);
    fetch(`/api/messages/${mid}/payload`)
      .then((res) => (res.ok ? res.json() : null))
      .then((body) => {
        if (!cancelled && body) {
          setPayloadCache((prev) => ({ ...prev, [mid]: body }));
        }
      })
      .catch(() => {})
      .finally(() => {
        if (!cancelled) setPayloadLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [open, selectedStep?.messageInstanceId, payloadCache]);

  // 几何布局计算
  const layout = useMemo(() => {
    const laneX = new Map();
    lanes.forEach((lane, i) => {
      laneX.set(lane.channelCode, PAD_X + i * LANE_GAP);
    });
    const width = Math.max(660, PAD_X * 2 + Math.max(0, lanes.length - 1) * LANE_GAP);
    const height = Math.max(360, TOP_Y + Math.max(1, visibleSteps.length) * ROW_H + 44);
    return { laneX, width, height };
  }, [lanes, visibleSteps.length]);

  // 监听画布物理尺寸
  useEffect(() => {
    if (!open) return undefined;
    const el = stageRef.current;
    if (!el) return undefined;
    const sync = () => {
      const r = el.getBoundingClientRect();
      if (r.width > 0 && r.height > 0) {
        setStageSize({ width: Math.round(r.width), height: Math.round(r.height) });
      }
    };
    sync();
    if (typeof ResizeObserver !== "undefined") {
      const obs = new ResizeObserver(sync);
      obs.observe(el);
      return () => obs.disconnect();
    }
    return undefined;
  }, [open, isFullscreen, loading]);

  const fitToStage = useCallback(() => {
    const el = stageRef.current;
    if (!el) return;
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return;
    setStageSize({ width: Math.round(rect.width), height: Math.round(rect.height) });
    const scaleX = (rect.width - 28) / layout.width;
    const scaleY = (rect.height - 36) / layout.height;
    const nextZoom = Number(
      Math.max(0.45, Math.min(1.12, Math.min(scaleX, scaleY))).toFixed(3),
    );
    const offsetX = Math.round((rect.width - layout.width * nextZoom) / 2);
    const offsetY = Math.round(
      layout.height * nextZoom < rect.height - 20
        ? (rect.height - layout.height * nextZoom) / 2
        : 12,
    );
    viewRef.current = { zoom: nextZoom, pan: { x: offsetX, y: offsetY } };
    setZoom(nextZoom);
    setPan({ x: offsetX, y: offsetY });
  }, [layout.width, layout.height]);

  useEffect(() => {
    if (!open || loading || !data) return undefined;
    const t = window.setTimeout(fitToStage, 35);
    return () => window.clearTimeout(t);
  }, [open, loading, data, isFullscreen, filterMode, fitToStage]);

  // 非被动原生滚轮缩放（围绕光标无损矢量缩放）
  useEffect(() => {
    if (!open) return undefined;
    const el = stageRef.current;
    if (!el) return undefined;
    const onWheel = (e) => {
      const shouldZoom = isFullscreen || e.ctrlKey || e.metaKey;
      if (!shouldZoom) return;
      e.preventDefault();
      e.stopPropagation();
      const rect = el.getBoundingClientRect();
      const cx = e.clientX - rect.left;
      const cy = e.clientY - rect.top;
      const { zoom: curZ, pan: curP } = viewRef.current;
      const unit = e.deltaMode === 1 ? e.deltaY * 28 : e.deltaY;
      const factor = Math.exp(-Math.max(-140, Math.min(140, unit)) * 0.0018);
      const nextZ = Number(Math.max(0.35, Math.min(2.6, curZ * factor)).toFixed(3));
      const wx = (cx - curP.x) / curZ;
      const wy = (cy - curP.y) / curZ;
      const nextP = { x: Math.round(cx - wx * nextZ), y: Math.round(cy - wy * nextZ) };
      viewRef.current = { zoom: nextZ, pan: nextP };
      setZoom(nextZ);
      setPan(nextP);
    };
    el.addEventListener("wheel", onWheel, { passive: false });
    return () => el.removeEventListener("wheel", onWheel);
  }, [open, isFullscreen, loading]);

  // 60fps 光粒回放循环
  useEffect(() => {
    if (!playing || visibleSteps.length === 0) return undefined;
    let lastTs = null;
    const tick = (now) => {
      if (lastTs == null) lastTs = now;
      const dt = Math.min(now - lastTs, 64);
      lastTs = now;
      const next = progressRef.current + dt / 820;
      if (next >= visibleSteps.length) {
        progressRef.current = visibleSteps.length;
        setPlayProgress(visibleSteps.length);
        setPlaying(false);
        rafRef.current = null;
        return;
      }
      progressRef.current = next;
      setPlayProgress(next);
      const activeIdx = Math.min(visibleSteps.length - 1, Math.floor(next));
      if (visibleSteps[activeIdx]) {
        setSelectedKey(visibleSteps[activeIdx].stepKey);
      }
      rafRef.current = window.requestAnimationFrame(tick);
    };
    rafRef.current = window.requestAnimationFrame(tick);
    return () => {
      if (rafRef.current != null) window.cancelAnimationFrame(rafRef.current);
      rafRef.current = null;
    };
  }, [playing, visibleSteps]);

  const handleRetryOutbox = async (outboxId) => {
    if (!outboxId) return;
    setRetryingOutboxId(outboxId);
    setRetryFeedback("");
    try {
      const res = await fetch(`/api/downlinks/${outboxId}/retry`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ reason: "报文泳道追踪器手动触发立即重推" }),
      });
      if (!res.ok) {
        throw new Error(`重推失败（HTTP ${res.status}）`);
      }
      setRetryFeedback("已提交重推，正在刷新链路状态…");
      window.setTimeout(() => {
        fetchTrace();
      }, 600);
    } catch (err) {
      setRetryFeedback(err?.message || "重推失败");
    } finally {
      setRetryingOutboxId(null);
    }
  };

  if (!open) return null;

  const summary = data?.summary ?? null;
  const safeZoom = Math.max(0.1, zoom);
  const vbX = -pan.x / safeZoom;
  const vbY = -pan.y / safeZoom;
  const vbW = Math.max(100, stageSize.width) / safeZoom;
  const vbH = Math.max(100, stageSize.height) / safeZoom;
  const isAnimating = playing || playProgress < visibleSteps.length - 0.01;

  const selectedPayload = selectedStep?.messageInstanceId
    ? payloadCache[selectedStep.messageInstanceId]
    : null;
  const xmlText =
    selectedPayload?.rawXml ||
    selectedPayload?.normalizedXml ||
    selectedStep?.rawXml ||
    "";

  return createPortal(
    <div
      className={`gt-modal-layer${isFullscreen ? " is-fullscreen" : ""}`}
      role="presentation"
      onMouseDown={(e) => {
        if (!isFullscreen && e.target === e.currentTarget) onClose?.();
      }}
    >
      <div
        className="gt-modal-card"
        role="dialog"
        aria-modal="true"
        aria-label="实景报文链路泳道追踪器"
      >
        {/* 顶栏 */}
        <div className="gt-modal-header">
          <div className="gt-modal-title-group">
            <h2>⚡ 实景报文链路泳道追踪器</h2>
            <span className="gt-tag is-blue">纯矢量实时追踪</span>
            {summary?.businessTypeLabel && (
              <span className="gt-tag is-indigo">{summary.businessTypeLabel}</span>
            )}
            {summary?.businessCaseId && (
              <span className="mono" style={{ fontSize: 12, color: "#5f7285" }}>
                CASE #{summary.businessCaseId}
              </span>
            )}
          </div>
          <div className="gt-modal-header-actions">
            <button
              type="button"
              className="gt-btn"
              onClick={fetchTrace}
              title="重新读取最新链路与 Outbox 状态"
            >
              ↻ 刷新链路
            </button>
            <button
              type="button"
              className="gt-btn-primary"
              onClick={() => setIsFullscreen((v) => !v)}
            >
              {isFullscreen ? "✕ 退出全屏" : "⛶ 全屏大屏"}
            </button>
            <button type="button" className="gt-btn-ghost" onClick={onClose}>
              关闭
            </button>
          </div>
        </div>

        <div className="gt-modal-body">
          {loading && <p className="empty">正在串联上下行报文、Outbox 投递与异常留痕…</p>}
          {error && <p className="public-control-error">{error}</p>}

          {!loading && !error && summary && (
            <>
              {/* 链路健康状态横幅 */}
              <div
                className={`gt-health-banner ${
                  summary.overallStatus === "HAS_ERROR"
                    ? "is-err"
                    : summary.overallStatus === "IN_PROGRESS"
                      ? "is-warn"
                      : "is-ok"
                }`}
              >
                <div className="gt-toolbar-group">
                  <strong>
                    {summary.overallStatus === "HAS_ERROR"
                      ? `▲ 检测到 ${summary.failedCount} 处处理或投递卡点`
                      : summary.overallStatus === "IN_PROGRESS"
                        ? `⏳ 链路进行中（${summary.warningCount} 步待完成/重试）`
                        : "● 全链路畅通无阻断"}
                  </strong>
                  {summary.packageNo && (
                    <span className="mono" style={{ opacity: 0.88 }}>
                      票包 {summary.packageNo}
                    </span>
                  )}
                  {Number(summary.chaosHitCount ?? 0) > 0 && (
                    <span className="gt-chaos-banner-pill">
                      🌪️ 混沌注入命中 {summary.chaosHitCount} 次
                    </span>
                  )}
                </div>
                <span className="mono" style={{ fontWeight: 700 }}>
                  共 {summary.totalSteps} 条交互 · 跨度 {summary.totalDurationMs ?? 0} ms
                </span>
              </div>

              {/* 筛选与回放控制栏 */}
              <div className="gt-toolbar-strip">
                <div className="gt-toolbar-group">
                  <button
                    type="button"
                    className={`gt-btn${filterMode === "ALL" ? " is-active" : ""}`}
                    onClick={() => setFilterMode("ALL")}
                  >
                    全部报文（{allSteps.length}）
                  </button>
                  <button
                    type="button"
                    className={`gt-btn${filterMode === "CORE" ? " is-active" : ""}`}
                    onClick={() => setFilterMode("CORE")}
                  >
                    仅核心业务
                  </button>
                  <button
                    type="button"
                    className={`gt-btn${filterMode === "ERR" ? " is-active" : ""}`}
                    onClick={() => setFilterMode("ERR")}
                  >
                    仅异常/告警（{summary.failedCount + summary.warningCount}）
                  </button>
                </div>

                <div className="gt-toolbar-group">
                  <button
                    type="button"
                    className="gt-btn-primary"
                    disabled={visibleSteps.length === 0}
                    onClick={() => {
                      if (playing) {
                        setPlaying(false);
                      } else {
                        progressRef.current = 0;
                        setPlayProgress(0);
                        setPlaying(true);
                      }
                    }}
                  >
                    {playing ? "❚❚ 暂停回放" : "▶ 链路光粒回放"}
                  </button>
                  {isAnimating && (
                    <button
                      type="button"
                      className="gt-btn"
                      onClick={() => {
                        setPlaying(false);
                        progressRef.current = visibleSteps.length;
                        setPlayProgress(visibleSteps.length);
                      }}
                    >
                      显示全部
                    </button>
                  )}
                </div>
              </div>

              {/* 主体：左纯矢量泳道图 + 右报文检视面板 */}
              <div className="gt-trace-split">
                <div
                  ref={stageRef}
                  className="gt-vector-stage"
                  onPointerDown={(e) => {
                    if (
                      e.target.closest("[data-step-interactive='true']") ||
                      e.target.closest(".gt-float-tools")
                    ) {
                      return;
                    }
                    dragRef.current = {
                      sx: e.clientX,
                      sy: e.clientY,
                      ox: pan.x,
                      oy: pan.y,
                    };
                  }}
                  onPointerMove={(e) => {
                    if (!dragRef.current) return;
                    const np = {
                      x: dragRef.current.ox + (e.clientX - dragRef.current.sx),
                      y: dragRef.current.oy + (e.clientY - dragRef.current.sy),
                    };
                    viewRef.current = { ...viewRef.current, pan: np };
                    setPan(np);
                  }}
                  onPointerUp={() => {
                    dragRef.current = null;
                  }}
                  onPointerLeave={() => {
                    dragRef.current = null;
                  }}
                >
                  <div className="gt-float-tools">
                    <button
                      type="button"
                      className="gt-float-icon-btn"
                      onClick={() =>
                        setZoom((z) => Number(Math.max(0.35, z - 0.14).toFixed(3)))
                      }
                    >
                      －
                    </button>
                    <span className="gt-zoom-badge">
                      {Math.round(zoom * 100)}%
                    </span>
                    <button
                      type="button"
                      className="gt-float-icon-btn"
                      onClick={() =>
                        setZoom((z) => Number(Math.min(2.6, z + 0.14).toFixed(3)))
                      }
                    >
                      ＋
                    </button>
                    <span className="gt-float-divider" />
                    <button
                      type="button"
                      className="gt-float-fit-btn"
                      onClick={fitToStage}
                    >
                      适应画布
                    </button>
                  </div>

                  <svg
                    className="gt-vector-svg"
                    width={stageSize.width}
                    height={stageSize.height}
                    viewBox={`${vbX} ${vbY} ${vbW} ${vbH}`}
                    role="img"
                    aria-label="实景报文泳道矢量时序图"
                  >
                    <defs>
                      <filter
                        id={`traceShadow-${uid}`}
                        x="-8%"
                        y="-10%"
                        width="116%"
                        height="128%"
                      >
                        <feDropShadow
                          dx="0"
                          dy="2"
                          stdDeviation="2"
                          floodColor="#172033"
                          floodOpacity="0.06"
                        />
                      </filter>
                    </defs>

                    {/* 泳道参与方表头与生命线 */}
                    {lanes.map((lane) => {
                      const lx = layout.laneX.get(lane.channelCode) ?? PAD_X;
                      const isEx = lane.role === "EXCHANGE";
                      const subLabel =
                        lane.role === "EXCHANGE"
                          ? "中枢服务 · 000000"
                          : `${lane.internal ? "虚拟模拟渠道" : "外部联调渠道"} · ${lane.channelCode}`;
                      return (
                        <g key={lane.channelCode}>
                          <line
                            x1={lx}
                            y1={TOP_Y}
                            x2={lx}
                            y2={layout.height - 18}
                            stroke={isEx ? "#8bb0d8" : "#cbd8e6"}
                            strokeWidth={isEx ? 2 : 1.4}
                            strokeDasharray={isEx ? undefined : "5 4"}
                          />
                          <rect
                            x={lx - LANE_W / 2}
                            y={14}
                            width={LANE_W}
                            height={LANE_H}
                            rx="9"
                            fill={isEx ? "#eef5ff" : "#ffffff"}
                            stroke={isEx ? "#1e5aa8" : "#cbd8e6"}
                            strokeWidth={isEx ? 1.6 : 1.1}
                            filter={`url(#traceShadow-${uid})`}
                          />
                          <text
                            x={lx}
                            y={35}
                            textAnchor="middle"
                            fontFamily={FONT_SANS}
                            fontSize="12.5"
                            fontWeight="700"
                            fill={isEx ? "#184b8c" : "#162536"}
                          >
                            {ellipsizeByUnits(lane.label, 12.5)}
                          </text>
                          <text
                            x={lx}
                            y={53}
                            textAnchor="middle"
                            fontFamily={FONT_MONO}
                            fontSize="11"
                            fill="#5f7285"
                          >
                            {ellipsizeByUnits(subLabel, 18)}
                          </text>
                        </g>
                      );
                    })}

                    {/* 实景报文箭头 */}
                    {visibleSteps.map((st, idx) => {
                      const localT = isAnimating ? clamp01(playProgress - idx) : 1;
                      if (isAnimating && localT <= 0.01) return null;

                      const y = TOP_Y + 34 + idx * ROW_H;
                      const x1 = layout.laneX.get(st.fromChannel) ?? PAD_X;
                      const x2 = layout.laneX.get(st.toChannel) ?? PAD_X;
                      const isSelf = Math.abs(x2 - x1) < 2;
                      const dir = x2 >= x1 ? 1 : -1;
                      const isSel = selectedStep?.stepKey === st.stepKey;
                      const color = stepAccent(st);
                      const midX = isSelf ? x1 + 66 : (x1 + x2) / 2;

                      const rawLabel = `#${st.seq} ${st.messageCode} · ${st.messageName}`;
                      const label = ellipsizeByUnits(rawLabel, 19);
                      const pillW = Math.max(
                        126,
                        Math.min(242, Math.ceil(measureVisualUnits(label) * 11 + 22)),
                      );

                      const stepOutboxes = Array.isArray(st.outboxes) && st.outboxes.length > 0
                        ? st.outboxes
                        : st.outbox
                          ? [st.outbox]
                          : [];
                      const compactRoute = st.outbox
                        ? formatCompactDeliveryTarget({
                            endpointUrl: st.outbox.endpointUrl,
                            routeMatchType: st.outbox.routeMatchType,
                            routeMatchLabel: st.outbox.routeMatchLabel,
                            targetCount: stepOutboxes.length,
                          })
                        : null;
                      const routeSuffix = compactRoute?.shortText
                        ? ` · → ${compactRoute.shortText}`
                        : "";
                      const chaosList = Array.isArray(st.chaosEvents) ? st.chaosEvents : [];
                      const hasChaos = chaosList.length > 0;
                      const chaosBadgeText = hasChaos
                        ? `🌪️ 混沌注入：${chaosList[0].faultLabel || chaosList[0].faultType}${
                            chaosList.length > 1 ? ` ×${chaosList.length}` : ""
                          }`
                        : "";
                      const footText = hasChaos
                        ? `${chaosBadgeText}${routeSuffix}`
                        : st.stepKind === "PROTOCOL_FAILURE"
                          ? `⚠ ${st.failure?.failureStage || "PROTOCOL"} · ${st.failure?.errorCode || "FAILED"}`
                          : st.outbox?.sendStatus === "FAILED" ||
                              st.outbox?.sendStatus === "RETRY_WAIT"
                            ? `⚠ Outbox ${st.outbox.sendStatus} (${st.outbox.retryCount ?? 0}/${st.outbox.maxRetryCount ?? 3})${routeSuffix}`
                            : `${(st.timestamp || "").slice(11)} · ${st.durationMs ?? 0}ms${
                                st.processingResultCode ? ` · ${st.processingResultCode}` : ""
                              }${routeSuffix}`;
                      const stepTooltip = [
                        `#${st.seq} ${st.messageCode} ${st.messageName}`,
                        hasChaos ? chaosList.map((c) => c.actionSummary).join(" / ") : "",
                        compactRoute?.tooltip || "",
                      ]
                        .filter(Boolean)
                        .join("\n");

                      const drawU = localT < 1 ? clamp01(localT / 0.72) : 1;
                      const curEndX = isSelf ? x1 : x1 + (x2 - x1) * drawU;

                      return (
                        <g
                          key={st.stepKey}
                          data-step-interactive="true"
                          style={{ cursor: "pointer" }}
                          onClick={() => setSelectedKey(st.stepKey)}
                        >
                          <title>{stepTooltip}</title>
                          {isSel && (
                            <rect
                              x={18}
                              y={y - 25}
                              width={layout.width - 36}
                              height={50}
                              rx="8"
                              fill="rgba(30,90,168,0.065)"
                              stroke="rgba(30,90,168,0.22)"
                              strokeWidth="1"
                            />
                          )}

                          {isSelf ? (
                            <path
                              d={`M ${x1} ${y - 8} C ${x1 + 52} ${y - 8}, ${x1 + 52} ${y + 8}, ${x1 + 6} ${y + 8}`}
                              fill="none"
                              stroke={color}
                              strokeWidth={isSel ? 2.4 : 1.8}
                            />
                          ) : (
                            <>
                              <line
                                x1={x1 + dir * 5}
                                y1={y}
                                x2={curEndX - dir * (drawU >= 0.99 ? 8 : 0)}
                                y2={y}
                                stroke={color}
                                strokeWidth={isSel ? 2.6 : 1.85}
                                strokeDasharray={
                                  st.category === "NOTIFY" && !isSel ? "5 3" : undefined
                                }
                                className={
                                  isSel && st.stepStatus === "OK" && drawU >= 0.99
                                    ? "gt-flow-dash"
                                    : ""
                                }
                              />
                              <circle cx={x1} cy={y} r="3.8" fill={color} />
                              {drawU >= 0.99 ? (
                                <polygon
                                  points={`${x2 - dir * 3},${y} ${x2 - dir * 12},${y - 4.5} ${x2 - dir * 12},${y + 4.5}`}
                                  fill={color}
                                />
                              ) : (
                                <g>
                                  <circle cx={curEndX} cy={y} r="9" fill={color} opacity="0.22" />
                                  <circle cx={curEndX} cy={y} r="4.2" fill={color} />
                                </g>
                              )}
                              {st.stepStatus === "ERROR" && drawU >= 0.99 && (
                                <circle
                                  cx={x2 - dir * 4}
                                  cy={y}
                                  r="8"
                                  fill="none"
                                  stroke="#b91c1c"
                                  strokeWidth="2"
                                  className="gt-pulse-ring"
                                />
                              )}
                            </>
                          )}

                          {/* 报文标签胶囊 */}
                          <rect
                            x={midX - pillW / 2}
                            y={y - 22}
                            width={pillW}
                            height={21}
                            rx="10.5"
                            fill={isSel ? color : "#ffffff"}
                            stroke={color}
                            strokeWidth="1"
                          />
                          <text
                            x={midX}
                            y={y - 8}
                            textAnchor="middle"
                            fontFamily={FONT_SANS}
                            fontSize="11"
                            fontWeight="700"
                            fill={isSel ? "#ffffff" : color}
                          >
                            {label}
                          </text>

                          {/* 耗时 / 投递状态 / 混沌注入脚标 */}
                          <text
                            x={midX}
                            y={y + 15}
                            textAnchor="middle"
                            fontFamily={FONT_MONO}
                            fontSize="10.5"
                            fontWeight={hasChaos ? "700" : "400"}
                            fill={
                              hasChaos || st.stepStatus === "ERROR"
                                ? "#b91c1c"
                                : "#5f7285"
                            }
                          >
                            {ellipsizeByUnits(footText, 36)}
                          </text>
                        </g>
                      );
                    })}
                  </svg>

                  <div className="gt-corner-bar">
                    <span className="gt-corner-badge">
                      点击任意箭头查看 191B/XML/Outbox 明细
                    </span>
                    <span className="gt-corner-badge">
                      {isFullscreen
                        ? "拖拽平移 · 滚轮直接无损缩放 · Esc 退出全屏"
                        : "拖拽平移 · Ctrl + 滚轮无损缩放"}
                    </span>
                  </div>
                </div>

                {/* 右侧深度检视面板 */}
                <aside className="gt-inspector-panel">
                  {selectedStep ? (
                    <>
                      <div className="gt-inspector-head">
                        <div style={{ minWidth: 0 }}>
                          <span className="gt-tag is-blue mono">
                            {selectedStep.messageCode}
                          </span>
                          <div
                            style={{
                              fontWeight: 700,
                              fontSize: 13.5,
                              color: "#162536",
                              marginTop: 4,
                            }}
                          >
                            #{selectedStep.seq} {selectedStep.messageName}
                          </div>
                        </div>
                        <span
                          className={`gt-tag ${statusPillMeta(selectedStep).cls}`}
                        >
                          {statusPillMeta(selectedStep).label}
                        </span>
                      </div>

                      <div className="gt-kv-grid">
                        <span className="gt-kv-label">通信方向</span>
                        <span className="gt-kv-val">
                          {selectedStep.fromDisplayName} ({selectedStep.fromChannel}) →{" "}
                          {selectedStep.toDisplayName} ({selectedStep.toChannel})
                        </span>
                        <span className="gt-kv-label">33位 MsgId</span>
                        <span className="gt-kv-val mono">
                          {selectedStep.messageId || "-"}
                        </span>
                        {selectedStep.originalMessageId && (
                          <>
                            <span className="gt-kv-label">原报文 ID</span>
                            <span className="gt-kv-val mono">
                              {selectedStep.originalMessageId}
                              {selectedStep.originalMessageCode
                                ? ` (${selectedStep.originalMessageCode})`
                                : ""}
                            </span>
                          </>
                        )}
                        <span className="gt-kv-label">时间 / 耗时</span>
                        <span className="gt-kv-val mono">
                          {selectedStep.timestamp || "-"} · {selectedStep.durationMs ?? 0} ms
                        </span>
                        <span className="gt-kv-label">处理结果</span>
                        <span className="gt-kv-val mono">
                          {selectedStep.processingStatus || "-"}
                          {selectedStep.processingResultCode
                            ? ` / ${selectedStep.processingResultCode}`
                            : ""}
                        </span>
                        <span className="gt-kv-label">签名/体长</span>
                        <span className="gt-kv-val mono">
                          {selectedStep.signatureResult || "-"}
                          {selectedStep.bodyLength != null
                            ? ` · ${selectedStep.bodyLength} B`
                            : ""}
                        </span>
                      </div>

                      {/* 混沌工程故障注入红标留痕 */}
                      {Array.isArray(selectedStep.chaosEvents) &&
                        selectedStep.chaosEvents.length > 0 && (
                          <div className="gt-chaos-card">
                            <div className="gt-chaos-card-title">
                              🌪️ 混沌工程注入留痕（共 {selectedStep.chaosEvents.length} 次）
                            </div>
                            {selectedStep.chaosEvents.map((ce) => (
                              <div key={ce.eventId} className="gt-chaos-event-item">
                                <div className="gt-chaos-event-head">
                                  <span>
                                    规则 #{ce.ruleId} · {ce.faultLabel || ce.faultType}
                                  </span>
                                  <span className="mono" style={{ fontSize: 10.5 }}>
                                    {ce.direction === "INBOUND" ? "上行" : "下行"}
                                    {ce.outboxTaskId ? ` · Outbox #${ce.outboxTaskId}` : ""}
                                  </span>
                                </div>
                                <div>{ce.actionSummary}</div>
                              </div>
                            ))}
                          </div>
                        )}

                      {/* 协议失败详情 */}
                      {selectedStep.failure && (
                        <div className="gt-attempt-row is-err" style={{ flexDirection: "column", alignItems: "flex-start" }}>
                          <strong>
                            协议阻断：{selectedStep.failure.failureStage} /{" "}
                            {selectedStep.failure.errorCode}
                          </strong>
                          <span>{selectedStep.failure.errorMessage}</span>
                        </div>
                      )}

                      {/* Outbox 下行投递诊断与一键重推（兼容单目标与全市场广播多目标） */}
                      {(() => {
                        const outboxList =
                          Array.isArray(selectedStep.outboxes) &&
                          selectedStep.outboxes.length > 0
                            ? selectedStep.outboxes
                            : selectedStep.outbox
                              ? [selectedStep.outbox]
                              : [];
                        if (outboxList.length === 0) return null;
                        return (
                          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
                            {outboxList.length > 1 && (
                              <div className="gt-outbox-multi-note">
                                全市场广播扇出 · 共 {outboxList.length} 个外部投递目标
                              </div>
                            )}
                            {outboxList.map((ob) => {
                              const obAttempts = Array.isArray(ob.attempts) ? ob.attempts : [];
                              const routeLabel =
                                ob.routeMatchLabel ||
                                ROUTE_MATCH_FULL_LABELS[ob.routeMatchType] ||
                                (ob.endpointUrl ? "历史路由（未记录级别）" : "未配置回调地址");
                              return (
                                <div
                                  key={ob.outboxId}
                                  className="gt-outbox-card"
                                >
                                  <div
                                    style={{
                                      display: "flex",
                                      alignItems: "center",
                                      justifyContent: "space-between",
                                      gap: 6,
                                    }}
                                  >
                                    <strong style={{ fontSize: 12, color: "#182738" }}>
                                      Outbox #{ob.outboxId}
                                      {ob.targetParticipantCode
                                        ? ` · ${ob.targetParticipantCode}`
                                        : ""}
                                    </strong>
                                    <span
                                      className={`gt-tag ${
                                        ob.sendStatus === "SENT"
                                          ? "is-green"
                                          : ob.sendStatus === "FAILED"
                                            ? "is-red"
                                            : "is-amber"
                                      }`}
                                    >
                                      {ob.sendStatus}
                                    </span>
                                  </div>
                                  <div className="gt-kv-grid">
                                    <span className="gt-kv-label">路由命中</span>
                                    <span className="gt-kv-val">
                                      <span
                                        className={`sr-pill is-wrap ${routeMatchPillClass(
                                          ob.routeMatchType,
                                        )}`}
                                      >
                                        {routeLabel}
                                      </span>
                                    </span>
                                    <span className="gt-kv-label">目标地址</span>
                                    <span className="gt-kv-val mono gt-kv-copy-row">
                                      <span>{ob.endpointUrl || "未配置回调地址"}</span>
                                      {ob.endpointUrl && copyText && (
                                        <button
                                          type="button"
                                          className="gt-btn"
                                          style={{
                                            height: 20,
                                            padding: "0 6px",
                                            fontSize: 11,
                                            flexShrink: 0,
                                          }}
                                          onClick={() =>
                                            copyText(ob.endpointUrl, "目标地址已复制")
                                          }
                                        >
                                          复制
                                        </button>
                                      )}
                                    </span>
                                    <span className="gt-kv-label">重试进度</span>
                                    <span className="gt-kv-val mono">
                                      {ob.retryCount ?? 0} / {ob.maxRetryCount ?? 3}
                                    </span>
                                    {ob.lastErrorMessage && (
                                      <>
                                        <span className="gt-kv-label">最近报错</span>
                                        <span
                                          className="gt-kv-val"
                                          style={{ color: "#b91c1c", fontWeight: 600 }}
                                        >
                                          {ob.lastErrorCode ? `[${ob.lastErrorCode}] ` : ""}
                                          {ob.lastErrorMessage}
                                        </span>
                                      </>
                                    )}
                                  </div>
                                  {obAttempts.length > 0 && (
                                    <div className="gt-attempt-list">
                                      {obAttempts.map((a, aIdx) => {
                                        const prev = aIdx > 0 ? obAttempts[aIdx - 1] : null;
                                        const urlChanged =
                                          Boolean(a.endpointUrl) &&
                                          Boolean(prev?.endpointUrl) &&
                                          a.endpointUrl !== prev.endpointUrl;
                                        const seqNo = aIdx + 1;
                                        return (
                                          <div
                                            key={a.id ?? `${ob.outboxId}-${a.attemptNo}-${aIdx}`}
                                            className={`gt-attempt-row is-stacked${
                                              a.resultStatus !== "SUCCESS" ? " is-err" : ""
                                            }`}
                                          >
                                            <div className="gt-attempt-row-top">
                                              <span className="mono">
                                                第 {seqNo} 次
                                                {a.attemptNo != null && a.attemptNo !== seqNo
                                                  ? `（本轮 #${a.attemptNo}）`
                                                  : ""}{" "}
                                                · HTTP {a.httpStatus ?? "-"}
                                              </span>
                                              <span className="mono">
                                                {a.durationMs ?? 0} ms · {a.resultStatus}
                                              </span>
                                            </div>
                                            <div className="gt-attempt-row-route">
                                              {a.routeMatchLabel && (
                                                <span
                                                  className={`sr-pill is-wrap ${routeMatchPillClass(
                                                    a.routeMatchType,
                                                  )}`}
                                                >
                                                  {a.routeMatchLabel}
                                                </span>
                                              )}
                                              <span className="mono gt-attempt-url">
                                                {a.endpointUrl || "（历史尝试未记录地址快照）"}
                                              </span>
                                              {urlChanged && (
                                                <span className="delivery-url-changed-tag">
                                                  地址已变更
                                                </span>
                                              )}
                                            </div>
                                          </div>
                                        );
                                      })}
                                    </div>
                                  )}
                                  {(ob.sendStatus === "FAILED" ||
                                    ob.sendStatus === "RETRY_WAIT" ||
                                    ob.sendStatus === "PENDING") && (
                                    <button
                                      type="button"
                                      className="gt-btn-primary"
                                      disabled={retryingOutboxId === ob.outboxId}
                                      onClick={() => handleRetryOutbox(ob.outboxId)}
                                    >
                                      {retryingOutboxId === ob.outboxId
                                        ? "正在重推…"
                                        : `↻ 立即重推 Outbox #${ob.outboxId}`}
                                    </button>
                                  )}
                                </div>
                              );
                            })}
                            {retryFeedback && (
                              <small style={{ color: "#1e5aa8" }}>
                                {retryFeedback}
                              </small>
                            )}
                          </div>
                        );
                      })()}

                      {/* XML 报文体预览 */}
                      <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
                        <div
                          style={{
                            display: "flex",
                            alignItems: "center",
                            justifyContent: "space-between",
                          }}
                        >
                          <strong style={{ fontSize: 12, color: "#182738" }}>
                            XML 报文内容
                          </strong>
                          {xmlText && copyText && (
                            <button
                              type="button"
                              className="gt-btn"
                              style={{ height: 22, padding: "0 7px", fontSize: 11 }}
                              onClick={() => copyText(xmlText, "报文 XML 已复制")}
                            >
                              复制 XML
                            </button>
                          )}
                        </div>
                        <pre className="gt-xml-preview mono">
                          {payloadLoading
                            ? "正在加载报文 XML…"
                            : xmlText || "（该记录无 XML 载荷）"}
                        </pre>
                      </div>

                      {selectedStep.messageInstanceId && onOpenMessage && (
                        <button
                          type="button"
                          className="gt-btn-ghost"
                          onClick={() => {
                            setIsFullscreen(false);
                            onClose?.();
                            onOpenMessage(selectedStep.messageInstanceId);
                          }}
                        >
                          在「报文查询」中打开完整详情 →
                        </button>
                      )}
                    </>
                  ) : (
                    <p className="empty">点击左侧任意报文箭头查看详细诊断信息</p>
                  )}
                </aside>
              </div>
            </>
          )}
        </div>
      </div>
    </div>,
    document.body,
  );
}
