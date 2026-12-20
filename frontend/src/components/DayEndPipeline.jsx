import { memo } from "react";
import { DAY_END_STATUS_LABELS } from "../constants/labels";
import { formatClock } from "../utils/formatters";
import { LiveDuration } from "./LiveTimers";

/**
 * 日终执行步骤轨（方案 A：左侧纵向 CI/CD 工作台步骤流）。
 *
 * 7 个日终任务按固定顺序纵向串联；已执行节点用绿色实线连接，执行中节点用脉动圆点与
 * 行内流光进度条实时反馈对象处理占比；在“切日”前展示前置收口门禁校验状态。
 */

const TERMINAL_TONES = ["success", "warning", "failed", "canceled"];

const CLOSING_JOB_CODES = new Set([
  "PENDING_BUSINESS_EXPIRY",
  "BILL_DUE_TRANSITION",
  "PROMPT_PAYMENT_AUTO_REJECT",
  "PROMPT_PAYMENT_BATCH",
  "CLEARING_UNRESOLVED",
  "DAY_END_FILE_GENERATION",
]);

const STATUS_TEXT = {
  queued: "待执行",
  running: "执行中",
  success: "成功",
  warning: "部分失败",
  failed: "失败",
  canceled: "已取消",
  pending: "未执行",
};

function nodeProgress(node) {
  const run = node.run;
  if (!run) return null;
  const total = Number(run.totalCount ?? 0);
  if (total <= 0) return null;
  const processed =
    Number(run.successCount ?? 0) +
    Number(run.skippedCount ?? 0) +
    Number(run.failedCount ?? 0);
  return Math.min(1, Math.max(0, processed / total));
}

function statusGlyph(tone) {
  if (tone === "success") return "✓";
  if (tone === "running") return "↻";
  if (tone === "warning") return "!";
  if (tone === "failed") return "×";
  if (tone === "canceled") return "–";
  return "•";
}

