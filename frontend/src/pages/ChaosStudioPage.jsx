import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { FilterCombobox } from "../components/FilterCombobox";
import { TtlCountdown } from "../components/LiveTimers";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { MessageTraceSwimlaneModal } from "../components/MessageTraceSwimlaneModal";
import { TimeCell } from "../components/TimeCell";
import {
  ALL_FAULT_FILTER_OPTIONS,
  CHAOS_CATEGORIES,
  CHAOS_MESSAGE_TAGS,
  DIRECTION_OPTIONS,
  GHOST_STATUS_OPTIONS,
  HTTP_FAIL_STATUS_OPTIONS,
  REJECT_MODE_OPTIONS,
  RULE_STATUS_META,
  STATUS_FILTER_OPTIONS,
  STRIKE_TYPE_OPTIONS,
  TTL_QUICK_VALUES,
  buildConfigForFault,
  buildHumanSummary,
  describeFaultAction,
  describeTargetScope,
  findScenarioByFaultType,
  formatDurationHuman,
  formatRemaining,
  loadSavedChaosScope,
  matchesScenarioQuery,
  mergeScenariosWithPresets,
  normalizeUiConfig,
  parseMessageTagsFromPattern,
  saveChaosScope,
  toggleMessageTag,
} from "../constants/chaosScenarios";
import { fetchJson as apiFetchJson } from "../api/client";
import { copyTextSafe } from "../utils/clipboard";
import "../styles/chaosStudio.css";

function fetchJson(url, options = {}) {
  return apiFetchJson(url, { includeCode: true, ...options });
}

