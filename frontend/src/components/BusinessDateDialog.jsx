import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  SYSTEM_STATUS_LABELS,
  SYSTEM_STATUS_OPTIONS,
} from "../constants/labels";
import { DatePicker } from "./DatePicker";

/**
 * 票交所业务日期与营业状态调整弹窗。
 *
 * <p>业务边界：这是顶栏“票交所业务日期”徽标的唯一手工调整入口，不跳转日终页面；
 * 弹窗内可直接选择目标业务日期和 `SS00/SS01` 营业状态，确认后由父组件调用
 * `POST /api/system/business-date/adjust` 并按票交所口径下发 `CCM.004.002`。</p>
 *
 * <p>结构说明：当前状态摘要、日期快捷选择、营业状态分段选择、CCM 报文预览和调整原因；
 * 日期和状态都未变化时禁用提交，避免生成无意义的系统状态变更通知。</p>
 *
 * <p>关键不变量：弹窗只收集输入，不直接发请求；选中日期为空或原因未填写时不得提交。</p>
 */
export function BusinessDateDialog({
  open,
  info,
  busy = false,
  onClose,
  onConfirm,
}) {
  const [targetDate, setTargetDate] = useState("");
  const [targetStatus, setTargetStatus] = useState("SS00");
  const [reason, setReason] = useState("");
  const initializedRef = useRef(false);

  useEffect(() => {
    if (!open) {
      initializedRef.current = false;
      return;
    }
    if (initializedRef.current) {
      // 打开期间 30 秒轮询可能刷新 info，不能重置用户已填写的目标值。
      return;
    }
    initializedRef.current = true;
    setTargetDate(info?.businessDate ?? "");
    setTargetStatus(info?.systemStatus ?? "SS00");
    setReason("联调手工调整票交所业务日期与营业状态");
  }, [open, info?.businessDate, info?.systemStatus]);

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

  const currentDate = info?.businessDate ?? "";
  const currentStatus = info?.systemStatus ?? "SS00";
  const currentStatusLabel =
    info?.systemStatusLabel ??
    SYSTEM_STATUS_LABELS[currentStatus] ??
    currentStatus;
  const targetStatusLabel =
    SYSTEM_STATUS_LABELS[targetStatus] ?? targetStatus;
  const dateChanged = Boolean(targetDate) && targetDate !== currentDate;
  const statusChanged = targetStatus !== currentStatus;
  const changed = dateChanged || statusChanged;
  const canSubmit =
    Boolean(targetDate) && Boolean(reason.trim()) && changed && !busy;

  const applyDate = (value) => {
    if (value) setTargetDate(value);
  };

  const handleSubmit = (event) => {
    event.preventDefault();
    if (!canSubmit) return;
    onConfirm({
      businessDate: targetDate,
      systemStatus: targetStatus,
      reason: reason.trim(),
    });
  };

  return createPortal(
    <div
      className="dialog-layer"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <form
        className="dialog-card business-date-dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="business-date-dialog-title"
        onSubmit={handleSubmit}
      >
        <div className="business-date-dialog-head">
          <div>
            <h2 id="business-date-dialog-title">
              调整票交所业务日期与营业状态
            </h2>
            <p>
              直接选择目标业务日期和营业状态；实际变化后按票交所口径下发
              CCM.004.002 系统状态变更通知。
            </p>
          </div>
          <button
            type="button"
            className="business-date-dialog-close"
            aria-label="关闭"
            disabled={busy}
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

        <div className="business-date-current">
          <span>当前</span>
          <strong>{currentDate || "读取中…"}</strong>
          <span
            className={`business-date-current-status${
              currentStatus === "SS01" ? " day-end" : ""
            }`}
          >
            {currentStatusLabel}
          </span>
          {info?.actualDate && (
            <small>自然日 {info.actualDate}</small>
          )}
        </div>

        <div className="business-date-field">
          <label htmlFor="business-date-target">目标业务日期 *</label>
          <DatePicker
            id="business-date-target"
            value={targetDate}
            disabled={busy}
            required
            clearable={false}
            ariaLabel="目标业务日期"
            onChange={(nextDate) => applyDate(nextDate)}
          />
          <div className="business-date-quick">
            <button
              type="button"
              disabled={busy}
              onClick={() => applyDate(shiftDate(targetDate, -1))}
            >
              前一天
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={() => applyDate(shiftDate(targetDate, 1))}
            >
              后一天
            </button>
            {info?.actualDate && (
              <button
                type="button"
                disabled={busy || targetDate === info.actualDate}
                onClick={() => applyDate(info.actualDate)}
                title={`将目标业务日期恢复为系统自然日 ${info.actualDate}`}
              >
                回到今日（{info.actualDate}）
              </button>
            )}
          </div>
        </div>

        <div className="business-date-field">
          <span className="business-date-field-label">营业状态 *</span>
          <div
            className="business-date-status-options"
            role="radiogroup"
            aria-label="营业状态"
          >
            {SYSTEM_STATUS_OPTIONS.map((option) => (
              <label
                key={option.value}
                className={
                  targetStatus === option.value ? "active" : undefined
                }
              >
                <input
                  type="radio"
                  name="business-date-status"
                  value={option.value}
                  checked={targetStatus === option.value}
                  disabled={busy}
                  onChange={() => setTargetStatus(option.value)}
                />
                <strong>{option.value}</strong>
                <span>{SYSTEM_STATUS_LABELS[option.value]}</span>
              </label>
            ))}
          </div>
          <small className="business-date-field-hint">
            以 CCM.004.002 XSD 的 SysSts 枚举为准：SS00 营业阶段、SS01
            日终阶段。
          </small>
        </div>

        <div
          className={`business-date-ccm${changed ? "" : " is-unchanged"}`}
        >
          <div className="business-date-ccm-head">
            <span>CCM.004.002 系统状态变更通知</span>
            <strong>{changed ? "确认后下发" : "无变化，不下发"}</strong>
          </div>
          <dl>
            <div>
              <dt>OrgnlSysDt</dt>
              <dd>{currentDate || "-"}</dd>
            </div>
            <div>
              <dt>SysDt</dt>
              <dd>{targetDate || "-"}</dd>
            </div>
            <div>
              <dt>OrgnlSysSts</dt>
              <dd>{currentStatus}</dd>
            </div>
            <div>
              <dt>CurSysSts</dt>
              <dd>{targetStatus}</dd>
            </div>
          </dl>
          <p>
            {changed
              ? `将下发：${currentDate} ${currentStatusLabel} → ${
                  targetDate || "-"
                } ${targetStatusLabel}`
              : "业务日期和营业状态都未变化，确认后不会产生报文。"}
          </p>
        </div>

        <div className="business-date-field">
          <label htmlFor="business-date-reason">调整原因 *</label>
          <textarea
            id="business-date-reason"
            value={reason}
            rows={2}
            disabled={busy}
            placeholder="记录本次调整原因，便于后续审计"
            onChange={(event) => setReason(event.target.value)}
          />
        </div>

        <div className="business-date-dialog-note">
          手工调整不补跑日终收口任务，业务日期允许向前或向后；调整成功后会刷新全局业务日期，
          并同步日终页与文件生成的默认日期。
        </div>

        <div className="dialog-actions">
          <button
            type="button"
            className="ghost"
            disabled={busy}
            onClick={onClose}
          >
            取消
          </button>
          <button
            type="submit"
            className="business-date-confirm-btn"
            disabled={!canSubmit}
          >
            {busy ? "调整中…" : "确认调整并下发"}
          </button>
        </div>
      </form>
    </div>,
    document.body,
  );
}

/**
 * 在 `YYYY-MM-DD` 上增减自然日，使用本地日期避免时区偏移。
 */
function shiftDate(value, days) {
  if (!value) return value;
  const date = new Date(`${value}T00:00:00`);
  if (Number.isNaN(date.getTime())) return value;
  date.setDate(date.getDate() + days);
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}
