import { useCallback, useEffect, useId, useMemo, useState } from "react";
import { createPortal } from "react-dom";
import { MessageTraceSwimlaneModal } from "./MessageTraceSwimlaneModal";
import { formatAmount } from "../utils/formatters";
import "../styles/recourseMap.css";

const FONT_SANS = '"Segoe UI", "Microsoft YaHei", sans-serif';
const FONT_MONO = 'Consolas, "Courier New", monospace';

const RECOURSE_STATUS_LABELS = {
  NOTIFIED: "已通知待清偿",
  PENDING: "待处理",
  WAIT_SETTLEMENT: "待同意清偿",
  SETTLEMENT_PENDING: "清偿处理中",
  SETTLED: "已全额清偿",
  COMPLETED: "已清偿完成",
  PARTIALLY_SETTLED: "部分清偿",
  CLEARING_FAILED: "清算失败",
  CANCELED: "已撤销",
};

const SHIELD_THEME = {
  ELIGIBLE: {
    stroke: "#15803d",
    fill: "#f0fdf4",
    badgeBg: "#dcfce7",
    badgeFg: "#15803d",
    edge: "#16a34a",
    pillCls: "is-eligible",
  },
  IN_PROGRESS: {
    stroke: "#d97706",
    fill: "#fffbeb",
    badgeBg: "#fef3c7",
    badgeFg: "#b45309",
    edge: "#d97706",
    pillCls: "is-in-progress",
  },
  SETTLED: {
    stroke: "#1e5aa8",
    fill: "#eff6ff",
    badgeBg: "#dbeafe",
    badgeFg: "#1d4ed8",
    edge: "#2563eb",
    pillCls: "is-settled",
  },
  RESTRICTED: {
    stroke: "#94a3b8",
    fill: "#f8fafc",
    badgeBg: "#fee2e2",
    badgeFg: "#991b1b",
    edge: "#94a3b8",
    pillCls: "is-restricted",
  },
};

function clipText(text, maxChars) {
  const s = String(text ?? "").trim();
  if (!s) return "-";
  return s.length > maxChars ? `${s.slice(0, maxChars - 1)}…` : s;
}

function bannerClassForMode(mode) {
  if (mode === "ELIGIBLE_RECOURSE") return "is-eligible";
  if (mode === "BLOCKED_RISK") return "is-blocked";
  if (mode === "CLOSED_VIEW") return "is-closed";
  return "is-preview";
}

function modeIconFor(mode) {
  if (mode === "ELIGIBLE_RECOURSE") return "⚡";
  if (mode === "BLOCKED_RISK") return "⛔";
  if (mode === "CLOSED_VIEW") return "📜";
  return "🔍";
}

/**
 * 追索权连带责任地图弹窗：
 * - 基于 GET /api/bills/{billId}/recourse-map 绘制纯矢量责任盾牌图
 * - 区分「实战追索模式」（可点选绿盾直接经由 POST /api/business-initiation 发起 NES.012）与「拒付预演模式」
 * - 完整可视化保证人连带、OP01 有限追索与《票据法》第 69 条回头票受限规则
 */
