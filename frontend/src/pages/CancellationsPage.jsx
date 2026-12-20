import { useEffect, useMemo, useState } from "react";
import "../styles/cancellations.css";
import { BillPackageLink } from "../components/BillPackageLink";
import { DatePicker } from "../components/DatePicker";
import { DetailHint } from "../components/DetailHint";
import { DirectionCell } from "../components/DirectionCell";
import { FilterCombobox } from "../components/FilterCombobox";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { PaginationBar } from "../components/PaginationBar";
import { StatusPill } from "../components/StatusPill";
import { SubrangeRangeFields } from "../components/SubrangeRangeFields";
import { TimeCell } from "../components/TimeCell";
import { EMPTY_CANCELLATION_FILTERS } from "../constants/filters";
import {
  CANCEL_STATUS_LABELS,
  CANCEL_TYPE_LABELS,
  MESSAGE_LABELS,
  MESSAGE_RESULT_LABELS,
  STATUS_LABELS,
} from "../constants/labels";
import {
  directionLabel,
  formatTime,
  messageTypeCode,
} from "../utils/formatters";
import { formatSubrange } from "../utils/subrange";

const CANCEL_MESSAGE_CODES = {
  BILL_WITHDRAW: "NES.014.001",
  TRANSFERABILITY_REVOKE: "NES.015.001",
  CIM002: "CIM.002.002",
};

const CANCEL_REASON_LABELS = {
  CANCEL_SUCCEEDED: "撤销成功",
  CANCEL_BILL_NOT_FOUND: "票据不存在",
  CANCEL_BILL_FROZEN: "票据已冻结",
  CANCEL_BILL_STOPPED: "票据已止付",
  CANCEL_AMOUNT_MISMATCH: "撤销金额与票面金额不一致",
  CANCEL_SUBRANGE_REQUIRED: "缺少子票区间",
  CANCEL_SUBRANGE_MISMATCH: "子票区间不匹配",
  CANCEL_APPLICANT_INVALID: "撤销申请人不符合要求",
  WITHDRAW_STATUS_INVALID: "票据当前状态不允许撤票",
  TRANSFERABILITY_MARK_NOT_RESTRICTED: "票据当前没有不得转让标记",
  CIM002_APPLICATION_NOT_FOUND: "原业务申请不存在",
  CIM002_STATUS_INVALID: "原业务不处于可撤销状态",
  CIM002_BUSINESS_TYPE_INVALID: "当前业务类型不支持通过 CIM.002 撤销",
  CIM002_CHANNEL_MISMATCH: "撤销申请人渠道与传输发送渠道不一致",
};

/** 撤销结果对状态变化箭头的语气：成功绿色、拒绝红色、待应答/冲突提醒色。 */
const CANCEL_FLOW_TONES = {
  SUCCEEDED: "success",
  REJECTED: "failure",
  APPLIED: "warning",
  CONFLICT: "warning",
};

const CANCEL_STATUS_CHIPS = [
  { key: "", countKey: "TOTAL", label: "全部", tone: "all" },
  { key: "SUCCEEDED", countKey: "SUCCEEDED", label: "成功", tone: "sent" },
  { key: "REJECTED", countKey: "REJECTED", label: "拒绝", tone: "failed" },
  { key: "APPLIED", countKey: "APPLIED", label: "待应答", tone: "pending" },
  { key: "CONFLICT", countKey: "CONFLICT", label: "并发冲突", tone: "retry" },
];

const RESULT_BADGE_MESSAGE_CODES = ["CIM.001.002", "CAS.001.002"];

const CIM004_MARK_LABELS = {
  SU00: "签收",
  SU01: "拒签",
  SU02: "清分失败",
};

const CIM004_MARK_TONES = {
  SU00: "success",
  SU01: "failure",
  SU02: "warning",
};

const ADVANCED_FILTER_KEYS = ["businessDate", "subrangeStart", "subrangeEnd"];

function cancellationReason(record) {
  return (
    record.reasonText ||
    CANCEL_REASON_LABELS[record.reasonCode] ||
    record.reasonCode ||
    "-"
  );
}

function cancellationMessageCode(record) {
  return record.messageCode || CANCEL_MESSAGE_CODES[record.cancelType] || "-";
}

function cancellationFlowTone(status) {
  return CANCEL_FLOW_TONES[status] ?? "neutral";
}

function cancellationDirectionMessage(record) {
  if (!record?.senderChannelCode && !record?.receiverChannelCode) {
    return null;
  }
  return {
    direction: record.direction || "U",
    senderChannelCode: record.senderChannelCode,
    receiverChannelCode: record.receiverChannelCode,
    senderDisplayName: record.senderDisplayName,
    receiverDisplayName: record.receiverDisplayName,
    senderShortName: record.senderShortName,
    receiverShortName: record.receiverShortName,
  };
}

