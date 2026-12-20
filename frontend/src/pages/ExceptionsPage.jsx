import { useEffect, useMemo, useState } from "react";
import { BillPackageLink } from "../components/BillPackageLink";
import { IdMicroscope } from "../components/IdMicroscope";
import { DatePicker } from "../components/DatePicker";
import { DetailHint } from "../components/DetailHint";
import { DirectionCell } from "../components/DirectionCell";
import { FilterCombobox } from "../components/FilterCombobox";
import { MessageCodeCombobox } from "../components/MessageSearchFields";
import { PaginationBar } from "../components/PaginationBar";
import { StatusPill } from "../components/StatusPill";
import { SubrangeRangeFields } from "../components/SubrangeRangeFields";
import { TimeCell } from "../components/TimeCell";
import { XmlPreview } from "../components/XmlPreview";
import { MessageTraceSwimlaneModal } from "../components/MessageTraceSwimlaneModal";
import { EMPTY_FAILURE_FILTERS } from "../constants/filters";
import {
  MESSAGE_LABELS,
  PROTOCOL_FAILURE_ERROR_LABELS,
  PROTOCOL_FAILURE_STAGE_LABELS,
  REPROCESS_LABELS,
} from "../constants/labels";
import {
  directionLabel,
  formatTime,
  messageTypeCode,
} from "../utils/formatters";
import { formatSubrange } from "../utils/subrange";
import { TransportHeaderByteMatrix } from "../components/TransportHeaderByteMatrix";

const RESOLVED_STATUSES = new Set(["REPROCESSED", "ALREADY_PROCESSED"]);

const failureStageLabel = (value) =>
  PROTOCOL_FAILURE_STAGE_LABELS[value] ?? value ?? "-";

const failureErrorLabel = (value) =>
  PROTOCOL_FAILURE_ERROR_LABELS[value] ?? value ?? "-";

const hasReprocessablePayload = (failure) =>
  Boolean(failure?.hasRawPayload || failure?.rawTransportBytes);

/**
 * 把异常记录转换为报文查询方向列使用的展示对象。
 *
 * <p>异常表本身只保存 `U/D`，分页接口从 191 字节定长传输头解析发送方/接收方
 * 6 位渠道代码并带出渠道名称；没有可解析的报文头时返回 `null`，由页面回退到
 * `directionLabel` 的“上行/下行”文案。
 */
const failureDirectionMessage = (failure) => {
  if (!failure?.senderChannelCode && !failure?.receiverChannelCode) {
    return null;
  }
  return {
    direction: failure.headerDirection || failure.direction,
    senderChannelCode: failure.senderChannelCode,
    receiverChannelCode: failure.receiverChannelCode,
    senderDisplayName: failure.senderDisplayName,
    receiverDisplayName: failure.receiverDisplayName,
    senderShortName: failure.senderShortName,
    receiverShortName: failure.receiverShortName,
  };
};

/**
 * 组装便于联调排障直接粘贴分享的异常文本摘要。
 */
const buildFailureSummaryText = (failure) => {
  if (!failure) return "";
  const direction = failureDirectionMessage(failure);
  const directionText = direction
    ? `${direction.senderDisplayName || direction.senderChannelCode || "-"} → ${
        direction.receiverDisplayName || direction.receiverChannelCode || "-"
      }`
    : directionLabel(failure.direction);
  const errorName = failureErrorLabel(failure.errorCode);
  const errorCodeLine =
    failure.errorCode && errorName !== failure.errorCode
      ? `${errorName} (${failure.errorCode})`
      : failure.errorCode || "-";
  return [
    `异常记录 #${failure.id}`,
    `接收时间：${formatTime(failure.createdAt)}`,
    `报文号：${failure.messageCode ?? "-"}（${
      MESSAGE_LABELS[failure.messageCode] ?? "未知报文"
    }）`,
    `传输方向：${directionText}`,
    `异常阶段：${failureStageLabel(failure.failureStage)}`,
    `错误码：${errorCodeLine}`,
    `异常原因：${failure.errorMessage ?? "无异常说明"}`,
    `票据包号：${failure.businessPackageNo ?? "-"}${
      failure.businessSubrange
        ? `（子票区间 ${formatSubrange(failure.businessSubrange)}）`
        : ""
    }`,
    `消息 ID：${failure.messageId ?? "-"}`,
  ].join("\n");
};

