import { useCallback, useEffect, useId, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { formatAmount } from "../utils/formatters";
import { ellipsizeByUnits, measureVisualUnits } from "../utils/svgText";
import { MessageTraceSwimlaneModal } from "./MessageTraceSwimlaneModal";
import "../styles/traceAndGraph.css";

const FONT_SANS = '"Segoe UI", "Microsoft YaHei", sans-serif';
const FONT_MONO = 'Consolas, "Courier New", monospace';

const CATEGORY_COLORS = {
  ISSUE: "#1e5aa8",
  ENDORSE: "#0f766e",
  GUARANTEE: "#0284c7",
  PLEDGE: "#4338ca",
  PLEDGE_RELEASE: "#0d9488",
  DISCOUNT: "#c27803",
  DISCOUNT_REDEMPTION: "#0f766e",
  TRADE: "#1e5aa8",
  REDISCOUNT: "#b91c1c",
  PAYMENT: "#15803d",
  RECOURSE: "#c2410c",
  TERMINAL: "#15803d",
};

const TONE_STYLES = {
  red: { bg: "#fee2e2", fg: "#b91c1c" },
  blue: { bg: "#dbeafe", fg: "#1d4ed8" },
  primary: { bg: "#1e5aa8", fg: "#ffffff" },
  amber: { bg: "#fef3c7", fg: "#b45309" },
  teal: { bg: "#ccfbf1", fg: "#0f766e" },
  indigo: { bg: "#e0e7ff", fg: "#4338ca" },
  green: { bg: "#dcfce7", fg: "#15803d" },
  orange: { bg: "#ffedd5", fg: "#c2410c" },
  gray: { bg: "#e2e8f0", fg: "#475569" },
};

const VISUAL_CAT_COLORS = {
  CIRCULABLE: "#0f766e",
  PROCESSING: "#c27803",
  PLEDGED: "#4338ca",
  SETTLED: "#15803d",
  RESTRICTED: "#b91c1c",
  OVERDUE: "#c2410c",
  PENDING: "#1e5aa8",
  TERMINATED: "#64748b",
};

function shortWan(amt) {
  if (amt == null) return "-";
  const num = Number(amt);
  if (Number.isNaN(num)) return "-";
  if (num >= 10000) {
    return `¥${(num / 10000).toFixed(2).replace(/\.?0+$/, "")}万`;
  }
  return `¥${num.toFixed(2)}`;
}

function stepAccent(step) {
  if (!step) return "#1e5aa8";
  if (step.voidedAttempt) return "#64748b";
  if (step.splitRetained) return "#d97706";
  if (step.semanticTone === "red") return "#b91c1c";
  if (step.isTerminal) {
    return VISUAL_CAT_COLORS[step.visualCategory] || "#15803d";
  }
  return CATEGORY_COLORS[step.category] || "#1e5aa8";
}

function arrowPolygon(x, y, angleRad = 0, len = 8, halfW = 4) {
  const cos = Math.cos(angleRad);
  const sin = Math.sin(angleRad);
  const bx = x - cos * len;
  const by = y - sin * len;
  const p1x = bx - sin * halfW;
  const p1y = by + cos * halfW;
  const p2x = bx + sin * halfW;
  const p2y = by - cos * halfW;
  return `${x.toFixed(1)},${y.toFixed(1)} ${p1x.toFixed(1)},${p1y.toFixed(1)} ${p2x.toFixed(1)},${p2y.toFixed(1)}`;
}

/**
 * 构建视角 A：「仅当前子票（含父代来历）」严格从左向右单向线性布局。
 */
function buildSubBillLayout(subBillChain, summary, showVoided) {
  const rawSteps = Array.isArray(subBillChain?.steps) ? subBillChain.steps : [];
  const steps = rawSteps.filter((s) => showVoided || !s.voidedAttempt);
  if (steps.length === 0) {
    return {
      mode: "SUB_BILL",
      cards: [],
      edges: [],
      zones: [],
      width: 820,
      height: 300,
    };
  }

  const CARD_W = 212;
  const CARD_H = 118;
  const GAP_X = 76;
  const PAD_X = 36;
  const TOP_Y = 66;

  let maxExtraBottom = 0;
  const cards = steps.map((st, idx) => {
    const x = PAD_X + idx * (CARD_W + GAP_X);
    const y = TOP_Y;
    const atts = Array.isArray(st.attachments) ? st.attachments : [];
    const extraH = atts.length * 30 + (st.bridgeNote ? 26 : 0);
    if (extraH > maxExtraBottom) maxExtraBottom = extraH;
    return {
      ...st,
      x,
      y,
      w: CARD_W,
      h: CARD_H,
      cx: x + CARD_W / 2,
      cy: y + CARD_H / 2,
      accent: stepAccent(st),
    };
  });

  const edges = [];
  for (let i = 1; i < cards.length; i++) {
    const prev = cards[i - 1];
    const curr = cards[i];
    const x1 = prev.x + prev.w;
    const x2 = curr.x;
    const y = curr.cy;
    edges.push({
      id: `SUB-EDGE-${prev.id}-${curr.id}`,
      x1,
      y1: y,
      x2,
      y2: y,
      label: curr.edgeLabel || null,
      dvpText: curr.dvpText || null,
      color: curr.dashed ? "#94a3b8" : curr.accent,
      dashed: Boolean(curr.dashed),
      targetStepId: curr.id,
    });
  }

  const zones = [];
  const ancestorCards = cards.filter((c) => c.phase === "ANCESTOR");
  const currentCards = cards.filter((c) => c.phase !== "ANCESTOR");
  const zoneBottom = TOP_Y + CARD_H + maxExtraBottom + 26;

  if (ancestorCards.length > 0 && currentCards.length > 0) {
    const aFirst = ancestorCards[0];
    const aLast = ancestorCards[ancestorCards.length - 1];
    zones.push({
      id: "ZONE-ANCESTOR",
      x: aFirst.x - 14,
      y: 18,
      w: aLast.x + aLast.w - aFirst.x + 28,
      h: zoneBottom - 18,
      title: `父代共享血缘（${subBillChain?.ancestorSummary || "原整包演进"}）`,
      tone: "ancestor",
    });

    const cFirst = currentCards[0];
    const cLast = currentCards[currentCards.length - 1];
    zones.push({
      id: "ZONE-CURRENT",
      x: cFirst.x - 14,
      y: 18,
      w: cLast.x + cLast.w - cFirst.x + 28,
      h: zoneBottom - 18,
      title: `★ 当前子票 #${summary?.selectedBillId ?? ""}（${summary?.selectedRangeShort || "整包"} · ${shortWan(summary?.selectedAmount)}）专属轨迹`,
      tone: "current",
    });
  } else {
    const first = cards[0];
    const last = cards[cards.length - 1];
    zones.push({
      id: "ZONE-SINGLE",
      x: first.x - 14,
      y: 18,
      w: last.x + last.w - first.x + 28,
      h: zoneBottom - 18,
      title: `票据 #${summary?.selectedBillId ?? ""} 完整单向线性流转轨迹（${summary?.selectedRangeShort || "整包"} · ${shortWan(summary?.selectedAmount)}）`,
      tone: "current",
    });
  }

  const width = Math.max(
    860,
    PAD_X * 2 + cards.length * CARD_W + Math.max(0, cards.length - 1) * GAP_X,
  );
  const height = Math.max(290, zoneBottom + 26);

  return {
    mode: "SUB_BILL",
    cards,
    edges,
    zones,
    width,
    height,
  };
}

/**
 * 构建视角 B：「全包分流全景」共享签发主干 + 等分化拆包母线 + 递归水平分轨树布局。
 * 严格从左向右，支持任意深度二次/三次拆包，零回头飞线、零交叉。
 */
function buildPackageLayout(trunk, packageTree, showVoided, focusedBillId) {
  const trunkSteps = Array.isArray(trunk) ? trunk : [];
  const rootBranches = Array.isArray(packageTree?.branches) ? packageTree.branches : [];
  if (trunkSteps.length === 0 && rootBranches.length === 0) {
    return {
      mode: "PACKAGE",
      cards: [],
      edges: [],
      buses: [],
      groups: [],
      laneTags: [],
      headers: [],
      width: 900,
      height: 360,
    };
  }

  const TRUNK_W = 176;
  const TRUNK_H = 82;
  const TRUNK_GAP = 42;
  const STEP_W = 204;
  const STEP_H = 84;
  const STEP_GAP = 62;
  const BUS_LEAD = 46;
  const BUS_AFTER = 68;
  const ROW_H = 112;
  const PAD_X = 28;
  const TOP_Y = 52;

  const cards = [];
  const edges = [];
  const buses = [];
  const groups = [];
  const laneTags = [];

  const trunkStartX = PAD_X;
  const trunkEndX =
    trunkStartX +
    trunkSteps.length * TRUNK_W +
    Math.max(0, trunkSteps.length - 1) * TRUNK_GAP;
  const mainBusX = trunkEndX + BUS_LEAD;
  const branchStartX = packageTree?.hasSplits ? mainBusX + BUS_AFTER : trunkEndX + STEP_GAP;

  let nextRowY = TOP_Y;
  let maxX = branchStartX + STEP_W + 40;

  function visibleStepsOf(branch) {
    const raw = Array.isArray(branch?.steps) ? branch.steps : [];
    return raw.filter((s) => showVoided || !s.voidedAttempt);
  }

  function isBranchHighlighted(branch) {
    if (focusedBillId == null) return true;
    const ids = Array.isArray(branch?.billIds) ? branch.billIds : [branch?.billId];
    return ids.includes(focusedBillId);
  }

  function layoutBranch(branch, startX, parentBusX) {
    const highlighted = isBranchHighlighted(branch);
    const steps = visibleStepsOf(branch);

    if (!branch.isGroup || !Array.isArray(branch.children) || branch.children.length === 0) {
      // 叶子泳道：占 1 行，严格水平向右排列（存在入市桥梁或保证徽标时自动增高避免与下一行撞车）
      const rowY = nextRowY;
      const hasBottomTag = steps.some(
        (s) => Boolean(s.bridgeNote) || (Array.isArray(s.attachments) && s.attachments.length > 0),
      );
      nextRowY += ROW_H + (hasBottomTag ? 28 : 0);
      const cy = rowY + STEP_H / 2;

      const isTargetLane = focusedBillId != null && branch.billId === focusedBillId;
      laneTags.push({
        id: `TAG-${branch.branchId}`,
        x: startX,
        y: rowY - 8,
        text: `${isTargetLane ? "★ " : ""}#${branch.billId} · ${branch.rangeShort || "整包"} · ${shortWan(branch.faceAmount)} · ${branch.statusLabel || "-"}`,
        color: VISUAL_CAT_COLORS[branch.visualCategory] || "#0f766e",
        dimmed: !highlighted,
        billId: branch.billId,
      });

      let prevX = parentBusX;
      steps.forEach((st, idx) => {
        const sx = startX + idx * (STEP_W + STEP_GAP);
        const accent = stepAccent(st);
        const card = {
          ...st,
          x: sx,
          y: rowY,
          w: STEP_W,
          h: STEP_H,
          cx: sx + STEP_W / 2,
          cy,
          accent,
          dimmed: !highlighted,
          isTargetCard: isTargetLane && (st.isTerminal || idx === steps.length - 1),
        };
        cards.push(card);
        if (sx + STEP_W + 32 > maxX) maxX = sx + STEP_W + 32;

        edges.push({
          id: `PKG-EDGE-${branch.branchId}-${st.id}`,
          x1: prevX,
          y1: cy,
          x2: sx,
          y2: cy,
          label: st.edgeLabel || (idx === 0 ? "拆包分流" : null),
          dvpText: st.dvpText || null,
          color: st.dashed ? "#94a3b8" : accent,
          dashed: Boolean(st.dashed),
          dimmed: !highlighted,
          targetStepId: st.id,
        });
        prevX = sx + STEP_W;
      });

      return { minY: rowY, maxY: rowY + STEP_H, entryCy: cy, maxRightX: prevX };
    }

    // 嵌套拆包分组：先算出前缀宽度，再递归布局子泳道，最后把前缀步骤垂直居中在子泳道中点
    const groupStartY = nextRowY;
    const prefixW =
      steps.length > 0
        ? steps.length * STEP_W + (steps.length - 1) * STEP_GAP
        : 0;
    const subBusX = startX + prefixW + (steps.length > 0 ? 34 : 0);
    const childStartX = subBusX + 58;

    const childMetrics = branch.children.map((child) =>
      layoutBranch(child, childStartX, subBusX),
    );

    const firstChildCy = childMetrics[0].entryCy;
    const lastChildCy = childMetrics[childMetrics.length - 1].entryCy;
    const midCy = (firstChildCy + lastChildCy) / 2;
    const prefixY = midCy - STEP_H / 2;
    const groupEndY = childMetrics[childMetrics.length - 1].maxY;
    const groupMaxRight = Math.max(
      ...childMetrics.map((m) => m.maxRightX),
      startX + prefixW + 32,
    );

    groups.push({
      id: `GRP-BOX-${branch.branchId}`,
      x: startX - 10,
      y: groupStartY - 22,
      w: groupMaxRight - startX + 24,
      h: groupEndY - groupStartY + 32,
      highlighted,
      title: `嵌套拆包 ${branch.rangeShort || ""}（${shortWan(branch.faceAmount)}）`,
    });

    let prevX = parentBusX;
    steps.forEach((st, idx) => {
      const sx = startX + idx * (STEP_W + STEP_GAP);
      const accent = stepAccent(st);
      cards.push({
        ...st,
        x: sx,
        y: prefixY,
        w: STEP_W,
        h: STEP_H,
        cx: sx + STEP_W / 2,
        cy: midCy,
        accent,
        dimmed: !highlighted,
      });
      edges.push({
        id: `PKG-PRE-${branch.branchId}-${st.id}`,
        x1: prevX,
        y1: midCy,
        x2: sx,
        y2: midCy,
        label: st.edgeLabel || "拆包分支",
        dvpText: st.dvpText || null,
        color: st.dashed ? "#94a3b8" : accent,
        dashed: Boolean(st.dashed),
        dimmed: !highlighted,
        targetStepId: st.id,
      });
      prevX = sx + STEP_W;
    });

    // 绘制二次拆包竖直母线
    buses.push({
      id: `SUB-BUS-${branch.branchId}`,
      xFrom: prevX,
      busX: subBusX,
      entryCy: midCy,
      topCy: firstChildCy,
      bottomCy: lastChildCy,
      color: "#4338ca",
      dimmed: !highlighted,
    });

    return {
      minY: groupStartY,
      maxY: groupEndY,
      entryCy: midCy,
      maxRightX: groupMaxRight,
    };
  }

  const branchMetrics = rootBranches.map((br) =>
    layoutBranch(br, branchStartX, packageTree?.hasSplits ? mainBusX : trunkEndX),
  );

  // 计算共享签发主干的垂直居中位置
  const firstEntryCy =
    branchMetrics.length > 0 ? branchMetrics[0].entryCy : TOP_Y + TRUNK_H / 2;
  const lastEntryCy =
    branchMetrics.length > 0
      ? branchMetrics[branchMetrics.length - 1].entryCy
      : TOP_Y + TRUNK_H / 2;
  const trunkCy = (firstEntryCy + lastEntryCy) / 2;
  const trunkY = Math.max(TOP_Y, trunkCy - TRUNK_H / 2);
  const actualTrunkCy = trunkY + TRUNK_H / 2;

  let trunkExtraBottom = 0;
  trunkSteps.forEach((ts, idx) => {
    const tx = trunkStartX + idx * (TRUNK_W + TRUNK_GAP);
    const accent = stepAccent(ts);
    const atts = Array.isArray(ts.attachments) ? ts.attachments : [];
    const ex = atts.length * 30;
    if (ex > trunkExtraBottom) trunkExtraBottom = ex;

    cards.push({
      ...ts,
      isTrunk: true,
      x: tx,
      y: trunkY,
      w: TRUNK_W,
      h: TRUNK_H,
      cx: tx + TRUNK_W / 2,
      cy: actualTrunkCy,
      accent,
      dimmed: false,
    });

    if (idx > 0) {
      const prevRight = trunkStartX + (idx - 1) * (TRUNK_W + TRUNK_GAP) + TRUNK_W;
      edges.push({
        id: `TRUNK-EDGE-${ts.id}`,
        x1: prevRight,
        y1: actualTrunkCy,
        x2: tx,
        y2: actualTrunkCy,
        label: ts.edgeLabel || null,
        dvpText: null,
        color: ts.dashed ? "#94a3b8" : accent,
        dashed: Boolean(ts.dashed),
        dimmed: false,
        targetStepId: ts.id,
      });
    }
  });

  if (packageTree?.hasSplits && branchMetrics.length > 0) {
    buses.push({
      id: "MAIN-SPLIT-BUS",
      xFrom: trunkEndX,
      busX: mainBusX,
      entryCy: actualTrunkCy,
      topCy: firstEntryCy,
      bottomCy: lastEntryCy,
      color: "#0f766e",
      dimmed: false,
    });
  }

  const headers = [
    {
      id: "HDR-TRUNK",
      x: trunkStartX,
      y: 24,
      text: "① 整包签发共享主干（出票 → 承兑[+保证] → 收票）",
    },
    {
      id: "HDR-BRANCH",
      x: branchStartX,
      y: 24,
      text: packageTree?.hasSplits
        ? "② 等分化拆包分流泳道（严格从左向右，零回头飞线）"
        : "② 票据后续流转与交易轨迹",
    },
  ];

  const width = Math.max(920, maxX + 24);
  const height = Math.max(
    340,
    nextRowY + 24,
    trunkY + TRUNK_H + trunkExtraBottom + 36,
  );

  return {
    mode: "PACKAGE",
    cards,
    edges,
    buses,
    groups,
    laneTags,
    headers,
    width,
    height,
  };
}

/**
 * 票据单向线性流转图核心组件：
 * - 默认「仅当前子票（含父代来历）」，沿 parent_bill_id 还原完整拆票血缘与业务步骤
 * - 一键切换「全包分流全景」，左侧共享签发主干 + 右侧等分化拆包水平泳道树
 * - 未成交尝试（撤回/退回/作废）默认隐藏，支持右上角一键勾选展开排障
 */
export function BillCirculationGraph({
  billId = null,
  dealId = null,
  initialScope = "SUB_BILL",
  onSelectBill,
  onOpenMessage,
  copyText,
  standaloneFullscreen = false,
}) {
  const uid = useId().replace(/:/g, "");
  const stageRef = useRef(null);

  const [activeBillId, setActiveBillId] = useState(billId);
  const [scope, setScope] = useState(initialScope);
  const [showVoided, setShowVoided] = useState(false);
  const [focusedBillId, setFocusedBillId] = useState(billId);
  const [isFullscreen, setIsFullscreen] = useState(standaloneFullscreen);

  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [selectedItemId, setSelectedItemId] = useState(null);
  const [traceTarget, setTraceTarget] = useState(null);

  const [stageSize, setStageSize] = useState({ width: 960, height: 420 });
  const [zoom, setZoom] = useState(1);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const viewRef = useRef({ zoom: 1, pan: { x: 0, y: 0 } });
  const dragRef = useRef(null);

  useEffect(() => {
    setActiveBillId(billId);
    setFocusedBillId(billId);
  }, [billId]);

  useEffect(() => {
    viewRef.current = { zoom, pan };
  }, [zoom, pan]);

  useEffect(() => {
    let url = null;
    if (dealId) {
      url = `/api/trades/deals/${encodeURIComponent(dealId)}/flow-graph`;
    } else if (activeBillId != null) {
      url = `/api/bills/${activeBillId}/circulation-graph?scope=${scope}`;
    }
    if (!url) return undefined;

    let cancelled = false;
    setLoading(true);
    setError("");
    fetch(url)
      .then(async (res) => {
        if (!res.ok) {
          throw new Error(`加载票据线性流转图失败（HTTP ${res.status}）`);
        }
        return res.json();
      })
      .then((body) => {
        if (cancelled) return;
        setData(body);
        if (dealId && body?.summary?.scope) {
          setScope(body.summary.scope);
        }
        if (body?.summary?.selectedBillId != null) {
          setFocusedBillId(body.summary.selectedBillId);
        }
        const subSteps = Array.isArray(body?.subBillChain?.steps)
          ? body.subBillChain.steps
          : [];
        const focusStep =
          subSteps.find((s) => s.isFocus) ||
          subSteps.find((s) => s.splitRetained) ||
          subSteps.find((s) => s.phase === "CURRENT" && !s.isTerminal && !s.voidedAttempt) ||
          subSteps[subSteps.length - 1] ||
          null;
        setSelectedItemId(focusStep?.id ?? null);
        setLoading(false);
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err?.message || "加载票据线性流转图失败");
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [activeBillId, dealId]);

  const summary = data?.summary ?? null;
  const segments = useMemo(
    () => (Array.isArray(data?.segments) ? data.segments : []),
    [data],
  );
  const riskBadges = Array.isArray(summary?.riskBadges) ? summary.riskBadges : [];
  const voidedCount =
    scope === "SUB_BILL"
      ? Number(summary?.subVoidedAttemptCount ?? 0)
      : Number(summary?.packageVoidedAttemptCount ?? 0);

  const layout = useMemo(() => {
    if (!data) {
      return {
        mode: scope,
        cards: [],
        edges: [],
        zones: [],
        buses: [],
        groups: [],
        laneTags: [],
        headers: [],
        width: 820,
        height: 320,
      };
    }
    if (scope === "PACKAGE") {
      return buildPackageLayout(
        data.trunk,
        data.packageTree,
        showVoided,
        focusedBillId,
      );
    }
    return buildSubBillLayout(data.subBillChain, summary, showVoided);
  }, [data, scope, showVoided, focusedBillId, summary]);

  // 索引所有可点击对象（卡片 + 挂载在卡片下的保证增信徽标）
  const selectableMap = useMemo(() => {
    const map = new Map();
    for (const c of layout.cards || []) {
      map.set(c.id, c);
      if (Array.isArray(c.attachments)) {
        for (const att of c.attachments) {
          map.set(att.id, att);
        }
      }
    }
    return map;
  }, [layout.cards]);

  const selectedItem = useMemo(() => {
    if (selectedItemId && selectableMap.has(selectedItemId)) {
      return selectableMap.get(selectedItemId);
    }
    const cards = layout.cards || [];
    return (
      cards.find((c) => c.isFocus) ||
      cards.find((c) => c.splitRetained) ||
      cards[cards.length - 1] ||
      null
    );
  }, [selectedItemId, selectableMap, layout.cards]);

  useEffect(() => {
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
  }, [isFullscreen, loading]);

  const fitToStage = useCallback(() => {
    const el = stageRef.current;
    if (!el) return;
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return;
    setStageSize({ width: Math.round(rect.width), height: Math.round(rect.height) });
    const padW = isFullscreen ? 48 : 24;
    const padH = isFullscreen ? 48 : 34;
    const sx = (rect.width - padW) / layout.width;
    const sy = (rect.height - padH) / layout.height;
    const nextZ = Number(
      Math.max(0.28, Math.min(isFullscreen ? 1.15 : 1.0, Math.min(sx, sy))).toFixed(3),
    );
    const ox = Math.round((rect.width - layout.width * nextZ) / 2);
    const oy = Math.round((rect.height - layout.height * nextZ) / 2);
    viewRef.current = { zoom: nextZ, pan: { x: ox, y: oy } };
    setZoom(nextZ);
    setPan({ x: ox, y: oy });
  }, [layout.width, layout.height, isFullscreen]);

  useEffect(() => {
    if (loading || !data) return undefined;
    const t = window.setTimeout(fitToStage, 35);
    return () => window.clearTimeout(t);
  }, [loading, data, isFullscreen, scope, showVoided, fitToStage]);

  useEffect(() => {
    if (!isFullscreen || standaloneFullscreen) return undefined;
    const onEsc = (e) => {
      if (e.key === "Escape") {
        e.preventDefault();
        e.stopImmediatePropagation();
        setIsFullscreen(false);
      }
    };
    window.addEventListener("keydown", onEsc, true);
    return () => window.removeEventListener("keydown", onEsc, true);
  }, [isFullscreen, standaloneFullscreen]);

  useEffect(() => {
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
      const nextZ = Number(Math.max(0.25, Math.min(3.0, curZ * factor)).toFixed(3));
      const wx = (cx - curP.x) / curZ;
      const wy = (cy - curP.y) / curZ;
      const nextP = { x: Math.round(cx - wx * nextZ), y: Math.round(cy - wy * nextZ) };
      viewRef.current = { zoom: nextZ, pan: nextP };
      setZoom(nextZ);
      setPan(nextP);
    };
    el.addEventListener("wheel", onWheel, { passive: false });
    return () => el.removeEventListener("wheel", onWheel);
  }, [isFullscreen, loading]);

  const safeZoom = Math.max(0.1, zoom);
  const vbX = -pan.x / safeZoom;
  const vbY = -pan.y / safeZoom;
  const vbW = Math.max(100, stageSize.width) / safeZoom;
  const vbH = Math.max(100, stageSize.height) / safeZoom;

  const focusedSegment = useMemo(
    () => segments.find((s) => s.billId === focusedBillId) || null,
    [segments, focusedBillId],
  );

  const renderCard = (card) => {
    const isSel = selectedItem?.id === card.id;
    const tone = TONE_STYLES[card.semanticTone] || null;
    const atts = Array.isArray(card.attachments) ? card.attachments : [];
    const isCompact = layout.mode === "PACKAGE";

    const headerTitle = isCompact
      ? ellipsizeByUnits(card.isTrunk ? `${card.stepNo} ${card.title}` : card.title, 11.5)
      : ellipsizeByUnits(`${card.stepNo} · ${card.title}`, 11.8);
    const partyDisplay = ellipsizeByUnits(
      card.partyShortName || card.partyName || "-",
      isCompact ? 11.8 : 13.0,
    );
    const badgeText = card.semanticBadge
      ? ellipsizeByUnits(card.semanticBadge, isCompact ? 11.5 : 12.5)
      : null;
    const badgeW = badgeText
      ? Math.min(card.w - 22, Math.max(58, Math.ceil(measureVisualUnits(badgeText) * 10.2 + 16)))
      : 0;

    return (
      <g
        key={card.id}
        transform={`translate(${card.x}, ${card.y})`}
        data-graph-interactive="true"
        style={{ cursor: "pointer" }}
        opacity={card.dimmed ? 0.36 : 1}
        onClick={(e) => {
          e.stopPropagation();
          setSelectedItemId(card.id);
          if (layout.mode === "PACKAGE" && card.billId && !card.isTrunk) {
            setFocusedBillId(card.billId);
          }
        }}
      >
        <title>{`${card.title} · ${card.partyName || "-"}\n${card.detail || ""}`}</title>

        {(isSel || card.isTargetCard) && (
          <rect
            x="-3.5"
            y="-3.5"
            width={card.w + 7}
            height={card.h + 7}
            rx="12.5"
            fill="none"
            stroke={isSel ? "rgba(30,90,168,0.34)" : "rgba(29,78,216,0.22)"}
            strokeWidth="3.5"
          />
        )}

        <rect
          x="0"
          y="0"
          width={card.w}
          height={card.h}
          rx="10"
          fill={isSel ? "#f4f9ff" : card.voidedAttempt ? "#f8fafc" : "#ffffff"}
          stroke={isSel ? "#1e5aa8" : card.accent}
          strokeWidth={isSel ? 2.1 : 1.3}
          strokeDasharray={card.dashed ? "5 3.5" : undefined}
          filter={`url(#graphShadow-${uid})`}
        />
        <rect x="0" y="0" width="4.5" height={card.h} rx="2" fill={card.accent} />

        {/* 顶行：步骤标题 + 报文码 */}
        <text
          x="12"
          y="20"
          fontFamily={FONT_SANS}
          fontSize="11.2"
          fontWeight="700"
          fill={card.accent}
        >
          {headerTitle}
        </text>
        {card.messageCode && (
          <text
            x={card.w - 9}
            y="20"
            textAnchor="end"
            fontFamily={FONT_MONO}
            fontSize="10.2"
            fill="#5f7285"
          >
            {ellipsizeByUnits(String(card.messageCode).split(" ")[0], 7.2)}
          </text>
        )}

        {/* 主体名称 */}
        <text
          x="12"
          y={isCompact ? 42 : 45}
          fontFamily={FONT_SANS}
          fontSize="12.5"
          fontWeight="700"
          fill="#162536"
        >
          {partyDisplay}
        </text>

        {/* 语义角标 或 角色+渠道 */}
        {badgeText && tone ? (
          <g transform={`translate(12, ${isCompact ? 50 : 54})`}>
            <rect x="0" y="0" width={badgeW} height="19" rx="4" fill={tone.bg} />
            <text
              x="7"
              y="13.2"
              fontFamily={FONT_SANS}
              fontSize="10.5"
              fontWeight="700"
              fill={tone.fg}
            >
              {badgeText}
            </text>
            {card.channelCode && badgeW < card.w - 64 && (
              <text
                x={card.w - 22}
                y="13.2"
                textAnchor="end"
                fontFamily={FONT_MONO}
                fontSize="10.2"
                fill="#5f7285"
              >
                {card.channelCode}
              </text>
            )}
          </g>
        ) : (
          <text
            x="12"
            y={isCompact ? 64 : 67}
            fontFamily={FONT_SANS}
            fontSize="11.2"
            fill="#5f7285"
          >
            {ellipsizeByUnits(
              `${card.roleLabel || "参与方"}${card.channelCode ? ` · ${card.channelCode}` : ""}`,
              14.5,
            )}
          </text>
        )}

        {/* 仅单子票卡片底部展示区间与票面金额 */}
        {!isCompact && (
          <>
            <line
              x1="12"
              y1="82"
              x2={card.w - 10}
              y2="82"
              stroke="#e5edf6"
              strokeWidth="1"
            />
            <text
              x="12"
              y="102"
              fontFamily={FONT_MONO}
              fontSize="11"
              fontWeight="600"
              fill="#334a60"
            >
              {ellipsizeByUnits(card.rangeShort || "整包", 12)}
            </text>
            <text
              x={card.w - 10}
              y="102"
              textAnchor="end"
              fontFamily={FONT_MONO}
              fontSize="11.5"
              fontWeight="700"
              fill={card.accent}
            >
              {shortWan(card.faceAmount)}
            </text>
          </>
        )}

        {/* 同渠道直连行入市过渡提示（消除孤岛断链） */}
        {card.bridgeNote && (
          <g transform={`translate(0, ${card.h + 6})`}>
            <rect
              x="0"
              y="0"
              width={card.w}
              height="21"
              rx="5"
              fill="#eef5ff"
              stroke="#bfdbfe"
              strokeWidth="0.9"
            />
            <text
              x="8"
              y="14"
              fontFamily={FONT_SANS}
              fontSize="10.3"
              fontWeight="600"
              fill="#1d4ed8"
            >
              {ellipsizeByUnits(`↳ ${card.bridgeNote}`, 16.5)}
            </text>
          </g>
        )}

        {/* 附属保证增信徽标（就地挂载，不拉跨屏飞线） */}
        {atts.map((att, aIdx) => {
          const attY = card.h + 8 + (card.bridgeNote ? 26 : 0) + aIdx * 28;
          const attSel = selectedItem?.id === att.id;
          const attLabel = ellipsizeByUnits(`🛡 ${att.label}`, 18.5);
          const attW = Math.max(card.w, Math.min(256, Math.ceil(measureVisualUnits(attLabel) * 10.2 + 20)));
          return (
            <g
              key={att.id}
              transform={`translate(0, ${attY})`}
              data-graph-interactive="true"
              style={{ cursor: "pointer" }}
              onClick={(e) => {
                e.stopPropagation();
                setSelectedItemId(att.id);
              }}
            >
              <rect
                x="0"
                y="0"
                width={attW}
                height="24"
                rx="6"
                fill={attSel ? "#0284c7" : "#e0f2fe"}
                stroke={attSel ? "#0369a1" : "#38bdf8"}
                strokeWidth={attSel ? 1.4 : 1}
              />
              <text
                x="9"
                y="15.5"
                fontFamily={FONT_SANS}
                fontSize="10.8"
                fontWeight="700"
                fill={attSel ? "#ffffff" : "#0369a1"}
              >
                {attLabel}
              </text>
            </g>
          );
        })}
      </g>
    );
  };

  const content = (
    <div className="gt-graph-wrap" style={isFullscreen ? { flex: 1, minHeight: 0 } : undefined}>
      {/* 控制条与风险徽标 */}
      <div className="gt-toolbar-strip">
        <div className="gt-toolbar-group">
          <button
            type="button"
            className={`gt-btn${scope === "SUB_BILL" ? " is-active" : ""}`}
            onClick={() => setScope("SUB_BILL")}
          >
            仅当前子票（含父代来历）
          </button>
          <button
            type="button"
            className={`gt-btn${scope === "PACKAGE" ? " is-active" : ""}`}
            onClick={() => setScope("PACKAGE")}
          >
            全包分流全景{summary?.subBillCount > 1 ? `（${summary.subBillCount}段）` : ""}
          </button>

          {voidedCount > 0 && (
            <label className="gt-check-toggle" title="包含已撤回/退回/作废且未引起拆票的尝试记录">
              <input
                type="checkbox"
                checked={showVoided}
                onChange={(e) => setShowVoided(e.target.checked)}
              />
              <span>显示撤回/退回尝试（{voidedCount}）</span>
            </label>
          )}

          {scope === "PACKAGE" && summary?.hasSplits && focusedBillId != null && (
            <button
              type="button"
              className="gt-btn"
              onClick={() => setFocusedBillId(null)}
            >
              全部高亮
            </button>
          )}
        </div>

        <div className="gt-toolbar-group">
          {riskBadges.map((badge) => (
            <span
              key={badge}
              className={`gt-tag ${
                badge.includes("回头") || badge.includes("追索") || badge.includes("拒付") || badge.includes("风险")
                  ? "is-red"
                  : badge.includes("质押")
                    ? "is-indigo"
                    : badge.includes("回购")
                      ? "is-amber"
                      : badge.includes("结清")
                        ? "is-green"
                        : "is-blue"
              }`}
            >
              {badge}
            </span>
          ))}
        </div>
      </div>

      {/* 全包视角下的区间联动 DNA 条 */}
      {scope === "PACKAGE" && segments.length > 1 && (
        <div className="gt-dna-strip">
          <div className="gt-dna-head">
            <span>
              <strong>全包区间联动条</strong>（点击色块高亮对应子票泳道，再次点击恢复全部高亮）
            </span>
            <span className="mono">
              {focusedSegment
                ? `聚焦 #${focusedSegment.billId} [${focusedSegment.rangeShort}] · ${shortWan(focusedSegment.faceAmount)} · ${focusedSegment.billStatus}/${focusedSegment.circulationFlag}`
                : `共 ${segments.length} 段子票 · 整包 CNY ${formatAmount(summary?.totalAmount)}`}
            </span>
          </div>
          <div className="gt-dna-bar" role="list">
            {segments.map((seg) => {
              const isAct = focusedBillId === seg.billId;
              const isSelectedAnchor = seg.billId === summary?.selectedBillId;
              const bg = isSelectedAnchor
                ? "#1e5aa8"
                : VISUAL_CAT_COLORS[seg.visualCategory] || "#0f766e";
              return (
                <button
                  key={seg.billId}
                  type="button"
                  role="listitem"
                  className={`gt-dna-seg${isAct ? " is-active" : ""}`}
                  style={{
                    flex: `${Math.max(Number(seg.ratioPercent ?? 1), 2)} 1 0%`,
                    background: bg,
                  }}
                  title={`#${seg.billId} [${seg.rangeShort}] CNY ${formatAmount(seg.faceAmount)} · ${seg.billStatus}/${seg.circulationFlag} · ${seg.currentHolderName}`}
                  onClick={() =>
                    setFocusedBillId((prev) => (prev === seg.billId ? null : seg.billId))
                  }
                >
                  {isSelectedAnchor ? "★" : ""}#{seg.billId}
                </button>
              );
            })}
          </div>
        </div>
      )}

      {loading && <p className="empty">正在构建票据单向线性流转图…</p>}
      {error && <p className="public-control-error">{error}</p>}

      {!loading && !error && data && (
        <>
          <div
            ref={stageRef}
            className={`gt-vector-stage${!isFullscreen ? " is-embedded-graph" : ""}`}
            style={isFullscreen ? { flex: 1, minHeight: 300 } : undefined}
            onPointerDown={(e) => {
              if (
                e.target.closest("[data-graph-interactive='true']") ||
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
                  setZoom((z) => Number(Math.max(0.25, z - 0.14).toFixed(3)))
                }
              >
                －
              </button>
              <span className="gt-zoom-badge">{Math.round(zoom * 100)}%</span>
              <button
                type="button"
                className="gt-float-icon-btn"
                onClick={() =>
                  setZoom((z) => Number(Math.min(3.0, z + 0.14).toFixed(3)))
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
              {!standaloneFullscreen && (
                <>
                  <span className="gt-float-divider" />
                  <button
                    type="button"
                    className="gt-float-fs-btn"
                    onClick={() => setIsFullscreen((v) => !v)}
                  >
                    {isFullscreen ? "✕ 退出全屏" : "⛶ 全屏大屏"}
                  </button>
                </>
              )}
            </div>

            <svg
              className="gt-vector-svg"
              width={stageSize.width}
              height={stageSize.height}
              viewBox={`${vbX} ${vbY} ${vbW} ${vbH}`}
              role="img"
              aria-label="票据单向线性流转图谱"
            >
              <defs>
                <filter
                  id={`graphShadow-${uid}`}
                  x="-8%"
                  y="-10%"
                  width="116%"
                  height="128%"
                >
                  <feDropShadow
                    dx="0"
                    dy="2"
                    stdDeviation="2.1"
                    floodColor="#172033"
                    floodOpacity="0.065"
                  />
                </filter>
              </defs>

              {/* 视角 A：父代共享血缘 / 本子票专属轨迹分区框 */}
              {(layout.zones || []).map((z) => (
                <g key={z.id}>
                  <rect
                    x={z.x}
                    y={z.y}
                    width={z.w}
                    height={z.h}
                    rx="12"
                    fill={
                      z.tone === "current"
                        ? "rgba(30, 90, 168, 0.055)"
                        : "rgba(255, 255, 255, 0.56)"
                    }
                    stroke={z.tone === "current" ? "rgba(30, 90, 168, 0.42)" : "#cbd8e6"}
                    strokeWidth={z.tone === "current" ? 1.4 : 1.1}
                    strokeDasharray={z.tone === "ancestor" ? "5 4" : undefined}
                  />
                  <text
                    x={z.x + 14}
                    y={z.y + 22}
                    fontFamily={FONT_SANS}
                    fontSize="12"
                    fontWeight="700"
                    fill={z.tone === "current" ? "#184b8c" : "#465a6e"}
                  >
                    {z.title}
                  </text>
                </g>
              ))}

              {/* 视角 B：顶部标题与嵌套拆包分组底框 */}
              {(layout.headers || []).map((h) => (
                <text
                  key={h.id}
                  x={h.x}
                  y={h.y}
                  fontFamily={FONT_SANS}
                  fontSize="12"
                  fontWeight="700"
                  fill="#465a6e"
                >
                  {h.text}
                </text>
              ))}

              {(layout.groups || []).map((g) => (
                <g key={g.id} opacity={g.highlighted ? 1 : 0.48}>
                  <rect
                    x={g.x}
                    y={g.y}
                    width={g.w}
                    height={g.h}
                    rx="10"
                    fill={
                      g.highlighted
                        ? "rgba(67, 56, 202, 0.045)"
                        : "rgba(100, 116, 139, 0.03)"
                    }
                    stroke={g.highlighted ? "rgba(67, 56, 202, 0.36)" : "#cbd8e6"}
                    strokeWidth="1.1"
                    strokeDasharray="4 3"
                  />
                </g>
              ))}

              {/* 视角 B：等分化拆包竖直母线 */}
              {(layout.buses || []).map((bus) => (
                <g key={bus.id} opacity={bus.dimmed ? 0.3 : 1}>
                  <line
                    x1={bus.xFrom}
                    y1={bus.entryCy}
                    x2={bus.busX}
                    y2={bus.entryCy}
                    stroke={bus.color}
                    strokeWidth="2.1"
                  />
                  <line
                    x1={bus.busX}
                    y1={bus.topCy}
                    x2={bus.busX}
                    y2={bus.bottomCy}
                    stroke={bus.color}
                    strokeWidth="2"
                  />
                  <circle cx={bus.busX} cy={bus.entryCy} r="4" fill={bus.color} />
                </g>
              ))}

              {/* 视角 B：每条子票泳道的区间角标 */}
              {(layout.laneTags || []).map((tag) => (
                <text
                  key={tag.id}
                  x={tag.x}
                  y={tag.y}
                  fontFamily={FONT_MONO}
                  fontSize="11.2"
                  fontWeight="700"
                  fill={tag.color}
                  opacity={tag.dimmed ? 0.45 : 1}
                  data-graph-interactive="true"
                  style={{ cursor: "pointer" }}
                  onClick={(e) => {
                    e.stopPropagation();
                    setFocusedBillId((prev) => (prev === tag.billId ? null : tag.billId));
                  }}
                >
                  {tag.text}
                </text>
              ))}

              {/* 严格从左向右连线与 DVP 资金标注 */}
              {(layout.edges || []).map((e) => {
                const mx = (e.x1 + e.x2) / 2;
                const my = (e.y1 + e.y2) / 2;
                const lbl = e.label ? ellipsizeByUnits(e.label, 9.5) : null;
                return (
                  <g key={e.id} opacity={e.dimmed ? 0.25 : 1}>
                    <line
                      x1={e.x1}
                      y1={e.y1}
                      x2={e.x2 - 2}
                      y2={e.y2}
                      stroke={e.color}
                      strokeWidth={e.dimmed ? 1.5 : 2.1}
                      strokeDasharray={e.dashed ? "5 3.5" : undefined}
                    />
                    <polygon points={arrowPolygon(e.x2, e.y2, 0)} fill={e.color} />
                    {lbl && (
                      <text
                        x={mx}
                        y={my - 8}
                        textAnchor="middle"
                        fontFamily={FONT_SANS}
                        fontSize="10.8"
                        fontWeight="700"
                        fill={e.color}
                      >
                        {lbl}
                      </text>
                    )}
                    {e.dvpText && (
                      <text
                        x={mx}
                        y={my + 16}
                        textAnchor="middle"
                        fontFamily={FONT_MONO}
                        fontSize="10.2"
                        fontWeight="700"
                        fill="#15803d"
                      >
                        {ellipsizeByUnits(e.dvpText, 11.5)}
                      </text>
                    )}
                  </g>
                );
              })}

              {/* 业务阶段节点卡片 */}
              {(layout.cards || []).map(renderCard)}
            </svg>

            <div className="gt-corner-bar">
              <span className="gt-corner-badge">
                {scope === "SUB_BILL"
                  ? `子票 #${summary?.selectedBillId ?? "-"} · ${layout.cards.length} 个线性阶段（时间严格从左向右，零回头飞线）`
                  : `全包 ${summary?.subBillCount ?? 1} 段子票 · 共享签发主干 + 等分化水平分轨`}
              </span>
              <span className="gt-corner-badge">
                点击任意卡片或保证徽标查看明细 · 虚线卡片 = 撤回/拒签保留或未成交尝试 ·{" "}
                {isFullscreen ? "滚轮直接缩放" : "Ctrl + 滚轮缩放"}
              </span>
            </div>
          </div>

          {/* 底部选中节点业务明细栏 */}
          {selectedItem && (
            <div
              className="gt-edge-detail-bar"
              style={{ borderLeftColor: stepAccent(selectedItem) }}
            >
              <div className="gt-edge-detail-main">
                <div className="gt-edge-detail-top">
                  <span className="gt-tag is-blue">
                    {selectedItem.title || selectedItem.label}
                  </span>
                  {selectedItem.messageCode && (
                    <span className="mono" style={{ color: "#465a6e", fontSize: 11.5 }}>
                      {selectedItem.messageCode}
                    </span>
                  )}
                  {selectedItem.faceAmount != null && (
                    <strong className="mono">
                      票面 CNY {formatAmount(selectedItem.faceAmount)}
                    </strong>
                  )}
                  {selectedItem.settlementAmount != null && (
                    <span className="mono" style={{ color: "#15803d", fontWeight: 700 }}>
                      {selectedItem.dvp ? "DVP 实付" : "FOP 实付"} CNY{" "}
                      {formatAmount(selectedItem.settlementAmount)}
                    </span>
                  )}
                  {selectedItem.secondSettlementAmount != null && (
                    <span className="mono" style={{ color: "#4338ca", fontWeight: 600 }}>
                      到期结算 CNY {formatAmount(selectedItem.secondSettlementAmount)}
                    </span>
                  )}
                  {selectedItem.dealId && (
                    <span className="mono" style={{ color: "#5f7285", fontSize: 11.5 }}>
                      成交单 {selectedItem.dealId}
                    </span>
                  )}
                  {selectedItem.businessCaseId && (
                    <span className="mono" style={{ color: "#5f7285", fontSize: 11.5 }}>
                      CASE #{selectedItem.businessCaseId}
                    </span>
                  )}
                  {selectedItem.occurredAt && (
                    <span className="mono" style={{ color: "#5f7285", fontSize: 11.5 }}>
                      {selectedItem.occurredAt}
                    </span>
                  )}
                </div>
                <div className="gt-edge-detail-desc">{selectedItem.detail}</div>
              </div>

              <div className="gt-edge-detail-ops">
                {(selectedItem.businessCaseId || selectedItem.messageInstanceId) && (
                  <button
                    type="button"
                    className="gt-btn-primary"
                    onClick={() =>
                      setTraceTarget({
                        businessCaseId: selectedItem.businessCaseId,
                        messageInstanceId: selectedItem.businessCaseId
                          ? null
                          : selectedItem.messageInstanceId,
                      })
                    }
                  >
                    ⚡ 查看报文泳道链路 →
                  </button>
                )}
                {scope === "PACKAGE" &&
                  selectedItem.billId &&
                  !selectedItem.isTrunk && (
                    <button
                      type="button"
                      className="gt-btn"
                      onClick={() => {
                        setActiveBillId(selectedItem.billId);
                        setScope("SUB_BILL");
                        onSelectBill?.(selectedItem.billId);
                      }}
                    >
                      单票线性链 #{selectedItem.billId} →
                    </button>
                  )}
                {scope === "SUB_BILL" &&
                  selectedItem.billId &&
                  selectedItem.billId !== summary?.selectedBillId &&
                  onSelectBill && (
                    <button
                      type="button"
                      className="gt-btn"
                      onClick={() => {
                        setIsFullscreen(false);
                        onSelectBill(selectedItem.billId);
                      }}
                    >
                      定位父子票 #{selectedItem.billId}
                    </button>
                  )}
              </div>
            </div>
          )}
        </>
      )}

      <MessageTraceSwimlaneModal
        open={Boolean(traceTarget)}
        businessCaseId={traceTarget?.businessCaseId ?? null}
        messageInstanceId={traceTarget?.messageInstanceId ?? null}
        onClose={() => setTraceTarget(null)}
        onOpenMessage={onOpenMessage}
        copyText={copyText}
      />
    </div>
  );

  if (isFullscreen && !standaloneFullscreen) {
    return (
      <>
        <div
          className="gene-playback-card"
          style={{ alignItems: "center", padding: "24px 16px" }}
        >
          <span className="gene-starmap-hint">
            正在沉浸大屏中浏览「票据单向线性流转图」…
          </span>
          <button
            type="button"
            className="gt-btn-primary"
            onClick={() => setIsFullscreen(false)}
          >
            返回弹窗视图
          </button>
        </div>
        {createPortal(
          <div
            className="gt-modal-layer is-fullscreen"
            role="dialog"
            aria-modal="true"
            aria-label="票据单向线性流转图沉浸大屏"
          >
            <div className="gt-modal-card">
              <div className="gt-modal-header">
                <div className="gt-modal-title-group">
                  <h2>票据交易流转图</h2>
                  <span className="gt-tag is-blue">单向线性 · 零回头飞线</span>
                  {summary?.packageNo && (
                    <span className="mono" style={{ fontSize: 12, color: "#5f7285" }}>
                      票包 {summary.packageNo} · CNY {formatAmount(summary.totalAmount)}
                    </span>
                  )}
                </div>
                <div className="gt-modal-header-actions">
                  <button
                    type="button"
                    className="gt-btn-ghost"
                    onClick={() => setIsFullscreen(false)}
                  >
                    ✕ 退出全屏（Esc）
                  </button>
                </div>
              </div>
              <div className="gt-modal-body">{content}</div>
            </div>
          </div>,
          document.body,
        )}
      </>
    );
  }

  return content;
}

/**
 * 独立弹窗包装：供「转贴现」「再贴现」页面一键打开某笔成交单的票据线性流转图。
 */
export function BillCirculationGraphModal({
  open,
  billId = null,
  dealId = null,
  onClose,
  onSelectBill,
  onOpenMessage,
  copyText,
}) {
  useEffect(() => {
    if (!open) return undefined;
    const onEsc = (e) => {
      if (e.key === "Escape") onClose?.();
    };
    window.addEventListener("keydown", onEsc);
    return () => window.removeEventListener("keydown", onEsc);
  }, [open, onClose]);

  if (!open) return null;

  return createPortal(
    <div
      className="gt-modal-layer is-fullscreen"
      role="presentation"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose?.();
      }}
    >
      <div
        className="gt-modal-card"
        role="dialog"
        aria-modal="true"
        aria-label="票据交易流转图"
      >
        <div className="gt-modal-header">
          <div className="gt-modal-title-group">
            <h2>票据交易流转图</h2>
            <span className="gt-tag is-blue">单向线性 · 含父代血缘</span>
            {dealId && <span className="gt-tag is-indigo mono">成交单 {dealId}</span>}
          </div>
          <div className="gt-modal-header-actions">
            <button type="button" className="gt-btn-ghost" onClick={onClose}>
              关闭（Esc）
            </button>
          </div>
        </div>
        <div className="gt-modal-body">
          <BillCirculationGraph
            billId={billId}
            dealId={dealId}
            standaloneFullscreen
            onSelectBill={onSelectBill}
            onOpenMessage={onOpenMessage}
            copyText={copyText}
          />
        </div>
      </div>
    </div>,
    document.body,
  );
}
