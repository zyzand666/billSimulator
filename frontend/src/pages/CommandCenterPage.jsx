import {
  forwardRef,
  memo,
  useCallback,
  useEffect,
  useImperativeHandle,
  useMemo,
  useRef,
  useState,
} from "react";
import { LiveClock } from "../components/LiveTimers";
import {
  MESSAGE_LABELS,
  PROTOCOL_FAILURE_ERROR_LABELS,
  SYSTEM_STATUS_LABELS,
} from "../constants/labels";
import "../styles/commandCenter.css";

const TOPO_CX = 360;
const TOPO_CY = 170;
const TOPO_RX = 258;
const TOPO_RY = 118;
const MAX_ACTIVE_PARTICLES = 24;
const PARTICLE_DURATION_MS = 1050;

const FAMILY_BAR_TONES = {
  NES: "",
  CIM: "emerald",
  CES: "indigo",
  CAS: "amber",
  MEM: "",
  PAM: "emerald",
  CCM: "amber",
  PKM: "rose",
};

function outcomeColor(outcome) {
  switch (outcome) {
    case "SETTLED":
      return "#38bdf8";
    case "PENDING":
      return "#f59e0b";
    case "REJECTED":
    case "PROTOCOL_FAILURE":
      return "#f43f5e";
    default:
      return "#10b981";
  }
}

function formatAmountYuan(raw) {
  const num = Number(raw || 0);
  if (!Number.isFinite(num)) return "0.00 元";
  if (Math.abs(num) >= 1e8) {
    return `${(num / 1e8).toFixed(2)} 亿元`;
  }
  if (Math.abs(num) >= 1e4) {
    return `${(num / 1e4).toFixed(2)} 万元`;
  }
  return `${num.toLocaleString("zh-CN", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })} 元`;
}

function formatShortTime(ts) {
  if (!ts) return "--:--:--";
  const str = String(ts);
  const idx = str.indexOf("T");
  if (idx > 0 && str.length >= idx + 9) {
    return str.slice(idx + 1, idx + 9);
  }
  return str.slice(-8);
}

function shortMessageTag(code) {
  if (!code) return "MSG";
  const parts = String(code).split(".");
  return parts.length >= 2 ? `${parts[0]}.${parts[1]}` : String(code);
}

function quadraticPoint(x0, y0, cx, cy, x1, y1, t) {
  const mt = 1 - t;
  return {
    x: mt * mt * x0 + 2 * mt * t * cx + t * t * x1,
    y: mt * mt * y0 + 2 * mt * t * cy + t * t * y1,
  };
}

function channelStatusTone(node) {
  if (!node) return { color: "#64748b", label: "未知" };
  if (node.operatingFault) return { color: "#f43f5e", label: "FA00 故障" };
  if (node.sessionStatus === "LOGGED_IN") return { color: "#10b981", label: "已登录" };
  if (node.sessionStatus === "FORCED_OUT") return { color: "#f59e0b", label: "强制退出" };
  return { color: "#64748b", label: "未登录" };
}

function formatSubrangeCompact(start, end) {
  if (!start || !end) return "整包";
  const s = String(start).replace(/^0+/, "") || "0";
  const e = String(end).replace(/^0+/, "") || "0";
  return `${s}..${e}`;
}

/**
 * CPES 仿真票交所全景指挥大屏（联调监控分组）。
 *
 * 支持嵌入态与 F11 沉浸全屏态，零外网依赖，集成实时 SSE 拓扑粒子流、
 * 一键自动驾驶演示、CPES V1.4 协议全景周期表、单票血缘拆分星图与引擎健康监控。
 */
/**
 * 独立粒子飞行图层：将 60Hz requestAnimationFrame 动画完全隔离在 SVG 子图层内部，
 * 避免每秒 60 次重绘整张 1800+ 行大屏；且当粒子队列为空时自动停止 rAF 彻底休眠。
 */
const TopologyParticleLayer = memo(
  forwardRef(function TopologyParticleLayer({ enabled }, ref) {
    const [particles, setParticles] = useState([]);
    const particlesRef = useRef([]);
    const rafRef = useRef(null);
    const enabledRef = useRef(enabled);

    useEffect(() => {
      enabledRef.current = enabled;
      if (!enabled) {
        if (rafRef.current) {
          window.cancelAnimationFrame(rafRef.current);
          rafRef.current = null;
        }
        if (particlesRef.current.length > 0) {
          particlesRef.current = [];
          setParticles([]);
        }
      }
    }, [enabled]);

    const startLoop = useCallback(() => {
      if (rafRef.current || !enabledRef.current) return;
      const tick = (now) => {
        if (!enabledRef.current || particlesRef.current.length === 0) {
          rafRef.current = null;
          return;
        }
        const alive = [];
        for (const p of particlesRef.current) {
          const progress = (now - p.createdAt) / PARTICLE_DURATION_MS;
          if (progress < 1) {
            alive.push({ ...p, progress });
          }
        }
        particlesRef.current = alive;
        setParticles(alive);
        if (alive.length > 0) {
          rafRef.current = window.requestAnimationFrame(tick);
        } else {
          rafRef.current = null;
        }
      };
      rafRef.current = window.requestAnimationFrame(tick);
    }, []);

    useImperativeHandle(
      ref,
      () => ({
        spawn(particle) {
          if (!enabledRef.current) return;
          const next = [...particlesRef.current, particle].slice(
            -MAX_ACTIVE_PARTICLES,
          );
          particlesRef.current = next;
          setParticles(next);
          startLoop();
        },
      }),
      [startLoop],
    );

    useEffect(() => {
      return () => {
        if (rafRef.current) {
          window.cancelAnimationFrame(rafRef.current);
          rafRef.current = null;
        }
      };
    }, []);

    return (
      <>
        {particles.map((p) => {
          const pt = quadraticPoint(
            p.fromX,
            p.fromY,
            p.ctrlX,
            p.ctrlY,
            p.toX,
            p.toY,
            p.progress,
          );
          return (
            <g key={p.id} transform={`translate(${pt.x}, ${pt.y})`}>
              <circle
                r="8"
                fill={p.color}
                opacity={0.28 * (1 - p.progress * 0.4)}
              />
              <circle
                r="4.2"
                fill={p.color}
                stroke="#ffffff"
                strokeWidth="1"
                filter="url(#ccGlow)"
              />
              <rect
                x="7"
                y="-9"
                width="48"
                height="15"
                rx="4"
                fill="rgba(6,13,26,0.9)"
                stroke={p.color}
                strokeWidth="0.9"
              />
              <text
                x="31"
                y="1.5"
                textAnchor="middle"
                fontSize="8.5"
                fontWeight="700"
                fill="#f8fafc"
              >
                {p.label}
              </text>
            </g>
          );
        })}
      </>
    );
  }),
);

