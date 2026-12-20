import { useEffect, useMemo, useRef, useState } from "react";
import { BillDetailDrawer } from "../components/BillDetailDrawer";
import "../styles/dayEnd.css";
import { DayEndFileSet } from "../components/DayEndFileSet";
import { DayEndPipeline } from "../components/DayEndPipeline";
import { DayEndTriggerDialog } from "../components/DayEndTriggerDialog";
import { FilterCombobox } from "../components/FilterCombobox";
import { PaginationBar } from "../components/PaginationBar";
import { TimeCell } from "../components/TimeCell";
import { EMPTY_DAY_END_FILTERS } from "../constants/filters";
import {
  DAY_END_BUSINESS_TYPE_LABELS,
  DAY_END_JOB_LABELS,
  DAY_END_JOB_META,
  DAY_END_JOB_SEQUENCE,
  DAY_END_LEGACY_JOB_LABELS,
  DAY_END_RESULT_CODE_LABELS,
  DAY_END_RUN_MODE_LABELS,
  DAY_END_STATUS_LABELS,
} from "../constants/labels";
import {
  dayEndRunTone,
  formatDuration,
} from "../utils/formatters";
import { formatRangePair } from "../utils/subrange";

const dayEndJobLabel = (code) =>
  DAY_END_JOB_LABELS[code] ?? DAY_END_LEGACY_JOB_LABELS[code] ?? code;

const dayEndResultLabel = (code) =>
  DAY_END_RESULT_CODE_LABELS[code] ?? (code || "-");

const DAY_END_RESULT_MESSAGE_OVERRIDES = {
  PROMPT_PAYMENT_AUTO_REJECTED:
    "承兑人截至申请日日终未应答，系统自动拒付并恢复票据",
  MATURITY_PROMPT_PROCESSED: "到期票据已自动发起提示付款并完成清算",
  MATURITY_PROMPT_SKIPPED: "票据当前不满足到期提示付款条件",
};

const dayEndResultMessage = (item) => {
  if (item.resultCode === "DAY_END_ITEM_FAILED") {
    const raw = String(item.resultMessage ?? "").trim();
    return raw || "处理失败，原因见运行日志";
  }
  if (DAY_END_RESULT_MESSAGE_OVERRIDES[item.resultCode]) {
    return DAY_END_RESULT_MESSAGE_OVERRIDES[item.resultCode];
  }
  const message = String(item.resultMessage ?? "").trim();
  if (!message) return "";
  if (DAY_END_RESULT_CODE_LABELS[message]) {
    return DAY_END_RESULT_CODE_LABELS[message];
  }
  if (/^[A-Z0-9_]+$/.test(message)) {
    return "";
  }
  return message;
};

const dayEndObjectLabel = (item) => {
  if (item.packageNo) return item.packageNo;
  if (item.businessType === "FILE_SET") return "日终文件集";
  if (item.businessKey) return item.businessKey;
  return "-";
};

const dayEndSubrangeLabel = (item) => {
  if (item.rangeStartNo === null || item.rangeStartNo === undefined) {
    return "";
  }
  return formatRangePair({
    start: item.rangeStartNo,
    end: item.rangeEndNo ?? item.rangeStartNo,
  });
};

const DETAIL_TABS = [
  { key: "all", label: "全部" },
  { key: "failed", label: "失败", status: "FAILED" },
  { key: "skipped", label: "跳过", status: "SKIPPED" },
  { key: "success", label: "成功", status: "SUCCEEDED" },
];

const SWITCH_MODE_LABELS = {
  DAY_END: "日终切日",
  MANUAL_ADJUST: "人工调整",
  MANUAL: "手工切日",
};

const SWITCH_NOTIFY_LABELS = {
  SENT: "已下发",
  PARTIAL_FAILED: "部分失败",
  FAILED: "下发失败",
  SKIPPED: "未下发",
};

function formatCronClock(cron) {
  const parts = String(cron ?? "").trim().split(/\s+/);
  if (parts.length >= 3 && /^\d+$/.test(parts[1]) && /^\d+$/.test(parts[2])) {
    const hour = parts[2].padStart(2, "0");
    const minute = parts[1].padStart(2, "0");
    return `每日 ${hour}:${minute}`;
  }
  return cron || "—";
}

function parseFirstRunId(runIds) {
  const match = String(runIds ?? "").match(/\d+/);
  return match ? match[0] : "";
}

/**
 * 日终批处理工作台（方案 A：左侧纵向步骤轨 + 右侧联动明细，底部最近切日与排程双卡）。
 */
