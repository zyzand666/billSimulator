import { useEffect, useMemo, useState } from "react";
import { MESSAGE_LABELS, STATUS_LABELS } from "../constants/labels";
import {
  directionLabel,
  formatTime,
  messageTypeCode,
} from "../utils/formatters";
import { computeXmlLineDiff, filterDiffWithContext } from "../utils/xmlDiff";
import { StatusPill } from "./StatusPill";

/**
 * 对话链两条报文的 XML 逐行 Diff 对比弹窗。
 */
export function XmlDiffModal({
  open,
  loading,
  error,
  leftDetail,
  rightDetail,
  onSwap,
  onClose,
}) {
  const [onlyChanges, setOnlyChanges] = useState(false);

  useEffect(() => {
    if (!open) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        onClose?.();
      }
    };
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [open, onClose]);

  useEffect(() => {
    if (!open) {
      setOnlyChanges(false);
    }
  }, [open]);

  const diff = useMemo(
    () =>
      computeXmlLineDiff(
        leftDetail?.payload?.rawXml ?? "",
        rightDetail?.payload?.rawXml ?? "",
      ),
    [leftDetail?.payload?.rawXml, rightDetail?.payload?.rawXml],
  );

  const visibleRows = useMemo(() => {
    if (!onlyChanges) {
      return diff.rows.map((row, index) => ({ ...row, key: `r-${index}` }));
    }
    return filterDiffWithContext(diff.rows, 2);
  }, [diff.rows, onlyChanges]);

  if (!open) return null;

  const leftMsg = leftDetail?.message;
  const rightMsg = rightDetail?.message;
  const hasAnyDiff = diff.stats.added > 0 || diff.stats.removed > 0;
  const isDifferentCode =
    Boolean(leftMsg?.messageCode) &&
    Boolean(rightMsg?.messageCode) &&
    leftMsg.messageCode !== rightMsg.messageCode;

  return (
    <div
      className="xml-diff-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label="报文 XML 差异对比"
      onClick={(event) => {
        if (event.target === event.currentTarget) {
          onClose?.();
        }
      }}
    >
      <div className="xml-diff-modal">
        <div className="xml-diff-head">
          <div>
            <h2>报文 XML 差异对比</h2>
            <p className="muted">
              按格式化后的 XML 逐行比对；红色为基准报文独有行，绿色为对比报文新增行
            </p>
          </div>
          <div className="operation-group">
            <button
              type="button"
              className="ghost"
              disabled={loading || !leftMsg || !rightMsg}
              onClick={onSwap}
            >
              交换左右
            </button>
            <button
              type="button"
              className="ghost"
              aria-label="关闭 XML 对比"
              onClick={onClose}
            >
              关闭
            </button>
          </div>
        </div>

        {(leftMsg || rightMsg) && (
          <div className="xml-diff-meta-grid">
            <div className="xml-diff-meta-card is-left">
              <div className="xml-diff-meta-top">
                <span className="xml-diff-side-badge">基准（左 / −）</span>
                {leftMsg && (
                  <StatusPill
                    value={leftMsg.processingStatus}
                    labels={STATUS_LABELS}
                  />
                )}
              </div>
              {leftMsg ? (
                <>
                  <strong>
                    <span className="mono">
                      {messageTypeCode(leftMsg.messageCode)}
                    </span>{" "}
                    {MESSAGE_LABELS[leftMsg.messageCode] ?? leftMsg.messageCode}
                  </strong>
                  <small>
                    {directionLabel(leftMsg)} ·{" "}
                    {formatTime(leftMsg.receivedAt ?? leftMsg.createdAt)}
                  </small>
                  <small className="mono" title={leftMsg.messageId}>
                    MsgId: {leftMsg.messageId ?? "-"}
                  </small>
                </>
              ) : (
                <small>未加载基准报文</small>
              )}
            </div>

            <div className="xml-diff-meta-card is-right">
              <div className="xml-diff-meta-top">
                <span className="xml-diff-side-badge">对比（右 / +）</span>
                {rightMsg && (
                  <StatusPill
                    value={rightMsg.processingStatus}
                    labels={STATUS_LABELS}
                  />
                )}
              </div>
              {rightMsg ? (
                <>
                  <strong>
                    <span className="mono">
                      {messageTypeCode(rightMsg.messageCode)}
                    </span>{" "}
                    {MESSAGE_LABELS[rightMsg.messageCode] ??
                      rightMsg.messageCode}
                  </strong>
                  <small>
                    {directionLabel(rightMsg)} ·{" "}
                    {formatTime(rightMsg.receivedAt ?? rightMsg.createdAt)}
                  </small>
                  <small className="mono" title={rightMsg.messageId}>
                    MsgId: {rightMsg.messageId ?? "-"}
                  </small>
                </>
              ) : (
                <small>未加载对比报文</small>
              )}
            </div>
          </div>
        )}

        <div className="xml-diff-toolbar">
          <div className="xml-diff-stats">
            <span className="xml-diff-stat is-added">
              +{diff.stats.added} 新增
            </span>
            <span className="xml-diff-stat is-removed">
              −{diff.stats.removed} 删除
            </span>
            <span className="xml-diff-stat is-equal">
              {diff.stats.unchanged} 行相同
            </span>
            {isDifferentCode && (
              <span className="xml-diff-stat is-warn">
                不同报文类型：{messageTypeCode(leftMsg.messageCode)} vs{" "}
                {messageTypeCode(rightMsg.messageCode)}
              </span>
            )}
            {diff.degraded && (
              <span className="xml-diff-stat is-warn">
                大报文已启用快速逐行比对模式
              </span>
            )}
          </div>
          <label className="xml-diff-toggle">
            <input
              type="checkbox"
              checked={onlyChanges}
              disabled={!hasAnyDiff}
              onChange={(event) => setOnlyChanges(event.target.checked)}
            />
            <span>仅看差异行（保留前后 2 行上下文）</span>
          </label>
        </div>

        <div className="xml-diff-body">
          {loading && <p className="empty">正在加载两条报文的 XML 载荷...</p>}
          {!loading && error && <p className="empty">{error}</p>}
          {!loading && !error && diff.rows.length === 0 && (
            <p className="empty">两条报文均无 XML 内容</p>
          )}
          {!loading && !error && diff.rows.length > 0 && !hasAnyDiff && (
            <div className="xml-diff-identical-banner">
              两条报文的格式化 XML 内容完全一致，无差异行。
            </div>
          )}
          {!loading && !error && visibleRows.length > 0 && (
            <div className="xml-diff-code" role="region" aria-label="XML 差异内容">
              {visibleRows.map((row) =>
                row.type === "collapsed" ? (
                  <div key={row.key} className="xml-diff-row is-collapsed">
                    <span className="xml-diff-ln" />
                    <span className="xml-diff-ln" />
                    <span className="xml-diff-sign">⋯</span>
                    <span className="xml-diff-text">
                      已折叠 {row.count} 行相同内容
                    </span>
                  </div>
                ) : (
                  <div key={row.key} className={`xml-diff-row is-${row.type}`}>
                    <span className="xml-diff-ln">
                      {row.leftLine ?? ""}
                    </span>
                    <span className="xml-diff-ln">
                      {row.rightLine ?? ""}
                    </span>
                    <span className="xml-diff-sign">
                      {row.type === "added"
                        ? "+"
                        : row.type === "removed"
                          ? "−"
                          : " "}
                    </span>
                    <span className="xml-diff-text">{row.text}</span>
                  </div>
                ),
              )}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