export function CancellationsPage({
  cancellations,
  cancellationTotal,
  cancellationSummary = {},
  cancellationPage,
  cancellationPageSize,
  setCancellationPage,
  setCancellationPageSize,
  cancellationFilters,
  updateCancellationFilter,
  applyCancellationQuickFilter,
  resetCancellationFilters,
  cancellationDetail,
  loadCancellationDetail,
  setCancellationDetail,
  onOpenBill,
  onOpenMessage,
  onCopyXml,
  highlightedRowKey,
}) {
  const [messageDetail, setMessageDetail] = useState(null);
  const [messageLoading, setMessageLoading] = useState(false);
  const [messageError, setMessageError] = useState("");
  const [selectedMessageId, setSelectedMessageId] = useState(null);

  const activeAdvancedCount = ADVANCED_FILTER_KEYS.filter((key) =>
    String(cancellationFilters[key] ?? "").trim(),
  ).length;
  const [advancedExpanded, setAdvancedExpanded] = useState(
    () => activeAdvancedCount > 0,
  );
  useEffect(() => {
    if (activeAdvancedCount > 0) {
      setAdvancedExpanded(true);
    }
  }, [activeAdvancedCount]);

  const activeCancellation = cancellationDetail?.cancellation ?? null;
  const defaultMessageId = cancellationDetail?.message?.id ?? null;
  const conversation = useMemo(
    () =>
      Array.isArray(cancellationDetail?.conversation)
        ? cancellationDetail.conversation
        : [],
    [cancellationDetail?.conversation],
  );

  useEffect(() => {
    setSelectedMessageId(defaultMessageId);
  }, [activeCancellation?.id, defaultMessageId]);

  const activeMessageId = selectedMessageId ?? defaultMessageId;

  useEffect(() => {
    if (!activeMessageId) {
      setMessageDetail(null);
      setMessageError("");
      return undefined;
    }
    let cancelled = false;
    setMessageLoading(true);
    setMessageError("");
    setMessageDetail(null);
    fetch(`/api/messages/${activeMessageId}`)
      .then((response) => {
        if (!response.ok) {
          throw new Error(`加载报文详情失败：HTTP ${response.status}`);
        }
        return response.json();
      })
      .then((detail) => {
        if (!cancelled) setMessageDetail(detail);
      })
      .catch((exception) => {
        if (!cancelled) setMessageError(exception.message);
      })
      .finally(() => {
        if (!cancelled) setMessageLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [activeMessageId]);

  // 根据对话链解析当前抽屉报文的原报文编号（MessageRecord 本身不保存 originalMessageCode）。
  const resolvedOriginalMessageCode = useMemo(() => {
    const current = messageDetail?.message;
    if (!current) return null;
    if (current.originalMessageCode) return current.originalMessageCode;
    const origId = current.originalMessageId;
    if (origId) {
      const matched = conversation.find((item) => item.messageId === origId);
      if (matched?.messageCode) return matched.messageCode;
    }
    if (
      activeCancellation?.targetMessageCode &&
      current.id === activeCancellation.cancelMessageInstanceId
    ) {
      return activeCancellation.targetMessageCode;
    }
    return null;
  }, [messageDetail?.message, conversation, activeCancellation]);

  const rangeStart =
    cancellationTotal === 0 ? 0 : cancellationPage * cancellationPageSize + 1;
  const rangeEnd = Math.min(
    (cancellationPage + 1) * cancellationPageSize,
    cancellationTotal,
  );

  const copyXml = async (xml, successLabel = "原始 XML 已复制") => {
    if (!xml) return;
    if (onCopyXml) {
      await onCopyXml(xml, successLabel);
      return;
    }
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(xml);
      return;
    }
    const area = document.createElement("textarea");
    area.value = xml;
    document.body.appendChild(area);
    area.select();
    document.execCommand("copy");
    document.body.removeChild(area);
  };

  const downloadXml = (xml, fileName) => {
    if (!xml) return;
    const blob = new Blob([xml], { type: "application/xml;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = fileName || "cancellation-message.xml";
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  const summaryHeader = activeCancellation ? (
    <div
      className={`cancellation-summary-card tone-${cancellationFlowTone(
        activeCancellation.status,
      )}`}
    >
      <div className="cancellation-summary-head">
        <div className="cancellation-summary-title">
          <strong>
            {CANCEL_TYPE_LABELS[activeCancellation.cancelType] ??
              activeCancellation.cancelType}
          </strong>
          <span
            className="message-type-code mono"
            title={cancellationMessageCode(activeCancellation)}
          >
            {messageTypeCode(cancellationMessageCode(activeCancellation))}
          </span>
          <StatusPill
            value={activeCancellation.status}
            labels={CANCEL_STATUS_LABELS}
          />
        </div>
        {onOpenMessage && activeMessageId && (
          <button
            type="button"
            className="link-button"
            onClick={() => {
              const rowKey = activeCancellation.id;
              setCancellationDetail(null);
              onOpenMessage(activeMessageId, { sourceRowKey: rowKey });
            }}
          >
            在报文查询中打开 →
          </button>
        )}
      </div>

      <div className="cancellation-summary-reason">
        <p>{cancellationReason(activeCancellation)}</p>
        {activeCancellation.reasonCode && (
          <code className="cancellation-reason-code mono">
            {activeCancellation.reasonCode}
          </code>
        )}
      </div>

      <dl className="metadata cancellation-summary-meta">
        <div>
          <dt>票据状态变化</dt>
          <dd>
            <span className="cancellation-status-flow">
              <span className="cancellation-status-chip">
                {activeCancellation.oldBillStatus ?? "-"}
              </span>
              <span className="cancellation-status-arrow" aria-hidden="true">
                →
              </span>
              <span
                className={`cancellation-status-chip ${cancellationFlowTone(
                  activeCancellation.status,
                )}`}
              >
                {activeCancellation.newBillStatus ?? "-"}
              </span>
            </span>
          </dd>
        </div>
        <div>
          <dt>业务日期</dt>
          <dd>{activeCancellation.businessDate ?? "-"}</dd>
        </div>
        <div>
          <dt>票据包号</dt>
          <dd className="mono">
            <BillPackageLink
              packageNo={activeCancellation.packageNo}
              subrange={activeCancellation.businessSubrange}
              onOpenBill={onOpenBill}
              rowKey={activeCancellation.id}
            />
          </dd>
        </div>
        <div>
          <dt>子票区间</dt>
          <dd className="mono">
            {formatSubrange(activeCancellation.businessSubrange) || "-"}
          </dd>
        </div>
        <div>
          <dt>申请时间</dt>
          <dd>
            {formatTime(
              activeCancellation.messageReceivedAt ??
                activeCancellation.createdAt,
            )}
          </dd>
        </div>
        <div>
          <dt>完成时间</dt>
          <dd>{formatTime(activeCancellation.completedAt)}</dd>
        </div>
        {activeCancellation.targetMessageCode && (
          <div>
            <dt>被撤销原报文</dt>
            <dd>
              <strong className="message-type-code mono">
                {messageTypeCode(activeCancellation.targetMessageCode)}
              </strong>{" "}
              {MESSAGE_LABELS[activeCancellation.targetMessageCode] ??
                activeCancellation.targetMessageCode}
            </dd>
          </div>
        )}
      </dl>
    </div>
  ) : null;

  return (
    <section className="panel cancellation-panel">
      <div className="panel-title">
        <div>
          <h2>撤销业务记录</h2>
          <p>
            集中追踪撤票（NES.014）、不得转让标记撤销（NES.015）与通用业务撤销（CIM.002）的结果、票据状态变化与完整对话链。
          </p>
        </div>
        <span className="failure-total-label">共 {cancellationTotal} 条</span>
      </div>

      <div
        className={`message-filter-bar collapsible cancellation-filter-bar${
          advancedExpanded ? " is-expanded" : ""
        }`}
      >
        <FilterCombobox
          id="cancellation-filter-type"
          label="撤销类型"
          value={cancellationFilters.cancelType}
          onChange={(value) => updateCancellationFilter("cancelType", value)}
          emptyLabel="全部类型"
          options={Object.entries(CANCEL_TYPE_LABELS).map(([code, label]) => ({
            value: code,
            primary: label,
            secondary: CANCEL_MESSAGE_CODES[code] ?? code,
          }))}
        />
        <label className="filter-field" htmlFor="cancellation-filter-package">
          <span>票据包号</span>
          <input
            id="cancellation-filter-package"
            className="mono"
            value={cancellationFilters.packageNo}
            onChange={(event) =>
              updateCancellationFilter("packageNo", event.target.value)
            }
            placeholder="输入包号片段"
            autoComplete="off"
          />
        </label>
        <label className="filter-field" htmlFor="cancellation-filter-reason">
          <span>结果原因 / 原因码</span>
          <input
            id="cancellation-filter-reason"
            value={cancellationFilters.reasonKeyword ?? ""}
            onChange={(event) =>
              updateCancellationFilter("reasonKeyword", event.target.value)
            }
            placeholder="输入拒收原因或原因码"
            autoComplete="off"
          />
        </label>
        <label className="filter-field" htmlFor="cancellation-filter-message-id">
          <span>消息 ID</span>
          <input
            id="cancellation-filter-message-id"
            className="mono"
            value={cancellationFilters.messageId ?? ""}
            onChange={(event) =>
              updateCancellationFilter("messageId", event.target.value)
            }
            placeholder="输入撤销报文消息 ID"
            autoComplete="off"
          />
        </label>
        {advancedExpanded && (
          <>
            <FilterCombobox
              id="cancellation-filter-status"
              label="结果状态"
              value={cancellationFilters.status}
              onChange={(value) => updateCancellationFilter("status", value)}
              emptyLabel="全部状态"
              options={Object.entries(CANCEL_STATUS_LABELS).map(
                ([code, label]) => ({
                  value: code,
                  primary: label,
                  secondary: code,
                }),
              )}
            />
            <div className="filter-field">
              <label htmlFor="cancellation-filter-date">业务日期</label>
              <DatePicker
                id="cancellation-filter-date"
                value={cancellationFilters.businessDate}
                ariaLabel="业务日期"
                onChange={(nextDate) =>
                  updateCancellationFilter("businessDate", nextDate)
                }
              />
            </div>
            <SubrangeRangeFields
              idPrefix="cancellation-filter"
              filters={cancellationFilters}
              onChange={updateCancellationFilter}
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
                : "展开结果状态、业务日期和子票区间条件"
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
              if (resetCancellationFilters) {
                resetCancellationFilters();
              } else {
                applyCancellationQuickFilter({ ...EMPTY_CANCELLATION_FILTERS });
              }
            }}
          >
            重置筛选
          </button>
        </div>
      </div>

      <div className="cancellation-toolbar-row">
        <div
          className="downlink-status-chips"
          role="group"
          aria-label="撤销结果快捷筛选"
        >
          {CANCEL_STATUS_CHIPS.map((chip) => {
            const active = cancellationFilters.status === chip.key;
            const count =
              chip.countKey === "TOTAL"
                ? Number(cancellationSummary.TOTAL ?? cancellationTotal)
                : Number(cancellationSummary[chip.countKey] ?? 0);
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
                    ? "查看全部撤销记录"
                    : active
                      ? `点击取消「${chip.label}」筛选`
                      : `点击仅看「${chip.label}」记录`
                }
                onClick={() =>
                  applyCancellationQuickFilter({
                    status: chip.key === "" ? "" : active ? "" : chip.key,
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

      {!activeCancellation && cancellations.length > 0 && (
        <DetailHint label="撤销业务详情与对话链" />
      )}

      <div className="table-wrap" data-scroll-key="cancellations">
        <table>
          <thead>
            <tr>
              <th>时间</th>
              <th>方向</th>
              <th>撤销业务</th>
              <th>状态变化</th>
              <th>结果</th>
              <th>结果说明</th>
              <th>票据包号</th>
              <th>子票区间</th>
              <th>业务日期</th>
              <th>消息 ID</th>
            </tr>
          </thead>
          <tbody>
            {cancellations.map((record) => {
              const messageCode = cancellationMessageCode(record);
              const directionMessage = cancellationDirectionMessage(record);
              const selected = activeCancellation?.id === record.id;
              const reasonText = cancellationReason(record);
              const showReasonCode =
                Boolean(record.reasonCode) &&
                record.reasonCode !== "CANCEL_SUCCEEDED" &&
                record.reasonCode !== reasonText;
              return (
                <tr
                  key={record.id}
                  data-row-key={record.id}
                  className={[
                    selected ? "selected" : "",
                    String(record.id) === highlightedRowKey
                      ? "is-returned"
                      : "",
                  ]
                    .filter(Boolean)
                    .join(" ")}
                  onClick={() => loadCancellationDetail(record.id)}
                >
                  <TimeCell
                    value={record.messageReceivedAt ?? record.createdAt}
                  />
                  <td className="direction-column">
                    {directionMessage ? (
                      <DirectionCell message={directionMessage} />
                    ) : (
                      directionLabel(record.direction || "U")
                    )}
                  </td>
                  <td className="cancellation-biz-cell">
                    <div className="cancellation-biz-head">
                      <strong>
                        {CANCEL_TYPE_LABELS[record.cancelType] ??
                          record.cancelType}
                      </strong>
                      <span
                        className="message-type-code mono"
                        title={messageCode}
                      >
                        {messageTypeCode(messageCode)}
                      </span>
                    </div>
                    {record.targetMessageCode && (
                      <small className="mono">
                        原 {messageTypeCode(record.targetMessageCode)}{" "}
                        {MESSAGE_LABELS[record.targetMessageCode] ?? ""}
                      </small>
                    )}
                  </td>
                  <td>
                    <span className="cancellation-status-flow">
                      <span className="cancellation-status-chip">
                        {record.oldBillStatus ?? "-"}
                      </span>
                      <span
                        className="cancellation-status-arrow"
                        aria-hidden="true"
                      >
                        →
                      </span>
                      <span
                        className={`cancellation-status-chip ${cancellationFlowTone(
                          record.status,
                        )}`}
                      >
                        {record.newBillStatus ?? "-"}
                      </span>
                    </span>
                  </td>
                  <td>
                    <StatusPill
                      value={record.status}
                      labels={CANCEL_STATUS_LABELS}
                    />
                  </td>
                  <td
                    className={`cancellation-reason-cell${
                      record.status === "REJECTED" ? " is-rejected" : ""
                    }`}
                    title={
                      record.reasonCode
                        ? `${reasonText} (${record.reasonCode})`
                        : reasonText
                    }
                  >
                    <span className="cancellation-reason-text">
                      {reasonText}
                    </span>
                    {showReasonCode && (
                      <small className="mono cancellation-reason-raw">
                        {record.reasonCode}
                      </small>
                    )}
                  </td>
                  <td
                    className={`mono ${
                      record.packageNo ? "bill-package-cell" : ""
                    }`.trim()}
                    title={record.packageNo}
                  >
                    <BillPackageLink
                      packageNo={record.packageNo}
                      subrange={record.businessSubrange}
                      onOpenBill={onOpenBill}
                    />
                  </td>
                  <td className="mono">
                    {formatSubrange(record.businessSubrange) || "-"}
                  </td>
                  <td className="mono">{record.businessDate ?? "-"}</td>
                  <td className="mono message-id-cell">
                    <span
                      className="cancellation-message-id"
                      title={record.messageId}
                    >
                      {record.messageId ?? "-"}
                    </span>
                  </td>
                </tr>
              );
            })}
            {cancellations.length === 0 && (
              <tr>
                <td colSpan="10" className="empty">
                  当前筛选条件下没有撤销记录
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      <PaginationBar
        total={cancellationTotal}
        page={cancellationPage}
        pageSize={cancellationPageSize}
        onPageChange={setCancellationPage}
        onPageSizeChange={(size) => {
          setCancellationPageSize(size);
          setCancellationPage(0);
        }}
      >
        <span>共 {cancellationTotal} 条</span>
        <small>
          当前 {rangeStart}-{rangeEnd}
        </small>
      </PaginationBar>

      <MessageDetailDrawer
        open={Boolean(activeCancellation)}
        detail={messageDetail}
        detailOriginalMessageCode={resolvedOriginalMessageCode}
        loading={messageLoading}
        error={messageError}
        sendAction={async () => {}}
        copyXml={copyXml}
        downloadXml={downloadXml}
        onOpenBill={onOpenBill}
        sourceLabel="撤销业务详情与关联报文"
        hint="下方对话链可切换查看撤销申请、确认及转发报文"
        headerExtra={summaryHeader}
        onClose={() => setCancellationDetail(null)}
      >
        <div className="detail-section-title">
          <h2 className="conversation-title">对话链</h2>
          <span className="muted">共 {conversation.length} 条</span>
        </div>
        <div className="timeline">
          {conversation.map((message, index) => (
            <button
              key={message.id}
              type="button"
              className={`timeline-item ${
                message.id === (messageDetail?.message?.id ?? activeMessageId)
                  ? "active"
                  : ""
              }`}
              onClick={() => setSelectedMessageId(message.id)}
            >
              <span className="timeline-index">{index + 1}</span>
              <span>
                <strong>
                  {MESSAGE_LABELS[message.messageCode] ?? message.messageCode}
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
                          CIM004_MARK_TONES[message.businessSubtype] ??
                          "neutral"
                        }`}
                      >
                        {CIM004_MARK_LABELS[message.businessSubtype] ??
                          message.businessSubtype}
                      </span>
                    )}
                </strong>
                <small>
                  {message.messageCode} · {directionLabel(message)}
                </small>
              </span>
              <StatusPill
                value={message.processingStatus}
                labels={STATUS_LABELS}
              />
            </button>
          ))}
        </div>
      </MessageDetailDrawer>
    </section>
  );
}
