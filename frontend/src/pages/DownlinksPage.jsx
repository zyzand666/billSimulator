import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { BillPackageLink } from "../components/BillPackageLink";
import { DatePicker } from "../components/DatePicker";
import { DetailHint } from "../components/DetailHint";
import {
  DownlinkSmartRoutingPanel,
  RouteDryRunModal,
  WorkstationFormModal,
  routeMatchPillClass,
} from "../components/DownlinkSmartRoutingPanel";
import { abbreviateEndpointWithPath } from "../utils/downlinkRouting";
import { FilterCombobox } from "../components/FilterCombobox";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { MessageTraceSwimlaneModal } from "../components/MessageTraceSwimlaneModal";
import {
  RadialPieMenu,
  shouldBypassRadialMenu,
} from "../components/RadialPieMenu";
import { MessageCodeCombobox } from "../components/MessageSearchFields";
import { PaginationBar } from "../components/PaginationBar";
import { StatusPill } from "../components/StatusPill";
import { SubrangeRangeFields } from "../components/SubrangeRangeFields";
import { TimeCell } from "../components/TimeCell";
import { EMPTY_DOWNLINK_FILTERS } from "../constants/filters";
import {
  DOWNLINK_PLAN_STATUS_LABELS,
  DOWNLINK_TASK_TYPE_LABELS,
  MESSAGE_LABELS,
  SEND_LABELS,
} from "../constants/labels";
import { downlinkErrorLabel } from "../utils/downlinkErrors";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import { formatTime, messageTypeCode } from "../utils/formatters";
import { formatSubrange } from "../utils/subrange";

/**
 * 面板标题区的发送状态快捷芯片，覆盖全部与各主要状态。
 */
const DOWNLINK_STATUS_CHIPS = [
  { key: "", countKey: "TOTAL", label: "全部", tone: "all" },
  { key: "PENDING", countKey: "PENDING", label: "待发送", tone: "pending" },
  { key: "RETRY_WAIT", countKey: "RETRY_WAIT", label: "等待重试", tone: "retry" },
  { key: "FAILED", countKey: "FAILED", label: "发送失败", tone: "failed" },
  { key: "SENT", countKey: "SENT", label: "已发送", tone: "sent" },
  { key: "CANCELED", countKey: "CANCELED", label: "已取消", tone: "canceled" },
];

/**
 * 人工操作审计类型的中文标签，未知类型回退显示原始代码。
 */
const DOWNLINK_ACTION_LABELS = {
  RESCHEDULE: "任务改期",
  CANCEL: "取消任务",
  CANCEL_BATCH: "批量清理",
  RESEND: "手动重发",
  RESEND_BATCH: "批量重发",
  REASSIGN_RESEND: "改派目标重发",
  PLAN_CANCEL: "取消计划",
};

const ADVANCED_FILTER_KEYS = [
  "messageId",
  "taskType",
  "businessDate",
  "subrangeStart",
  "subrangeEnd",
];

const SCOPED_RESEND_FILTER_KEYS = [
  "taskType",
  "messageCode",
  "targetParticipantCode",
  "businessDate",
  "packageNo",
  "subrangeStart",
  "subrangeEnd",
  "errorKeyword",
];

function formatAge(seconds) {
  const value = Number(seconds) || 0;
  if (value <= 0) return "0 秒";
  if (value < 60) return `${value} 秒`;
  if (value < 3600) return `${Math.floor(value / 60)} 分钟`;
  return `${(value / 3600).toFixed(1)} 小时`;
}

function formatDuration(ms) {
  if (ms === null || ms === undefined) return "-";
  const value = Number(ms);
  if (!Number.isFinite(value)) return "-";
  if (value < 1000) return `${value} ms`;
  return `${(value / 1000).toFixed(1)} s`;
}

function buildDownlinkSummaryText(task, plan) {
  if (!task) return "";
  const errorLabel = task.lastErrorCode
    ? downlinkErrorLabel(task.lastErrorCode)
    : "-";
  const errorCodeLine =
    task.lastErrorCode && errorLabel !== task.lastErrorCode
      ? `${errorLabel} (${task.lastErrorCode})`
      : task.lastErrorCode || "-";
  return [
    `下行任务 #${task.id}（计划 #${task.planId ?? "-"}）`,
    `发送状态：${SEND_LABELS[task.sendStatus] ?? task.sendStatus ?? "-"}（已尝试 ${
      task.attemptCount ?? 0
    } 次）`,
    `报文号：${task.messageCode ?? "-"}（${
      MESSAGE_LABELS[task.messageCode] ?? "未知报文"
    }）`,
    `目标机构：${task.targetParticipantCode ?? "-"} ${
      task.targetParticipantName ?? ""
    }`.trim(),
    `回调地址：${task.endpointUrl || "-"}`,
    `错误码：${errorCodeLine}`,
    `错误详情：${task.lastErrorMessage ?? "无错误说明"}`,
    `票据包号：${task.businessPackageNo ?? "-"}${
      task.businessSubrange
        ? `（子票区间 ${formatSubrange(task.businessSubrange)}）`
        : ""
    }`,
    `消息 ID：${task.messageId ?? "-"}`,
    `业务日期：${plan?.businessDate ?? task.businessDate ?? "-"}`,
  ].join("\n");
}

/**
 * 外部渠道可输入下拉框（按渠道分流专用）：
 * 复用全站“云隙 Glass”触发外观与 Portal 两行式下拉面板，既支持从已登记外部渠道点选，
 * 也支持直接输入新的 6 位外部渠道代码。
 */
