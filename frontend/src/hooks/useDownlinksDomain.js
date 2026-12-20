import { useCallback, useEffect, useRef, useState } from "react";
import { EMPTY_DOWNLINK_FILTERS } from "../constants/filters";
import { messageTypeCode, toLocalDateTimeInput } from "../utils/formatters";
import { startGuardedPoll } from "../utils/polling";
import { probeDomainChanged } from "../utils/watermark";
import {
  appendQueryFilter,
  filtersEqual,
  loadFailure,
  useLoadFeedback,
} from "./useLoadFeedback";

const SCOPED_FILTER_KEYS = [
  "taskType",
  "messageCode",
  "targetParticipantCode",
  "businessDate",
  "packageNo",
  "subrangeStart",
  "subrangeEnd",
  "errorKeyword",
];

const SCOPE_LABELS = {
  taskType: "任务类型",
  messageCode: "报文类型",
  targetParticipantCode: "目标渠道",
  businessDate: "业务日期",
  packageNo: "票据包号",
  subrangeStart: "子票起点",
  subrangeEnd: "子票终点",
  errorKeyword: "错误关键词",
};

function formatDownlinkScopeSummary(entries) {
  return entries
    .map(([key, value]) => `${SCOPE_LABELS[key] ?? key}=${value}`)
    .join("、");
}

/**
 * 异步下行台账领域 Hook（列表、筛选防抖、详情、改期、重发、批量重发/清理、取消与轮询）。
 */