export function DayEndPage({
  dayEndRuns,
  dayEndPipeline,
  dayEndTotal,
  dayEndPage,
  dayEndPageSize,
  setDayEndPage,
  setDayEndPageSize,
  dayEndFilters,
  setDayEndFilters,
  dayEndDetail,
  dayEndLoading,
  dayEndExecuting,
  dayEndBusinessDate,
  currentBusinessDate,
  businessDateInfo,
  automationSettings,
  maturityPromptRunning,
  onRunMaturityPrompt,
  onOpenBusinessDateDialog,
  dayEndScope,
  setDayEndScope,
  dayEndSelectedJob,
  dayEndLastRefreshed,
  dayEndTriggerOpen,
  setDayEndTriggerOpen,
  selectDayEndJob,
  selectDayEndRun,
  triggerDayEnd,
  retryDayEndRun,
  cancelDayEndRun,
  dateControls,
}) {
  const [activeView, setActiveView] = useState("pipeline");
  const [detailTab, setDetailTab] = useState("all");
  const [detailKeyword, setDetailKeyword] = useState("");
  const [billDetailId, setBillDetailId] = useState(null);

  const nodes = useMemo(
    () =>
      DAY_END_JOB_SEQUENCE.map((code, index) => {
        const entry = dayEndPipeline.find((job) => job.code === code);
        const run = entry?.run ?? null;
        return {
          code,
          index,
          label: dayEndJobLabel(code),
          phase: DAY_END_JOB_META[code]?.phase ?? "日终任务",
          description:
            DAY_END_JOB_META[code]?.description ??
            "执行该日终任务并生成检查点。",
          run,
          tone: dayEndRunTone(run),
        };
      }),
    [dayEndPipeline],
  );

  const stats = useMemo(() => {
    let objects = 0;
    let success = 0;
    let failed = 0;
    let attention = 0;
    let running = 0;
    for (const node of nodes) {
      const run = node.run;
      if (!run) continue;
      objects += Number(run.totalCount ?? 0);
      success += Number(run.successCount ?? 0);
      failed += Number(run.failedCount ?? 0);
      if (node.tone === "warning" || node.tone === "failed") attention += 1;
      if (node.tone === "running" || node.tone === "queued") running += 1;
    }
    return {
      tasks: nodes.length,
      objects,
      success,
      failed,
      attention,
      running,
    };
  }, [nodes]);

  const completed = nodes.filter((node) =>
    ["success", "warning", "failed", "canceled"].includes(node.tone),
  ).length;
  const runningNode = nodes.find(
    (node) => node.tone === "running" || node.tone === "queued",
  );
  const firstAttentionNode = nodes.find(
    (node) => node.tone === "failed" || node.tone === "warning",
  );
  const progressPercent = nodes.length
    ? Math.round((completed / nodes.length) * 100)
    : 0;

  const selectedNode =
    nodes.find((node) => node.code === dayEndSelectedJob) ?? null;
  const detailRun = dayEndDetail?.run ?? null;
  const detailItems = dayEndDetail?.items ?? [];

  const pendingDetailTabRef = useRef(null);

  useEffect(() => {
    setDetailTab(pendingDetailTabRef.current ?? "all");
    pendingDetailTabRef.current = null;
    setDetailKeyword("");
    setBillDetailId(null);
  }, [detailRun?.id]);

  // 触发日终执行时自动切回当日编排，便于实时跟踪左侧步骤轨。
  useEffect(() => {
    if (dayEndExecuting) {
      setActiveView("pipeline");
    }
  }, [dayEndExecuting]);

  const itemCounts = useMemo(() => {
    const counts = { all: detailItems.length, failed: 0, skipped: 0, success: 0 };
    for (const item of detailItems) {
      if (item.itemStatus === "FAILED") counts.failed += 1;
      if (item.itemStatus === "SKIPPED") counts.skipped += 1;
      if (item.itemStatus === "SUCCEEDED") counts.success += 1;
    }
    return counts;
  }, [detailItems]);

  const visibleItems = useMemo(() => {
    const activeTab = DETAIL_TABS.find((tab) => tab.key === detailTab);
    const keyword = detailKeyword.trim().toLowerCase();
    return detailItems.filter((item) => {
      if (activeTab?.status && item.itemStatus !== activeTab.status) {
        return false;
      }
      if (!keyword) return true;
      return [
        item.packageNo,
        item.businessKey,
        DAY_END_BUSINESS_TYPE_LABELS[item.businessType],
        DAY_END_RESULT_CODE_LABELS[item.resultCode],
        item.resultMessage,
      ]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(keyword));
    });
  }, [detailItems, detailTab, detailKeyword]);

  const firstFailedItem = detailItems.find(
    (item) => item.itemStatus === "FAILED",
  );

  const updateFilter = (name, value) => {
    setDayEndFilters((current) => ({ ...current, [name]: value }));
    setDayEndPage(0);
  };

  const resetFilters = () => {
    setDayEndFilters({ ...EMPTY_DAY_END_FILTERS });
    setDayEndPage(0);
  };

  const openHistoryView = (clearJobFilter = false) => {
    if (clearJobFilter) {
      setDayEndScope("day");
      setDayEndFilters({ ...EMPTY_DAY_END_FILTERS });
      setDayEndPage(0);
    }
    setActiveView("history");
  };

  const handleSelectRun = (run) => {
    selectDayEndRun(run);
    setActiveView("pipeline");
  };

  const focusFirstAttention = () => {
    if (!firstAttentionNode) return;
    pendingDetailTabRef.current = "failed";
    setActiveView("pipeline");
    selectDayEndJob(firstAttentionNode);
    setDetailTab("failed");
  };

  const detailOrderNo = detailRun
    ? String(
        Math.max(0, DAY_END_JOB_SEQUENCE.indexOf(detailRun.jobCode)) + 1,
      ).padStart(2, "0")
    : "";
  const detailPhase = detailRun
    ? (DAY_END_JOB_META[detailRun.jobCode]?.phase ?? "日终任务")
    : "";
  const detailNote = detailRun
    ? (DAY_END_JOB_META[detailRun.jobCode]?.description ?? "")
    : "";

  const statusClass =
    detailRun?.runStatus === "SUCCEEDED"
      ? "ok"
      : detailRun?.runStatus === "FAILED"
        ? "bad"
        : detailRun?.runStatus === "PARTIAL_FAILED"
          ? "warn"
          : detailRun?.runStatus === "RUNNING"
            ? "running"
            : "muted";

  const progressTone = dayEndExecuting || stats.running > 0
    ? "is-running"
    : stats.failed > 0 || stats.attention > 0
      ? "is-warn"
      : completed === nodes.length && nodes.length > 0
        ? "is-ok"
        : "is-idle";

  const recentSwitches = Array.isArray(businessDateInfo?.recentSwitches)
    ? businessDateInfo.recentSwitches.slice(0, 5)
    : [];

  const jumpToSwitchRun = (runId) => {
    if (!runId) return;
    const targetHash = `#day-end?runId=${runId}`;
    if (window.location.hash === targetHash) {
      window.location.hash = "#day-end";
      window.requestAnimationFrame(() => {
        window.location.hash = targetHash;
      });
      return;
    }
    window.location.hash = targetHash;
  };

  return (
    <section className="day-end-page">
      <div className="day-end-control-bar" data-guide="day-end-date-bar">
        <div className="day-end-control-left">
          <div className="day-end-view-tabs" role="tablist" aria-label="日终视图">
            <button
              type="button"
              role="tab"
              aria-selected={activeView === "pipeline"}
              className={activeView === "pipeline" ? "active" : ""}
              onClick={() => setActiveView("pipeline")}
            >
              当日编排
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={activeView === "history"}
              data-guide="day-end-runs"
              className={activeView === "history" ? "active" : ""}
              onClick={() => openHistoryView(false)}
            >
              运行记录
              {dayEndTotal > 0 && <b>{dayEndTotal}</b>}
            </button>
          </div>

          <div
            className={`day-end-summary-pill ${progressTone}`}
            role="status"
            aria-live="polite"
          >
            {(dayEndExecuting || stats.running > 0) && (
              <span className="day-end-progress-spinner" aria-hidden="true" />
            )}
            <span className="day-end-summary-label">
              {runningNode
                ? `执行中：${runningNode.label}`
                : dayEndExecuting
                  ? "正在创建日终运行"
                  : completed === nodes.length && nodes.length > 0
                    ? "本日已完成"
                    : "整体进度"}
            </span>
            <span className="day-end-summary-bar" aria-hidden="true">
              <i
                style={{
                  width: `${
                    dayEndExecuting
                      ? Math.max(progressPercent, 8)
                      : progressPercent
                  }%`,
                }}
              />
            </span>
            <strong className="day-end-summary-count">
              {completed}/{nodes.length}
            </strong>
            {stats.failed > 0 && (
              <button
                type="button"
                className="day-end-summary-fail"
                onClick={focusFirstAttention}
                title="定位到失败任务明细"
              >
                失败 {stats.failed}
              </button>
            )}
          </div>
        </div>

        {dateControls && (
          <div className="day-end-control-right">{dateControls}</div>
        )}
      </div>

      {currentBusinessDate && dayEndBusinessDate !== currentBusinessDate && (
        <div className="day-end-history-hint" role="status">
          历史业务日期 {dayEndBusinessDate} 仅可查看运行记录；执行日终仅限当前票交所业务日期{" "}
          {currentBusinessDate}。
        </div>
      )}

      {activeView === "pipeline" ? (
        <>
        <div className="day-end-workspace" id="day-end-workspace">
          <DayEndPipeline
            nodes={nodes}
            selectedJob={dayEndSelectedJob}
            onSelect={selectDayEndJob}
            executing={dayEndExecuting}
            lastRefreshed={dayEndLastRefreshed}
            stats={stats}
          />

          <section className="panel day-end-detail">
            {detailRun ? (
              <>
                <div className="day-end-detail-head">
                  <div className="day-end-detail-head-main">
                    <div className="day-end-detail-title">
                      {detailOrderNo !== "00" && (
                        <span className="day-end-detail-order">
                          {detailOrderNo}
                        </span>
                      )}
                      <h2>{dayEndJobLabel(detailRun.jobCode)}</h2>
                      <span className={`day-end-status-pill ${statusClass}`}>
                        {DAY_END_STATUS_LABELS[detailRun.runStatus] ??
                          detailRun.runStatus}
                      </span>
                      {detailPhase && (
                        <span className="day-end-detail-phase">
                          {detailPhase}
                        </span>
                      )}
                    </div>
                    <p className="day-end-detail-meta">
                      运行 <b>#{detailRun.id}</b> ·{" "}
                      {DAY_END_RUN_MODE_LABELS[detailRun.runMode] ??
                        detailRun.runMode}
                      {" · "}
                      {detailRun.businessDate} · 耗时{" "}
                      <b>
                        {formatDuration(
                          detailRun.startedAt,
                          detailRun.finishedAt,
                        )}
                      </b>
                      {" · 处理 "}
                      <b>{detailRun.totalCount ?? 0}</b> 项（成功{" "}
                      <b className="is-ok">{detailRun.successCount ?? 0}</b> / 跳过{" "}
                      <b>{detailRun.skippedCount ?? 0}</b> / 失败{" "}
                      <b
                        className={
                          Number(detailRun.failedCount ?? 0) > 0 ? "is-bad" : ""
                        }
                      >
                        {detailRun.failedCount ?? 0}
                      </b>
                      ）
                      {detailRun.triggerReason
                        ? ` · ${detailRun.triggerReason}`
                        : ""}
                    </p>
                  </div>

                  <div className="day-end-detail-actions">
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => openHistoryView(true)}
                    >
                      查看本日运行记录
                    </button>
                    {(Number(detailRun.failedCount ?? 0) > 0 ||
                      detailRun.runStatus === "FAILED") && (() => {
                      const retryClosed =
                        Boolean(currentBusinessDate) &&
                        Boolean(detailRun.businessDate) &&
                        detailRun.businessDate !== currentBusinessDate;
                      return (
                        <button
                          type="button"
                          className="ghost day-end-retry-btn"
                          disabled={dayEndLoading || retryClosed}
                          title={
                            retryClosed
                              ? `仅允许重跑当前营业日（${currentBusinessDate}）的任务`
                              : undefined
                          }
                          onClick={() => retryDayEndRun(detailRun)}
                        >
                          重跑失败明细
                        </button>
                      );
                    })()}
                    {(detailRun.runStatus === "CREATED" ||
                      detailRun.runStatus === "RUNNING") && (
                      <button
                        type="button"
                        className="ghost day-end-cancel-btn"
                        disabled={dayEndLoading}
                        onClick={() => cancelDayEndRun(detailRun)}
                      >
                        取消剩余
                      </button>
                    )}
                  </div>
                </div>

                {detailRun.jobCode === "DAY_END_FILE_GENERATION" && (
                  <DayEndFileSet
                    key={detailRun.id}
                    runId={detailRun.id}
                    runStatus={detailRun.runStatus}
                    onOpenFile={(fileId) => {
                      window.location.hash = `#reconciliation?dayEndRunId=${detailRun.id}&fileId=${fileId}`;
                    }}
                  />
                )}

                {detailRun.runStatus === "FAILED" && detailRun.lastError && (
                  <div className="day-end-detail-alert" role="alert">
                    <span>
                      <b>任务执行异常</b> {detailRun.lastError}
                    </span>
                  </div>
                )}

                {firstFailedItem && (
                  <div className="day-end-detail-alert">
                    <span>
                      <b>{firstFailedItem.businessKey}</b>{" "}
                      {firstFailedItem.resultMessage || "处理失败"}
                    </span>
                    <button
                      type="button"
                      onClick={() => setDetailTab("failed")}
                    >
                      查看失败 →
                    </button>
                  </div>
                )}

                <div className="detail-filter-tabs">
                  {DETAIL_TABS.map((tab) => (
                    <button
                      key={tab.key}
                      type="button"
                      className={detailTab === tab.key ? "active" : ""}
                      onClick={() => setDetailTab(tab.key)}
                    >
                      {tab.label}
                      <b>{itemCounts[tab.key] ?? 0}</b>
                    </button>
                  ))}
                  <input
                    className="day-end-detail-search"
                    value={detailKeyword}
                    placeholder="搜索票据包号、结果或说明"
                    onChange={(event) => setDetailKeyword(event.target.value)}
                  />
                </div>

                <div className="table-wrap day-end-detail-table">
                  <table>
                    <thead>
                      <tr>
                        <th>处理对象 / 子票区间</th>
                        <th>业务类型</th>
                        <th>状态</th>
                        <th>结果与说明</th>
                        <th>完成时间</th>
                        <th>票据明细</th>
                      </tr>
                    </thead>
                    <tbody>
                      {visibleItems.map((item) => {
                        const subrange = dayEndSubrangeLabel(item);
                        const resultLabel = dayEndResultLabel(item.resultCode);
                        const resultMsg = dayEndResultMessage(item);
                        const showSubMsg =
                          resultMsg && resultMsg !== resultLabel;
                        return (
                          <tr
                            key={item.id}
                            className={`day-end-detail-row ${
                              item.billId ? "is-clickable" : ""
                            }`.trim()}
                            title={
                              item.billId ? "点击查看票据明细" : undefined
                            }
                            onClick={
                              item.billId
                                ? () => setBillDetailId(item.billId)
                                : undefined
                            }
                          >
                            <td
                              className="mono day-end-package-cell"
                              title={item.businessKey}
                            >
                              <span className="day-end-obj-main">
                                {dayEndObjectLabel(item)}
                              </span>
                              {subrange && (
                                <small className="day-end-obj-sub">
                                  {subrange}
                                </small>
                              )}
                            </td>
                            <td>
                              {DAY_END_BUSINESS_TYPE_LABELS[
                                item.businessType
                              ] ??
                                item.businessType ??
                                "-"}
                            </td>
                            <td>
                              <span
                                className={`day-end-item-status ${
                                  item.itemStatus === "FAILED"
                                    ? "bad"
                                    : item.itemStatus === "SKIPPED"
                                      ? "skip"
                                      : item.itemStatus === "SUCCEEDED"
                                        ? "ok"
                                        : "muted"
                                }`}
                              >
                                {DAY_END_STATUS_LABELS[item.itemStatus] ??
                                  item.itemStatus}
                              </span>
                            </td>
                            <td title={item.resultMessage || item.resultCode}>
                              <span className="day-end-result-title">
                                {resultLabel}
                                {Number(item.attemptCount ?? 0) > 1 && (
                                  <em className="day-end-attempt-tag">
                                    第 {item.attemptCount} 次
                                  </em>
                                )}
                              </span>
                              {showSubMsg && (
                                <small className="day-end-result-desc">
                                  {resultMsg}
                                </small>
                              )}
                            </td>
                            <TimeCell value={item.completedAt} />
                            <td>
                              {item.billId ? (
                                <button
                                  type="button"
                                  className="ghost day-end-detail-link"
                                  onClick={(event) => {
                                    event.stopPropagation();
                                    setBillDetailId(item.billId);
                                  }}
                                >
                                  查看详情
                                </button>
                              ) : (
                                <span className="day-end-row-empty">—</span>
                              )}
                            </td>
                          </tr>
                        );
                      })}
                      {visibleItems.length === 0 && (
                        <tr>
                          <td colSpan="6" className="empty">
                            当前筛选条件下没有检查点
                          </td>
                        </tr>
                      )}
                    </tbody>
                  </table>
                </div>

                {detailNote && (
                  <div className="day-end-detail-foot">
                    <span>口径说明：{detailNote}</span>
                    <span>共 {visibleItems.length} 条检查点</span>
                  </div>
                )}
              </>
            ) : (
              <div className="day-end-detail-empty">
                <strong>
                  {selectedNode
                    ? `${selectedNode.label} · 本日暂无运行`
                    : "选择左侧步骤查看检查点"}
                </strong>
                <p>
                  {selectedNode
                    ? selectedNode.description
                    : "任务运行后会在这里展示执行摘要、失败提示和逐笔检查点。"}
                </p>
                {selectedNode && (
                  <small>
                    使用右上角「执行日终」按当前票交所业务日期发起批处理。
                  </small>
                )}
              </div>
            )}
          </section>
        </div>

        <div className="day-end-bottom-grid">
          <section className="panel day-end-ops-card">
            <div className="day-end-ops-head">
              <div>
                <h3>最近切日记录</h3>
                <p>营业日演进与 CCM.004.002 系统状态变更通知下发情况</p>
              </div>
              {onOpenBusinessDateDialog && (
                <button
                  type="button"
                  className="ghost"
                  onClick={onOpenBusinessDateDialog}
                >
                  调整业务日期
                </button>
              )}
            </div>
            {recentSwitches.length > 0 ? (
              <div className="table-wrap day-end-switch-table">
                <table>
                  <thead>
                    <tr>
                      <th>业务日期演进</th>
                      <th>方式</th>
                      <th>CCM.004 通知</th>
                      <th>切日时间</th>
                      <th>关联运行</th>
                    </tr>
                  </thead>
                  <tbody>
                    {recentSwitches.map((item) => {
                      const runId = parseFirstRunId(item.dayEndRunIds);
                      const notifyStatus =
                        SWITCH_NOTIFY_LABELS[item.notificationStatus] ??
                        item.notificationStatus ??
                        "—";
                      const notifyTone =
                        item.notificationStatus === "SENT"
                          ? "ok"
                          : item.notificationStatus === "FAILED"
                            ? "bad"
                            : item.notificationStatus === "PARTIAL_FAILED"
                              ? "warn"
                              : "muted";
                      return (
                        <tr key={item.id}>
                          <td className="mono day-end-switch-dates">
                            <span>{item.fromDate || "—"}</span>
                            <em aria-hidden="true">→</em>
                            <b>{item.toDate || "—"}</b>
                          </td>
                          <td>
                            <span
                              className={`day-end-switch-mode ${
                                item.switchMode === "DAY_END"
                                  ? "is-auto"
                                  : "is-manual"
                              }`}
                            >
                              {SWITCH_MODE_LABELS[item.switchMode] ??
                                item.switchMode ??
                                "—"}
                            </span>
                          </td>
                          <td>
                            <span className={`day-end-item-status ${notifyTone}`}>
                              {item.notificationCount ?? 0} 条 · {notifyStatus}
                            </span>
                          </td>
                          <TimeCell value={item.switchedAt} />
                          <td>
                            {runId ? (
                              <button
                                type="button"
                                className="ghost day-end-detail-link"
                                onClick={() => jumpToSwitchRun(runId)}
                              >
                                #{runId}
                              </button>
                            ) : (
                              <span className="day-end-row-empty">—</span>
                            )}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            ) : (
              <div className="day-end-ops-empty">暂无历史切日记录</div>
            )}
          </section>

          <section className="panel day-end-ops-card">
            <div className="day-end-ops-head">
              <div>
                <h3>定时排程与到期批处理</h3>
                <p>自动任务开关在参数配置中持久化管理，联调可在此直接补跑 10:00 批处理</p>
              </div>
              <a className="ghost button-link" href="#parameter-config">
                参数配置 →
              </a>
            </div>

            <div className="day-end-schedule-list">
              <div className="day-end-schedule-item">
                <div className="day-end-schedule-info">
                  <div className="day-end-schedule-title">
                    <strong>10:00 到期自动提示付款</strong>
                    <span
                      className={`day-end-item-status ${
                        automationSettings?.maturityPromptEnabled
                          ? "ok"
                          : "muted"
                      }`}
                    >
                      {automationSettings?.maturityPromptEnabled
                        ? "已开启"
                        : "已关闭"}
                    </span>
                  </div>
                  <p>
                    生成承兑到期票据历史行为文件并自动发起提示付款；日终文件生成依赖本批次产物。
                  </p>
                  <small title={automationSettings?.maturityPromptCron}>
                    计划：{formatCronClock(automationSettings?.maturityPromptCron)}{" "}
                    ({automationSettings?.maturityPromptZone || "Asia/Shanghai"})
                  </small>
                </div>
                {onRunMaturityPrompt && (
                  <button
                    type="button"
                    className="ghost day-end-maturity-btn"
                    disabled={maturityPromptRunning || dayEndExecuting}
                    onClick={onRunMaturityPrompt}
                  >
                    {maturityPromptRunning ? "执行中…" : "立即补跑 10:00 批处理"}
                  </button>
                )}
              </div>

              <div className="day-end-schedule-item">
                <div className="day-end-schedule-info">
                  <div className="day-end-schedule-title">
                    <strong>日终自动批处理</strong>
                    <span
                      className={`day-end-item-status ${
                        automationSettings?.dayEndEnabled ? "ok" : "muted"
                      }`}
                    >
                      {automationSettings?.dayEndEnabled ? "已开启" : "已关闭"}
                    </span>
                  </div>
                  <p>
                    按固定顺序执行 7 项日终收口、文件落盘与自动切日任务。
                  </p>
                  <small title={automationSettings?.dayEndCron}>
                    计划：{formatCronClock(automationSettings?.dayEndCron)} (
                    {automationSettings?.dayEndZone || "Asia/Shanghai"})
                  </small>
                </div>
                <a className="ghost button-link" href="#parameter-config">
                  前往开关
                </a>
              </div>
            </div>

            {businessDateInfo && (
              <div className="day-end-schedule-foot">
                <span>
                  当前业务日 <b>{businessDateInfo.businessDate}</b>（
                  {businessDateInfo.systemStatusLabel ||
                    businessDateInfo.systemStatus}
                  ）
                </span>
                <span>
                  下一营业日 <b>{businessDateInfo.nextBusinessDate || "—"}</b>
                </span>
              </div>
            )}
          </section>
        </div>
        </>
      ) : (
        <section className="panel day-end-history" id="day-end-runs">
          <div className="day-end-history-head">
            <div>
              <h2>运行记录</h2>
              <p>
                {dayEndScope === "day"
                  ? `仅展示 ${dayEndBusinessDate} 的运行`
                  : "展示全部业务日期的运行"}
                {dayEndFilters.jobCode
                  ? ` · 任务：${dayEndJobLabel(dayEndFilters.jobCode)}`
                  : ""}
              </p>
              {dayEndFilters.jobCode && (
                <button
                  type="button"
                  className="day-end-filter-chip"
                  onClick={resetFilters}
                >
                  清除任务筛选 ×
                </button>
              )}
            </div>
            <div className="day-end-history-filters">
              <div className="day-end-scope-switch">
                <button
                  type="button"
                  className={dayEndScope === "day" ? "active" : ""}
                  onClick={() => {
                    setDayEndScope("day");
                    setDayEndPage(0);
                  }}
                >
                  本日
                </button>
                <button
                  type="button"
                  className={dayEndScope === "all" ? "active" : ""}
                  onClick={() => {
                    setDayEndScope("all");
                    setDayEndPage(0);
                  }}
                >
                  全部历史
                </button>
              </div>
              <FilterCombobox
                id="day-end-job-filter"
                ariaLabel="任务类型"
                compact
                value={dayEndFilters.jobCode}
                onChange={(value) => updateFilter("jobCode", value)}
                emptyLabel="全部任务"
                options={DAY_END_JOB_SEQUENCE.map((code) => ({
                  value: code,
                  primary: dayEndJobLabel(code),
                  secondary: code,
                }))}
              />
              <FilterCombobox
                id="day-end-status-filter"
                ariaLabel="运行状态"
                compact
                value={dayEndFilters.runStatus}
                onChange={(value) => updateFilter("runStatus", value)}
                emptyLabel="全部状态"
                options={[
                  "CREATED",
                  "RUNNING",
                  "SUCCEEDED",
                  "PARTIAL_FAILED",
                  "FAILED",
                  "CANCELED",
                ].map((status) => ({
                  value: status,
                  primary: DAY_END_STATUS_LABELS[status] ?? status,
                  secondary: status,
                }))}
              />
              <input
                value={dayEndFilters.keyword}
                placeholder="运行号 / 原因关键字"
                aria-label="关键字"
                onChange={(event) => updateFilter("keyword", event.target.value)}
              />
              <label className="day-end-attention">
                <input
                  type="checkbox"
                  checked={Boolean(dayEndFilters.attention)}
                  onChange={(event) =>
                    updateFilter("attention", event.target.checked)
                  }
                />
                只看需关注
              </label>
              <button type="button" className="ghost" onClick={resetFilters}>
                重置
              </button>
            </div>
          </div>

          <div className="table-wrap">
            <table className="day-end-history-table">
              <thead>
                <tr>
                  <th>运行号</th>
                  {dayEndScope === "all" && <th>业务日期</th>}
                  <th>创建时间</th>
                  <th>任务</th>
                  <th>方式</th>
                  <th>状态</th>
                  <th>对象</th>
                  <th>成功 / 跳过 / 失败</th>
                  <th>耗时</th>
                  <th>触发原因</th>
                  <th>其他操作</th>
                </tr>
              </thead>
              <tbody>
                {dayEndRuns.map((run) => (
                  <tr
                    key={run.id}
                    className="day-end-run-row"
                    title="点击整行切换回当日编排查看运行详情"
                    onClick={() => handleSelectRun(run)}
                  >
                    <td className="mono">
                      <b>#{run.id}</b>
                    </td>
                    {dayEndScope === "all" && (
                      <td className="mono">{run.businessDate ?? "-"}</td>
                    )}
                    <TimeCell value={run.createdAt} />
                    <td>{dayEndJobLabel(run.jobCode)}</td>
                    <td>
                      {DAY_END_RUN_MODE_LABELS[run.runMode] ?? run.runMode}
                    </td>
                    <td>
                      <span
                        className={`day-end-item-status ${
                          run.runStatus === "FAILED"
                            ? "bad"
                            : run.runStatus === "PARTIAL_FAILED"
                              ? "warn"
                              : run.runStatus === "SUCCEEDED"
                                ? "ok"
                                : run.runStatus === "RUNNING"
                                  ? "running"
                                  : "muted"
                        }`}
                      >
                        {DAY_END_STATUS_LABELS[run.runStatus] ?? run.runStatus}
                      </span>
                    </td>
                    <td>{run.totalCount ?? 0}</td>
                    <td>
                      <div className="day-end-result-chips">
                        <i>{run.successCount ?? 0}</i>
                        <i className="skip">{run.skippedCount ?? 0}</i>
                        <i className="bad">{run.failedCount ?? 0}</i>
                      </div>
                    </td>
                    <td>{formatDuration(run.startedAt, run.finishedAt)}</td>
                    <td className="day-end-reason-cell" title={run.triggerReason}>
                      {run.triggerReason || "-"}
                    </td>
                    <td>
                      {run.failedCount > 0 ||
                      run.runStatus === "FAILED" ||
                      run.runStatus === "CREATED" ||
                      run.runStatus === "RUNNING" ? (
                        <div
                          className="day-end-row-actions"
                          onClick={(event) => event.stopPropagation()}
                        >
                          {(run.failedCount > 0 ||
                            run.runStatus === "FAILED") && (() => {
                            const retryClosed =
                              Boolean(currentBusinessDate) &&
                              Boolean(run.businessDate) &&
                              run.businessDate !== currentBusinessDate;
                            return (
                              <button
                                type="button"
                                className="ghost"
                                disabled={dayEndLoading || retryClosed}
                                title={
                                  retryClosed
                                    ? `仅允许重跑当前营业日（${currentBusinessDate}）的任务`
                                    : undefined
                                }
                                onClick={() => retryDayEndRun(run)}
                              >
                                重跑
                              </button>
                            );
                          })()}
                          {(run.runStatus === "CREATED" ||
                            run.runStatus === "RUNNING") && (
                            <button
                              type="button"
                              className="ghost danger-action"
                              disabled={dayEndLoading}
                              onClick={() => cancelDayEndRun(run)}
                            >
                              取消
                            </button>
                          )}
                        </div>
                      ) : (
                        <span className="day-end-row-empty">—</span>
                      )}
                    </td>
                  </tr>
                ))}
                {dayEndRuns.length === 0 && (
                  <tr>
                    <td
                      colSpan={dayEndScope === "all" ? 11 : 10}
                      className="empty"
                    >
                      {dayEndScope === "day"
                        ? "本日暂无日终运行"
                        : "当前筛选条件下没有日终运行"}
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
          <PaginationBar
            total={dayEndTotal}
            page={dayEndPage}
            pageSize={dayEndPageSize}
            onPageChange={setDayEndPage}
            onPageSizeChange={(size) => {
              setDayEndPageSize(size);
              setDayEndPage(0);
            }}
          />
        </section>
      )}

      <DayEndTriggerDialog
        open={dayEndTriggerOpen}
        businessDate={dayEndBusinessDate}
        executing={dayEndExecuting || dayEndLoading}
        onClose={() => setDayEndTriggerOpen(false)}
        onConfirm={triggerDayEnd}
      />

      <BillDetailDrawer
        open={billDetailId !== null}
        billId={billDetailId}
        onClose={() => setBillDetailId(null)}
      />
    </section>
  );
}
