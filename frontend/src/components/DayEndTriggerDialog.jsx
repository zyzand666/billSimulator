import { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { FilterCombobox } from "./FilterCombobox";
import {
  DAY_END_JOB_LABELS,
  DAY_END_JOB_SEQUENCE,
} from "../constants/labels";

const CLOSING_WITH_FILES_CODES = DAY_END_JOB_SEQUENCE.filter(
  (code) => code !== "BUSINESS_DATE_SWITCH",
);

// 文件生成和切日是流程任务，不处理具体票据/付款/清算记录，预览时不计入业务对象数。
const WORKFLOW_JOB_CODES = new Set([
  "DAY_END_FILE_GENERATION",
  "BUSINESS_DATE_SWITCH",
]);

const DEFAULT_REASON = "联调人工执行日终";

/**
 * 日终人工触发弹窗。
 *
 * <p>业务日期固定为页面顶部选择的日期，弹窗只选择执行范围和触发原因；
 * 打开时读取候选对象数，确认后由父组件发起执行请求。
 */
export function DayEndTriggerDialog({
  open,
  businessDate,
  executing = false,
  onClose,
  onConfirm,
}) {
  const [scope, setScope] = useState("all");
  const [jobCode, setJobCode] = useState(DAY_END_JOB_SEQUENCE[0]);
  const [reason, setReason] = useState("");
  const [preview, setPreview] = useState(null);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState("");

  useEffect(() => {
    if (!open) return undefined;
    setScope("all");
    setJobCode(DAY_END_JOB_SEQUENCE[0]);
    setReason(DEFAULT_REASON);
    setPreview(null);
    setPreviewError("");
    return undefined;
  }, [open]);

  useEffect(() => {
    if (!open) return undefined;
    let cancelled = false;
    setPreviewLoading(true);
    setPreviewError("");
    const params = new URLSearchParams({ businessDate });
    fetch(`/api/day-end/preview?${params.toString()}`)
      .then((response) => {
        if (!response.ok) throw new Error("候选数量统计失败");
        return response.json();
      })
      .then((body) => {
        if (!cancelled) setPreview(body);
      })
      .catch(() => {
        if (!cancelled) setPreviewError("候选数量暂不可用，仍可执行");
      })
      .finally(() => {
        if (!cancelled) setPreviewLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [open, businessDate]);

  useEffect(() => {
    if (!open) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        event.preventDefault();
        onClose();
      }
    };
    document.addEventListener("keydown", handleKeyDown);
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", handleKeyDown);
      document.body.style.overflow = previousOverflow;
    };
  }, [open, onClose]);

  if (!open) return null;

  const previewJobs = preview?.jobs ?? [];
  const selectedPreview = previewJobs.find((job) => job.code === jobCode);
  const businessJobs = previewJobs.filter(
    (job) => !WORKFLOW_JOB_CODES.has(job.code),
  );
  const workflowJobs = previewJobs.filter((job) =>
    WORKFLOW_JOB_CODES.has(job.code),
  );
  const businessObjectCount = businessJobs.reduce(
    (sum, job) => sum + Number(job.candidateCount ?? 0),
    0,
  );
  const workflowTaskCount = workflowJobs.filter(
    (job) => Number(job.candidateCount ?? 0) > 0,
  ).length;
  const closingWorkflowCount = workflowJobs.filter(
    (job) =>
      job.code !== "BUSINESS_DATE_SWITCH" && Number(job.candidateCount ?? 0) > 0,
  ).length;
  const activeTaskCount = previewJobs.filter(
    (job) => Number(job.candidateCount ?? 0) > 0,
  ).length;
  const selectedIsWorkflow = WORKFLOW_JOB_CODES.has(selectedPreview?.code);
  const estimatedLabel =
    scope === "all"
      ? `${businessObjectCount} 个业务对象 + ${workflowTaskCount} 个流程任务（共 ${
          businessObjectCount + workflowTaskCount
        } 项）`
      : scope === "closing"
        ? `${businessObjectCount} 个业务对象 + ${closingWorkflowCount} 个流程任务（不切日）`
        : selectedIsWorkflow
          ? "1 个流程任务"
          : `${Number(selectedPreview?.candidateCount ?? 0)} 个业务对象`;
  const previewCapped =
    scope === "all" || scope === "closing"
      ? previewJobs.some(
          (job) =>
            (scope === "all" || job.code !== "BUSINESS_DATE_SWITCH") &&
            job.capped,
        )
      : Boolean(selectedPreview?.capped);

  return createPortal(
    <div
      className="dialog-layer day-end-dialog-layer"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <form
        className="dialog-card day-end-trigger-dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="day-end-trigger-title"
        onSubmit={(event) => {
          event.preventDefault();
          if (executing || !reason.trim()) return;
          onConfirm({
            jobCodes:
              scope === "all"
                ? []
                : scope === "closing"
                  ? CLOSING_WITH_FILES_CODES
                  : [jobCode],
            reason: reason.trim(),
          });
        }}
      >
        <div className="day-end-dialog-head">
          <div>
            <h2 id="day-end-trigger-title">执行日终</h2>
            <p>选择执行范围后按固定顺序执行；失败明细可在运行记录中重跑。</p>
          </div>
          <button
            type="button"
            className="day-end-dialog-close"
            aria-label="关闭"
            onClick={onClose}
          >
            <svg
              width="14"
              height="14"
              viewBox="0 0 14 14"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.8"
              strokeLinecap="round"
              aria-hidden="true"
            >
              <line x1="3" y1="3" x2="11" y2="11" />
              <line x1="11" y1="3" x2="3" y2="11" />
            </svg>
          </button>
        </div>

        <div className="day-end-dialog-date">
          <span>业务日期</span>
          <strong>{businessDate}</strong>
          <small>在页面顶部切换业务日期</small>
        </div>

        <div className="day-end-dialog-field">
          <span className="day-end-dialog-label">执行范围</span>
          <div className="day-end-scope">
            <label className={scope === "all" ? "active" : ""}>
              <input
                type="radio"
                name="day-end-scope"
                checked={scope === "all"}
                onChange={() => setScope("all")}
              />
              全部 {DAY_END_JOB_SEQUENCE.length} 个任务（含切日）
            </label>
            <label className={scope === "closing" ? "active" : ""}>
              <input
                type="radio"
                name="day-end-scope"
                checked={scope === "closing"}
                onChange={() => setScope("closing")}
              />
              前 {CLOSING_WITH_FILES_CODES.length} 项收口+文件（不切日）
            </label>
            <label className={scope === "single" ? "active" : ""}>
              <input
                type="radio"
                name="day-end-scope"
                checked={scope === "single"}
                onChange={() => setScope("single")}
              />
              指定任务
            </label>
          </div>
        </div>

        <div className="day-end-dialog-field">
          <label className="day-end-dialog-label" htmlFor="day-end-job">
            指定任务
          </label>
          <FilterCombobox
            id="day-end-job"
            ariaLabel="指定任务"
            variant="dialog"
            fieldClassName="day-end-dialog-field filter-combobox-field"
            includeEmpty={false}
            disabled={scope !== "single"}
            value={jobCode}
            onChange={setJobCode}
            options={DAY_END_JOB_SEQUENCE.map((code) => ({
              value: code,
              primary: DAY_END_JOB_LABELS[code] ?? code,
              secondary: code,
            }))}
          />
        </div>

        <div className="day-end-dialog-field">
          <label className="day-end-dialog-label" htmlFor="day-end-reason">
            触发原因 *
          </label>
          <textarea
            id="day-end-reason"
            value={reason}
            required
            placeholder="记录本次人工触发原因，便于后续审计"
            onChange={(event) => setReason(event.target.value)}
          />
          {!reason.trim() && (
            <small className="day-end-dialog-hint">
              触发原因必填；清空后“确认执行”不可用。
            </small>
          )}
        </div>

        <div className="day-end-preview">
          <div className="day-end-preview-title">
            <span>
              候选对象预览
              {!previewLoading && previewJobs.length > 0 && (
                <small className="day-end-preview-meta">
                  （{activeTaskCount}/{previewJobs.length} 个任务有候选）
                </small>
              )}
            </span>
            <strong>
              {previewLoading
                ? "统计中…"
                : previewError
                  ? "暂不可用"
                  : estimatedLabel}
            </strong>
          </div>
          <div className="day-end-preview-jobs">
            {previewJobs.map((job) => (
              <span
                key={job.code}
                className={`day-end-preview-job ${
                  scope === "all" ||
                  (scope === "single" && job.code === jobCode) ||
                  (scope === "closing" && job.code !== "BUSINESS_DATE_SWITCH")
                    ? "active"
                    : ""
                }`.trim()}
              >
                {job.label}
                <b>
                  {WORKFLOW_JOB_CODES.has(job.code)
                    ? "流程"
                    : job.candidateCount}
                </b>
              </span>
            ))}
            {!previewLoading && previewJobs.length === 0 && (
              <span className="day-end-preview-empty">
                {previewError || "当前没有可预览的任务"}
              </span>
            )}
          </div>
          {!previewLoading && previewJobs.length > 0 && (
            <small className="day-end-preview-note">
              业务对象指票据、付款、清算等待处理记录；日终文件生成和切日为流程任务，不计入业务对象数。
            </small>
          )}
          {previewCapped && (
            <small>单任务候选数已达到本批上限，实际处理数量以运行时为准。</small>
          )}
        </div>

        <div className="day-end-dialog-note">
          任务会推进票据状态、生成日终文件并可能发送下行通知；单笔失败只形成检查点，不阻断后续任务。
          “切日”是最后一个任务，只有六个收口任务（含日终文件生成）全部成功后才会推进票交所业务日期并下发
          CCM.004.002 系统状态变更通知。需要直接调整日期或营业状态时，请点击右上角业务日期徽标。
        </div>

        <div className="dialog-actions">
          <button type="button" className="ghost" onClick={onClose}>
            取消
          </button>
          <button
            type="submit"
            className="day-end-confirm-btn"
            disabled={executing || !reason.trim()}
            title={
              executing
                ? "日终任务执行中"
                : !reason.trim()
                  ? "请填写触发原因"
                  : undefined
            }
          >
            {executing ? "执行中…" : "确认执行"}
          </button>
        </div>
      </form>
    </div>,
    document.body,
  );
}
