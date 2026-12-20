/**
 * 方案 A 统一返回导航组件：
 * - `ReturnBar`：跨页跳入专用（报文查询 / 票据查询），采用顶部单行紧凑深蓝条 + 右侧独立「×」关闭按钮。
 * - `ReturnPill`：页内跳转专用（对话链/原消息 ID、主体跨页签、流程图→通知场景），内联嵌入标题栏或操作行，
 *   0px 额外纵向占高 + 右侧「×」关闭按钮。
 */

export function ReturnBar({
  title,
  hint = "点击返回并恢复来源页筛选与滚动位置",
  actionLabel,
  onReturn,
  onDismiss,
}) {
  return (
    <div className="bill-return-bar" role="region" aria-label={title}>
      <button
        type="button"
        className="bill-return-main"
        onClick={onReturn}
        title={hint}
      >
        <span className="bill-return-icon" aria-hidden="true">
          ←
        </span>
        <span className="bill-return-copy">
          <strong>{title}</strong>
          {hint && <span className="bill-return-sub">{hint}</span>}
        </span>
        <span className="bill-return-action">{actionLabel}</span>
      </button>
      {onDismiss && (
        <button
          type="button"
          className="bill-return-dismiss"
          onClick={onDismiss}
          title="关闭返回条（留在当前页继续浏览）"
          aria-label="关闭返回条"
        >
          ×
        </button>
      )}
    </div>
  );
}

export function ReturnPill({
  label,
  title,
  onReturn,
  onDismiss,
  className = "",
}) {
  return (
    <div
      className={`return-inline-pill${className ? ` ${className}` : ""}`}
      role="group"
      aria-label={label}
    >
      <button
        type="button"
        className="return-inline-pill-btn"
        onClick={onReturn}
        title={title || `${label}（恢复跳转前位置）`}
      >
        <span className="return-inline-pill-arrow" aria-hidden="true">
          ←
        </span>
        <span className="return-inline-pill-label">{label}</span>
      </button>
      {onDismiss && (
        <button
          type="button"
          className="return-inline-pill-close"
          onClick={onDismiss}
          title="关闭返回提示"
          aria-label="关闭返回提示"
        >
          ×
        </button>
      )}
    </div>
  );
}
