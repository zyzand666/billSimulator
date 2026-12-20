import { useEffect, useMemo, useState } from "react";
import { createPortal } from "react-dom";
import "../styles/billGenealogy.css";
import { formatAmount, formatTime } from "../utils/formatters";
import { formatSubrange } from "../utils/subrange";
import { BillGenealogyStarMap } from "./BillGenealogyStarMap";
import { BillCirculationGraph } from "./BillCirculationGraph";

const CATEGORY_META = {
  CIRCULABLE: { label: "可流通", className: "cat-circulable" },
  PROCESSING: { label: "处理中", className: "cat-processing" },
  PLEDGED: { label: "已质押", className: "cat-pledged" },
  SETTLED: { label: "已结清", className: "cat-settled" },
  RESTRICTED: { label: "冻结/止付/风险", className: "cat-restricted" },
  OVERDUE: { label: "已到期/逾期", className: "cat-overdue" },
  PENDING: { label: "待承兑/待收票", className: "cat-pending" },
  TERMINATED: { label: "已终止/作废", className: "cat-terminated" },
};

function categoryClass(category) {
  return CATEGORY_META[category]?.className ?? "cat-circulable";
}

function categoryLabel(category, fallback) {
  return CATEGORY_META[category]?.label ?? fallback ?? category ?? "-";
}

function formatPackageSpaced(raw) {
  const clean = String(raw ?? "").replace(/\s+/g, "");
  if (clean.length === 30) {
    return `${clean.slice(0, 1)} ${clean.slice(1, 13)} ${clean.slice(13, 21)} ${clean.slice(21, 29)} ${clean.slice(29)}`;
  }
  return clean || "-";
}

function shortRange(start, end) {
  if (start == null || end == null) return "整包";
  return `${Number(start).toLocaleString("zh-CN")} ~ ${Number(end).toLocaleString("zh-CN")}`;
}

