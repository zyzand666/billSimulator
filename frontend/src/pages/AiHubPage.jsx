import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { fetchJson as apiFetchJson } from "../api/client";
import { DetailHint } from "../components/DetailHint";
import { FilterCombobox } from "../components/FilterCombobox";
import { TimeCell } from "../components/TimeCell";
import { copyTextSafe } from "../utils/clipboard";
import "../styles/aiHub.css";

const CHANNEL_OPTIONS = [
  { value: "", primary: "全部调用通道", secondary: "ALL" },
  { value: "MCP_HTTP", primary: "MCP Streamable HTTP", secondary: "MCP_HTTP · POST /mcp" },
  { value: "MCP_SSE", primary: "MCP Legacy SSE", secondary: "MCP_SSE · /mcp/sse" },
  { value: "AI_CLI", primary: "零依赖 CLI 脚本", secondary: "AI_CLI · cpes-ai.ps1 / .sh" },
  { value: "AI_REST", primary: "语义 REST / 在线试跑", secondary: "AI_REST · /api/ai/tools/*" },
];

const AUDIT_STATUS_OPTIONS = [
  { value: "", primary: "全部执行状态", secondary: "ALL" },
  { value: "SUCCESS", primary: "执行成功", secondary: "SUCCESS" },
  { value: "ERROR", primary: "业务/参数错误", secondary: "ERROR" },
  { value: "DENIED", primary: "鉴权/安全红线拒绝", secondary: "DENIED" },
];

const ACCESS_MODE_OPTIONS = [
  { value: "", primary: "全部读写类型", secondary: "ALL" },
  { value: "READ", primary: "只读查询 / 诊断", secondary: "READ" },
  { value: "CONTROLLED_WRITE", primary: "受控写演练", secondary: "CONTROLLED_WRITE" },
];

const PROFILE_OPTIONS = [
  { value: "smart", primary: "精简高内聚推荐视图 (smart · 30工具)", secondary: "15 纯只读 + 15 受控写 · 零能力损失 · Cursor 首选" },
  { value: "smart-readonly", primary: "精简纯只读安全视图 (smart-readonly · 15工具)", secondary: "15 纯只读免弹窗 · 硬拦截所有写操作" },
  { value: "all", primary: "全量原子视图 (all · 76工具)", secondary: "全部原始原子工具（兼容老脚本与 Playbook）" },
  { value: "dev", primary: "研发协议与排错视图 (dev)", secondary: "KB / XSD / Diff / SM2 / 公式 / 诊断" },
  { value: "qa", primary: "QA 造票与压测混沌视图 (qa)", secondary: "造票 / 压测洪峰 / 时空机 / Playbook / 混沌" },
  { value: "trade", primary: "票据交易与再贴现视图 (trade)", secondary: "转贴现 / 回购 / 再贴现 / 授信 / 公式" },
  { value: "readonly", primary: "全量只读安全视图 (readonly)", secondary: "仅暴露全量只读原子工具并硬拦截写操作" },
];

const CATEGORY_OPTIONS = [
  { value: "", primary: "全部功能分组", secondary: "ALL" },
  { value: "ENV_AND_ACCESS", primary: "环境与门禁", secondary: "ENV_AND_ACCESS" },
  { value: "BILLS_AND_GRAPHS", primary: "票据与图谱", secondary: "BILLS_AND_GRAPHS" },
  { value: "MESSAGES_AND_DIAGNOSIS", primary: "报文与诊断", secondary: "MESSAGES_AND_DIAGNOSIS" },
  { value: "TRADES_AND_LEDGERS", primary: "交易与台账", secondary: "TRADES_AND_LEDGERS" },
  { value: "SCENARIO_AND_TIMEWARP", primary: "造票与时空机", secondary: "SCENARIO_AND_TIMEWARP" },
  { value: "CHAOS_AND_PROTOCOL", primary: "混沌与协议助手", secondary: "CHAOS_AND_PROTOCOL" },
];

const DEEPSEEK_PROMPTS = [
  {
    title: "场景 1：内网 AI 一句话许愿式自由组合造票（支持批量 + 回头 + 拆包 + 调期）",
    text: "请调用 cpes_create_scenario_bill（传 wishText=\"出2张50万银票，背书2手，出票人回头，拆包3笔，明日到期\"，externalPolicy=\"INTERNAL_ONLY\"）帮我批量合成测试票；如需先确认方案可先传 dryRun=true 预演，完成后把生成的全部 30 位票据包号、子票张数和到期日汇报给我。",
  },
  {
    title: "场景 2：按模板造拆包票 + 单票调期 T-1 + 全景巡检（smart 视图）",
    text: "请先调用 cpes_smart_environment 查看当前营业日与个人联调画像，再调用 cpes_create_scenario_bill（presetCode=SPLIT_MULTI_ENDORSE, externalPolicy=INTERNAL_ONLY, amount=100000）造一张拆包两手背书真票，接着调用 cpes_smart_time_warp 将它折叠到明日到期（dueOffsetDays=1），最后用 cpes_smart_inspect_bill 把票号、子票区间和到期日汇报给我。",
  },
  {
    title: "场景 3：注入幂等轰炸混沌演练 + 只读核验 + 精准清理闭环（smart 视图）",
    text: "请先调用 cpes_smart_inspect_channel 检查渠道 100001 状态，然后调用 cpes_smart_chaos（action=\"INJECT\", faultType=\"DUPLICATE\", targetChannelCode=\"100001\", messageCodePattern=\"CIM.004.*\", ttlSeconds=180）注入幂等重放，用纯只读免弹窗的 cpes_smart_query_ops（scope=\"CHAOS_RULES\"）核验生效后，再用 cpes_smart_chaos（action=\"CLEAR\", targetChannelCode=\"100001\"）精准清理该渠道规则确保零残留。",
  },
  {
    title: "场景 4：全量台账检索 + CPES XSD 协议辅助（smart 视图）",
    text: "请用 cpes_query_bills 查询最近 10 张已收票票据，并用 cpes_smart_query_messages（scope=\"FAILURES\"）检查是否存在未处理协议异常；如果我要对接 NES.006.001 背书上行，请顺便调用 cpes_smart_protocol_tools（mode=\"SAMPLE\", messageCode=\"NES.006.001\"）给我拉一份合规 XML 样例。",
  },
];

function fetchJson(url, options = {}) {
  return apiFetchJson(url, { includeCode: true, ...options });
}