const ADVANCED_FILTER_KEYS = [
  "timeFrom",
  "timeTo",
  "originalMessageCode",
  "subrangeStart",
  "subrangeEnd",
  "messageId",
  "originalMessageId",
];

export function ExceptionsPage({
  failureTotal,
  failureSummary,
  failurePage,
  failurePageSize,
  setFailurePage,
  setFailurePageSize,
  failureFilters,
  updateFailureFilter,
  applyFailureQuickFilter,
  resetFailureFilters,
  messageCodeOptions,
  channelOptions,
  protocolFailures,
  selectedFailureId,
  setSelectedFailureId,
  onCloseDetail,
  selectedFailure,
  selectedFailureAttempts,
  selectedFailureAttemptsLoading,
  reprocessLoadingId,
  reprocessProtocolFailure,
  copyXml,
  downloadXml,
  openMessage,
  onOpenBill,
  highlightedRowKey,
}) {
  const [traceFailureId, setTraceFailureId] = useState(null);
  const activeAdvancedCount = ADVANCED_FILTER_KEYS.filter((key) =>
    String(failureFilters[key] ?? "").trim(),
  ).length;
  const [advancedExpanded, setAdvancedExpanded] = useState(
    () => activeAdvancedCount > 0,
  );
  useEffect(() => {
    if (activeAdvancedCount > 0) {
      setAdvancedExpanded(true);
    }
  }, [activeAdvancedCount]);

  const selectedDirectionMessage = selectedFailure
    ? failureDirectionMessage(selectedFailure)
    : null;

  // 按 Esc 快速收起右侧异常详情面板。
  useEffect(() => {
    if (!selectedFailure) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        onCloseDetail?.();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [onCloseDetail, selectedFailure]);

  const selectedResolutionStatus =
    selectedFailure?.resolutionStatus ??
    selectedFailureAttempts[0]?.resultStatus ??
    "OPEN";
  const selectedIsResolved = RESOLVED_STATUSES.has(selectedResolutionStatus);
  const selectedLinkedMessageId =
    selectedFailure?.reprocessedMessageId ??
    selectedFailureAttempts.find((attempt) => attempt.messageInstanceId)
      ?.messageInstanceId ??
    null;

  const activeChipKey = useMemo(() => {
    if (failureFilters.resolutionStatus === "UNRESOLVED") return "UNRESOLVED";
    if (failureFilters.failureStage) return failureFilters.failureStage;
    return "ALL";
  }, [failureFilters.failureStage, failureFilters.resolutionStatus]);

  const quickChips = useMemo(
    () => [
      {
        key: "ALL",
        label: "全部",
        count: failureSummary?.total ?? failureTotal,
        patch: { failureStage: "", resolutionStatus: "" },
      },
      {
        key: "UNRESOLVED",
        label: "仅看待补收",
        count: failureSummary?.unresolved ?? 0,
        alert: (failureSummary?.unresolved ?? 0) > 0,
        patch: { failureStage: "", resolutionStatus: "UNRESOLVED" },
      },
      {
        key: "HEADER",
        label: "报文头校验",
        count: failureSummary?.header ?? 0,
        patch: { failureStage: "HEADER", resolutionStatus: "" },
      },
      {
        key: "XSD",
        label: "XSD 校验",
        count: failureSummary?.xsd ?? 0,
        patch: { failureStage: "XSD", resolutionStatus: "" },
      },
      {
        key: "XML",
        label: "XML 解析",
        count: failureSummary?.xml ?? 0,
        patch: { failureStage: "XML", resolutionStatus: "" },
      },
      {
        key: "PROTOCOL",
        label: "协议校验",
        count: failureSummary?.protocol ?? 0,
        patch: { failureStage: "PROTOCOL", resolutionStatus: "" },
      },
      {
        key: "SYSTEM",
        label: "系统处理",
        count: failureSummary?.system ?? 0,
        patch: { failureStage: "SYSTEM", resolutionStatus: "" },
      },
    ],
    [failureSummary, failureTotal],
  );

  const selectedErrorName = selectedFailure
    ? failureErrorLabel(selectedFailure.errorCode)
    : "-";
  const showSelectedRawErrorCode =
    Boolean(selectedFailure?.errorCode) &&
    selectedErrorName !== selectedFailure?.errorCode;

  return (
    <section
      className={`workspace exception-workspace ${
        selectedFailure ? "" : "detail-collapsed"
      }`}
    >
      <div className="panel message-panel failure-panel">
        <div className="panel-title">
          <div>
            <h2>异常报文列表</h2>
            <p>
              按异常原因、报文或渠道检索协议异常，点击任意一行在右侧查看详情与原始报文
            </p>
          </div>
          <span className="failure-total-label">共 {failureTotal} 条</span>
        </div>

        <div
          className={`message-filter-bar collapsible failure-filter-bar${
            advancedExpanded ? " is-expanded" : ""
          }`}
          data-guide="message-filters"
        >
          <MessageCodeCombobox
            id="failure-filter-message-code"
            label="报文号"
            value={failureFilters.messageCode}
            onChange={(value) => updateFailureFilter("messageCode", value)}
            options={messageCodeOptions}
            placeholder="输入或选择报文号"
          />
          <label className="filter-field" htmlFor="failure-filter-package-no">
            <span>票据包号</span>
            <input
              id="failure-filter-package-no"
              className="mono"
              value={failureFilters.packageNo}
              onChange={(event) =>
                updateFailureFilter("packageNo", event.target.value)
              }
              placeholder="支持模糊查询"
              autoComplete="off"
            />
          </label>
          <label
            className="filter-field"
            htmlFor="failure-filter-error-keyword"
          >
            <span>异常原因 / 错误码</span>
            <input
              id="failure-filter-error-keyword"
              value={failureFilters.errorKeyword}
              onChange={(event) =>
                updateFailureFilter("errorKeyword", event.target.value)
              }
              placeholder="输入错误码或原因关键词"
              autoComplete="off"
            />
          </label>
          <FilterCombobox
            id="failure-filter-channel"
            label="渠道"
            value={failureFilters.channelCode ?? ""}
            onChange={(value) => updateFailureFilter("channelCode", value)}
            emptyLabel="全部渠道"
            options={channelOptions.map((option) => ({
              value: option.value,
              primary: option.name ?? option.label,
              secondary: option.code ?? option.value,
            }))}
          />
          {advancedExpanded && (
            <>
              <div className="filter-field">
                <label htmlFor="failure-filter-time-from">起始日期</label>
                <DatePicker
                  id="failure-filter-time-from"
                  value={failureFilters.timeFrom ?? ""}
                  ariaLabel="起始日期"
                  onChange={(nextDate) =>
                    updateFailureFilter("timeFrom", nextDate)
                  }
                />
              </div>
              <div className="filter-field">
                <label htmlFor="failure-filter-time-to">截止日期</label>
                <DatePicker
                  id="failure-filter-time-to"
                  value={failureFilters.timeTo ?? ""}
                  ariaLabel="截止日期"
                  onChange={(nextDate) =>
                    updateFailureFilter("timeTo", nextDate)
                  }
                />
                {failureFilters.timeFrom &&
                  failureFilters.timeTo &&
                  failureFilters.timeFrom > failureFilters.timeTo && (
                    <small className="range-warn-hint" role="alert">
                      起始日期晚于截止日期
                    </small>
                  )}
              </div>
              <MessageCodeCombobox
                id="failure-filter-original-message-code"
                label="原报文号"
                value={failureFilters.originalMessageCode}
                onChange={(value) =>
                  updateFailureFilter("originalMessageCode", value)
                }
                options={messageCodeOptions}
                placeholder="输入或选择原报文号"
              />
              <SubrangeRangeFields
                idPrefix="failure-filter"
                filters={failureFilters}
                onChange={updateFailureFilter}
              />
              <label
                className="filter-field"
                htmlFor="failure-filter-message-id"
              >
                <span>消息 ID</span>
                <input
                  id="failure-filter-message-id"
                  className="mono"
                  value={failureFilters.messageId}
                  onChange={(event) =>
                    updateFailureFilter("messageId", event.target.value)
                  }
                  placeholder="输入消息 ID"
                  autoComplete="off"
                />
              </label>
              <label
                className="filter-field"
                htmlFor="failure-filter-original-message-id"
              >
                <span>原消息 ID</span>
                <input
                  id="failure-filter-original-message-id"
                  className="mono"
                  value={failureFilters.originalMessageId}
                  onChange={(event) =>
                    updateFailureFilter("originalMessageId", event.target.value)
                  }
                  placeholder="输入原消息 ID"
                  autoComplete="off"
                />
              </label>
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
                  : "展开日期范围、原报文号、子票区间和消息 ID 条件"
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
                if (resetFailureFilters) {
                  resetFailureFilters();
                } else {
                  applyFailureQuickFilter({ ...EMPTY_FAILURE_FILTERS });
                }
              }}
            >
              重置筛选
            </button>
          </div>
        </div>

        <div
          className="exception-quick-chips"
          role="group"
          aria-label="快捷阶段与状态筛选"
        >
          {quickChips.map((chip) => {
            const isActive = activeChipKey === chip.key;
            return (
              <button
                key={chip.key}
                type="button"
                aria-pressed={isActive}
                className={[
                  "exception-quick-chip",
                  isActive ? "active" : "",
                  chip.alert && !isActive ? "has-alert" : "",
                ]
                  .filter(Boolean)
                  .join(" ")}
                onClick={() =>
                  applyFailureQuickFilter(
                    isActive && chip.key !== "ALL"
                      ? { failureStage: "", resolutionStatus: "" }
                      : chip.patch,
                  )
                }
              >
                <span>{chip.label}</span>
                <span className="exception-quick-chip-count">{chip.count}</span>
              </button>
            );
          })}
        </div>

        {!selectedFailure && protocolFailures.length > 0 && (
          <DetailHint label="异常报文详情" />
        )}

        <div className="table-wrap" data-scroll-key="exceptions">
          <table>
            <thead>
              <tr>
                <th>时间</th>
                <th>方向</th>
                <th>报文</th>
                <th>异常阶段</th>
                <th>错误码</th>
                <th>异常原因</th>
                <th>补收状态</th>
                <th>票据包号</th>
                <th>子票区间</th>
                <th>原报文号</th>
                <th>消息 ID</th>
                <th>原消息 ID</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {protocolFailures.map((failure) => {
                const directionMessage = failureDirectionMessage(failure);
                const resolutionStatus = failure.resolutionStatus ?? "OPEN";
                const isResolved = RESOLVED_STATUSES.has(resolutionStatus);
                const canReprocess =
                  !isResolved && hasReprocessablePayload(failure);
                const errorLabel = failureErrorLabel(failure.errorCode);
                const errorReason = failure.errorMessage?.trim() || "";
                return (
                  <tr
                    key={failure.id}
                    data-row-key={failure.id}
                    className={[
                      failure.id === selectedFailureId ? "selected" : "",
                      String(failure.id) === highlightedRowKey
                        ? "is-returned"
                        : "",
                    ]
                      .filter(Boolean)
                      .join(" ")}
                    onClick={() => setSelectedFailureId(failure.id)}
                  >
                    <TimeCell value={failure.createdAt} />
                    <td className="direction-column">
                      {directionMessage ? (
                        <DirectionCell message={directionMessage} />
                      ) : (
                        directionLabel(failure.direction)
                      )}
                    </td>
                    <td className="failure-message-cell">
                      <div className="failure-message-head">
                        <strong>
                          {MESSAGE_LABELS[failure.messageCode] ??
                            failure.messageCode ??
                            "未知报文"}
                        </strong>
                        {failure.messageCode && (
                          <span
                            className="message-type-code mono"
                            title={failure.messageCode}
                          >
                            {messageTypeCode(failure.messageCode)}
                          </span>
                        )}
                      </div>
                      {failure.transportMessageId && (
                        <small className="mono">
                          {failure.transportMessageId}
                        </small>
                      )}
                    </td>
                    <td>
                      <span className="failure-stage">
                        {failureStageLabel(failure.failureStage)}
                      </span>
                    </td>
                    <td
                      className="failure-code-cell"
                      title={
                        failure.errorCode
                          ? `${errorLabel} (${failure.errorCode})`
                          : errorLabel
                      }
                    >
                      <span className="failure-code-label">{errorLabel}</span>
                      {failure.errorCode && errorLabel !== failure.errorCode && (
                        <small className="mono failure-code-raw">
                          {failure.errorCode}
                        </small>
                      )}
                    </td>
                    <td
                      className="failure-reason-cell"
                      title={errorReason || "无异常说明"}
                    >
                      <span className="failure-reason-text">
                        {errorReason || "-"}
                      </span>
                    </td>
                    <td>
                      <StatusPill
                        value={resolutionStatus}
                        labels={REPROCESS_LABELS}
                      />
                    </td>
                    <td
                      className={`mono ${
                        failure.businessPackageNo ? "bill-package-cell" : ""
                      }`.trim()}
                      title={failure.businessPackageNo}
                    >
                      <BillPackageLink
                        packageNo={failure.businessPackageNo}
                        subrange={failure.businessSubrange}
                        onOpenBill={onOpenBill}
                        rowKey={failure.id}
                      />
                    </td>
                    <td className="mono">
                      {formatSubrange(failure.businessSubrange) || "-"}
                    </td>
                    <td>
                      <span
                        className="message-type-code mono"
                        title={failure.originalMessageCode ?? "-"}
                      >
                        {messageTypeCode(failure.originalMessageCode)}
                      </span>
                    </td>
                    <td
                      className="mono message-id-cell"
                      title={failure.messageId}
                    >
                      {failure.messageId ?? "-"}
                    </td>
                    <td
                      className="mono message-id-cell"
                      title={failure.originalMessageId}
                    >
                      {failure.originalMessageId ?? "-"}
                    </td>
                    <td>
                      <div
                        className="operation-group compact-actions failure-row-actions"
                        onClick={(event) => event.stopPropagation()}
                      >
                        {isResolved ? (
                          failure.reprocessedMessageId ? (
                            <button
                              type="button"
                              className="ghost"
                              title={`打开已入站报文 #${failure.reprocessedMessageId}`}
                              onClick={() =>
                                openMessage(failure.reprocessedMessageId, {
                                  sourceRowKey: failure.id,
                                })
                              }
                            >
                              查看报文
                            </button>
                          ) : (
                            <button
                              type="button"
                              className="ghost"
                              disabled
                              title="该异常已完成补收或已入站，无需重复补收"
                            >
                              已处理
                            </button>
                          )
                        ) : (
                          <button
                            type="button"
                            className="ghost"
                            disabled={
                              reprocessLoadingId === failure.id || !canReprocess
                            }
                            title={
                              canReprocess
                                ? "重新将原始传输报文送入统一入站流程"
                                : "缺少原始传输字节，无法补收"
                            }
                            onClick={() => reprocessProtocolFailure(failure.id)}
                          >
                            {reprocessLoadingId === failure.id
                              ? "处理中"
                              : "补收"}
                          </button>
                        )}
                        <button
                          type="button"
                          className="ghost"
                          disabled={!failure.rawXml}
                          onClick={() =>
                            copyXml(failure.rawXml, "原始 XML 已复制")
                          }
                        >
                          复制
                        </button>
                        <button
                          type="button"
                          className="ghost"
                          disabled={!failure.rawXml}
                          onClick={() =>
                            downloadXml(
                              failure.rawXml,
                              `protocol-failure-${failure.id}.xml`,
                            )
                          }
                        >
                          下载
                        </button>
                      </div>
                    </td>
                  </tr>
                );
              })}
              {protocolFailures.length === 0 && (
                <tr>
                  <td colSpan="13" className="empty">
                    当前筛选条件下没有协议异常报文
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <PaginationBar
          total={failureTotal}
          page={failurePage}
          pageSize={failurePageSize}
          onPageChange={setFailurePage}
          onPageSizeChange={(size) => {
            setFailurePageSize(size);
            setFailurePage(0);
          }}
        />
      </div>

      <aside className="panel detail-panel failure-detail-panel">
        {!selectedFailure && (
          <>
            <h2>异常报文详情</h2>
            <p className="empty">选择左侧异常记录查看详情</p>
          </>
        )}
        {selectedFailure && (
          <>
            <div className="failure-detail-heading">
              <div>
                <p className="eyebrow">异常记录 #{selectedFailure.id}</p>
                <h2>异常报文详情</h2>
                <p className="mono">
                  {selectedFailure.transportMessageId ?? "无传输消息号"}
                </p>
              </div>
              <div className="detail-heading-actions">
                <button
                  type="button"
                  className="gt-trigger-btn"
                  onClick={() => setTraceFailureId(selectedFailure.id)}
                  title="打开异常链路泳道追踪器"
                >
                  ⚡ 链路追踪
                </button>
                <StatusPill
                  value={selectedResolutionStatus}
                  labels={REPROCESS_LABELS}
                />
                <button
                  type="button"
                  className="ghost panel-close"
                  aria-label="关闭异常详情"
                  onClick={onCloseDetail}
                >
                  关闭
                </button>
              </div>
            </div>

            <div className="failure-error-summary">
              <div className="failure-error-summary-head">
                <div className="failure-error-summary-title">
                  <span className="failure-stage">
                    {failureStageLabel(selectedFailure.failureStage)}
                  </span>
                  <strong>{selectedErrorName}</strong>
                  {showSelectedRawErrorCode && (
                    <code className="failure-error-code-tag mono">
                      {selectedFailure.errorCode}
                    </code>
                  )}
                </div>
                <button
                  type="button"
                  className="ghost failure-copy-summary"
                  onClick={() =>
                    copyXml(
                      buildFailureSummaryText(selectedFailure),
                      "异常摘要已复制",
                    )
                  }
                >
                  复制摘要
                </button>
              </div>
              <p>{selectedFailure.errorMessage ?? "无异常说明"}</p>
            </div>

            <div className="operation-group failure-detail-actions">
              {selectedIsResolved && selectedLinkedMessageId ? (
                <button
                  type="button"
                  onClick={() =>
                    openMessage(selectedLinkedMessageId, {
                      sourceRowKey: selectedFailure.id,
                    })
                  }
                >
                  查看入站报文 #{selectedLinkedMessageId}
                </button>
              ) : (
                <button
                  type="button"
                  disabled={
                    selectedIsResolved ||
                    reprocessLoadingId === selectedFailure.id ||
                    !hasReprocessablePayload(selectedFailure)
                  }
                  title={
                    selectedIsResolved
                      ? "该异常已完成补收或已入站，无需重复补收"
                      : !hasReprocessablePayload(selectedFailure)
                        ? "缺少原始传输字节，无法补收"
                        : "重新将原始传输报文送入统一入站流程"
                  }
                  onClick={() => reprocessProtocolFailure(selectedFailure.id)}
                >
                  {selectedIsResolved
                    ? "已处理（无需重复补收）"
                    : reprocessLoadingId === selectedFailure.id
                      ? "补收处理中"
                      : "重新处理 / 补收"}
                </button>
              )}
              <button
                type="button"
                className="ghost"
                disabled={!selectedFailure.rawHeader && !selectedFailure.rawXml}
                onClick={() =>
                  copyXml(
                    `${selectedFailure.rawHeader ?? ""}${selectedFailure.rawXml ?? ""}`,
                    "完整传输报文（含 191 字节头）已复制",
                  )
                }
              >
                复制完整传输报文
              </button>
              <button
                type="button"
                className="ghost"
                disabled={!selectedFailure.rawXml}
                onClick={() =>
                  copyXml(selectedFailure.rawXml, "原始 XML 已复制")
                }
              >
                复制 XML
              </button>
              <button
                type="button"
                className="ghost"
                disabled={!selectedFailure.rawXml}
                onClick={() =>
                  downloadXml(
                    selectedFailure.rawXml,
                    `protocol-failure-${selectedFailure.id}.xml`,
                  )
                }
              >
                下载 XML
              </button>
            </div>

            <dl className="metadata failure-metadata">
              <div>
                <dt>报文号</dt>
                <dd>
                  <strong className="message-type-code mono">
                    {messageTypeCode(selectedFailure.messageCode)}
                  </strong>{" "}
                  {MESSAGE_LABELS[selectedFailure.messageCode] ??
                    selectedFailure.messageCode ??
                    "未知报文"}
                </dd>
              </div>
              <div>
                <dt>原报文号</dt>
                <dd className="mono">
                  {selectedFailure.originalMessageCode ?? "-"}
                </dd>
              </div>
              <div>
                <dt>方向</dt>
                <dd>
                  {selectedDirectionMessage ? (
                    <DirectionCell message={selectedDirectionMessage} />
                  ) : (
                    directionLabel(selectedFailure.direction)
                  )}
                </dd>
              </div>
              <div>
                <dt>消息 ID</dt>
                <dd className="mono detail-copy-row">
                  <IdMicroscope kind="msgId" value={selectedFailure.messageId} underline>
                    <span>{selectedFailure.messageId ?? "-"}</span>
                  </IdMicroscope>
                  {selectedFailure.messageId && copyXml && (
                    <button
                      type="button"
                      className="ghost inline-copy-btn"
                      onClick={() =>
                        copyXml(selectedFailure.messageId, "消息 ID 已复制")
                      }
                    >
                      复制
                    </button>
                  )}
                </dd>
              </div>
              <div>
                <dt>原消息 ID</dt>
                <dd className="mono detail-copy-row">
                  <span>
                    {selectedFailure.originalMessageId ? (
                      <IdMicroscope kind="msgId" value={selectedFailure.originalMessageId}>
                        <a
                          className="link-button mono"
                          href={`#messages?messageId=${encodeURIComponent(selectedFailure.originalMessageId)}`}
                          title="跳转到该原报文"
                        >
                          {selectedFailure.originalMessageId}
                        </a>
                      </IdMicroscope>
                    ) : (
                      "-"
                    )}
                  </span>
                  {selectedFailure.originalMessageId && copyXml && (
                    <button
                      type="button"
                      className="ghost inline-copy-btn"
                      onClick={() =>
                        copyXml(
                          selectedFailure.originalMessageId,
                          "原消息 ID 已复制",
                        )
                      }
                    >
                      复制
                    </button>
                  )}
                </dd>
              </div>
              <div>
                <dt>票据包号</dt>
                <dd className="mono">
                  <BillPackageLink
                    packageNo={selectedFailure.businessPackageNo}
                    subrange={selectedFailure.businessSubrange}
                    onOpenBill={onOpenBill}
                    rowKey={selectedFailure.id}
                  />
                </dd>
              </div>
              <div>
                <dt>子票区间</dt>
                <dd className="mono">
                  {formatSubrange(selectedFailure.businessSubrange) || "-"}
                </dd>
              </div>
              <div>
                <dt>正文字节</dt>
                <dd>{selectedFailure.bodyLength ?? "-"}</dd>
              </div>
              <div>
                <dt>接收时间</dt>
                <dd>{formatTime(selectedFailure.createdAt)}</dd>
              </div>
              <div className="failure-metadata-wide">
                <dt>正文 SHA-256</dt>
                <dd className="mono detail-copy-row">
                  <span>{selectedFailure.bodySha256 ?? "-"}</span>
                  {selectedFailure.bodySha256 && copyXml && (
                    <button
                      type="button"
                      className="ghost inline-copy-btn"
                      onClick={() =>
                        copyXml(selectedFailure.bodySha256, "正文 SHA-256 已复制")
                      }
                    >
                      复制
                    </button>
                  )}
                </dd>
              </div>
            </dl>

            <div className="detail-section-title">
              <h3>补收处理</h3>
              <span className="muted">
                已补收 {selectedFailure.reprocessCount ?? 0} 次
              </span>
            </div>
            {selectedFailureAttemptsLoading &&
              selectedFailureAttempts.length === 0 && (
                <p className="muted">正在加载补收记录...</p>
              )}
            {!selectedFailureAttemptsLoading &&
              selectedFailureAttempts.length === 0 && (
                <p className="muted">尚未执行补收处理</p>
              )}
            {selectedFailureAttempts.map((attempt, index) => (
              <div
                className={`reprocess-result ${index === 0 ? "latest" : ""}`}
                key={attempt.id}
              >
                <strong>第 {attempt.attemptNo} 次</strong>
                <StatusPill
                  value={attempt.resultStatus}
                  labels={REPROCESS_LABELS}
                />
                <span>{formatTime(attempt.createdAt)}</span>
                <span className="mono" title={attempt.resultCode ?? undefined}>
                  {attempt.resultCode
                    ? failureErrorLabel(attempt.resultCode)
                    : "-"}
                </span>
                <span>{attempt.resultMessage ?? "-"}</span>
                {attempt.messageInstanceId && (
                  <button
                    type="button"
                    className="link-button"
                    onClick={() =>
                      openMessage(attempt.messageInstanceId, {
                        sourceRowKey: selectedFailure.id,
                      })
                    }
                    title="跳转到报文查询并定位该报文，保留返回入口"
                  >
                    在报文查询中打开 #{attempt.messageInstanceId}
                  </button>
                )}
              </div>
            ))}

            <TransportHeaderByteMatrix
              title="原始报文头"
              rawHeader={selectedFailure.rawHeader}
              rawXml={selectedFailure.rawXml}
              errorCode={selectedFailure.errorCode}
              recordedBodyLength={selectedFailure.bodyLength}
              recordedBodySha256={selectedFailure.bodySha256}
              resetKey={selectedFailure.id}
              copyText={copyXml}
              copySuccessMessage="原始报文头已复制"
            />

            <div className="detail-section-title">
              <h3>原始 XML</h3>
              <span className="muted">格式化展示，源报文保持不变</span>
            </div>
            <XmlPreview
              xml={selectedFailure.rawXml}
              className="xml-content failure-xml-content"
            />
          </>
        )}
      </aside>

      <MessageTraceSwimlaneModal
        open={traceFailureId != null}
        protocolFailureId={traceFailureId}
        onClose={() => setTraceFailureId(null)}
        onOpenMessage={openMessage}
        copyText={copyXml}
      />
    </section>
  );
}