export function useDownlinksDomain({
  activePage,
  autoRefresh,
  askForm,
  showNotice,
  clearNotice,
  reportLoadError,
  clearLoadError,
}) {
  const [downlinks, setDownlinks] = useState([]);
  const [downlinkTotal, setDownlinkTotal] = useState(0);
  const [downlinkPage, setDownlinkPage] = useState(0);
  const [downlinkPageSize, setDownlinkPageSize] = useState(20);
  const [downlinkFilters, setDownlinkFilters] = useState(EMPTY_DOWNLINK_FILTERS);
  const [appliedDownlinkFilters, setAppliedDownlinkFilters] = useState(
    EMPTY_DOWNLINK_FILTERS,
  );
  const [downlinkStatusCounts, setDownlinkStatusCounts] = useState({});
  const [downlinkFilteredStatusCounts, setDownlinkFilteredStatusCounts] =
    useState({});
  const [downlinkTargetOptions, setDownlinkTargetOptions] = useState([]);
  const [downlinkBacklog, setDownlinkBacklog] = useState({});
  const [downlinkMessageCodeOptions, setDownlinkMessageCodeOptions] = useState(
    [],
  );
  const [downlinkDetail, setDownlinkDetail] = useState(null);
  const [downlinkLoadingId, setDownlinkLoadingId] = useState(null);
  const [downlinkBatchBusy, setDownlinkBatchBusy] = useState(null);

  const listRequestId = useRef(0);
  const detailRequestId = useRef(0);
  const detailIdRef = useRef(null);

  useEffect(() => {
    detailIdRef.current = downlinkDetail?.task?.id ?? null;
  }, [downlinkDetail?.task?.id]);

  useEffect(() => {
    if (filtersEqual(downlinkFilters, appliedDownlinkFilters)) return undefined;
    const timer = window.setTimeout(() => {
      setAppliedDownlinkFilters({ ...downlinkFilters });
      setDownlinkPage(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [downlinkFilters, appliedDownlinkFilters]);

  const updateDownlinkFilter = useCallback((name, value) => {
    setDownlinkFilters((current) => ({ ...current, [name]: value }));
  }, []);

  const applyDownlinkQuickFilter = useCallback((patch) => {
    setDownlinkFilters((current) => {
      const next = { ...current, ...patch };
      setAppliedDownlinkFilters(next);
      return next;
    });
    setDownlinkPage(0);
  }, []);

  const resetDownlinkFilters = useCallback(() => {
    const next = { ...EMPTY_DOWNLINK_FILTERS };
    setDownlinkFilters(next);
    setAppliedDownlinkFilters(next);
    setDownlinkPage(0);
  }, []);

  const loadDownlinksRaw = useCallback(
    async (signal) => {
      const requestId = ++listRequestId.current;
      const params = new URLSearchParams({
        page: String(downlinkPage),
        size: String(downlinkPageSize),
      });
      for (const [name, value] of Object.entries(appliedDownlinkFilters)) {
        appendQueryFilter(params, name, value);
      }
      const response = await fetch(`/api/downlinks/page?${params.toString()}`, {
        signal,
      });
      if (requestId !== listRequestId.current) return;
      if (!response.ok) {
        throw loadFailure("/api/downlinks/page", response.status);
      }
      const page = await response.json();
      if (requestId !== listRequestId.current) return;
      const total = Number(page.total) || 0;
      setDownlinks(Array.isArray(page.items) ? page.items : []);
      setDownlinkTotal(total);
      setDownlinkStatusCounts(
        Object.fromEntries(
          (Array.isArray(page.statusCounts) ? page.statusCounts : []).map(
            (row) => [
              row.STATUS_NAME ?? row.status_name ?? "UNKNOWN",
              Number(row.STATUS_COUNT ?? row.status_count) || 0,
            ],
          ),
        ),
      );
      setDownlinkFilteredStatusCounts(page.filteredStatusCounts ?? {});
      setDownlinkTargetOptions(Array.isArray(page.targets) ? page.targets : []);
      setDownlinkBacklog(page.backlog ?? {});
      setDownlinkMessageCodeOptions(
        Array.from(
          new Set(
            (Array.isArray(page.messageCodes) ? page.messageCodes : [])
              .map(messageTypeCode)
              .filter((code) => code !== "-"),
          ),
        ).sort((left, right) => left.localeCompare(right)),
      );
      const lastPage = Math.max(0, Math.ceil(total / downlinkPageSize) - 1);
      if (downlinkPage > lastPage) {
        setDownlinkPage(lastPage);
      }
    },
    [appliedDownlinkFilters, downlinkPage, downlinkPageSize],
  );

  const loadDownlinks = useLoadFeedback(
    loadDownlinksRaw,
    "/api/downlinks/page",
    reportLoadError,
    clearLoadError,
    "downlinks",
  );

  const loadDownlinkDetail = useCallback(
    async (taskId, { silent = false } = {}) => {
      const requestId = ++detailRequestId.current;
      try {
        const response = await fetch(`/api/downlinks/${taskId}`);
        if (requestId !== detailRequestId.current) return;
        if (!response.ok) {
          if (!silent) showNotice("下发任务详情加载失败");
          return;
        }
        const data = await response.json();
        if (requestId !== detailRequestId.current) return;
        setDownlinkDetail(data);
      } catch {
        if (!silent && requestId === detailRequestId.current) {
          showNotice("下发任务详情加载失败，请检查网络连接");
        }
      }
    },
    [showNotice],
  );

  const closeDownlinkDetail = useCallback(() => {
    detailRequestId.current += 1;
    setDownlinkDetail(null);
  }, []);

  const rescheduleDownlink = useCallback(
    async (task) => {
      const defaultTime = toLocalDateTimeInput(
        new Date(Date.now() + 60 * 60_000),
      );
      const values = await askForm({
        title: "任务改期",
        message: `将下发任务 ${task.id} 调整到新的计划时间。改期会重新建立发送计划，请确认时间和原因。`,
        fields: [
          {
            name: "scheduledAt",
            label: "计划时间（本地时间）",
            type: "datetime-local",
            defaultValue: defaultTime,
          },
          {
            name: "reason",
            label: "改期原因",
            defaultValue: "联调计划调整",
          },
        ],
        confirmLabel: "确认改期",
      });
      if (!values) return;
      const scheduledAt = values.scheduledAt.trim();
      const reason = values.reason.trim();
      if (!scheduledAt || !reason) return;
      setDownlinkLoadingId(task.id);
      clearNotice();
      try {
        const params = new URLSearchParams({ scheduledAt, reason });
        const response = await fetch(
          `/api/downlinks/${task.id}/reschedule?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "任务改期失败");
        showNotice(`任务 ${task.id} 已改期`);
        await Promise.all([loadDownlinks(), loadDownlinkDetail(task.id)]);
      } catch (error) {
        showNotice(error.message);
      } finally {
        setDownlinkLoadingId(null);
      }
    },
    [askForm, clearNotice, loadDownlinkDetail, loadDownlinks, showNotice],
  );

  const resendDownlink = useCallback(
    async (task) => {
      const values = await askForm({
        title: "人工重发",
        message: `确认立即重发任务 ${task.id}？任务会重新进入待发送队列并重新建立 Outbox 记录。`,
        fields: [
          {
            name: "reason",
            label: "重发原因",
            defaultValue: "下行接口未返回 HTTP 2xx",
          },
        ],
        confirmLabel: "确认重发",
      });
      if (!values) return;
      const reason = values.reason.trim();
      if (!reason) return;
      setDownlinkLoadingId(task.id);
      clearNotice();
      try {
        const params = new URLSearchParams({ reason });
        const response = await fetch(
          `/api/downlinks/${task.id}/resend?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "任务重发失败");
        showNotice(`任务 ${task.id} 已重新进入待发送队列`);
        await Promise.all([loadDownlinks(), loadDownlinkDetail(task.id)]);
      } catch (error) {
        showNotice(error.message);
      } finally {
        setDownlinkLoadingId(null);
      }
    },
    [askForm, clearNotice, loadDownlinkDetail, loadDownlinks, showNotice],
  );

  const resendAllFailed = useCallback(async () => {
    if (downlinkBatchBusy) return;
    const activeEntries = SCOPED_FILTER_KEYS.map((key) => [
      key,
      String(appliedDownlinkFilters[key] ?? "").trim(),
    ]).filter(([, value]) => Boolean(value));
    const hasScopedFilters = activeEntries.length > 0;
    const targetFailedCount = hasScopedFilters
      ? Number(downlinkFilteredStatusCounts.FAILED ?? 0)
      : Number(downlinkStatusCounts.FAILED ?? 0);
    const scopeSummary = hasScopedFilters
      ? `（生效条件：${formatDownlinkScopeSummary(activeEntries)}）`
      : "";
    const values = await askForm({
      title: hasScopedFilters ? "按筛选条件批量重发失败任务" : "批量重发失败任务",
      message: hasScopedFilters
        ? `将按当前筛选条件${scopeSummary}（共命中 ${targetFailedCount} 条失败任务）优先从最新开始重发最多 200 条；所属计划已取消的任务会自动跳过。`
        : `将优先从最新失败任务开始重发最多 200 条（当前全部失败 ${targetFailedCount} 条）；所属计划已取消的任务会自动跳过。`,
      fields: [
        {
          name: "reason",
          label: "批量重发原因",
          defaultValue: hasScopedFilters
            ? "按筛选条件批量重发下行失败任务"
            : "批量处理下行发送失败任务",
        },
      ],
      confirmLabel: "确认批量重发",
    });
    if (!values) return;
    const reason = values.reason.trim();
    if (!reason) return;
    setDownlinkBatchBusy("resend");
    clearNotice();
    try {
      const params = new URLSearchParams({ reason, limit: "200" });
      for (const [key, value] of activeEntries) {
        appendQueryFilter(params, key, value);
      }
      const response = await fetch(
        `/api/downlinks/resend-failed?${params.toString()}`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) throw new Error(body.message ?? "批量重发失败");
      showNotice(
        `已重新入队 ${body.resent} 条，跳过 ${body.skipped} 条${
          body.hasMore ? "；仍有失败任务，可再次执行" : ""
        }`,
      );
      await loadDownlinks();
      if (detailIdRef.current) await loadDownlinkDetail(detailIdRef.current);
    } catch (error) {
      showNotice(error.message);
    } finally {
      setDownlinkBatchBusy(null);
    }
  }, [
    appliedDownlinkFilters,
    askForm,
    clearNotice,
    downlinkBatchBusy,
    downlinkFilteredStatusCounts.FAILED,
    downlinkStatusCounts.FAILED,
    loadDownlinkDetail,
    loadDownlinks,
    showNotice,
  ]);

  const cancelAllFailed = useCallback(async () => {
    if (downlinkBatchBusy) return;
    const activeEntries = SCOPED_FILTER_KEYS.map((key) => [
      key,
      String(appliedDownlinkFilters[key] ?? "").trim(),
    ]).filter(([, value]) => Boolean(value));
    const hasScopedFilters = activeEntries.length > 0;
    const targetFailedCount = hasScopedFilters
      ? Number(downlinkFilteredStatusCounts.FAILED ?? 0)
      : Number(downlinkStatusCounts.FAILED ?? 0);
    const scopeSummary = hasScopedFilters
      ? `（生效条件：${formatDownlinkScopeSummary(activeEntries)}）`
      : "";
    const values = await askForm({
      title: hasScopedFilters ? "按筛选条件清理失败任务" : "批量清理历史失败下行任务",
      message: hasScopedFilters
        ? `将把当前筛选命中的失败任务${scopeSummary}（共 ${targetFailedCount} 条，单次最多清理 1000 条）置为“已取消”，不再计入侧栏红标积压。`
        : `将把历史发送失败任务（当前共 ${targetFailedCount} 条，单次最多清理 1000 条）置为“已取消”，清理后不影响历史报文留痕。`,
      fields: [
        {
          name: "reason",
          label: "清理原因",
          defaultValue: hasScopedFilters
            ? "按筛选条件清理历史失败下行"
            : "清理历史联调失败下行积压",
        },
      ],
      confirmLabel: "确认批量清理",
      danger: true,
    });
    if (!values) return;
    const reason = values.reason.trim();
    if (!reason) return;
    setDownlinkBatchBusy("cancel-failed");
    clearNotice();
    try {
      const params = new URLSearchParams({ reason, limit: "1000" });
      for (const [key, value] of activeEntries) {
        appendQueryFilter(params, key, value);
      }
      const response = await fetch(
        `/api/downlinks/cancel-failed?${params.toString()}`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) throw new Error(body.message ?? "批量清理失败任务失败");
      showNotice(
        `已清理 ${body.canceled} 条失败任务，跳过 ${body.skipped} 条${
          body.hasMore ? "；仍有失败任务，可再次清理" : ""
        }`,
      );
      await loadDownlinks();
      if (detailIdRef.current) await loadDownlinkDetail(detailIdRef.current);
    } catch (error) {
      showNotice(error.message);
    } finally {
      setDownlinkBatchBusy(null);
    }
  }, [
    appliedDownlinkFilters,
    askForm,
    clearNotice,
    downlinkBatchBusy,
    downlinkFilteredStatusCounts.FAILED,
    downlinkStatusCounts.FAILED,
    loadDownlinkDetail,
    loadDownlinks,
    showNotice,
  ]);

  const cancelDownlink = useCallback(
    async (task) => {
      const values = await askForm({
        title: "取消下发任务",
        message: `确认取消尚未发送的任务 ${task.id}？已发送或正在发送的任务不能取消。`,
        fields: [
          { name: "reason", label: "取消原因", defaultValue: "联调任务取消" },
        ],
        confirmLabel: "确认取消",
        danger: true,
      });
      if (!values) return;
      const reason = values.reason.trim();
      if (!reason) return;
      setDownlinkLoadingId(task.id);
      clearNotice();
      try {
        const params = new URLSearchParams({ reason });
        const response = await fetch(
          `/api/downlinks/${task.id}/cancel?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "任务取消失败");
        showNotice(`任务 ${task.id} 已取消`);
        await Promise.all([loadDownlinks(), loadDownlinkDetail(task.id)]);
      } catch (error) {
        showNotice(error.message);
      } finally {
        setDownlinkLoadingId(null);
      }
    },
    [askForm, clearNotice, loadDownlinkDetail, loadDownlinks, showNotice],
  );

  const cancelDownlinkPlan = useCallback(
    async (plan) => {
      if (!plan?.id || downlinkBatchBusy) return;
      const values = await askForm({
        title: "取消下发计划",
        message: `确认取消计划 ${plan.id} 中尚未发送的任务？已发送任务不受影响。`,
        fields: [
          { name: "reason", label: "计划取消原因", defaultValue: "整体计划取消" },
        ],
        confirmLabel: "确认取消计划",
        danger: true,
      });
      if (!values) return;
      const reason = values.reason.trim();
      if (!reason) return;
      setDownlinkBatchBusy("cancel-plan");
      clearNotice();
      try {
        const params = new URLSearchParams({ reason });
        const response = await fetch(
          `/api/downlinks/plans/${plan.id}/cancel?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "计划取消失败");
        showNotice(
          `计划 ${plan.id} 已取消 ${body.canceledCount ?? 0} 个待发送任务`,
        );
        await loadDownlinks();
        if (detailIdRef.current) await loadDownlinkDetail(detailIdRef.current);
      } catch (error) {
        showNotice(error.message);
      } finally {
        setDownlinkBatchBusy(null);
      }
    },
    [
      askForm,
      clearNotice,
      downlinkBatchBusy,
      loadDownlinkDetail,
      loadDownlinks,
      showNotice,
    ],
  );

  const downlinkWatermarkRef = useRef(null);

  useEffect(() => {
    if (activePage !== "downlinks") return undefined;
    downlinkWatermarkRef.current = null;
    loadDownlinks();
    if (!autoRefresh) return undefined;
    return startGuardedPoll(async (signal) => {
      const changed = await probeDomainChanged(
        "downlinks",
        downlinkWatermarkRef,
        signal,
      );
      if (!changed) return;
      await Promise.all([
        loadDownlinks(signal),
        detailIdRef.current
          ? loadDownlinkDetail(detailIdRef.current, { silent: true })
          : Promise.resolve(),
      ]);
    }, 2000);
  }, [activePage, autoRefresh, loadDownlinks, loadDownlinkDetail]);

  return {
    downlinks,
    downlinkTotal,
    downlinkPage,
    downlinkPageSize,
    setDownlinkPage,
    setDownlinkPageSize,
    downlinkFilters,
    setDownlinkFilters,
    setAppliedDownlinkFilters,
    updateDownlinkFilter,
    applyDownlinkQuickFilter,
    resetDownlinkFilters,
    downlinkStatusCounts,
    setDownlinkStatusCounts,
    downlinkFilteredStatusCounts,
    downlinkTargetOptions,
    downlinkBacklog,
    downlinkMessageCodeOptions,
    downlinkDetail,
    downlinkLoadingId,
    downlinkBatchBusy,
    loadDownlinks,
    loadDownlinkDetail,
    closeDownlinkDetail,
    rescheduleDownlink,
    resendDownlink,
    resendAllFailed,
    cancelAllFailed,
    cancelDownlink,
    cancelDownlinkPlan,
  };
}
