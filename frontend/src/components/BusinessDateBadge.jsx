import { formatTime } from "../utils/formatters";
import { SYSTEM_STATUS_LABELS } from "../constants/labels";

/**
 * 顶栏票交所业务日期徽标。
 *
 * <p>展示当前业务日期、营业状态、自然日差异和最近调整摘要；点击打开
 * “业务日期与营业状态调整”弹窗，不跳转日终页面。
 * 徽标本身不直接修改状态，所有调整由弹窗确认后调用后端接口。</p>
 */
export function BusinessDateBadge({ info, onClick, disabled = false }) {
  const businessDate = info?.businessDate;
  const actualDate = info?.actualDate;
  const systemStatus = info?.systemStatus ?? "SS00";
  const statusLabel =
    info?.systemStatusLabel ??
    SYSTEM_STATUS_LABELS[systemStatus] ??
    systemStatus;
  const behind = Boolean(info?.behindActualDate);
  const isDayEnd = systemStatus === "SS01";
  const badgeClassName = [
    "business-date-badge",
    behind ? "stale" : "",
    isDayEnd ? "day-end" : "",
  ]
    .filter(Boolean)
    .join(" ");
  const title = [
    businessDate ? `票交所业务日期：${businessDate}` : "票交所业务日期读取中",
    `营业状态：${statusLabel}`,
    actualDate ? `自然日：${actualDate}` : null,
    info?.lastSwitchAt
      ? `最近调整：${formatTime(info.lastSwitchAt)}${
          info?.lastSwitchBy ? ` · ${info.lastSwitchBy}` : ""
        }`
      : null,
    behind ? "业务日期尚未切日；跨零点不会自动改变业务日期" : null,
    "点击选择业务日期和营业状态并下发 CCM.004.002",
  ]
    .filter(Boolean)
    .join("\n");

  return (
    <button
      type="button"
      className={badgeClassName}
      data-system-status={systemStatus}
      title={title}
      aria-label={title}
      disabled={disabled}
      onClick={onClick}
    >
      <span className="business-date-label">票交所业务日期</span>
      <strong>{businessDate ?? "读取中…"}</strong>
      <span className="business-date-status">{statusLabel}</span>
      {behind && actualDate && (
        <span className="business-date-hint">自然日 {actualDate} · 未切日</span>
      )}
    </button>
  );
}