function ExternalChannelCombobox({
  id,
  value,
  onChange,
  channels,
  configuredMap,
}) {
  const [open, setOpen] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const [dropUp, setDropUp] = useState(false);
  const [panelStyle, setPanelStyle] = useState(null);
  const rootRef = useRef(null);
  const inputRef = useRef(null);
  const panelRef = useRef(null);

  const normalizedChannels = useMemo(
    () => (Array.isArray(channels) ? channels : []),
    [channels],
  );

  const matches = useMemo(() => {
    const keyword = String(value ?? "")
      .trim()
      .toLowerCase();
    if (!keyword) {
      return normalizedChannels;
    }
    const exactMatched = normalizedChannels.some(
      (ch) => String(ch.channelCode ?? "").toLowerCase() === keyword,
    );
    if (exactMatched) {
      return normalizedChannels;
    }
    return normalizedChannels.filter(
      (ch) =>
        String(ch.channelCode ?? "")
          .toLowerCase()
          .includes(keyword) ||
        String(ch.channelName ?? "")
          .toLowerCase()
          .includes(keyword),
    );
  }, [normalizedChannels, value]);

  useLayoutEffect(() => {
    if (!open) {
      setPanelStyle(null);
      return undefined;
    }

    const updatePosition = () => {
      const rect = rootRef.current?.getBoundingClientRect();
      if (!rect) return;
      const margin = 12;
      const gap = 4;
      const panelWidth = Math.min(
        Math.max(rect.width, 250),
        window.innerWidth - margin * 2,
      );
      const left = Math.max(
        margin,
        Math.min(rect.left, window.innerWidth - panelWidth - margin),
      );
      const spaceBelow = window.innerHeight - rect.bottom - margin - gap;
      const spaceAbove = rect.top - margin - gap;
      const flip = spaceBelow < 220 && spaceAbove > spaceBelow;
      const maxHeight = Math.max(
        140,
        Math.min(300, flip ? spaceAbove : spaceBelow),
      );
      setDropUp(flip);
      setPanelStyle(
        flip
          ? {
              left,
              bottom: window.innerHeight - rect.top + gap,
              width: panelWidth,
              maxHeight,
            }
          : {
              left,
              top: rect.bottom + gap,
              width: panelWidth,
              maxHeight,
            },
      );
    };

    updatePosition();
    const handleScroll = (event) => {
      if (panelRef.current?.contains(event.target)) return;
      updatePosition();
    };
    window.addEventListener("resize", updatePosition);
    window.addEventListener("scroll", handleScroll, true);
    return () => {
      window.removeEventListener("resize", updatePosition);
      window.removeEventListener("scroll", handleScroll, true);
    };
  }, [open]);

  useEffect(() => {
    if (!open) {
      setActiveIndex(-1);
      return undefined;
    }
    const handlePointerDown = (event) => {
      if (
        !rootRef.current?.contains(event.target) &&
        !panelRef.current?.contains(event.target)
      ) {
        setOpen(false);
      }
    };
    const handleGlobalKeyDown = (event) => {
      if (event.key === "Escape") {
        event.preventDefault();
        event.stopPropagation();
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", handlePointerDown, true);
    document.addEventListener("keydown", handleGlobalKeyDown, true);
    return () => {
      document.removeEventListener("mousedown", handlePointerDown, true);
      document.removeEventListener("keydown", handleGlobalKeyDown, true);
    };
  }, [open]);

  const choose = (channelCode) => {
    onChange(channelCode);
    setOpen(false);
    setActiveIndex(-1);
  };

  return (
    <div className="downlink-channel-combobox" ref={rootRef}>
      <input
        ref={inputRef}
        id={id}
        type="text"
        role="combobox"
        aria-autocomplete="list"
        aria-expanded={open}
        aria-controls={`${id}-options`}
        aria-label="选择或输入 6 位外部渠道代码"
        className="mono downlink-channel-input"
        value={value}
        placeholder="6位渠道 如 100000"
        maxLength={6}
        autoComplete="off"
        onFocus={() => setOpen(true)}
        onClick={() => setOpen(true)}
        onChange={(event) => {
          onChange(event.target.value);
          setActiveIndex(-1);
          setOpen(true);
        }}
        onBlur={(event) => {
          if (
            !rootRef.current?.contains(event.relatedTarget) &&
            !panelRef.current?.contains(event.relatedTarget)
          ) {
            setOpen(false);
          }
        }}
        onKeyDown={(event) => {
          if (event.key === "Escape" || event.key === "Tab") {
            setOpen(false);
            return;
          }
          if (event.key === "ArrowDown" || event.key === "ArrowUp") {
            event.preventDefault();
            if (!open) {
              setOpen(true);
              setActiveIndex(0);
              return;
            }
            if (matches.length === 0) return;
            const step = event.key === "ArrowDown" ? 1 : -1;
            setActiveIndex((current) => {
              const next = current < 0 ? 0 : current + step;
              if (next < 0) return matches.length - 1;
              if (next >= matches.length) return 0;
              return next;
            });
            return;
          }
          if (event.key === "Enter" && open && activeIndex >= 0 && matches[activeIndex]) {
            event.preventDefault();
            choose(matches[activeIndex].channelCode);
          }
        }}
      />
      {open &&
        panelStyle &&
        createPortal(
          <div
            ref={panelRef}
            tabIndex={-1}
            className={`combobox-options filter-combobox-options is-portal${
              dropUp ? " open-up" : ""
            }`}
            id={`${id}-options`}
            role="listbox"
            data-popup-layer="true"
            style={panelStyle}
            aria-label="外部渠道列表"
          >
            {matches.map((ch, index) => {
              const isSelected = ch.channelCode === value;
              const hasOverride = Boolean(configuredMap?.[ch.channelCode]);
              return (
                <button
                  key={ch.channelCode}
                  type="button"
                  role="option"
                  aria-selected={isSelected}
                  className={`filter-combobox-option${
                    isSelected ? " selected" : ""
                  }${index === activeIndex ? " active" : ""}`}
                  onMouseDown={(event) => event.preventDefault()}
                  onMouseEnter={() => setActiveIndex(index)}
                  onClick={() => choose(ch.channelCode)}
                >
                  <span className="combobox-option-primary">
                    {ch.channelName || ch.channelCode}
                  </span>
                  <span className="combobox-option-secondary">
                    {hasOverride
                      ? `${ch.channelCode} · 已配分流`
                      : ch.channelCode}
                  </span>
                </button>
              );
            })}
            {matches.length === 0 && (
              <span>无匹配已登记渠道，可直接输入 6 位渠道号提交</span>
            )}
          </div>,
          document.body,
        )}
    </div>
  );
}

export function DownlinksPage({
  downlinks,
  downlinkTotal,
  downlinkPage,
  downlinkPageSize,
  setDownlinkPage,
  setDownlinkPageSize,
  downlinkFilters,
  updateDownlinkFilter,
  applyDownlinkQuickFilter,
  resetDownlinkFilters,
  downlinkStatusCounts,
  downlinkFilteredStatusCounts = {},
  downlinkTargetOptions = [],
  channelOptions = [],
  downlinkBacklog,
  downlinkMessageCodeOptions = [],
  loadDownlinkDetail,
  downlinkLoadingId,
  downlinkBatchBusy = null,
  askConfirm,
  rescheduleDownlink,
  resendDownlink,
  resendAllFailed,
  cancelAllFailed,
  onRefreshDownlinks,
  cancelDownlink,
  downlinkDetail,
  onCloseDetail,
  cancelDownlinkPlan,
  onOpenBill,
  onOpenMessage,
  copyXml,
  downloadXml,
  linkedRoutingTab = "",
  highlightedRowKey,
}) {
  const [messageDrawerOpen, setMessageDrawerOpen] = useState(false);
  const [messageDrawerDetail, setMessageDrawerDetail] = useState(null);
  const [messageDrawerOriginalCode, setMessageDrawerOriginalCode] = useState(null);
  const [messageDrawerLoading, setMessageDrawerLoading] = useState(false);
  const [messageDrawerError, setMessageDrawerError] = useState("");
  const [traceTarget, setTraceTarget] = useState(null);
  const [radialMenu, setRadialMenu] = useState({
    open: false,
    x: 0,
    y: 0,
    task: null,
  });

  // 按 Esc 快速收起右侧下发任务详情面板（未打开嵌套报文抽屉、链路追踪或路由弹窗时生效）。
  const [activeView, setActiveView] = useState(() =>
    linkedRoutingTab && linkedRoutingTab !== "dryrun" ? "routing" : "tasks",
  );
  const [quickBindModal, setQuickBindModal] = useState({
    open: false,
    mode: "quick-self",
    workstation: null,
  });
  const [dryRunModalOpen, setDryRunModalOpen] = useState(
    () => linkedRoutingTab === "dryrun",
  );
  const [ribbonLineageBusy, setRibbonLineageBusy] = useState(false);

  useEffect(() => {
    if (
      !downlinkDetail?.task ||
      activeView !== "tasks" ||
      messageDrawerOpen ||
      traceTarget ||
      quickBindModal.open ||
      dryRunModalOpen
    ) {
      return undefined;
    }
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        onCloseDetail?.();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [
    downlinkDetail?.task,
    activeView,
    messageDrawerOpen,
    traceTarget,
    quickBindModal.open,
    dryRunModalOpen,
    onCloseDetail,
  ]);

  const [requestedRoutingTab, setRequestedRoutingTab] = useState(
    linkedRoutingTab && linkedRoutingTab !== "dryrun"
      ? linkedRoutingTab
      : "workstations",
  );
  const [requestedRoutingTabNonce, setRequestedRoutingTabNonce] = useState(0);
  const routingPanelRef = useRef(null);

  useEffect(() => {
    if (!linkedRoutingTab) return;
    if (linkedRoutingTab === "dryrun") {
      setDryRunModalOpen(true);
      return;
    }
    setActiveView("routing");
    setRequestedRoutingTab(linkedRoutingTab);
    setRequestedRoutingTabNonce((n) => n + 1);
  }, [linkedRoutingTab]);

  useEffect(() => {
    const onOpenRoutingTab = (event) => {
      const tab = event?.detail?.tab;
      if (!tab) return;
      if (tab === "dryrun") {
        setDryRunModalOpen(true);
        return;
      }
      if (["channels", "workstations", "rules", "claims"].includes(tab)) {
        setActiveView("routing");
        setRequestedRoutingTab(tab);
        setRequestedRoutingTabNonce((n) => n + 1);
      }
    };
    window.addEventListener("downlinks:open-routing-tab", onOpenRoutingTab);
    return () =>
      window.removeEventListener("downlinks:open-routing-tab", onOpenRoutingTab);
  }, []);
  const [endpointData, setEndpointData] = useState(null);
  const [endpointLoading, setEndpointLoading] = useState(false);
  const [endpointSaving, setEndpointSaving] = useState(false);
  const [endpointNotice, setEndpointNotice] = useState("");
  const [endpointError, setEndpointError] = useState("");
  const [defaultUrlInput, setDefaultUrlInput] = useState("");
  const [overrideChannelInput, setOverrideChannelInput] = useState("");
  const [overrideUrlInput, setOverrideUrlInput] = useState("");
  const [probeBusyKey, setProbeBusyKey] = useState("");
  const [probeResult, setProbeResult] = useState(null);
  const [smartRoutingData, setSmartRoutingData] = useState(null);
  const [reassignTarget, setReassignTarget] = useState("");
  const [reassignBusy, setReassignBusy] = useState(false);
  const [reassignFeedback, setReassignFeedback] = useState("");

  const loadSmartRouting = async () => {
    try {
      const response = await fetch("/api/downlinks/smart-routing");
      if (response.ok) {
        setSmartRoutingData(await response.json());
      }
    } catch {
      // 静默忽略智能分流拉取异常
    }
  };

  const loadEndpointConfig = async () => {
    setEndpointLoading(true);
    setEndpointError("");
    try {
      const response = await fetch("/api/downlinks/endpoints");
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "加载回调路由配置失败");
      }
      setEndpointData(body);
      setDefaultUrlInput(body.runtimeDefaultUrl || body.effectiveDefaultUrl || "");
    } catch (error) {
      setEndpointError(error.message);
    } finally {
      setEndpointLoading(false);
    }
  };

  useEffect(() => {
    loadSmartRouting();
    loadEndpointConfig();
  }, []);

  const clearRoutingFeedback = useCallback(() => {
    setEndpointNotice("");
    setEndpointError("");
    setProbeResult(null);
  }, []);

  useEffect(() => {
    clearRoutingFeedback();
    if (activeView === "routing") {
      if (!endpointData && !endpointLoading) {
        loadEndpointConfig();
      }
      loadSmartRouting();
    }
  }, [activeView, clearRoutingFeedback]);

  const currentClientIp = smartRoutingData?.currentClientIp ?? "";
  const smartEnabled = smartRoutingData?.smartRoutingEnabled ?? true;
  const myWorkstation = useMemo(() => {
    const list = smartRoutingData?.workstations ?? [];
    if (!currentClientIp) return null;
    return (
      list.find((w) => w.workstationIp === currentClientIp && w.enabled === 1) ||
      list.find((w) => w.workstationIp === currentClientIp) ||
      null
    );
  }, [smartRoutingData?.workstations, currentClientIp]);

  const channelOverrideCount = Number(
    endpointData?.channelOverrideCount ??
      downlinkBacklog?.channelOverrideCount ??
      0,
  );
  const advancedRuleCount =
    (smartRoutingData?.billClaims?.filter((c) => c.enabled === 1).length ?? 0) +
    (smartRoutingData?.patternRules?.filter((r) => r.enabled === 1).length ?? 0) +
    channelOverrideCount;

  const handleRibbonToggleLineage = async (checked) => {
    if (!myWorkstation) return;
    setRibbonLineageBusy(true);
    try {
      const wsRes = await fetch(
        `/api/downlinks/smart-routing/workstations/${myWorkstation.id}`,
        {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            devName: myWorkstation.devName,
            workstationIp: myWorkstation.workstationIp || "",
            channelCode: myWorkstation.channelCode || "*",
            callbackUrl: myWorkstation.callbackUrl,
            lineageEnabled: checked,
            enabled: checked ? true : myWorkstation.enabled === 1,
            remark: myWorkstation.remark || "",
          }),
        },
      );
      const wsBody = await wsRes.json().catch(() => ({}));
      if (!wsRes.ok) {
        throw new Error(wsBody.message || "更新血缘染色状态失败");
      }
      if (wsBody && Array.isArray(wsBody.workstations)) {
        setSmartRoutingData(wsBody);
      }
      if (checked && !smartEnabled) {
        const masterRes = await fetch("/api/downlinks/smart-routing/enabled", {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ enabled: true }),
        });
        const masterBody = await masterRes.json().catch(() => ({}));
        if (masterRes.ok && Array.isArray(masterBody.workstations)) {
          setSmartRoutingData(masterBody);
        }
      }
      emitAppEvent(APP_EVENTS.NOTIFY, {
        message: checked
          ? `已开启「${myWorkstation.devName}」本机血缘自动染色`
          : `已暂停「${myWorkstation.devName}」本机血缘染色`,
        tone: "success",
      });
    } catch (err) {
      emitAppEvent(APP_EVENTS.NOTIFY, {
        message: err.message || "切换血缘染色失败",
        tone: "error",
      });
    } finally {
      setRibbonLineageBusy(false);
    }
  };

  const handleReassignTask = async (task) => {
    if (!task?.id) return;
    setReassignBusy(true);
    setReassignFeedback("");
    try {
      const payload =
        reassignTarget === "__AUTO__" || !reassignTarget
          ? { endpointUrl: "", reason: "恢复按智能路由自动解析并重发" }
          : { workstationId: Number(reassignTarget) };
      const res = await fetch(
        `/api/downlinks/smart-routing/tasks/${task.id}/reassign`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(payload),
        },
      );
      const body = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(body.message || "改派重发失败");
      const reassignMsg =
        reassignTarget === "__AUTO__" || !reassignTarget
          ? "已恢复自动智能路由并重新入队发送"
          : `已改派至 ${body.endpointUrl || "目标工作站"} 并重新入队`;
      setReassignFeedback(reassignMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: reassignMsg, tone: "success" });
      await loadDownlinkDetail?.(task.id);
      onRefreshDownlinks?.();
    } catch (err) {
      const errMsg = `改派失败：${err.message}`;
      setReassignFeedback(errMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: errMsg, tone: "error" });
    } finally {
      setReassignBusy(false);
    }
  };

  const handleSaveDefaultEndpoint = async (event) => {
    event.preventDefault();
    setEndpointSaving(true);
    setEndpointError("");
    setEndpointNotice("");
    try {
      const response = await fetch("/api/downlinks/endpoints/default", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ endpointUrl: defaultUrlInput.trim() }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "保存全局默认回调地址失败");
      }
      setEndpointData(body);
      setDefaultUrlInput(body.runtimeDefaultUrl || body.effectiveDefaultUrl || "");
      const defaultMsg = body.runtimeDefaultUrl
        ? `全局默认回调地址已热更新为 ${body.runtimeDefaultUrl}`
        : "已清空运行时覆盖，恢复使用启动默认地址";
      setEndpointNotice(defaultMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: defaultMsg, tone: "success" });
      onRefreshDownlinks?.();
    } catch (error) {
      setEndpointError(error.message);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: error.message, tone: "error" });
    } finally {
      setEndpointSaving(false);
    }
  };

  const handleSaveChannelOverride = async (event) => {
    event.preventDefault();
    const channel = overrideChannelInput.trim();
    const url = overrideUrlInput.trim();
    if (!/^\d{6}$/.test(channel)) {
      const msg = "请输入 6 位数字渠道代码";
      setEndpointError(msg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: msg, tone: "error" });
      return;
    }
    if (!url) {
      const msg = "请输入该渠道的专属回调地址";
      setEndpointError(msg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: msg, tone: "error" });
      return;
    }
    setEndpointSaving(true);
    setEndpointError("");
    setEndpointNotice("");
    try {
      const response = await fetch(`/api/downlinks/endpoints/channels/${channel}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ endpointUrl: url }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "保存渠道专属回调地址失败");
      }
      setEndpointData(body);
      setOverrideChannelInput("");
      setOverrideUrlInput("");
      const overrideMsg = `渠道 ${channel} 已分流至 ${url}（立即生效，无需重启）`;
      setEndpointNotice(overrideMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: overrideMsg, tone: "success" });
      onRefreshDownlinks?.();
    } catch (error) {
      setEndpointError(error.message);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: error.message, tone: "error" });
    } finally {
      setEndpointSaving(false);
    }
  };

  const handleRemoveChannelOverride = async (channelCode) => {
    if (askConfirm) {
      const confirmed = await askConfirm({
        title: "移除渠道专属分流",
        message: `确认移除渠道 ${channelCode} 的专属回调地址？移除后该渠道将回退使用全局默认回调地址。`,
        confirmLabel: "确认移除",
        danger: true,
      });
      if (!confirmed) return;
    }
    setEndpointSaving(true);
    setEndpointError("");
    setEndpointNotice("");
    try {
      const response = await fetch(
        `/api/downlinks/endpoints/channels/${channelCode}`,
        { method: "DELETE" },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "移除渠道分流失败");
      }
      setEndpointData(body);
      const removeMsg = `已移除渠道 ${channelCode} 专属分流，回退使用全局默认地址`;
      setEndpointNotice(removeMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: removeMsg, tone: "success" });
      onRefreshDownlinks?.();
    } catch (error) {
      setEndpointError(error.message);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: error.message, tone: "error" });
    } finally {
      setEndpointSaving(false);
    }
  };

  const handleProbeEndpoint = async (key, targetChannelCode = "", overrideUrl = "") => {
    setProbeBusyKey(key);
    setEndpointError("");
    setProbeResult(null);
    try {
      const response = await fetch("/api/downlinks/endpoints/probe", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ targetChannelCode, endpointUrl: overrideUrl }),
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(body.message ?? "探测回调连通性失败");
      }
      setProbeResult(body);
    } catch (error) {
      const errMsg = error.message || "探测回调连通性失败";
      setEndpointError(errMsg);
      setProbeResult({
        reachable: false,
        summary: "探测请求失败",
        url: overrideUrl || (targetChannelCode ? `渠道 ${targetChannelCode}` : ""),
        error: errMsg,
      });
      emitAppEvent(APP_EVENTS.NOTIFY, { message: errMsg, tone: "error" });
    } finally {
      setProbeBusyKey("");
    }
  };

  const activeAdvancedCount = ADVANCED_FILTER_KEYS.filter((key) =>
    String(downlinkFilters[key] ?? "").trim(),
  ).length;
  const [advancedExpanded, setAdvancedExpanded] = useState(
    () => activeAdvancedCount > 0,
  );
  useEffect(() => {
    if (activeAdvancedCount > 0) {
      setAdvancedExpanded(true);
    }
  }, [activeAdvancedCount]);

  const rangeStart =
    downlinkTotal === 0 ? 0 : downlinkPage * downlinkPageSize + 1;
  const rangeEnd = Math.min(
    (downlinkPage + 1) * downlinkPageSize,
    downlinkTotal,
  );
  const selectedTask = downlinkDetail?.task ?? null;
  const selectedPlan = downlinkDetail?.plan ?? null;
  const selectedPlanTasks = Array.isArray(downlinkDetail?.planTasks)
    ? downlinkDetail.planTasks
    : [];
  const selectedAttempts = downlinkDetail?.attempts ?? [];
  const selectedActions = downlinkDetail?.actions ?? [];
  const selectedTaskId = selectedTask?.id ?? null;
  const selectedOperable =
    selectedTask?.sendStatus === "PENDING" ||
    selectedTask?.sendStatus === "RETRY_WAIT";
  const selectedPlanCancelable =
    selectedPlan &&
    (selectedPlan.planStatus === "ACTIVE" ||
      selectedPlan.planStatus === "PARTIAL_FAILED");
  const endpointMissing = downlinkBacklog.endpointConfigured === false;
  const dispatcherDisabled = downlinkBacklog.dispatcherEnabled === false;
  const endpointUrl = String(downlinkBacklog.endpointUrl ?? "").trim();

  const downlinkChannelOptions = useMemo(() => {
    const items = [];
    const seen = new Set(["000000"]);
    for (const option of channelOptions ?? []) {
      const code = String(option.code ?? option.value ?? "").trim();
      if (!code || seen.has(code)) continue;
      seen.add(code);
      items.push({
        value: code,
        primary: option.name ?? option.label ?? code,
        secondary: code,
      });
    }
    for (const channel of endpointData?.externalChannels ?? []) {
      const code = String(channel.channelCode ?? "").trim();
      if (!code || seen.has(code)) continue;
      seen.add(code);
      items.push({
        value: code,
        primary: channel.channelName || code,
        secondary: code,
      });
    }
    for (const target of downlinkTargetOptions ?? []) {
      const code = String(target.code ?? "").trim();
      if (!/^\d{6}$/.test(code) || code === "999999" || seen.has(code)) continue;
      seen.add(code);
      items.push({
        value: code,
        primary: target.name || code,
        secondary: code,
      });
    }
    if (!seen.has("999999")) {
      items.push({
        value: "999999",
        primary: "全市场广播",
        secondary: "999999",
      });
    }
    return items;
  }, [channelOptions, downlinkTargetOptions, endpointData?.externalChannels]);

  const hasScopedResendFilters = SCOPED_RESEND_FILTER_KEYS.some((key) =>
    String(downlinkFilters[key] ?? "").trim(),
  );
  const effectiveStatusCounts = useMemo(() => {
    if (
      downlinkFilteredStatusCounts &&
      Object.keys(downlinkFilteredStatusCounts).length > 0
    ) {
      return downlinkFilteredStatusCounts;
    }
    const total = Object.values(downlinkStatusCounts ?? {}).reduce(
      (sum, value) => sum + (Number(value) || 0),
      0,
    );
    return { ...(downlinkStatusCounts ?? {}), TOTAL: total };
  }, [downlinkFilteredStatusCounts, downlinkStatusCounts]);
  const resendableFailedCount = Number(effectiveStatusCounts.FAILED ?? 0);

  const messageDrawerRequestId = useRef(0);

  useEffect(() => {
    messageDrawerRequestId.current += 1;
    setMessageDrawerOpen(false);
    setMessageDrawerDetail(null);
    setMessageDrawerOriginalCode(null);
    setMessageDrawerError("");
  }, [selectedTaskId]);

  const openTaskMessageDrawer = async (
    messageIdOverride = null,
    originalMessageCodeOverride = undefined,
  ) => {
    const messageId = messageIdOverride ?? selectedTask?.messageInstanceId;
    if (!messageId) return;
    const originalCode =
      originalMessageCodeOverride !== undefined
        ? originalMessageCodeOverride
        : selectedTask?.originalMessageCode ?? null;
    const requestId = ++messageDrawerRequestId.current;
    setMessageDrawerOpen(true);
    setMessageDrawerLoading(true);
    setMessageDrawerError("");
    setMessageDrawerDetail(null);
    setMessageDrawerOriginalCode(originalCode);
    try {
      const response = await fetch(`/api/messages/${messageId}`);
      if (requestId !== messageDrawerRequestId.current) return;
      if (!response.ok) {
        throw new Error(`下行报文加载失败（HTTP ${response.status}）`);
      }
      const data = await response.json();
      if (requestId !== messageDrawerRequestId.current) return;
      setMessageDrawerDetail(data);
    } catch (error) {
      if (requestId !== messageDrawerRequestId.current) return;
      setMessageDrawerError(error.message || "下行报文加载失败");
    } finally {
      if (requestId === messageDrawerRequestId.current) {
        setMessageDrawerLoading(false);
      }
    }
  };

  const downlinkRadialItems = useMemo(() => {
    const task = radialMenu.task;
    if (!task) return [];
    const operable =
      task.sendStatus === "PENDING" || task.sendStatus === "RETRY_WAIT";
    const isFailed = task.sendStatus === "FAILED";
    const hasTrace = Boolean(task.messageInstanceId || task.businessCaseId);
    const copyVal = String(task.messageId || task.endpointUrl || "").trim();
    const copyIsId = Boolean(task.messageId);
    return [
      {
        key: "detail",
        label: "展开任务详情",
        shortLabel: "任务详情",
        hint: `任务 #${task.id}`,
        icon: "detail",
        tone: "cyan",
        onSelect: () => loadDownlinkDetail?.(task.id),
      },
      {
        key: "xml",
        label: "查看下行报文 XML",
        shortLabel: "报文 XML",
        hint: "191B 头与原文",
        icon: "xml",
        tone: "emerald",
        disabled: !task.messageInstanceId,
        disabledReason: "无关联报文实例",
        onSelect: () =>
          openTaskMessageDrawer(
            task.messageInstanceId,
            task.originalMessageCode ?? null,
          ),
      },
      {
        key: "trace",
        label: "实景链路泳道",
        shortLabel: "链路泳道",
        hint: "回溯完整交互流",
        icon: "trace",
        tone: "gold",
        disabled: !hasTrace,
        disabledReason: "无链路上下文",
        onSelect: () =>
          setTraceTarget({
            messageInstanceId: task.messageInstanceId ?? null,
            businessCaseId: task.messageInstanceId
              ? null
              : task.businessCaseId,
          }),
      },
      isFailed
        ? {
            key: "resend",
            label: "立即手动重发",
            shortLabel: "手动重发",
            hint: "重置重试并入队",
            icon: "resend",
            tone: "amber",
            disabled: downlinkLoadingId === task.id,
            disabledReason: "处理中",
            onSelect: () => resendDownlink?.(task),
          }
        : {
            key: "reschedule",
            label: "调度改期",
            shortLabel: "任务改期",
            hint: "调整下次投递时间",
            icon: "clock",
            tone: "amber",
            disabled: !operable || downlinkLoadingId === task.id,
            disabledReason: "仅待发/重试可改期",
            onSelect: () => rescheduleDownlink?.(task),
          },
      operable
        ? {
            key: "cancel",
            label: "取消该下行任务",
            shortLabel: "取消任务",
            hint: "停止后续投递",
            icon: "cancel",
            tone: "rose",
            disabled: downlinkLoadingId === task.id,
            disabledReason: "处理中",
            onSelect: () => cancelDownlink?.(task),
          }
        : {
            key: "orig",
            label: "在报文查询打开",
            shortLabel: "打开报文",
            hint: "查看完整对话链",
            icon: "message",
            tone: "violet",
            disabled: !task.messageInstanceId || !onOpenMessage,
            disabledReason: "无关联报文实例",
            onSelect: () =>
              onOpenMessage?.(task.messageInstanceId, {
                sourceRowKey: task.id,
              }),
          },
      {
        key: "copy",
        label: copyIsId ? "复制 33 位消息 ID" : "复制回调地址",
        shortLabel: copyIsId ? "复制 ID" : "复制地址",
        hint: copyIsId ? `…${copyVal.slice(-6)}` : "",
        icon: "copy",
        tone: "cyan",
        disabled: !copyVal || !copyXml,
        disabledReason: "无内容可复制",
        onSelect: () =>
          copyXml?.(copyVal, copyIsId ? "消息 ID 已复制" : "回调地址已复制"),
      },
    ];
  }, [
    radialMenu.task,
    downlinkLoadingId,
    loadDownlinkDetail,
    resendDownlink,
    rescheduleDownlink,
    cancelDownlink,
    onOpenMessage,
    copyXml,
  ]);

  return (
    <section
      className={`workspace downlink-workspace ${
        selectedTask && activeView === "tasks" ? "" : "detail-collapsed"
      }`}
    >
      <div className="panel message-panel downlink-panel">
        <div className="panel-title">
          <div>
            <h2>{activeView === "routing" ? "异步下行 · 路由与染色配置" : "异步下行任务"}</h2>
            <p>
              {activeView === "routing"
                ? "按四级决策优先级管道管理下行回调与染色分流，默认聚焦最常用的本机工作站与血缘染色。"
                : "仅 HTTP 2xx 视为发送成功，失败可按条件或单条人工重发；内部模拟渠道不创建 HTTP 下行任务。"}
            </p>
          </div>
          <div className="downlink-title-actions">
            <div className="downlink-view-switch" role="tablist" aria-label="异步下行视图切换">
              <button
                type="button"
                role="tab"
                aria-selected={activeView === "tasks"}
                className={`downlink-view-tab${activeView === "tasks" ? " is-active" : ""}`}
                onClick={() => setActiveView("tasks")}
              >
                <span>📋 下行任务队列</span>
                <span className="downlink-view-badge mono">{downlinkTotal}</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={activeView === "routing"}
                className={`downlink-view-tab${activeView === "routing" ? " is-active" : ""}`}
                data-guide="downlink-endpoints"
                onClick={() => setActiveView("routing")}
              >
                <span>🧭 路由与染色配置</span>
                {myWorkstation ? (
                  <span
                    className={`downlink-view-badge${
                      myWorkstation.enabled === 1 &&
                      myWorkstation.lineageEnabled === 1 &&
                      smartEnabled
                        ? " is-bound"
                        : ""
                    }`}
                  >
                    {myWorkstation.devName}
                  </span>
                ) : (
                  <span className="downlink-view-badge is-unbound">未绑</span>
                )}
              </button>
            </div>
            {activeView === "tasks" && resendableFailedCount > 0 && (
              <>
                <button
                  type="button"
                  className="downlink-routing-toggle"
                  disabled={Boolean(downlinkBatchBusy)}
                  onClick={resendAllFailed}
                >
                  {downlinkBatchBusy === "resend"
                    ? "批量重发中…"
                    : hasScopedResendFilters
                      ? `重发当前筛选失败（${resendableFailedCount}）`
                      : `一键重发失败（${resendableFailedCount}）`}
                </button>
                {cancelAllFailed && (
                  <button
                    type="button"
                    className="downlink-routing-toggle"
                    data-guide="downlink-cancel-failed"
                    disabled={Boolean(downlinkBatchBusy)}
                    onClick={cancelAllFailed}
                  >
                    {downlinkBatchBusy === "cancel-failed"
                      ? "批量清理中…"
                      : hasScopedResendFilters
                        ? `清理当前筛选失败（${resendableFailedCount}）`
                        : `清理失败任务（${resendableFailedCount}）`}
                  </button>
                )}
              </>
            )}
          </div>
        </div>

        {activeView === "routing" && (
          <div
            className="downlink-routing-panel is-full-view"
            data-guide="downlink-routing-panel"
            ref={routingPanelRef}
          >
            <DownlinkSmartRoutingPanel
              externalChannels={endpointData?.externalChannels ?? []}
              channelOverrideCount={channelOverrideCount}
              smartData={smartRoutingData}
              onSmartDataChange={setSmartRoutingData}
              onProbeUrl={handleProbeEndpoint}
              probeBusyKey={probeBusyKey}
              probeResult={probeResult}
              onClearProbeResult={() => setProbeResult(null)}
              onClearPageFeedback={clearRoutingFeedback}
              askConfirm={askConfirm}
              onOpenBill={onOpenBill}
              onOpenDryRun={() => setDryRunModalOpen(true)}
              onBackToTasks={() => setActiveView("tasks")}
              requestedTab={requestedRoutingTab}
              requestedTabNonce={requestedRoutingTabNonce}
            >
              <div className="downlink-routing-stack">
                <form
                  className="downlink-routing-card"
                  onSubmit={handleSaveDefaultEndpoint}
                >
                  <div className="downlink-routing-card-head">
                    <strong>全局默认回调地址（热生效）</strong>
                    <small>未命中前三层智能路由与渠道专属分流时统一发往此地址；留空保存可恢复启动配置</small>
                  </div>
                  <div className="downlink-routing-input-row">
                    <input
                      type="text"
                      className="mono"
                      value={defaultUrlInput}
                      onChange={(event) => setDefaultUrlInput(event.target.value)}
                      placeholder={
                        endpointData?.startupDefaultUrl ||
                        "如 http://127.0.0.1:9090/cpes/downlink"
                      }
                      autoComplete="off"
                    />
                    <button
                      type="submit"
                      className="primary"
                      disabled={endpointSaving}
                    >
                      保存默认
                    </button>
                    <button
                      type="button"
                      className="secondary"
                      disabled={probeBusyKey === "default"}
                      onClick={() =>
                        handleProbeEndpoint("default", "", defaultUrlInput.trim())
                      }
                    >
                      {probeBusyKey === "default" ? "探测中…" : "探测连通性"}
                    </button>
                  </div>
                  <small className="downlink-routing-meta">
                    启动配置默认值：
                    <span className="mono">
                      {endpointData?.startupDefaultUrl || "未配置"}
                    </span>
                  </small>
                </form>

                <form
                  className="downlink-routing-card"
                  onSubmit={handleSaveChannelOverride}
                >
                  <div className="downlink-routing-card-head">
                    <strong>按 6 位外部渠道专属分流（按需配置）</strong>
                    <small>当不同开发者使用不同外部渠道联调时，可将指定 6 位渠道指向固定回调端口</small>
                  </div>
                  <div className="downlink-routing-channel-row">
                    <ExternalChannelCombobox
                      id="downlink-external-channel"
                      value={overrideChannelInput}
                      onChange={setOverrideChannelInput}
                      channels={endpointData?.externalChannels ?? []}
                      configuredMap={endpointData?.channelEndpoints ?? {}}
                    />
                    <input
                      type="text"
                      className="mono"
                      value={overrideUrlInput}
                      onChange={(event) => setOverrideUrlInput(event.target.value)}
                      placeholder="如 http://10.0.0.12:8081/cpes/downlink"
                      autoComplete="off"
                    />
                    <button
                      type="submit"
                      className="primary"
                      disabled={endpointSaving}
                    >
                      添加分流
                    </button>
                  </div>
                  {Object.keys(endpointData?.channelEndpoints ?? {}).length > 0 ? (
                    <div className="downlink-override-list">
                      {Object.entries(endpointData.channelEndpoints).map(
                        ([channelCode, url]) => (
                          <div className="downlink-override-item" key={channelCode}>
                            <span className="ccm-action-code">{channelCode}</span>
                            <span className="mono downlink-override-url" title={url}>
                              {url}
                            </span>
                            <div className="downlink-override-actions">
                              <button
                                type="button"
                                className="ghost"
                                disabled={probeBusyKey === channelCode}
                                onClick={() =>
                                  handleProbeEndpoint(channelCode, channelCode, url)
                                }
                              >
                                {probeBusyKey === channelCode ? "探测中…" : "探测"}
                              </button>
                              <button
                                type="button"
                                className="ghost"
                                disabled={endpointSaving}
                                onClick={() => handleRemoveChannelOverride(channelCode)}
                              >
                                移除
                              </button>
                            </div>
                          </div>
                        ),
                      )}
                    </div>
                  ) : (
                    <small className="downlink-routing-meta">
                      暂无渠道专属分流，未命中智能路由的下行共用上方全局默认回调地址。
                    </small>
                  )}
                </form>
                {endpointNotice && (
                  <p className="public-control-notice downlink-routing-feedback" role="status">
                    {endpointNotice}
                  </p>
                )}
                {endpointError && (
                  <p className="public-control-error downlink-routing-feedback" role="alert">
                    {endpointError}
                  </p>
                )}
              </div>
            </DownlinkSmartRoutingPanel>
          </div>
        )}

        {activeView === "tasks" && (
          <>
            {/* 任务页极薄 1 行本机染色状态条：日常绑定、改地址、探测、开关染色零切页 */}
            <div
              className={`sr-task-ribbon${
                myWorkstation ? " is-bound" : " is-unbound"
              }`}
            >
              {myWorkstation ? (
                <>
                  <div className="sr-task-ribbon-left">
                    <span
                      className={`sr-ribbon-status${
                        myWorkstation.enabled === 1 &&
                        myWorkstation.lineageEnabled === 1 &&
                        smartEnabled
                          ? " is-active"
                          : ""
                      }`}
                    >
                      <span className="sr-ribbon-dot" aria-hidden="true" />
                      <span>我的染色：{myWorkstation.devName}</span>
                    </span>
                    <span
                      className="sr-ribbon-url mono"
                      title={myWorkstation.callbackUrl}
                    >
                      {abbreviateEndpointWithPath(myWorkstation.callbackUrl)}
                    </span>
                    <button
                      type="button"
                      className="link-button"
                      onClick={() =>
                        setQuickBindModal({
                          open: true,
                          mode: "quick-self",
                          workstation: myWorkstation,
                        })
                      }
                    >
                      改地址
                    </button>
                    <button
                      type="button"
                      className="link-button"
                      disabled={probeBusyKey === "ribbon-me"}
                      onClick={() =>
                        handleProbeEndpoint(
                          "ribbon-me",
                          "",
                          myWorkstation.callbackUrl,
                        )
                      }
                    >
                      {probeBusyKey === "ribbon-me" ? "探测中…" : "探测"}
                    </button>
                    {endpointUrl && (
                      <>
                        <span className="sr-ribbon-sep" aria-hidden="true">|</span>
                        <span className="sr-ribbon-fallback" title={endpointUrl}>
                          兜底：<span className="mono">{abbreviateEndpointWithPath(endpointUrl)}</span>
                          {advancedRuleCount > 0 && ` · 另含 ${advancedRuleCount} 条高级规则`}
                        </span>
                      </>
                    )}
                  </div>
                  <div className="sr-task-ribbon-right">
                    <label className="sr-ribbon-toggle">
                      <input
                        type="checkbox"
                        checked={
                          myWorkstation.enabled === 1 &&
                          myWorkstation.lineageEnabled === 1 &&
                          smartEnabled
                        }
                        disabled={ribbonLineageBusy}
                        onChange={(e) => handleRibbonToggleLineage(e.target.checked)}
                      />
                      <span>血缘染色</span>
                    </label>
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => setDryRunModalOpen(true)}
                    >
                      🧪 测算
                    </button>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => setActiveView("routing")}
                    >
                      路由配置 →
                    </button>
                  </div>
                </>
              ) : (
                <>
                  <div className="sr-task-ribbon-left">
                    <span className="sr-ribbon-warn-title">⚡ 尚未绑定本机工作站</span>
                    {currentClientIp && (
                      <span className="sr-ribbon-url mono">本机 IP {currentClientIp}</span>
                    )}
                    <span className="sr-ribbon-fallback">
                      绑定后，你发起的业务产生的下行会自动染色回推本机
                      {endpointUrl ? `（当前兜底 ${abbreviateEndpointWithPath(endpointUrl)}）` : ""}
                    </span>
                  </div>
                  <div className="sr-task-ribbon-right">
                    <button
                      type="button"
                      className="primary"
                      onClick={() =>
                        setQuickBindModal({
                          open: true,
                          mode: "quick-self",
                          workstation: null,
                        })
                      }
                    >
                      ⚡ 快速绑定本机
                    </button>
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => setDryRunModalOpen(true)}
                    >
                      🧪 测算
                    </button>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => setActiveView("routing")}
                    >
                      全部路由 →
                    </button>
                  </div>
                </>
              )}
            </div>

            {probeResult && (
              <div
                className={`downlink-probe-result sr-ribbon-probe ${
                  probeResult.reachable ? "is-ok" : "is-fail"
                }`}
                role="status"
              >
                <strong>
                  {probeResult.reachable ? "✓ 探测可达" : "✕ 探测不可达"}
                </strong>
                <span>{probeResult.summary}</span>
                <span className="mono">{probeResult.url}</span>
                <button
                  type="button"
                  className="ghost inline-copy-btn"
                  style={{ marginLeft: "auto" }}
                  onClick={() => setProbeResult(null)}
                >
                  关闭
                </button>
                {probeResult.error && <small>{probeResult.error}</small>}
              </div>
            )}

        {(endpointMissing || dispatcherDisabled) && (
          <div className="downlink-alert-banner" role="alert">
            <strong>下行投递提醒：</strong>
            <span>
              {endpointMissing
                ? "当前未配置回调地址（TICKET_SYSTEM_DOWNLINK_URL），新任务将无法送出。"
                : ""}
              {endpointMissing && dispatcherDisabled ? " " : ""}
              {dispatcherDisabled
                ? "Outbox 调度器当前处于关闭状态，待发送队列不会自动消化。"
                : ""}
            </span>
          </div>
        )}

        <div
          className={`message-filter-bar collapsible downlink-filter-bar${
            advancedExpanded ? " is-expanded" : ""
          }`}
        >
          <MessageCodeCombobox
            id="downlink-message-code"
            label="报文号"
            value={downlinkFilters.messageCode}
            onChange={(value) => updateDownlinkFilter("messageCode", value)}
            options={downlinkMessageCodeOptions}
            placeholder="输入或选择下行报文号"
          />
          <label className="filter-field" htmlFor="downlink-filter-package">
            <span>票据包号</span>
            <input
              id="downlink-filter-package"
              className="mono"
              value={downlinkFilters.packageNo}
              onChange={(event) =>
                updateDownlinkFilter("packageNo", event.target.value)
              }
              placeholder="输入包号片段"
              autoComplete="off"
            />
          </label>
          <FilterCombobox
            id="downlink-filter-target"
            label="目标渠道"
            value={downlinkFilters.targetParticipantCode}
            onChange={(value) =>
              updateDownlinkFilter("targetParticipantCode", value)
            }
            emptyLabel="全部渠道"
            options={downlinkChannelOptions}
          />
          <label className="filter-field" htmlFor="downlink-filter-error">
            <span>错误码 / 失败原因</span>
            <input
              id="downlink-filter-error"
              value={downlinkFilters.errorKeyword ?? ""}
              onChange={(event) =>
                updateDownlinkFilter("errorKeyword", event.target.value)
              }
              placeholder="输入 HTTP 状态或错误关键词"
              autoComplete="off"
            />
          </label>
          {advancedExpanded && (
            <>
              <label className="filter-field" htmlFor="downlink-filter-message-id">
                <span>消息 ID / 原消息 ID</span>
                <input
                  id="downlink-filter-message-id"
                  className="mono"
                  value={downlinkFilters.messageId ?? ""}
                  onChange={(event) =>
                    updateDownlinkFilter("messageId", event.target.value)
                  }
                  placeholder="输入 33 位消息 ID 片段"
                  autoComplete="off"
                />
              </label>
              <FilterCombobox
                id="downlink-task-type"
                label="任务类型"
                value={downlinkFilters.taskType}
                onChange={(value) => updateDownlinkFilter("taskType", value)}
                emptyLabel="全部类型"
                options={Object.entries(DOWNLINK_TASK_TYPE_LABELS).map(
                  ([code, label]) => ({
                    value: code,
                    primary: label,
                    secondary: code,
                  }),
                )}
              />
              <FilterCombobox
                id="downlink-send-status"
                label="发送状态"
                value={downlinkFilters.sendStatus}
                onChange={(value) => updateDownlinkFilter("sendStatus", value)}
                emptyLabel="全部状态"
                options={Object.entries(SEND_LABELS)
                  .filter(([code]) => code !== "NOT_REQUIRED")
                  .map(([code, label]) => ({
                    value: code,
                    primary: label,
                    secondary: code,
                  }))}
              />
              <label className="filter-field" htmlFor="downlink-filter-date">
                <span>业务日期</span>
                <DatePicker
                  id="downlink-filter-date"
                  value={downlinkFilters.businessDate}
                  ariaLabel="业务日期"
                  onChange={(nextDate) =>
                    updateDownlinkFilter("businessDate", nextDate)
                  }
                />
              </label>
              <SubrangeRangeFields
                idPrefix="downlink-filter"
                filters={downlinkFilters}
                onChange={updateDownlinkFilter}
              />
            </>
          )}
          <div className="filter-bar-actions">
            <button
              type="button"
              className={`filter-more-toggle${
                activeAdvancedCount > 0 ? " has-active" : ""
              }`}
              aria-expanded={advancedExpanded}
              title={
                activeAdvancedCount > 0
                  ? `已启用 ${activeAdvancedCount} 项更多条件`
                  : "展开任务类型、发送状态、业务日期和子票区间条件"
              }
              onClick={() => setAdvancedExpanded((current) => !current)}
            >
              {advancedExpanded ? "收起" : "展开"}
              {!advancedExpanded && activeAdvancedCount > 0 && (
                <span className="filter-more-count">{activeAdvancedCount}</span>
              )}
              <span className="filter-more-caret" aria-hidden="true">
                {advancedExpanded ? "▴" : "▾"}
              </span>
            </button>
            <button
              type="button"
              className="ghost filter-reset"
              onClick={() => {
                if (resetDownlinkFilters) {
                  resetDownlinkFilters();
                } else {
                  applyDownlinkQuickFilter({ ...EMPTY_DOWNLINK_FILTERS });
                }
              }}
            >
              重置筛选
            </button>
          </div>
        </div>

        <div className="downlink-toolbar-row">
          <div
            className="downlink-status-chips"
            role="group"
            aria-label="发送状态快捷筛选"
          >
            {DOWNLINK_STATUS_CHIPS.map((chip) => {
              const active = downlinkFilters.sendStatus === chip.key;
              const count = Number(effectiveStatusCounts[chip.countKey] ?? 0);
              return (
                <button
                  key={chip.key || "ALL"}
                  type="button"
                  aria-pressed={active}
                  className={`downlink-status-chip ${chip.tone}${
                    active ? " is-active" : ""
                  }`}
                  title={
                    chip.key === ""
                      ? "查看全部状态任务"
                      : active
                        ? `点击取消「${chip.label}」筛选`
                        : `点击仅看「${chip.label}」任务`
                  }
                  onClick={() =>
                    applyDownlinkQuickFilter({
                      sendStatus: chip.key === "" ? "" : active ? "" : chip.key,
                    })
                  }
                >
                  <span>{chip.label}</span>
                  <strong>{count}</strong>
                </button>
              );
            })}
          </div>
        </div>

        {!selectedTask && downlinks.length > 0 && (
          <DetailHint label="下发任务详情" />
        )}

        <div className="table-wrap" data-scroll-key="downlinks">
          <table>
            <thead>
              <tr>
                <th>时间</th>
                <th>报文</th>
                <th>目标机构</th>
                <th>发送状态</th>
                <th>最近错误 / 原因</th>
                <th>票据包号</th>
                <th>子票区间</th>
                <th>类型</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {downlinks.map((task) => {
                const operable =
                  task.sendStatus === "PENDING" ||
                  task.sendStatus === "RETRY_WAIT";
                const messageName =
                  MESSAGE_LABELS[task.messageCode] ??
                  task.messageCode ??
                  "未知报文";
                const errorLabel = task.lastErrorCode
                  ? downlinkErrorLabel(task.lastErrorCode)
                  : "";
                const errorDetail = task.lastErrorMessage?.trim() || "";
                return (
                  <tr
                    key={task.id}
                    data-row-key={task.id}
                    data-radial-row="true"
                    className={[
                      task.id === selectedTaskId ? "selected" : "",
                      radialMenu.open && radialMenu.task?.id === task.id
                        ? "is-radial-target"
                        : "",
                      String(task.id) === highlightedRowKey
                        ? "is-returned"
                        : "",
                    ]
                      .filter(Boolean)
                      .join(" ")}
                    onClick={() => loadDownlinkDetail(task.id)}
                    onContextMenu={(event) => {
                      if (shouldBypassRadialMenu(event)) return;
                      event.preventDefault();
                      setRadialMenu({
                        open: true,
                        x: event.clientX,
                        y: event.clientY,
                        task,
                      });
                    }}
                  >
                    <TimeCell value={task.scheduledAt} />
                    <td className="downlink-message-cell">
                      <div className="downlink-message-head">
                        <strong title={messageName}>{messageName}</strong>
                        <span
                          className="message-type-code mono"
                          title={task.messageCode}
                        >
                          {messageTypeCode(task.messageCode)}
                        </span>
                      </div>
                      {task.originalMessageCode && (
                        <small
                          className="mono"
                          title={`原报文 ${task.originalMessageCode} ${
                            MESSAGE_LABELS[task.originalMessageCode] ?? ""
                          }${
                            task.originalMessageId
                              ? ` · 原消息 ${task.originalMessageId}`
                              : ""
                          }`.trim()}
                        >
                          原 {messageTypeCode(task.originalMessageCode)}{" "}
                          {MESSAGE_LABELS[task.originalMessageCode] ?? ""}
                        </small>
                      )}
                    </td>
                    <td className="downlink-target-cell">
                      <strong className="mono">
                        {task.targetParticipantCode ?? "-"}
                      </strong>
                      <small title={task.targetParticipantName ?? "未登记名称"}>
                        {task.targetParticipantName ?? "未登记名称"}
                      </small>
                    </td>
                    <td
                      title={`已发送尝试 ${task.attemptCount ?? 0} 次；自动重试 ${task.retryCount ?? 0}/${task.maxRetryCount ?? 0}，手动重发会重置自动重试次数`}
                    >
                      <StatusPill
                        value={task.sendStatus}
                        labels={SEND_LABELS}
                      />
                      <small>尝试 {task.attemptCount ?? 0} 次</small>
                    </td>
                    <td
                      className="downlink-error-cell"
                      title={
                        [task.lastErrorCode, errorDetail]
                          .filter(Boolean)
                          .join("：") || "无错误"
                      }
                    >
                      {task.lastErrorCode || errorDetail ? (
                        <>
                          <div className="downlink-error-head">
                            <span className="downlink-error-label">
                              {errorLabel || "发送失败"}
                            </span>
                            {task.lastErrorCode &&
                              errorLabel !== task.lastErrorCode && (
                                <code className="downlink-error-code mono">
                                  {task.lastErrorCode}
                                </code>
                              )}
                          </div>
                          {errorDetail && (
                            <span className="downlink-error-reason">
                              {errorDetail}
                            </span>
                          )}
                        </>
                      ) : (
                        <span className="muted">-</span>
                      )}
                    </td>
                    <td
                      className={`mono ${
                        task.businessPackageNo ? "bill-package-cell" : ""
                      }`.trim()}
                      title={task.businessPackageNo ?? ""}
                    >
                      <BillPackageLink
                        packageNo={task.businessPackageNo}
                        subrange={task.businessSubrange}
                        onOpenBill={onOpenBill}
                        rowKey={task.id}
                      />
                    </td>
                    <td className="mono">
                      {formatSubrange(task.businessSubrange) || "-"}
                    </td>
                    <td>
                      {DOWNLINK_TASK_TYPE_LABELS[task.taskType] ??
                        task.taskType ??
                        "-"}
                    </td>
                    <td>
                      <div
                        className="operation-group compact-actions failure-row-actions downlink-row-actions"
                        onClick={(event) => event.stopPropagation()}
                      >
                        {operable && (
                          <>
                            <button
                              type="button"
                              className="ghost"
                              disabled={downlinkLoadingId === task.id}
                              onClick={() => rescheduleDownlink(task)}
                            >
                              改期
                            </button>
                            <button
                              type="button"
                              className="ghost danger-action"
                              disabled={downlinkLoadingId === task.id}
                              onClick={() => cancelDownlink(task)}
                            >
                              取消
                            </button>
                          </>
                        )}
                        {task.sendStatus === "FAILED" && (
                          <button
                            type="button"
                            className="ghost"
                            disabled={downlinkLoadingId === task.id}
                            onClick={() => resendDownlink(task)}
                          >
                            重发
                          </button>
                        )}
                        {task.messageInstanceId && (
                          <button
                            type="button"
                            className="ghost"
                            title="查看该任务下发的报文头与完整 XML"
                            onClick={() =>
                              openTaskMessageDrawer(
                                task.messageInstanceId,
                                task.originalMessageCode ?? null,
                              )
                            }
                          >
                            报文
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                );
              })}
              {downlinks.length === 0 && (
                <tr>
                  <td colSpan="9" className="empty">
                    当前筛选条件下没有下行任务
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <PaginationBar
          total={downlinkTotal}
          page={downlinkPage}
          pageSize={downlinkPageSize}
          onPageChange={setDownlinkPage}
          onPageSizeChange={(size) => {
            setDownlinkPageSize(size);
            setDownlinkPage(0);
          }}
        >
          <span>共 {downlinkTotal} 条</span>
          <small>
            当前 {rangeStart}-{rangeEnd} · 积压 {downlinkBacklog.queued ?? 0} 条 ·
            最老等待 {formatAge(downlinkBacklog.oldestPendingAgeSeconds)}
          </small>
        </PaginationBar>
          </>
        )}
      </div>

      <aside className="panel detail-panel downlink-detail-panel">
        {!selectedTask && (
          <>
            <h2>下发任务详情</h2>
            <p className="empty">
              点击左侧任意任务，查看下行计划、发送尝试和人工操作记录
            </p>
          </>
        )}
        {selectedTask && (
          <>
            <div className="failure-detail-heading downlink-detail-heading">
              <div>
                <p className="eyebrow">
                  任务 #{selectedTask.id} · 计划 {selectedTask.planId ?? "-"}
                </p>
                <h2>下发任务详情</h2>
                <p className="mono detail-copy-row">
                  <span>{selectedTask.messageId ?? "无消息标识"}</span>
                  {selectedTask.messageId && copyXml && (
                    <button
                      type="button"
                      className="ghost inline-copy-btn"
                      onClick={() => copyXml(selectedTask.messageId, "消息 ID 已复制")}
                    >
                      复制
                    </button>
                  )}
                </p>
              </div>
              <div className="detail-heading-actions">
                {(selectedTask.messageInstanceId || selectedTask.businessCaseId) && (
                  <button
                    type="button"
                    className="gt-trigger-btn"
                    onClick={() =>
                      setTraceTarget({
                        messageInstanceId: selectedTask.messageInstanceId ?? null,
                        businessCaseId: selectedTask.messageInstanceId
                          ? null
                          : selectedTask.businessCaseId,
                      })
                    }
                    title="打开实景报文链路泳道追踪器"
                  >
                    ⚡ 链路追踪
                  </button>
                )}
                <StatusPill
                  value={selectedTask.sendStatus}
                  labels={SEND_LABELS}
                />
                <button
                  type="button"
                  className="ghost panel-close"
                  aria-label="关闭下发任务详情"
                  onClick={onCloseDetail}
                >
                  关闭
                </button>
              </div>
            </div>

            <div className="operation-group downlink-detail-actions">
              {selectedTask.messageInstanceId && (
                <button
                  type="button"
                  className="secondary"
                  onClick={() => openTaskMessageDrawer()}
                >
                  查看下行报文 XML
                </button>
              )}
              {selectedTask.messageInstanceId && onOpenMessage && (
                <button
                  type="button"
                  className="ghost"
                  onClick={() =>
                    onOpenMessage(selectedTask.messageInstanceId, {
                      sourceRowKey: selectedTask.id,
                    })
                  }
                >
                  在报文查询中打开（看对话链）→
                </button>
              )}
              {selectedOperable && (
                <button
                  type="button"
                  disabled={downlinkLoadingId === selectedTask.id}
                  onClick={() => rescheduleDownlink(selectedTask)}
                >
                  改期
                </button>
              )}
              {selectedOperable && (
                <button
                  type="button"
                  className="ghost danger-action"
                  disabled={downlinkLoadingId === selectedTask.id}
                  onClick={() => cancelDownlink(selectedTask)}
                >
                  取消任务
                </button>
              )}
              {selectedTask.sendStatus === "FAILED" && (
                <button
                  type="button"
                  disabled={downlinkLoadingId === selectedTask.id}
                  onClick={() => resendDownlink(selectedTask)}
                >
                  手动重发
                </button>
              )}
              {selectedPlanCancelable && (
                <button
                  type="button"
                  className="ghost danger-action"
                  disabled={Boolean(downlinkBatchBusy)}
                  onClick={() => cancelDownlinkPlan(selectedPlan)}
                >
                  {downlinkBatchBusy === "cancel-plan" ? "计划取消中…" : "取消整个计划"}
                </button>
              )}
              {!selectedOperable &&
                selectedTask.sendStatus !== "FAILED" &&
                !selectedPlanCancelable && (
                  <span className="muted">该任务已结束，无可用调度操作</span>
                )}
            </div>

            {(selectedTask.lastErrorCode || selectedTask.lastErrorMessage) && (
              <div className="failure-error-summary">
                <div className="failure-error-summary-head">
                  <div className="failure-error-summary-title">
                    <span className="failure-stage">最近发送错误</span>
                    <strong>
                      {selectedTask.lastErrorCode
                        ? downlinkErrorLabel(selectedTask.lastErrorCode)
                        : "发送失败"}
                    </strong>
                    {selectedTask.lastErrorCode && (
                      <code className="failure-error-code-tag mono">
                        {selectedTask.lastErrorCode}
                      </code>
                    )}
                  </div>
                  {copyXml && (
                    <button
                      type="button"
                      className="ghost failure-copy-summary"
                      onClick={() =>
                        copyXml(
                          buildDownlinkSummaryText(selectedTask, selectedPlan),
                          "下行异常摘要已复制",
                        )
                      }
                    >
                      复制摘要
                    </button>
                  )}
                </div>
                <p>{selectedTask.lastErrorMessage ?? "无错误说明"}</p>
              </div>
            )}

            <dl className="metadata downlink-metadata">
              <div>
                <dt>报文号</dt>
                <dd>
                  <strong className="message-type-code mono">
                    {messageTypeCode(selectedTask.messageCode)}
                  </strong>{" "}
                  {MESSAGE_LABELS[selectedTask.messageCode] ??
                    selectedTask.messageCode ??
                    "未知报文"}
                </dd>
              </div>
              <div>
                <dt>原报文号</dt>
                <dd title={selectedTask.originalMessageId ?? ""}>
                  {selectedTask.originalMessageCode ? (
                    <>
                      <strong className="message-type-code mono">
                        {messageTypeCode(selectedTask.originalMessageCode)}
                      </strong>{" "}
                      {MESSAGE_LABELS[selectedTask.originalMessageCode] ??
                        selectedTask.originalMessageCode}
                      {selectedTask.originalMessageId && (
                        <small>
                          <a
                            className="link-button"
                            href={`#messages?messageId=${encodeURIComponent(selectedTask.originalMessageId)}`}
                          >
                            查看原报文 →
                          </a>
                        </small>
                      )}
                    </>
                  ) : (
                    "-"
                  )}
                </dd>
              </div>
              <div>
                <dt>任务类型</dt>
                <dd>
                  {DOWNLINK_TASK_TYPE_LABELS[selectedTask.taskType] ??
                    selectedTask.taskType ??
                    "-"}
                </dd>
              </div>
              <div>
                <dt>目标机构</dt>
                <dd>
                  <strong className="mono">
                    {selectedTask.targetParticipantCode ?? "-"}
                  </strong>
                  <small>
                    {selectedTask.targetParticipantName ?? "未登记名称"}
                  </small>
                </dd>
              </div>
              <div className="downlink-metadata-wide">
                <dt>回调地址与路由命中</dt>
                <dd>
                  <div className="sr-route-badge-row">
                    {selectedTask.routeMatchLabel && (
                      <span
                        className={`sr-pill ${routeMatchPillClass(
                          selectedTask.routeMatchType,
                        )}`}
                      >
                        {selectedTask.routeMatchLabel}
                      </span>
                    )}
                    <span
                      className="mono detail-copy-row"
                      title={selectedTask.endpointUrl ?? ""}
                    >
                      <span>{selectedTask.endpointUrl || "未配置"}</span>
                      {selectedTask.endpointUrl && copyXml && (
                        <button
                          type="button"
                          className="ghost inline-copy-btn"
                          onClick={() =>
                            copyXml(selectedTask.endpointUrl, "回调地址已复制")
                          }
                        >
                          复制
                        </button>
                      )}
                    </span>
                  </div>
                  {selectedTask.sendStatus !== "CANCELED" &&
                    selectedPlan?.planStatus !== "CANCELED" &&
                    (smartRoutingData?.workstations?.length ?? 0) > 0 && (
                      <div className="sr-reassign-bar">
                        <FilterCombobox
                          id={`downlink-reassign-${selectedTask.id}`}
                          ariaLabel="选择改派目标工作站"
                          value={reassignTarget || "__AUTO__"}
                          onChange={setReassignTarget}
                          includeEmpty={false}
                          fieldClassName="sr-reassign-combobox"
                          options={[
                            {
                              value: "__AUTO__",
                              primary: "恢复按最新智能路由自动解析并重发",
                              secondary: "清除单条人工改派锁定",
                            },
                            ...smartRoutingData.workstations.map((ws) => ({
                              value: String(ws.id),
                              primary: `改派给 ${ws.devName}`,
                              secondary: ws.callbackUrl,
                            })),
                          ]}
                        />
                        <button
                          type="button"
                          className="secondary"
                          disabled={reassignBusy}
                          onClick={() => handleReassignTask(selectedTask)}
                        >
                          {reassignBusy ? "改派中…" : "改派并重发"}
                        </button>
                      </div>
                    )}
                  {reassignFeedback && (
                    <small style={{ color: "#184b8c", fontWeight: 600 }}>
                      {reassignFeedback}
                    </small>
                  )}
                </dd>
              </div>
              <div>
                <dt>计划状态</dt>
                <dd>
                  {DOWNLINK_PLAN_STATUS_LABELS[selectedPlan?.planStatus] ??
                    selectedPlan?.planStatus ??
                    "-"}
                </dd>
              </div>
              <div>
                <dt>计划时间</dt>
                <dd>{formatTime(selectedTask.scheduledAt)}</dd>
              </div>
              <div>
                <dt>业务日期</dt>
                <dd>{selectedPlan?.businessDate ?? selectedTask.businessDate ?? "-"}</dd>
              </div>
              <div>
                <dt>自动重试</dt>
                <dd>
                  {selectedTask.retryCount ?? 0}/
                  {selectedTask.maxRetryCount ?? 0}
                  <small>手动重发会重置自动重试次数</small>
                </dd>
              </div>
              <div>
                <dt>依赖任务</dt>
                <dd className="mono">
                  {selectedTask.dependsOnOutboxId ? (
                    <button
                      type="button"
                      className="link-button mono"
                      onClick={() =>
                        loadDownlinkDetail(selectedTask.dependsOnOutboxId)
                      }
                    >
                      任务 #{selectedTask.dependsOnOutboxId} →
                    </button>
                  ) : (
                    "-"
                  )}
                </dd>
              </div>
              <div>
                <dt>顺序 / 优先级</dt>
                <dd>
                  {selectedTask.sequenceNo ?? "-"} /{" "}
                  {selectedTask.priority ?? "-"}
                </dd>
              </div>
              <div>
                <dt>创建时间</dt>
                <dd>{formatTime(selectedTask.createdAt)}</dd>
              </div>
              <div className="downlink-metadata-wide">
                <dt>票据包号</dt>
                <dd className="mono">
                  {selectedTask.businessPackageNo ? (
                    <BillPackageLink
                      packageNo={selectedTask.businessPackageNo}
                      subrange={selectedTask.businessSubrange}
                      onOpenBill={onOpenBill}
                      rowKey={selectedTask.id}
                    />
                  ) : (
                    "-"
                  )}
                </dd>
              </div>
              <div>
                <dt>子票区间</dt>
                <dd className="mono">
                  {formatSubrange(selectedTask.businessSubrange) || "-"}
                </dd>
              </div>
              {selectedTask.lastRescheduleReason && (
                <div className="downlink-metadata-wide">
                  <dt>最近改期原因</dt>
                  <dd>
                    {selectedTask.lastRescheduleReason}
                    <small>{formatTime(selectedTask.lastRescheduledAt)}</small>
                  </dd>
                </div>
              )}
            </dl>

            {selectedPlanTasks.length > 0 && (
              <>
                <div className="detail-section-title">
                  <h3>同计划任务链</h3>
                  <span className="muted">
                    共 {selectedPlanTasks.length} 步
                  </span>
                </div>
                <div className="downlink-plan-chain">
                  {selectedPlanTasks.map((planTask) => {
                    const isCurrent = planTask.id === selectedTask.id;
                    return (
                      <button
                        key={planTask.id}
                        type="button"
                        className={`downlink-plan-step${
                          isCurrent ? " is-current" : ""
                        }`}
                        onClick={() => loadDownlinkDetail(planTask.id)}
                      >
                        <span className="downlink-plan-seq mono">
                          #{planTask.sequenceNo ?? "-"}
                        </span>
                        <span className="downlink-plan-step-main">
                          <strong>
                            {MESSAGE_LABELS[planTask.messageCode] ??
                              planTask.messageCode ??
                              "未知报文"}
                          </strong>
                          <small className="mono">
                            {messageTypeCode(planTask.messageCode)} · 任务 #
                            {planTask.id}
                          </small>
                        </span>
                        <StatusPill
                          value={planTask.sendStatus}
                          labels={SEND_LABELS}
                        />
                      </button>
                    );
                  })}
                </div>
              </>
            )}

            <div className="detail-section-title">
              <h3>发送尝试</h3>
              <span className="muted">
                共 {selectedAttempts.length} 次（最新在前）
              </span>
            </div>
            {selectedAttempts.length === 0 && (
              <p className="muted">尚未发送，等待下行调度领取任务</p>
            )}
            <div className="downlink-attempt-list">
              {selectedAttempts.map((attempt, index) => {
                const prevAttempt = selectedAttempts[index + 1];
                const urlChanged =
                  Boolean(attempt.endpointUrl) &&
                  Boolean(prevAttempt?.endpointUrl) &&
                  attempt.endpointUrl !== prevAttempt.endpointUrl;
                const seqNo = selectedAttempts.length - index;
                return (
                  <article
                    key={attempt.id}
                    className={`downlink-attempt${index === 0 ? " latest" : ""}`}
                  >
                    <div className="downlink-attempt-head">
                      <strong>
                        第 {seqNo} 次
                        {attempt.attemptNo != null && attempt.attemptNo !== seqNo
                          ? `（本轮 #${attempt.attemptNo}）`
                          : ""}
                      </strong>
                      <StatusPill
                        value={attempt.resultStatus}
                        labels={SEND_LABELS}
                      />
                      <span className="downlink-attempt-meta">
                        HTTP {attempt.httpStatus ?? "-"}
                      </span>
                      <span className="downlink-attempt-meta">
                        耗时 {formatDuration(attempt.durationMs)}
                      </span>
                      <span className="downlink-attempt-time">
                        {formatTime(attempt.finishedAt ?? attempt.startedAt)}
                      </span>
                    </div>
                    {(attempt.endpointUrl || attempt.routeMatchLabel) && (
                      <div className="downlink-attempt-route">
                        {attempt.routeMatchLabel && (
                          <span
                            className={`sr-pill is-wrap ${routeMatchPillClass(
                              attempt.routeMatchType,
                            )}`}
                          >
                            {attempt.routeMatchLabel}
                          </span>
                        )}
                        <span className="mono downlink-attempt-url">
                          {attempt.endpointUrl || "未配置回调地址"}
                        </span>
                        {urlChanged && (
                          <span className="delivery-url-changed-tag">
                            较上次地址变更
                          </span>
                        )}
                        {attempt.endpointUrl && copyXml && (
                          <button
                            type="button"
                            className="ghost inline-copy-btn"
                            onClick={() =>
                              copyXml(attempt.endpointUrl, "投递地址已复制")
                            }
                          >
                            复制
                          </button>
                        )}
                      </div>
                    )}
                    <p>
                      {attempt.responseSummary ??
                        attempt.errorMessage ??
                        (attempt.errorCode
                          ? downlinkErrorLabel(attempt.errorCode)
                          : "-")}
                    </p>
                  </article>
                );
              })}
            </div>

            <div className="detail-section-title">
              <h3>操作记录</h3>
              <span className="muted">共 {selectedActions.length} 条</span>
            </div>
            {selectedActions.length === 0 && (
              <p className="muted">暂无人工改期、取消或重发记录</p>
            )}
            <div className="subject-event-list">
              {selectedActions.map((action) => (
                <article className="subject-event-card" key={action.id}>
                  <div className="subject-event-head">
                    <strong>
                      {DOWNLINK_ACTION_LABELS[action.actionType] ??
                        action.actionType}
                    </strong>
                    <span className="subject-event-key">
                      {SEND_LABELS[action.previousStatus] ??
                        action.previousStatus ??
                        "-"}{" "}
                      →{" "}
                      {SEND_LABELS[action.newStatus] ?? action.newStatus ?? "-"}
                    </span>
                    <span className="subject-event-time">
                      {formatTime(action.createdAt)}
                    </span>
                  </div>
                  <p className="downlink-action-reason">
                    {action.reason ?? "未填写原因"}
                  </p>
                </article>
              ))}
            </div>
          </>
        )}
      </aside>

      <MessageDetailDrawer
        open={messageDrawerOpen}
        detail={messageDrawerDetail}
        detailOriginalMessageCode={messageDrawerOriginalCode}
        loading={messageDrawerLoading}
        error={messageDrawerError}
        copyXml={copyXml}
        downloadXml={downloadXml}
        onOpenBill={onOpenBill}
        sourceLabel="来自异步下行任务的报文"
        hint="这里展示实际向外部回调发送的 191 字节报文头与完整 XML"
        headerExtra={
          onOpenMessage && messageDrawerDetail?.message?.id ? (
            <button
              type="button"
              className="ghost"
              onClick={() => {
                const msgId = messageDrawerDetail.message.id;
                messageDrawerRequestId.current += 1;
                setMessageDrawerOpen(false);
                setMessageDrawerDetail(null);
                onOpenMessage(msgId, { sourceRowKey: selectedTask?.id });
              }}
            >
              在报文查询中打开 →
            </button>
          ) : null
        }
        onClose={() => {
          messageDrawerRequestId.current += 1;
          setMessageDrawerOpen(false);
        }}
      />
      <MessageTraceSwimlaneModal
        open={Boolean(traceTarget)}
        messageInstanceId={traceTarget?.messageInstanceId ?? null}
        businessCaseId={traceTarget?.businessCaseId ?? null}
        onClose={() => setTraceTarget(null)}
        onOpenMessage={onOpenMessage}
        copyText={copyXml}
      />
      <WorkstationFormModal
        open={quickBindModal.open}
        mode={quickBindModal.mode}
        initialWorkstation={quickBindModal.workstation}
        currentClientIp={currentClientIp}
        externalChannels={endpointData?.externalChannels ?? []}
        onProbeUrl={handleProbeEndpoint}
        probeBusyKey={probeBusyKey}
        onSaved={(body) => {
          if (body && Array.isArray(body.workstations)) {
            setSmartRoutingData(body);
          } else {
            loadSmartRouting();
          }
          onRefreshDownlinks?.();
        }}
        onClose={() =>
          setQuickBindModal({ open: false, mode: "quick-self", workstation: null })
        }
      />
      <RouteDryRunModal
        open={dryRunModalOpen}
        externalChannels={endpointData?.externalChannels ?? []}
        onClose={() => setDryRunModalOpen(false)}
      />
      <RadialPieMenu
        open={radialMenu.open}
        x={radialMenu.x}
        y={radialMenu.y}
        title={
          radialMenu.task
            ? messageTypeCode(radialMenu.task.messageCode)
            : "任务操作"
        }
        subtitle={radialMenu.task ? `任务 #${radialMenu.task.id}` : ""}
        items={downlinkRadialItems}
        onClose={() =>
          setRadialMenu((prev) => ({ ...prev, open: false }))
        }
      />
    </section>
  );
}
