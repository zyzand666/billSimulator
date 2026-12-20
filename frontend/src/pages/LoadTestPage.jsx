import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { fetchJson } from "../api/client";
import { FilterCombobox } from "../components/FilterCombobox";
import { PaginationBar } from "../components/PaginationBar";
import { TimeCell } from "../components/TimeCell";
import { startGuardedPoll } from "../utils/polling";
import "../styles/loadTest.css";

const COUNT_QUICK_PICKS = [100, 500, 1000, 2000];
const TPS_QUICK_PICKS = [
  { value: 50, label: "50 TPS" },
  { value: 100, label: "100 TPS" },
  { value: 150, label: "150 TPS" },
  { value: 200, label: "200 TPS" },
  { value: 0, label: "全速冲刺" },
];
const CONCURRENCY_QUICK_PICKS = [4, 8, 16, 32];
const PAYLOAD_KB_PICKS = [0, 2, 10, 50, 100];

const FIRE_MODE_OPTIONS = [
  {
    value: "STAGED_BURST",
    primary: "蓄水开闸模式（推荐演示）",
    secondary: "先后台全量造好报文暂存，就绪后一键开闸形成瞬时洪峰",
  },
  {
    value: "AUTO_FIRE",
    primary: "造完自动发射",
    secondary: "准备阶段完成后立即按目标 TPS 与并发度自动开闸投递",
  },
];

const DEST_MODE_TABS = [
  {
    value: "CHANNEL_POLICY",
    label: "按渠道配置",
    desc: "使用渠道专属或全局默认回调地址",
  },
  {
    value: "LOCAL_SINK",
    label: "内置压测靶机",
    desc: "投递到模拟器回环接口，演示自检",
  },
  {
    value: "WORKSTATION",
    label: "本机工作站",
    desc: "直接投递至已登记开发者工作站",
  },
  {
    value: "CUSTOM_URL",
    label: "自定义 URL",
    desc: "临时指定本次压测的 HTTP/HTTPS 端点",
  },
];

const BILL_TYPE_OPTIONS = [
  { value: "AC01", primary: "银票 / 财票（AC01）", secondary: "金融机构承兑" },
  { value: "AC02", primary: "商业承兑汇票（AC02）", secondary: "企业承兑" },
];

const PERSIST_MODE_OPTIONS = [
  {
    value: "LIGHT",
    primary: "轻量极速压测（推荐 500~2000+）",
    secondary: "报文驻留内存零 DB 写瓶颈，保留前 60 条成功样本 + 全部失败明细",
  },
  {
    value: "FULL",
    primary: "完整入库留痕（写入报文查询）",
    secondary: "每条洪峰报文均写入 sim_message 台账，可点击查看原文（准备略慢）",
  },
];

const RUN_STATUS_META = {
  PREPARING: { label: "造数蓄水中", tone: "preparing" },
  READY_TO_FIRE: { label: "蓄水就绪·待开闸", tone: "ready" },
  FIRING: { label: "洪峰发射中", tone: "firing" },
  PAUSED: { label: "已暂停", tone: "paused" },
  COMPLETED: { label: "压测完成", tone: "ok" },
  STOPPED: { label: "已停止", tone: "neutral" },
  FAILED: { label: "执行失败", tone: "err" },
};

const MODE_FILTER_OPTIONS = [
  { value: "", primary: "全部模式", secondary: "同时查看真票批量与纯下行洪峰" },
  { value: "REAL_BUSINESS_BATCH", primary: "真实业务批量造票", secondary: "可继续签收的真实票据流转" },
  { value: "DOWNLINK_BURST", primary: "纯下行报文洪峰", secondary: "高并发协议下行报文冲刺" },
];

const RUN_STATUS_FILTER_OPTIONS = [
  { value: "", primary: "全部状态", secondary: "查看所有生命周期状态的批次" },
  { value: "PREPARING", primary: "造数蓄水中", secondary: "后台正在准备票据或报文" },
  { value: "READY_TO_FIRE", primary: "蓄水就绪·待开闸", secondary: "已蓄水完成等待一键发射" },
  { value: "FIRING", primary: "洪峰发射中", secondary: "正在多线程并发投递" },
  { value: "PAUSED", primary: "已暂停", secondary: "发射已暂停，可随时恢复" },
  { value: "COMPLETED", primary: "压测完成", secondary: "本批次发射已执行完毕" },
  { value: "STOPPED", primary: "已停止", secondary: "手工紧急停止的批次" },
  { value: "FAILED", primary: "执行失败", secondary: "准备阶段异常终止的批次" },
];

const ITEM_STATUS_FILTER_OPTIONS = [
  { value: "", primary: "全部样本", secondary: "查看全部已记录样本" },
  { value: "FAILED", primary: "仅看失败", secondary: "快速定位下游超时或非 2xx 失败" },
  { value: "SUCCESS", primary: "仅看成功", secondary: "HTTP 2xx 投递成功样本" },
  { value: "READY", primary: "待发射", secondary: "尚未发出的蓄水任务" },
  { value: "CANCELED", primary: "已取消", secondary: "紧急停止或清理后取消的未发样本" },
];

const SESSION_STATE_KEY = "cpes_load_test_page_state_v1";

function loadSavedUiState() {
  try {
    const raw = window.sessionStorage?.getItem(SESSION_STATE_KEY);
    return raw ? JSON.parse(raw) : {};
  } catch {
    return {};
  }
}

// fetchJson 已收敛至 ../api/client 统一客户端

function StatusBadge({ status }) {
  const meta = RUN_STATUS_META[status] || { label: status || "-", tone: "neutral" };
  return <span className={`lt-badge tone-${meta.tone}`}>{meta.label}</span>;
}

