import { useCallback, useEffect, useId, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { formatAmount, formatTime } from "../utils/formatters";
import { ellipsizeByUnits, measureVisualUnits } from "../utils/svgText";
import "../styles/billStarMap.css";

const NODE_W = 272;
const NODE_H = 108;
const COL_GAP = 104;
const ROW_GAP = 20;
const PAD_X = 32;
const PAD_Y = 26;

const FONT_SANS = '"Segoe UI", "Microsoft YaHei", sans-serif';
const FONT_MONO = 'Consolas, "Courier New", monospace';

/** 与上方全包 DNA 基因条（styles.css .cat-*）严格保持一致的 8 类语义色 */
const CATEGORY_ACCENTS = {
  CIRCULABLE: { stroke: "#0f766e", pillBg: "#daf5f1", pillText: "#0c5f58" },
  PROCESSING: { stroke: "#c27803", pillBg: "#fef3c7", pillText: "#92400e" },
  PLEDGED: { stroke: "#4338ca", pillBg: "#e0e7ff", pillText: "#3730a3" },
  SETTLED: { stroke: "#15803d", pillBg: "#dcfce7", pillText: "#166534" },
  RESTRICTED: { stroke: "#b91c1c", pillBg: "#fee2e2", pillText: "#991b1b" },
  OVERDUE: { stroke: "#c2410c", pillBg: "#ffedd5", pillText: "#9a3412" },
  PENDING: { stroke: "#1e5aa8", pillBg: "#dbeafe", pillText: "#1e40af" },
  TERMINATED: { stroke: "#64748b", pillBg: "#e2e8f0", pillText: "#334155" },
};

const CONTAINER_ACCENT = {
  stroke: "#1e5aa8",
  pillBg: "#e6f0fb",
  pillText: "#184b8c",
};

function categoryAccent(category) {
  return CATEGORY_ACCENTS[category] ?? CATEGORY_ACCENTS.CIRCULABLE;
}

function shortRange(start, end) {
  if (start == null || end == null) return "整包";
  return `${Number(start).toLocaleString("zh-CN")} ~ ${Number(end).toLocaleString("zh-CN")}`;
}

function formatPackageSpaced(raw) {
  const clean = String(raw ?? "").replace(/\s+/g, "");
  if (clean.length === 30) {
    return `${clean.slice(0, 1)} ${clean.slice(1, 13)} ${clean.slice(13, 21)} ${clean.slice(21, 29)} ${clean.slice(29)}`;
  }
  return clean || "-";
}

function clamp01(v) {
  return v < 0 ? 0 : v > 1 ? 1 : v;
}

function easeOutCubic(t) {
  const u = 1 - clamp01(t);
  return 1 - u * u * u;
}

function easeInOutCubic(t) {
  const x = clamp01(t);
  return x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2;
}

/** 估算中英文混排文本视觉宽度，用于矢量胶囊自适应尺寸与安全省略 */
/** 计算三次贝塞尔曲线 M(x1,y1) C(mx,y1, mx,y2, x2,y2) 上参数 u∈[0,1] 处的精确坐标 */
function evalCubicBezier(x1, y1, x2, y2, u) {
  const t = clamp01(u);
  const inv = 1 - t;
  const mx = (x1 + x2) / 2;
  const x =
    inv * inv * inv * x1 +
    3 * inv * inv * t * mx +
    3 * inv * t * t * mx +
    t * t * t * x2;
  const y =
    inv * inv * inv * y1 +
    3 * inv * inv * t * y1 +
    3 * inv * t * t * y2 +
    t * t * t * y2;
  return { x, y };
}

function parseSortableTime(value) {
  if (!value) return Number.MAX_SAFE_INTEGER;
  const ts = Date.parse(String(value).replace(" ", "T"));
  return Number.isNaN(ts) ? Number.MAX_SAFE_INTEGER : ts;
}

/** 判断是否为通用应答/通知类报文（拆票申请报文查询时跳过此类应答） */
function isResponseMessageCode(code) {
  const c = String(code || "").toUpperCase();
  return (
    c.startsWith("CIM.001") ||
    c.startsWith("CIM.004") ||
    c.startsWith("CIM.003") ||
    c.startsWith("CIM.018") ||
    c.startsWith("CIM.019")
  );
}

/**
 * 将 BillGenealogyService 返回的多代树转换为无重叠的横向分层 DAG 节点与贝塞尔边。
 */
function buildStarMapLayout(root) {
  if (!root) {
    return {
      nodes: [],
      edges: [],
      nodeByKey: new Map(),
      edgeById: new Map(),
      incomingEdgeByNodeKey: new Map(),
      parentByKey: new Map(),
      childrenByKey: new Map(),
      rootKey: null,
      maxDepth: 0,
      width: 680,
      height: 240,
    };
  }

  const nodes = [];
  const edges = [];
  const parentByKey = new Map();
  const childrenByKey = new Map();
  let leafRowCursor = 0;
  let maxDepth = 0;

  function place(node, depth, parentKey) {
    const key = node.nodeKey ?? `node-${node.billId ?? nodes.length}`;
    if (depth > maxDepth) maxDepth = depth;
    if (parentKey) {
      parentByKey.set(key, parentKey);
      const list = childrenByKey.get(parentKey) ?? [];
      list.push(key);
      childrenByKey.set(parentKey, list);
    }

    const rawChildren = Array.isArray(node.children) ? node.children : [];
    let centerY;
    if (rawChildren.length === 0) {
      centerY = PAD_Y + leafRowCursor * (NODE_H + ROW_GAP) + NODE_H / 2;
      leafRowCursor++;
    } else {
      const childYs = rawChildren.map((child) => place(child, depth + 1, key));
      centerY = (childYs[0] + childYs[childYs.length - 1]) / 2;
    }

    const x = PAD_X + depth * (NODE_W + COL_GAP);
    const y = centerY - NODE_H / 2;
    nodes.push({
      key,
      depth,
      x,
      y,
      cx: x + NODE_W / 2,
      cy: centerY,
      raw: node,
      isContainer:
        node.kind === "ORIGIN_PACKAGE" || node.kind === "SPLIT_PARENT",
    });

    if (parentKey) {
      let edgeLabel = "拆分子票";
      if (node.isRemainder) {
        edgeLabel = "原包剩余";
      } else if (node.splitBusinessTypeLabel) {
        edgeLabel = `${node.splitOrder ? `#${node.splitOrder} ` : ""}${node.splitBusinessTypeLabel}`;
      }
      edges.push({
        id: `${parentKey}->${key}`,
        fromKey: parentKey,
        toKey: key,
        label: edgeLabel,
        retained: Boolean(node.retainedOnRejectOrCancel),
        isRemainder: Boolean(node.isRemainder),
      });
    }
    return centerY;
  }

  place(root, 0, null);
  const nodeByKey = new Map(nodes.map((n) => [n.key, n]));
  const rootNode = nodes.find((n) => n.depth === 0) ?? nodes[nodes.length - 1];
  const rootKey = rootNode?.key ?? null;

  const resolvedEdges = edges
    .map((e) => {
      const from = nodeByKey.get(e.fromKey);
      const to = nodeByKey.get(e.toKey);
      if (!from || !to) return null;
      return {
        ...e,
        x1: from.x + NODE_W,
        y1: from.cy,
        x2: to.x,
        y2: to.cy,
      };
    })
    .filter(Boolean);

  const edgeById = new Map(resolvedEdges.map((e) => [e.id, e]));
  const incomingEdgeByNodeKey = new Map(resolvedEdges.map((e) => [e.toKey, e]));

  const width = Math.max(
    680,
    PAD_X * 2 + (maxDepth + 1) * NODE_W + maxDepth * COL_GAP,
  );
  const height = Math.max(
    240,
    PAD_Y * 2 +
      Math.max(1, leafRowCursor) * NODE_H +
      Math.max(0, leafRowCursor - 1) * ROW_GAP,
  );

  return {
    nodes,
    edges: resolvedEdges,
    nodeByKey,
    edgeById,
    incomingEdgeByNodeKey,
    parentByKey,
    childrenByKey,
    rootKey,
    maxDepth,
    width,
    height,
  };
}

/**
 * 构建纯净的「拆票业务申请演化剧本」：
 * - 起点即完整展示最左侧「原始整包」根节点；
 * - 每一幕严格对应一次拆票业务申请（按 splitTimeline 顺序生长分支，不含通用业务应答 CIM.004、不含出票/承兑/收票步骤）。
 */
function buildSplitEvolutionStages(layout, splitTimeline, lifecycleEvents) {
  if (layout.edges.length === 0) return [];

  const splits = Array.isArray(splitTimeline) ? splitTimeline : [];
  const events = Array.isArray(lifecycleEvents) ? lifecycleEvents : [];

  const splitTargetByBillId = new Map();
  const remainderChildEdgeByParentKey = new Map();

  for (const node of layout.nodes) {
    const bid = node.raw?.billId;
    if (bid != null && !node.raw?.isRemainder && node.depth > 0) {
      splitTargetByBillId.set(bid, node);
    }
  }
  for (const edge of layout.edges) {
    if (edge.isRemainder) {
      remainderChildEdgeByParentKey.set(edge.fromKey, edge);
    }
  }

  // 仅为拆票步骤匹配对应的「业务申请报文」（明确跳过 CIM.004 等通用业务应答）
  const applyEventByCaseId = new Map();
  for (const ev of events) {
    if (!ev || ev.businessCaseId == null || ev.triggerMessageInstanceId == null) {
      continue;
    }
    if (isResponseMessageCode(ev.triggerMessageCode)) continue;
    if (!applyEventByCaseId.has(ev.businessCaseId)) {
      applyEventByCaseId.set(ev.businessCaseId, ev);
    }
  }

  const assignedEdges = new Set();
  const revealedParentRemainder = new Set();
  const rawStages = [];

  splits.forEach((step, idx) => {
    const targetNode = splitTargetByBillId.get(step.childBillId);
    const edge = targetNode
      ? layout.incomingEdgeByNodeKey.get(targetNode.key)
      : null;
    if (!edge || assignedEdges.has(edge.id)) return;

    assignedEdges.add(edge.id);
    const revealEdgeIds = [edge.id];
    const revealNodeKeys = [targetNode.key];

    // 父节点首次拆票时，同步平滑展开其「原包剩余区间」分支
    const remEdge = remainderChildEdgeByParentKey.get(edge.fromKey);
    if (
      remEdge &&
      !revealedParentRemainder.has(edge.fromKey) &&
      !assignedEdges.has(remEdge.id)
    ) {
      revealedParentRemainder.add(edge.fromKey);
      assignedEdges.add(remEdge.id);
      revealEdgeIds.push(remEdge.id);
      revealNodeKeys.push(remEdge.toKey);
    }

    const applyEv =
      step.businessCaseId != null
        ? applyEventByCaseId.get(step.businessCaseId)
        : null;
    const stepOrder = step.stepNo || idx + 1;
    const bizLabel = step.businessTypeLabel || "子票拆分";

    rawStages.push({
      sortTs: parseSortableTime(step.splitAt),
      tieOrder: idx,
      shortLabel: `#${stepOrder} ${bizLabel}`,
      badgeCode: applyEv?.triggerMessageCode || `拆票 #${stepOrder}`,
      title: `${bizLabel}（拆票申请 #${stepOrder}）${
        step.retainedOnRejectOrCancel ? " · 拒签/撤回保留" : ""
      }`,
      transitionText: `拆出 CNY ${formatAmount(step.childAmount)}`,
      metaText: `子票 #${step.childBillId} · 区间 ${shortRange(
        step.childRangeStart,
        step.childRangeEnd,
      )}${
        step.remainderRangeStart != null && step.remainderRangeEnd != null
          ? ` · 剩余 ${shortRange(step.remainderRangeStart, step.remainderRangeEnd)}`
          : ""
      }`,
      eventTime: step.splitAt,
      billId: step.childBillId,
      targetNodeKey: targetNode.key,
      revealEdgeIds,
      revealNodeKeys,
      triggerMessageInstanceId: applyEv?.triggerMessageInstanceId ?? null,
    });
  });

  // 兜底补齐：确保树中每条拆包边都在演化剧本中有归属
  const orphanEdges = layout.edges
    .filter((e) => !assignedEdges.has(e.id))
    .sort((a, b) => {
      const na = layout.nodeByKey.get(a.toKey);
      const nb = layout.nodeByKey.get(b.toKey);
      return (na?.depth ?? 0) - (nb?.depth ?? 0);
    });
  for (const edge of orphanEdges) {
    assignedEdges.add(edge.id);
    const toNode = layout.nodeByKey.get(edge.toKey);
    rawStages.push({
      sortTs: Number.MAX_SAFE_INTEGER - 1,
      tieOrder: rawStages.length,
      shortLabel: edge.label,
      badgeCode: edge.isRemainder ? "原包剩余" : "拆票分支",
      title: edge.label,
      transitionText: toNode
        ? `CNY ${formatAmount(toNode.raw?.faceAmount)}`
        : "",
      metaText: toNode
        ? `${toNode.raw?.billId ? `子票 #${toNode.raw.billId} · ` : ""}${shortRange(
            toNode.raw?.rangeStartNo,
            toNode.raw?.rangeEndNo,
          )}`
        : "",
      eventTime: toNode?.raw?.createdAt ?? null,
      billId: toNode?.raw?.billId ?? null,
      targetNodeKey: edge.toKey,
      revealEdgeIds: [edge.id],
      revealNodeKeys: [edge.toKey],
      triggerMessageInstanceId: null,
    });
  }

  rawStages.sort((a, b) => {
    if (a.sortTs !== b.sortTs) return a.sortTs - b.sortTs;
    return a.tieOrder - b.tieOrder;
  });

  return rawStages.map((item, i) => ({ ...item, index: i + 1 }));
}

function pickMilestoneButtons(stages) {
  if (stages.length <= 7) return stages;
  const maxShown = 7;
  const indices = new Set([0, stages.length - 1]);
  for (let i = 1; i < maxShown - 1; i++) {
    indices.add(Math.round((i * (stages.length - 1)) / (maxShown - 1)));
  }
  return Array.from(indices)
    .sort((a, b) => a - b)
    .map((idx) => stages[idx]);
}

/**
 * 票据详情弹窗内嵌的「血缘演化星图」：
 * - 纯矢量 SVG viewBox 缩放与平移（无 CSS scale 位图拉伸，任意倍率清晰锐利）
 * - 支持一键全屏沉浸大屏（Portal 渲染，Esc 仅退出全屏不关底层弹窗）
 * - 原生非被动滚轮监听：Ctrl+滚轮（全屏下直接滚轮）围绕鼠标锚点缩放画布，不误缩放网页
 * - 60fps 丝滑拆票申请演化动画：起点保留原始整包根节点，仅演示拆票业务申请，剔除通用业务应答
 */
export function BillGenealogyStarMap({
  summary = null,
  segments = [],
  splitTimeline = [],
  tree,
  lifecycleEvents = [],
  activeBillId,
  highlightedCategory,
  onSelectBill,
  onLocateBill,
  onOpenSpecimen,
  onTimelineFocusBill,
  onOpenMessage,
}) {
  const uid = useId().replace(/:/g, "");
  const stageRef = useRef(null);
  const [stageSize, setStageSize] = useState({ width: 960, height: 416 });
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [hoveredKey, setHoveredKey] = useState(null);
  const [zoom, setZoom] = useState(1);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const viewRef = useRef({ zoom: 1, pan: { x: 0, y: 0 } });
  const dragRef = useRef(null);

  const [speedFactor, setSpeedFactor] = useState(1);
  const [playing, setPlaying] = useState(false);

  const layout = useMemo(() => buildStarMapLayout(tree), [tree]);
  const stages = useMemo(
    () => buildSplitEvolutionStages(layout, splitTimeline, lifecycleEvents),
    [layout, splitTimeline, lifecycleEvents],
  );
  const totalStages = stages.length;

  // 连续进度值：0 = 原始整包根节点就绪，totalStages = 完整拆票终态
  const [playProgress, setPlayProgress] = useState(totalStages);
  const progressRef = useRef(totalStages);
  const rafRef = useRef(null);
  const tweenRef = useRef(null);

  useEffect(() => {
    viewRef.current = { zoom, pan };
  }, [zoom, pan]);

  useEffect(() => {
    progressRef.current = playProgress;
  }, [playProgress]);

  const stopAnimations = useCallback(() => {
    if (rafRef.current != null) {
      window.cancelAnimationFrame(rafRef.current);
      rafRef.current = null;
    }
    if (tweenRef.current != null) {
      window.cancelAnimationFrame(tweenRef.current);
      tweenRef.current = null;
    }
  }, []);

  useEffect(() => {
    stopAnimations();
    setPlaying(false);
    setPlayProgress(totalStages);
    progressRef.current = totalStages;
    setHoveredKey(null);
  }, [tree, totalStages, stopAnimations]);

  useEffect(() => stopAnimations, [stopAnimations]);

  // 60fps 连续丝滑演化动画循环
  useEffect(() => {
    if (!playing || totalStages === 0) return undefined;
    let lastTs = null;
    const msPerStage = 1280 / speedFactor;

    const tick = (now) => {
      if (lastTs == null) lastTs = now;
      const dt = Math.min(now - lastTs, 64);
      lastTs = now;
      const next = progressRef.current + dt / msPerStage;
      if (next >= totalStages) {
        progressRef.current = totalStages;
        setPlayProgress(totalStages);
        setPlaying(false);
        rafRef.current = null;
        return;
      }
      progressRef.current = next;
      setPlayProgress(next);
      rafRef.current = window.requestAnimationFrame(tick);
    };

    rafRef.current = window.requestAnimationFrame(tick);
    return () => {
      if (rafRef.current != null) {
        window.cancelAnimationFrame(rafRef.current);
        rafRef.current = null;
      }
    };
  }, [playing, totalStages, speedFactor]);

  // 平滑补间跳转到指定拆票幕次
  const tweenToProgress = useCallback(
    (target) => {
      stopAnimations();
      setPlaying(false);
      const clampedTarget = Math.max(0, Math.min(totalStages, target));
      const startVal = progressRef.current;
      if (Math.abs(clampedTarget - startVal) < 0.005) {
        progressRef.current = clampedTarget;
        setPlayProgress(clampedTarget);
        return;
      }
      const duration = Math.min(
        480,
        Math.max(240, Math.abs(clampedTarget - startVal) * 320),
      );
      const startTime = performance.now();
      const step = (now) => {
        const t = clamp01((now - startTime) / duration);
        const eased = easeInOutCubic(t);
        const val = startVal + (clampedTarget - startVal) * eased;
        progressRef.current = val;
        setPlayProgress(val);
        if (t < 1) {
          tweenRef.current = window.requestAnimationFrame(step);
        } else {
          tweenRef.current = null;
        }
      };
      tweenRef.current = window.requestAnimationFrame(step);
    },
    [stopAnimations, totalStages],
  );

  // 实时跟踪画布物理像素宽高，保证纯矢量 SVG viewBox 1:1 映射无拉伸变形
  useEffect(() => {
    const el = stageRef.current;
    if (!el) return undefined;

    const syncSize = () => {
      const rect = el.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        setStageSize({
          width: Math.round(rect.width),
          height: Math.round(rect.height),
        });
      }
    };

    syncSize();
    if (typeof ResizeObserver !== "undefined") {
      const observer = new ResizeObserver(syncSize);
      observer.observe(el);
      return () => observer.disconnect();
    }
    window.addEventListener("resize", syncSize);
    return () => window.removeEventListener("resize", syncSize);
  }, [isFullscreen]);

  // 自动计算居中适应画布的缩放与偏移
  const fitToStage = useCallback(() => {
    const el = stageRef.current;
    if (!el) {
      setZoom(1);
      setPan({ x: 0, y: 0 });
      return;
    }
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return;
    setStageSize({
      width: Math.round(rect.width),
      height: Math.round(rect.height),
    });
    const padW = isFullscreen ? 72 : 36;
    const padH = isFullscreen ? 84 : 56;
    const scaleX = (rect.width - padW) / layout.width;
    const scaleY = (rect.height - padH) / layout.height;
    const maxFitZoom = isFullscreen ? 1.25 : 1.05;
    const nextZoom = Math.max(0.28, Math.min(maxFitZoom, Math.min(scaleX, scaleY)));
    const offsetX = (rect.width - layout.width * nextZoom) / 2;
    const offsetY = (rect.height - layout.height * nextZoom) / 2;
    const roundedZoom = Number(nextZoom.toFixed(3));
    const nextPan = { x: Math.round(offsetX), y: Math.round(offsetY) };
    viewRef.current = { zoom: roundedZoom, pan: nextPan };
    setZoom(roundedZoom);
    setPan(nextPan);
  }, [layout.width, layout.height, isFullscreen]);

  useEffect(() => {
    const timer = window.setTimeout(fitToStage, 35);
    return () => window.clearTimeout(timer);
  }, [fitToStage, isFullscreen]);

  // 全屏模式下按 Esc 仅退出全屏，不关闭底层弹窗
  useEffect(() => {
    if (!isFullscreen) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        event.preventDefault();
        event.stopImmediatePropagation();
        setIsFullscreen(false);
      }
    };
    window.addEventListener("keydown", onKeyDown, true);
    return () => window.removeEventListener("keydown", onKeyDown, true);
  }, [isFullscreen]);

  // 原生非被动 wheel 监听：彻底阻止 Ctrl+滚轮误缩放整个网页，以鼠标为锚点无损矢量缩放
  useEffect(() => {
    const el = stageRef.current;
    if (!el) return undefined;

    const handleNativeWheel = (e) => {
      const shouldZoom = isFullscreen || e.ctrlKey || e.metaKey;
      if (!shouldZoom) return;

      e.preventDefault();
      e.stopPropagation();

      const rect = el.getBoundingClientRect();
      const cursorX = e.clientX - rect.left;
      const cursorY = e.clientY - rect.top;

      const { zoom: curZoom, pan: curPan } = viewRef.current;
      const unitDelta =
        e.deltaMode === 1
          ? e.deltaY * 28
          : e.deltaMode === 2
            ? e.deltaY * 120
            : e.deltaY;
      const clampedDelta = Math.max(-140, Math.min(140, unitDelta));
      const factor = Math.exp(-clampedDelta * 0.0018);
      const nextZoom = Number(
        Math.max(0.25, Math.min(3.0, curZoom * factor)).toFixed(3),
      );
      if (Math.abs(nextZoom - curZoom) < 0.0005) return;

      const worldX = (cursorX - curPan.x) / curZoom;
      const worldY = (cursorY - curPan.y) / curZoom;
      const nextPan = {
        x: Math.round(cursorX - worldX * nextZoom),
        y: Math.round(cursorY - worldY * nextZoom),
      };

      viewRef.current = { zoom: nextZoom, pan: nextPan };
      setZoom(nextZoom);
      setPan(nextPan);
    };

    el.addEventListener("wheel", handleNativeWheel, { passive: false });
    return () => el.removeEventListener("wheel", handleNativeWheel);
  }, [isFullscreen]);

  const zoomAroundCenter = useCallback((delta) => {
    const el = stageRef.current;
    const { zoom: curZoom, pan: curPan } = viewRef.current;
    const nextZoom = Number(
      Math.max(0.25, Math.min(3.0, curZoom + delta)).toFixed(3),
    );
    if (!el || Math.abs(nextZoom - curZoom) < 0.001) {
      setZoom(nextZoom);
      return;
    }
    const rect = el.getBoundingClientRect();
    const cx = rect.width / 2;
    const cy = rect.height / 2;
    const worldX = (cx - curPan.x) / curZoom;
    const worldY = (cy - curPan.y) / curZoom;
    const nextPan = {
      x: Math.round(cx - worldX * nextZoom),
      y: Math.round(cy - worldY * nextZoom),
    };
    viewRef.current = { zoom: nextZoom, pan: nextPan };
    setZoom(nextZoom);
    setPan(nextPan);
  }, []);

  // 根据连续 playProgress 计算纯拆票演化状态（保证最左侧根节点始终 100% 显示）
  const animState = useMemo(() => {
    const isScrubbing =
      totalStages > 0 && (playProgress < totalStages - 0.001 || playing);
    const activeStageIdx =
      totalStages === 0 || playProgress <= 0.001
        ? -1
        : Math.min(totalStages - 1, Math.ceil(playProgress) - 1);
    const activeStage = activeStageIdx >= 0 ? stages[activeStageIdx] : null;

    if (!isScrubbing) {
      return {
        isScrubbing: false,
        activeStage: totalStages > 0 ? stages[totalStages - 1] : null,
        activeStageIndex: totalStages,
        edgeDrawMap: null,
        edgeLabelOpacityMap: null,
        nodeEmergeMap: null,
        comets: [],
        ripples: new Map(),
        focusNodeKey: null,
      };
    }

    const edgeDrawMap = new Map();
    const edgeLabelOpacityMap = new Map();
    const nodeEmergeMap = new Map();
    const comets = [];
    const ripples = new Map();

    // 最左侧原始整包根节点从第 0 帧起始终完全可见
    if (layout.rootKey) {
      nodeEmergeMap.set(layout.rootKey, 1);
    }

    for (let i = 0; i < totalStages; i++) {
      const stage = stages[i];
      const localT = clamp01(playProgress - i);
      if (localT <= 0) continue;

      const edgeDraw = localT >= 1 ? 1 : easeInOutCubic(clamp01(localT / 0.58));
      const labelOp =
        localT >= 1 ? 1 : easeOutCubic(clamp01((localT - 0.24) / 0.3));
      const nodeEmerge =
        localT >= 1 ? 1 : easeOutCubic(clamp01((localT - 0.4) / 0.52));

      for (const eid of stage.revealEdgeIds) {
        edgeDrawMap.set(eid, Math.max(edgeDrawMap.get(eid) ?? 0, edgeDraw));
        edgeLabelOpacityMap.set(
          eid,
          Math.max(edgeLabelOpacityMap.get(eid) ?? 0, labelOp),
        );
        if (localT < 0.62 && edgeDraw > 0.02 && edgeDraw < 0.995) {
          const edge = layout.edgeById.get(eid);
          if (edge) {
            const pt = evalCubicBezier(
              edge.x1,
              edge.y1,
              edge.x2,
              edge.y2,
              edgeDraw,
            );
            comets.push({
              id: `split-comet-${eid}`,
              x: pt.x,
              y: pt.y,
              color: edge.isRemainder ? "#64748b" : "#1e5aa8",
            });
          }
        }
      }

      for (const nkey of stage.revealNodeKeys) {
        nodeEmergeMap.set(
          nkey,
          Math.max(nodeEmergeMap.get(nkey) ?? 0, nodeEmerge),
        );
      }

      if (localT >= 0.55 && localT < 1 && stage.targetNodeKey) {
        ripples.set(stage.targetNodeKey, clamp01((localT - 0.55) / 0.45));
      }
    }

    return {
      isScrubbing: true,
      activeStage,
      activeStageIndex: activeStageIdx + 1,
      edgeDrawMap,
      edgeLabelOpacityMap,
      nodeEmergeMap,
      comets,
      ripples,
      focusNodeKey: activeStage?.targetNodeKey ?? null,
    };
  }, [layout, stages, totalStages, playProgress, playing]);

  // 联动通知父弹窗高亮上半区 DNA 区间条
  useEffect(() => {
    if (!onTimelineFocusBill) return;
    onTimelineFocusBill(
      animState.isScrubbing ? animState.activeStage?.billId ?? null : null,
    );
    return () => onTimelineFocusBill(null);
  }, [animState.isScrubbing, animState.activeStage?.billId, onTimelineFocusBill]);

  // 计算鼠标悬停时的直系血缘集合（全部祖先 + 全部后代）
  const hoveredLineageKeys = useMemo(() => {
    if (!hoveredKey) return null;
    const set = new Set([hoveredKey]);
    let cursor = layout.parentByKey.get(hoveredKey);
    while (cursor) {
      set.add(cursor);
      cursor = layout.parentByKey.get(cursor);
    }
    const stack = [hoveredKey];
    while (stack.length > 0) {
      const current = stack.pop();
      const children = layout.childrenByKey.get(current) ?? [];
      for (const childKey of children) {
        if (!set.has(childKey)) {
          set.add(childKey);
          stack.push(childKey);
        }
      }
    }
    return set;
  }, [hoveredKey, layout]);

  const handlePointerDown = (e) => {
    if (
      e.target.closest("[data-node-interactive='true']") ||
      e.target.closest(".gene-starmap-float-tools")
    ) {
      return;
    }
    dragRef.current = {
      startX: e.clientX,
      startY: e.clientY,
      originX: pan.x,
      originY: pan.y,
    };
  };

  const handlePointerMove = (e) => {
    if (!dragRef.current) return;
    const nextPan = {
      x: dragRef.current.originX + (e.clientX - dragRef.current.startX),
      y: dragRef.current.originY + (e.clientY - dragRef.current.startY),
    };
    viewRef.current = { ...viewRef.current, pan: nextPan };
    setPan(nextPan);
  };

  const handlePointerUp = () => {
    dragRef.current = null;
  };

  const milestoneButtons = useMemo(() => pickMilestoneButtons(stages), [stages]);
  const selectedSegment = useMemo(
    () =>
      (Array.isArray(segments)
        ? segments.find((s) => s.billId === activeBillId)
        : null) ?? null,
    [segments, activeBillId],
  );

  // 纯矢量 SVG viewBox：直接由 (pan, zoom, stageSize) 计算，彻底避免 CSS scale 导致的位图模糊
  const safeZoom = Math.max(0.1, zoom);
  const vbX = -pan.x / safeZoom;
  const vbY = -pan.y / safeZoom;
  const vbW = Math.max(100, stageSize.width) / safeZoom;
  const vbH = Math.max(100, stageSize.height) / safeZoom;

  const scrubPct =
    totalStages > 0 ? `${clamp01(playProgress / totalStages) * 100}%` : "100%";
  const currentStage = animState.activeStage;

  const coreContent = (
    <>
      {/* 浅色金融蓝图 · 纯矢量 SVG 画布 */}
      <div
        ref={stageRef}
        className="gene-starmap-stage"
        role="region"
        aria-label="可拆票血缘演化矢量图谱画布"
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerUp}
        onPointerLeave={handlePointerUp}
      >
        {/* 右上角悬浮毛玻璃缩放与全屏工具条 */}
        <div className="gene-starmap-float-tools">
          <button
            type="button"
            className="gene-starmap-float-icon-btn"
            onClick={() => zoomAroundCenter(-0.16)}
            title="缩小画布"
            aria-label="缩小画布"
          >
            －
          </button>
          <span className="gene-starmap-zoom-badge">
            {Math.round(zoom * 100)}%
          </span>
          <button
            type="button"
            className="gene-starmap-float-icon-btn"
            onClick={() => zoomAroundCenter(0.16)}
            title="放大画布"
            aria-label="放大画布"
          >
            ＋
          </button>
          <span className="gene-starmap-float-divider" aria-hidden="true" />
          <button
            type="button"
            className="gene-starmap-float-fit-btn"
            onClick={fitToStage}
          >
            适应画布
          </button>
          <span className="gene-starmap-float-divider" aria-hidden="true" />
          <button
            type="button"
            className="gene-starmap-float-fs-btn"
            onClick={() => setIsFullscreen((prev) => !prev)}
            title={isFullscreen ? "退出沉浸大屏（Esc）" : "全屏沉浸查看血缘星图"}
          >
            {isFullscreen ? "✕ 退出全屏" : "⛶ 全屏大屏"}
          </button>
        </div>

        {/* 纯矢量 SVG（任意倍率由浏览器矢量引擎直接光栅化，文字和曲线永不发虚） */}
        <svg
          className="gene-starmap-vector-svg"
          width={stageSize.width}
          height={stageSize.height}
          viewBox={`${vbX} ${vbY} ${vbW} ${vbH}`}
          role="img"
          aria-label="可拆票血缘演化矢量图"
        >
          <defs>
            {/* 仅作用于卡片底板的轻微阴影，绝不包裹文字节点，确保字体 100% 锐利 */}
            <filter
              id={`geneShadow-${uid}`}
              x="-8%"
              y="-10%"
              width="116%"
              height="128%"
            >
              <feDropShadow
                dx="0"
                dy="2"
                stdDeviation="2.5"
                floodColor="#172033"
                floodOpacity="0.065"
              />
            </filter>
            <linearGradient
              id={`geneOriginGrad-${uid}`}
              x1="0"
              y1="0"
              x2="0"
              y2="1"
            >
              <stop offset="0%" stopColor="#f4f9ff" />
              <stop offset="100%" stopColor="#eaf2fc" />
            </linearGradient>
            {/* 圆角卡片裁切区：使左侧 4.5px 语义色条严丝合缝贴合圆角 */}
            <clipPath id={`geneCardClip-${uid}`}>
              <rect x="0" y="0" width={NODE_W} height={NODE_H} rx="10" ry="10" />
            </clipPath>
          </defs>

          {/* 1. 矢量贝塞尔有向连线 + 连线胶囊标签 + 飞行演化光粒 */}
          {layout.edges.map((edge) => {
            const draw = animState.edgeDrawMap
              ? animState.edgeDrawMap.get(edge.id) ?? 0
              : 1;
            if (draw <= 0.005) return null;

            const labelOp = animState.edgeLabelOpacityMap
              ? animState.edgeLabelOpacityMap.get(edge.id) ?? 0
              : 1;
            const inHoveredLineage =
              hoveredLineageKeys &&
              hoveredLineageKeys.has(edge.fromKey) &&
              hoveredLineageKeys.has(edge.toKey);
            const dimmed = Boolean(hoveredLineageKeys && !inHoveredLineage);
            const isGrowing = draw < 0.995;

            const midX = (edge.x1 + edge.x2) / 2;
            const midY = (edge.y1 + edge.y2) / 2;
            const pathD = `M ${edge.x1} ${edge.y1} C ${midX} ${edge.y1}, ${midX} ${edge.y2}, ${edge.x2} ${edge.y2}`;
            const strokeColor =
              inHoveredLineage || isGrowing
                ? "#1e5aa8"
                : edge.retained
                  ? "#c27803"
                  : edge.isRemainder
                    ? "#94a9c0"
                    : "#5a8ec7";

            const displayLabel = ellipsizeByUnits(edge.label, 9.5);
            const pillW = Math.max(
              62,
              Math.min(130, Math.ceil(measureVisualUnits(displayLabel) * 11.5 + 18)),
            );
            const pillH = 22;
            const pillFill = inHoveredLineage
              ? "#1e5aa8"
              : edge.retained
                ? "#fffbeb"
                : "#ffffff";
            const pillStroke = inHoveredLineage
              ? "#1e5aa8"
              : edge.retained
                ? "#f3c669"
                : edge.isRemainder
                  ? "#cbd8e6"
                  : "#b8d0ea";
            const pillText = inHoveredLineage
              ? "#ffffff"
              : edge.retained
                ? "#92400e"
                : edge.isRemainder
                  ? "#536679"
                  : "#1e4b85";

            return (
              <g key={edge.id} opacity={dimmed ? 0.16 : 1}>
                <path
                  d={pathD}
                  pathLength="100"
                  fill="none"
                  stroke={strokeColor}
                  strokeWidth={inHoveredLineage || isGrowing ? 2.4 : 1.7}
                  strokeLinecap="round"
                  strokeDasharray={
                    isGrowing
                      ? "100"
                      : edge.isRemainder && !inHoveredLineage
                        ? "4 3"
                        : undefined
                  }
                  strokeDashoffset={isGrowing ? 100 * (1 - draw) : undefined}
                  className={
                    !isGrowing && inHoveredLineage ? "gene-edge-flow" : ""
                  }
                />
                {!isGrowing && (
                  <circle
                    cx={edge.x2}
                    cy={edge.y2}
                    r={inHoveredLineage ? 3.6 : 2.8}
                    fill={strokeColor}
                  />
                )}
                {labelOp > 0.02 && (
                  <g opacity={labelOp}>
                    <rect
                      x={midX - pillW / 2}
                      y={midY - pillH / 2}
                      width={pillW}
                      height={pillH}
                      rx={pillH / 2}
                      fill={pillFill}
                      stroke={pillStroke}
                      strokeWidth="1"
                    />
                    <text
                      x={midX}
                      y={midY + 4}
                      textAnchor="middle"
                      fontFamily={FONT_SANS}
                      fontSize="11.5"
                      fontWeight="600"
                      fill={pillText}
                    >
                      {displayLabel}
                    </text>
                  </g>
                )}
              </g>
            );
          })}

          {/* 沿贝塞尔曲线平滑飞行的演化光粒 */}
          {animState.comets.map((c) => (
            <g key={c.id} pointerEvents="none">
              <circle cx={c.x} cy={c.y} r="10.5" fill={c.color} opacity="0.2" />
              <circle cx={c.x} cy={c.y} r="4.6" fill={c.color} />
              <circle cx={c.x} cy={c.y} r="2" fill="#ffffff" />
            </g>
          ))}

          {/* 2. 纯矢量血缘节点卡片 */}
          {layout.nodes.map((node) => {
            const raw = node.raw;
            const emerge = animState.nodeEmergeMap
              ? animState.nodeEmergeMap.get(node.key) ?? 0
              : 1;
            if (emerge <= 0.01) return null;

            const isSelected = !node.isContainer && raw.billId === activeBillId;
            const isStageFocus =
              animState.isScrubbing && animState.focusNodeKey === node.key;
            const inHoveredLineage =
              hoveredLineageKeys && hoveredLineageKeys.has(node.key);
            const isHovered = hoveredKey === node.key;
            const categoryDimmed =
              !node.isContainer &&
              highlightedCategory &&
              raw.visualCategory !== highlightedCategory;
            const hoverDimmed = Boolean(hoveredLineageKeys && !inHoveredLineage);

            const finalOpacity = (categoryDimmed || hoverDimmed ? 0.24 : 1) * emerge;
            const rippleT = animState.ripples.get(node.key);

            const accent = node.isContainer
              ? CONTAINER_ACCENT
              : categoryAccent(raw.visualCategory);

            const topBadgeRaw = node.isContainer
              ? raw.kind === "ORIGIN_PACKAGE"
                ? "原始整包"
                : `二次拆票 · ${raw.splitBusinessTypeLabel ?? "子包"}`
              : raw.isRemainder
                ? "原包剩余区间"
                : `${raw.splitOrder ? `#${raw.splitOrder} ` : ""}${
                    raw.splitBusinessTypeLabel ?? "拆出子票"
                  }`;
            const topBadgeText = ellipsizeByUnits(
              topBadgeRaw,
              raw.retainedOnRejectOrCancel ? 11.5 : 14.5,
            );

            const statusRaw = node.isContainer
              ? `拆为 ${(raw.splitChildCount ?? 0) + 1} 段`
              : `${raw.circulationFlag || raw.billStatus || "-"}`;
            const statusText = ellipsizeByUnits(statusRaw, 6.2);
            const statusPillW = Math.max(
              52,
              Math.min(92, Math.ceil(measureVisualUnits(statusText) * 11.5 + 18)),
            );

            const amtRaw = `CNY ${formatAmount(raw.faceAmount)}`;
            const maxAmtUnits = Math.max(9, (NODE_W - 34 - statusPillW) / 14.2);
            const amtText = ellipsizeByUnits(amtRaw, maxAmtUnits * 1.65);

            const rangeRaw = shortRange(raw.rangeStartNo, raw.rangeEndNo);
            const rangeText = ellipsizeByUnits(rangeRaw, 22);

            const holderRaw = node.isContainer
              ? `共拆出 ${raw.splitChildCount ?? 0} 段子票 + 1 段剩余`
              : `持票：${raw.currentHolderName ?? "-"}`;
            const holderText = ellipsizeByUnits(
              holderRaw,
              node.isContainer ? 19.5 : 15.5,
            );

            const cardFill =
              raw.kind === "ORIGIN_PACKAGE"
                ? `url(#geneOriginGrad-${uid})`
                : raw.kind === "SPLIT_PARENT"
                  ? "#f9fbfe"
                  : isSelected
                    ? "#f4f9ff"
                    : isHovered && !node.isContainer
                      ? "#fafdff"
                      : "#ffffff";

            const cardStroke =
              isSelected || isStageFocus || inHoveredLineage || isHovered
                ? "#1e5aa8"
                : raw.kind === "ORIGIN_PACKAGE"
                  ? "#aac5e5"
                  : raw.kind === "SPLIT_PARENT"
                    ? "#9cb6d4"
                    : "#d2dfed";

            const slideX = emerge < 1 ? -26 * (1 - emerge) : 0;
            const cardScale = emerge < 1 ? 0.92 + 0.08 * emerge : 1;
            const tx = node.x + slideX + (NODE_W * (1 - cardScale)) / 2;
            const ty = node.y + (NODE_H * (1 - cardScale)) / 2;

            return (
              <g
                key={node.key}
                transform={
                  emerge < 1
                    ? `translate(${tx.toFixed(2)}, ${ty.toFixed(2)}) scale(${cardScale.toFixed(4)})`
                    : `translate(${node.x}, ${node.y})`
                }
                opacity={finalOpacity}
                data-node-interactive="true"
                className={
                  node.isContainer
                    ? "gene-vector-node-container"
                    : "gene-vector-node-leaf"
                }
                onMouseEnter={() => setHoveredKey(node.key)}
                onMouseLeave={() => setHoveredKey(null)}
                onClick={() => {
                  if (!node.isContainer && raw.billId != null) {
                    onSelectBill?.(raw.billId);
                  }
                }}
              >
                <title>
                  {`${topBadgeRaw} | ${amtRaw} (${Number(raw.ratioPercent ?? 100).toFixed(2)}%) | 区间 ${rangeRaw} | ${holderRaw}`}
                </title>

                {/* 选中或当前演化幕次聚焦外环 */}
                {(isSelected || isStageFocus) && (
                  <rect
                    x="-3.5"
                    y="-3.5"
                    width={NODE_W + 7}
                    height={NODE_H + 7}
                    rx="13"
                    fill="none"
                    stroke={isStageFocus ? "rgba(30,90,168,0.28)" : "rgba(30,90,168,0.18)"}
                    strokeWidth="4.5"
                  />
                )}

                {/* 拆票节点落地扩散光环 */}
                {rippleT != null && rippleT > 0 && rippleT < 1 && (
                  <rect
                    x={-4 - rippleT * 8}
                    y={-4 - rippleT * 5}
                    width={NODE_W + 8 + rippleT * 16}
                    height={NODE_H + 8 + rippleT * 10}
                    rx={13 + rippleT * 3}
                    fill="none"
                    stroke={accent.stroke}
                    strokeWidth="2.2"
                    opacity={(1 - rippleT) * 0.72}
                    pointerEvents="none"
                  />
                )}

                {/* 卡片底板（仅底板带轻微阴影，文字完全无滤镜） */}
                <rect
                  x="0"
                  y="0"
                  width={NODE_W}
                  height={NODE_H}
                  rx="10"
                  fill={cardFill}
                  stroke={cardStroke}
                  strokeWidth={isSelected || isStageFocus || isHovered ? 1.6 : 1.15}
                  strokeDasharray={raw.kind === "SPLIT_PARENT" ? "5 3" : undefined}
                  filter={`url(#geneShadow-${uid})`}
                />

                {/* 左侧 4.5px 语义色条（圆角精确裁切） */}
                <g clipPath={`url(#geneCardClip-${uid})`}>
                  <rect
                    x="0"
                    y="0"
                    width="4.5"
                    height={NODE_H}
                    fill={accent.stroke}
                  />
                </g>

                {/* 第一行：角色标签 + 拒签保留标记 + 金额占比 */}
                <text
                  x="14"
                  y="24"
                  fontFamily={FONT_SANS}
                  fontSize="12"
                  fontWeight="700"
                  fill={node.isContainer ? "#184b8c" : "#344a60"}
                >
                  {topBadgeText}
                </text>
                {raw.retainedOnRejectOrCancel && (
                  <g transform={`translate(${NODE_W - 88}, 12)`}>
                    <rect
                      x="0"
                      y="0"
                      width="32"
                      height="16"
                      rx="4"
                      fill="#fef2f2"
                      stroke="#fecaca"
                      strokeWidth="0.9"
                    />
                    <text
                      x="16"
                      y="11.5"
                      textAnchor="middle"
                      fontFamily={FONT_SANS}
                      fontSize="10"
                      fontWeight="700"
                      fill="#b91c1c"
                    >
                      保留
                    </text>
                  </g>
                )}
                <text
                  x={NODE_W - 12}
                  y="24"
                  textAnchor="end"
                  fontFamily={FONT_MONO}
                  fontSize="12"
                  fontWeight="700"
                  fill="#5f7285"
                >
                  {Number(raw.ratioPercent ?? 100).toFixed(1)}%
                </text>

                {/* 第二行：票面金额 + 语义状态胶囊 */}
                <text
                  x="14"
                  y="51"
                  fontFamily={FONT_MONO}
                  fontSize="14.5"
                  fontWeight="700"
                  fill="#162536"
                >
                  {amtText}
                </text>
                <rect
                  x={NODE_W - 12 - statusPillW}
                  y="35"
                  width={statusPillW}
                  height="22"
                  rx="11"
                  fill={accent.pillBg}
                />
                <text
                  x={NODE_W - 12 - statusPillW / 2}
                  y="50"
                  textAnchor="middle"
                  fontFamily={FONT_SANS}
                  fontSize="11.5"
                  fontWeight="700"
                  fill={accent.pillText}
                >
                  {statusText}
                </text>

                {/* 第三行：子票号段区间 */}
                <text
                  x="14"
                  y="74"
                  fontFamily={FONT_MONO}
                  fontSize="12"
                  fill="#1e5aa8"
                >
                  {rangeText}
                </text>

                {/* 第四行：持票人 & 票据 ID */}
                <text
                  x="14"
                  y="95"
                  fontFamily={FONT_SANS}
                  fontSize="12"
                  fill="#5f7285"
                >
                  {holderText}
                </text>
                {!node.isContainer && raw.billId != null && (
                  <text
                    x={NODE_W - 12}
                    y="95"
                    textAnchor="end"
                    fontFamily={FONT_MONO}
                    fontSize="11.5"
                    fill="#5f7285"
                  >
                    #{raw.billId}
                  </text>
                )}
              </g>
            );
          })}
        </svg>

        {/* 底部轻盈状态与操作角标 */}
        <div className="gene-starmap-corner-bar">
          <span className="gene-starmap-corner-badge">
            纯矢量画布 · 共 {layout.nodes.length} 个血缘节点 · {layout.maxDepth + 1} 个世代
          </span>
          <span className="gene-starmap-corner-badge">
            {isFullscreen
              ? "悬停高亮直系血缘 · 拖拽平移 · 滚轮直接无损缩放 · Esc 退出全屏"
              : "悬停高亮直系血缘 · 拖拽平移 · Ctrl + 滚轮无损缩放画布"}
          </span>
        </div>
      </div>

      {/* 底部拆票业务申请丝滑演化控制台 */}
      {totalStages > 0 ? (
        <div className="gene-playback-card">
          <div className="gene-playback-controls">
            <button
              type="button"
              className="gene-playback-btn-primary"
              onClick={() => {
                if (playing) {
                  setPlaying(false);
                } else {
                  stopAnimations();
                  if (progressRef.current >= totalStages - 0.02) {
                    progressRef.current = 0;
                    setPlayProgress(0);
                  }
                  setPlaying(true);
                }
              }}
            >
              {playing ? "❚❚ 暂停演化" : "▶ 播放拆票演化"}
            </button>

            <button
              type="button"
              className="gene-starmap-btn"
              disabled={playProgress <= 0.01}
              onClick={() => {
                const target = Math.max(0, Math.ceil(progressRef.current) - 1);
                tweenToProgress(target);
              }}
              title="平滑回退上一拆票步骤"
            >
              ‹ 上一步
            </button>
            <button
              type="button"
              className="gene-starmap-btn"
              disabled={playProgress >= totalStages - 0.01}
              onClick={() => {
                const target = Math.min(
                  totalStages,
                  Math.floor(progressRef.current) + 1,
                );
                tweenToProgress(target);
              }}
              title="平滑推进下一拆票步骤"
            >
              下一步 ›
            </button>

            {/* 连续丝滑进度条 + 拆票申请里程碑直达标签 */}
            <div className="gene-playback-scrubber">
              <div className="gene-playback-track-wrap">
                <input
                  type="range"
                  className="gene-playback-slider"
                  style={{ "--scrub-pct": scrubPct }}
                  min={0}
                  max={totalStages}
                  step={0.01}
                  value={playProgress}
                  onChange={(e) => {
                    stopAnimations();
                    setPlaying(false);
                    const v = Number(e.target.value);
                    progressRef.current = v;
                    setPlayProgress(v);
                  }}
                  aria-label="拆票申请演化连续时间轴"
                />
              </div>
              <div className="gene-playback-milestones">
                <button
                  type="button"
                  className={`gene-playback-milestone-btn${
                    playProgress <= 0.05 ? " is-current" : ""
                  }`}
                  onClick={() => tweenToProgress(0)}
                  title="回到原始整包起点"
                >
                  起点·原始整包
                </button>
                {milestoneButtons.map((st) => {
                  const isCur =
                    animState.activeStageIndex === st.index && playProgress > 0.05;
                  return (
                    <button
                      key={st.index}
                      type="button"
                      className={`gene-playback-milestone-btn${
                        isCur ? " is-current" : ""
                      }`}
                      onClick={() => tweenToProgress(st.index)}
                      title={`平滑跳转至：${st.title}`}
                    >
                      {st.shortLabel}
                    </button>
                  );
                })}
              </div>
            </div>

            <span className="gene-playback-counter">
              {playProgress <= 0.01
                ? `原始整包 / ${totalStages} 次拆票`
                : `拆票 ${Math.min(totalStages, Math.max(1, Math.ceil(playProgress)))} / ${totalStages}`}
            </span>

            <select
              className="gene-starmap-btn"
              value={speedFactor}
              onChange={(e) => setSpeedFactor(Number(e.target.value))}
              aria-label="播放速度"
            >
              <option value={0.6}>0.6x 慢速</option>
              <option value={1}>1.0x 丝滑</option>
              <option value={1.8}>1.8x 快速</option>
            </select>
          </div>

          {/* 当前拆票业务申请摘要条 */}
          <div className="gene-playback-event-strip">
            {playProgress <= 0.01 ? (
              <div className="gene-playback-event-main">
                <span className="gene-playback-code">原始整包</span>
                <strong>拆分起点已就绪</strong>
                <span className="gene-playback-transition">
                  点击「播放拆票演化」或拖动进度条，连续观看全部 {totalStages} 次拆票业务申请分支生长
                </span>
              </div>
            ) : currentStage ? (
              <>
                <div className="gene-playback-event-main">
                  <span className="gene-playback-code is-split">
                    {currentStage.badgeCode}
                  </span>
                  <strong>{currentStage.title}</strong>
                  {currentStage.transitionText && (
                    <span className="gene-playback-transition">
                      {currentStage.transitionText}
                    </span>
                  )}
                  {currentStage.metaText && (
                    <span className="gene-playback-meta mono">
                      {currentStage.metaText}
                    </span>
                  )}
                  {currentStage.eventTime && (
                    <span className="gene-playback-meta mono">
                      {formatTime(currentStage.eventTime)}
                    </span>
                  )}
                </div>

                {currentStage.triggerMessageInstanceId && onOpenMessage && (
                  <button
                    type="button"
                    className="gene-playback-msg-btn"
                    onClick={() => {
                      setIsFullscreen(false);
                      onOpenMessage(currentStage.triggerMessageInstanceId);
                    }}
                  >
                    查看拆票申请报文 XML →
                  </button>
                )}
              </>
            ) : null}
          </div>
        </div>
      ) : (
        <div className="gene-playback-card">
          <span className="gene-starmap-hint">
            当前票据包尚未发生拆票业务，图谱仅展示原始整包节点。
          </span>
        </div>
      )}
    </>
  );

  // 全屏沉浸大屏通过 Portal 渲染到 body 顶层
  if (isFullscreen) {
    return (
      <>
        <div className="gene-starmap-wrap">
          <div
            className="gene-playback-card"
            style={{ alignItems: "center", padding: "28px 16px" }}
          >
            <span className="gene-starmap-hint">
              正在沉浸大屏模式中浏览「血缘演化星图」…
            </span>
            <button
              type="button"
              className="gene-playback-btn-primary"
              onClick={() => setIsFullscreen(false)}
            >
              返回弹窗内嵌视图
            </button>
          </div>
        </div>

        {createPortal(
          <div
            className="gene-starmap-fs-overlay"
            role="dialog"
            aria-modal="true"
            aria-label="血缘演化星图沉浸大屏"
          >
            <div className="gene-starmap-fs-header">
              <div className="gene-starmap-fs-title-group">
                <h3>血缘演化星图</h3>
                <span className="gene-starmap-fs-badge">沉浸大屏 · 纯矢量</span>
                {summary && (
                  <span className="gene-starmap-fs-meta mono">
                    {formatPackageSpaced(summary.packageNo)} · 整包 CNY{" "}
                    {formatAmount(summary.totalAmount)} · {summary.subBillCount}{" "}
                    段子票 · 拆票 {summary.splitCount} 次
                  </span>
                )}
              </div>
              <div className="gene-starmap-fs-actions">
                <button
                  type="button"
                  className="gene-starmap-btn"
                  onClick={fitToStage}
                >
                  适应大屏
                </button>
                <button
                  type="button"
                  className="gene-starmap-fs-exit-btn"
                  onClick={() => setIsFullscreen(false)}
                >
                  ✕ 退出全屏（Esc）
                </button>
              </div>
            </div>

            {selectedSegment && (
              <div className="gene-starmap-fs-selected">
                <div className="gene-starmap-fs-selected-main">
                  <span
                    className="gene-star-node-pill"
                    style={{
                      background: categoryAccent(selectedSegment.visualCategory)
                        .pillBg,
                      color: categoryAccent(selectedSegment.visualCategory)
                        .pillText,
                    }}
                  >
                    {selectedSegment.billStatus} · {selectedSegment.circulationFlag}
                  </span>
                  <strong className="mono">
                    {shortRange(
                      selectedSegment.rangeStartNo,
                      selectedSegment.rangeEndNo,
                    )}
                  </strong>
                  <span className="gene-starmap-fs-selected-amt mono">
                    CNY {formatAmount(selectedSegment.faceAmount)}（占比{" "}
                    {Number(selectedSegment.ratioPercent ?? 0).toFixed(2)}%）
                  </span>
                  <span className="gene-starmap-fs-selected-holder">
                    当前持票人：<b>{selectedSegment.currentHolderName ?? "-"}</b> · 票据 #
                    {selectedSegment.billId}
                  </span>
                </div>
                <div className="gene-starmap-fs-selected-ops">
                  {onLocateBill && (
                    <button
                      type="button"
                      className="gene-playback-btn-primary"
                      onClick={() => {
                        setIsFullscreen(false);
                        onLocateBill(selectedSegment.billId);
                      }}
                    >
                      定位该子票
                    </button>
                  )}
                  {onOpenSpecimen && (
                    <button
                      type="button"
                      className="gene-starmap-btn"
                      onClick={() => {
                        setIsFullscreen(false);
                        onOpenSpecimen(selectedSegment.billId);
                      }}
                    >
                      票面正背面
                    </button>
                  )}
                </div>
              </div>
            )}

            <div className="gene-starmap-fs-body">{coreContent}</div>
          </div>,
          document.body,
        )}
      </>
    );
  }

  return <div className="gene-starmap-wrap">{coreContent}</div>;
}
