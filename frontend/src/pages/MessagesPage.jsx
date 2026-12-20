import { useEffect, useMemo, useRef, useState } from "react";
import { DirectionCell } from "../components/DirectionCell";
import { DetailHint } from "../components/DetailHint";
import { BillPackageLink } from "../components/BillPackageLink";
import { OriginalMessageLink } from "../components/OriginalMessageLink";
import { MessageDetailBody } from "../components/MessageDetail";
import { MessageSearchFields } from "../components/MessageSearchFields";
import { PaginationBar } from "../components/PaginationBar";
import { ReturnBar, ReturnPill } from "../components/ReturnNavigation";
import { StatusPill } from "../components/StatusPill";
import { XmlDiffModal } from "../components/XmlDiffModal";
import { MessageTraceSwimlaneModal } from "../components/MessageTraceSwimlaneModal";
import {
  RadialPieMenu,
  shouldBypassRadialMenu,
} from "../components/RadialPieMenu";
import { EMPTY_MESSAGE_FILTERS } from "../constants/filters";
import {
  MESSAGE_LABELS,
  MESSAGE_RESULT_LABELS,
  SEND_LABELS,
  STATUS_LABELS,
} from "../constants/labels";
import { NOTIFICATION_SCENARIOS } from "../constants/notificationScenarios";
import {
  compactMessageId,
  directionLabel,
  formatClock,
  messageTypeCode,
} from "../utils/formatters";
import {
  abbreviateEndpointWithPath,
  formatCompactDeliveryTarget,
} from "../utils/downlinkRouting";
import { formatSubrange } from "../utils/subrange";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import { TimeCell } from "../components/TimeCell";

const NOTIFICATION_SCENARIO_NAMES = Object.fromEntries(
  NOTIFICATION_SCENARIOS.map((item) => [item.code, item.officialName]),
);

/**
 * 报文号单元格内联展示业务结果的报文编号。
 *
 * <p>CIM.001 通用业务确认按报文头 PrcCd 返回受理结果；CAS.001 通用结算结果按
 * StlRlt 返回 R20 成功或 R21 失败，两者都需要在报文号后直接给出状态。
 * CIM.004 通用业务应答按 SgnUpMk 区分签收和拒签，使用业务子类型单独渲染。
 */
const RESULT_BADGE_MESSAGE_CODES = ["CIM.001.002", "CAS.001.002"];

/** CIM.004 通用业务应答的应答标记 → 页面文案。 */
const CIM004_MARK_LABELS = {
  SU00: "签收",
  SU01: "拒签",
  SU02: "清分失败",
};

/** CIM.004 应答标记对应的颜色语气。 */
const CIM004_MARK_TONES = {
  SU00: "success",
  SU01: "failure",
  SU02: "warning",
};

/**
 * 提取跨页/跨筛选保留的轻量报文快照，用于对比工作条展示。
 */
function toDiffSnapshot(message) {
  return {
    id: message.id,
    messageCode: message.messageCode,
    processingStatus: message.processingStatus,
    messageId: message.messageId,
    receivedAt: message.receivedAt ?? message.createdAt ?? null,
  };
}