export function CommandCenterPage({
  onOpenBill,
  onOpenMessage,
  onNavigatePage,
}) {
  const rootRef = useRef(null);
  const [snapshot, setSnapshot] = useState(null);
  const [loading, setLoading] = useState(true);
  const [errorBanner, setErrorBanner] = useState("");
  const [sseConnected, setSseConnected] = useState(false);
  const [activeViewers, setActiveViewers] = useState(1);
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [animationsEnabled, setAnimationsEnabled] = useState(true);
  const [tabVisible, setTabVisible] = useState(() =>
    typeof document === "undefined" ? true : document.visibilityState === "visible",
  );

  // 实时雷达流与筛选
  const [radarFeed, setRadarFeed] = useState([]);
  const [radarFilter, setRadarFilter] = useState("ALL");

  // 拓扑交互 & 动画粒子（粒子帧循环隔离至 TopologyParticleLayer，避免 60Hz 整页重绘）
  const [hoveredChannel, setHoveredChannel] = useState(null);
  const [shieldFlashKey, setShieldFlashKey] = useState(0);
  const [flashingCodes, setFlashingCodes] = useState({});
  const particleLayerRef = useRef(null);
  const particleIdRef = useRef(0);

  // 中下双视图：协议周期表 vs 单票血缘拆分星图
  const [centerTab, setCenterTab] = useState("matrix");
  const [genealogy, setGenealogy] = useState(null);
  const [genealogyInput, setGenealogyInput] = useState("");
  const [genealogyLoading, setGenealogyLoading] = useState(false);
  const [timelineStep, setTimelineStep] = useState(0);
  const [timelinePlaying, setTimelinePlaying] = useState(false);

  // 自动驾驶演练控制
  const [scenarioCode, setScenarioCode] = useState("FULL_LIFECYCLE");
  const [intervalMs, setIntervalMs] = useState(2000);
  const [loopMode, setLoopMode] = useState(false);
  const [autopilotBusy, setAutopilotBusy] = useState(false);
  const [autopilotState, setAutopilotState] = useState(null);
  const lastAutopilotPkgRef = useRef(null);

  // 页面可见性监听（后台休眠暂停粒子动画）
  useEffect(() => {
    const handleVisibility = () => {
      setTabVisible(document.visibilityState === "visible");
    };
    document.addEventListener("visibilitychange", handleVisibility);
    return () => document.removeEventListener("visibilitychange", handleVisibility);
  }, []);

  // 全屏状态同步
  useEffect(() => {
    const handleFullscreenChange = () => {
      setIsFullscreen(Boolean(document.fullscreenElement));
    };
    document.addEventListener("fullscreenchange", handleFullscreenChange);
    return () =>
      document.removeEventListener("fullscreenchange", handleFullscreenChange);
  }, []);

  const toggleFullscreen = useCallback(async () => {
    try {
      if (!document.fullscreenElement) {
        if (rootRef.current?.requestFullscreen) {
          await rootRef.current.requestFullscreen();
        } else {
          setIsFullscreen((prev) => !prev);
        }
      } else if (document.exitFullscreen) {
        await document.exitFullscreen();
      }
    } catch {
      setIsFullscreen((prev) => !prev);
    }
  }, []);

  const loadSnapshot = useCallback(async (force = false) => {
    try {
      const response = await fetch(
        `/api/command-center/snapshot${force ? "?force=true" : ""}`,
      );
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const data = await response.json();
      setSnapshot(data);
      setActiveViewers(Number(data.activeViewers || 1));
      if (data.autopilot) {
        setAutopilotState(data.autopilot);
      }
      setRadarFeed((prev) => {
        if (prev.length > 0) return prev;
        return Array.isArray(data.recentFeed) ? data.recentFeed : [];
      });
      setErrorBanner("");
    } catch (error) {
      setErrorBanner(`加载大屏态势快照失败：${error.message}`);
    } finally {
      setLoading(false);
    }
  }, []);

  const loadGenealogy = useCallback(async (packageNo) => {
    setGenealogyLoading(true);
    setTimelinePlaying(false);
    try {
      const url = packageNo
        ? `/api/command-center/genealogy/${encodeURIComponent(packageNo.trim())}`
        : "/api/command-center/genealogy/featured";
      const response = await fetch(url);
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const data = await response.json();
      setGenealogy(data);
      if (data.packageNo) {
        setGenealogyInput(data.packageNo);
      }
      const maxSteps = Array.isArray(data.timeline) ? data.timeline.length : 0;
      setTimelineStep(maxSteps);
    } catch (error) {
      setErrorBanner(`加载票据血缘星图失败：${error.message}`);
    } finally {
      setGenealogyLoading(false);
    }
  }, []);

  // 首屏加载 + 5 秒温和校准快照（与 SSE 实时脉冲互补）
  useEffect(() => {
    loadSnapshot(true);
    loadGenealogy("");
    const timer = window.setInterval(() => {
      if (document.visibilityState === "visible") {
        loadSnapshot(false);
      }
    }, 5000);
    return () => window.clearInterval(timer);
  }, [loadSnapshot, loadGenealogy]);

  // 拓扑节点坐标计算
  const topologyNodes = useMemo(() => {
    const raw = snapshot?.topology?.nodes ?? [];
    const total = raw.length || 1;
    return raw.map((node, index) => {
      const angle = (Math.PI * 2 * index) / total - Math.PI / 2;
      const x = TOPO_CX + TOPO_RX * Math.cos(angle);
      const y = TOPO_CY + TOPO_RY * Math.sin(angle);
      // 贝塞尔控制点微偏，形成优雅弧线
      const midX = (TOPO_CX + x) / 2;
      const midY = (TOPO_CY + y) / 2;
      const perpX = -(y - TOPO_CY) * 0.14;
      const perpY = (x - TOPO_CX) * 0.14;
      return {
        ...node,
        x,
        y,
        ctrlX: midX + perpX,
        ctrlY: midY + perpY,
      };
    });
  }, [snapshot]);

  const topologyNodesRef = useRef([]);
  useEffect(() => {
    topologyNodesRef.current = topologyNodes;
  }, [topologyNodes]);

  // 发射粒子与周期表闪烁
  const spawnPulseVisual = useCallback(
    (pulse) => {
      if (!pulse) return;
      const code = pulse.messageCode;
      if (code) {
        setFlashingCodes((prev) => ({ ...prev, [code]: Date.now() }));
        window.setTimeout(() => {
          setFlashingCodes((prev) => {
            if (!prev[code] || Date.now() - prev[code] < 1400) return prev;
            const next = { ...prev };
            delete next[code];
            return next;
          });
        }, 1550);
      }

      if (
        pulse.outcome === "PROTOCOL_FAILURE" ||
        pulse.outcome === "REJECTED"
      ) {
        setShieldFlashKey((k) => k + 1);
      }

      if (!animationsEnabled || document.visibilityState !== "visible") {
        return;
      }
      const nodes = topologyNodesRef.current;
      if (!nodes.length) return;

      const isUp = pulse.direction === "U";
      const channelToMatch = isUp ? pulse.sourceChannel : pulse.targetChannel;
      let matched = nodes.find((n) => n.channelCode === channelToMatch);
      if (!matched) {
        const fallbackCode = isUp ? pulse.targetChannel : pulse.sourceChannel;
        matched =
          nodes.find((n) => n.channelCode === fallbackCode) ||
          nodes[Math.abs(Number(pulse.sequence || 0)) % nodes.length];
      }
      if (!matched) return;

      const particle = {
        id: ++particleIdRef.current,
        createdAt: performance.now(),
        fromX: isUp ? matched.x : TOPO_CX,
        fromY: isUp ? matched.y : TOPO_CY,
        ctrlX: matched.ctrlX,
        ctrlY: matched.ctrlY,
        toX: isUp ? TOPO_CX : matched.x,
        toY: isUp ? TOPO_CY : matched.y,
        color: outcomeColor(pulse.outcome),
        label: shortMessageTag(pulse.messageCode),
        progress: 0,
      };
      particleLayerRef.current?.spawn(particle);
    },
    [animationsEnabled],
  );

  // SSE 实时脉冲流订阅
  useEffect(() => {
    let source = null;
    let reconnectTimer = null;
    let closed = false;

    const connect = () => {
      if (closed) return;
      source = new EventSource("/api/command-center/stream");
      source.addEventListener("connected", (evt) => {
        setSseConnected(true);
        try {
          const info = JSON.parse(evt.data);
          if (info.activeViewers) setActiveViewers(Number(info.activeViewers));
        } catch {
          // 忽略解析异常
        }
      });
      source.addEventListener("heartbeat", (evt) => {
        setSseConnected(true);
        try {
          const beat = JSON.parse(evt.data);
          if (beat.activeViewers) setActiveViewers(Number(beat.activeViewers));
        } catch {
          // 忽略
        }
      });
      source.addEventListener("pulse", (evt) => {
        try {
          const pulse = JSON.parse(evt.data);
          setRadarFeed((prev) => [pulse, ...prev].slice(0, 60));
          spawnPulseVisual(pulse);
        } catch {
          // 忽略坏帧
        }
      });
      source.addEventListener("autopilot", (evt) => {
        try {
          const nextState = JSON.parse(evt.data);
          setAutopilotState(nextState);
          if (
            nextState.latestPackageNo &&
            nextState.latestPackageNo !== lastAutopilotPkgRef.current
          ) {
            lastAutopilotPkgRef.current = nextState.latestPackageNo;
            loadGenealogy(nextState.latestPackageNo);
          }
        } catch {
          // 忽略
        }
      });
      source.onerror = () => {
        setSseConnected(false);
        if (source) {
          source.close();
          source = null;
        }
        if (!closed) {
          reconnectTimer = window.setTimeout(connect, 3000);
        }
      };
    };

    connect();
    return () => {
      closed = true;
      if (reconnectTimer) window.clearTimeout(reconnectTimer);
      if (source) source.close();
    };
  }, [spawnPulseVisual, loadGenealogy]);

  // 血缘星图时间轴自动播放
  useEffect(() => {
    if (!timelinePlaying || !genealogy?.timeline?.length) return;
    const total = genealogy.timeline.length;
    const timer = window.setInterval(() => {
      setTimelineStep((prev) => {
        if (prev >= total) {
          setTimelinePlaying(false);
          return total;
        }
        return prev + 1;
      });
    }, 950);
    return () => window.clearInterval(timer);
  }, [timelinePlaying, genealogy]);

  const handleStartAutopilot = async () => {
    setAutopilotBusy(true);
    setErrorBanner("");
    try {
      const response = await fetch("/api/command-center/autopilot/start", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          scenarioCode,
          intervalMs: Number(intervalMs),
          loop: loopMode,
        }),
      });
      const payload = await response.json();
      if (!response.ok) {
        throw new Error(payload.message || payload.error || `HTTP ${response.status}`);
      }
      setAutopilotState(payload);
    } catch (error) {
      setErrorBanner(`启动自动驾驶失败：${error.message}`);
    } finally {
      setAutopilotBusy(false);
    }
  };

  const handleControlAutopilot = async (action) => {
    setAutopilotBusy(true);
    try {
      const response = await fetch("/api/command-center/autopilot/control", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action }),
      });
      const payload = await response.json();
      if (!response.ok) {
        throw new Error(payload.message || `HTTP ${response.status}`);
      }
      setAutopilotState(payload);
      loadSnapshot(true);
    } catch (error) {
      setErrorBanner(`控制演练失败：${error.message}`);
    } finally {
      setAutopilotBusy(false);
    }
  };

  const kpi = snapshot?.kpi ?? {};
  const env = snapshot?.environment ?? {};
  const outbox = snapshot?.outbox ?? {};
  const metrics = snapshot?.systemMetrics ?? {};
  const dbMetrics = metrics?.db ?? {};
  const familyBreakdown = snapshot?.familyBreakdown ?? [];
  const trendPoints = snapshot?.throughputTrend ?? [];
  const protocolMatrix = snapshot?.protocolMatrix ?? {};
  const topErrors = snapshot?.topErrors ?? [];
  const autopilot = autopilotState ?? snapshot?.autopilot ?? {};
  const isAutopilotRunning = Boolean(autopilot.running);
  const isAutopilotPaused = Boolean(autopilot.paused);

  const maxFamilyCount = useMemo(() => {
    let max = 1;
    for (const item of familyBreakdown) {
      const v = Number(item.todayCount || 0) || Number(item.allTimeCount || 0);
      if (v > max) max = v;
    }
    return max;
  }, [familyBreakdown]);

  // 60 分钟趋势图 SVG 路径计算
  const trendChart = useMemo(() => {
    const w = 300;
    const h = 84;
    if (!trendPoints.length) {
      return { areaPath: "", linePath: "", rejectPath: "", peak: 0 };
    }
    let peak = 1;
    for (const pt of trendPoints) {
      if (Number(pt.total || 0) > peak) peak = Number(pt.total || 0);
    }
    const stepX = trendPoints.length > 1 ? w / (trendPoints.length - 1) : w;
    const coords = trendPoints.map((pt, idx) => {
      const x = idx * stepX;
      const y = h - 8 - (Number(pt.total || 0) / peak) * (h - 18);
      const ry = h - 8 - (Number(pt.rejected || 0) / peak) * (h - 18);
      return { x, y, ry };
    });
    const linePath = coords
      .map((c, idx) => `${idx === 0 ? "M" : "L"}${c.x.toFixed(1)},${c.y.toFixed(1)}`)
      .join(" ");
    const areaPath = `${linePath} L${w},${h - 8} L0,${h - 8} Z`;
    const rejectPath = coords
      .map((c, idx) => `${idx === 0 ? "M" : "L"}${c.x.toFixed(1)},${c.ry.toFixed(1)}`)
      .join(" ");
    return { areaPath, linePath, rejectPath, peak };
  }, [trendPoints]);

  // 实时雷达流过滤
  const filteredRadar = useMemo(() => {
    if (radarFilter === "REJECTED") {
      return radarFeed.filter(
        (item) =>
          item.outcome === "REJECTED" || item.outcome === "PROTOCOL_FAILURE",
      );
    }
    if (radarFilter === "SETTLED") {
      return radarFeed.filter((item) => item.outcome === "SETTLED");
    }
    return radarFeed;
  }, [radarFeed, radarFilter]);

  // 单票血缘树坐标布局 + 时间轴可见节点
  const genealogyLayout = useMemo(() => {
    if (!genealogy?.found || !Array.isArray(genealogy.nodes) || !genealogy.nodes.length) {
      return { positioned: [], edges: [], activeEvent: null };
    }
    const timeline = Array.isArray(genealogy.timeline) ? genealogy.timeline : [];
    const effectiveStep = Math.max(0, Math.min(timelineStep, timeline.length));
    const visibleBillIds = new Set();
    if (effectiveStep === 0 || timeline.length === 0) {
      visibleBillIds.add(genealogy.nodes[0].billId);
    } else {
      for (let i = 0; i < effectiveStep; i++) {
        if (timeline[i].billId != null) {
          visibleBillIds.add(timeline[i].billId);
        }
      }
      visibleBillIds.add(genealogy.nodes[0].billId);
    }
    const activeEvent =
      effectiveStep > 0 && effectiveStep <= timeline.length
        ? timeline[effectiveStep - 1]
        : null;

    const byDepth = new Map();
    for (const node of genealogy.nodes) {
      const d = Number(node.depth || 0);
      if (!byDepth.has(d)) byDepth.set(d, []);
      byDepth.get(d).push(node);
    }
    const maxDepth = Math.max(...Array.from(byDepth.keys()), 0);
    const colWidth = maxDepth > 0 ? Math.min(185, 420 / (maxDepth + 1)) : 200;
    const posMap = new Map();
    const positioned = [];
    for (const [depth, list] of byDepth.entries()) {
      const gapY = 148 / (list.length + 1);
      list.forEach((node, idx) => {
        const x = 18 + depth * colWidth;
        const y = gapY * (idx + 1) - 22;
        const item = {
          ...node,
          x,
          y,
          visible: visibleBillIds.has(node.billId),
          isActive: activeEvent?.billId === node.billId,
        };
        posMap.set(node.billId, item);
        positioned.push(item);
      });
    }
    const edges = (genealogy.edges ?? [])
      .map((edge) => {
        const from = posMap.get(edge.fromBillId);
        const to = posMap.get(edge.toBillId);
        if (!from || !to) return null;
        return {
          ...edge,
          x1: from.x + 148,
          y1: from.y + 22,
          x2: to.x,
          y2: to.y + 22,
          visible: from.visible && to.visible,
        };
      })
      .filter(Boolean);
    return { positioned, edges, activeEvent };
  }, [genealogy, timelineStep]);

  const autopilotPercent =
    autopilot.totalStepsInRound > 0
      ? Math.min(
          100,
          Math.round(
            (Number(autopilot.completedSteps || 0) /
              Number(autopilot.totalStepsInRound)) *
              100,
          ),
        )
      : 0;

  return (
    <section
      ref={rootRef}
      className={`cc-root${isFullscreen ? " cc-fullscreen" : ""}${
        !animationsEnabled || !tabVisible ? " cc-paused-anim" : ""
      }`}
      data-guide="command-center-root"
    >
      {/* 顶部态势控制栏 */}
      <header className="cc-header">
        <div className="cc-brand">
          <span
            className={`cc-pulse-beacon${sseConnected ? "" : " offline"}`}
            title={sseConnected ? "SSE 实时脉冲已连接" : "正在重连 SSE 实时流"}
          />
          <div className="cc-title-wrap">
            <h2>
              CPES 仿真票交所全景指挥中心
              <span className="cc-pill env">
                {env.environmentName || "DEV"}
              </span>
              <span className="cc-pill live">
                {sseConnected ? "LIVE · SSE" : "重连中"} · {activeViewers} 端在线
              </span>
              <span
                className={`cc-pill ${
                  env.systemStatus === "SS00" ? "stage-open" : "stage-closed"
                }`}
              >
                {env.businessDate || "--"} ·{" "}
                {SYSTEM_STATUS_LABELS[env.systemStatus] || env.systemStatus || "营业阶段"}
              </span>
            </h2>
            <div className="cc-title-sub">
              <span>
                <LiveClock prefix="本地时间 " />
              </span>
              <span>
                日间窗口 {env.daytimeStart || "08:00"}–{env.daytimeEnd || "23:00"}
              </span>
              <span>
                已注册处理器 {protocolMatrix.registeredHandlerCount || 59} 项
              </span>
            </div>
          </div>
        </div>

        <div className="cc-header-controls">
          <div
            className={`cc-autopilot-bar${isAutopilotRunning ? " running" : ""}`}
            data-guide="command-center-autopilot"
          >
            <select
              className="cc-select"
              value={scenarioCode}
              disabled={isAutopilotRunning}
              onChange={(e) => setScenarioCode(e.target.value)}
              aria-label="选择自动驾驶演练剧本"
            >
              {(autopilot.scenarios ?? [
                { code: "FULL_LIFECYCLE", name: "新一代票据全生命周期全景" },
                { code: "TRADING_SHOWCASE", name: "票据交易与流转专场" },
                { code: "COMPLIANCE_SHIELD", name: "合规校验与风控拦截演练" },
              ]).map((item) => (
                <option key={item.code} value={item.code}>
                  剧本：{item.name}
                </option>
              ))}
            </select>
            <select
              className="cc-select"
              value={intervalMs}
              disabled={isAutopilotRunning}
              onChange={(e) => setIntervalMs(Number(e.target.value))}
              aria-label="选择演练步进节奏"
            >
              <option value={3500}>慢速 3.5s</option>
              <option value={2000}>标准 2.0s</option>
              <option value={1000}>极速 1.0s</option>
            </select>
            <label className="cc-loop-label">
              <input
                type="checkbox"
                checked={loopMode}
                disabled={isAutopilotRunning}
                onChange={(e) => setLoopMode(e.target.checked)}
              />
              循环
            </label>
            {!isAutopilotRunning ? (
              <button
                type="button"
                className="cc-btn primary"
                disabled={autopilotBusy}
                onClick={handleStartAutopilot}
              >
                ▶ 一键自动驾驶
              </button>
            ) : (
              <>
                <button
                  type="button"
                  className="cc-btn warn"
                  disabled={autopilotBusy}
                  onClick={() =>
                    handleControlAutopilot(isAutopilotPaused ? "RESUME" : "PAUSE")
                  }
                >
                  {isAutopilotPaused ? "▶ 继续" : "❚❚ 暂停"}
                </button>
                <button
                  type="button"
                  className="cc-btn danger"
                  disabled={autopilotBusy}
                  onClick={() => handleControlAutopilot("STOP")}
                >
                  ■ 停止
                </button>
              </>
            )}
          </div>

          <button
            type="button"
            className="cc-btn"
            onClick={() => setAnimationsEnabled((v) => !v)}
            title="开启或暂停粒子动效"
          >
            {animationsEnabled ? "动效：开" : "动效：关"}
          </button>
          <button
            type="button"
            className="cc-btn"
            onClick={() => loadSnapshot(true)}
            title="立即刷新态势快照"
          >
            刷新
          </button>
          <button
            type="button"
            className="cc-btn primary"
            data-guide="command-center-fullscreen"
            onClick={toggleFullscreen}
          >
            {isFullscreen ? "退出全屏" : "⛶ F11 全屏大屏"}
          </button>
        </div>
      </header>

      {/* 自动驾驶进行中状态横幅 */}
      {(isAutopilotRunning || autopilot.lastError) && (
        <div className="cc-autopilot-banner">
          <div className="cc-autopilot-banner-left">
            <span className="cc-pill live">
              {!isAutopilotRunning
                ? "演练异常终止"
                : isAutopilotPaused
                  ? "演练已暂停"
                  : "自动驾驶演练中"}{" "}
              · 第 {autopilot.currentRound || 1} 轮
            </span>
            <strong>{autopilot.scenarioName}</strong>
            <span>
              {autopilot.lastError
                ? autopilot.lastError
                : `[${autopilot.completedSteps || 0}/${autopilot.totalStepsInRound || 7}] ${autopilot.currentStepLabel}`}
            </span>
            {isAutopilotRunning && (
              <div className="cc-autopilot-progress" aria-label="演练进度">
                <span style={{ width: `${autopilotPercent}%` }} />
              </div>
            )}
            <span className="cc-panel-meta">
              安全隔离：仅内部虚拟渠道闭环
            </span>
          </div>
          {autopilot.latestPackageNo && (
            <button
              type="button"
              className="cc-btn"
              onClick={() => {
                setCenterTab("genealogy");
                loadGenealogy(autopilot.latestPackageNo);
              }}
            >
              追踪本轮票包血缘
            </button>
          )}
        </div>
      )}

      {errorBanner && (
        <div className="cc-error-strip" role="alert">
          <span>{errorBanner}</span>
          <button
            type="button"
            className="cc-btn"
            onClick={() => setErrorBanner("")}
          >
            关闭
          </button>
        </div>
      )}

      {/* 主三栏指挥舱网格 */}
      <div className="cc-grid">
        {/* ================= 左栏：KPI 翻牌 + 报文族与 60 分钟趋势 ================= */}
        <div className="cc-col">
          <div className="cc-panel">
            <div className="cc-panel-head">
              <h3 className="cc-panel-title">核心业务态势大盘</h3>
              <span className="cc-panel-meta">
                {loading ? "加载中..." : "实时聚合"}
              </span>
            </div>

            <div className="cc-kpi-grid">
              <div className="cc-kpi-card cyan">
                <div className="cc-kpi-label">今日处理报文</div>
                <div className="cc-kpi-value">
                  {Number(kpi.todayMessageCount || 0).toLocaleString("zh-CN")}
                </div>
                <div className="cc-kpi-sub">
                  <span>
                    上行 <strong>{kpi.todayInboundCount || 0}</strong>
                  </span>
                  <span>
                    下行 <strong>{kpi.todayOutboundCount || 0}</strong>
                  </span>
                  <span>
                    累计 <strong>{Number(kpi.allTimeMessageCount || 0).toLocaleString("zh-CN")}</strong>
                  </span>
                </div>
              </div>

              <div className="cc-kpi-card emerald">
                <div className="cc-kpi-label">今日清算与交易额</div>
                <div className="cc-kpi-value compact">
                  {formatAmountYuan(kpi.todaySettlementAmount)}
                </div>
                <div className="cc-kpi-sub">
                  <span>
                    解付 <strong>{kpi.todayPaymentSettlementCount || 0}</strong> 笔
                  </span>
                  <span>
                    交易 <strong>{kpi.todayTradeDealCount || 0}</strong> 笔
                  </span>
                </div>
              </div>

              <div className="cc-kpi-card rose">
                <div className="cc-kpi-label">合规通过率 / 拦截</div>
                <div className="cc-kpi-value">
                  {Number(kpi.todayPassRate ?? 100).toFixed(1)}%
                </div>
                <div className="cc-kpi-sub">
                  <span>
                    累计拦截 <strong>{kpi.allTimeInterceptedCount || 0}</strong>
                  </span>
                  <span>
                    待补收 <strong>{kpi.unresolvedFailureCount || 0}</strong>
                  </span>
                </div>
              </div>

              <div className="cc-kpi-card amber">
                <div className="cc-kpi-label">存续票据规模</div>
                <div className="cc-kpi-value compact">
                  {formatAmountYuan(kpi.activeBillAmount)}
                </div>
                <div className="cc-kpi-sub">
                  <span>
                    存续 <strong>{kpi.activeBillCount || 0}</strong> 张
                  </span>
                  <span>
                    总台账 <strong>{kpi.totalBillCount || 0}</strong> 张
                  </span>
                </div>
              </div>
            </div>

            <div className="cc-portfolio-pills">
              <div className="cc-mini-stat">
                <span>质押存续</span>
                <strong>{kpi.pledgedBillCount || 0} 张</strong>
              </div>
              <div className="cc-mini-stat">
                <span>已结清票</span>
                <strong>{kpi.settledBillCount || 0} 张</strong>
              </div>
              <div className="cc-mini-stat">
                <span>冻结/风险</span>
                <strong style={{ color: (kpi.riskBillCount || 0) > 0 ? "#fda4af" : "#f1f5f9" }}>
                  {kpi.riskBillCount || 0} 张
                </strong>
              </div>
            </div>
          </div>

          <div className="cc-panel" style={{ flex: 1 }}>
            <div className="cc-panel-head">
              <h3 className="cc-panel-title">报文族吞吐与 60 分钟走势</h3>
              <span className="cc-panel-meta">峰值 {trendChart.peak} 条/分</span>
            </div>

            <div className="cc-family-bars">
              {familyBreakdown.map((item) => {
                const count = Number(item.todayCount || 0);
                const fallbackAll = Number(item.allTimeCount || 0);
                const displayVal = count > 0 ? count : fallbackAll;
                const widthPct = Math.max(
                  displayVal > 0 ? 4 : 0,
                  Math.round((displayVal / maxFamilyCount) * 100),
                );
                return (
                  <div key={item.family} className="cc-family-row">
                    <span className="cc-family-code">{item.family}</span>
                    <div className="cc-bar-track">
                      <div
                        className={`cc-bar-fill ${FAMILY_BAR_TONES[item.family] || ""}`}
                        style={{ width: `${widthPct}%` }}
                      />
                    </div>
                    <span
                      className="cc-family-val"
                      title={`今日 ${count} / 累计 ${fallbackAll}`}
                    >
                      {count > 0 ? count : `(${fallbackAll})`}
                    </span>
                  </div>
                );
              })}
            </div>

            <div className="cc-trend-box">
              <div className="cc-trend-head">
                <span>近 60 分钟实时流量曲线</span>
                <span>
                  <span className="cc-dot" style={{ background: "#38bdf8" }} />
                  总流量
                  <span
                    className="cc-dot"
                    style={{ background: "#f43f5e", marginLeft: 8 }}
                  />
                  拦截
                </span>
              </div>
              <svg
                className="cc-trend-svg"
                viewBox="0 0 300 84"
                preserveAspectRatio="none"
                aria-label="近 60 分钟报文流量趋势"
              >
                <defs>
                  <linearGradient id="ccTrendFill" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" stopColor="#38bdf8" stopOpacity="0.42" />
                    <stop offset="100%" stopColor="#38bdf8" stopOpacity="0.02" />
                  </linearGradient>
                </defs>
                <line
                  x1="0"
                  y1="76"
                  x2="300"
                  y2="76"
                  stroke="rgba(148,163,184,0.22)"
                  strokeWidth="1"
                />
                {trendChart.areaPath && (
                  <path d={trendChart.areaPath} fill="url(#ccTrendFill)" />
                )}
                {trendChart.linePath && (
                  <path
                    d={trendChart.linePath}
                    fill="none"
                    stroke="#38bdf8"
                    strokeWidth="1.8"
                  />
                )}
                {trendChart.rejectPath && (
                  <path
                    d={trendChart.rejectPath}
                    fill="none"
                    stroke="#f43f5e"
                    strokeWidth="1.3"
                    strokeDasharray="3 2"
                  />
                )}
              </svg>
            </div>
          </div>
        </div>

        {/* ================= 中栏：实时粒子拓扑图 + 协议周期表 / 血缘拆分星图 ================= */}
        <div className="cc-col cc-col-center">
          <div className="cc-panel cc-topology-panel">
            <div className="cc-panel-head">
              <h3 className="cc-panel-title">全网渠道实时报文脉动拓扑</h3>
              <div className="cc-topo-legend">
                <span>
                  <i className="cc-dot" style={{ background: "#10b981" }} />
                  成功
                </span>
                <span>
                  <i className="cc-dot" style={{ background: "#38bdf8" }} />
                  成交/清算
                </span>
                <span>
                  <i className="cc-dot" style={{ background: "#f59e0b" }} />
                  在途/待签
                </span>
                <span>
                  <i className="cc-dot" style={{ background: "#f43f5e" }} />
                  护盾拦截
                </span>
              </div>
            </div>

            <div className="cc-topology-wrap">
              <svg
                className="cc-topology-svg"
                viewBox="0 0 720 340"
                role="img"
                aria-label="票交所核心与接入渠道实时报文粒子拓扑图"
              >
                <defs>
                  <radialGradient id="ccCoreGlow" cx="50%" cy="50%" r="50%">
                    <stop offset="0%" stopColor="#38bdf8" stopOpacity="0.6" />
                    <stop offset="55%" stopColor="#0284c7" stopOpacity="0.18" />
                    <stop offset="100%" stopColor="#0284c7" stopOpacity="0" />
                  </radialGradient>
                  <filter id="ccGlow">
                    <feGaussianBlur stdDeviation="2.5" result="blur" />
                    <feMerge>
                      <feMergeNode in="blur" />
                      <feMergeNode in="SourceGraphic" />
                    </feMerge>
                  </filter>
                </defs>

                {/* 背景星环 */}
                <circle
                  cx={TOPO_CX}
                  cy={TOPO_CY}
                  r="116"
                  fill="none"
                  stroke="rgba(56,189,248,0.1)"
                  strokeDasharray="4 6"
                  className="cc-orbit-spin"
                />
                <circle
                  cx={TOPO_CX}
                  cy={TOPO_CY}
                  r="64"
                  fill="none"
                  stroke="rgba(16,185,129,0.22)"
                  strokeDasharray="10 6"
                  className="cc-orbit-spin-rev"
                />
                <circle cx={TOPO_CX} cy={TOPO_CY} r="76" fill="url(#ccCoreGlow)" />

                {/* 渠道连线 */}
                {topologyNodes.map((node) => {
                  const isHover = hoveredChannel?.channelCode === node.channelCode;
                  const tone = channelStatusTone(node);
                  return (
                    <path
                      key={`link-${node.channelCode}`}
                      d={`M ${node.x} ${node.y} Q ${node.ctrlX} ${node.ctrlY} ${TOPO_CX} ${TOPO_CY}`}
                      fill="none"
                      stroke={
                        isHover
                          ? "#38bdf8"
                          : node.operatingFault
                            ? "rgba(244,63,94,0.45)"
                            : "rgba(56,189,248,0.22)"
                      }
                      strokeWidth={isHover ? 2.2 : 1.2}
                      strokeDasharray={node.internal ? "none" : "5 4"}
                    />
                  );
                })}

                {/* 飞行中的实时报文发光粒子（按需启停 rAF，与大屏主树隔离） */}
                <TopologyParticleLayer
                  ref={particleLayerRef}
                  enabled={animationsEnabled && tabVisible}
                />

                {/* 核心拦截护盾波纹 */}
                {shieldFlashKey > 0 && (
                  <circle
                    key={`shield-${shieldFlashKey}`}
                    cx={TOPO_CX}
                    cy={TOPO_CY}
                    r="52"
                    fill="none"
                    stroke="#f43f5e"
                    strokeWidth="3"
                    className="cc-shield-flash"
                  />
                )}

                {/* 中心：CPES 仿真票交所核心节点 */}
                <g transform={`translate(${TOPO_CX}, ${TOPO_CY})`}>
                  <polygon
                    points="0,-42 36,-21 36,21 0,42 -36,21 -36,-21"
                    fill="#0b1f3b"
                    stroke="#38bdf8"
                    strokeWidth="2"
                    filter="url(#ccGlow)"
                  />
                  <text
                    y="-7"
                    textAnchor="middle"
                    fontSize="12"
                    fontWeight="800"
                    fill="#f0f9ff"
                  >
                    CPES 核心
                  </text>
                  <text
                    y="10"
                    textAnchor="middle"
                    fontSize="10"
                    fill="#7dd3fc"
                    fontFamily="monospace"
                  >
                    {snapshot?.topology?.center?.channelCode || "000000"}
                  </text>
                  <text
                    y="24"
                    textAnchor="middle"
                    fontSize="9"
                    fill="#94a3b8"
                  >
                    59 处理器在线
                  </text>
                </g>

                {/* 外环接入渠道节点 */}
                {topologyNodes.map((node) => {
                  const tone = channelStatusTone(node);
                  const shortName =
                    node.channelName.length > 9
                      ? `${node.channelName.slice(0, 9)}…`
                      : node.channelName;
                  return (
                    <g
                      key={node.channelCode}
                      transform={`translate(${node.x}, ${node.y})`}
                      style={{ cursor: "pointer" }}
                      onMouseEnter={() => setHoveredChannel(node)}
                      onMouseLeave={() => setHoveredChannel(null)}
                    >
                      <rect
                        x="-58"
                        y="-22"
                        width="116"
                        height="44"
                        rx="9"
                        fill="rgba(10, 23, 44, 0.94)"
                        stroke={
                          hoveredChannel?.channelCode === node.channelCode
                            ? "#38bdf8"
                            : tone.color
                        }
                        strokeWidth={
                          hoveredChannel?.channelCode === node.channelCode ? 1.8 : 1.15
                        }
                      />
                      <circle cx="-46" cy="-7" r="4" fill={tone.color} />
                      <text
                        x="-36"
                        y="-4"
                        fontSize="10"
                        fontWeight="700"
                        fill="#e2e8f0"
                        fontFamily="monospace"
                      >
                        {node.channelCode}
                      </text>
                      <text
                        x="50"
                        y="-4"
                        textAnchor="end"
                        fontSize="8.5"
                        fill={node.internal ? "#7dd3fc" : "#fcd34d"}
                      >
                        {node.internal ? "内部" : "外部"}
                      </text>
                      <text
                        x="-48"
                        y="12"
                        fontSize="9.5"
                        fill="#cbd5e1"
                      >
                        {shortName}
                      </text>
                      <text
                        x="50"
                        y="12"
                        textAnchor="end"
                        fontSize="8.5"
                        fill="#94a3b8"
                        fontFamily="monospace"
                      >
                        {node.totalToday || 0}笔
                      </text>
                    </g>
                  );
                })}
              </svg>

              {hoveredChannel && (
                <div className="cc-topo-tooltip">
                  <strong>
                    {hoveredChannel.channelName}（{hoveredChannel.channelCode}）
                  </strong>
                  <div style={{ marginTop: 4, color: "#93acc9" }}>
                    类型：{hoveredChannel.internal ? "内部模拟渠道" : "外部联调渠道"} ·{" "}
                    会话：{channelStatusTone(hoveredChannel).label}
                  </div>
                  <div style={{ marginTop: 2, color: "#93acc9" }}>
                    证书：{hoveredChannel.certBound ? "已绑定" : "未绑定"} · PKM：
                    {hoveredChannel.pkmRegistered ? "已登记" : "未登记"}
                  </div>
                  <div style={{ marginTop: 2, color: "#7dd3fc" }}>
                    今日上发 {hoveredChannel.sentToday || 0} · 接收{" "}
                    {hoveredChannel.receivedToday || 0}
                  </div>
                </div>
              )}
            </div>
          </div>

          {/* 中下双视图画布 */}
          <div className="cc-panel" style={{ flex: 1 }}>
            <div className="cc-panel-head">
              <h3 className="cc-panel-title">
                {centerTab === "matrix"
                  ? "CPES V1.4 协议全景周期表"
                  : "单票血缘拆分星图与时间轴"}
              </h3>
              <div className="cc-tabs">
                <button
                  type="button"
                  className={`cc-tab-btn${centerTab === "matrix" ? " active" : ""}`}
                  onClick={() => setCenterTab("matrix")}
                >
                  协议全景矩阵
                </button>
                <button
                  type="button"
                  className={`cc-tab-btn${centerTab === "genealogy" ? " active" : ""}`}
                  onClick={() => setCenterTab("genealogy")}
                >
                  单票血缘星图
                </button>
              </div>
            </div>

            {centerTab === "matrix" ? (
              <>
                <div className="cc-matrix-summary">
                  <span>
                    已注册入站处理器{" "}
                    <strong>{protocolMatrix.registeredHandlerCount || 59}</strong> 项
                  </span>
                  <span>
                    今日活跃{" "}
                    <strong>{protocolMatrix.activeTodayHandlerCount || 0}</strong> 类
                  </span>
                  <span>
                    历史联调覆盖{" "}
                    <strong>
                      {protocolMatrix.coveredAllTimeHandlerCount || 0}/
                      {protocolMatrix.registeredHandlerCount || 59}
                    </strong>
                  </span>
                  <span>
                    累计拦截缺陷{" "}
                    <strong style={{ color: "#fda4af" }}>
                      {kpi.allTimeInterceptedCount || 0}
                    </strong>{" "}
                    次
                  </span>
                </div>

                <div className="cc-matrix-families">
                  {Object.entries(protocolMatrix.families ?? {}).map(
                    ([family, cells]) => (
                      <div key={family} className="cc-matrix-group">
                        <div className="cc-matrix-group-label">{family}</div>
                        <div className="cc-matrix-cells">
                          {cells.map((cell) => {
                            const isFlashing = Boolean(flashingCodes[cell.code]);
                            let stateClass = "";
                            if (cell.todayRejected > 0) {
                              stateClass = "has-reject";
                            } else if (cell.todayCount > 0) {
                              stateClass = "active-today";
                            } else if (cell.allTimeCount > 0) {
                              stateClass = "covered";
                            }
                            const zhName = MESSAGE_LABELS[cell.code] || cell.code;
                            return (
                              <span
                                key={cell.code}
                                className={`cc-cell ${stateClass}${
                                  isFlashing ? " flash" : ""
                                }`}
                                title={`${cell.code} ${zhName}（${
                                  cell.direction === "U" ? "上行" : "下行"
                                }）\n今日：${cell.todayCount}（拒收 ${
                                  cell.todayRejected
                                }）\n累计：${cell.allTimeCount}`}
                              >
                                <span>{cell.shortCode}</span>
                                <span className="cc-cell-count">
                                  {cell.todayCount > 0
                                    ? cell.todayCount
                                    : cell.allTimeCount > 0
                                      ? cell.allTimeCount
                                      : ""}
                                </span>
                              </span>
                            );
                          })}
                        </div>
                      </div>
                    ),
                  )}
                </div>
              </>
            ) : (
              <div>
                <div className="cc-genealogy-toolbar">
                  <input
                    className="cc-input"
                    value={genealogyInput}
                    onChange={(e) => setGenealogyInput(e.target.value)}
                    placeholder="输入 30 位票据包号查看拆分血缘星图..."
                    onKeyDown={(e) => {
                      if (e.key === "Enter") loadGenealogy(genealogyInput);
                    }}
                  />
                  <button
                    type="button"
                    className="cc-btn primary"
                    disabled={genealogyLoading}
                    onClick={() => loadGenealogy(genealogyInput)}
                  >
                    查询星图
                  </button>
                  <button
                    type="button"
                    className="cc-btn"
                    disabled={genealogyLoading}
                    onClick={() => loadGenealogy("")}
                  >
                    追踪最新拆包票
                  </button>
                </div>

                {!genealogy?.found ? (
                  <div className="cc-empty-hint">
                    暂无可展示的票据血缘数据，可点击上方「▶ 一键自动驾驶」自动签发并拆包演练。
                  </div>
                ) : (
                  <>
                    <div className="cc-matrix-summary">
                      <span>
                        票包号 <strong>{genealogy.packageNo}</strong>
                      </span>
                      <span>
                        子票数 <strong>{genealogy.subBillCount}</strong>
                      </span>
                      <span>
                        拆分次数 <strong>{genealogy.splitCount}</strong>
                      </span>
                      <span>
                        生命周期事件 <strong>{genealogy.eventCount}</strong>
                      </span>
                      {onOpenBill && (
                        <button
                          type="button"
                          className="cc-radar-pkg"
                          onClick={() => onOpenBill(genealogy.packageNo)}
                        >
                          在票据查询中打开 →
                        </button>
                      )}
                    </div>

                    <div className="cc-genealogy-stage">
                      <svg
                        className="cc-genealogy-svg"
                        viewBox="0 0 580 158"
                        aria-label="票据包拆分子区间血缘有向图"
                      >
                        {genealogyLayout.edges.map((edge, idx) => (
                          <g
                            key={`edge-${idx}`}
                            opacity={edge.visible ? 1 : 0.16}
                          >
                            <path
                              d={`M ${edge.x1} ${edge.y1} C ${(edge.x1 + edge.x2) / 2} ${edge.y1}, ${(edge.x1 + edge.x2) / 2} ${edge.y2}, ${edge.x2} ${edge.y2}`}
                              fill="none"
                              stroke="#38bdf8"
                              strokeWidth="1.6"
                            />
                            <text
                              x={(edge.x1 + edge.x2) / 2}
                              y={(edge.y1 + edge.y2) / 2 - 4}
                              textAnchor="middle"
                              fontSize="9"
                              fill="#7dd3fc"
                            >
                              {shortMessageTag(edge.label)}
                            </text>
                          </g>
                        ))}

                        {genealogyLayout.positioned.map((node) => (
                          <g
                            key={node.billId}
                            transform={`translate(${node.x}, ${node.y})`}
                            opacity={node.visible ? 1 : 0.18}
                            style={{ cursor: onOpenBill ? "pointer" : "default" }}
                            onClick={() =>
                              onOpenBill &&
                              onOpenBill(
                                node.packageNo,
                                node.rangeStartNo,
                                node.rangeEndNo,
                              )
                            }
                          >
                            <rect
                              width="148"
                              height="46"
                              rx="8"
                              fill={
                                node.isActive
                                  ? "rgba(14, 74, 110, 0.92)"
                                  : "rgba(12, 26, 48, 0.95)"
                              }
                              stroke={
                                node.isActive
                                  ? "#38bdf8"
                                  : node.frozenFlag
                                    ? "#f43f5e"
                                    : "#10b981"
                              }
                              strokeWidth={node.isActive ? 2 : 1.1}
                            />
                            <text
                              x="8"
                              y="15"
                              fontSize="10.5"
                              fontWeight="700"
                              fill="#f8fafc"
                            >
                              {formatAmountYuan(node.faceAmount)}
                            </text>
                            <text
                              x="140"
                              y="15"
                              textAnchor="end"
                              fontSize="9"
                              fill="#6ee7b7"
                            >
                              {node.circulationFlag || node.billStatus}
                            </text>
                            <text
                              x="8"
                              y="29"
                              fontSize="8.5"
                              fill="#93c5fd"
                              fontFamily="monospace"
                            >
                              区间 {formatSubrangeCompact(node.rangeStartNo, node.rangeEndNo)}
                            </text>
                            <text x="8" y="41" fontSize="8.5" fill="#94a3b8">
                              持票：
                              {String(node.currentHolderName || "-").slice(0, 12)}
                            </text>
                          </g>
                        ))}
                      </svg>
                    </div>

                    {genealogy.timeline?.length > 0 && (
                      <div className="cc-scrubber">
                        <button
                          type="button"
                          className="cc-btn"
                          onClick={() => {
                            if (timelinePlaying) {
                              setTimelinePlaying(false);
                            } else {
                              if (timelineStep >= genealogy.timeline.length) {
                                setTimelineStep(1);
                              }
                              setTimelinePlaying(true);
                            }
                          }}
                        >
                          {timelinePlaying ? "❚❚ 暂停" : "▶ 回放"}
                        </button>
                        <input
                          type="range"
                          min={1}
                          max={genealogy.timeline.length}
                          value={Math.max(1, timelineStep)}
                          onChange={(e) => {
                            setTimelinePlaying(false);
                            setTimelineStep(Number(e.target.value));
                          }}
                        />
                        <span>
                          步骤 {Math.max(1, timelineStep)}/{genealogy.timeline.length}
                        </span>
                        {genealogyLayout.activeEvent && (
                          <strong style={{ color: "#bae6fd" }}>
                            {genealogyLayout.activeEvent.triggerMessageCode ||
                              genealogyLayout.activeEvent.eventType}{" "}
                            · {genealogyLayout.activeEvent.newCirculationFlag ||
                              genealogyLayout.activeEvent.newBillStatus}
                          </strong>
                        )}
                      </div>
                    )}
                  </>
                )}
              </div>
            )}
          </div>
        </div>

        {/* ================= 右栏：实时报文雷达流 + 引擎健康与拦截榜 ================= */}
        <div className="cc-col">
          <div className="cc-panel cc-radar-panel">
            <div className="cc-panel-head">
              <h3 className="cc-panel-title">实时报文雷达流</h3>
              <div className="cc-radar-filters">
                {[
                  { id: "ALL", label: "全部" },
                  { id: "SETTLED", label: "成交清算" },
                  { id: "REJECTED", label: "拦截" },
                ].map((f) => (
                  <button
                    key={f.id}
                    type="button"
                    className={`cc-filter-chip${
                      radarFilter === f.id ? " active" : ""
                    }`}
                    onClick={() => setRadarFilter(f.id)}
                  >
                    {f.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="cc-radar-list">
              {filteredRadar.length === 0 ? (
                <div className="cc-empty-hint">
                  暂无匹配脉冲，等待报文到达或点击「一键自动驾驶」触发实时流量。
                </div>
              ) : (
                filteredRadar.map((item, idx) => (
                  <div
                    key={`${item.sequence}-${item.messageId || idx}`}
                    className={`cc-radar-item outcome-${item.outcome || "SUCCESS"}`}
                    onClick={() => {
                      if (item.messageInstanceId && onOpenMessage) {
                        onOpenMessage(item.messageInstanceId);
                      } else if (
                        item.outcome === "PROTOCOL_FAILURE" &&
                        onNavigatePage
                      ) {
                        onNavigatePage("exceptions");
                      }
                    }}
                  >
                    <div className="cc-radar-top">
                      <span>
                        <span
                          className={`cc-dir-badge ${
                            item.direction === "U" ? "up" : "down"
                          }`}
                        >
                          {item.direction === "U" ? "上行" : "下行"}
                        </span>
                        <span className="cc-radar-code">{item.messageCode}</span>{" "}
                        <span style={{ color: "#cbd5e1" }}>
                          {MESSAGE_LABELS[item.messageCode] || ""}
                        </span>
                      </span>
                      <span style={{ color: "#93acc9" }}>
                        {formatShortTime(item.timestamp)}
                      </span>
                    </div>
                    <div className="cc-radar-route">
                      <span>
                        {item.sourceChannel || "000000"} →{" "}
                        {item.targetChannel || "000000"}
                      </span>
                      <span
                        style={{
                          color: outcomeColor(item.outcome),
                          fontWeight: 600,
                        }}
                      >
                        {(item.outcome === "REJECTED" ||
                          item.outcome === "PROTOCOL_FAILURE") &&
                        item.errorCode
                          ? PROTOCOL_FAILURE_ERROR_LABELS[item.errorCode] ||
                            item.errorCode
                          : item.outcome === "SETTLED"
                            ? "成交/清算"
                            : item.outcome === "PENDING"
                              ? "受理在途"
                              : item.outcome === "REJECTED" ||
                                  item.outcome === "PROTOCOL_FAILURE"
                                ? "合规拦截"
                                : "成功"}
                      </span>
                    </div>
                    {item.packageNo && (
                      <button
                        type="button"
                        className="cc-radar-pkg"
                        onClick={(e) => {
                          e.stopPropagation();
                          if (onOpenBill) onOpenBill(item.packageNo);
                        }}
                      >
                        票包 {item.packageNo}
                      </button>
                    )}
                  </div>
                ))
              )}
            </div>
          </div>

          <div className="cc-panel">
            <div className="cc-panel-head">
              <h3 className="cc-panel-title">引擎健康与风控拦截 Top</h3>
              <span className="cc-panel-meta">
                待审批 {kpi.openApprovalCount || 0}
              </span>
            </div>

            <div className="cc-health-grid">
              <div className="cc-gauge-card">
                <div className="cc-gauge-head">
                  <span>JVM 堆内存</span>
                  <strong>
                    {metrics.heapUsedMb ?? "--"}/{metrics.heapMaxMb ?? "--"} MB
                  </strong>
                </div>
                <div className="cc-bar-track">
                  <div
                    className="cc-bar-fill emerald"
                    style={{
                      width: `${Math.min(100, Number(metrics.heapUsedPercent || 0))}%`,
                    }}
                  />
                </div>
              </div>

              <div className="cc-gauge-card">
                <div className="cc-gauge-head">
                  <span>进程 CPU</span>
                  <strong>
                    {metrics.processCpuPercent != null
                      ? `${Number(metrics.processCpuPercent).toFixed(1)}%`
                      : "--"}
                  </strong>
                </div>
                <div className="cc-bar-track">
                  <div
                    className="cc-bar-fill"
                    style={{
                      width: `${Math.min(100, Number(metrics.processCpuPercent || 0))}%`,
                    }}
                  />
                </div>
              </div>

              <div className="cc-gauge-card">
                <div className="cc-gauge-head">
                  <span>连接池 (1分峰值)</span>
                  <strong>
                    {dbMetrics.active ?? 0} ({dbMetrics.recentPeakActive ?? 0})/
                    {dbMetrics.maximum ?? 10}
                  </strong>
                </div>
                <div className="cc-bar-track">
                  <div
                    className="cc-bar-fill indigo"
                    style={{
                      width: `${Math.min(
                        100,
                        Math.round(
                          (Number(dbMetrics.recentPeakActive || 0) /
                            Math.max(1, Number(dbMetrics.maximum || 10))) *
                            100,
                        ),
                      )}%`,
                    }}
                  />
                </div>
              </div>

              <div className="cc-gauge-card">
                <div className="cc-gauge-head">
                  <span>Outbox 下行</span>
                  <strong>
                    待{outbox.pendingCount || 0} / 败
                    <span
                      style={{
                        color: (outbox.failedCount || 0) > 0 ? "#fda4af" : "#6ee7b7",
                      }}
                    >
                      {outbox.failedCount || 0}
                    </span>
                  </strong>
                </div>
                <div className="cc-bar-track">
                  <div
                    className={`cc-bar-fill ${
                      (outbox.failedCount || 0) > 0 ? "rose" : "emerald"
                    }`}
                    style={{
                      width: `${
                        (outbox.failedCount || 0) > 0 ? 100 : outbox.sentTodayCount > 0 ? 100 : 12
                      }%`,
                    }}
                  />
                </div>
              </div>
            </div>

            <div className="cc-intercept-list">
              {topErrors.length === 0 ? (
                <div className="cc-empty-hint" style={{ padding: "8px 4px" }}>
                  当前无历史协议或业务拦截记录
                </div>
              ) : (
                topErrors.map((err) => (
                  <div
                    key={`${err.category}-${err.errorCode}`}
                    className="cc-intercept-row"
                    onClick={() => onNavigatePage && onNavigatePage("exceptions")}
                    title="点击进入异常处理页查看详情"
                  >
                    <span className="cc-intercept-code">
                      {err.errorCode} ·{" "}
                      {PROTOCOL_FAILURE_ERROR_LABELS[err.errorCode] || err.category}
                    </span>
                    <strong style={{ color: "#fecdd3" }}>{err.count} 次</strong>
                  </div>
                ))
              )}
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