function DualAxisChart({ series = [], targetTps = 0 }) {
  if (!series || series.length === 0) {
    return (
      <div className="lt-chart-panel">
        <div className="lt-chart-head">
          <strong>实时吞吐（TPS）与下游延迟趋势</strong>
          <span>开闸发射后每秒自动绘制实时曲线</span>
        </div>
        <div style={{ height: 140, display: "flex", alignItems: "center", justifyContent: "center", color: "#6a7d91", fontSize: 12.5 }}>
          暂无发射曲线数据，蓄水完成后点击「开闸发射」即可查看实时 TPS 洪峰曲线
        </div>
      </div>
    );
  }

  const width = 760;
  const height = 165;
  const padL = 42;
  const padR = 44;
  const padT = 16;
  const padB = 24;
  const plotW = width - padL - padR;
  const plotH = height - padT - padB;

  const maxTps = Math.max(
    10,
    targetTps > 0 ? targetTps * 1.15 : 0,
    ...series.map((p) => Number(p.tps || 0))
  );
  const maxLat = Math.max(10, ...series.map((p) => Number(p.avgLatencyMs || 0)));

  const barStep = plotW / Math.max(series.length, 1);
  const barW = Math.max(4, Math.min(22, barStep * 0.62));

  const latPoints = series
    .map((p, idx) => {
      const x = padL + idx * barStep + barStep / 2;
      const y = padT + plotH - (Number(p.avgLatencyMs || 0) / maxLat) * plotH;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(" ");

  const targetLineY =
    targetTps > 0 ? padT + plotH - (targetTps / maxTps) * plotH : null;

  return (
    <div className="lt-chart-panel">
      <div className="lt-chart-head">
        <strong>实时吞吐（TPS）与平均延迟双轨曲线（近 {series.length} 秒）</strong>
        <div className="lt-legend">
          <span>
            <i className="lt-legend-dot" style={{ background: "#1e5aa8" }} />
            成功 TPS
          </span>
          <span>
            <i className="lt-legend-dot" style={{ background: "#d14343" }} />
            失败 TPS
          </span>
          <span>
            <i className="lt-legend-dot" style={{ background: "#d97706" }} />
            平均耗时（ms）
          </span>
          {targetTps > 0 && (
            <span>
              <i className="lt-legend-dot" style={{ background: "#0f766e" }} />
              目标线 {targetTps} TPS
            </span>
          )}
        </div>
      </div>

      <svg
        viewBox={`0 0 ${width} ${height}`}
        style={{ width: "100%", height: "auto", maxHeight: 195, display: "block" }}
      >
        {[0, 0.25, 0.5, 0.75, 1].map((ratio) => {
          const y = padT + plotH * (1 - ratio);
          return (
            <g key={ratio}>
              <line x1={padL} y1={y} x2={width - padR} y2={y} stroke="#e6eef7" strokeWidth="1" />
              <text x={padL - 6} y={y + 4} textAnchor="end" fontSize="10" fill="#5f7285">
                {Math.round(maxTps * ratio)}
              </text>
              <text x={width - padR + 6} y={y + 4} textAnchor="start" fontSize="10" fill="#9a5c12">
                {Math.round(maxLat * ratio)}ms
              </text>
            </g>
          );
        })}

        {targetLineY !== null && targetLineY >= padT && targetLineY <= padT + plotH && (
          <line
            x1={padL}
            y1={targetLineY}
            x2={width - padR}
            y2={targetLineY}
            stroke="#0f766e"
            strokeWidth="1.2"
            strokeDasharray="5 4"
          />
        )}

        {series.map((p, idx) => {
          const x = padL + idx * barStep + (barStep - barW) / 2;
          const okH = (Number(p.success || 0) / maxTps) * plotH;
          const errH = (Number(p.failed || 0) / maxTps) * plotH;
          const okY = padT + plotH - okH;
          const errY = okY - errH;
          const showTick =
            series.length <= 16 || idx % Math.ceil(series.length / 12) === 0 || idx === series.length - 1;
          return (
            <g key={p.sec}>
              {okH > 0 && (
                <rect x={x} y={okY} width={barW} height={okH} rx="2" fill="#2b6cb0" opacity="0.88" />
              )}
              {errH > 0 && (
                <rect x={x} y={errY} width={barW} height={errH} rx="2" fill="#d14343" opacity="0.92" />
              )}
              {showTick && (
                <text
                  x={x + barW / 2}
                  y={height - 6}
                  textAnchor="middle"
                  fontSize="10"
                  fill="#66788a"
                >
                  {p.sec}s
                </text>
              )}
            </g>
          );
        })}

        {series.length > 1 && (
          <polyline
            fill="none"
            stroke="#d97706"
            strokeWidth="2"
            strokeLinejoin="round"
            points={latPoints}
          />
        )}
        {series.map((p, idx) => {
          const x = padL + idx * barStep + barStep / 2;
          const y = padT + plotH - (Number(p.avgLatencyMs || 0) / maxLat) * plotH;
          return <circle key={`dot-${p.sec}`} cx={x} cy={y} r="2.6" fill="#d97706" />;
        })}
      </svg>
    </div>
  );
}

export function LoadTestPage({ refreshTick, onOpenBill, onOpenMessage, showNotice }) {
  const savedUi = useMemo(() => loadSavedUiState(), []);
  const [catalog, setCatalog] = useState(null);
  const [loadingCatalog, setLoadingCatalog] = useState(false);

  // 压测表单状态（跨页查看报文/票据后可从 sessionStorage 无缝还原）
  const [mode, setMode] = useState(savedUi.mode || "REAL_BUSINESS_BATCH");
  const [templateCode, setTemplateCode] = useState(savedUi.templateCode || "ENDORSE_PENDING_SIGN");
  const [fireMode, setFireMode] = useState(savedUi.fireMode || "STAGED_BURST");
  const [targetCount, setTargetCount] = useState(savedUi.targetCount ?? 500);
  const [targetTps, setTargetTps] = useState(savedUi.targetTps ?? 100);
  const [concurrency, setConcurrency] = useState(savedUi.concurrency ?? 16);
  const [targetChannelCode, setTargetChannelCode] = useState(savedUi.targetChannelCode || "");
  const [targetParticipantCode, setTargetParticipantCode] = useState(savedUi.targetParticipantCode || "");
  const [destinationMode, setDestinationMode] = useState(savedUi.destinationMode || "CHANNEL_POLICY");
  const [workstationId, setWorkstationId] = useState(savedUi.workstationId || "");
  const [workstationQuery, setWorkstationQuery] = useState("");
  const [customEndpointUrl, setCustomEndpointUrl] = useState(savedUi.customEndpointUrl || "");
  const [probingEndpoint, setProbingEndpoint] = useState(false);
  const [probeResult, setProbeResult] = useState(null);
  const [billType, setBillType] = useState(savedUi.billType || "AC01");
  const [minAmount, setMinAmount] = useState(savedUi.minAmount ?? "10000");
  const [maxAmount, setMaxAmount] = useState(savedUi.maxAmount ?? "500000");
  const [minTenorDays, setMinTenorDays] = useState(savedUi.minTenorDays ?? "30");
  const [maxTenorDays, setMaxTenorDays] = useState(savedUi.maxTenorDays ?? "180");
  const [persistMode, setPersistMode] = useState(savedUi.persistMode || "LIGHT");
  const [payloadKb, setPayloadKb] = useState(savedUi.payloadKb ?? 2);
  const [runName, setRunName] = useState(savedUi.runName || "");
  const [submitting, setSubmitting] = useState(false);

  // 内置压测靶机参数
  const [sinkDelayMs, setSinkDelayMs] = useState("5");
  const [sinkJitterMs, setSinkJitterMs] = useState("5");
  const [sinkFailureRate, setSinkFailureRate] = useState("0");
  const [sinkStats, setSinkStats] = useState(null);
  const sinkInputsInitializedRef = useRef(false);

  // 运行列表与当前监控批次
  const [runsData, setRunsData] = useState({ items: [], total: 0, page: 0, size: 10 });
  const [runFilterMode, setRunFilterMode] = useState("");
  const [runFilterStatus, setRunFilterStatus] = useState("");
  const [runPage, setRunPage] = useState(0);
  const [runPageSize, setRunPageSize] = useState(10);
  const [selectedRunId, setSelectedRunId] = useState(savedUi.selectedRunId ?? null);
  const [activeDetail, setActiveDetail] = useState(null);
  const [ledgerTab, setLedgerTab] = useState(savedUi.ledgerTab || "runs");

  // 样本明细
  const [itemStatusFilter, setItemStatusFilter] = useState("");
  const [itemsPage, setItemsPage] = useState(0);
  const [itemsPageSize, setItemsPageSize] = useState(20);
  const [itemsData, setItemsData] = useState({ items: [], total: 0, page: 0, size: 20 });

  const detailReqSeqRef = useRef(0);
  const selectedRunIdRef = useRef(selectedRunId);
  selectedRunIdRef.current = selectedRunId;
  const secondaryPollInFlightRef = useRef(false);
  const prevPolledStatusRef = useRef(null);

  useEffect(() => {
    try {
      window.sessionStorage?.setItem(
        SESSION_STATE_KEY,
        JSON.stringify({
          mode,
          templateCode,
          fireMode,
          targetCount,
          targetTps,
          concurrency,
          targetChannelCode,
          targetParticipantCode,
          destinationMode,
          workstationId,
          customEndpointUrl,
          billType,
          minAmount,
          maxAmount,
          minTenorDays,
          maxTenorDays,
          persistMode,
          payloadKb,
          runName,
          selectedRunId,
          ledgerTab,
        })
      );
    } catch {
      // 忽略无痕模式存储限制
    }
  }, [
    mode,
    templateCode,
    fireMode,
    targetCount,
    targetTps,
    concurrency,
    targetChannelCode,
    targetParticipantCode,
    destinationMode,
    workstationId,
    customEndpointUrl,
    billType,
    minAmount,
    maxAmount,
    minTenorDays,
    maxTenorDays,
    persistMode,
    payloadKb,
    runName,
    selectedRunId,
    ledgerTab,
  ]);

  const loadCatalog = useCallback(async () => {
    setLoadingCatalog(true);
    try {
      const data = await fetchJson("/api/load-test/catalog");
      setCatalog(data);
      if (data?.sinkConfig) {
        setSinkStats(data.sinkConfig);
        if (!sinkInputsInitializedRef.current) {
          sinkInputsInitializedRef.current = true;
          setSinkDelayMs(String(data.sinkConfig.simulatedDelayMs ?? 5));
          setSinkJitterMs(String(data.sinkConfig.jitterMs ?? 5));
          setSinkFailureRate(String(data.sinkConfig.failureRatePercent ?? 0));
        }
      }
      if (data?.externalChannels?.length > 0) {
        setTargetChannelCode((prev) => {
          const valid = prev && data.externalChannels.some((c) => c.channelCode === prev);
          if (valid) return prev;
          const firstCh = data.externalChannels[0];
          if (!firstCh.endpointUrl && !data.defaultDownlinkUrl) {
            setDestinationMode("LOCAL_SINK");
          }
          return firstCh.channelCode;
        });
      }
    } catch (err) {
      showNotice?.(err.message || "加载压测配置目录失败", { pageId: "load-test", tone: "error" });
    } finally {
      setLoadingCatalog(false);
    }
  }, [showNotice]);

  const loadRuns = useCallback(async (options = {}) => {
    try {
      const params = new URLSearchParams();
      params.set("page", String(runPage));
      params.set("size", String(runPageSize));
      if (runFilterMode) params.set("mode", runFilterMode);
      if (runFilterStatus) params.set("runStatus", runFilterStatus);
      const data = await fetchJson(`/api/load-test/runs?${params.toString()}`, {
        signal: options.signal,
        timeoutMs: options.timeoutMs ?? 10000,
      });
      setRunsData(data || { items: [], total: 0, page: runPage, size: runPageSize });
      setSelectedRunId((prev) => {
        if (prev) return prev;
        return data?.items?.length > 0 ? data.items[0].id : null;
      });
    } catch {
      // 忽略静默轮询失败
    }
  }, [runPage, runPageSize, runFilterMode, runFilterStatus]);

  const loadRunDetail = useCallback(async (id, options = {}) => {
    if (!id) return null;
    const reqSeq = ++detailReqSeqRef.current;
    try {
      const data = await fetchJson(`/api/load-test/runs/${id}`, {
        signal: options.signal,
        timeoutMs: options.timeoutMs ?? 8000,
      });
      if (reqSeq === detailReqSeqRef.current && selectedRunIdRef.current === id) {
        setActiveDetail(data);
      }
      return data;
    } catch {
      // 忽略
      return null;
    }
  }, []);

  const loadItems = useCallback(async (id, options = {}) => {
    if (!id) return;
    try {
      const params = new URLSearchParams();
      params.set("page", String(itemsPage));
      params.set("size", String(itemsPageSize));
      if (itemStatusFilter) params.set("itemStatus", itemStatusFilter);
      const data = await fetchJson(`/api/load-test/runs/${id}/items?${params.toString()}`, {
        signal: options.signal,
        timeoutMs: options.timeoutMs ?? 10000,
      });
      if (selectedRunIdRef.current === id) {
        setItemsData(data || { items: [], total: 0, page: itemsPage, size: itemsPageSize });
      }
    } catch {
      // 忽略
    }
  }, [itemsPage, itemsPageSize, itemStatusFilter]);

  useEffect(() => {
    loadCatalog();
  }, [loadCatalog]);

  useEffect(() => {
    loadRuns();
  }, [loadRuns, refreshTick]);

  useEffect(() => {
    if (selectedRunId) {
      loadRunDetail(selectedRunId);
      loadItems(selectedRunId);
    }
  }, [selectedRunId, loadRunDetail, loadItems, refreshTick]);

  // 活跃批次 500ms 高频进度轮询：详情读后端无锁内存（毫秒级），批次/样本 DB 列表降频独立刷新，互不阻塞
  const activeRunId = activeDetail?.run?.id ?? null;
  const activeRunStatus = activeRunId === selectedRunId ? activeDetail?.run?.runStatus : null;
  const activeFireMode = activeRunId === selectedRunId ? activeDetail?.run?.fireMode : null;
  const isLive =
    Boolean(selectedRunId) &&
    (activeRunStatus === "PREPARING" ||
      activeRunStatus === "FIRING" ||
      activeRunStatus === "PAUSED" ||
      (activeRunStatus === "READY_TO_FIRE" && activeFireMode === "AUTO_FIRE"));

  useEffect(() => {
    if (!isLive) {
      prevPolledStatusRef.current = activeRunStatus || null;
      return undefined;
    }
    let tick = 0;
    return startGuardedPoll(
      async (signal) => {
        tick += 1;
        const latest = await loadRunDetail(selectedRunId, { signal, timeoutMs: 8000 });
        const latestStatus = latest?.run?.runStatus || null;
        const statusChanged = Boolean(latestStatus && latestStatus !== prevPolledStatusRef.current);
        if (latestStatus) {
          prevPolledStatusRef.current = latestStatus;
        }
        const shouldRefreshSecondary = statusChanged || tick % 4 === 0;
        if (shouldRefreshSecondary && !secondaryPollInFlightRef.current) {
          secondaryPollInFlightRef.current = true;
          const secondaryTasks = [loadRuns({ signal, timeoutMs: 10000 })];
          if (ledgerTab === "items" || statusChanged) {
            secondaryTasks.push(loadItems(selectedRunId, { signal, timeoutMs: 10000 }));
          }
          if (destinationMode === "LOCAL_SINK") {
            secondaryTasks.push(
              fetchJson("/api/load-test/sink/config", { signal, timeoutMs: 5000 })
                .then((s) => setSinkStats(s))
                .catch(() => {}),
            );
          }
          Promise.all(secondaryTasks).finally(() => {
            secondaryPollInFlightRef.current = false;
          });
        }
      },
      500,
      { pauseWhenHidden: true },
    );
  }, [selectedRunId, isLive, loadRunDetail, loadRuns, loadItems, ledgerTab, destinationMode]);

  const templates = useMemo(() => {
    if (!catalog) return [];
    return mode === "REAL_BUSINESS_BATCH"
      ? catalog.businessTemplates || []
      : catalog.burstTemplates || [];
  }, [catalog, mode]);

  const switchMode = (nextMode) => {
    setMode(nextMode);
    if (nextMode === "REAL_BUSINESS_BATCH") {
      setTemplateCode("ENDORSE_PENDING_SIGN");
    } else {
      setTemplateCode("BURST_MIXED");
    }
  };

  const channelOptions = useMemo(() => {
    return (catalog?.externalChannels || []).map((ch) => ({
      value: ch.channelCode,
      primary: `${ch.channelCode} 外部渠道`,
      secondary: ch.endpointUrl ? `回调: ${ch.endpointUrl}` : "未配置专属回调（可切内置靶机或自定义地址）",
    }));
  }, [catalog]);

  const requiredAccountKind = useMemo(() => {
    if (mode !== "REAL_BUSINESS_BATCH") return "ANY";
    if (templateCode === "DISCOUNT_PENDING_SIGN") return "DISCOUNT_INVESTOR";
    if (templateCode === "PROMPT_PAYMENT_PENDING" && billType !== "AC02") return "FINANCIAL";
    return "ENTERPRISE";
  }, [mode, templateCode, billType]);

  const accountOptions = useMemo(() => {
    const ch = (catalog?.externalChannels || []).find((c) => c.channelCode === targetChannelCode);
    const defaultLabel =
      requiredAccountKind === "DISCOUNT_INVESTOR"
        ? {
            value: "",
            primary: "自动选择该渠道首个可贴入金融机构",
            secondary: "贴现模板需匹配银行类金融机构或财务公司",
          }
        : requiredAccountKind === "FINANCIAL"
          ? {
              value: "",
              primary: "自动选择该渠道首个金融机构承兑人",
              secondary: "银票（AC01）提示付款需匹配金融机构承兑账户",
            }
          : {
              value: "",
              primary: "自动选择该渠道首个有效企业",
              secondary: "仅展示符合当前模板的企业票据账户",
            };
    const base = [defaultLabel];
    if (!ch) return base;
    const matched = (ch.accounts || []).filter((a) => {
      if (requiredAccountKind === "DISCOUNT_INVESTOR") {
        return !a.enterprise && a.discountInvestor;
      }
      if (requiredAccountKind === "FINANCIAL") {
        return !a.enterprise;
      }
      if (requiredAccountKind === "ENTERPRISE") {
        return Boolean(a.enterprise);
      }
      return true;
    });
    return base.concat(
      matched.map((a) => ({
        value: a.participantCode,
        primary: `${a.displayName || a.participantCode}`,
        secondary: `${a.participantCode} · ${a.enterprise ? "企业账户" : "金融机构"}${a.discountInvestor ? " · 可贴入" : ""}`,
      }))
    );
  }, [catalog, targetChannelCode, requiredAccountKind]);

  useEffect(() => {
    if (!targetParticipantCode) return;
    const stillValid = accountOptions.some((opt) => opt.value === targetParticipantCode);
    if (!stillValid) {
      setTargetParticipantCode("");
    }
  }, [accountOptions, targetParticipantCode]);

  const currentClientIp = catalog?.currentClientIp || "";

  const sortedWorkstations = useMemo(() => {
    const list = [...(catalog?.workstations || [])];
    const score = (ws) => {
      let s = 0;
      if (currentClientIp && ws.workstationIp === currentClientIp) s += 100;
      if (targetChannelCode && ws.channelCode === targetChannelCode) s += 20;
      else if (!ws.channelCode || ws.channelCode === "*") s += 10;
      return s;
    };
    list.sort((a, b) => {
      const diff = score(b) - score(a);
      if (diff !== 0) return diff;
      return String(a.devName || "").localeCompare(String(b.devName || ""), "zh-CN");
    });
    return list;
  }, [catalog, currentClientIp, targetChannelCode]);

  const filteredWorkstations = useMemo(() => {
    const kw = workstationQuery.trim().toLowerCase();
    if (!kw) return sortedWorkstations;
    return sortedWorkstations.filter((ws) =>
      [ws.devName, ws.workstationIp, ws.callbackUrl, ws.channelCode, ws.remark]
        .filter(Boolean)
        .some((field) => String(field).toLowerCase().includes(kw))
    );
  }, [sortedWorkstations, workstationQuery]);

  const selectedWorkstation = useMemo(
    () => sortedWorkstations.find((w) => String(w.id) === String(workstationId)) || null,
    [sortedWorkstations, workstationId]
  );

  useEffect(() => {
    if (destinationMode !== "WORKSTATION") return;
    if (sortedWorkstations.length === 0) {
      if (workstationId) setWorkstationId("");
      return;
    }
    const stillExists = sortedWorkstations.some((w) => String(w.id) === String(workstationId));
    if (!stillExists) {
      setWorkstationId(String(sortedWorkstations[0].id));
    }
  }, [destinationMode, sortedWorkstations, workstationId]);

  const channelEndpointInfo = useMemo(() => {
    const ch = (catalog?.externalChannels || []).find((c) => c.channelCode === targetChannelCode);
    if (ch?.endpointUrl) {
      return { url: ch.endpointUrl, source: "渠道专属", configured: true };
    }
    if (catalog?.defaultDownlinkUrl) {
      return { url: catalog.defaultDownlinkUrl, source: "全局默认", configured: true };
    }
    return { url: "", source: "未配置", configured: false };
  }, [catalog, targetChannelCode]);

  const customUrlTrimmed = customEndpointUrl.trim();
  const customUrlValid = /^https?:\/\/.+/i.test(customUrlTrimmed);

  const resolvedEndpoint = useMemo(() => {
    if (destinationMode === "LOCAL_SINK") {
      return {
        url: catalog?.localSinkUrl || "http://127.0.0.1:8080/api/load-test/sink",
        ready: true,
        badge: "内置靶机",
        placeholder: "",
      };
    }
    if (destinationMode === "CUSTOM_URL") {
      return {
        url: customUrlTrimmed,
        ready: customUrlValid,
        badge: "自定义 URL",
        placeholder: customUrlTrimmed
          ? "地址需以 http:// 或 https:// 开头"
          : "请填写 http:// 或 https:// 回调地址",
      };
    }
    if (destinationMode === "WORKSTATION") {
      return {
        url: selectedWorkstation?.callbackUrl || "",
        ready: Boolean(selectedWorkstation?.callbackUrl),
        badge: selectedWorkstation ? `工作站 · ${selectedWorkstation.devName}` : "本机工作站",
        placeholder:
          sortedWorkstations.length === 0
            ? "暂无可用工作站，请先登记或切换其他投递方式"
            : "请选择一台本机工作站",
      };
    }
    return {
      url: channelEndpointInfo.url,
      ready: channelEndpointInfo.configured,
      badge: `渠道 ${targetChannelCode || "-"} · ${channelEndpointInfo.source}`,
      placeholder: "当前渠道未配置回调地址（可切「内置压测靶机」或去配置渠道路由）",
    };
  }, [
    destinationMode,
    catalog,
    customUrlTrimmed,
    customUrlValid,
    selectedWorkstation,
    sortedWorkstations.length,
    channelEndpointInfo,
    targetChannelCode,
  ]);

  useEffect(() => {
    setProbeResult((prev) => (prev && prev.url === resolvedEndpoint.url ? prev : null));
  }, [resolvedEndpoint.url]);

  const handleProbeEndpoint = async (overrideUrl = "") => {
    const targetUrl = (overrideUrl || resolvedEndpoint.url || "").trim();
    if (!targetUrl) {
      showNotice?.("请先选择或填写有效的回调地址后再探测", { pageId: "load-test", tone: "error" });
      return;
    }
    setProbingEndpoint(true);
    try {
      const data = await fetchJson("/api/downlinks/endpoints/probe", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          targetChannelCode: targetChannelCode || "",
          endpointUrl: targetUrl,
        }),
      });
      setProbeResult({
        url: targetUrl,
        reachable: Boolean(data?.reachable),
        httpStatus: data?.httpStatus,
        latencyMs: data?.latencyMs,
        summary: data?.summary || (data?.reachable ? "回调端口连通正常" : "目标端口不可达"),
        error: data?.error || "",
      });
    } catch (err) {
      setProbeResult({
        url: targetUrl,
        reachable: false,
        summary: err.message || "连通性探测失败",
        error: err.message || "",
      });
    } finally {
      setProbingEndpoint(false);
    }
  };

  const navigateToDownlinkRouting = (tab) => {
    window.location.hash = `downlinks?routingTab=${tab}`;
  };

  const handleCreateRun = async () => {
    const rawCount = String(targetCount ?? "").trim();
    const parsedCount = Number(rawCount);
    if (!rawCount || !Number.isFinite(parsedCount) || parsedCount < 1 || parsedCount > 5000) {
      showNotice?.("造票/洪峰数量请填写 1 ~ 5000 之间的有效整数", { pageId: "load-test", tone: "error" });
      return;
    }
    const rawTps = String(targetTps ?? "").trim();
    const parsedTps = Number(rawTps);
    if (rawTps === "" || !Number.isFinite(parsedTps) || parsedTps < 0 || parsedTps > 500) {
      showNotice?.("目标发送速率（TPS）请填写 0 ~ 500 之间的数字（0 表示不限速）", { pageId: "load-test", tone: "error" });
      return;
    }
    const rawConc = String(concurrency ?? "").trim();
    const parsedConc = Number(rawConc);
    if (!rawConc || !Number.isFinite(parsedConc) || parsedConc < 1 || parsedConc > 32) {
      showNotice?.("并发发射线程请填写 1 ~ 32 之间的有效整数", { pageId: "load-test", tone: "error" });
      return;
    }
    let parsedMinAmt = 10000;
    let parsedMaxAmt = 500000;
    let parsedMinTenor = 30;
    let parsedMaxTenor = 180;
    if (mode === "REAL_BUSINESS_BATCH") {
      parsedMinAmt = Number(minAmount);
      parsedMaxAmt = Number(maxAmount);
      if (!Number.isFinite(parsedMinAmt) || parsedMinAmt < 1 || !Number.isFinite(parsedMaxAmt) || parsedMaxAmt < parsedMinAmt) {
        showNotice?.("随机金额区间不合法：最小金额需 ≥ 1 元，且最大金额不得小于最小金额", { pageId: "load-test", tone: "error" });
        return;
      }
      parsedMinTenor = Math.floor(Number(minTenorDays));
      parsedMaxTenor = Math.floor(Number(maxTenorDays));
      if (!Number.isFinite(parsedMinTenor) || parsedMinTenor < 1 || !Number.isFinite(parsedMaxTenor) || parsedMaxTenor < parsedMinTenor || parsedMaxTenor > 180) {
        showNotice?.("随机到期天数请控制在 1 ~ 180 天内，且最大天数不得小于最小天数", { pageId: "load-test", tone: "error" });
        return;
      }
    }
    const parsedPayloadKb = Number(payloadKb);
    if (mode === "DOWNLINK_BURST" && (!Number.isFinite(parsedPayloadKb) || parsedPayloadKb < 0 || parsedPayloadKb > 200)) {
      showNotice?.("CCM.008 附件大小请填写 0 ~ 200 KB 之间的数字", { pageId: "load-test", tone: "error" });
      return;
    }

    setSubmitting(true);
    try {
      const payload = {
        runName: runName.trim() || null,
        mode,
        templateCode,
        fireMode,
        targetCount: Math.floor(parsedCount),
        targetTps: Math.floor(parsedTps),
        concurrency: Math.floor(parsedConc),
        targetChannelCode,
        targetParticipantCode: targetParticipantCode || null,
        destinationMode,
        workstationId: destinationMode === "WORKSTATION" && workstationId ? Number(workstationId) : null,
        customEndpointUrl: destinationMode === "CUSTOM_URL" ? customEndpointUrl.trim() : null,
        billType,
        minAmount: parsedMinAmt,
        maxAmount: parsedMaxAmt,
        minTenorDays: parsedMinTenor,
        maxTenorDays: parsedMaxTenor,
        settlementMode: "ST01",
        persistMessages: persistMode === "FULL",
        payloadKb: Number.isFinite(parsedPayloadKb) ? Math.floor(parsedPayloadKb) : 0,
      };
      const detail = await fetchJson("/api/load-test/runs", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      detailReqSeqRef.current += 1;
      const newRunId = detail?.run?.id ?? null;
      selectedRunIdRef.current = newRunId;
      prevPolledStatusRef.current = detail?.run?.runStatus || null;
      setActiveDetail(detail);
      setSelectedRunId(newRunId);
      setItemsPage(0);
      loadRuns();
      showNotice?.(
        `压测批次 #${newRunId} 已启动（后台正在准备 ${payload.targetCount} 笔数据）`,
        { pageId: "load-test", tone: "success" },
      );
    } catch (err) {
      showNotice?.(err.message || "启动压测批次失败", { pageId: "load-test", tone: "error" });
    } finally {
      setSubmitting(false);
    }
  };

  const handleAction = async (action, body = null, okText = "操作已执行") => {
    if (!selectedRunId) return;
    try {
      const detail = await fetchJson(`/api/load-test/runs/${selectedRunId}/${action}`, {
        method: "POST",
        headers: body ? { "Content-Type": "application/json" } : undefined,
        body: body ? JSON.stringify(body) : undefined,
      });
      detailReqSeqRef.current += 1;
      prevPolledStatusRef.current = detail?.run?.runStatus || null;
      setActiveDetail(detail);
      loadRuns();
      loadItems(selectedRunId);
      showNotice?.(okText, { pageId: "load-test", tone: "success" });
    } catch (err) {
      showNotice?.(err.message || "操作失败", { pageId: "load-test", tone: "error" });
    }
  };

  const handleCleanup = async (id) => {
    if (!id) return;
    try {
      const res = await fetchJson(`/api/load-test/runs/${id}`, { method: "DELETE" });
      showNotice?.(res?.message || `已清理批次 #${id}`, { pageId: "load-test", tone: "success" });
      if (selectedRunId === id) {
        setSelectedRunId(null);
        setActiveDetail(null);
        setItemsData({ items: [], total: 0, page: 0, size: 20 });
      }
      loadRuns();
    } catch (err) {
      showNotice?.(err.message || "清理批次失败", { pageId: "load-test", tone: "error" });
    }
  };

  const handleSaveSinkConfig = async () => {
    try {
      const snap = await fetchJson("/api/load-test/sink/config", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          simulatedDelayMs: Number(sinkDelayMs) || 0,
          jitterMs: Number(sinkJitterMs) || 0,
          failureRatePercent: Number(sinkFailureRate) || 0,
        }),
      });
      setSinkStats(snap);
      showNotice?.("内置压测靶机参数已实时生效", { pageId: "load-test", tone: "success" });
    } catch (err) {
      showNotice?.(err.message || "更新靶机参数失败", { pageId: "load-test", tone: "error" });
    }
  };

  const handleResetSink = async () => {
    try {
      const snap = await fetchJson("/api/load-test/sink/reset", { method: "POST" });
      setSinkStats(snap);
      showNotice?.("已清零靶机计数", { pageId: "load-test", tone: "success" });
    } catch (err) {
      showNotice?.(err.message || "清零失败", { pageId: "load-test", tone: "error" });
    }
  };

  const handleExportReport = () => {
    if (!activeDetail) return;
    const blob = new Blob([JSON.stringify(activeDetail, null, 2)], {
      type: "application/json;charset=utf-8",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `load-test-run-${activeDetail.run?.id || "report"}.json`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const run = activeDetail?.run || null;
  const metrics = activeDetail?.metrics || {};
  const statusCounts = metrics?.statusCounts || {};
  const tpsSeries = metrics?.tpsSeries || [];

  const prepareErrors = Number(
    run?.prepareErrors ?? activeDetail?.prepareErrors ?? metrics?.prepareErrors ?? 0
  );
  const preparedBillsNum = Number(run?.preparedBills || 0);
  const targetCountNum = Math.max(1, Number(run?.targetCount || 1));
  const prepareProcessed = Math.min(targetCountNum, preparedBillsNum + prepareErrors);
  const prepareRawPct = run ? Math.min(100, (prepareProcessed / targetCountNum) * 100) : 0;
  const preparePctLabel =
    prepareProcessed === 0
      ? "0"
      : prepareRawPct >= 100
        ? "100"
        : prepareRawPct < 1
          ? prepareRawPct.toFixed(1)
          : String(Math.round(prepareRawPct));
  const prepareBarWidth = prepareProcessed > 0 ? Math.max(1.5, prepareRawPct) : 0;

  const preparedMsgsNum = Number(run?.preparedMessages || 0);
  const sentCountNum = Number(run?.sentCount || 0);
  const fireTotal = run ? Math.max(preparedMsgsNum, sentCountNum, 0) : 0;
  const fireRawPct = run && fireTotal > 0 ? Math.min(100, (sentCountNum / fireTotal) * 100) : 0;
  const firePctLabel =
    sentCountNum === 0
      ? "0"
      : fireRawPct >= 100
        ? "100"
        : fireRawPct < 1
          ? fireRawPct.toFixed(1)
          : String(Math.round(fireRawPct));
  const fireBarWidth = sentCountNum > 0 ? Math.max(1.5, fireRawPct) : 0;
  const successRate =
    run && sentCountNum > 0
      ? ((Number(run.successCount || 0) / sentCountNum) * 100).toFixed(1)
      : "0.0";

  return (
    <div className="lt-page">
      {/* 顶部模式切换 */}
      <section className="lt-hero">
        <div className="lt-hero-head">
          <div>
            <h2 className="lt-hero-title">批量压测造票与下行洪峰发射器</h2>
            <p className="lt-hero-sub">
              面向 500～2000+ 张票据与 50～200 TPS 下行并发压测：支持「真实业务批量造票（可后续真实签收）」与「高并发纯下行报文洪峰」双模式，支持先蓄水再一键开闸、运行中实时调速与延迟监控。
            </p>
          </div>
          {loadingCatalog && <span className="lt-hint">正在刷新目录...</span>}
        </div>

        <div className="lt-mode-grid">
          <button
            type="button"
            className={`lt-mode-card ${mode === "REAL_BUSINESS_BATCH" ? "active-real" : ""}`}
            onClick={() => switchMode("REAL_BUSINESS_BATCH")}
          >
            <div className="lt-mode-top">
              <span className="lt-mode-name">模式 A · 真实业务批量造票（可续作签收）</span>
              <span className="lt-mode-tag">全链路真票</span>
            </div>
            <div className="lt-mode-desc">
              严格走标准 CPES 协议批量落库真实票据与业务案例，捕获外部下行 Outbox 蓄水后多线程并发发射；下游收包后可直接回发 CIM.004 签收、背书、贴现或提示付款。
            </div>
          </button>

          <button
            type="button"
            className={`lt-mode-card ${mode === "DOWNLINK_BURST" ? "active-burst" : ""}`}
            onClick={() => switchMode("DOWNLINK_BURST")}
          >
            <div className="lt-mode-top">
              <span className="lt-mode-name">模式 B · 高并发纯下行报文洪峰（测吞吐极限）</span>
              <span className="lt-mode-tag">50~200+ TPS</span>
            </div>
            <div className="lt-mode-desc">
              极速合成 100% 通过 xsd/down 校验、含合法 191 字节头与唯一 33 位 MsgId 及真实 SHA-256 的海量下行报文，专测下游接入网关吞吐、XML 解析、并发锁与抗压能力。
            </div>
          </button>
        </div>
      </section>

      {/* 配置与发射台 */}
      <section className="lt-config-card">
        <div className="lt-section-title">
          <span>
            1. 选择{mode === "REAL_BUSINESS_BATCH" ? "真实业务批量造票模板" : "纯下行洪峰报文模板"}
          </span>
          <span className="lt-hint">当前营业日：{catalog?.businessDate || "-"}</span>
        </div>

        <div className="lt-template-grid">
          {templates.map((tpl) => (
            <button
              key={tpl.code}
              type="button"
              className={`lt-tpl-card ${templateCode === tpl.code ? "selected" : ""}`}
              onClick={() => setTemplateCode(tpl.code)}
            >
              <div className="lt-tpl-head">
                <span className="lt-tpl-name">{tpl.name}</span>
                <span className="lt-tpl-ratio">{tpl.downlinkRatio}</span>
              </div>
              <div className="lt-tpl-proto">{tpl.protocolBadge}</div>
              <div className="lt-tpl-desc">{tpl.description}</div>
            </button>
          ))}
        </div>

        <div className="lt-section-title">
          <span>2. 配置压测量级、速率与下游投递目标</span>
        </div>

        {/* 第 1 排：3 等分核心压测量级与速率控制（全带快捷胶囊，像素级平齐） */}
        <div className="lt-form-grid-3">
          <div className="lt-field">
            <label className="lt-label">
              <span>{mode === "REAL_BUSINESS_BATCH" ? "造票张数（1~5000）" : "洪峰报文数（1~5000）"}</span>
            </label>
            <input
              type="number"
              min="1"
              max="5000"
              className="lt-input"
              value={targetCount}
              onChange={(e) => setTargetCount(e.target.value)}
            />
            <div className="lt-picks">
              {COUNT_QUICK_PICKS.map((n) => (
                <button
                  key={n}
                  type="button"
                  className={`lt-pick-btn ${Number(targetCount) === n ? "active" : ""}`}
                  onClick={() => setTargetCount(n)}
                >
                  {n}
                </button>
              ))}
            </div>
          </div>

          <div className="lt-field">
            <label className="lt-label">
              <span>目标发送速率（TPS）</span>
              <span className="lt-hint">0 = 不限速</span>
            </label>
            <input
              type="number"
              min="0"
              max="500"
              className="lt-input"
              value={targetTps}
              onChange={(e) => setTargetTps(e.target.value)}
            />
            <div className="lt-picks">
              {TPS_QUICK_PICKS.map((item) => (
                <button
                  key={item.value}
                  type="button"
                  className={`lt-pick-btn ${Number(targetTps) === item.value ? "active" : ""}`}
                  onClick={() => setTargetTps(item.value)}
                >
                  {item.label}
                </button>
              ))}
            </div>
          </div>

          <div className="lt-field">
            <label className="lt-label">
              <span>并发发射线程（1~32）</span>
              <span className="lt-hint">建议 16~32</span>
            </label>
            <input
              type="number"
              min="1"
              max="32"
              className="lt-input"
              value={concurrency}
              onChange={(e) => setConcurrency(e.target.value)}
            />
            <div className="lt-picks">
              {CONCURRENCY_QUICK_PICKS.map((c) => (
                <button
                  key={c}
                  type="button"
                  className={`lt-pick-btn ${Number(concurrency) === c ? "active" : ""}`}
                  onClick={() => setConcurrency(c)}
                >
                  {c} 线程
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* 第 2 排：3 列纯 36px 同高控件，与第 1 排像素级垂直对齐（发射节奏、渠道、批次名） */}
        <div className="lt-form-grid-3 lt-form-section-divider">
          <div className="lt-field">
            <label className="lt-label">发射节奏</label>
            <FilterCombobox
              variant="dialog"
              fieldClassName="lt-combo-wrap"
              includeEmpty={false}
              ariaLabel="发射节奏"
              value={fireMode}
              onChange={setFireMode}
              options={FIRE_MODE_OPTIONS}
            />
          </div>

          <div className="lt-field">
            <label className="lt-label">目标外部渠道</label>
            <FilterCombobox
              variant="dialog"
              fieldClassName="lt-combo-wrap"
              includeEmpty={false}
              ariaLabel="目标外部渠道"
              value={targetChannelCode}
              onChange={(val) => {
                setTargetChannelCode(val);
                setTargetParticipantCode("");
              }}
              options={channelOptions}
            />
          </div>

          <div className="lt-field">
            <label className="lt-label">批次名称（可选）</label>
            <input
              type="text"
              className="lt-input"
              placeholder="留空自动命名"
              value={runName}
              onChange={(e) => setRunName(e.target.value)}
            />
          </div>
        </div>

        {/* 独立投递目标配置面板：分段切换 + 卡片选工作站 / 渠道路由 / 内置靶机 / 自定义地址 */}
        <div className="lt-dest-panel">
          <div className="lt-dest-head">
            <div className="lt-dest-title">
              <span>目标回调方式</span>
              <small>
                {DEST_MODE_TABS.find((t) => t.value === destinationMode)?.desc || ""}
              </small>
            </div>
            <div className="lt-dest-tabs" role="tablist" aria-label="目标回调方式">
              {DEST_MODE_TABS.map((tab) => {
                const isActive = destinationMode === tab.value;
                return (
                  <button
                    key={tab.value}
                    type="button"
                    role="tab"
                    aria-selected={isActive}
                    className={`lt-dest-tab${isActive ? " active" : ""}`}
                    onClick={() => setDestinationMode(tab.value)}
                  >
                    <span>{tab.label}</span>
                    {tab.value === "CHANNEL_POLICY" && (
                      <span
                        className={`lt-dest-dot ${channelEndpointInfo.configured ? "ok" : "warn"}`}
                        title={
                          channelEndpointInfo.configured
                            ? `已配置（${channelEndpointInfo.source}）`
                            : "当前渠道尚未配置回调地址"
                        }
                      />
                    )}
                    {tab.value === "LOCAL_SINK" && (
                      <span className="lt-dest-tab-tag">自检</span>
                    )}
                    {tab.value === "WORKSTATION" && (
                      <span className="lt-dest-tab-count">{sortedWorkstations.length}</span>
                    )}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="lt-dest-body">
            {destinationMode === "CHANNEL_POLICY" && (
              <div className="lt-dest-channel-row">
                <div className="lt-dest-channel-info">
                  <span
                    className={`lt-pill ${
                      channelEndpointInfo.configured ? "is-blue" : "is-amber"
                    }`}
                  >
                    渠道 {targetChannelCode || "-"} · {channelEndpointInfo.source}
                  </span>
                  {channelEndpointInfo.configured ? (
                    <code className="lt-dest-url-code" title={channelEndpointInfo.url}>
                      {channelEndpointInfo.url}
                    </code>
                  ) : (
                    <span className="lt-dest-warn-text">
                      当前渠道未配置专属或全局默认回调地址，发起压测前请先配置或切换投递方式
                    </span>
                  )}
                </div>
                <div className="lt-dest-actions">
                  {channelEndpointInfo.configured ? (
                    <button
                      type="button"
                      className="lt-mini-btn"
                      disabled={probingEndpoint}
                      onClick={() => handleProbeEndpoint(channelEndpointInfo.url)}
                    >
                      {probingEndpoint ? "探测中..." : "探测连通性"}
                    </button>
                  ) : (
                    <button
                      type="button"
                      className="lt-mini-btn is-primary"
                      onClick={() => setDestinationMode("LOCAL_SINK")}
                    >
                      改用内置压测靶机
                    </button>
                  )}
                  <button
                    type="button"
                    className="lt-mini-btn"
                    onClick={() => navigateToDownlinkRouting("channels")}
                  >
                    配置渠道路由 ↗
                  </button>
                </div>
              </div>
            )}

            {destinationMode === "LOCAL_SINK" && (
              <div className="lt-sink-inline">
                <div className="lt-sink-summary">
                  <span className="lt-pill is-teal">内置演示靶机</span>
                  <span>
                    累计收包 <b>{sinkStats?.receivedCount ?? 0}</b> · 成功{" "}
                    <b>{sinkStats?.successCount ?? 0}</b> · 模拟失败{" "}
                    <b>{sinkStats?.failedCount ?? 0}</b>
                  </span>
                </div>
                <div className="lt-sink-controls">
                  <label>
                    固定延迟(ms)
                    <input
                      type="number"
                      min="0"
                      max="2000"
                      className="lt-sink-mini-input"
                      value={sinkDelayMs}
                      onChange={(e) => setSinkDelayMs(e.target.value)}
                    />
                  </label>
                  <label>
                    随机抖动(ms)
                    <input
                      type="number"
                      min="0"
                      max="1000"
                      className="lt-sink-mini-input"
                      value={sinkJitterMs}
                      onChange={(e) => setSinkJitterMs(e.target.value)}
                    />
                  </label>
                  <label>
                    503失败率(%)
                    <input
                      type="number"
                      min="0"
                      max="100"
                      className="lt-sink-mini-input"
                      value={sinkFailureRate}
                      onChange={(e) => setSinkFailureRate(e.target.value)}
                    />
                  </label>
                  <button type="button" className="lt-mini-btn is-primary" onClick={handleSaveSinkConfig}>
                    应用参数
                  </button>
                  <button type="button" className="lt-mini-btn" onClick={handleResetSink}>
                    清零计数
                  </button>
                </div>
              </div>
            )}

            {destinationMode === "WORKSTATION" && (
              <div className="lt-ws-picker">
                <div className="lt-ws-toolbar">
                  <div className="lt-ws-toolbar-left">
                    <span className="lt-ws-count">
                      已启用 <b>{sortedWorkstations.length}</b> 台工作站
                    </span>
                    {currentClientIp && (
                      <span className="lt-pill is-slate lt-mono">
                        本机 IP: {currentClientIp}
                      </span>
                    )}
                    {sortedWorkstations.length > 4 && (
                      <input
                        type="text"
                        className="lt-ws-search"
                        placeholder="按姓名 / IP / 回调地址筛选..."
                        value={workstationQuery}
                        onChange={(e) => setWorkstationQuery(e.target.value)}
                      />
                    )}
                  </div>
                  <div className="lt-dest-actions">
                    {selectedWorkstation && (
                      <button
                        type="button"
                        className="lt-mini-btn"
                        disabled={probingEndpoint}
                        onClick={() => handleProbeEndpoint(selectedWorkstation.callbackUrl)}
                      >
                        {probingEndpoint ? "探测中..." : "探测已选工作站"}
                      </button>
                    )}
                    <button
                      type="button"
                      className="lt-mini-btn"
                      disabled={loadingCatalog}
                      onClick={loadCatalog}
                    >
                      刷新列表
                    </button>
                    <button
                      type="button"
                      className="lt-mini-btn"
                      onClick={() => navigateToDownlinkRouting("workstations")}
                    >
                      管理工作站 ↗
                    </button>
                  </div>
                </div>

                {sortedWorkstations.length === 0 ? (
                  <div className="lt-ws-empty">
                    <div>
                      <strong>暂未登记启用的本机工作站</strong>
                      <p>
                        登记开发者工作站名片后，可在此一键点选将压测洪峰直推到指定开发机，互不串台。
                      </p>
                    </div>
                    <div className="lt-dest-actions">
                      <button
                        type="button"
                        className="lt-mini-btn is-primary"
                        onClick={() => navigateToDownlinkRouting("workstations")}
                      >
                        前往登记工作站 →
                      </button>
                      <button
                        type="button"
                        className="lt-mini-btn"
                        onClick={() => setDestinationMode("CUSTOM_URL")}
                      >
                        临时填 URL
                      </button>
                    </div>
                  </div>
                ) : filteredWorkstations.length === 0 ? (
                  <div className="lt-ws-empty">
                    <span>未找到匹配「{workstationQuery}」的工作站</span>
                    <button
                      type="button"
                      className="lt-mini-btn"
                      onClick={() => setWorkstationQuery("")}
                    >
                      清空筛选
                    </button>
                  </div>
                ) : (
                  <div
                    className="lt-ws-grid"
                    role="radiogroup"
                    aria-label="选择目标本机工作站"
                  >
                    {filteredWorkstations.map((ws) => {
                      const isSelected = String(ws.id) === String(workstationId);
                      const isMe =
                        Boolean(currentClientIp) &&
                        Boolean(ws.workstationIp) &&
                        ws.workstationIp === currentClientIp;
                      const isAllChannel = !ws.channelCode || ws.channelCode === "*";
                      const channelMatches =
                        isAllChannel ||
                        !targetChannelCode ||
                        ws.channelCode === targetChannelCode;
                      return (
                        <button
                          key={ws.id}
                          type="button"
                          role="radio"
                          aria-checked={isSelected}
                          className={`lt-ws-card${isSelected ? " selected" : ""}${
                            isMe ? " is-me" : ""
                          }`}
                          onClick={() => setWorkstationId(String(ws.id))}
                        >
                          <div className="lt-ws-card-top">
                            <div className="lt-ws-card-title">
                              <span
                                className={`lt-ws-radio${isSelected ? " checked" : ""}`}
                                aria-hidden="true"
                              />
                              <span className="lt-ws-name" title={ws.devName}>
                                {ws.devName}
                              </span>
                            </div>
                            <div className="lt-ws-badges">
                              {isMe && <span className="lt-pill is-teal">当前本机</span>}
                              <span
                                className={`lt-pill lt-mono ${
                                  channelMatches ? "is-blue" : "is-amber"
                                }`}
                                title={
                                  channelMatches
                                    ? "适用当前所选渠道"
                                    : `名片登记渠道为 ${ws.channelCode}，仍可直接定向投递`
                                }
                              >
                                {isAllChannel ? "全渠道 *" : `渠道 ${ws.channelCode}`}
                              </span>
                            </div>
                          </div>
                          <div className="lt-ws-card-url lt-mono" title={ws.callbackUrl}>
                            {ws.callbackUrl}
                          </div>
                          <div className="lt-ws-card-meta">
                            <span className="lt-mono">
                              {ws.workstationIp ? `IP ${ws.workstationIp}` : "未绑定 IP"}
                            </span>
                            {ws.remark && (
                              <span className="lt-ws-remark" title={ws.remark}>
                                · {ws.remark}
                              </span>
                            )}
                          </div>
                        </button>
                      );
                    })}
                  </div>
                )}
              </div>
            )}

            {destinationMode === "CUSTOM_URL" && (
              <div className="lt-custom-url-box">
                <div className="lt-custom-url-row">
                  <input
                    type="text"
                    className={`lt-input lt-mono${
                      customUrlTrimmed && !customUrlValid ? " is-invalid" : ""
                    }`}
                    placeholder="例如：http://192.168.1.50:9090/cpes/downlink"
                    value={customEndpointUrl}
                    onChange={(e) => setCustomEndpointUrl(e.target.value)}
                  />
                  <button
                    type="button"
                    className="lt-mini-btn"
                    disabled={!customUrlValid || probingEndpoint}
                    onClick={() => handleProbeEndpoint(customUrlTrimmed)}
                  >
                    {probingEndpoint ? "探测中..." : "探测连通性"}
                  </button>
                </div>
                <div className="lt-custom-url-foot">
                  <div className="lt-picks">
                    {currentClientIp && (
                      <button
                        type="button"
                        className="lt-pick-btn"
                        onClick={() =>
                          setCustomEndpointUrl(`http://${currentClientIp}:8081/cpes/downlink`)
                        }
                      >
                        填本机样例 ({currentClientIp}:8081)
                      </button>
                    )}
                    {channelEndpointInfo.configured && (
                      <button
                        type="button"
                        className="lt-pick-btn"
                        onClick={() => setCustomEndpointUrl(channelEndpointInfo.url)}
                      >
                        复制当前渠道地址
                      </button>
                    )}
                    {customUrlTrimmed && (
                      <button
                        type="button"
                        className="lt-pick-btn"
                        onClick={() => setCustomEndpointUrl("")}
                      >
                        清空
                      </button>
                    )}
                  </div>
                  {customUrlTrimmed && !customUrlValid && (
                    <span className="lt-dest-warn-text">
                      请输入以 http:// 或 https:// 开头的完整回调地址
                    </span>
                  )}
                </div>
              </div>
            )}

            {probeResult && (
              <div
                className={`lt-probe-banner ${probeResult.reachable ? "is-ok" : "is-err"}`}
              >
                <div className="lt-probe-banner-text">
                  <strong>{probeResult.reachable ? "连通探测成功" : "连通探测异常"}</strong>
                  <span>{probeResult.summary}</span>
                </div>
                <button
                  type="button"
                  className="lt-probe-close"
                  aria-label="关闭探测提示"
                  onClick={() => setProbeResult(null)}
                >
                  ×
                </button>
              </div>
            )}
          </div>
        </div>

        {/* 第 3 排：模式专属参数（4 列满行齐平；贴现/提示付款默认线上清算 ST01，后台造票线程按张数自动调配） */}
        <div className="lt-form-grid lt-form-section-divider">
          {mode === "REAL_BUSINESS_BATCH" ? (
            <>
              <div className="lt-field">
                <label className="lt-label">目标企业/机构账户</label>
                <FilterCombobox
                  variant="dialog"
                  fieldClassName="lt-combo-wrap"
                  includeEmpty={false}
                  ariaLabel="目标企业/机构账户"
                  value={targetParticipantCode}
                  onChange={setTargetParticipantCode}
                  options={accountOptions}
                />
              </div>

              <div className="lt-field">
                <label className="lt-label">票据类型</label>
                <FilterCombobox
                  variant="dialog"
                  fieldClassName="lt-combo-wrap"
                  includeEmpty={false}
                  ariaLabel="票据类型"
                  value={billType}
                  onChange={setBillType}
                  options={BILL_TYPE_OPTIONS}
                />
              </div>

              <div className="lt-field">
                <label className="lt-label">
                  <span>随机金额区间（元）</span>
                </label>
                <div className="lt-inline-pair">
                  <input
                    type="number"
                    className="lt-input"
                    value={minAmount}
                    onChange={(e) => setMinAmount(e.target.value)}
                  />
                  <span>~</span>
                  <input
                    type="number"
                    className="lt-input"
                    value={maxAmount}
                    onChange={(e) => setMaxAmount(e.target.value)}
                  />
                </div>
              </div>

              <div className="lt-field">
                <label className="lt-label">
                  <span>随机到期天数</span>
                </label>
                <div className="lt-inline-pair">
                  <input
                    type="number"
                    className="lt-input"
                    value={minTenorDays}
                    onChange={(e) => setMinTenorDays(e.target.value)}
                  />
                  <span>~</span>
                  <input
                    type="number"
                    className="lt-input"
                    value={maxTenorDays}
                    onChange={(e) => setMaxTenorDays(e.target.value)}
                  />
                </div>
              </div>
            </>
          ) : (
            <>
              <div className="lt-field span-2">
                <label className="lt-label">报文台账留痕策略</label>
                <FilterCombobox
                  variant="dialog"
                  fieldClassName="lt-combo-wrap"
                  includeEmpty={false}
                  ariaLabel="报文台账留痕策略"
                  value={persistMode}
                  onChange={setPersistMode}
                  options={PERSIST_MODE_OPTIONS}
                />
              </div>

              {(templateCode === "BURST_CCM008" || templateCode === "BURST_MIXED") && (
                <div className="lt-field span-2">
                  <label className="lt-label">
                    <span>CCM.008 附件大小（KB）</span>
                    <span className="lt-hint">0~200 KB</span>
                  </label>
                  <input
                    type="number"
                    min="0"
                    max="200"
                    className="lt-input"
                    value={payloadKb}
                    onChange={(e) => setPayloadKb(e.target.value)}
                  />
                  <div className="lt-picks">
                    {PAYLOAD_KB_PICKS.map((kb) => (
                      <button
                        key={kb}
                        type="button"
                        className={`lt-pick-btn ${Number(payloadKb) === kb ? "active" : ""}`}
                        onClick={() => setPayloadKb(kb)}
                      >
                        {kb === 0 ? "无附件" : `${kb}KB`}
                      </button>
                    ))}
                  </div>
                </div>
              )}
            </>
          )}
        </div>

        <div className="lt-actions-bar">
          <div className="lt-endpoint-preview">
            <span className={`lt-dest-dot ${resolvedEndpoint.ready ? "ok" : "warn"}`} />
            <span>实际投递端点：</span>
            <span className="lt-pill is-slate">{resolvedEndpoint.badge}</span>
            {resolvedEndpoint.ready ? (
              <code>{resolvedEndpoint.url}</code>
            ) : (
              <span className="lt-dest-warn-text">{resolvedEndpoint.placeholder}</span>
            )}
          </div>
          <button
            type="button"
            className="btn primary"
            disabled={submitting || !resolvedEndpoint.ready}
            title={resolvedEndpoint.ready ? undefined : resolvedEndpoint.placeholder}
            onClick={handleCreateRun}
          >
            {submitting
              ? "正在创建压测批次..."
              : fireMode === "STAGED_BURST"
                ? `开始造数蓄水（${targetCount} 笔）`
                : `一键造数并发射（${targetCount} 笔 · ${Number(targetTps) === 0 ? "全速" : `${targetTps} TPS`}）`}
          </button>
        </div>
      </section>

      {/* 实时压测态势大屏 */}
      {run && (
        <section className="lt-monitor-card">
          <div className="lt-monitor-head">
            <div>
              <div className="lt-monitor-title">
                <h3>
                  批次 #{run.id} · {run.runName}
                </h3>
                <StatusBadge status={run.runStatus} />
                <span className="lt-badge tone-neutral">
                  {run.mode === "REAL_BUSINESS_BATCH" ? "真实业务真票" : "纯下行洪峰"}
                </span>
              </div>
              <div className="lt-monitor-meta">
                渠道 {run.targetChannelCode} · 投递目标 {run.targetUrl} · 并发 {run.concurrency} 线程 · 目标{" "}
                {run.targetTps > 0 ? `${run.targetTps} TPS` : "全速不限流"}
              </div>
            </div>

            <div className="lt-monitor-ops">
              {run.runStatus === "READY_TO_FIRE" && (
                <button
                  type="button"
                  className="lt-btn-fire"
                  onClick={() => handleAction("fire", null, "已开闸发射下行洪峰！")}
                >
                  🚀 一键开闸发射（{run.preparedMessages} 条下行）
                </button>
              )}
              {run.runStatus === "FIRING" && (
                <button
                  type="button"
                  className="lt-btn-warn"
                  onClick={() => handleAction("pause", null, "已暂停发射")}
                >
                  暂停发射
                </button>
              )}
              {run.runStatus === "PAUSED" && (
                <button
                  type="button"
                  className="lt-btn-fire"
                  onClick={() => handleAction("resume", null, "已恢复发射")}
                >
                  恢复发射
                </button>
              )}
              {(run.runStatus === "PREPARING" ||
                run.runStatus === "READY_TO_FIRE" ||
                run.runStatus === "FIRING" ||
                run.runStatus === "PAUSED") && (
                <button
                  type="button"
                  className="lt-btn-danger"
                  onClick={() => handleAction("stop", null, "已停止压测批次")}
                >
                  紧急停止
                </button>
              )}
              {(run.runStatus === "COMPLETED" || run.runStatus === "STOPPED") &&
                (run.failedCount || 0) > 0 && (
                  <button
                    type="button"
                    className="btn primary"
                    onClick={() =>
                      handleAction("retry-failed", null, "已启动失败样本一键重发")
                    }
                  >
                    重发失败样本（{run.failedCount}）
                  </button>
                )}
              <button type="button" className="btn ghost" onClick={handleExportReport}>
                导出报告 JSON
              </button>
              <button
                type="button"
                className="btn ghost"
                onClick={() => handleCleanup(run.id)}
              >
                清理批次
              </button>
            </div>
          </div>

          {run.errorMessage && <div className="lt-error-banner">{run.errorMessage}</div>}

          {/* 双阶段进度条 */}
          <div className="lt-progress-wrap">
            <div className="lt-progress-box">
              <div className="lt-progress-label">
                <span>
                  阶段 1 · {run.mode === "REAL_BUSINESS_BATCH" ? "真票造数与蓄水" : "合规报文合成"}
                </span>
                <span>
                  {prepareErrors > 0 ? (
                    <>
                      成功 {preparedBillsNum} ·{" "}
                      <span className="lt-progress-err-text">失败 {prepareErrors}</span> /{" "}
                      {run.targetCount || 0}（生成下行 {preparedMsgsNum} 条 · {preparePctLabel}%）
                    </>
                  ) : (
                    <>
                      {preparedBillsNum} / {run.targetCount || 0}（生成下行 {preparedMsgsNum} 条 ·{" "}
                      {preparePctLabel}%）
                    </>
                  )}
                </span>
              </div>
              <div className="lt-progress-track">
                <div
                  className={`lt-progress-fill${
                    prepareErrors > 0 && preparedBillsNum === 0
                      ? " is-err"
                      : prepareErrors > 0
                        ? " is-warn"
                        : ""
                  }${run.runStatus === "PREPARING" ? " is-active" : ""}`}
                  style={{ width: `${prepareBarWidth}%` }}
                />
              </div>
            </div>

            <div className="lt-progress-box">
              <div className="lt-progress-label">
                <span>阶段 2 · 下行并发投递进度</span>
                <span>
                  {run.runStatus === "PREPARING" && sentCountNum === 0
                    ? `等待阶段 1 完成（已蓄水 ${preparedMsgsNum} 条）`
                    : run.runStatus === "READY_TO_FIRE" && sentCountNum === 0
                      ? `0 / ${preparedMsgsNum}（蓄水就绪 · 待开闸）`
                      : run.runStatus === "FAILED" && fireTotal === 0
                        ? "0 / 0（阶段 1 未生成可发报文）"
                        : `${sentCountNum} / ${fireTotal}（${firePctLabel}%）`}
                </span>
              </div>
              <div className="lt-progress-track">
                <div
                  className={`lt-progress-fill fire${run.runStatus === "FIRING" ? " is-active" : ""}`}
                  style={{ width: `${fireBarWidth}%` }}
                />
              </div>
            </div>
          </div>

          {/* 运行中热调速控制条 */}
          {(run.runStatus === "FIRING" || run.runStatus === "READY_TO_FIRE" || run.runStatus === "PAUSED") && (
            <div className="lt-live-rate-bar">
              <span>
                <strong>实时热调速</strong>（修改后立即平滑生效，无需中断压测）：
              </span>
              <div className="lt-picks">
                {TPS_QUICK_PICKS.map((item) => (
                  <button
                    key={`live-${item.value}`}
                    type="button"
                    className={`lt-pick-btn ${Number(run.targetTps) === item.value ? "active" : ""}`}
                    onClick={() =>
                      handleAction(
                        "rate",
                        { targetTps: item.value },
                        `已实时调整速率为 ${item.label}`
                      )
                    }
                  >
                    {item.label}
                  </button>
                ))}
              </div>
            </div>
          )}

          {/* 6 格核心指标 */}
          <div className="lt-kpi-grid">
            <div className="lt-kpi">
              <span className="lt-kpi-label">实际吞吐（TPS）</span>
              <span className="lt-kpi-val">{Number(run.actualTps || 0).toFixed(1)}</span>
              <span className="lt-kpi-sub">
                目标：{run.targetTps > 0 ? `${run.targetTps} TPS` : "不限速"}
              </span>
            </div>
            <div className="lt-kpi">
              <span className="lt-kpi-label">累计已发下行</span>
              <span className="lt-kpi-val">{run.sentCount || 0}</span>
              <span className="lt-kpi-sub">总待发：{run.preparedMessages || 0}</span>
            </div>
            <div className="lt-kpi">
              <span className="lt-kpi-label">成功（HTTP 2xx）</span>
              <span className="lt-kpi-val ok">{run.successCount || 0}</span>
              <span className="lt-kpi-sub">成功率：{successRate}%</span>
            </div>
            <div className="lt-kpi">
              <span className="lt-kpi-label">失败 / 异常</span>
              <span className={`lt-kpi-val ${(run.failedCount || 0) > 0 ? "err" : ""}`}>
                {run.failedCount || 0}
              </span>
              <span className="lt-kpi-sub">支持一键重发失败样本</span>
            </div>
            <div className="lt-kpi">
              <span className="lt-kpi-label">平均 / P95 耗时</span>
              <span className="lt-kpi-val">{run.avgLatencyMs || 0} ms</span>
              <span className="lt-kpi-sub">
                P50: {metrics?.p50LatencyMs ?? 0}ms · P95: {run.p95LatencyMs || 0}ms
              </span>
            </div>
            <div className="lt-kpi">
              <span className="lt-kpi-label">P99 / 峰值耗时</span>
              <span className="lt-kpi-val">{run.p99LatencyMs || 0} ms</span>
              <span className="lt-kpi-sub">Max: {run.maxLatencyMs || 0} ms</span>
            </div>
          </div>

          {/* 实时 TPS & 延迟曲线 */}
          <DualAxisChart series={tpsSeries} targetTps={run.targetTps || 0} />

          {/* HTTP 状态码分布 */}
          {Object.keys(statusCounts).length > 0 && (
            <div className="lt-status-pills">
              <span style={{ fontSize: 12, color: "#55697e", fontWeight: 600 }}>响应状态分布：</span>
              {Object.entries(statusCounts).map(([code, cnt]) => {
                const isOk = /^2\d\d$/.test(code);
                return (
                  <span key={code} className={`lt-status-pill ${isOk ? "ok" : "err"}`}>
                    HTTP {code}：{cnt} 条
                  </span>
                );
              })}
            </div>
          )}
        </section>
      )}

      {/* 底部台账：批次列表 & 投递样本 */}
      <section className="lt-ledger-card">
        <div className="lt-tabs">
          <div className="lt-tab-group">
            <button
              type="button"
              className={`lt-tab-btn ${ledgerTab === "runs" ? "active" : ""}`}
              onClick={() => setLedgerTab("runs")}
            >
              历史压测批次（{runsData.total || 0}）
            </button>
            <button
              type="button"
              className={`lt-tab-btn ${ledgerTab === "items" ? "active" : ""}`}
              onClick={() => {
                setLedgerTab("items");
                if (selectedRunId) loadItems(selectedRunId);
              }}
            >
              当前批次样本明细{selectedRunId ? `（#${selectedRunId} · ${itemsData.total || 0}）` : ""}
            </button>
          </div>

          <div className="lt-filters">
            {ledgerTab === "runs" ? (
              <>
                <div style={{ width: 200 }}>
                  <FilterCombobox
                    variant="filter"
                    includeEmpty={false}
                    ariaLabel="按压测模式筛选"
                    value={runFilterMode}
                    onChange={(v) => {
                      setRunFilterMode(v);
                      setRunPage(0);
                    }}
                    options={MODE_FILTER_OPTIONS}
                  />
                </div>
                <div style={{ width: 175 }}>
                  <FilterCombobox
                    variant="filter"
                    includeEmpty={false}
                    ariaLabel="按批次状态筛选"
                    value={runFilterStatus}
                    onChange={(v) => {
                      setRunFilterStatus(v);
                      setRunPage(0);
                    }}
                    options={RUN_STATUS_FILTER_OPTIONS}
                  />
                </div>
              </>
            ) : (
              <div style={{ width: 190 }}>
                <FilterCombobox
                  variant="filter"
                  includeEmpty={false}
                  ariaLabel="按投递状态筛选"
                  value={itemStatusFilter}
                  onChange={(v) => {
                    setItemStatusFilter(v);
                    setItemsPage(0);
                  }}
                  options={ITEM_STATUS_FILTER_OPTIONS}
                />
              </div>
            )}
          </div>
        </div>

        {ledgerTab === "runs" ? (
          <>
            <div className="lt-table-wrap">
              <table className="lt-table">
                <thead>
                  <tr>
                    <th>批次</th>
                    <th>名称 / 模板</th>
                    <th>模式</th>
                    <th>状态</th>
                    <th>渠道 / 目标</th>
                    <th>造数 / 下行</th>
                    <th>成功 / 失败</th>
                    <th>实际 TPS</th>
                    <th>Avg / P95</th>
                    <th>创建时间</th>
                    <th>操作</th>
                  </tr>
                </thead>
                <tbody>
                  {(runsData.items || []).length === 0 ? (
                    <tr>
                      <td colSpan="11" style={{ textAlign: "center", padding: 26, color: "#6a7d91" }}>
                        暂无压测批次，在上方选择模板并点击「开始造数蓄水」即可开始压测
                      </td>
                    </tr>
                  ) : (
                    (runsData.items || []).map((row) => (
                      <tr
                        key={row.id}
                        className={selectedRunId === row.id ? "selected-row" : ""}
                        style={{ cursor: "pointer" }}
                        onClick={() => {
                          setSelectedRunId(row.id);
                          setItemsPage(0);
                        }}
                      >
                        <td className="lt-mono">#{row.id}</td>
                        <td>
                          <div style={{ fontWeight: 600 }}>{row.runName}</div>
                          <div className="lt-mono" style={{ color: "#5f7285" }}>{row.templateCode}</div>
                        </td>
                        <td>
                          {row.mode === "REAL_BUSINESS_BATCH" ? "真票批量" : "下行洪峰"}
                        </td>
                        <td>
                          <StatusBadge status={row.runStatus} />
                        </td>
                        <td>
                          <div className="lt-mono">{row.targetChannelCode}</div>
                          <div style={{ fontSize: 11, color: "#5f7285", maxWidth: 220, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                            {row.targetUrl}
                          </div>
                        </td>
                        <td className="lt-mono">
                          {row.preparedBills || 0}/{row.targetCount || 0}（{row.preparedMessages || 0}条）
                        </td>
                        <td className="lt-mono">
                          <span style={{ color: "#0f766e", fontWeight: 600 }}>{row.successCount || 0}</span>
                          {" / "}
                          <span style={{ color: (row.failedCount || 0) > 0 ? "#b43432" : "#5f7285", fontWeight: 600 }}>
                            {row.failedCount || 0}
                          </span>
                        </td>
                        <td className="lt-mono">
                          <b>{Number(row.actualTps || 0).toFixed(1)}</b>
                          <span style={{ color: "#66788a" }}>
                            /{row.targetTps > 0 ? row.targetTps : "∞"}
                          </span>
                        </td>
                        <td className="lt-mono">
                          {row.avgLatencyMs || 0} / {row.p95LatencyMs || 0} ms
                        </td>
                        <td>
                          <TimeCell value={row.createdAt} />
                        </td>
                        <td onClick={(e) => e.stopPropagation()}>
                          <button
                            type="button"
                            className="btn ghost"
                            onClick={() => handleCleanup(row.id)}
                          >
                            清理
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
            <PaginationBar
              page={runPage}
              pageSize={runPageSize}
              total={runsData.total || 0}
              onPageChange={setRunPage}
              onPageSizeChange={(nextSize) => {
                setRunPageSize(nextSize);
                setRunPage(0);
              }}
            />
          </>
        ) : (
          <>
            <div className="lt-table-wrap">
              <table className="lt-table">
                <thead>
                  <tr>
                    <th>序号</th>
                    <th>报文号</th>
                    <th>票据包号</th>
                    <th>报文标识（MsgId）</th>
                    <th>状态</th>
                    <th>HTTP</th>
                    <th>耗时</th>
                    <th>错误 / 响应摘要</th>
                    <th>发送时间</th>
                    <th>快捷查看</th>
                  </tr>
                </thead>
                <tbody>
                  {(itemsData.items || []).length === 0 ? (
                    <tr>
                      <td colSpan="10" style={{ textAlign: "center", padding: 26, color: "#6a7d91" }}>
                        当前筛选条件下暂无样本记录
                      </td>
                    </tr>
                  ) : (
                    (itemsData.items || []).map((item) => (
                      <tr key={item.id}>
                        <td className="lt-mono">#{item.seqNo}</td>
                        <td className="lt-mono" style={{ fontWeight: 600, whiteSpace: "nowrap" }}>{item.messageCode}</td>
                        <td className="lt-mono lt-id-cell" title={item.packageNo || ""}>{item.packageNo || "-"}</td>
                        <td className="lt-mono lt-id-cell" title={item.messageId || ""}>{item.messageId || "-"}</td>
                        <td>
                          <span
                            className={`lt-badge ${
                              item.itemStatus === "SUCCESS"
                                ? "tone-ok"
                                : item.itemStatus === "FAILED"
                                  ? "tone-err"
                                  : item.itemStatus === "READY"
                                    ? "tone-ready"
                                    : "tone-neutral"
                            }`}
                          >
                            {item.itemStatus}
                          </span>
                        </td>
                        <td className="lt-mono">{item.httpStatus ?? "-"}</td>
                        <td className="lt-mono" style={{ whiteSpace: "nowrap" }}>{item.latencyMs != null ? `${item.latencyMs} ms` : "-"}</td>
                        <td className="lt-summary-cell" title={item.errorMessage || item.responseSummary || ""}>
                          {item.errorMessage || item.responseSummary || "-"}
                        </td>
                        <td>
                          <TimeCell value={item.sentAt || item.createdAt} />
                        </td>
                        <td style={{ whiteSpace: "nowrap" }}>
                          <div style={{ display: "flex", gap: 6 }}>
                            {item.messageInstanceId && (
                              <button
                                type="button"
                                className="btn ghost lt-row-link-btn"
                                onClick={() => onOpenMessage?.(item.messageInstanceId)}
                              >
                                报文
                              </button>
                            )}
                            {item.billId && item.packageNo && (
                              <button
                                type="button"
                                className="btn ghost lt-row-link-btn"
                                onClick={() => onOpenBill?.(item.packageNo)}
                              >
                                票据
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
            <PaginationBar
              page={itemsPage}
              pageSize={itemsPageSize}
              total={itemsData.total || 0}
              onPageChange={setItemsPage}
              onPageSizeChange={(nextSize) => {
                setItemsPageSize(nextSize);
                setItemsPage(0);
              }}
            />
          </>
        )}
      </section>
    </div>
  );
}