function GenealogyTreeNode({
  node,
  activeBillId,
  highlightedCategory,
  onSelectBill,
}) {
  if (!node) return null;
  const isContainer =
    node.kind === "ORIGIN_PACKAGE" || node.kind === "SPLIT_PARENT";
  const children = Array.isArray(node.children) ? node.children : [];

  if (isContainer) {
    const isRoot = node.kind === "ORIGIN_PACKAGE";
    return (
      <div className={`gene-tree-branch ${isRoot ? "is-root" : "is-parent"}`}>
        <div className={`gene-node-card ${isRoot ? "is-origin" : "is-split-parent"}`}>
          <div className="gene-node-top">
            <span className="gene-node-badge is-origin-badge">
              {isRoot
                ? "原始整包"
                : `${node.splitOrder ? `#${node.splitOrder} ` : ""}${
                    node.splitBusinessTypeLabel ?? "拆出子包"
                  }（二次拆票）`}
            </span>
            {node.retainedOnRejectOrCancel && (
              <span className="gene-node-badge is-retained">拒签/撤回保留</span>
            )}
            <span className="gene-node-ratio mono">
              {Number(node.ratioPercent ?? 100).toFixed(2)}%
            </span>
          </div>
          <div className="gene-node-main">
            <strong className="mono">{shortRange(node.rangeStartNo, node.rangeEndNo)}</strong>
            <span className="gene-node-amt mono">
              CNY {formatAmount(node.faceAmount)}
            </span>
          </div>
          <div className="gene-node-meta">
            <span className="mono">{node.subrangeText}</span>
            <span>共拆出 {node.splitChildCount ?? 0} 段子票 + 1 段剩余</span>
          </div>
        </div>
        {children.length > 0 && (
          <div className="gene-tree-children">
            {children.map((child) => (
              <div className="gene-tree-child-wrap" key={child.nodeKey ?? child.billId}>
                <GenealogyTreeNode
                  node={child}
                  activeBillId={activeBillId}
                  highlightedCategory={highlightedCategory}
                  onSelectBill={onSelectBill}
                />
              </div>
            ))}
          </div>
        )}
      </div>
    );
  }

  const isSelected = node.billId === activeBillId;
  const dimmed =
    highlightedCategory && node.visualCategory !== highlightedCategory;

  return (
    <div className="gene-tree-branch is-leaf">
      <button
        type="button"
        className={`gene-node-card is-leaf-card ${categoryClass(
          node.visualCategory,
        )}${isSelected ? " is-active" : ""}${dimmed ? " is-dimmed" : ""}`}
        onClick={() => onSelectBill?.(node.billId)}
      >
        <div className="gene-node-top">
          <span
            className={`gene-node-badge ${
              node.isRemainder ? "is-remainder" : "is-split-reason"
            }`}
          >
            {node.isRemainder
              ? "原包剩余区间"
              : `${node.splitOrder ? `#${node.splitOrder} ` : ""}${
                  node.splitBusinessTypeLabel ?? "拆出子票"
                }`}
          </span>
          {node.retainedOnRejectOrCancel && (
            <span className="gene-node-badge is-retained">拒签/撤回保留</span>
          )}
          <span className={`gene-cat-pill ${categoryClass(node.visualCategory)}`}>
            {node.billStatus ?? "-"} · {node.circulationFlag ?? "-"}
          </span>
          <span className="gene-node-ratio mono">
            {Number(node.ratioPercent ?? 0).toFixed(2)}%
          </span>
        </div>

        <div className="gene-node-main">
          <strong className="mono">{shortRange(node.rangeStartNo, node.rangeEndNo)}</strong>
          <span className="gene-node-amt mono">
            CNY {formatAmount(node.faceAmount)}
          </span>
        </div>

        <div className="gene-node-meta">
          <span>
            持票人：<b>{node.currentHolderName ?? "-"}</b>
            {node.currentHolderChannelCode
              ? `（${node.currentHolderChannelCode}）`
              : ""}
          </span>
          <span className="mono">
            #{node.billId}
            {node.eventCount ? ` · ${node.eventCount} 条流转事件` : ""}
          </span>
        </div>
      </button>
    </div>
  );
}

/**
 * 票据详情右侧面板内嵌的「迷你全包区间基因条」。
 * 仅在当前票据存在多段拆包时显示，点击任意颜色段可直接切换到对应子票。
 */
export function BillMiniGenealogyBar({
  genealogy,
  selectedBillId,
  onSelectBill,
  onOpenModal,
}) {
  if (!genealogy?.summary?.hasSplits || !Array.isArray(genealogy.segments)) {
    return null;
  }
  const { summary, segments } = genealogy;
  return (
    <div className="bill-mini-gene-card">
      <div className="bill-mini-gene-head">
        <div>
          <strong>子票基因分布</strong>
          <small>
            同包 {summary.subBillCount} 段 · 整包 CNY{" "}
            {formatAmount(summary.totalAmount)}
          </small>
        </div>
        <button
          type="button"
          className="bill-mini-gene-open"
          onClick={onOpenModal}
        >
          谱系图 ↗
        </button>
      </div>
      <div
        className="gene-dna-track is-mini"
        role="list"
        aria-label="同包全部子票金额比例条"
      >
        {segments.map((seg) => {
          const isCurrent = seg.billId === selectedBillId;
          const weight = Math.max(Number(seg.ratioPercent ?? 1), 1);
          return (
            <button
              key={seg.billId}
              type="button"
              role="listitem"
              className={`gene-dna-seg ${categoryClass(seg.visualCategory)}${
                isCurrent ? " is-current" : ""
              }`}
              style={{ flexGrow: weight }}
              title={`#${seg.billId} · 区间 ${shortRange(
                seg.rangeStartNo,
                seg.rangeEndNo,
              )} · CNY ${formatAmount(seg.faceAmount)} (${Number(
                seg.ratioPercent ?? 0,
              ).toFixed(2)}%) · ${seg.billStatus}/${seg.circulationFlag} · ${
                seg.currentHolderName ?? "-"
              }`}
              onClick={() => onSelectBill?.(seg.billId)}
            />
          );
        })}
      </div>
    </div>
  );
}

/**
 * 等分化子票基因谱系图弹窗：
 * 上半区展示按金额比例切分的全包基因条与选中子票速览，
 * 下半区支持「拆票血缘树」与「拆票时间线」双视图切换。
 */
export function BillGenealogyModal({
  open,
  billId,
  initialData = null,
  initialViewMode = "starmap",
  onClose,
  onSelectBill,
  onOpenSpecimen,
  onOpenMessage,
  copyText,
}) {
  const [data, setData] = useState(initialData);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [activeBillId, setActiveBillId] = useState(billId);
  const [viewMode, setViewMode] = useState(initialViewMode);
  const [highlightedCategory, setHighlightedCategory] = useState("");
  const [timelineFocusBillId, setTimelineFocusBillId] = useState(null);

  useEffect(() => {
    if (!open) return;
    setActiveBillId(billId);
    setViewMode(initialViewMode || "starmap");
    setHighlightedCategory("");
    setTimelineFocusBillId(null);
  }, [open, billId, initialViewMode]);

  useEffect(() => {
    if (!open || !billId) return;
    if (initialData?.summary?.selectedBillId === billId) {
      setData(initialData);
      setError("");
      setLoading(false);
      return;
    }
    let cancelled = false;
    setLoading(true);
    setError("");
    fetch(`/api/bills/${billId}/genealogy`)
      .then(async (response) => {
        if (!response.ok) {
          throw new Error(`加载子票基因谱系图失败（HTTP ${response.status}）`);
        }
        return response.json();
      })
      .then((body) => {
        if (!cancelled) {
          setData(body);
          setLoading(false);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err?.message || "加载子票基因谱系图失败");
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [open, billId, initialData]);

  useEffect(() => {
    if (!open) return;
    const handleKey = (event) => {
      if (event.key === "Escape") onClose?.();
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [open, onClose]);

  const segments = useMemo(
    () => (Array.isArray(data?.segments) ? data.segments : []),
    [data],
  );
  const activeSegment = useMemo(
    () =>
      segments.find((seg) => seg.billId === activeBillId) ?? segments[0] ?? null,
    [segments, activeBillId],
  );

  if (!open) return null;

  const summary = data?.summary ?? null;
  const timeline = Array.isArray(data?.splitTimeline) ? data.splitTimeline : [];
  const lifecycleEvents = Array.isArray(data?.lifecycleEvents)
    ? data.lifecycleEvents
    : [];
  const categories = Array.isArray(summary?.categoryBreakdown)
    ? summary.categoryBreakdown
    : [];

  return createPortal(
    <div
      className="dialog-layer bill-specimen-layer"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose?.();
      }}
    >
      <div
        className="dialog-card bill-genealogy-dialog"
        role="dialog"
        aria-modal="true"
        aria-label="子票基因谱系图"
      >
        <div className="bill-genealogy-header">
          <div className="bill-genealogy-title-wrap">
            <h2>子票基因谱系图</h2>
            {summary && (
              <div className="bill-genealogy-sub">
                <span className="mono">
                  {formatPackageSpaced(summary.packageNo)}
                </span>
                <button
                  type="button"
                  className="bill-inline-copy"
                  onClick={() => copyText?.(summary.packageNo, "票据包号已复制")}
                >
                  复制包号
                </button>
                <span className="gene-header-stat">
                  整包 <b>CNY {formatAmount(summary.totalAmount)}</b> ·{" "}
                  <b>{summary.subBillCount}</b> 段子票 · 拆票{" "}
                  <b>{summary.splitCount}</b> 次
                </span>
              </div>
            )}
          </div>
          <button type="button" className="ghost" onClick={onClose}>
            关闭
          </button>
        </div>

        <div className="bill-genealogy-body">
          {loading && <p className="empty">正在聚合全包拆票血缘数据…</p>}
          {error && <p className="public-control-error">{error}</p>}

          {!loading && !error && summary && (
            <>
              {/* 1. 全包金额区间基因条 */}
              <section className="gene-section-card">
                <div className="gene-section-head">
                  <div>
                    <h3>全包金额区间分布条</h3>
                    <small className="mono">
                      原始区间 {shortRange(summary.totalRangeStart, summary.totalRangeEnd)} ·
                      出票人 {summary.drawerName} · 承兑人 {summary.acceptorName} ·
                      到期日 {summary.dueDate ?? "-"}
                    </small>
                  </div>
                  <small className="gene-hint-text">
                    点击任意色块查看该子票详情，点击图例可高亮筛选同类状态
                  </small>
                </div>

                <div className="gene-dna-scale">
                  <span className="mono">
                    {summary.totalRangeStart != null
                      ? String(summary.totalRangeStart).padStart(12, "0")
                      : "-"}
                  </span>
                  <span className="mono">
                    {summary.totalRangeEnd != null
                      ? String(summary.totalRangeEnd).padStart(12, "0")
                      : "-"}
                  </span>
                </div>

                <div className="gene-dna-track" role="list">
                  {segments.map((seg) => {
                    const isSelected = seg.billId === activeSegment?.billId;
                    const isTimelineHit =
                      timelineFocusBillId != null &&
                      seg.billId === timelineFocusBillId;
                    const dimmed =
                      highlightedCategory &&
                      seg.visualCategory !== highlightedCategory;
                    const ratio = Number(seg.ratioPercent ?? 0);
                    return (
                      <button
                        key={seg.billId}
                        type="button"
                        role="listitem"
                        className={`gene-dna-seg ${categoryClass(
                          seg.visualCategory,
                        )}${isSelected ? " is-current" : ""}${
                          isTimelineHit ? " is-timeline-hit" : ""
                        }${dimmed ? " is-dimmed" : ""}`}
                        style={{ flexGrow: Math.max(ratio, 1.5) }}
                        title={`#${seg.billId} · ${shortRange(
                          seg.rangeStartNo,
                          seg.rangeEndNo,
                        )} · CNY ${formatAmount(seg.faceAmount)} (${ratio.toFixed(
                          2,
                        )}%) · ${seg.billStatus}/${seg.circulationFlag}`}
                        onClick={() => setActiveBillId(seg.billId)}
                      >
                        {ratio >= 9 && (
                          <span className="gene-dna-seg-label mono">
                            {ratio.toFixed(0)}%
                          </span>
                        )}
                      </button>
                    );
                  })}
                </div>

                <div className="gene-legend-row">
                  {categories.map((item) => {
                    const active = highlightedCategory === item.category;
                    return (
                      <button
                        key={item.category}
                        type="button"
                        className={`gene-legend-chip${active ? " is-active" : ""}`}
                        onClick={() =>
                          setHighlightedCategory(active ? "" : item.category)
                        }
                      >
                        <span
                          className={`gene-legend-dot ${categoryClass(
                            item.category,
                          )}`}
                        />
                        <span>
                          {categoryLabel(item.category, item.label)} {item.count} 段
                        </span>
                        <span className="mono">
                          CNY {formatAmount(item.amount)}
                        </span>
                      </button>
                    );
                  })}
                </div>

                {/* 当前选中子票速览条 */}
                {activeSegment && (
                  <div className="gene-active-card">
                    <div className="gene-active-info">
                      <div className="gene-active-title">
                        <span
                          className={`gene-cat-pill ${categoryClass(
                            activeSegment.visualCategory,
                          )}`}
                        >
                          {activeSegment.billStatus} · {activeSegment.circulationFlag}
                        </span>
                        <strong className="mono">
                          {formatSubrange(activeSegment.subrangeText)}
                        </strong>
                        <span className="gene-active-amt mono">
                          CNY {formatAmount(activeSegment.faceAmount)}（占比{" "}
                          {Number(activeSegment.ratioPercent ?? 0).toFixed(2)}%）
                        </span>
                      </div>
                      <div className="gene-active-meta">
                        <span>
                          当前持票人：<b>{activeSegment.currentHolderName}</b>
                          {activeSegment.currentHolderChannelCode
                            ? `（渠道 ${activeSegment.currentHolderChannelCode}）`
                            : ""}
                        </span>
                        <span>
                          来源：
                          <b>
                            {activeSegment.isRootRemainder
                              ? "原始票据（剩余区间）"
                              : `${activeSegment.splitBusinessTypeLabel ?? "拆包"}拆出${
                                  activeSegment.retainedOnRejectOrCancel
                                    ? "（拒签/撤回保留子区间）"
                                    : ""
                                }`}
                          </b>
                        </span>
                        <span className="mono">
                          票据 #{activeSegment.billId} · {activeSegment.eventCount ?? 0}{" "}
                          条状态事件
                        </span>
                      </div>
                    </div>
                    <div className="gene-active-actions">
                      <button
                        type="button"
                        className="primary"
                        onClick={() => {
                          onSelectBill?.(activeSegment.billId);
                          onClose?.();
                        }}
                      >
                        定位该子票
                      </button>
                      <button
                        type="button"
                        className="ghost"
                        onClick={() => {
                          onSelectBill?.(activeSegment.billId);
                          onClose?.();
                          onOpenSpecimen?.(activeSegment.billId);
                        }}
                      >
                        票面正背面
                      </button>
                      <button
                        type="button"
                        className="ghost"
                        onClick={() =>
                          copyText?.(activeSegment.subrangeText, "子票区间已复制")
                        }
                      >
                        复制区间
                      </button>
                    </div>
                  </div>
                )}
              </section>

              {/* 2. 血缘演化星图 / 拆票血缘树 / 拆票时间线 */}
              <section className="gene-section-card">
                <div className="gene-section-head">
                  <div className="gene-view-switch" role="tablist">
                    <button
                      type="button"
                      role="tab"
                      aria-selected={viewMode === "starmap"}
                      className={viewMode === "starmap" ? "is-active" : ""}
                      onClick={() => setViewMode("starmap")}
                    >
                      血缘演化星图{timeline.length > 0 ? `（${timeline.length} 次拆票）` : ""}
                    </button>
                    <button
                      type="button"
                      role="tab"
                      aria-selected={viewMode === "circulation"}
                      className={viewMode === "circulation" ? "is-active" : ""}
                      onClick={() => setViewMode("circulation")}
                    >
                      流转与交易关系图
                    </button>
                    <button
                      type="button"
                      role="tab"
                      aria-selected={viewMode === "tree"}
                      className={viewMode === "tree" ? "is-active" : ""}
                      onClick={() => setViewMode("tree")}
                    >
                      拆票血缘树（{summary.subBillCount} 段）
                    </button>
                    <button
                      type="button"
                      role="tab"
                      aria-selected={viewMode === "timeline"}
                      className={viewMode === "timeline" ? "is-active" : ""}
                      onClick={() => setViewMode("timeline")}
                    >
                      拆票时间线（{timeline.length} 次）
                    </button>
                  </div>
                  <small className="gene-hint-text">
                    {summary.hasSplits
                      ? "CPES 按低序号切出业务子包，高序号原地保留为剩余包"
                      : "当前票据尚未发生拆包，可拖动下方时间轴回放全生命周期状态流转"}
                  </small>
                </div>

                {viewMode === "starmap" ? (
                  <BillGenealogyStarMap
                    summary={summary}
                    segments={segments}
                    splitTimeline={timeline}
                    tree={data.tree}
                    lifecycleEvents={lifecycleEvents}
                    activeBillId={activeSegment?.billId}
                    highlightedCategory={highlightedCategory}
                    onSelectBill={(id) => setActiveBillId(id)}
                    onLocateBill={(id) => {
                      onSelectBill?.(id);
                      onClose?.();
                    }}
                    onOpenSpecimen={
                      onOpenSpecimen
                        ? (id) => {
                            onSelectBill?.(id);
                            onClose?.();
                            onOpenSpecimen(id);
                          }
                        : null
                    }
                    onTimelineFocusBill={setTimelineFocusBillId}
                    onOpenMessage={
                      onOpenMessage
                        ? (messageId) => {
                            onClose?.();
                            onOpenMessage(messageId);
                          }
                        : null
                    }
                  />
                ) : viewMode === "circulation" ? (
                  <BillCirculationGraph
                    billId={activeSegment?.billId ?? billId}
                    initialScope="SUB_BILL"
                    onSelectBill={(id) => setActiveBillId(id)}
                    onOpenMessage={
                      onOpenMessage
                        ? (messageId) => {
                            onClose?.();
                            onOpenMessage(messageId);
                          }
                        : null
                    }
                    copyText={copyText}
                  />
                ) : viewMode === "tree" ? (
                  <div className="gene-tree-canvas">
                    <GenealogyTreeNode
                      node={data.tree}
                      activeBillId={activeSegment?.billId}
                      highlightedCategory={highlightedCategory}
                      onSelectBill={(id) => setActiveBillId(id)}
                    />
                  </div>
                ) : timeline.length === 0 ? (
                  <p className="empty">该票据包暂无拆票记录</p>
                ) : (
                  <div className="gene-timeline-list">
                    {timeline.map((step) => (
                      <div
                        className={`gene-timeline-row${
                          step.childBillId === activeSegment?.billId
                            ? " is-active"
                            : ""
                        }`}
                        key={`${step.parentBillId}-${step.childBillId}-${step.stepNo}`}
                        onClick={() => setActiveBillId(step.childBillId)}
                      >
                        <div className="gene-timeline-step mono">
                          #{step.stepNo}
                        </div>
                        <div className="gene-timeline-body">
                          <div className="gene-timeline-head">
                            <span className="gene-node-badge is-split-reason">
                              {step.businessTypeLabel}
                            </span>
                            {step.retainedOnRejectOrCancel && (
                              <span className="gene-node-badge is-retained">
                                拒签/撤回保留子区间
                              </span>
                            )}
                            <span className="mono gene-timeline-amt">
                              拆出 CNY {formatAmount(step.childAmount)}
                            </span>
                            <span className="mono gene-timeline-time">
                              {formatTime(step.splitAt)}
                            </span>
                          </div>
                          <div className="gene-timeline-ranges mono">
                            <span>
                              拆前 {shortRange(step.sourceRangeStart, step.sourceRangeEnd)}
                            </span>
                            <span className="gene-arrow">→</span>
                            <span className="gene-range-child">
                              子票 #{step.childBillId}（
                              {shortRange(step.childRangeStart, step.childRangeEnd)}）
                            </span>
                            <span>+</span>
                            <span>
                              剩余（
                              {shortRange(
                                step.remainderRangeStart,
                                step.remainderRangeEnd,
                              )}
                              ）
                            </span>
                          </div>
                          <div className="gene-timeline-foot">
                            <span>
                              当前持票人：{step.childHolderName ?? "-"}
                            </span>
                            <span
                              className={`gene-cat-pill ${categoryClass(
                                step.childVisualCategory,
                              )}`}
                            >
                              {step.childBillStatus} · {step.childCirculationFlag}
                            </span>
                          </div>
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </section>
            </>
          )}
        </div>
      </div>
    </div>,
    document.body,
  );
}