export function RecourseLiabilityModal({
  open,
  billId,
  onClose,
  onOpenMessage,
  copyText,
  showNotice,
  onRecourseInitiated,
}) {
  const uid = useId().replace(/:/g, "");
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [selectedShieldId, setSelectedShieldId] = useState(null);
  const [recourseCategory, setRecourseCategory] = useState("BC14");
  const [submitting, setSubmitting] = useState(false);
  const [actionFeedback, setActionFeedback] = useState(null);
  const [traceTarget, setTraceTarget] = useState(null);

  const loadMap = useCallback(async () => {
    if (!billId) return;
    setLoading(true);
    setError("");
    try {
      const response = await fetch(`/api/bills/${billId}/recourse-map`);
      if (!response.ok) {
        const body = await response.json().catch(() => ({}));
        throw new Error(body.message || `HTTP ${response.status}`);
      }
      const payload = await response.json();
      setData(payload);
      setRecourseCategory(payload?.summary?.recommendedCategory || "BC14");
      const shields = payload?.shields || [];
      setSelectedShieldId((prev) => {
        if (prev && shields.some((s) => s.id === prev)) return prev;
        return shields[0]?.id ?? null;
      });
    } catch (err) {
      setError(`加载追索权连带责任地图失败：${err.message || "网络异常"}`);
    } finally {
      setLoading(false);
    }
  }, [billId]);

  useEffect(() => {
    if (!open || !billId) return;
    setActionFeedback(null);
    loadMap();
  }, [open, billId, loadMap]);

  useEffect(() => {
    if (!open) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        if (traceTarget) return;
        event.preventDefault();
        event.stopPropagation();
        if (!submitting) {
          onClose?.();
        }
      }
    };
    document.addEventListener("keydown", handleKeyDown, true);
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", handleKeyDown, true);
      document.body.style.overflow = prevOverflow;
    };
  }, [open, submitting, traceTarget, onClose]);

  const shields = useMemo(() => data?.shields || [], [data]);
  const summary = data?.summary || null;
  const backEndorsement = data?.backEndorsement || null;
  const recourser = data?.recourser || null;
  const recourseHistory = useMemo(() => data?.recourseHistory || [], [data]);

  const selectedShield = useMemo(
    () => shields.find((s) => s.id === selectedShieldId) || shields[0] || null,
    [shields, selectedShieldId],
  );

  // 计算纯矢量 SVG 排布坐标：左侧持票人主节点 + 右侧按状态分层的盾牌阵列
  const layout = useMemo(() => {
    const svgW = 1040;
    const leftX = 32;
    const leftW = 248;
    const leftH = 156;
    const rightX = 486;
    const cardW = 520;
    const cardH = 74;
    const cardGap = 12;
    const groupHeaderH = 26;
    const groupGap = 16;

    const groups = [
      {
        key: "ELIGIBLE",
        title: "可跳跃追索责任主体（按顺位）",
        color: "#15803d",
        items: shields.filter((s) => s.status === "ELIGIBLE"),
      },
      {
        key: "ACTIVE_OR_SETTLED",
        title: "追索中 / 已清偿责任主体",
        color: "#1e5aa8",
        items: shields.filter(
          (s) => s.status === "IN_PROGRESS" || s.status === "SETTLED",
        ),
      },
      {
        key: "RESTRICTED",
        title: "规则受限主体（不可作为被追索人）",
        color: "#64748b",
        items: shields.filter((s) => s.status === "RESTRICTED"),
      },
    ].filter((g) => g.items.length > 0);

    let cursorY = 24;
    const groupBlocks = [];
    const positionedShields = [];

    for (const group of groups) {
      groupBlocks.push({
        key: group.key,
        title: `${group.title}（${group.items.length}）`,
        color: group.color,
        y: cursorY,
      });
      cursorY += groupHeaderH;
      for (const item of group.items) {
        positionedShields.push({
          shield: item,
          x: rightX,
          y: cursorY,
          w: cardW,
          h: cardH,
          cy: cursorY + cardH / 2,
        });
        cursorY += cardH + cardGap;
      }
      cursorY += groupGap;
    }

    const svgH = Math.max(290, cursorY + 10);
    const leftY = Math.max(28, Math.round((svgH - leftH) / 2));
    const anchorOutX = leftX + leftW;
    const anchorOutY = leftY + leftH / 2;

    return {
      svgW,
      svgH,
      leftX,
      leftY,
      leftW,
      leftH,
      anchorOutX,
      anchorOutY,
      rightX,
      groupBlocks,
      positionedShields,
    };
  }, [shields]);

  const canFireSelected = Boolean(
    summary?.canInitiateNow && selectedShield?.status === "ELIGIBLE",
  );

  const handleInitiateRecourse = async () => {
    if (!canFireSelected || !summary || !recourser || !selectedShield || submitting) {
      return;
    }
    setSubmitting(true);
    setActionFeedback(null);
    try {
      const payload = {
        businessCode: "RECOURSE_NOTICE",
        initiatorChannelCode: recourser.channelCode,
        initiatorParticipantCode:
          recourser.initiationParticipantCode ||
          recourser.identifier ||
          recourser.participantCode,
        receiverChannelCode: selectedShield.channelCode,
        receiverParticipantCode:
          selectedShield.initiationParticipantCode ||
          selectedShield.identifier ||
          selectedShield.participantCode,
        billId: summary.billId,
        businessCategory: recourseCategory,
        businessDate: summary.businessDate,
      };
      const response = await fetch("/api/business-initiation", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(body.message || body.error || `HTTP ${response.status}`);
      }
      const msg =
        body.resultMessage ||
        body.message ||
        `已向 ${selectedShield.name} 发起 ${recourseCategory} 追索通知（NES.012）`;
      setActionFeedback({ ok: true, message: msg });
      showNotice?.(msg);
      await loadMap();
      onRecourseInitiated?.();
    } catch (err) {
      const msg = `发起追索通知失败：${err.message || "请求异常"}`;
      setActionFeedback({ ok: false, message: msg });
      showNotice?.(msg);
    } finally {
      setSubmitting(false);
    }
  };

  if (!open) return null;

  return createPortal(
    <div
      className="rm-overlay"
      role="dialog"
      aria-modal="true"
      aria-label="追索权连带责任地图"
      onClick={(event) => {
        if (event.target === event.currentTarget && !submitting) {
          onClose?.();
        }
      }}
    >
      <div className="rm-modal">
        <header className="rm-header">
          <div className="rm-title-group">
            <div className="rm-title-row">
              <h3>⚖️ 追索权连带责任地图</h3>
              {summary && (
                <span
                  className={`rm-scope-pill${
                    summary.recourseScope === "OP01" ? " is-limited" : ""
                  }`}
                >
                  {summary.recourseScope || "OP00"} · {summary.recourseScopeLabel}
                </span>
              )}
            </div>
            {summary && (
              <div className="rm-meta-strip">
                <span>
                  包号 <b className="mono">{summary.packageNo}</b>
                </span>
                <span>
                  区间 <b className="mono">{summary.rangeShort}</b>
                </span>
                <span>
                  票面 <b className="mono">¥{formatAmount(summary.faceAmount)}</b>
                </span>
                <span>
                  状态 <b>{summary.billStatus} / {summary.circulationFlag}</b>
                </span>
                {summary.dueDate && (
                  <span>
                    到期日 <b className="mono">{summary.dueDate}</b>
                  </span>
                )}
              </div>
            )}
          </div>

          <div className="rm-header-actions">
            <button
              type="button"
              className="ghost"
              disabled={loading}
              onClick={loadMap}
            >
              {loading ? "刷新中…" : "重新评估"}
            </button>
            <button
              type="button"
              className="ghost"
              disabled={submitting}
              onClick={onClose}
            >
              关闭
            </button>
          </div>
        </header>

        <div className="rm-body">
          {error && <div className="rm-feedback is-err">{error}</div>}

          {loading && !data ? (
            <p className="empty">正在分析票据血缘与追索权连带责任链…</p>
          ) : null}

          {summary && (
            <>
              {/* 顶部工作模式横幅 */}
              <div className={`rm-mode-banner ${bannerClassForMode(summary.mode)}`}>
                <div className="rm-mode-main">
                  <div className="rm-mode-heading">
                    <span>
                      {modeIconFor(summary.mode)} {summary.modeLabel}
                    </span>
                    {summary.recourseStageLabel && (
                      <span
                        className={`rm-scope-pill${
                          summary.recourseStage && summary.recourseStage !== "PRE_DISCOUNT"
                            ? " is-limited"
                            : ""
                        }`}
                      >
                        {summary.recourseStageLabel}
                      </span>
                    )}
                    {summary.canInitiateNow && (
                      <span className="rm-status-pill is-eligible">
                        推荐 {summary.recommendedCategory === "BC15" ? "BC15 非拒付追索" : "BC14 拒付追索"}
                      </span>
                    )}
                  </div>
                  <div className="rm-mode-desc">{summary.eligibilityReason}</div>
                  {summary.recourseStageNotice && (
                    <div className="rm-mode-desc" style={{ color: "#465a6e", fontSize: 11.5 }}>
                      <b>CPES 追索规则：</b>
                      {summary.recourseStageNotice}
                    </div>
                  )}
                </div>
                <div className="rm-mode-counts">
                  <span className="rm-count-chip is-green">
                    绿盾可追 {summary.eligibleCount}
                  </span>
                  <span className="rm-count-chip is-amber">
                    追索中 {summary.inProgressCount}
                  </span>
                  <span className="rm-count-chip is-blue">
                    已清偿 {summary.settledCount}
                  </span>
                  <span className="rm-count-chip is-gray">
                    规则受限 {summary.restrictedCount}
                  </span>
                </div>
              </div>

              {/* 回头票法律约束预警 */}
              {backEndorsement?.backEndorsed && (
                <div className="rm-back-alert" role="note">
                  <div className="rm-back-alert-title">
                    <span>↺ 回头票识别：{backEndorsement.primaryLabel || "回头背书"}</span>
                    <span>
                      {backEndorsement.currentlyBackEndorsed
                        ? "（当前持票人正处于回头持票态）"
                        : "（流转链含回头背书记录）"}
                    </span>
                  </div>
                  {backEndorsement.loopSummary && (
                    <div className="rm-back-alert-legal">
                      闭环路径：{backEndorsement.loopSummary}
                    </div>
                  )}
                  {backEndorsement.legalNotice && (
                    <div className="rm-back-alert-legal">
                      {backEndorsement.legalNotice}
                    </div>
                  )}
                </div>
              )}

              {/* 纯矢量连带责任盾牌图画布 */}
              <div className="rm-canvas-card">
                <div className="rm-canvas-toolbar">
                  <span>
                    点击右侧任意责任盾牌查看完整法律依据；实战模式下点选绿盾即可在下方一键发起 NES.012
                  </span>
                  <div className="rm-legend">
                    <span className="rm-legend-item">
                      <i className="rm-legend-dot" style={{ background: "#16a34a" }} />
                      可直接追索
                    </span>
                    <span className="rm-legend-item">
                      <i className="rm-legend-dot" style={{ background: "#d97706" }} />
                      追索中
                    </span>
                    <span className="rm-legend-item">
                      <i className="rm-legend-dot" style={{ background: "#2563eb" }} />
                      已清偿
                    </span>
                    <span className="rm-legend-item">
                      <i className="rm-legend-dot" style={{ background: "#94a3b8" }} />
                      规则受限
                    </span>
                  </div>
                </div>

                <div className="rm-svg-wrap">
                  {shields.length === 0 ? (
                    <p className="empty" style={{ padding: 28 }}>
                      当前票据未识别到其他责任当事方。
                    </p>
                  ) : (
                    <svg
                      className="rm-svg"
                      viewBox={`0 0 ${layout.svgW} ${layout.svgH}`}
                      role="img"
                      aria-label="追索权连带责任盾牌图"
                    >
                      <defs>
                        <marker
                          id={`${uid}-arrow-green`}
                          viewBox="0 0 10 10"
                          refX="8"
                          refY="5"
                          markerWidth="7"
                          markerHeight="7"
                          orient="auto"
                        >
                          <path d="M 0 1 L 9 5 L 0 9 z" fill="#16a34a" />
                        </marker>
                        <marker
                          id={`${uid}-arrow-amber`}
                          viewBox="0 0 10 10"
                          refX="8"
                          refY="5"
                          markerWidth="7"
                          markerHeight="7"
                          orient="auto"
                        >
                          <path d="M 0 1 L 9 5 L 0 9 z" fill="#d97706" />
                        </marker>
                        <marker
                          id={`${uid}-arrow-blue`}
                          viewBox="0 0 10 10"
                          refX="8"
                          refY="5"
                          markerWidth="7"
                          markerHeight="7"
                          orient="auto"
                        >
                          <path d="M 0 1 L 9 5 L 0 9 z" fill="#2563eb" />
                        </marker>
                      </defs>

                      {/* 分组标题 */}
                      {layout.groupBlocks.map((gb) => (
                        <text
                          key={gb.key}
                          x={layout.rightX}
                          y={gb.y + 15}
                          fill={gb.color}
                          fontFamily={FONT_SANS}
                          fontSize="12"
                          fontWeight="800"
                        >
                          {gb.title}
                        </text>
                      ))}

                      {/* 放射连线 */}
                      {layout.positionedShields.map(({ shield, x, cy }) => {
                        const theme = SHIELD_THEME[shield.status] || SHIELD_THEME.RESTRICTED;
                        const isSelected = selectedShield?.id === shield.id;
                        const sx = layout.anchorOutX;
                        const sy = layout.anchorOutY;
                        const ex = x - 6;
                        const c1x = sx + 96;
                        const c2x = ex - 84;
                        const pathD = `M ${sx} ${sy} C ${c1x} ${sy}, ${c2x} ${cy}, ${ex} ${cy}`;
                        const midX = (sx + ex) / 2;
                        const midY = (sy + cy) / 2;
                        const isRestricted = shield.status === "RESTRICTED";
                        const isPulse = shield.status === "IN_PROGRESS";
                        const isSettled = shield.status === "SETTLED";
                        const markerEnd =
                          shield.status === "ELIGIBLE"
                            ? `url(#${uid}-arrow-green)`
                            : isPulse
                              ? `url(#${uid}-arrow-amber)`
                              : isSettled
                                ? `url(#${uid}-arrow-blue)`
                                : undefined;

                        return (
                          <g key={`edge-${shield.id}`}>
                            <path
                              d={pathD}
                              fill="none"
                              stroke={theme.edge}
                              strokeWidth={isSelected ? 2.8 : isRestricted ? 1.4 : 2}
                              strokeDasharray={
                                isRestricted ? "5 5" : isSettled ? "6 4" : isPulse ? "8 6" : undefined
                              }
                              className={isPulse ? "rm-edge-pulse" : undefined}
                              markerEnd={markerEnd}
                              opacity={isRestricted && !isSelected ? 0.65 : 0.95}
                            />
                            {shield.status === "ELIGIBLE" && shield.priority != null && (
                              <g transform={`translate(${midX}, ${midY})`}>
                                <rect
                                  x="-18"
                                  y="-10"
                                  width="36"
                                  height="20"
                                  rx="10"
                                  fill="#15803d"
                                />
                                <text
                                  x="0"
                                  y="4"
                                  textAnchor="middle"
                                  fill="#ffffff"
                                  fontFamily={FONT_MONO}
                                  fontSize="11"
                                  fontWeight="800"
                                >
                                  #{shield.priority}
                                </text>
                              </g>
                            )}
                            {isRestricted && (
                              <g transform={`translate(${midX}, ${midY})`}>
                                <circle r="10" fill="#fee2e2" stroke="#dc2626" strokeWidth="1.4" />
                                <text
                                  x="0"
                                  y="4"
                                  textAnchor="middle"
                                  fill="#b91c1c"
                                  fontFamily={FONT_SANS}
                                  fontSize="11"
                                  fontWeight="800"
                                >
                                  ✕
                                </text>
                              </g>
                            )}
                            {isPulse && (
                              <g transform={`translate(${midX}, ${midY})`}>
                                <rect
                                  x="-26"
                                  y="-10"
                                  width="52"
                                  height="20"
                                  rx="10"
                                  fill="#fef3c7"
                                  stroke="#d97706"
                                />
                                <text
                                  x="0"
                                  y="4"
                                  textAnchor="middle"
                                  fill="#b45309"
                                  fontFamily={FONT_SANS}
                                  fontSize="10.5"
                                  fontWeight="800"
                                >
                                  追索中
                                </text>
                              </g>
                            )}
                            {isSettled && (
                              <g transform={`translate(${midX}, ${midY})`}>
                                <rect
                                  x="-26"
                                  y="-10"
                                  width="52"
                                  height="20"
                                  rx="10"
                                  fill="#dbeafe"
                                  stroke="#2563eb"
                                />
                                <text
                                  x="0"
                                  y="4"
                                  textAnchor="middle"
                                  fill="#1d4ed8"
                                  fontFamily={FONT_SANS}
                                  fontSize="10.5"
                                  fontWeight="800"
                                >
                                  已清偿
                                </text>
                              </g>
                            )}
                          </g>
                        );
                      })}

                      {/* 左侧居中：当前持票人（追索发起方）主节点卡片 */}
                      {recourser && (
                        <g transform={`translate(${layout.leftX}, ${layout.leftY})`}>
                          <rect
                            x="0"
                            y="0"
                            width={layout.leftW}
                            height={layout.leftH}
                            rx="14"
                            fill="#ffffff"
                            stroke={backEndorsement?.currentlyBackEndorsed ? "#dc2626" : "#1e5aa8"}
                            strokeWidth="2.4"
                          />
                          <rect
                            x="0"
                            y="0"
                            width={layout.leftW}
                            height="32"
                            rx="12"
                            fill={backEndorsement?.currentlyBackEndorsed ? "#b91c1c" : "#1e5aa8"}
                          />
                          <rect
                            x="0"
                            y="20"
                            width={layout.leftW}
                            height="12"
                            fill={backEndorsement?.currentlyBackEndorsed ? "#b91c1c" : "#1e5aa8"}
                          />
                          <text
                            x="14"
                            y="21"
                            fill="#ffffff"
                            fontFamily={FONT_SANS}
                            fontSize="12"
                            fontWeight="800"
                          >
                            {backEndorsement?.currentlyBackEndorsed
                              ? "↺ 当前持票人（回头持票）"
                              : "🏛️ 当前持票人（追索发起方）"}
                          </text>
                          <text
                            x="14"
                            y="58"
                            fill="#162536"
                            fontFamily={FONT_SANS}
                            fontSize="14.5"
                            fontWeight="800"
                          >
                            {clipText(recourser.shortName || recourser.name, 14)}
                          </text>
                          <text
                            x="14"
                            y="78"
                            fill="#5f7285"
                            fontFamily={FONT_SANS}
                            fontSize="11.5"
                          >
                            {clipText(recourser.roleSummary, 20)}
                          </text>
                          <text
                            x="14"
                            y="102"
                            fill="#334a60"
                            fontFamily={FONT_MONO}
                            fontSize="11.5"
                          >
                            渠道 {recourser.channelCode || "-"} · {recourser.partyType === "BANK" ? "银行" : "企业"}
                          </text>
                          <rect
                            x="14"
                            y="114"
                            width={layout.leftW - 28}
                            height="28"
                            rx="7"
                            fill="#f1f6fc"
                            stroke="#d4e2f1"
                          />
                          <text
                            x="24"
                            y="132"
                            fill="#184b8c"
                            fontFamily={FONT_MONO}
                            fontSize="12.5"
                            fontWeight="800"
                          >
                            持票额 ¥{formatAmount(summary.faceAmount)}
                          </text>
                        </g>
                      )}

                      {/* 右侧责任盾牌卡片 */}
                      {layout.positionedShields.map(({ shield, x, y, w, h }) => {
                        const theme = SHIELD_THEME[shield.status] || SHIELD_THEME.RESTRICTED;
                        const isSelected = selectedShield?.id === shield.id;
                        return (
                          <g
                            key={shield.id}
                            className="rm-shield-node"
                            transform={`translate(${x}, ${y})`}
                            onClick={() => setSelectedShieldId(shield.id)}
                          >
                            {isSelected && (
                              <rect
                                x="-4"
                                y="-4"
                                width={w + 8}
                                height={h + 8}
                                rx="14"
                                fill="none"
                                stroke={theme.stroke}
                                strokeWidth="2.2"
                                strokeDasharray="5 3"
                              />
                            )}
                            <rect
                              className="rm-shield-bg"
                              x="0"
                              y="0"
                              width={w}
                              height={h}
                              rx="11"
                              fill={theme.fill}
                              stroke={theme.stroke}
                              strokeWidth={isSelected ? 2.2 : 1.4}
                            />
                            {/* 左侧盾牌矢量图标 */}
                            <g transform="translate(14, 15)">
                              <path
                                d="M 18 2 L 33 8 L 33 21 C 33 32 26 39 18 43 C 10 39 3 32 3 21 L 3 8 Z"
                                fill={theme.badgeBg}
                                stroke={theme.stroke}
                                strokeWidth="1.8"
                              />
                              <text
                                x="18"
                                y="26"
                                textAnchor="middle"
                                fill={theme.badgeFg}
                                fontFamily={FONT_MONO}
                                fontSize="11.5"
                                fontWeight="800"
                              >
                                {shield.status === "ELIGIBLE"
                                  ? `#${shield.priority}`
                                  : shield.status === "IN_PROGRESS"
                                    ? "追"
                                    : shield.status === "SETTLED"
                                      ? "✓"
                                      : "✕"}
                              </text>
                            </g>

                            {/* 机构简称 + 角色标签 + 状态标签 */}
                            <text
                              x="60"
                              y="24"
                              fill="#162536"
                              fontFamily={FONT_SANS}
                              fontSize="13.5"
                              fontWeight="800"
                            >
                              {clipText(shield.shortName || shield.name, 14)}
                            </text>
                            <text
                              x="248"
                              y="23"
                              fill={theme.badgeFg}
                              fontFamily={FONT_SANS}
                              fontSize="11.5"
                              fontWeight="700"
                            >
                              {clipText(shield.roleLabel, 12)}
                            </text>

                            <rect
                              x={w - 86}
                              y="10"
                              width="74"
                              height="20"
                              rx="10"
                              fill={theme.badgeBg}
                            />
                            <text
                              x={w - 49}
                              y="24"
                              textAnchor="middle"
                              fill={theme.badgeFg}
                              fontFamily={FONT_SANS}
                              fontSize="11"
                              fontWeight="800"
                            >
                              {shield.statusLabel}
                            </text>

                            {/* 渠道号与来源业务 + 阶段标签 */}
                            <text
                              x="60"
                              y="44"
                              fill="#5f7285"
                              fontFamily={FONT_MONO}
                              fontSize="11"
                            >
                              渠道 {shield.channelCode || "-"} · {shield.stageTag || shield.sourceLabel || "-"}
                              {shield.autoClear ? " · 免应答清算" : ""}
                            </text>

                            {/* 法律依据摘要 */}
                            <text
                              x="60"
                              y="62"
                              fill="#334a60"
                              fontFamily={FONT_SANS}
                              fontSize="11.5"
                            >
                              {clipText(shield.reason, 36)}
                            </text>
                          </g>
                        );
                      })}
                    </svg>
                  )}
                </div>
              </div>

              {/* 底部选中盾牌详情与一键发起区 */}
              {selectedShield && (
                <div className="rm-detail-dock">
                  <div className="rm-detail-info">
                    <div className="rm-detail-head">
                      <strong>{selectedShield.name}</strong>
                      <span
                        className={`rm-status-pill ${
                          (SHIELD_THEME[selectedShield.status] || SHIELD_THEME.RESTRICTED)
                            .pillCls
                        }`}
                      >
                        {selectedShield.priority != null
                          ? `顺位 #${selectedShield.priority} · `
                          : ""}
                        {selectedShield.statusLabel}
                      </span>
                      <span className="rm-scope-pill">{selectedShield.roleLabel}</span>
                      {selectedShield.stageTag && (
                        <span
                          className={`rm-scope-pill${
                            selectedShield.autoClear ? " is-limited" : ""
                          }`}
                        >
                          {selectedShield.stageTag}
                          {selectedShield.autoClear ? "（免应答自动清算）" : ""}
                        </span>
                      )}
                    </div>

                    <div className="rm-detail-grid">
                      <div className="rm-detail-kv">
                        <span>主体类型</span>
                        <b>{selectedShield.partyType === "BANK" ? "直接参与者（银行/机构）" : "间接参与者（企业）"}</b>
                      </div>
                      <div className="rm-detail-kv">
                        <span>业务办理渠道</span>
                        <b className="mono">{selectedShield.channelCode || "-"}</b>
                      </div>
                      <div className="rm-detail-kv">
                        <span>参与者代码</span>
                        <b className="mono">{selectedShield.participantCode || "-"}</b>
                      </div>
                      <div className="rm-detail-kv">
                        <span>主体识别代码</span>
                        <b className="mono">{selectedShield.identifier || "-"}</b>
                      </div>
                      <div className="rm-detail-kv">
                        <span>责任来源业务</span>
                        <b>{selectedShield.sourceLabel || "-"}</b>
                      </div>
                      <div className="rm-detail-kv">
                        <span>关联案例 / 报文</span>
                        <div style={{ display: "flex", gap: 6, alignItems: "center" }}>
                          {selectedShield.businessCaseId || selectedShield.messageInstanceId ? (
                            <button
                              type="button"
                              className="gt-trigger-btn is-compact"
                              onClick={() =>
                                setTraceTarget({
                                  businessCaseId: selectedShield.businessCaseId ?? null,
                                  messageInstanceId: selectedShield.businessCaseId
                                    ? null
                                    : selectedShield.messageInstanceId,
                                })
                              }
                            >
                              ⚡ 查看关联泳道
                            </button>
                          ) : (
                            <b>-</b>
                          )}
                        </div>
                      </div>
                    </div>

                    <div className="rm-reason-box">
                      <b>规则与法律依据：</b>
                      {selectedShield.reason}
                    </div>
                  </div>

                  <div className={`rm-action-box${canFireSelected ? "" : " is-disabled"}`}>
                    <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
                      <div style={{ fontSize: 12.5, fontWeight: 800, color: "#162536" }}>
                        ⚡ 发起追索通知（NES.012.001）
                      </div>
                      <div className="rm-cat-switch" role="radiogroup" aria-label="追索业务种类">
                        <button
                          type="button"
                          className={`rm-cat-btn${recourseCategory === "BC14" ? " is-active" : ""}`}
                          disabled={!canFireSelected || submitting}
                          onClick={() => setRecourseCategory("BC14")}
                        >
                          BC14 · 拒付追索
                        </button>
                        <button
                          type="button"
                          className={`rm-cat-btn${recourseCategory === "BC15" ? " is-active" : ""}`}
                          disabled={!canFireSelected || submitting}
                          onClick={() => setRecourseCategory("BC15")}
                        >
                          BC15 · 非拒付追索
                        </button>
                      </div>
                    </div>

                    {actionFeedback && (
                      <div
                        className={`rm-feedback ${
                          actionFeedback.ok ? "is-ok" : "is-err"
                        }`}
                      >
                        {actionFeedback.message}
                      </div>
                    )}

                    <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
                      <button
                        type="button"
                        className="rm-fire-btn"
                        disabled={!canFireSelected || submitting}
                        onClick={handleInitiateRecourse}
                      >
                        {submitting
                          ? "正在发送 NES.012 追索通知…"
                          : "⚡ 向该主体发起追索通知 (NES.012)"}
                      </button>
                      {!canFireSelected && (
                        <span style={{ fontSize: 11.5, color: "#5f7285", lineHeight: 1.4 }}>
                          {summary.mode === "PREVIEW_SIMULATION"
                            ? "当前为预演模式，待票据拒付或到期后可一键发起"
                            : summary.mode === "BLOCKED_RISK"
                              ? "票据处于冻结/止付/风险状态，暂停发起追索"
                              : summary.mode === "CLOSED_VIEW"
                                ? "票据已结清/终止，仅支持历史复盘"
                                : selectedShield.status === "IN_PROGRESS"
                                  ? "该主体已有在途追索通知，请等待对方清偿或撤回"
                                  : selectedShield.status === "SETTLED"
                                    ? "该责任主体已完成追索清偿"
                                    : "该主体受业务/法律规则限制，不可作为被追索人"}
                        </span>
                      )}
                    </div>
                  </div>
                </div>
              )}

              {/* 历史追索流水 */}
              {recourseHistory.length > 0 && (
                <div className="rm-history-panel">
                  <div className="rm-history-title">
                    <span>历史与在途追索流水（{recourseHistory.length} 笔）</span>
                    <span style={{ fontSize: 11.5, color: "#5f7285", fontWeight: 500 }}>
                      点击泳道按钮可追溯完整 NES.012 / CIM.003 / NES.013 / CAS.001 报文交互
                    </span>
                  </div>
                  <div className="rm-history-list">
                    {recourseHistory.map((row) => (
                      <div key={row.recourseId} className="rm-history-row">
                        <div style={{ display: "flex", alignItems: "center", gap: 8, flexWrap: "wrap" }}>
                          <span className="mono" style={{ fontWeight: 800, color: "#184b8c" }}>
                            #{row.recourseId}
                          </span>
                          <span className="rm-scope-pill">{row.recourseType || "BC14"}</span>
                          <span>
                            <b>{row.recourserName}</b> → <b>{row.recourseeName}</b>
                          </span>
                          <span className="mono" style={{ fontWeight: 700 }}>
                            ¥{formatAmount(row.recourseAmount)}
                          </span>
                          <span className="rm-count-chip">
                            {RECOURSE_STATUS_LABELS[row.recourseStatus] || row.recourseStatus}
                          </span>
                        </div>
                        {(row.businessCaseId || row.applicationMessageInstanceId) && (
                          <button
                            type="button"
                            className="gt-trigger-btn is-compact"
                            onClick={() =>
                              setTraceTarget({
                                businessCaseId: row.businessCaseId ?? null,
                                messageInstanceId: row.businessCaseId
                                  ? null
                                  : row.applicationMessageInstanceId,
                              })
                            }
                          >
                            ⚡ 查看报文泳道
                          </button>
                        )}
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </>
          )}
        </div>
      </div>

      <MessageTraceSwimlaneModal
        open={Boolean(traceTarget)}
        businessCaseId={traceTarget?.businessCaseId ?? null}
        messageInstanceId={traceTarget?.messageInstanceId ?? null}
        onClose={() => setTraceTarget(null)}
        onOpenMessage={onOpenMessage}
        copyText={copyText}
      />
    </div>,
    document.body,
  );
}