export function MessagesPage({
  messageFilters,
  updateMessageFilter,
  onApplyQuickDateRange,
  messageCodeOptions,
  channelOptions,
  setMessageFilters,
  onResetMessageFilters,
  setMessagePage,
  messagePagingMeta,
  onFirstMessagePage,
  onPrevMessagePage,
  onNextMessagePage,
  onLastMessagePage,
  onRequestExactMessageCount,
  pendingNewMessagesCount = 0,
  onJumpToLatestMessages,
  messages,
  selectedId,
  setSelectedId,
  onFocusMessage,
  focusedMessageId,
  focusedMessageToken = 0,
  onClearMessageFocus,
  messageReturn,
  onReturnFromMessage,
  onDismissMessageReturn,
  resolveOriginalMessageCode,
  messageTotal,
  messagePage,
  messagePageSize,
  setMessagePageSize,
  dashboard,
  statusCountMap,
  messageRangeStart,
  messageRangeEnd,
  detail,
  detailLoading,
  detailOriginalMessageCode,
  loading,
  sendAction,
  copyXml,
  downloadXml,
  conversation,
  onOpenBill,
  onOpenOriginalMessage,
  highlightedRowKey,
}) {
  const isDetailOpen = Boolean(selectedId);
  const currentPageMessageIds = useMemo(
    () => new Set(messages.map((item) => item.id)),
    [messages],
  );
  // 跨页、跨筛选保留已勾选的待对比报文快照（最多 2 条）。
  const [diffSelection, setDiffSelection] = useState([]);
  const [diffModalOpen, setDiffModalOpen] = useState(false);
  const [traceMessageId, setTraceMessageId] = useState(null);
  const [radialMenu, setRadialMenu] = useState({
    open: false,
    x: 0,
    y: 0,
    message: null,
  });

  // 按 Esc 快速收起右侧报文详情面板（仅在未打开对比或链路追踪弹窗时生效）。
  useEffect(() => {
    if (!isDetailOpen || diffModalOpen || traceMessageId != null) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        setSelectedId(null);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [diffModalOpen, traceMessageId, isDetailOpen, setSelectedId]);
  const [diffLoading, setDiffLoading] = useState(false);
  const [diffError, setDiffError] = useState(null);
  const [diffPair, setDiffPair] = useState({ left: null, right: null });
  const diffRequestId = useRef(0);

  /**
   * 跨列表或原消息 ID 跳转定位：目标报文所在页渲染完成后滚动到可视区中间并高亮约 4 秒。
   *
   * <p>高亮计时只在首次命中时启动，列表两秒自动刷新不会续期；每次跳转递增 `focusedMessageToken`，
   * 即使连续两次点击指向同一条原报文也会重新滚动并重播琥珀黄高亮动画。若行尚未渲染完成，
   * 以短轮询等待锚点出现，超过 8 秒放弃。
   */
  useEffect(() => {
    if (!focusedMessageId) return undefined;
    let cancelled = false;
    let highlightTimer;
    let pollTimer;
    const deadline = Date.now() + 8000;
    const scrollToFocusedRow = () => {
      if (cancelled) return;
      const row = document.querySelector(
        `tr[data-message-id="${focusedMessageId}"]`,
      );
      if (row) {
        // 重播琥珀黄入场动画，确保重复聚焦同一行也能给出明确视觉反馈。
        row.style.animation = "none";
        void row.offsetWidth;
        row.style.animation = "";
        row.scrollIntoView({
          block: "center",
          inline: "nearest",
          behavior: "smooth",
        });
        highlightTimer = window.setTimeout(() => {
          if (!cancelled) onClearMessageFocus?.();
        }, 4000);
        return;
      }
      if (Date.now() < deadline) {
        pollTimer = window.setTimeout(scrollToFocusedRow, 150);
      }
    };
    scrollToFocusedRow();
    return () => {
      cancelled = true;
      window.clearTimeout(highlightTimer);
      window.clearTimeout(pollTimer);
    };
  }, [focusedMessageId, focusedMessageToken, onClearMessageFocus]);

  const toggleDiffSelection = (message) => {
    setDiffSelection((current) => {
      if (current.some((item) => item.id === message.id)) {
        return current.filter((item) => item.id !== message.id);
      }
      if (current.length >= 2) {
        return current;
      }
      return [...current, toDiffSnapshot(message)];
    });
  };

  const removeDiffItem = (id) => {
    setDiffSelection((current) => current.filter((item) => item.id !== id));
  };

  const fetchMessageDetail = async (id) => {
    if (detail?.message?.id === id && detail?.payload) {
      return detail;
    }
    const response = await fetch(`/api/messages/${id}`);
    if (!response.ok) {
      throw new Error(`加载报文 #${id} 失败（HTTP ${response.status}）`);
    }
    return response.json();
  };

  const openXmlDiff = async () => {
    if (diffSelection.length !== 2) return;
    // 默认按主键先后排序：较早报文在左（基准），较晚报文在右（对比）。
    const [leftItem, rightItem] = [...diffSelection].sort(
      (a, b) => a.id - b.id,
    );
    const requestId = ++diffRequestId.current;
    setDiffModalOpen(true);
    setDiffLoading(true);
    setDiffError(null);
    setDiffPair({ left: null, right: null });
    try {
      const [leftDetail, rightDetail] = await Promise.all([
        fetchMessageDetail(leftItem.id),
        fetchMessageDetail(rightItem.id),
      ]);
      if (requestId !== diffRequestId.current) return;
      setDiffPair({ left: leftDetail, right: rightDetail });
    } catch (error) {
      if (requestId !== diffRequestId.current) return;
      setDiffError(error?.message || "加载对比报文失败");
    } finally {
      if (requestId === diffRequestId.current) {
        setDiffLoading(false);
      }
    }
  };

  const messageRadialItems = useMemo(() => {
    const target = radialMenu.message;
    if (!target) return [];
    const isDiffChecked = diffSelection.some((item) => item.id === target.id);
    const diffFull = !isDiffChecked && diffSelection.length >= 2;
    const pkg = String(target.businessPackageNo ?? "").trim();
    const msgId = String(target.messageId ?? "").trim();
    return [
      {
        key: "detail",
        label: "展开报文详情",
        shortLabel: "报文详情",
        hint: "查看 191B/XML/签章",
        icon: "detail",
        tone: "cyan",
        onSelect: () => setSelectedId(target.id),
      },
      {
        key: "trace",
        label: "实景链路泳道",
        shortLabel: "链路泳道",
        hint: "追踪完整交互流",
        icon: "trace",
        tone: "gold",
        onSelect: () => setTraceMessageId(target.id),
      },
      {
        key: "diff",
        label: isDiffChecked ? "移出 XML 对比" : "加入 XML 对比",
        shortLabel: isDiffChecked ? "取消对比" : "XML 对比",
        hint: isDiffChecked
          ? "从对比槽移除"
          : diffSelection.length === 1
            ? "凑齐 2 条可对比"
            : `已选 ${diffSelection.length}/2`,
        icon: "diff",
        tone: "violet",
        disabled: diffFull,
        disabledReason: "已选满 2 条报文",
        onSelect: () => toggleDiffSelection(target),
      },
      {
        key: "bill",
        label: "查看关联票据",
        shortLabel: "关联票据",
        hint: pkg ? `包尾 …${pkg.slice(-6)}` : "",
        icon: "bill",
        tone: "emerald",
        disabled: !pkg || !onOpenBill,
        disabledReason: "该报文无票据包号",
        onSelect: () =>
          onOpenBill?.(pkg, target.businessSubrange ?? "", {
            sourceRowKey: target.id,
          }),
      },
      {
        key: "download",
        label: "下载原始 XML",
        shortLabel: "下载 XML",
        hint: `${messageTypeCode(target.messageCode)}.xml`,
        icon: "download",
        tone: "amber",
        disabled: !downloadXml,
        disabledReason: "不支持下载",
        onSelect: async () => {
          try {
            const fetched = await fetchMessageDetail(target.id);
            const rawXml =
              fetched?.payload?.xmlContent ??
              fetched?.payload?.rawPayload ??
              "";
            if (!rawXml) {
              emitAppEvent(APP_EVENTS.NOTIFY, {
                message: "该报文暂无可下载的原始 XML 内容",
                tone: "warn",
              });
              return;
            }
            downloadXml(
              rawXml,
              `${messageTypeCode(target.messageCode)}-${target.messageId ?? target.id}.xml`,
            );
          } catch (error) {
            emitAppEvent(APP_EVENTS.NOTIFY, {
              message: error?.message || "下载原始 XML 失败，请稍后重试",
              tone: "error",
            });
          }
        },
      },
      {
        key: "copy",
        label: "复制 33 位消息 ID",
        shortLabel: "复制 ID",
        hint: msgId ? `…${msgId.slice(-6)}` : "",
        icon: "copy",
        tone: "cyan",
        disabled: !msgId || !copyXml,
        disabledReason: "无消息 ID",
        onSelect: () => copyXml?.(msgId, "消息 ID 已复制"),
      },
    ];
  }, [
    radialMenu.message,
    diffSelection,
    setSelectedId,
    onOpenBill,
    downloadXml,
    copyXml,
  ]);

  useEffect(() => {
    const onDemoMessageTrace = (event) => {
      const { open, messageId } = event?.detail ?? {};
      if (!open) {
        setTraceMessageId(null);
        return;
      }
      const targetId = messageId ?? selectedId ?? messages[0]?.id ?? null;
      if (targetId) {
        setTraceMessageId(targetId);
      }
    };
    window.addEventListener("demo:message-trace", onDemoMessageTrace);
    return () =>
      window.removeEventListener("demo:message-trace", onDemoMessageTrace);
  }, [messages, selectedId]);

  const swapDiffPair = () => {
    setDiffPair((current) => ({ left: current.right, right: current.left }));
  };

  const isDetailSyncing =
    Boolean(selectedId) &&
    Boolean(detailLoading) &&
    detail?.message?.id !== selectedId;

  const isCrossPageReturn = Boolean(messageReturn && !messageReturn.inPage);
  const isInPageReturn = Boolean(messageReturn?.inPage);

  return (
    <section className="message-query-page">
      {isCrossPageReturn && (
        <ReturnBar
          title={`当前定位来自「${messageReturn.pageLabel}」`}
          hint="点击返回并恢复来源页筛选、页码与滚动位置"
          actionLabel={`返回${messageReturn.pageLabel}`}
          onReturn={onReturnFromMessage}
          onDismiss={onDismissMessageReturn}
        />
      )}
      <div className={`workspace ${isDetailOpen ? "" : "detail-collapsed"}`}>
        <div
          className={`panel message-panel${
            isDetailOpen ? " is-detail-open" : ""
          }`}
        >
          <MessageSearchFields
            prefix="message-filter"
            filters={messageFilters}
            onChange={updateMessageFilter}
            onApplyQuickDateRange={onApplyQuickDateRange}
            options={messageCodeOptions}
            showDeliveryFilters
            collapsible
            channelOptions={channelOptions}
            leadingSlot={
              isInPageReturn ? (
                <ReturnPill
                  label={`返回 ${messageReturn.sourceLabel || "上一条报文"}`}
                  title={`返回${messageReturn.sourceLabel || "上一条报文"}并恢复跳转前的筛选、页码与滚动位置`}
                  onReturn={onReturnFromMessage}
                  onDismiss={onDismissMessageReturn}
                />
              ) : null
            }
            onReset={() => {
              if (onResetMessageFilters) {
                onResetMessageFilters();
              } else {
                setMessageFilters({ ...EMPTY_MESSAGE_FILTERS });
                setMessagePage(0);
              }
            }}
          />

          {diffSelection.length > 0 && (
            <div
              className="message-diff-bar"
              role="region"
              aria-label="已选待对比报文"
            >
              <div className="message-diff-bar-left">
                <span className="message-diff-bar-title">XML 对比</span>
                <div className="message-diff-chips">
                  {diffSelection.map((item) => (
                    <span key={item.id} className="message-diff-chip">
                      <button
                        type="button"
                        className="message-diff-chip-main"
                        title={`查看报文 #${item.id} 详情（${item.messageId ?? "-"}）`}
                        onClick={() => setSelectedId(item.id)}
                      >
                        <span className="mono">#{item.id}</span>
                        <strong className="mono">
                          {messageTypeCode(item.messageCode)}
                        </strong>
                        <span>
                          {STATUS_LABELS[item.processingStatus] ??
                            item.processingStatus ??
                            "-"}
                        </span>
                      </button>
                      <button
                        type="button"
                        className="message-diff-chip-remove"
                        aria-label={`移除报文 #${item.id}`}
                        title="移出对比"
                        onClick={() => removeDiffItem(item.id)}
                      >
                        ×
                      </button>
                    </span>
                  ))}
                </div>
                {diffSelection.length === 1 && (
                  <span className="message-diff-bar-hint">
                    再勾选 1 条报文即可对比（翻页或调整筛选仍会保留已选）
                  </span>
                )}
              </div>
              <div className="message-diff-bar-actions">
                <button
                  type="button"
                  className={diffSelection.length === 2 ? "secondary" : "ghost"}
                  disabled={diffSelection.length !== 2}
                  onClick={openXmlDiff}
                >
                  对比 XML ({diffSelection.length}/2)
                </button>
                <button
                  type="button"
                  className="ghost"
                  onClick={() => setDiffSelection([])}
                >
                  清空
                </button>
              </div>
            </div>
          )}

          {pendingNewMessagesCount > 0 && (
            <div className="message-fresh-banner" role="status">
              <span>
                检测到新报文动态（约 +{pendingNewMessagesCount} 条），当前页面已暂停自动覆盖
              </span>
              <button
                type="button"
                className="message-fresh-banner-btn"
                onClick={() => onJumpToLatestMessages?.()}
              >
                刷新查看最新
              </button>
            </div>
          )}

          {messagePagingMeta?.anchorMode && (
            <div className="message-anchor-banner" role="status">
              <span>已通过主键锚点直达目标报文（零深翻页开销）</span>
              <button
                type="button"
                className="message-fresh-banner-btn"
                onClick={() => onFirstMessagePage?.()}
              >
                回到最新首页
              </button>
            </div>
          )}

          {!isDetailOpen && messages.length > 0 && (
            <DetailHint label="报文详情与对话链" />
          )}

          <div className="table-wrap" data-scroll-key="messages">
            <table>
              <thead>
                <tr>
                  <th className="message-diff-col" title="勾选任意 2 条报文做 XML 对比">
                    对比
                  </th>
                  <th>时间</th>
                  <th>方向</th>
                  <th>报文名称</th>
                  <th>报文号</th>
                  <th>原报文号</th>
                  <th>票据包号</th>
                  <th>子票区间</th>
                  <th>消息 ID</th>
                  <th>原消息 ID</th>
                  <th>处理状态</th>
                  <th>发送状态</th>
                </tr>
              </thead>
              <tbody>
                {messages.map((message) => {
                  const isDiffChecked = diffSelection.some(
                    (item) => item.id === message.id,
                  );
                  const diffCheckDisabled =
                    !isDiffChecked && diffSelection.length >= 2;
                  return (
                    <tr
                      key={message.id}
                      data-row-key={message.id}
                      data-message-id={message.id}
                      data-radial-row="true"
                      className={[
                        message.id === selectedId ? "selected" : "",
                        message.id === focusedMessageId ? "is-focused" : "",
                        isDiffChecked ? "is-diff-checked" : "",
                        radialMenu.open && radialMenu.message?.id === message.id
                          ? "is-radial-target"
                          : "",
                        String(message.id) === highlightedRowKey
                          ? "is-returned"
                          : "",
                      ]
                        .filter(Boolean)
                        .join(" ")}
                      onClick={() => setSelectedId(message.id)}
                      onContextMenu={(event) => {
                        if (shouldBypassRadialMenu(event)) return;
                        event.preventDefault();
                        setRadialMenu({
                          open: true,
                          x: event.clientX,
                          y: event.clientY,
                          message,
                        });
                      }}
                    >
                      <td
                        className="message-diff-col"
                        onClick={(event) => event.stopPropagation()}
                      >
                        <label
                          className={`message-diff-checkbox${
                            diffCheckDisabled ? " is-disabled" : ""
                          }`}
                          title={
                            diffCheckDisabled
                              ? "已选满 2 条报文，取消任意一条后可重新勾选"
                              : isDiffChecked
                                ? "取消 XML 对比勾选"
                                : "勾选该报文用于 XML 对比"
                          }
                        >
                          <input
                            type="checkbox"
                            checked={isDiffChecked}
                            disabled={diffCheckDisabled}
                            aria-label={`勾选报文 #${message.id} ${
                              MESSAGE_LABELS[message.messageCode] ??
                              message.messageCode
                            } 参与 XML 对比`}
                            onChange={() => toggleDiffSelection(message)}
                          />
                        </label>
                      </td>
                      <TimeCell value={message.receivedAt ?? message.createdAt} />
                      <td className="direction-column">
                        <DirectionCell message={message} />
                      </td>
                      <td>
                        <strong>
                          {MESSAGE_LABELS[message.messageCode] ??
                            message.messageCode}
                        </strong>
                      </td>
                      <td>
                        <span
                          className="message-type-code mono"
                          title={message.messageCode}
                        >
                          {messageTypeCode(message.messageCode)}
                          {RESULT_BADGE_MESSAGE_CODES.includes(
                            message.messageCode,
                          ) &&
                            message.businessResultStatus && (
                              <span
                                className={`message-result-inline message-result-${message.businessResultStatus.toLowerCase()}`}
                                title={`${message.messageCode} ${
                                  MESSAGE_RESULT_LABELS[
                                    message.businessResultStatus
                                  ] ?? message.businessResultStatus
                                }`}
                              >
                                {MESSAGE_RESULT_LABELS[
                                  message.businessResultStatus
                                ] ?? message.businessResultStatus}
                              </span>
                            )}
                          {message.messageCode === "CIM.004.002" &&
                            message.businessSubtype && (
                              <span
                                className={`message-result-inline message-result-${
                                  CIM004_MARK_TONES[message.businessSubtype] ??
                                  "neutral"
                                }`}
                                title={`${message.messageCode} ${
                                  CIM004_MARK_LABELS[message.businessSubtype] ??
                                  message.businessSubtype
                                }`}
                              >
                                {CIM004_MARK_LABELS[message.businessSubtype] ??
                                  message.businessSubtype}
                              </span>
                            )}
                          {["CIM.018.001", "CIM.019.001"].includes(
                            message.messageCode,
                          ) &&
                            message.businessSubtype && (
                              <span
                                className="message-result-inline message-subtype-inline"
                                title={`${message.messageCode} ${message.businessSubtype}${
                                  NOTIFICATION_SCENARIO_NAMES[message.businessSubtype]
                                    ? ` · ${NOTIFICATION_SCENARIO_NAMES[message.businessSubtype]}`
                                    : ""
                                }`}
                              >
                                {NOTIFICATION_SCENARIO_NAMES[message.businessSubtype]
                                  ? `${message.businessSubtype} ${NOTIFICATION_SCENARIO_NAMES[message.businessSubtype]}`
                                  : message.businessSubtype}
                              </span>
                            )}
                        </span>
                      </td>
                      <td>
                        <span
                          className="message-type-code mono"
                          title={
                            resolveOriginalMessageCode(message) ??
                            message.originalMessageId ??
                            "-"
                          }
                        >
                          {messageTypeCode(resolveOriginalMessageCode(message))}
                        </span>
                      </td>
                      <td
                        className={`mono ${
                          message.businessPackageNo ? "bill-package-cell" : ""
                        }`.trim()}
                        title={message.businessPackageNo}
                      >
                        <BillPackageLink
                          packageNo={message.businessPackageNo}
                          subrange={message.businessSubrange}
                          onOpenBill={onOpenBill}
                          rowKey={message.id}
                        />
                      </td>
                      <td className="mono">
                        {formatSubrange(message.businessSubrange) || "-"}
                      </td>
                      <td
                        className={`mono message-id-cell${
                          isDetailOpen ? " is-compact-id" : ""
                        }`}
                        title={message.messageId ?? undefined}
                      >
                        {isDetailOpen
                          ? compactMessageId(message.messageId)
                          : (message.messageId ?? "-")}
                      </td>
                      <td
                        className={`mono message-id-cell${
                          message.originalMessageId
                            ? " original-message-cell"
                            : ""
                        }${isDetailOpen ? " is-compact-id" : ""}`}
                        title={message.originalMessageId ?? undefined}
                      >
                        {message.originalMessageId && onOpenOriginalMessage ? (
                          <OriginalMessageLink
                            originalMessageId={message.originalMessageId}
                            originalMessageCode={resolveOriginalMessageCode(
                              message,
                            )}
                            compact={isDetailOpen}
                            rowKey={message.id}
                            sourceMessageCode={message.messageCode}
                            onOpenOriginalMessage={onOpenOriginalMessage}
                          />
                        ) : isDetailOpen ? (
                          compactMessageId(message.originalMessageId)
                        ) : (
                          (message.originalMessageId ?? "-")
                        )}
                      </td>
                      <td>
                        <StatusPill
                          value={message.processingStatus}
                          labels={STATUS_LABELS}
                        />
                      </td>
                      <td className="message-send-status-cell">
                        {message.sendStatus ? (
                          <div className="message-send-status-stack">
                            <StatusPill
                              value={message.sendStatus}
                              labels={SEND_LABELS}
                            />
                            {message.sendStatus !== "NOT_REQUIRED" && (() => {
                              const compactTarget = formatCompactDeliveryTarget({
                                endpointUrl: message.deliveryEndpointUrl,
                                routeMatchType: message.deliveryRouteMatchType,
                                routeMatchLabel: message.deliveryRouteMatchLabel,
                                targetCount: message.deliveryTargetCount,
                              });
                              const urlLine =
                                (message.deliveryTargetCount ?? 0) <= 1 &&
                                message.deliveryEndpointUrl
                                  ? abbreviateEndpointWithPath(
                                      message.deliveryEndpointUrl,
                                    )
                                  : "";
                              if (!compactTarget && !urlLine) return null;
                              return (
                                <>
                                  {compactTarget && (
                                    <span
                                      className={`message-delivery-chip ${compactTarget.tone}`}
                                      title={compactTarget.tooltip}
                                    >
                                      {compactTarget.text}
                                    </span>
                                  )}
                                  {urlLine && (
                                    <span
                                      className="message-delivery-url-mini mono"
                                      title={message.deliveryEndpointUrl}
                                    >
                                      {urlLine}
                                    </span>
                                  )}
                                </>
                              );
                            })()}
                          </div>
                        ) : message.direction === "D" &&
                          message.deliveryMode === "DEDUP_MERGED" ? (
                          <div className="message-send-status-stack">
                            <span
                              className="message-delivery-mode-pill is-merged"
                              title={`同批次多渠道回调地址相同，已合并至同会话 Outbox 投递${
                                message.deliveryEndpointUrl
                                  ? `\n合并目标地址：${message.deliveryEndpointUrl}`
                                  : ""
                              }`}
                            >
                              同址合并
                            </span>
                            {message.deliveryEndpointUrl && (
                              <span
                                className="message-delivery-url-mini mono"
                                title={message.deliveryEndpointUrl}
                              >
                                {abbreviateEndpointWithPath(
                                  message.deliveryEndpointUrl,
                                )}
                              </span>
                            )}
                          </div>
                        ) : message.direction === "D" &&
                          message.deliveryMode === "SYNC_RESPONSE" ? (
                          <div className="message-send-status-stack">
                            <span
                              className="message-delivery-mode-pill is-sync"
                              title="本报文作为上行请求的同步 HTTP 响应直接返回调用方，无需创建异步下行任务"
                            >
                              同步直返
                            </span>
                          </div>
                        ) : (
                          "-"
                        )}
                      </td>
                    </tr>
                  );
                })}
                {messages.length === 0 && (
                  <tr>
                    <td colSpan="12" className="empty">
                      暂无匹配报文
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
          <PaginationBar
            total={messageTotal}
            page={messagePage}
            pageSize={messagePageSize}
            hasNext={messagePagingMeta?.hasNext}
            hasPrev={messagePagingMeta?.hasPrev}
            totalExact={messagePagingMeta?.totalExact ?? true}
            anchorMode={Boolean(messagePagingMeta?.anchorMode)}
            onFirst={onFirstMessagePage}
            onPrev={onPrevMessagePage}
            onNext={onNextMessagePage}
            onLast={onLastMessagePage}
            onPageChange={setMessagePage}
            onPageSizeChange={(size) => {
              setMessagePageSize(size);
              setMessagePage(0);
            }}
          >
            <span>
              报文总数 {dashboard.total ?? 0} · 已完成{" "}
              {statusCountMap.COMPLETED ?? 0} · 处理失败{" "}
              {statusCountMap.FAILED ?? 0} · 已拒绝{" "}
              {statusCountMap.REJECTED ?? 0}
            </span>
            <small className="message-pagination-meta">
              筛选结果{" "}
              {messagePagingMeta?.totalExact === false
                ? `${(messagePagingMeta?.totalCap ?? 10000).toLocaleString()}+`
                : messageTotal}{" "}
              条
              {messagePagingMeta?.totalExact === false && onRequestExactMessageCount && (
                <button
                  type="button"
                  className="message-exact-count-btn"
                  onClick={onRequestExactMessageCount}
                >
                  精确统计
                </button>
              )}
              {!messagePagingMeta?.anchorMode && (
                <>
                  ，当前 {messageRangeStart}-{messageRangeEnd}
                </>
              )}
              {typeof messagePagingMeta?.queryTimeMs === "number" && (
                <span className="message-query-latency" title="服务端查询耗时">
                  {messagePagingMeta.queryTimeMs} ms
                </span>
              )}
            </small>
          </PaginationBar>
        </div>

        <aside className="panel detail-panel">
          <div className="detail-panel-head">
            <h2>报文详情</h2>
            <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
              {selectedId && (
                <button
                  type="button"
                  className="gt-trigger-btn"
                  onClick={() => setTraceMessageId(selectedId)}
                  title="打开实景报文链路泳道追踪器"
                >
                  ⚡ 链路追踪
                </button>
              )}
              <button
                type="button"
                className="ghost panel-close"
                aria-label="关闭报文详情"
                onClick={() => setSelectedId(null)}
              >
                关闭
              </button>
            </div>
          </div>
          {isDetailSyncing && <p className="empty">正在加载报文详情...</p>}
          {!isDetailSyncing && !detail && (
            <p className="empty">选择左侧报文查看详情</p>
          )}
          {!isDetailSyncing && detail && (
            <MessageDetailBody
              detail={detail}
              detailOriginalMessageCode={detailOriginalMessageCode}
              loading={loading}
              sendAction={sendAction}
              copyXml={copyXml}
              downloadXml={downloadXml}
              onOpenBill={onOpenBill}
              onOpenOriginalMessage={onOpenOriginalMessage}
              allowDevActions
            />
          )}

          <h2 className="conversation-title">对话链</h2>
          <div className="timeline">
            {conversation.map((message, index) => {
              const isInCurrentPage = currentPageMessageIds.has(message.id);
              return (
                <button
                  key={message.id}
                  type="button"
                  className={`timeline-item ${
                    message.id === selectedId ? "active" : ""
                  }`}
                  title={
                    isInCurrentPage
                      ? "点击切换详情并在左侧列表滚动定位该报文"
                      : "该报文不在当前列表页，点击将自动翻页或调整筛选并聚焦定位"
                  }
                  onClick={() =>
                    onFocusMessage
                      ? onFocusMessage(message.id)
                      : setSelectedId(message.id)
                  }
                >
                  <span className="timeline-index">{index + 1}</span>
                  <span>
                    <strong>
                      {MESSAGE_LABELS[message.messageCode] ?? message.messageCode}
                      {!isInCurrentPage && (
                        <span className="timeline-offpage-badge">跨页</span>
                      )}
                    {RESULT_BADGE_MESSAGE_CODES.includes(message.messageCode) &&
                      message.businessResultStatus && (
                        <span
                          className={`message-result-inline message-result-${message.businessResultStatus.toLowerCase()}`}
                        >
                          {MESSAGE_RESULT_LABELS[message.businessResultStatus] ??
                            message.businessResultStatus}
                        </span>
                      )}
                    {message.messageCode === "CIM.004.002" &&
                      message.businessSubtype && (
                        <span
                          className={`message-result-inline message-result-${
                            CIM004_MARK_TONES[message.businessSubtype] ?? "neutral"
                          }`}
                        >
                          {CIM004_MARK_LABELS[message.businessSubtype] ??
                            message.businessSubtype}
                        </span>
                      )}
                  </strong>
                  <small>
                    {message.messageCode} · {directionLabel(message)}
                    {message.createdAt ? ` · ${formatClock(message.createdAt)}` : ""}
                    {message.sendStatus
                      ? ` · ${SEND_LABELS[message.sendStatus] ?? message.sendStatus}`
                      : ""}
                    {message.sendStatus &&
                      message.sendStatus !== "NOT_REQUIRED" && (() => {
                        const compactTarget = formatCompactDeliveryTarget({
                          endpointUrl: message.deliveryEndpointUrl,
                          routeMatchType: message.deliveryRouteMatchType,
                          routeMatchLabel: message.deliveryRouteMatchLabel,
                          targetCount: message.deliveryTargetCount,
                        });
                        const shortUrl =
                          (message.deliveryTargetCount ?? 0) <= 1 &&
                          message.deliveryEndpointUrl
                            ? abbreviateEndpointWithPath(
                                message.deliveryEndpointUrl,
                              )
                            : "";
                        if (!compactTarget && !shortUrl) return null;
                        const labelText = compactTarget
                          ? shortUrl && !compactTarget.text.includes(shortUrl.split("/")[0])
                            ? `${compactTarget.text} (${shortUrl})`
                            : compactTarget.text
                          : shortUrl;
                        return (
                          <span
                            className="timeline-delivery-target"
                            title={compactTarget?.tooltip || message.deliveryEndpointUrl}
                          >
                            {" "}
                            · → {labelText}
                          </span>
                        );
                      })()}
                    {!message.sendStatus &&
                      message.direction === "D" &&
                      message.deliveryMode === "DEDUP_MERGED" && (
                        <span
                          className="timeline-delivery-target"
                          title={
                            message.deliveryEndpointUrl
                              ? `同址合并投递：${message.deliveryEndpointUrl}`
                              : "同批次同址合并去重"
                          }
                        >
                          {" "}
                          · 同址合并
                          {message.deliveryEndpointUrl
                            ? ` → ${abbreviateEndpointWithPath(message.deliveryEndpointUrl)}`
                            : ""}
                        </span>
                      )}
                    {!message.sendStatus &&
                      message.direction === "D" &&
                      message.deliveryMode === "SYNC_RESPONSE" && (
                        <span className="timeline-delivery-target">
                          {" "}
                          · 同步直返
                        </span>
                      )}
                  </small>
                </span>
                  <StatusPill
                    value={message.processingStatus}
                    labels={STATUS_LABELS}
                  />
                </button>
              );
            })}
          </div>
        </aside>
      </div>

      <XmlDiffModal
        open={diffModalOpen}
        loading={diffLoading}
        error={diffError}
        leftDetail={diffPair.left}
        rightDetail={diffPair.right}
        onSwap={swapDiffPair}
        onClose={() => setDiffModalOpen(false)}
      />

      <MessageTraceSwimlaneModal
        open={traceMessageId != null}
        messageInstanceId={traceMessageId}
        onClose={() => setTraceMessageId(null)}
        onOpenMessage={(msgId) => {
          setTraceMessageId(null);
          if (onFocusMessage) {
            onFocusMessage(msgId);
          } else {
            setSelectedId(msgId);
          }
        }}
        copyText={copyXml}
      />

      <RadialPieMenu
        open={radialMenu.open}
        x={radialMenu.x}
        y={radialMenu.y}
        title={
          radialMenu.message
            ? messageTypeCode(radialMenu.message.messageCode)
            : "报文操作"
        }
        subtitle={
          radialMenu.message
            ? MESSAGE_LABELS[radialMenu.message.messageCode] ?? ""
            : ""
        }
        items={messageRadialItems}
        onClose={() =>
          setRadialMenu((prev) => ({ ...prev, open: false }))
        }
      />
    </section>
  );
}