export function AiHubPage({
  refreshTick = 0,
  onOpenBill,
  onChaosChanged,
  showNotice,
}) {
  const [overview, setOverview] = useState(null);
  const [tools, setTools] = useState([]);
  const [mcpTab, setMcpTab] = useState("http");
  const [mcpProfile, setMcpProfile] = useState("smart");
  const [mainTab, setMainTab] = useState("tools");

  // 运行时访问策略配置
  const [enabledDraft, setEnabledDraft] = useState(true);
  const [tokenDraft, setTokenDraft] = useState("");
  const [savingConfig, setSavingConfig] = useState(false);

  // 工具目录与在线试跑
  const [toolCategory, setToolCategory] = useState("");
  const [toolMode, setToolMode] = useState("");
  const [toolKeyword, setToolKeyword] = useState("");
  const [selectedToolName, setSelectedToolName] = useState("cpes_smart_environment");
  const [runnerArgsText, setRunnerArgsText] = useState('{\n  "sections": ["overview", "myContext"]\n}');
  const [runnerToken, setRunnerToken] = useState("");
  const [runningTool, setRunningTool] = useState(false);
  const [runnerResult, setRunnerResult] = useState(null);
  const [runnerError, setRunnerError] = useState("");

  // 实时审计流
  const [auditItems, setAuditItems] = useState([]);
  const [auditTotal, setAuditTotal] = useState(0);
  const [auditPage, setAuditPage] = useState(0);
  const [auditChannel, setAuditChannel] = useState("");
  const [auditStatus, setAuditStatus] = useState("");
  const [auditToolFilter, setAuditToolFilter] = useState("");
  const [auditKeyword, setAuditKeyword] = useState("");
  const [debouncedAuditKeyword, setDebouncedAuditKeyword] = useState("");
  const [selectedAudit, setSelectedAudit] = useState(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedAuditKeyword(auditKeyword);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [auditKeyword]);

  // 剧本与诊断包
  const [playbookText, setPlaybookText] = useState("");
  const [playbookRunning, setPlaybookRunning] = useState(false);
  const [playbookResult, setPlaybookResult] = useState(null);
  const [diagTarget, setDiagTarget] = useState("");
  const [diagLoading, setDiagLoading] = useState(false);
  const [diagResult, setDiagResult] = useState(null);

  // 文本预览弹窗（SKILL.md / OpenAPI / CLI 脚本）
  const [previewModal, setPreviewModal] = useState(null);
  const playbookFileInputRef = useRef(null);

  const notify = useCallback(
    (type, text) => {
      if (typeof showNotice !== "function") return;
      const cleanTone = String(type ?? "").trim().toLowerCase();
      const hasKnownTone =
        cleanTone === "success" ||
        cleanTone === "info" ||
        cleanTone === "warn" ||
        cleanTone === "error";
      if (hasKnownTone && text !== undefined) {
        showNotice(text, { pageId: "ai-hub", tone: cleanTone });
      } else {
        showNotice(text ?? type, { pageId: "ai-hub" });
      }
    },
    [showNotice],
  );

  const loadOverviewAndTools = useCallback(async () => {
    try {
      const activeProfile = mcpProfile || "smart";
      const [ov, tl] = await Promise.all([
        fetchJson(`/api/ai/overview?profile=${encodeURIComponent(activeProfile)}`),
        fetchJson(`/api/ai/tools?profile=${encodeURIComponent(activeProfile)}`),
      ]);
      setOverview(ov);
      setEnabledDraft(Boolean(ov?.config?.enabled ?? true));
      const nextTools = Array.isArray(tl?.tools) ? tl.tools : [];
      setTools(nextTools);
      if (nextTools.length > 0) {
        setSelectedToolName((prev) =>
          nextTools.some((item) => item.name === prev) ? prev : nextTools[0].name,
        );
      }
      if (ov?.samplePlaybook) {
        setPlaybookText((prev) =>
          prev && prev.trim() ? prev : JSON.stringify(ov.samplePlaybook, null, 2),
        );
      }
    } catch (err) {
      notify("error", `加载 AI 接入中心失败：${err.message}`);
    }
  }, [mcpProfile, notify]);

  const loadAudit = useCallback(async () => {
    try {
      const params = new URLSearchParams();
      params.set("page", String(auditPage));
      params.set("size", "20");
      if (auditChannel) params.set("channelType", auditChannel);
      if (auditStatus) params.set("resultStatus", auditStatus);
      if (auditToolFilter) params.set("toolName", auditToolFilter);
      if (debouncedAuditKeyword.trim()) params.set("keyword", debouncedAuditKeyword.trim());
      const data = await fetchJson(`/api/ai/audit?${params.toString()}`);
      setAuditItems(Array.isArray(data?.items) ? data.items : []);
      setAuditTotal(Number(data?.total || 0));
    } catch (err) {
      notify("error", `加载 AI 审计流失败：${err.message}`);
    }
  }, [auditPage, auditChannel, auditStatus, auditToolFilter, debouncedAuditKeyword, notify]);

  useEffect(() => {
    loadOverviewAndTools();
  }, [loadOverviewAndTools, refreshTick]);

  useEffect(() => {
    loadAudit();
  }, [loadAudit, refreshTick]);

  const baseUrl = useMemo(() => {
    if (overview?.baseUrl) return overview.baseUrl;
    return typeof window !== "undefined" ? window.location.origin : "http://localhost:8080";
  }, [overview]);

  const tokenRequired = Boolean(overview?.config?.tokenRequired);
  const profileQuery = mcpProfile && mcpProfile !== "all" ? `?profile=${encodeURIComponent(mcpProfile)}` : "";

  const mcpSnippet = useMemo(() => {
    if (mcpTab === "http") {
      const serverDef = {
        type: "streamable-http",
        url: `${baseUrl}/mcp${profileQuery}`,
        ...(tokenRequired ? { headers: { Authorization: "Bearer <YOUR_AI_TOKEN>" } } : {}),
      };
      return JSON.stringify({ mcpServers: { "cpes-bill-simulator": serverDef } }, null, 2);
    }
    const sseParams = [];
    if (mcpProfile && mcpProfile !== "all") sseParams.push(`profile=${encodeURIComponent(mcpProfile)}`);
    if (tokenRequired) sseParams.push("token=<YOUR_AI_TOKEN>");
    const sseQuery = sseParams.length ? `?${sseParams.join("&")}` : "";
    const sseDef = {
      url: `${baseUrl}/mcp/sse${sseQuery}`,
      transport: "sse",
    };
    return JSON.stringify({ mcpServers: { "cpes-bill-simulator-sse": sseDef } }, null, 2);
  }, [baseUrl, mcpTab, mcpProfile, profileQuery, tokenRequired]);

  const filteredTools = useMemo(() => {
    const kw = toolKeyword.trim().toLowerCase();
    return tools.filter((t) => {
      if (toolCategory && t.category !== toolCategory) return false;
      if (toolMode && t.accessMode !== toolMode) return false;
      if (!kw) return true;
      return (
        String(t.name || "").toLowerCase().includes(kw) ||
        String(t.title || "").toLowerCase().includes(kw) ||
        String(t.description || "").toLowerCase().includes(kw) ||
        String(t.categoryLabel || "").toLowerCase().includes(kw)
      );
    });
  }, [tools, toolCategory, toolMode, toolKeyword]);

  const selectedTool = useMemo(
    () => tools.find((t) => t.name === selectedToolName) || filteredTools[0] || null,
    [tools, selectedToolName, filteredTools],
  );

  const auditToolOptions = useMemo(() => {
    const base = [{ value: "", primary: "全部工具", secondary: "ALL" }];
    for (const t of tools) {
      base.push({ value: t.name, primary: t.title, secondary: t.name });
    }
    return base;
  }, [tools]);

  const handleSelectTool = (tool) => {
    setSelectedToolName(tool.name);
    setRunnerArgsText(JSON.stringify(tool.exampleArguments || {}, null, 2));
    setRunnerResult(null);
    setRunnerError("");
  };

  const handleCopy = async (text, label) => {
    const ok = await copyTextSafe(text);
    notify(ok ? "success" : "error", ok ? `已复制 ${label}` : `复制 ${label} 失败，请手动复制`);
  };

  const handleSaveConfig = async (overrides = {}) => {
    setSavingConfig(true);
    try {
      const payload = {
        enabled: overrides.enabled !== undefined ? overrides.enabled : enabledDraft,
        clearToken: Boolean(overrides.clearToken),
      };
      if (!payload.clearToken && tokenDraft.trim()) {
        payload.token = tokenDraft.trim();
      }
      const saved = await fetchJson("/api/ai/config", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      setOverview((prev) => (prev ? { ...prev, config: saved } : prev));
      setEnabledDraft(Boolean(saved.enabled));
      if (payload.clearToken) {
        setTokenDraft("");
        setRunnerToken("");
        notify("success", "已清空 AI 访问口令，恢复内网免密直连");
      } else if (payload.token) {
        setRunnerToken(payload.token);
        setTokenDraft("");
        notify("success", "已更新 AI 访问口令并实时生效");
      } else {
        notify("success", saved.enabled ? "已开启双模 AI 接入服务" : "已暂停双模 AI 接入服务（外部调用将返回 403）");
      }
    } catch (err) {
      notify("error", `保存配置失败：${err.message}`);
    } finally {
      setSavingConfig(false);
    }
  };

  const handleRunTool = async () => {
    if (!selectedTool) return;
    setRunningTool(true);
    setRunnerError("");
    setRunnerResult(null);
    try {
      const parsedArgs = runnerArgsText.trim() ? JSON.parse(runnerArgsText) : {};
      const headers = {
        "Content-Type": "application/json",
        "X-CPES-AI-Channel": "AI_REST",
      };
      if (runnerToken.trim()) {
        headers.Authorization = `Bearer ${runnerToken.trim()}`;
      }
      const res = await fetchJson(`/api/ai/tools/${encodeURIComponent(selectedTool.name)}`, {
        method: "POST",
        headers,
        body: JSON.stringify(parsedArgs),
      });
      setRunnerResult(res);
      notify("success", `工具 ${selectedTool.name} 执行成功（耗时 ${res.elapsedMs}ms）`);
      loadAudit();
      loadOverviewAndTools();
      if (selectedTool.name.includes("chaos") && typeof onChaosChanged === "function") {
        onChaosChanged();
      }
    } catch (err) {
      setRunnerError(err.message);
      if (err.payload) {
        setRunnerResult(err.payload);
      }
      notify("error", `执行失败：${err.message}`);
      loadAudit();
    } finally {
      setRunningTool(false);
    }
  };

  const handlePreviewArtifact = async (title, url) => {
    try {
      const res = await fetch(url);
      const text = await res.text();
      setPreviewModal({ title, url, content: text });
    } catch (err) {
      notify("error", `加载 ${title} 失败：${err.message}`);
    }
  };

  const handleRunPlaybook = async () => {
    setPlaybookRunning(true);
    setPlaybookResult(null);
    try {
      const parsed = JSON.parse(playbookText);
      const headers = { "Content-Type": "application/json" };
      if (runnerToken.trim()) {
        headers.Authorization = `Bearer ${runnerToken.trim()}`;
      }
      const res = await fetchJson("/api/ai/playbooks/run", {
        method: "POST",
        headers,
        body: JSON.stringify(parsed),
      });
      setPlaybookResult(res);
      notify(
        res.ok ? "success" : "error",
        res.ok
          ? `演练剧本执行完成（${res.executedSteps}/${res.totalSteps} 步全部通过）`
          : `演练剧本在第 ${res.executedSteps} 步失败`,
      );
      loadAudit();
      loadOverviewAndTools();
      if (typeof onChaosChanged === "function") {
        onChaosChanged();
      }
    } catch (err) {
      notify("error", `执行 JSON 剧本失败：${err.message}`);
    } finally {
      setPlaybookRunning(false);
    }
  };

  const handleExportPlaybook = () => {
    const blob = new Blob([playbookText || "{}"], { type: "application/json;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = "cpes-ai-playbook.json";
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
    notify("success", "已导出 JSON 演练剧本");
  };

  const handleImportPlaybookFile = (event) => {
    const file = event.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      setPlaybookText(String(reader.result || ""));
      notify("success", `已导入剧本文件：${file.name}`);
    };
    reader.readAsText(file, "UTF-8");
    event.target.value = "";
  };

  const handleGenerateDiagnostic = async () => {
    if (!diagTarget.trim()) {
      notify("error", "请输入 33 位 MsgId、30 位票据包号或报文主键");
      return;
    }
    setDiagLoading(true);
    setDiagResult(null);
    try {
      const res = await fetchJson("/api/ai/diagnostic-bundle", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ target: diagTarget.trim() }),
      });
      setDiagResult(res);
      notify("success", `已生成诊断包（解析方式：${res.resolvedBy}）`);
    } catch (err) {
      notify("error", `生成诊断包失败：${err.message}`);
    } finally {
      setDiagLoading(false);
    }
  };

  const profileOptions = useMemo(() => {
    const backendProfiles = Array.isArray(overview?.profiles) ? overview.profiles : [];
    if (backendProfiles.length === 0) {
      return PROFILE_OPTIONS;
    }
    const countMap = new Map(backendProfiles.map((p) => [p.id, p.toolCount]));
    return PROFILE_OPTIONS.map((opt) => {
      const count = countMap.get(opt.value);
      if (typeof count !== "number") {
        return opt;
      }
      const basePrimary = opt.primary.replace(/\s*\([^)]*\)\s*$/, "");
      return {
        ...opt,
        primary: `${basePrimary} (${opt.value} · ${count}工具)`,
      };
    });
  }, [overview]);

  const activeToolStats = useMemo(() => {
    if (tools.length > 0) {
      let read = 0;
      let write = 0;
      for (const t of tools) {
        if (t.accessMode === "READ") {
          read += 1;
        } else {
          write += 1;
        }
      }
      return { total: tools.length, read, write };
    }
    if (typeof overview?.activeToolCount === "number") {
      return {
        total: overview.activeToolCount,
        read: overview.activeReadToolCount ?? "-",
        write: overview.activeWriteToolCount ?? "-",
      };
    }
    if (mcpProfile === "smart" && typeof overview?.smartToolCount === "number") {
      return {
        total: overview.smartToolCount,
        read: overview.smartReadToolCount ?? "-",
        write: overview.smartWriteToolCount ?? "-",
      };
    }
    return {
      total: overview?.totalToolCount ?? 0,
      read: overview?.readToolCount ?? "-",
      write: overview?.controlledWriteToolCount ?? "-",
    };
  }, [tools, overview, mcpProfile]);

  const auditTotalPages = Math.max(1, Math.ceil(auditTotal / 20));
  const stats = overview?.auditStats || {};

  return (
    <div className="ai-hub-page">
      {/* 顶部英雄区 + 关键指标 */}
      <section className="ai-hub-hero">
        <div className="ai-hub-hero-copy">
          <h2 className="ai-hub-hero-title">
            <span>🤖</span>
            <span>双模 AI 接入中心（MCP / OpenAPI + Skill / CLI）</span>
          </h2>
          <p className="ai-hub-hero-sub">
            {mcpProfile === "smart" ? (
              <>
                面向内网 DeepSeek V4.1 Flash 与各类 IDE AI 插件的「反向受控接入」工作台：当前「smart 精简聚合视图」暴露{" "}
                <strong>{activeToolStats.total}</strong>{" "}
                个高内聚工具（零能力损失覆盖全部 {overview?.totalToolCount ?? 76} 项底层原子能力：全维度只读查询 + 场景造票 + 单票时空机 + 混沌演练 + XSD 协议助手），
                零外网依赖、全程审计留痕，严守不改全局营业日与不改全局门禁红线。
              </>
            ) : mcpProfile === "all" ? (
              <>
                面向内网 DeepSeek V4.1 Flash 与各类 IDE AI 插件的「反向受控接入」工作台：当前「all 全量视图」暴露全部{" "}
                <strong>{activeToolStats.total}</strong>{" "}
                个底层原子工具（全维度只读查询 + 场景造票 + 单票时空机 + 混沌演练 + XSD 协议助手），
                零外网依赖、全程审计留痕，严守不改全局营业日与不改全局门禁红线。
              </>
            ) : (
              <>
                面向内网 DeepSeek V4.1 Flash 与各类 IDE AI 插件的「反向受控接入」工作台：当前「{mcpProfile}」角色视图裁剪暴露{" "}
                <strong>{activeToolStats.total}</strong>{" "}
                个工具（底层共注册 {overview?.totalToolCount ?? 76} 项原子能力），
                零外网依赖、全程审计留痕，严守不改全局营业日与不改全局门禁红线。
              </>
            )}
          </p>
        </div>
        <div className="ai-hub-hero-metrics">
          <div
            className="ai-hub-kpi"
            title={
              mcpProfile === "smart" && overview?.totalToolCount
                ? `smart 视图已将底层 ${overview.totalToolCount} 项原子能力聚合为 ${activeToolStats.total} 个高内聚工具`
                : `当前 ${mcpProfile} 视图共暴露 ${activeToolStats.total} 个工具`
            }
          >
            <span className="ai-hub-kpi-label">
              {mcpProfile === "smart"
                ? "当前聚合工具 (smart)"
                : mcpProfile === "all"
                  ? "全量原子工具 (all)"
                  : `当前视图工具 (${mcpProfile})`}
            </span>
            <span className="ai-hub-kpi-value">{activeToolStats.total}</span>
            <span className="ai-hub-kpi-sub">
              只读 {activeToolStats.read} · 受控写 {activeToolStats.write}
            </span>
          </div>
          <div className="ai-hub-kpi">
            <span className="ai-hub-kpi-label">24h AI 调用</span>
            <span className="ai-hub-kpi-value">{stats.last24hTotal ?? 0}</span>
            <span className="ai-hub-kpi-sub">
              成功 {stats.last24hSuccess ?? 0} · 拒/错 {(stats.last24hError ?? 0) + (stats.last24hDenied ?? 0)}
            </span>
          </div>
          <div className="ai-hub-kpi">
            <span className="ai-hub-kpi-label">在线 SSE 会话</span>
            <span className="ai-hub-kpi-value">{overview?.activeSseSessions ?? 0}</span>
            <span className="ai-hub-kpi-sub">{tokenRequired ? "口令保护中" : "内网免密"}</span>
          </div>
        </div>
      </section>

      {/* 运行时总开关与访问口令控制条 */}
      <section className="ai-hub-config-bar" data-guide="ai-hub-config">
        <div className="ai-hub-config-left">
          <label className="ai-hub-switch-label">
            <input
              type="checkbox"
              checked={enabledDraft}
              disabled={savingConfig}
              onChange={(e) => {
                const next = e.target.checked;
                setEnabledDraft(next);
                handleSaveConfig({ enabled: next });
              }}
            />
            <span>启用 AI 接入总开关（ai.mcp.enabled）</span>
          </label>
          <span className={`ai-audit-pill ${enabledDraft ? "tone-success" : "tone-error"}`}>
            {enabledDraft ? "运行中" : "已熔断暂停"}
          </span>
          <span className={`ai-audit-pill ${tokenRequired ? "tone-denied" : "tone-success"}`}>
            {tokenRequired
              ? `口令已启用 (${overview?.config?.tokenPreview || "****"})`
              : "内网免密模式"}
          </span>
        </div>
        <div className="ai-hub-config-right">
          <input
            type="password"
            className="ai-hub-token-input"
            placeholder="输入新访问口令（可选，留空免密）"
            value={tokenDraft}
            onChange={(e) => setTokenDraft(e.target.value)}
          />
          <button
            type="button"
            className="ai-hub-btn-primary"
            disabled={savingConfig || !tokenDraft.trim()}
            onClick={() => handleSaveConfig({})}
          >
            设置访问口令
          </button>
          {tokenRequired && (
            <button
              type="button"
              className="ai-hub-btn-secondary"
              disabled={savingConfig}
              onClick={() => handleSaveConfig({ clearToken: true })}
            >
              清空口令恢复免密
            </button>
          )}
        </div>
      </section>

      {/* 双档接入卡片 */}
      <section className="ai-hub-tiers-grid">
        {/* 第 1 档：原生 MCP Server + OpenAPI 3.0 */}
        <div className="ai-hub-card" data-guide="ai-hub-tier1">
          <div className="ai-hub-card-head">
            <div>
              <h3 className="ai-hub-card-title">
                <span className="ai-hub-tier-badge tier1">第 1 档</span>
                <span>原生 Java 8 MCP Server &amp; OpenAPI 3.0</span>
              </h3>
              <p className="ai-hub-card-desc">
                适配支持 MCP 的 IDE 插件（Cursor / Cline / Windsurf / 内网网关）与支持 OpenAPI 导入的企业 AI 智能体平台。
              </p>
            </div>
            <div className="ai-hub-seg-tabs" role="tablist">
              <button
                type="button"
                className={`ai-hub-seg-btn ${mcpTab === "http" ? "active" : ""}`}
                onClick={() => setMcpTab("http")}
              >
                Streamable HTTP
              </button>
              <button
                type="button"
                className={`ai-hub-seg-btn ${mcpTab === "sse" ? "active" : ""}`}
                onClick={() => setMcpTab("sse")}
              >
                Legacy HTTP+SSE
              </button>
            </div>
          </div>

          <div className="ai-hub-filter-row" style={{ marginBottom: 8 }}>
            <FilterCombobox
              variant="filter"
              value={mcpProfile}
              options={profileOptions}
              onChange={(val) => setMcpProfile(val || "smart")}
              placeholder="按角色裁剪 MCP / OpenAPI 视图"
            />
          </div>

          <pre className="ai-hub-code-box">{mcpSnippet}</pre>

          <div className="ai-hub-btn-row">
            <button
              type="button"
              className="ai-hub-btn-primary"
              onClick={() => handleCopy(mcpSnippet, "MCP 客户端配置 JSON")}
            >
              一键复制 MCP JSON
            </button>
            <button
              type="button"
              className="ai-hub-btn-secondary"
              onClick={() => handlePreviewArtifact(`OpenAPI 3.0 Schema (${mcpProfile})`, `/api/ai/openapi.json${profileQuery}`)}
            >
              预览 OpenAPI 3.0
            </button>
            <button
              type="button"
              className="ai-hub-btn-secondary"
              onClick={() => handleCopy(`${baseUrl}/api/ai/openapi.json${profileQuery}`, "OpenAPI 地址")}
            >
              复制 OpenAPI 地址
            </button>
          </div>

          <div className="ai-hub-endpoint-line">
            <span>OpenAPI 3.0 Schema ({mcpProfile})</span>
            <code>{baseUrl}/api/ai/openapi.json{profileQuery}</code>
          </div>
        </div>

        {/* 第 2 档：免 MCP Skill + 零依赖 CLI */}
        <div className="ai-hub-card" data-guide="ai-hub-tier2">
          <div className="ai-hub-card-head">
            <div>
              <h3 className="ai-hub-card-title">
                <span className="ai-hub-tier-badge tier2">第 2 档</span>
                <span>免 MCP 套件：动态 SKILL.md + 零依赖 CLI</span>
              </h3>
              <p className="ai-hub-card-desc">
                适配不支持 MCP 但可读写工程文件与执行终端命令的 IDE AI 插件（内置实时营业日、外部渠道与防呆守则）。
              </p>
            </div>
          </div>

          <div className="ai-hub-btn-row">
            <a className="ai-hub-btn-primary" href={`/api/ai/skill-bundle.zip${profileQuery}`}>
              下载 Skill 标准包 (.zip)
            </a>
            <a className="ai-hub-btn-secondary" href={`/api/ai/skill.md?download=true${mcpProfile && mcpProfile !== "all" ? `&profile=${encodeURIComponent(mcpProfile)}` : ""}`}>
              下载 SKILL.md
            </a>
            <button
              type="button"
              className="ai-hub-btn-secondary"
              onClick={() => handlePreviewArtifact(`动态 SKILL.md (${mcpProfile})`, `/api/ai/skill.md${profileQuery}`)}
            >
              预览 SKILL.md
            </button>
            <a className="ai-hub-btn-secondary" href="/api/ai/cli/cpes-ai.ps1?download=true">
              下载 cpes-ai.ps1 (Win)
            </a>
            <a className="ai-hub-btn-secondary" href="/api/ai/cli/cpes-ai.sh?download=true">
              下载 cpes-ai.sh (Bash)
            </a>
          </div>

          <div className="ai-hub-prompts">
            {DEEPSEEK_PROMPTS.map((item) => (
              <div key={item.title} className="ai-hub-prompt-item">
                <div>
                  <div className="ai-hub-prompt-title">{item.title}</div>
                  <div className="ai-hub-prompt-text">{item.text}</div>
                </div>
                <button
                  type="button"
                  className="ghost"
                  onClick={() => handleCopy(item.text, item.title)}
                >
                  复制
                </button>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* 主工作区页签切换 */}
      <div className="ai-hub-main-tabs" role="tablist">
        <button
          type="button"
          className={`ai-hub-main-tab ${mainTab === "tools" ? "active" : ""}`}
          onClick={() => setMainTab("tools")}
        >
          <span>🧰</span>
          <span>
            {mcpProfile === "smart" ? "高内聚聚合工具目录" : "原子工具目录"} &amp; 在线试跑台（{tools.length}）
          </span>
        </button>
        <button
          type="button"
          className={`ai-hub-main-tab ${mainTab === "audit" ? "active" : ""}`}
          onClick={() => setMainTab("audit")}
        >
          <span>📋</span>
          <span>实时 AI 工具调用审计流（{auditTotal}）</span>
        </button>
        <button
          type="button"
          className={`ai-hub-main-tab ${mainTab === "playbook" ? "active" : ""}`}
          onClick={() => setMainTab("playbook")}
        >
          <span>🧪</span>
          <span>JSON 演练剧本 &amp; Markdown 诊断包</span>
        </button>
      </div>

      {/* Tab 1: 原子工具目录与在线试跑台 */}
      {mainTab === "tools" && (
        <section className="ai-hub-tools-layout" data-guide="ai-hub-tools">
          <div className="ai-hub-card">
            <div className="ai-hub-filter-row">
              <FilterCombobox
                variant="filter"
                value={toolCategory}
                options={CATEGORY_OPTIONS}
                onChange={setToolCategory}
                placeholder="功能分组"
              />
              <FilterCombobox
                variant="filter"
                value={toolMode}
                options={ACCESS_MODE_OPTIONS}
                onChange={setToolMode}
                placeholder="读写类型"
              />
              <input
                type="text"
                className="ai-hub-search-input"
                placeholder="搜索工具名 / 中文能力说明…"
                value={toolKeyword}
                onChange={(e) => setToolKeyword(e.target.value)}
              />
            </div>

            <div className="ai-hub-tool-list">
              {filteredTools.map((tool) => (
                <button
                  key={tool.name}
                  type="button"
                  className={`ai-hub-tool-item ${selectedTool?.name === tool.name ? "selected" : ""}`}
                  onClick={() => handleSelectTool(tool)}
                >
                  <div className="ai-hub-tool-head">
                    <span className="ai-hub-tool-name">{tool.name}</span>
                    <div style={{ display: "flex", gap: 6 }}>
                      <span className="ai-hub-cat-pill">{tool.categoryLabel}</span>
                      <span
                        className={`ai-hub-mode-pill ${
                          tool.accessMode === "READ" ? "read" : "write"
                        }`}
                      >
                        {tool.accessMode === "READ" ? "只读" : "受控写"}
                      </span>
                    </div>
                  </div>
                  <div className="ai-hub-tool-title">{tool.title}</div>
                  <div className="ai-hub-tool-desc">{tool.description}</div>
                </button>
              ))}
              {filteredTools.length === 0 && (
                <div style={{ padding: 20, textAlign: "center", color: "#5f7285" }}>
                  没有匹配的工具，请清空筛选条件重试。
                </div>
              )}
            </div>
          </div>

          <div className="ai-hub-card">
            {selectedTool ? (
              <>
                <div className="ai-hub-card-head">
                  <div>
                    <h3 className="ai-hub-card-title">{selectedTool.title}</h3>
                    <p className="ai-hub-card-desc">
                      <code>POST /api/ai/tools/{selectedTool.name}</code> · 安全护栏：{selectedTool.safetyConstraint}
                    </p>
                  </div>
                  <span
                    className={`ai-hub-mode-pill ${
                      selectedTool.accessMode === "READ" ? "read" : "write"
                    }`}
                  >
                    {selectedTool.accessMode === "READ" ? "READ 只读" : "CONTROLLED_WRITE"}
                  </span>
                </div>

                <div className="ai-hub-endpoint-line">
                  <span>CLI 快捷调用</span>
                  <code>./cpes-ai.ps1 {selectedTool.cliHint}</code>
                  <button
                    type="button"
                    className="ghost"
                    onClick={() => handleCopy(`./cpes-ai.ps1 ${selectedTool.cliHint}`, "CLI 命令")}
                  >
                    复制
                  </button>
                </div>

                {tokenRequired && (
                  <div className="ai-hub-filter-row">
                    <span style={{ fontSize: 12, fontWeight: 600, color: "#92400e" }}>
                      当前已启用口令校验，试跑需填写 Bearer Token：
                    </span>
                    <input
                      type="password"
                      className="ai-hub-token-input"
                      placeholder="输入访问口令用于本次试跑"
                      value={runnerToken}
                      onChange={(e) => setRunnerToken(e.target.value)}
                    />
                  </div>
                )}

                <div>
                  <div
                    style={{
                      display: "flex",
                      justifyContent: "space-between",
                      alignItems: "center",
                      marginBottom: 6,
                    }}
                  >
                    <label style={{ fontSize: 12.5, fontWeight: 600, color: "#102a43" }}>
                      请求参数 JSON（可按需修改后直接试跑）
                    </label>
                    <button
                      type="button"
                      className="ghost"
                      onClick={() =>
                        setRunnerArgsText(JSON.stringify(selectedTool.exampleArguments || {}, null, 2))
                      }
                    >
                      恢复示例参数
                    </button>
                  </div>
                  <textarea
                    className="ai-hub-textarea"
                    value={runnerArgsText}
                    onChange={(e) => setRunnerArgsText(e.target.value)}
                    spellCheck={false}
                  />
                </div>

                <div className="ai-hub-btn-row">
                  <button
                    type="button"
                    className="ai-hub-btn-primary"
                    disabled={runningTool}
                    onClick={handleRunTool}
                  >
                    {runningTool ? "执行中…" : `立即试跑 ${selectedTool.name}`}
                  </button>
                  <button
                    type="button"
                    className="ai-hub-btn-secondary"
                    onClick={() =>
                      setPreviewModal({
                        title: `${selectedTool.name} JSON Schema`,
                        url: `/api/ai/tools/${selectedTool.name}`,
                        content: JSON.stringify(selectedTool.inputSchema, null, 2),
                      })
                    }
                  >
                    查看 Input Schema
                  </button>
                </div>

                {runnerError && (
                  <div
                    style={{
                      padding: "8px 11px",
                      borderRadius: 7,
                      background: "#fef2f2",
                      border: "1px solid #fecaca",
                      color: "#991b1b",
                      fontSize: 12.5,
                    }}
                  >
                    {runnerError}
                  </div>
                )}

                {runnerResult && (
                  <div>
                    <div
                      style={{
                        display: "flex",
                        justifyContent: "space-between",
                        alignItems: "center",
                        marginBottom: 6,
                        fontSize: 12,
                        color: "#334155",
                      }}
                    >
                      <span>
                        返回结果（审计 #{runnerResult.auditId ?? "-"} · 耗时 {runnerResult.elapsedMs ?? "-"}ms）
                      </span>
                      <button
                        type="button"
                        className="ghost"
                        onClick={() => handleCopy(JSON.stringify(runnerResult, null, 2), "试跑返回 JSON")}
                      >
                        复制结果
                      </button>
                    </div>
                    <pre className="ai-hub-result-box">
                      {JSON.stringify(runnerResult, null, 2)}
                    </pre>
                  </div>
                )}
              </>
            ) : (
              <div style={{ color: "#5f7285" }}>请选择左侧任意工具查看参数与在线试跑。</div>
            )}
          </div>
        </section>
      )}

      {/* Tab 2: 实时 AI 工具调用审计流 */}
      {mainTab === "audit" && (
        <section
          className={`workspace ${selectedAudit ? "" : "detail-collapsed"}`}
          data-guide="ai-hub-audit"
        >
          <div className="panel">
            <div className="ai-hub-filter-row" style={{ marginBottom: 10 }}>
              <FilterCombobox
                variant="filter"
                value={auditChannel}
                options={CHANNEL_OPTIONS}
                onChange={(val) => {
                  setAuditChannel(val);
                  setAuditPage(0);
                }}
                placeholder="调用通道"
              />
              <FilterCombobox
                variant="filter"
                value={auditStatus}
                options={AUDIT_STATUS_OPTIONS}
                onChange={(val) => {
                  setAuditStatus(val);
                  setAuditPage(0);
                }}
                placeholder="结果状态"
              />
              <FilterCombobox
                variant="filter"
                value={auditToolFilter}
                options={auditToolOptions}
                onChange={(val) => {
                  setAuditToolFilter(val);
                  setAuditPage(0);
                }}
                placeholder="按工具名筛选"
              />
              <input
                type="text"
                className="ai-hub-search-input"
                placeholder="检索摘要 / 入参 / IP…"
                value={auditKeyword}
                onChange={(e) => {
                  setAuditKeyword(e.target.value);
                  setAuditPage(0);
                }}
              />
              <button
                type="button"
                className="ai-hub-btn-secondary"
                onClick={() => {
                  setAuditChannel("");
                  setAuditStatus("");
                  setAuditToolFilter("");
                  setAuditKeyword("");
                  setAuditPage(0);
                }}
              >
                重置筛选
              </button>
            </div>

            {!selectedAudit && (
              <DetailHint message="点击审计表格任意一行，右侧会展开完整入参 JSON、执行摘要与来源详情。" />
            )}

            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>ID</th>
                    <th>时间</th>
                    <th>通道</th>
                    <th>工具名</th>
                    <th>结果状态</th>
                    <th>耗时</th>
                    <th>客户端 IP</th>
                    <th>结果摘要</th>
                  </tr>
                </thead>
                <tbody>
                  {auditItems.map((row) => (
                    <tr
                      key={row.id}
                      className={selectedAudit?.id === row.id ? "selected" : ""}
                      onClick={() => setSelectedAudit(row)}
                      style={{ cursor: "pointer" }}
                    >
                      <td className="mono">#{row.id}</td>
                      <td>
                        <TimeCell value={row.createdAt} />
                      </td>
                      <td>
                        <span className="ai-channel-pill">{row.channelType}</span>
                      </td>
                      <td className="mono">{row.toolName}</td>
                      <td>
                        <span
                          className={`ai-audit-pill ${
                            row.resultStatus === "SUCCESS"
                              ? "tone-success"
                              : row.resultStatus === "DENIED"
                                ? "tone-denied"
                                : "tone-error"
                          }`}
                        >
                          {row.resultStatus}
                        </span>
                      </td>
                      <td className="mono">{row.elapsedMs ?? 0} ms</td>
                      <td className="mono">{row.clientIp || "-"}</td>
                      <td style={{ maxWidth: 340, wordBreak: "break-word" }}>
                        {row.resultSummary || "-"}
                      </td>
                    </tr>
                  ))}
                  {auditItems.length === 0 && (
                    <tr>
                      <td colSpan={8} style={{ textAlign: "center", padding: 24, color: "#5f7285" }}>
                        暂无 AI 工具调用审计记录，可在「在线试跑台」或通过 MCP / CLI 发起首次调用。
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>

            <div
              style={{
                display: "flex",
                justifyContent: "space-between",
                alignItems: "center",
                marginTop: 10,
                fontSize: 12.5,
                color: "#5f7285",
              }}
            >
              <span>
                共 {auditTotal} 条记录 · 第 {auditPage + 1} / {auditTotalPages} 页
              </span>
              <div className="ai-hub-btn-row">
                <button
                  type="button"
                  className="ai-hub-btn-secondary"
                  disabled={auditPage <= 0}
                  onClick={() => setAuditPage((p) => Math.max(0, p - 1))}
                >
                  上一页
                </button>
                <button
                  type="button"
                  className="ai-hub-btn-secondary"
                  disabled={auditPage + 1 >= auditTotalPages}
                  onClick={() => setAuditPage((p) => p + 1)}
                >
                  下一页
                </button>
              </div>
            </div>
          </div>

          {selectedAudit && (
            <div className="panel detail-panel">
              <div className="panel-header">
                <div>
                  <h3>AI 审计详情 #{selectedAudit.id}</h3>
                  <p className="panel-subtitle">
                    {selectedAudit.channelType} · {selectedAudit.toolName}
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost panel-close"
                  onClick={() => setSelectedAudit(null)}
                >
                  关闭
                </button>
              </div>
              <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
                <div className="ai-hub-endpoint-line">
                  <span>状态 / 耗时 / 来源 IP</span>
                  <code>
                    {selectedAudit.resultStatus} · {selectedAudit.elapsedMs ?? 0}ms ·{" "}
                    {selectedAudit.clientIp || "-"}
                  </code>
                </div>
                <div>
                  <div style={{ fontSize: 12, fontWeight: 700, color: "#102a43", marginBottom: 4 }}>
                    结果摘要
                  </div>
                  <div
                    style={{
                      padding: "8px 10px",
                      borderRadius: 7,
                      background: "#f8fafc",
                      border: "1px solid #e2e8f0",
                      fontSize: 12.5,
                      color: "#1e293b",
                      wordBreak: "break-word",
                    }}
                  >
                    {selectedAudit.resultSummary || "-"}
                  </div>
                </div>
                <div>
                  <div style={{ fontSize: 12, fontWeight: 700, color: "#102a43", marginBottom: 4 }}>
                    调用入参 JSON
                  </div>
                  <pre className="ai-hub-result-box">{selectedAudit.argumentsJson || "{}"}</pre>
                </div>
              </div>
            </div>
          )}
        </section>
      )}

      {/* Tab 3: JSON 演练剧本 + AI Markdown 诊断包 */}
      {mainTab === "playbook" && (
        <section className="ai-hub-playbook-grid" data-guide="ai-hub-playbook">
          <div className="ai-hub-card">
            <div className="ai-hub-card-head">
              <div>
                <h3 className="ai-hub-card-title">通用 JSON 演练剧本（导入 / 导出 / 一键编排）</h3>
                <p className="ai-hub-card-desc">
                  支持顺序串联最多 20 个原子工具 + 5 步 <code>finallySteps</code> 兜底清理，支持嵌套{" "}
                  <code>{"{{lastPackageNo}}"}</code> / <code>{"{{lastBillId}}"}</code> /{" "}
                  <code>{"{{lastQuoteId}}"}</code> / <code>saveAs</code> 与正负向 <code>assert</code> 断言。
                </p>
              </div>
            </div>

            <textarea
              className="ai-hub-textarea"
              style={{ minHeight: 260 }}
              value={playbookText}
              onChange={(e) => setPlaybookText(e.target.value)}
              spellCheck={false}
            />

            <div className="ai-hub-btn-row">
              <button
                type="button"
                className="ai-hub-btn-primary"
                disabled={playbookRunning}
                onClick={handleRunPlaybook}
              >
                {playbookRunning ? "剧本执行中…" : "一键运行 JSON 剧本"}
              </button>
              <button type="button" className="ai-hub-btn-secondary" onClick={handleExportPlaybook}>
                导出 JSON 剧本
              </button>
              <button
                type="button"
                className="ai-hub-btn-secondary"
                onClick={() => playbookFileInputRef.current?.click()}
              >
                导入 JSON 文件
              </button>
              <input
                ref={playbookFileInputRef}
                type="file"
                accept=".json,application/json"
                style={{ display: "none" }}
                onChange={handleImportPlaybookFile}
              />
            </div>

            {playbookResult && (
              <div className="ai-hub-step-list">
                <div style={{ fontSize: 12.5, fontWeight: 700, color: "#102a43" }}>
                  执行结果：{playbookResult.name}（{playbookResult.executedSteps}/
                  {playbookResult.totalSteps} 步{playbookResult.ok ? " · 全部成功" : " · 存在失败"}）
                </div>
                {playbookResult.contextVariables?.lastPackageNo && typeof onOpenBill === "function" && (
                  <div className="ai-hub-btn-row">
                    <button
                      type="button"
                      className="ai-hub-btn-secondary"
                      onClick={() =>
                        onOpenBill({ packageNo: playbookResult.contextVariables.lastPackageNo })
                      }
                    >
                      在票据查询中打开产出票据（{playbookResult.contextVariables.lastPackageNo}）
                    </button>
                  </div>
                )}
                {(playbookResult.steps || []).map((st) => (
                  <div key={st.stepIndex} className={`ai-hub-step-card ${st.ok ? "ok" : "fail"}`}>
                    <div className="ai-hub-tool-head">
                      <strong>
                        步骤 {st.stepIndex}：{st.label}
                      </strong>
                      <span className={`ai-audit-pill ${st.ok ? "tone-success" : "tone-error"}`}>
                        {st.ok ? `成功 · ${st.elapsedMs}ms` : st.errorCode || "失败"}
                      </span>
                    </div>
                    <div style={{ fontSize: 12, color: "#475569" }}>
                      <code>{st.tool}</code> — {st.summary || st.errorMessage}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>

          <div className="ai-hub-card">
            <div className="ai-hub-card-head">
              <div>
                <h3 className="ai-hub-card-title">纯聊天网页 AI 诊断包生成器（Markdown）</h3>
                <p className="ai-hub-card-desc">
                  在无法接入 MCP 的公司内部纯聊天网页里，输入任意 33 位 MsgId、30 位票据包号或报文主键，一键打包因果泳道、协议失败、下行卡点与混沌命中为 Markdown 直接粘贴给 DeepSeek 排错。
                </p>
              </div>
            </div>

            <div className="ai-hub-filter-row">
              <input
                type="text"
                className="ai-hub-search-input"
                placeholder="输入 33 位 MsgId、30 位票据包号或报文数据库 ID…"
                value={diagTarget}
                onChange={(e) => setDiagTarget(e.target.value)}
              />
              <button
                type="button"
                className="ai-hub-btn-primary"
                disabled={diagLoading}
                onClick={handleGenerateDiagnostic}
              >
                {diagLoading ? "分析中…" : "生成 AI 诊断包"}
              </button>
            </div>

            {diagResult && (
              <>
                <div className="ai-hub-btn-row">
                  <button
                    type="button"
                    className="ai-hub-btn-primary"
                    onClick={() => handleCopy(diagResult.markdown || "", "AI Markdown 诊断包")}
                  >
                    复制 AI 诊断包 (Markdown)
                  </button>
                  <span style={{ fontSize: 12, color: "#5f7285" }}>
                    解析方式：{diagResult.resolvedBy} · 营业日：{diagResult.businessDate}
                  </span>
                </div>
                <pre className="ai-hub-result-box" style={{ maxHeight: 420 }}>
                  {diagResult.markdown}
                </pre>
              </>
            )}
          </div>
        </section>
      )}

      {/* 文本 / Schema / SKILL.md 预览弹窗 */}
      {previewModal && (
        <div
          className="ai-hub-preview-modal"
          role="dialog"
          aria-modal="true"
          onClick={() => setPreviewModal(null)}
        >
          <div className="ai-hub-preview-dialog" onClick={(e) => e.stopPropagation()}>
            <div className="ai-hub-preview-head">
              <strong>{previewModal.title}</strong>
              <div className="ai-hub-btn-row">
                <button
                  type="button"
                  className="ai-hub-btn-secondary"
                  onClick={() => handleCopy(previewModal.content, previewModal.title)}
                >
                  复制全文
                </button>
                <button
                  type="button"
                  className="ghost"
                  onClick={() => setPreviewModal(null)}
                >
                  关闭
                </button>
              </div>
            </div>
            <pre className="ai-hub-preview-body">{previewModal.content}</pre>
          </div>
        </div>
      )}
    </div>
  );
}