export function ChaosStudioPage({
  refreshTick = 0,
  onOpenMessage,
  onOpenBill,
  onChaosChanged,
  showNotice,
}) {
  const [overview, setOverview] = useState(null);
  const [channels, setChannels] = useState([]);
  const [workstations, setWorkstations] = useState([]);
  const [optionsLoaded, setOptionsLoaded] = useState(false);

  // 顶层视图：launchpad（演练剧本大厅） | monitor（运行监控与审计）
  const [workspaceView, setWorkspaceView] = useState("launchpad");
  const [monitorTab, setMonitorTab] = useState("rules");

  // 步骤 1：常驻靶标状态（持久化于 localStorage）
  const initialSavedScope = useMemo(() => loadSavedChaosScope(), []);
  const [scopeMode, setScopeMode] = useState(
    initialSavedScope?.scopeMode || "workstation",
  );
  const [stickyWorkstationId, setStickyWorkstationId] = useState(
    initialSavedScope?.targetWorkstationId || "",
  );
  const [stickyChannelCode, setStickyChannelCode] = useState(
    initialSavedScope?.targetChannelCode || "",
  );
  const [stickyPackageNo, setStickyPackageNo] = useState(
    initialSavedScope?.targetPackageNo || "",
  );
  const [scopeAttention, setScopeAttention] = useState(false);
  const scopeBarRef = useRef(null);

  // 步骤 2：剧本大厅筛选与搜索
  const [selectedCategory, setSelectedCategory] = useState("ALL");
  const [searchKeyword, setSearchKeyword] = useState("");
  const [quickLaunchingCode, setQuickLaunchingCode] = useState("");
  const [controlBusy, setControlBusy] = useState(false);

  // 渐进披露微调抽屉状态
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [drawerScenario, setDrawerScenario] = useState(null);
  const [drawerIntensity, setDrawerIntensity] = useState("standard");
  const [drawerPattern, setDrawerPattern] = useState("*");
  const [drawerTtl, setDrawerTtl] = useState(300);
  const [drawerMaxHits, setDrawerMaxHits] = useState(10);
  const [drawerRuleName, setDrawerRuleName] = useState("");
  const [drawerRemark, setDrawerRemark] = useState("");
  const [drawerConfig, setDrawerConfig] = useState({});
  const [drawerChannelCode, setDrawerChannelCode] = useState("");
  const [drawerWorkstationId, setDrawerWorkstationId] = useState("");
  const [drawerPackageNo, setDrawerPackageNo] = useState("");
  const [drawerAdvancedOpen, setDrawerAdvancedOpen] = useState(false);
  const [drawerSubmitting, setDrawerSubmitting] = useState(false);
  const [drawerFormError, setDrawerFormError] = useState("");

  // 实时活跃规则条（独立拉取 ACTIVE 规则，不受台账筛选影响）
  const [liveActiveRules, setLiveActiveRules] = useState([]);
  const [liveFetchedAt, setLiveFetchedAt] = useState(Date.now());

  // 规则台账分页状态
  const [rules, setRules] = useState([]);
  const [rulesTotal, setRulesTotal] = useState(0);
  const [rulesPage, setRulesPage] = useState(0);
  const [rulesFetchedAt, setRulesFetchedAt] = useState(Date.now());
  const [ruleFilters, setRuleFilters] = useState({
    ruleStatus: "",
    direction: "",
    faultType: "",
    targetChannelCode: "",
  });
  const [debouncedRuleChannel, setDebouncedRuleChannel] = useState("");

  // 命中审计事件流状态
  const [events, setEvents] = useState([]);
  const [eventsTotal, setEventsTotal] = useState(0);
  const [eventsPage, setEventsPage] = useState(0);
  const [eventFilters, setEventFilters] = useState({
    ruleId: "",
    direction: "",
    faultType: "",
    packageNo: "",
  });
  const [debouncedEventPackageNo, setDebouncedEventPackageNo] = useState("");
  const overviewBootedRef = useRef(false);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedRuleChannel(ruleFilters.targetChannelCode);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [ruleFilters.targetChannelCode]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedEventPackageNo(eventFilters.packageNo);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [eventFilters.packageNo]);

  // 报文详情抽屉与因果泳道弹窗
  const [msgDrawerId, setMsgDrawerId] = useState(null);
  const [msgDrawerDetail, setMsgDrawerDetail] = useState(null);
  const [msgDrawerLoading, setMsgDrawerLoading] = useState(false);
  const [msgDrawerError, setMsgDrawerError] = useState("");
  const [traceMsgId, setTraceMsgId] = useState(null);

  // ESC 关闭微调抽屉
  useEffect(() => {
    if (!drawerOpen) return undefined;
    const onKeyDown = (e) => {
      if (e.key === "Escape") {
        setDrawerOpen(false);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [drawerOpen]);

  // 持久化当前常驻靶标
  useEffect(() => {
    if (!optionsLoaded) return;
    saveChaosScope({
      scopeMode,
      targetWorkstationId: stickyWorkstationId,
      targetChannelCode: stickyChannelCode,
      targetPackageNo: stickyPackageNo,
    });
  }, [
    optionsLoaded,
    scopeMode,
    stickyWorkstationId,
    stickyChannelCode,
    stickyPackageNo,
  ]);

  const loadOptions = useCallback(async () => {
    try {
      const data = await fetchJson("/api/chaos/options");
      const nextChannels = Array.isArray(data?.channels) ? data.channels : [];
      const nextWorkstations = Array.isArray(data?.workstations)
        ? data.workstations
        : [];
      setChannels(nextChannels);
      setWorkstations(nextWorkstations);
      if (data?.overview) {
        setOverview(data.overview);
      }

      // 校验已保存靶标是否依然有效，或根据可用候选给出最顺手的默认模式
      setStickyWorkstationId((prev) => {
        if (prev && nextWorkstations.some((w) => String(w.id) === String(prev))) {
          return prev;
        }
        return "";
      });
      setStickyChannelCode((prev) => {
        if (prev && nextChannels.some((c) => c.channelCode === prev)) {
          return prev;
        }
        return "";
      });
      if (!initialSavedScope && nextWorkstations.length === 0 && nextChannels.length > 0) {
        setScopeMode("channel");
      }
      setOptionsLoaded(true);
    } catch (err) {
      showNotice?.(err.message || "加载混沌工程基础选项失败", { pageId: "chaos-studio", tone: "error" });
    }
  }, [initialSavedScope, showNotice]);

  const loadLiveActiveRules = useCallback(async () => {
    try {
      const data = await fetchJson("/api/chaos/rules?ruleStatus=ACTIVE&page=0&size=10");
      setLiveActiveRules(Array.isArray(data?.items) ? data.items : []);
      setLiveFetchedAt(Date.now());
    } catch {
      // 忽略轻量活跃条静默刷新异常，由主列表提示兜底
    }
  }, []);

  const loadRules = useCallback(async () => {
    try {
      const params = new URLSearchParams();
      params.set("page", String(rulesPage));
      params.set("size", "15");
      if (ruleFilters.ruleStatus) params.set("ruleStatus", ruleFilters.ruleStatus);
      if (ruleFilters.direction) params.set("direction", ruleFilters.direction);
      if (ruleFilters.faultType) params.set("faultType", ruleFilters.faultType);
      if (debouncedRuleChannel.trim()) {
        params.set("targetChannelCode", debouncedRuleChannel.trim());
      }
      // 首屏 /api/chaos/options 已携带 overview，避免首次挂载重复请求 /api/chaos/overview
      const shouldFetchOverview = overviewBootedRef.current;
      overviewBootedRef.current = true;
      if (shouldFetchOverview) {
        const [rulesData, ov] = await Promise.all([
          fetchJson(`/api/chaos/rules?${params.toString()}`),
          fetchJson("/api/chaos/overview"),
        ]);
        setRules(Array.isArray(rulesData?.items) ? rulesData.items : []);
        setRulesTotal(Number(rulesData?.total ?? 0));
        setRulesFetchedAt(Date.now());
        setOverview(ov);
      } else {
        const rulesData = await fetchJson(`/api/chaos/rules?${params.toString()}`);
        setRules(Array.isArray(rulesData?.items) ? rulesData.items : []);
        setRulesTotal(Number(rulesData?.total ?? 0));
        setRulesFetchedAt(Date.now());
      }
    } catch (err) {
      showNotice?.(err.message || "加载混沌规则失败", { pageId: "chaos-studio", tone: "error" });
    }
  }, [
    rulesPage,
    ruleFilters.ruleStatus,
    ruleFilters.direction,
    ruleFilters.faultType,
    debouncedRuleChannel,
    showNotice,
  ]);

  const loadEvents = useCallback(async () => {
    try {
      const params = new URLSearchParams();
      params.set("page", String(eventsPage));
      params.set("size", "20");
      if (eventFilters.ruleId) params.set("ruleId", String(eventFilters.ruleId));
      if (eventFilters.direction) params.set("direction", eventFilters.direction);
      if (eventFilters.faultType) params.set("faultType", eventFilters.faultType);
      if (debouncedEventPackageNo.trim()) {
        params.set("packageNo", debouncedEventPackageNo.trim());
      }
      const data = await fetchJson(`/api/chaos/events?${params.toString()}`);
      setEvents(Array.isArray(data?.items) ? data.items : []);
      setEventsTotal(Number(data?.total ?? 0));
    } catch (err) {
      showNotice?.(err.message || "加载混沌命中事件失败", { pageId: "chaos-studio", tone: "error" });
    }
  }, [
    eventsPage,
    eventFilters.ruleId,
    eventFilters.direction,
    eventFilters.faultType,
    debouncedEventPackageNo,
    showNotice,
  ]);

  useEffect(() => {
    loadOptions();
  }, [loadOptions]);

  useEffect(() => {
    loadRules();
    loadLiveActiveRules();
  }, [loadRules, loadLiveActiveRules, refreshTick]);

  useEffect(() => {
    loadEvents();
  }, [loadEvents, refreshTick]);

  const scenarios = useMemo(
    () => mergeScenariosWithPresets(overview?.presets),
    [overview?.presets],
  );

  const channelOptions = useMemo(
    () =>
      channels.map((ch) => ({
        value: ch.channelCode,
        primary: `${ch.channelName || ch.channelCode} (${ch.channelCode})`,
        secondary: ch.internal ? "内部虚拟渠道" : "外部联调渠道",
      })),
    [channels],
  );

  const externalChannels = useMemo(
    () => channels.filter((ch) => !ch.internal),
    [channels],
  );

  const workstationOptions = useMemo(
    () =>
      workstations.map((ws) => ({
        value: String(ws.id),
        primary: `${ws.devName} (#${ws.id})`,
        secondary: `${ws.workstationIp || "任意IP"} · 渠道 ${ws.channelCode || "*"} · ${ws.callbackUrl || "-"}`,
      })),
    [workstations],
  );

  // 根据常驻靶标栏当前模式计算生效作用域
  const stickyEffectiveScope = useMemo(() => {
    if (scopeMode === "workstation") {
      return {
        targetWorkstationId: stickyWorkstationId || "",
        targetChannelCode: "",
        targetPackageNo: "",
      };
    }
    if (scopeMode === "channel") {
      return {
        targetWorkstationId: "",
        targetChannelCode: stickyChannelCode.trim(),
        targetPackageNo: "",
      };
    }
    return {
      targetWorkstationId: "",
      targetChannelCode: "",
      targetPackageNo: stickyPackageNo.trim(),
    };
  }, [scopeMode, stickyWorkstationId, stickyChannelCode, stickyPackageNo]);

  const stickyScopeInfo = useMemo(
    () =>
      describeTargetScope({
        ...stickyEffectiveScope,
        workstations,
        channels,
      }),
    [stickyEffectiveScope, workstations, channels],
  );

  const drawerScopeInfo = useMemo(
    () =>
      describeTargetScope({
        targetWorkstationId: drawerWorkstationId,
        targetChannelCode: drawerChannelCode,
        targetPackageNo: drawerPackageNo,
        workstations,
        channels,
      }),
    [drawerWorkstationId, drawerChannelCode, drawerPackageNo, workstations, channels],
  );

  const categoryCounts = useMemo(() => {
    const counts = { ALL: scenarios.length };
    for (const sc of scenarios) {
      counts[sc.category] = (counts[sc.category] || 0) + 1;
    }
    return counts;
  }, [scenarios]);

  const filteredScenarios = useMemo(
    () =>
      scenarios.filter((sc) =>
        matchesScenarioQuery(sc, selectedCategory, searchKeyword),
      ),
    [scenarios, selectedCategory, searchKeyword],
  );

  const activeFaultSet = useMemo(
    () => new Set(liveActiveRules.map((r) => r.faultType)),
    [liveActiveRules],
  );

  const promptLockTarget = () => {
    setScopeAttention(true);
    window.setTimeout(() => setScopeAttention(false), 1800);
    scopeBarRef.current?.scrollIntoView?.({ behavior: "smooth", block: "nearest" });
    showNotice?.(
      "请先在顶部「步骤 1 · 锁定演练靶标」选择工作站、渠道或填写票据包号",
      { pageId: "chaos-studio", tone: "warn" },
    );
  };

  // 零填表一键注入
  const handleQuickLaunch = async (scenario) => {
    if (!stickyScopeInfo.ready) {
      promptLockTarget();
      return;
    }
    setQuickLaunchingCode(scenario.presetCode);
    try {
      const stdConfig = scenario.intensities.standard.config;
      const payload = {
        ruleName: null,
        direction: scenario.direction,
        faultType: scenario.faultType,
        targetChannelCode: stickyEffectiveScope.targetChannelCode || null,
        targetWorkstationId: stickyEffectiveScope.targetWorkstationId
          ? Number(stickyEffectiveScope.targetWorkstationId)
          : null,
        targetPackageNo: stickyEffectiveScope.targetPackageNo || null,
        messageCodePattern: scenario.defaultPattern || "*",
        config: buildConfigForFault(scenario.faultType, stdConfig),
        ttlSeconds: Number(scenario.defaultTtl || 300),
        maxHits: Number(scenario.defaultMaxHits || 10),
        triggerSource: "WEB_UI",
        remark: scenario.goal,
      };
      const created = await fetchJson("/api/chaos/rules", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      showNotice?.(
        `🔥 已一键激活 #${created.id}「${created.ruleName}」→ ${stickyScopeInfo.shortLabel}（${formatDurationHuman(created.ttlSeconds)}后自动熔断）`,
        { pageId: "chaos-studio", tone: "success" },
      );
      setRulesPage(0);
      await Promise.all([loadRules(), loadLiveActiveRules()]);
      onChaosChanged?.();
    } catch (err) {
      showNotice?.(err.message || "一键激活混沌规则失败", { pageId: "chaos-studio", tone: "error" });
    } finally {
      setQuickLaunchingCode("");
    }
  };

  // 打开微调抽屉（可来自剧本卡或已有规则的「再演练」）
  const openTweakDrawer = (scenario, presetOverrides = null) => {
    const std = scenario.intensities.standard;
    setDrawerScenario(scenario);
    setDrawerIntensity(presetOverrides ? "custom" : "standard");
    setDrawerPattern(presetOverrides?.messageCodePattern || scenario.defaultPattern || "*");
    setDrawerTtl(Number(presetOverrides?.ttlSeconds ?? scenario.defaultTtl ?? 300));
    setDrawerMaxHits(Number(presetOverrides?.maxHits ?? scenario.defaultMaxHits ?? 10));
    setDrawerRuleName(presetOverrides?.ruleName || "");
    setDrawerRemark(presetOverrides?.remark ?? scenario.goal ?? "");
    setDrawerConfig(
      normalizeUiConfig(
        scenario.faultType,
        presetOverrides?.config || std.config,
      ),
    );
    setDrawerWorkstationId(
      presetOverrides?.targetWorkstationId != null
        ? String(presetOverrides.targetWorkstationId)
        : stickyEffectiveScope.targetWorkstationId,
    );
    setDrawerChannelCode(
      presetOverrides?.targetChannelCode != null
        ? String(presetOverrides.targetChannelCode)
        : stickyEffectiveScope.targetChannelCode,
    );
    setDrawerPackageNo(
      presetOverrides?.targetPackageNo != null
        ? String(presetOverrides.targetPackageNo)
        : stickyEffectiveScope.targetPackageNo,
    );
    setDrawerAdvancedOpen(Boolean(presetOverrides));
    setDrawerFormError("");
    setDrawerOpen(true);
  };

  const handleDrawerIntensitySelect = (levelKey) => {
    if (!drawerScenario) return;
    const tier = drawerScenario.intensities?.[levelKey];
    if (!tier) return;
    setDrawerIntensity(levelKey);
    setDrawerConfig(normalizeUiConfig(drawerScenario.faultType, tier.config));
  };

  const handleDrawerMsgTagClick = (clickedPattern) => {
    const nextPattern = toggleMessageTag(drawerPattern, clickedPattern);
    setDrawerPattern(nextPattern);
    if (drawerScenario?.faultType === "REORDER") {
      setDrawerConfig((prev) => ({
        ...prev,
        holdMessageCodes: nextPattern === "*" ? "CIM.004.*" : nextPattern,
      }));
    }
  };

  const updateDrawerConfigField = (key, value) => {
    setDrawerIntensity("custom");
    setDrawerConfig((prev) => ({ ...prev, [key]: value }));
  };

  const handleDrawerSubmit = async (e) => {
    e.preventDefault();
    if (!drawerScenario) return;
    setDrawerFormError("");
    if (!drawerScopeInfo.ready) {
      setDrawerAdvancedOpen(true);
      setDrawerFormError(
        "共享环境安全护栏：请先在页面顶部锁定靶标，或在下方「高级专家参数」中至少指定一项渠道、工作站或票据包号。",
      );
      return;
    }
    setDrawerSubmitting(true);
    try {
      const payload = {
        ruleName: drawerRuleName.trim() || null,
        direction: drawerScenario.direction,
        faultType: drawerScenario.faultType,
        targetChannelCode: drawerChannelCode.trim() || null,
        targetWorkstationId: drawerWorkstationId ? Number(drawerWorkstationId) : null,
        targetPackageNo: drawerPackageNo.trim() || null,
        messageCodePattern: drawerPattern.trim() || "*",
        config: buildConfigForFault(drawerScenario.faultType, drawerConfig),
        ttlSeconds: Number(drawerTtl),
        maxHits: Number(drawerMaxHits),
        triggerSource: "WEB_UI",
        remark: drawerRemark.trim() || null,
      };
      const created = await fetchJson("/api/chaos/rules", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      showNotice?.(
        `🔥 混沌规则 #${created.id}「${created.ruleName}」已激活（${formatDurationHuman(created.ttlSeconds)}后自动熔断）`,
        { pageId: "chaos-studio", tone: "success" },
      );
      setDrawerOpen(false);
      setRulesPage(0);
      await Promise.all([loadRules(), loadLiveActiveRules()]);
      onChaosChanged?.();
    } catch (err) {
      setDrawerFormError(err.message || "激活混沌规则失败");
      showNotice?.(err.message || "激活混沌规则失败", { pageId: "chaos-studio", tone: "error" });
    } finally {
      setDrawerSubmitting(false);
    }
  };

  const handleDisableRule = async (rule) => {
    try {
      await fetchJson(`/api/chaos/rules/${rule.id}/disable`, { method: "POST" });
      showNotice?.(`已停用混沌规则 #${rule.id}「${rule.ruleName}」`, { pageId: "chaos-studio", tone: "success" });
      await Promise.all([loadRules(), loadLiveActiveRules()]);
      onChaosChanged?.();
    } catch (err) {
      showNotice?.(err.message || "停用规则失败", { pageId: "chaos-studio", tone: "error" });
    }
  };

  const handleEmergencyStop = async () => {
    setControlBusy(true);
    try {
      const res = await fetchJson("/api/chaos/emergency-stop", { method: "POST" });
      showNotice?.(res?.message || "已紧急熔断全部活跃混沌规则", { pageId: "chaos-studio", tone: "success" });
      await Promise.all([loadRules(), loadLiveActiveRules()]);
      onChaosChanged?.();
    } catch (err) {
      showNotice?.(err.message || "紧急熔断失败", { pageId: "chaos-studio", tone: "error" });
    } finally {
      setControlBusy(false);
    }
  };

  const handleToggleGlobal = async () => {
    setControlBusy(true);
    try {
      const nextEnabled = !(overview?.globalEnabled ?? true);
      const res = await fetchJson("/api/chaos/global-enabled", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ enabled: nextEnabled }),
      });
      setOverview(res);
      showNotice?.(
        nextEnabled ? "全局混沌注入开关已开启" : "全局混沌注入开关已暂停（所有规则临时旁路）",
        { pageId: "chaos-studio", tone: nextEnabled ? "success" : "warn" },
      );
      onChaosChanged?.();
    } catch (err) {
      showNotice?.(err.message || "切换总开关失败", { pageId: "chaos-studio", tone: "error" });
    } finally {
      setControlBusy(false);
    }
  };

  const openEventMessageDrawer = async (messageInstanceId) => {
    if (!messageInstanceId) return;
    setMsgDrawerId(messageInstanceId);
    setMsgDrawerLoading(true);
    setMsgDrawerError("");
    setMsgDrawerDetail(null);
    try {
      const detail = await fetchJson(`/api/messages/${messageInstanceId}`);
      setMsgDrawerDetail(detail);
    } catch (err) {
      setMsgDrawerError(err.message || "加载报文详情失败");
    } finally {
      setMsgDrawerLoading(false);
    }
  };

  const activeRuleCount = Number(overview?.activeRuleCount ?? 0);
  const globalEnabled = overview?.globalEnabled ?? true;
  const activeDrawerTags = useMemo(
    () => parseMessageTagsFromPattern(drawerPattern),
    [drawerPattern],
  );

  const drawerHumanPreview = useMemo(() => {
    if (!drawerScenario) return "";
    return buildHumanSummary({
      direction: drawerScenario.direction,
      faultType: drawerScenario.faultType,
      config: drawerConfig,
      messageCodePattern: drawerPattern,
      ttlSeconds: drawerTtl,
      maxHits: drawerMaxHits,
      targetLabel: drawerScopeInfo.shortLabel,
    });
  }, [
    drawerScenario,
    drawerConfig,
    drawerPattern,
    drawerTtl,
    drawerMaxHits,
    drawerScopeInfo.shortLabel,
  ]);

  return (
    <section className="cs-page">
      {/* 1. 紧凑总控态势顶栏 */}
      <div className="cs-hero-bar">
        <div className="cs-hero-left">
          <div className="cs-hero-title-row">
            <h2 className="cs-hero-title">
              <span>🌪️ CPES 混沌故障注入台</span>
            </h2>
            <div className="cs-mode-switch" role="tablist" aria-label="混沌工作台视图切换">
              <button
                type="button"
                role="tab"
                aria-selected={workspaceView === "launchpad"}
                className={`cs-mode-btn${workspaceView === "launchpad" ? " is-active" : ""}`}
                onClick={() => setWorkspaceView("launchpad")}
              >
                演练剧本大厅
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={workspaceView === "monitor"}
                className={`cs-mode-btn${workspaceView === "monitor" ? " is-active" : ""}`}
                onClick={() => setWorkspaceView("monitor")}
              >
                运行监控与审计
                {activeRuleCount > 0 && (
                  <span className="cs-mode-count">{activeRuleCount}</span>
                )}
              </button>
            </div>
          </div>
          <p className="cs-hero-sub">
            先锁靶标、再点剧本即可零填表直发；全程受作用域隔离、TTL 倒计时（30~1800s）、命中上限与一键熔断五重护栏保护
          </p>
        </div>

        <div className="cs-hero-controls">
          <div className="cs-kpi-strip">
            <span className={`cs-kpi-chip${activeRuleCount > 0 ? " is-danger" : ""}`}>
              活跃规则 <strong>{activeRuleCount}</strong>
            </span>
            <span className="cs-kpi-chip">
              近 1 小时命中 <strong>{overview?.hitsLastHour ?? 0}</strong>
            </span>
            <span className="cs-kpi-chip">
              累计命中 <strong>{overview?.totalHits ?? 0}</strong>
            </span>
          </div>
          <button
            type="button"
            className={`cs-switch-btn ${globalEnabled ? "is-on" : "is-off"}`}
            disabled={controlBusy}
            onClick={handleToggleGlobal}
            data-guide="chaos-global-switch"
          >
            {globalEnabled ? "● 引擎已启用" : "○ 引擎已暂停"}
          </button>
          <button
            type="button"
            className="cs-kill-btn"
            disabled={controlBusy || activeRuleCount === 0}
            onClick={handleEmergencyStop}
            data-guide="chaos-emergency-stop"
          >
            ⚡ 一键全部熔断
          </button>
        </div>
      </div>

      {/* 2. 活跃演练吸顶悬浮条（在剧本大厅也能随时看倒计时和一键停用） */}
      {liveActiveRules.length > 0 && workspaceView === "launchpad" && (
        <div className="cs-live-strip" role="status">
          <div className="cs-live-strip-main">
            <span className="cs-live-dot" aria-hidden="true" />
            <strong className="cs-live-strip-title">
              生效中（{liveActiveRules.length}）：
            </strong>
            <div className="cs-live-pills">
              {liveActiveRules.map((r) => {
                const scopeTag = r.targetWorkstationName
                  ? r.targetWorkstationName
                  : r.targetChannelCode
                    ? `渠道 ${r.targetChannelCode}`
                    : r.targetPackageNo
                      ? `票包 …${r.targetPackageNo.slice(-8)}`
                      : "已限定";
                return (
                  <span key={r.id} className="cs-live-pill">
                    <span>
                      #{r.id} {r.ruleName} · {scopeTag}
                    </span>
                    <span className="cs-live-pill-meta mono">
                      余{" "}
                      <TtlCountdown
                        baseSeconds={r.remainingSeconds}
                        fetchedAt={liveFetchedAt}
                        format={formatRemaining}
                      />{" "}
                      · {r.hitCount ?? 0}/{r.maxHits ?? 20}
                    </span>
                    <button
                      type="button"
                      className="cs-live-stop-btn"
                      onClick={() => handleDisableRule(r)}
                    >
                      停用
                    </button>
                  </span>
                );
              })}
            </div>
          </div>
          <button
            type="button"
            className="cs-live-more-link"
            onClick={() => {
              setWorkspaceView("monitor");
              setMonitorTab("rules");
            }}
          >
            查看全部与命中审计 →
          </button>
        </div>
      )}

      {/* ==================== 视图 1：演练剧本大厅 ==================== */}
      {workspaceView === "launchpad" ? (
        <div className="cs-launchpad" data-guide="chaos-create-form">
          {/* 步骤 1：常驻靶标锁定条 */}
          <div
            ref={scopeBarRef}
            className={`cs-target-bar tone-${stickyScopeInfo.tone}${
              scopeAttention ? " is-attention" : ""
            }`}
          >
            <div className="cs-target-top">
              <div className="cs-target-step-group">
                <span className="cs-step-badge">步骤 1 · 锁定演练靶标</span>
                <div className="cs-scope-mode-pills" role="radiogroup" aria-label="隔离靶标类型">
                  <button
                    type="button"
                    className={`cs-scope-mode-btn${scopeMode === "workstation" ? " is-active" : ""}`}
                    onClick={() => setScopeMode("workstation")}
                  >
                    🖥️ 本机工作站（推荐）
                  </button>
                  <button
                    type="button"
                    className={`cs-scope-mode-btn${scopeMode === "channel" ? " is-active" : ""}`}
                    onClick={() => setScopeMode("channel")}
                  >
                    🏦 外部联调渠道
                  </button>
                  <button
                    type="button"
                    className={`cs-scope-mode-btn${scopeMode === "package" ? " is-active" : ""}`}
                    onClick={() => setScopeMode("package")}
                  >
                    🎫 单张票据包（最精准）
                  </button>
                </div>
              </div>
              <span className={`cs-blast-pill tone-${stickyScopeInfo.tone}`}>
                {stickyScopeInfo.blastText}
              </span>
            </div>

            <div className="cs-target-picker-row">
              {scopeMode === "workstation" && (
                workstations.length === 0 ? (
                  <div className="cs-target-empty-hint">
                    <span>当前环境尚未登记开发者本机工作站，可直接切换按「外部联调渠道」或「单张票据包」隔离：</span>
                    <button
                      type="button"
                      className="cs-mini-btn"
                      onClick={() => setScopeMode("channel")}
                    >
                      切换至外部联调渠道 →
                    </button>
                  </div>
                ) : (
                  <div className="cs-target-selector-wrap">
                    {workstations.length <= 4 && (
                      <div className="cs-quick-target-chips">
                        {workstations.map((ws) => {
                          const selected = String(stickyWorkstationId) === String(ws.id);
                          return (
                            <button
                              key={ws.id}
                              type="button"
                              className={`cs-target-chip${selected ? " is-selected" : ""}`}
                              onClick={() =>
                                setStickyWorkstationId(selected ? "" : String(ws.id))
                              }
                            >
                              <span>🖥️ {ws.devName}</span>
                              <span className="cs-target-chip-sub mono">
                                {ws.workstationIp || ws.channelCode || `#${ws.id}`}
                              </span>
                            </button>
                          );
                        })}
                      </div>
                    )}
                    <div className="cs-target-combo">
                      <FilterCombobox
                        variant="dialog"
                        ariaLabel="选择开发者本机工作站"
                        includeEmpty
                        emptyLabel="请选择开发者本机工作站…"
                        value={stickyWorkstationId}
                        onChange={setStickyWorkstationId}
                        options={workstationOptions}
                      />
                    </div>
                  </div>
                )
              )}

              {scopeMode === "channel" && (
                <div className="cs-target-selector-wrap">
                  {externalChannels.length > 0 && externalChannels.length <= 4 && (
                    <div className="cs-quick-target-chips">
                      {externalChannels.map((ch) => {
                        const selected = stickyChannelCode === ch.channelCode;
                        return (
                          <button
                            key={ch.channelCode}
                            type="button"
                            className={`cs-target-chip${selected ? " is-selected" : ""}`}
                            onClick={() =>
                              setStickyChannelCode(selected ? "" : ch.channelCode)
                            }
                          >
                            <span>🏦 {ch.channelName || ch.channelCode}</span>
                            <span className="cs-target-chip-sub mono">
                              {ch.channelCode}
                            </span>
                          </button>
                        );
                      })}
                    </div>
                  )}
                  <div className="cs-target-combo">
                    <FilterCombobox
                      variant="dialog"
                      ariaLabel="选择目标渠道"
                      includeEmpty
                      emptyLabel="请选择 6 位已报备渠道…"
                      value={stickyChannelCode}
                      onChange={setStickyChannelCode}
                      options={channelOptions}
                    />
                  </div>
                </div>
              )}

              {scopeMode === "package" && (
                <div className="cs-target-pkg-wrap">
                  <input
                    id="cs-sticky-pkg"
                    type="text"
                    className="cs-target-pkg-input mono"
                    placeholder="粘贴 30 位票据包号（如 510000...），仅对该张票据及拆分子票触发故障"
                    value={stickyPackageNo}
                    onChange={(e) => setStickyPackageNo(e.target.value)}
                  />
                  {stickyPackageNo && (
                    <button
                      type="button"
                      className="cs-mini-btn"
                      onClick={() => setStickyPackageNo("")}
                    >
                      清空
                    </button>
                  )}
                </div>
              )}
            </div>
          </div>

          {/* 步骤 2：意图分类 + 搜索栏 */}
          <div className="cs-catalog-toolbar">
            <div className="cs-cat-strip" role="tablist" aria-label="故障意图分类">
              <span className="cs-step-label">步骤 2 · 选演练场景：</span>
              {CHAOS_CATEGORIES.map((cat) => {
                const active = selectedCategory === cat.id;
                const count = categoryCounts[cat.id] ?? 0;
                return (
                  <button
                    key={cat.id}
                    type="button"
                    role="tab"
                    aria-selected={active}
                    className={`cs-cat-pill${active ? " is-active" : ""}`}
                    onClick={() => setSelectedCategory(cat.id)}
                  >
                    {cat.dot && (
                      <span
                        className="cs-cat-dot"
                        style={{ backgroundColor: cat.dot }}
                        aria-hidden="true"
                      />
                    )}
                    <span>{cat.label}</span>
                    <span className="cs-cat-count">{count}</span>
                  </button>
                );
              })}
            </div>

            <div className="cs-search-wrap">
              <input
                id="cs-scenario-search"
                type="text"
                className="cs-search-input"
                placeholder="搜测试意图：防重、乱序、504、补单、踢线、PE000010..."
                value={searchKeyword}
                onChange={(e) => setSearchKeyword(e.target.value)}
              />
              {searchKeyword && (
                <button
                  type="button"
                  className="cs-search-clear"
                  aria-label="清空搜索"
                  onClick={() => setSearchKeyword("")}
                >
                  ✕
                </button>
              )}
            </div>
          </div>

          {/* 场景卡片网格 */}
          <div className="cs-sc-grid" data-guide="chaos-presets">
            {filteredScenarios.length === 0 ? (
              <div className="cs-sc-empty">
                <p>没有找到匹配的混沌演练场景，可清空关键词或切换分类查看全部 7 类故障。</p>
                <button
                  type="button"
                  className="cs-mini-btn"
                  onClick={() => {
                    setSelectedCategory("ALL");
                    setSearchKeyword("");
                  }}
                >
                  重置筛选
                </button>
              </div>
            ) : (
              filteredScenarios.map((sc) => {
                const isRunning = activeFaultSet.has(sc.faultType);
                const isBusy = quickLaunchingCode === sc.presetCode;
                return (
                  <article
                    key={sc.presetCode}
                    className={`cs-sc-card cat-${sc.category}${isRunning ? " is-running" : ""}`}
                  >
                    <div className="cs-sc-body">
                      <div className="cs-sc-head">
                        <div className="cs-sc-title-group">
                          <h3>{sc.name}</h3>
                          {isRunning && (
                            <span className="cs-pill tone-active">生效中</span>
                          )}
                        </div>
                        <span
                          className={`cs-pill ${
                            sc.direction === "INBOUND" ? "tone-in" : "tone-out"
                          }`}
                        >
                          {sc.direction === "INBOUND" ? "↑ 上行" : "↓ 下行"}
                        </span>
                      </div>

                      <p className="cs-sc-goal">🎯 {sc.goal}</p>

                      <div className="cs-sc-tags">
                        <span className="cs-sc-tag">{sc.summaryTag}</span>
                        <span className="cs-sc-tag mono">{sc.defaultPattern}</span>
                        <span className="cs-sc-tag">
                          {formatDurationHuman(sc.defaultTtl)} · 上限 {sc.defaultMaxHits} 次
                        </span>
                      </div>
                    </div>

                    <div className="cs-sc-actions">
                      <button
                        type="button"
                        className="cs-launch-btn"
                        disabled={Boolean(quickLaunchingCode)}
                        onClick={() => handleQuickLaunch(sc)}
                      >
                        {isBusy ? "正在激活…" : "⚡ 一键注入"}
                      </button>
                      <button
                        type="button"
                        className="cs-tweak-btn"
                        onClick={() => openTweakDrawer(sc)}
                      >
                        ⚙ 微调参数
                      </button>
                    </div>
                  </article>
                );
              })
            )}
          </div>
        </div>
      ) : (
        /* ==================== 视图 2：完整宽屏运行监控与审计 ==================== */
        <div className="cs-card">
          <div className="cs-card-head">
            <div className="cs-tabs">
              <button
                type="button"
                className={`cs-tab-btn${monitorTab === "rules" ? " is-active" : ""}`}
                onClick={() => setMonitorTab("rules")}
              >
                混沌规则台账（{rulesTotal}）
              </button>
              <button
                type="button"
                className={`cs-tab-btn${monitorTab === "events" ? " is-active" : ""}`}
                onClick={() => setMonitorTab("events")}
              >
                命中审计流（{eventsTotal}）
              </button>
            </div>
            <button
              type="button"
              className="cs-primary-outline-btn"
              onClick={() => setWorkspaceView("launchpad")}
            >
              + 返回剧本大厅注入新故障
            </button>
          </div>

          {monitorTab === "rules" ? (
            <>
              <div className="cs-filter-row">
                <FilterCombobox
                  variant="filter"
                  compact
                  ariaLabel="按规则状态筛选"
                  includeEmpty
                  emptyLabel="全部状态"
                  value={ruleFilters.ruleStatus}
                  onChange={(v) => {
                    setRulesPage(0);
                    setRuleFilters((f) => ({ ...f, ruleStatus: v }));
                  }}
                  options={STATUS_FILTER_OPTIONS}
                />
                <FilterCombobox
                  variant="filter"
                  compact
                  ariaLabel="按拦截方向筛选"
                  includeEmpty
                  emptyLabel="全部方向"
                  value={ruleFilters.direction}
                  onChange={(v) => {
                    setRulesPage(0);
                    setRuleFilters((f) => ({ ...f, direction: v }));
                  }}
                  options={DIRECTION_OPTIONS}
                />
                <FilterCombobox
                  variant="filter"
                  compact
                  ariaLabel="按故障类型筛选"
                  includeEmpty
                  emptyLabel="全部故障类型"
                  value={ruleFilters.faultType}
                  onChange={(v) => {
                    setRulesPage(0);
                    setRuleFilters((f) => ({ ...f, faultType: v }));
                  }}
                  options={ALL_FAULT_FILTER_OPTIONS}
                />
                <input
                  type="text"
                  className="cs-filter-input mono"
                  placeholder="按 6 位渠道号筛选"
                  value={ruleFilters.targetChannelCode}
                  onChange={(e) => {
                    setRulesPage(0);
                    setRuleFilters((f) => ({ ...f, targetChannelCode: e.target.value }));
                  }}
                />
              </div>

              <div className="cs-table-wrap">
                <table className="cs-table">
                  <thead>
                    <tr>
                      <th>规则与生效动作</th>
                      <th>隔离靶标 / 报文模式</th>
                      <th>状态 / 剩余 TTL</th>
                      <th>命中进度</th>
                      <th>创建时间</th>
                      <th>操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rules.length === 0 ? (
                      <tr>
                        <td colSpan={6} className="empty">
                          暂无混沌故障规则，可返回「演练剧本大厅」一键发起安全演练
                        </td>
                      </tr>
                    ) : (
                      rules.map((r) => {
                        const statusMeta = RULE_STATUS_META[r.ruleStatus] || {
                          label: r.ruleStatus,
                          cls: "tone-disabled",
                        };
                        const hitPct = Math.min(
                          100,
                          Math.round(
                            (Number(r.hitCount || 0) /
                              Math.max(1, Number(r.maxHits || 1))) *
                              100,
                          ),
                        );
                        return (
                          <tr key={r.id}>
                            <td>
                              <div className="cs-cell-stack">
                                <strong>
                                  #{r.id} {r.ruleName}
                                </strong>
                                <div className="cs-inline-badges">
                                  <span
                                    className={`cs-pill ${
                                      r.direction === "INBOUND" ? "tone-in" : "tone-out"
                                    }`}
                                  >
                                    {r.direction === "INBOUND" ? "↑ 上行" : "↓ 下行"}
                                  </span>
                                  <span className="cs-pill tone-disabled">
                                    {r.faultLabel || r.faultType}
                                  </span>
                                </div>
                                <div className="cs-rule-action-hint">
                                  {describeFaultAction(r.faultType, r.config)}
                                </div>
                              </div>
                            </td>
                            <td>
                              <div className="cs-scope-pills">
                                {r.targetChannelCode && (
                                  <span className="cs-scope-tag">
                                    渠道 {r.targetChannelCode}
                                  </span>
                                )}
                                {r.targetWorkstationId && (
                                  <span className="cs-scope-tag">
                                    工作站 {r.targetWorkstationName || `#${r.targetWorkstationId}`}
                                  </span>
                                )}
                                {r.targetPackageNo && (
                                  <span className="cs-scope-tag" title={r.targetPackageNo}>
                                    票包 …{r.targetPackageNo.slice(-8)}
                                  </span>
                                )}
                                <span className="cs-scope-tag">
                                  报文 {r.messageCodePattern || "*"}
                                </span>
                              </div>
                            </td>
                            <td>
                              <div className="cs-cell-stack">
                                <span className={`cs-pill ${statusMeta.cls}`}>
                                  {statusMeta.label}
                                </span>
                                {r.ruleStatus === "ACTIVE" && (
                                  <span
                                    className={`cs-ttl-live${
                                      Number(r.remainingSeconds || 0) <= 0
                                        ? " is-muted"
                                        : ""
                                    }`}
                                  >
                                    余{" "}
                                    <TtlCountdown
                                      baseSeconds={r.remainingSeconds}
                                      fetchedAt={rulesFetchedAt}
                                      active={r.ruleStatus === "ACTIVE"}
                                      format={formatRemaining}
                                    />
                                  </span>
                                )}
                              </div>
                            </td>
                            <td>
                              <div className="cs-hit-bar">
                                <span className="mono cs-hit-text">
                                  {r.hitCount ?? 0} / {r.maxHits ?? 20}
                                </span>
                                <div className="cs-hit-track">
                                  <div
                                    className="cs-hit-fill"
                                    style={{ width: `${hitPct}%` }}
                                  />
                                </div>
                              </div>
                            </td>
                            <td>
                              <TimeCell value={r.createdAt} />
                            </td>
                            <td>
                              <div className="cs-row-actions">
                                {r.ruleStatus === "ACTIVE" && (
                                  <button
                                    type="button"
                                    className="cs-mini-btn is-danger"
                                    onClick={() => handleDisableRule(r)}
                                  >
                                    停用
                                  </button>
                                )}
                                <button
                                  type="button"
                                  className="cs-mini-btn"
                                  onClick={() => {
                                    const sc = findScenarioByFaultType(
                                      r.faultType,
                                      scenarios,
                                    );
                                    openTweakDrawer(sc, {
                                      ruleName: r.ruleName,
                                      messageCodePattern: r.messageCodePattern,
                                      ttlSeconds: r.ttlSeconds,
                                      maxHits: r.maxHits,
                                      config: r.config,
                                      targetChannelCode: r.targetChannelCode || "",
                                      targetWorkstationId: r.targetWorkstationId ?? "",
                                      targetPackageNo: r.targetPackageNo || "",
                                      remark: r.remark || "",
                                    });
                                  }}
                                >
                                  再演练
                                </button>
                                <button
                                  type="button"
                                  className="cs-mini-btn"
                                  onClick={() => {
                                    setEventFilters((f) => ({
                                      ...f,
                                      ruleId: String(r.id),
                                    }));
                                    setEventsPage(0);
                                    setMonitorTab("events");
                                  }}
                                >
                                  命中日志
                                </button>
                              </div>
                            </td>
                          </tr>
                        );
                      })
                    )}
                  </tbody>
                </table>
              </div>

              <div className="cs-pager">
                <span>共 {rulesTotal} 条规则</span>
                <div className="cs-row-actions">
                  <button
                    type="button"
                    className="cs-mini-btn"
                    disabled={rulesPage <= 0}
                    onClick={() => setRulesPage((p) => Math.max(0, p - 1))}
                  >
                    上一页
                  </button>
                  <button
                    type="button"
                    className="cs-mini-btn"
                    disabled={(rulesPage + 1) * 15 >= rulesTotal}
                    onClick={() => setRulesPage((p) => p + 1)}
                  >
                    下一页
                  </button>
                </div>
              </div>
            </>
          ) : (
            <>
              <div className="cs-filter-row">
                <FilterCombobox
                  variant="filter"
                  compact
                  ariaLabel="按方向筛选命中事件"
                  includeEmpty
                  emptyLabel="全部方向"
                  value={eventFilters.direction}
                  onChange={(v) => {
                    setEventsPage(0);
                    setEventFilters((f) => ({ ...f, direction: v }));
                  }}
                  options={DIRECTION_OPTIONS}
                />
                <FilterCombobox
                  variant="filter"
                  compact
                  ariaLabel="按故障类型筛选命中事件"
                  includeEmpty
                  emptyLabel="全部故障类型"
                  value={eventFilters.faultType}
                  onChange={(v) => {
                    setEventsPage(0);
                    setEventFilters((f) => ({ ...f, faultType: v }));
                  }}
                  options={ALL_FAULT_FILTER_OPTIONS}
                />
                <input
                  type="text"
                  className="cs-filter-input mono"
                  placeholder="按票据包号筛选"
                  value={eventFilters.packageNo}
                  onChange={(e) => {
                    setEventsPage(0);
                    setEventFilters((f) => ({ ...f, packageNo: e.target.value }));
                  }}
                />
                {eventFilters.ruleId && (
                  <button
                    type="button"
                    className="cs-mini-btn"
                    onClick={() => {
                      setEventsPage(0);
                      setEventFilters((f) => ({ ...f, ruleId: "" }));
                    }}
                  >
                    清除规则 #{eventFilters.ruleId} 筛选 ✕
                  </button>
                )}
              </div>

              <div className="cs-table-wrap">
                <table className="cs-table">
                  <thead>
                    <tr>
                      <th>命中时间</th>
                      <th>规则 / 故障</th>
                      <th>目标与报文</th>
                      <th>注入动作摘要</th>
                      <th>排错联动</th>
                    </tr>
                  </thead>
                  <tbody>
                    {events.length === 0 ? (
                      <tr>
                        <td colSpan={5} className="empty">
                          暂无混沌命中审计事件
                        </td>
                      </tr>
                    ) : (
                      events.map((ev) => (
                        <tr key={ev.id}>
                          <td>
                            <TimeCell value={ev.createdAt} />
                          </td>
                          <td>
                            <div className="cs-cell-stack">
                              <strong>
                                #{ev.ruleId} {ev.ruleName}
                              </strong>
                              <span className="cs-pill tone-active">
                                🌪️ {ev.faultLabel || ev.faultType}
                              </span>
                            </div>
                          </td>
                          <td>
                            <div className="cs-scope-pills">
                              {ev.messageCode && (
                                <span className="cs-scope-tag">{ev.messageCode}</span>
                              )}
                              {ev.channelCode && (
                                <span className="cs-scope-tag">
                                  渠道 {ev.channelCode}
                                </span>
                              )}
                              {ev.outboxTaskId && (
                                <span className="cs-scope-tag">
                                  Outbox #{ev.outboxTaskId}
                                </span>
                              )}
                              {ev.packageNo && (
                                <span className="cs-scope-tag" title={ev.packageNo}>
                                  票包 …{ev.packageNo.slice(-8)}
                                </span>
                              )}
                            </div>
                          </td>
                          <td className="cs-summary-cell">{ev.actionSummary}</td>
                          <td>
                            <div className="cs-row-actions">
                              {ev.messageInstanceId ? (
                                <>
                                  <button
                                    type="button"
                                    className="cs-mini-btn"
                                    onClick={() =>
                                      openEventMessageDrawer(ev.messageInstanceId)
                                    }
                                  >
                                    报文详情
                                  </button>
                                  <button
                                    type="button"
                                    className="cs-mini-btn is-danger"
                                    onClick={() => setTraceMsgId(ev.messageInstanceId)}
                                  >
                                    实景泳道
                                  </button>
                                </>
                              ) : (
                                <span className="cs-muted-inline">协议层直拒</span>
                              )}
                            </div>
                          </td>
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>

              <div className="cs-pager">
                <span>共 {eventsTotal} 条命中记录</span>
                <div className="cs-row-actions">
                  <button
                    type="button"
                    className="cs-mini-btn"
                    disabled={eventsPage <= 0}
                    onClick={() => setEventsPage((p) => Math.max(0, p - 1))}
                  >
                    上一页
                  </button>
                  <button
                    type="button"
                    className="cs-mini-btn"
                    disabled={(eventsPage + 1) * 20 >= eventsTotal}
                    onClick={() => setEventsPage((p) => p + 1)}
                  >
                    下一页
                  </button>
                </div>
              </div>
            </>
          )}
        </div>
      )}

      {/* ==================== 右侧渐进披露微调抽屉（Portal） ==================== */}
      {drawerOpen &&
        drawerScenario &&
        createPortal(
          <div className="cs-drawer-layer" role="dialog" aria-modal="true" aria-label="微调混沌演练参数">
            <div
              className="cs-drawer-backdrop"
              onClick={() => setDrawerOpen(false)}
            />
            <form className="cs-drawer-panel" onSubmit={handleDrawerSubmit}>
              <div className="cs-drawer-head">
                <div className="cs-drawer-head-main">
                  <div className="cs-drawer-title-row">
                    <h3>{drawerScenario.name}</h3>
                    <span
                      className={`cs-pill ${
                        drawerScenario.direction === "INBOUND"
                          ? "tone-in"
                          : "tone-out"
                      }`}
                    >
                      {drawerScenario.direction === "INBOUND"
                        ? "↑ 上行入站"
                        : "↓ 下行 Outbox"}
                    </span>
                  </div>
                  <p>{drawerScenario.goal}</p>
                </div>
                <button
                  type="button"
                  className="cs-drawer-close"
                  onClick={() => setDrawerOpen(false)}
                >
                  关闭
                </button>
              </div>

              <div className="cs-drawer-body">
                {drawerFormError && (
                  <div className="cs-error-banner" role="alert">
                    {drawerFormError}
                  </div>
                )}

                {/* 人话实时预览 */}
                <div className="cs-preview-box">
                  <div className="cs-preview-title">
                    📋 生效效果人话预览（实时更新）
                  </div>
                  <p className="cs-preview-text">{drawerHumanPreview}</p>
                  <div className={`cs-preview-scope tone-${drawerScopeInfo.tone}`}>
                    {drawerScopeInfo.blastText}
                  </div>
                </div>

                {/* Tier 2-1：故障强度三档 */}
                <div className="cs-drawer-section">
                  <div className="cs-section-label">
                    <span>故障强度档位</span>
                    <small>
                      {drawerIntensity === "custom"
                        ? "已手动微调高级参数"
                        : "免填技术数值，点选即可"}
                    </small>
                  </div>
                  <div className="cs-intensity-grid">
                    {["mild", "standard", "heavy"].map((key) => {
                      const tier = drawerScenario.intensities[key];
                      const active = drawerIntensity === key;
                      return (
                        <button
                          key={key}
                          type="button"
                          className={`cs-intensity-card${active ? " is-active" : ""}`}
                          onClick={() => handleDrawerIntensitySelect(key)}
                        >
                          <strong>{tier.title}</strong>
                          <span>{tier.short}</span>
                        </button>
                      );
                    })}
                  </div>
                </div>

                {/* Tier 2-2：业务报文标签 */}
                <div className="cs-drawer-section">
                  <div className="cs-section-label">
                    <span>拦截哪些业务报文？</span>
                    <small>点选业务标签，无需手写通配符</small>
                  </div>
                  <div className="cs-msg-chip-grid">
                    {CHAOS_MESSAGE_TAGS.map((tag) => {
                      const active = activeDrawerTags.includes(tag.pattern);
                      return (
                        <button
                          key={tag.pattern}
                          type="button"
                          className={`cs-msg-chip${active ? " is-active" : ""}`}
                          onClick={() => handleDrawerMsgTagClick(tag.pattern)}
                        >
                          {active ? "✓ " : ""}
                          {tag.label}
                        </button>
                      );
                    })}
                  </div>
                </div>

                {/* Tier 2-3：自动熔断 TTL */}
                <div className="cs-drawer-section">
                  <div className="cs-section-label">
                    <span>自动熔断倒计时（TTL 安全护栏）</span>
                    <small>到期自动停用，杜绝遗忘</small>
                  </div>
                  <div className="cs-ttl-presets">
                    {TTL_QUICK_VALUES.map((sec) => (
                      <button
                        key={sec}
                        type="button"
                        className={`cs-ttl-chip${
                          Number(drawerTtl) === sec ? " is-active" : ""
                        }`}
                        onClick={() => setDrawerTtl(sec)}
                      >
                        {formatDurationHuman(sec)}
                      </button>
                    ))}
                  </div>
                </div>

                {/* Tier 3：高级专家参数（默认折叠） */}
                <div className="cs-adv-accordion">
                  <button
                    type="button"
                    className="cs-adv-toggle"
                    aria-expanded={drawerAdvancedOpen}
                    onClick={() => setDrawerAdvancedOpen((v) => !v)}
                  >
                    <span>
                      🔧 高级专家参数（精确数值 / 错误码 / 通配符 / 组合靶标 / 备注）
                    </span>
                    <span>{drawerAdvancedOpen ? "收起 ▴" : "展开 ▾"}</span>
                  </button>

                  {drawerAdvancedOpen && (
                    <div className="cs-adv-body">
                      {/* 故障专属精细参数 */}
                      <div className="cs-config-box">
                        {drawerScenario.faultType === "DELAY" && (
                          <>
                            <div className="cs-field">
                              <label htmlFor="cs-min-delay">最小延迟（ms）</label>
                              <input
                                id="cs-min-delay"
                                type="number"
                                min={100}
                                max={60000}
                                value={drawerConfig.minDelayMs ?? 1000}
                                onChange={(e) =>
                                  updateDrawerConfigField("minDelayMs", e.target.value)
                                }
                              />
                            </div>
                            <div className="cs-field">
                              <label htmlFor="cs-max-delay">最大延迟（ms）</label>
                              <input
                                id="cs-max-delay"
                                type="number"
                                min={100}
                                max={60000}
                                value={drawerConfig.maxDelayMs ?? 3000}
                                onChange={(e) =>
                                  updateDrawerConfigField("maxDelayMs", e.target.value)
                                }
                              />
                            </div>
                          </>
                        )}

                        {drawerScenario.faultType === "REORDER" && (
                          <>
                            <div className="cs-field is-full">
                              <label htmlFor="cs-hold-codes">
                                扣留延后的报文号（逗号分隔）
                              </label>
                              <input
                                id="cs-hold-codes"
                                type="text"
                                className="mono"
                                value={drawerConfig.holdMessageCodes ?? "CIM.004.*"}
                                onChange={(e) =>
                                  updateDrawerConfigField(
                                    "holdMessageCodes",
                                    e.target.value,
                                  )
                                }
                              />
                            </div>
                            <div className="cs-field is-full">
                              <label htmlFor="cs-hold-ms">
                                扣留时长（ms，200~60000）
                              </label>
                              <input
                                id="cs-hold-ms"
                                type="number"
                                min={200}
                                max={60000}
                                value={drawerConfig.holdMs ?? 3000}
                                onChange={(e) =>
                                  updateDrawerConfigField("holdMs", e.target.value)
                                }
                              />
                            </div>
                          </>
                        )}

                        {drawerScenario.faultType === "DUPLICATE" && (
                          <>
                            <div className="cs-field">
                              <label htmlFor="cs-repeat-count">连发总次数（2~5）</label>
                              <input
                                id="cs-repeat-count"
                                type="number"
                                min={2}
                                max={5}
                                value={drawerConfig.repeatCount ?? 3}
                                onChange={(e) =>
                                  updateDrawerConfigField("repeatCount", e.target.value)
                                }
                              />
                            </div>
                            <div className="cs-field">
                              <label htmlFor="cs-interval-ms">重放间隔（ms）</label>
                              <input
                                id="cs-interval-ms"
                                type="number"
                                min={0}
                                max={5000}
                                value={drawerConfig.intervalMs ?? 200}
                                onChange={(e) =>
                                  updateDrawerConfigField("intervalMs", e.target.value)
                                }
                              />
                            </div>
                          </>
                        )}

                        {drawerScenario.faultType === "DROP_OR_FAIL" && (
                          <>
                            <div className="cs-field">
                              <label htmlFor="cs-fail-times">
                                前 N 次模拟失败（1~5）
                              </label>
                              <input
                                id="cs-fail-times"
                                type="number"
                                min={1}
                                max={5}
                                value={drawerConfig.failTimes ?? 2}
                                onChange={(e) =>
                                  updateDrawerConfigField("failTimes", e.target.value)
                                }
                              />
                            </div>
                            <div className="cs-field">
                              <label>模拟 HTTP 状态码</label>
                              <FilterCombobox
                                variant="dialog"
                                includeEmpty={false}
                                ariaLabel="选择模拟 HTTP 状态码"
                                value={String(drawerConfig.httpStatus ?? "502")}
                                onChange={(v) =>
                                  updateDrawerConfigField("httpStatus", v)
                                }
                                options={HTTP_FAIL_STATUS_OPTIONS}
                              />
                            </div>
                          </>
                        )}

                        {drawerScenario.faultType === "CHANNEL_STRIKE" && (
                          <>
                            <div className="cs-field is-full">
                              <label>突袭方式</label>
                              <FilterCombobox
                                variant="dialog"
                                includeEmpty={false}
                                ariaLabel="选择渠道突袭方式"
                                value={
                                  drawerConfig.strikeType ?? "CCM007_FORCE_LOGOUT"
                                }
                                onChange={(v) =>
                                  updateDrawerConfigField("strikeType", v)
                                }
                                options={STRIKE_TYPE_OPTIONS}
                              />
                            </div>
                            <div className="cs-field is-full">
                              <label htmlFor="cs-after-hit">
                                第 N 次命中时触发突袭（1~20）
                              </label>
                              <input
                                id="cs-after-hit"
                                type="number"
                                min={1}
                                max={20}
                                value={drawerConfig.afterHitCount ?? 1}
                                onChange={(e) =>
                                  updateDrawerConfigField(
                                    "afterHitCount",
                                    e.target.value,
                                  )
                                }
                              />
                            </div>
                          </>
                        )}

                        {drawerScenario.faultType === "GHOST_TIMEOUT" && (
                          <>
                            <div className="cs-field">
                              <label htmlFor="cs-ghost-delay">落库后延迟（ms）</label>
                              <input
                                id="cs-ghost-delay"
                                type="number"
                                min={0}
                                max={30000}
                                value={drawerConfig.delayMs ?? 3000}
                                onChange={(e) =>
                                  updateDrawerConfigField("delayMs", e.target.value)
                                }
                              />
                            </div>
                            <div className="cs-field">
                              <label>返回 HTTP 状态码</label>
                              <FilterCombobox
                                variant="dialog"
                                includeEmpty={false}
                                ariaLabel="选择假超时状态码"
                                value={String(drawerConfig.returnHttpStatus ?? "504")}
                                onChange={(v) =>
                                  updateDrawerConfigField("returnHttpStatus", v)
                                }
                                options={GHOST_STATUS_OPTIONS}
                              />
                            </div>
                          </>
                        )}

                        {drawerScenario.faultType === "FORCE_REJECT" && (
                          <>
                            <div className="cs-field">
                              <label htmlFor="cs-rej-code">强制拒收错误码</label>
                              <input
                                id="cs-rej-code"
                                type="text"
                                className="mono"
                                value={drawerConfig.errorCode ?? "PE000010"}
                                onChange={(e) =>
                                  updateDrawerConfigField("errorCode", e.target.value)
                                }
                              />
                            </div>
                            <div className="cs-field">
                              <label>拒收响应形态</label>
                              <FilterCombobox
                                variant="dialog"
                                includeEmpty={false}
                                ariaLabel="选择拒收响应形态"
                                value={drawerConfig.rejectMode ?? "CIM001_REJECT"}
                                onChange={(v) =>
                                  updateDrawerConfigField("rejectMode", v)
                                }
                                options={REJECT_MODE_OPTIONS}
                              />
                            </div>
                            <div className="cs-field is-full">
                              <label htmlFor="cs-rej-msg">拒收错误说明</label>
                              <input
                                id="cs-rej-msg"
                                type="text"
                                value={drawerConfig.errorMessage ?? ""}
                                onChange={(e) =>
                                  updateDrawerConfigField(
                                    "errorMessage",
                                    e.target.value,
                                  )
                                }
                              />
                            </div>
                          </>
                        )}
                      </div>

                      {/* 精确通配符 / TTL / 命中上限 / 规则名 / 备注 */}
                      <div className="cs-form-grid">
                        <div className="cs-field is-full">
                          <label htmlFor="cs-adv-pattern">
                            自定义报文号通配符（支持 * 与逗号分隔）
                          </label>
                          <input
                            id="cs-adv-pattern"
                            type="text"
                            className="mono"
                            value={drawerPattern}
                            onChange={(e) => setDrawerPattern(e.target.value)}
                          />
                        </div>
                        <div className="cs-field">
                          <label htmlFor="cs-adv-ttl">精确 TTL（30~1800 秒）</label>
                          <input
                            id="cs-adv-ttl"
                            type="number"
                            min={30}
                            max={1800}
                            value={drawerTtl}
                            onChange={(e) => setDrawerTtl(e.target.value)}
                          />
                        </div>
                        <div className="cs-field">
                          <label htmlFor="cs-adv-hits">命中上限（1~100 次）</label>
                          <input
                            id="cs-adv-hits"
                            type="number"
                            min={1}
                            max={100}
                            value={drawerMaxHits}
                            onChange={(e) => setDrawerMaxHits(e.target.value)}
                          />
                        </div>
                        <div className="cs-field is-full">
                          <label htmlFor="cs-adv-name">规则名称（留空自动生成）</label>
                          <input
                            id="cs-adv-name"
                            type="text"
                            placeholder="自动命名，例如：幂等重复轰炸 · 渠道 100001"
                            value={drawerRuleName}
                            onChange={(e) => setDrawerRuleName(e.target.value)}
                          />
                        </div>
                        <div className="cs-field is-full">
                          <label htmlFor="cs-adv-remark">演练备注（可选）</label>
                          <input
                            id="cs-adv-remark"
                            type="text"
                            placeholder="记录本次联调目的或缺陷单号"
                            value={drawerRemark}
                            onChange={(e) => setDrawerRemark(e.target.value)}
                          />
                        </div>
                      </div>

                      {/* 组合作用域覆写（供需要叠加渠道+工作站+票包的高级用户） */}
                      <div className="cs-adv-scope-box">
                        <div className="cs-adv-scope-title">
                          🎯 组合靶标覆写（默认继承顶部已锁靶标，可叠加限定）
                        </div>
                        <div className="cs-field">
                          <label>限定外部渠道（6 位渠道号）</label>
                          <FilterCombobox
                            variant="dialog"
                            ariaLabel="高级组合渠道"
                            includeEmpty
                            emptyLabel="不限渠道"
                            value={drawerChannelCode}
                            onChange={setDrawerChannelCode}
                            options={channelOptions}
                          />
                        </div>
                        <div className="cs-field">
                          <label>限定开发者本机工作站</label>
                          <FilterCombobox
                            variant="dialog"
                            ariaLabel="高级组合工作站"
                            includeEmpty
                            emptyLabel="不限工作站"
                            value={drawerWorkstationId}
                            onChange={setDrawerWorkstationId}
                            options={workstationOptions}
                          />
                        </div>
                        <div className="cs-field">
                          <label htmlFor="cs-adv-pkg">限定单张票据包（30 位包号）</label>
                          <input
                            id="cs-adv-pkg"
                            type="text"
                            className="mono"
                            placeholder="可选，粘贴 30 位票据包号"
                            value={drawerPackageNo}
                            onChange={(e) => setDrawerPackageNo(e.target.value)}
                          />
                        </div>
                      </div>
                    </div>
                  )}
                </div>
              </div>

              <div className="cs-drawer-foot">
                <button
                  type="button"
                  className="cs-cancel-btn"
                  onClick={() => setDrawerOpen(false)}
                >
                  取消
                </button>
                <button
                  type="submit"
                  className="cs-submit-btn"
                  disabled={drawerSubmitting}
                >
                  {drawerSubmitting ? "正在激活规则…" : "🔥 确认并激活混沌规则"}
                </button>
              </div>
            </form>
          </div>,
          document.body,
        )}

      {/* 报文详情侧边抽屉 */}
      <MessageDetailDrawer
        open={msgDrawerId != null}
        detail={msgDrawerDetail}
        loading={msgDrawerLoading}
        error={msgDrawerError}
        sourceLabel="来自混沌命中审计流"
        hint="可继续点击左侧审计流查看其他混沌命中报文"
        onOpenBill={onOpenBill}
        copyXml={(text) =>
          copyTextSafe(text).then(() =>
            showNotice?.("报文 XML 已复制", { pageId: "chaos-studio", tone: "success", variant: "pill" }),
          )
        }
        onClose={() => {
          setMsgDrawerId(null);
          setMsgDrawerDetail(null);
        }}
      />

      {/* 实景因果泳道（含混沌红标） */}
      <MessageTraceSwimlaneModal
        open={traceMsgId != null}
        messageInstanceId={traceMsgId}
        onClose={() => setTraceMsgId(null)}
        onOpenMessage={onOpenMessage}
        copyText={(text, label) =>
          copyTextSafe(text).then(() =>
            showNotice?.(label || "已复制", { pageId: "chaos-studio", tone: "success", variant: "pill" }),
          )
        }
      />
    </section>
  );
}