export const DayEndPipeline = memo(function DayEndPipeline({
  nodes,
  selectedJob,
  onSelect,
  executing,
  lastRefreshed,
  stats,
}) {
  const runningNode = nodes.find((node) => node.tone === "running") ?? null;
  const queuedNode = nodes.find((node) => node.tone === "queued") ?? null;
  const hasActivity = Boolean(runningNode || queuedNode || executing);

  const completed = nodes.filter((node) =>
    TERMINAL_TONES.includes(node.tone),
  ).length;
  const allExecuted = nodes.length > 0 && nodes.every((node) => node.run);

  const closingNodes = nodes.filter((node) => CLOSING_JOB_CODES.has(node.code));
  const closingAllSucceeded =
    closingNodes.length > 0 &&
    closingNodes.every((node) => node.tone === "success");
  const closingHasIssue = closingNodes.some(
    (node) => node.tone === "warning" || node.tone === "failed",
  );
  const gateClass = closingHasIssue
    ? "is-warn"
    : closingAllSucceeded
      ? "is-ok"
      : "is-idle";
  const gateText = closingHasIssue
    ? "存在失败项"
    : closingAllSucceeded
      ? "校验通过"
      : "待收口校验";

  const liveTone = hasActivity ? "is-live" : allExecuted ? "is-done" : "is-idle";
  const liveText = hasActivity ? "实时" : allExecuted ? "已完成" : "未执行";

  return (
    <aside className="panel day-end-rail" aria-label="日终执行步骤">
      <div className="day-end-rail-head">
        <div className="day-end-rail-title">
          <h2>执行步骤</h2>
          <span className={`day-end-rail-live ${liveTone}`}>
            <i aria-hidden="true" />
            {liveText}
          </span>
        </div>
        <span className="day-end-rail-summary">
          {completed}/{nodes.length} · 对象 {Number(stats.objects ?? 0).toLocaleString("en-US")}
        </span>
      </div>

      <ol className="day-end-rail-list">
        {nodes.map((node, index) => {
          const tone = node.tone;
          const running = tone === "running";
          const selected = selectedJob === node.code;
          const isGate = node.code === "BUSINESS_DATE_SWITCH";
          const nextIsGate = nodes[index + 1]?.code === "BUSINESS_DATE_SWITCH";
          const isLast = index === nodes.length - 1;
          const progress = running ? nodeProgress(node) : null;
          const percent = progress !== null ? Math.round(progress * 100) : null;
          const orderNo = String(index + 1).padStart(2, "0");
          const processedCount = node.run
            ? Number(node.run.successCount ?? 0) + Number(node.run.skippedCount ?? 0)
            : 0;
          const totalCount = node.run ? Number(node.run.totalCount ?? 0) : 0;
          const failedCount = node.run ? Number(node.run.failedCount ?? 0) : 0;
          const statusLabel = node.run
            ? (DAY_END_STATUS_LABELS[node.run.runStatus] ?? node.run.runStatus)
            : (STATUS_TEXT[tone] ?? "未执行");
          const title = node.run
            ? `${node.description}｜运行 #${node.run.id}｜${statusLabel}`
            : `${node.description}｜本日未执行`;

          return (
            <li
              key={node.code}
              className={`day-end-rail-item is-${tone} ${
                selected ? "is-selected" : ""
              } ${isGate ? "is-gate-step" : ""}`.trim()}
            >
              {isGate && (
                <div className={`day-end-rail-gate ${gateClass}`} aria-label={`前置收口门禁：${gateText}`}>
                  <span>前置收口门禁</span>
                  <b>{gateText}</b>
                </div>
              )}

              <div className="day-end-rail-row">
                {!isLast && !nextIsGate && (
                  <span
                    className={`day-end-rail-spine is-${tone}`}
                    aria-hidden="true"
                  />
                )}
                <span
                  className={`day-end-rail-dot is-${tone}`}
                  aria-hidden="true"
                >
                  <i className={running ? "is-spinning" : ""}>
                    {statusGlyph(tone)}
                  </i>
                </span>

                <button
                  type="button"
                  className="day-end-rail-card"
                  onClick={() => onSelect(node)}
                  aria-pressed={selected}
                  title={`${title}（点击查看逐笔检查点）`}
                >
                  <span className="day-end-rail-card-top">
                    <strong className="day-end-rail-name">
                      <em className="day-end-rail-order">{orderNo}</em>
                      {node.label}
                    </strong>
                    <span className="day-end-rail-duration">
                      {node.run ? (
                        <LiveDuration
                          startedAt={node.run.startedAt}
                          finishedAt={node.run.finishedAt}
                          running={running}
                        />
                      ) : (
                        "—"
                      )}
                    </span>
                  </span>

                  <span className="day-end-rail-card-sub">
                    <span className="day-end-rail-phase">{node.phase}</span>
                    <span className="day-end-rail-metrics">
                      {node.run ? (
                        <>
                          <span>
                            {processedCount}/{totalCount}
                          </span>
                          {failedCount > 0 && (
                            <b className="day-end-rail-fail">
                              {failedCount} 失败
                            </b>
                          )}
                        </>
                      ) : (
                        <span>{statusLabel}</span>
                      )}
                    </span>
                  </span>

                  {running && (
                    <span className="day-end-rail-progress" aria-hidden="true">
                      <i
                        className={percent === null ? "is-indeterminate" : ""}
                        style={
                          percent === null
                            ? undefined
                            : { width: `${Math.max(percent, 8)}%` }
                        }
                      />
                    </span>
                  )}
                </button>
              </div>
            </li>
          );
        })}
      </ol>

      <div className="day-end-rail-foot">
        <span>点击步骤查看右侧检查点</span>
        <span>
          刷新 <b>{lastRefreshed ? formatClock(lastRefreshed) : "—"}</b>
        </span>
      </div>
    </aside>
  );
});
