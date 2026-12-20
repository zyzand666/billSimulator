import { useState } from "react";
import { FilterCombobox } from "../../components/FilterCombobox";
import { MessageCodeCombobox } from "../../components/MessageSearchFields";
import { PaginationBar } from "../../components/PaginationBar";
import { EMPTY_EVENT_FILTERS } from "../../constants/filters";
import { HISTORY_PAGE_SIZE_OPTIONS } from "../../constants/labels";
import { formatTime } from "../../utils/formatters";
import {
  describeMasterDataEvent,
  MASTER_ENTITY_LABELS,
  MASTER_EVENT_LABELS,
} from "../../utils/masterDataChanges";

export function MasterHistoryTab({
  events,
  eventTotal,
  eventPage,
  eventPageSize,
  setEventPage,
  setEventPageSize,
  eventFilters,
  updateEventFilter,
  setEventFilters,
  eventMessageCodes,
  onShowEnterpriseByEventKey,
  onOpenMessage,
  highlightedRowKey = null,
}) {
  const [expandedEvents, setExpandedEvents] = useState(() => new Set());
  const [onlyChangedFields, setOnlyChangedFields] = useState(true);

  const eventRangeStart =
    eventTotal === 0 ? 0 : eventPage * eventPageSize + 1;
  const eventRangeEnd = Math.min((eventPage + 1) * eventPageSize, eventTotal);

  const toggleEventExpanded = (eventId) => {
    setExpandedEvents((current) => {
      const next = new Set(current);
      if (next.has(eventId)) next.delete(eventId);
      else next.add(eventId);
      return next;
    });
  };

  return (
    <div className="panel message-panel subject-history-panel">
      <div className="message-filter-bar event-filter-bar subject-filter-bar">
        <label className="filter-field" htmlFor="event-channel-code">
          <span>渠道</span>
          <input
            id="event-channel-code"
            className="mono"
            value={eventFilters.channelCode}
            onChange={(event) =>
              updateEventFilter("channelCode", event.target.value)
            }
            placeholder="如 100596"
            autoComplete="off"
          />
        </label>
        <FilterCombobox
          id="event-entity-type"
          label="业务对象"
          value={eventFilters.entityType}
          onChange={(value) => updateEventFilter("entityType", value)}
          emptyLabel="全部对象"
          options={Object.entries(MASTER_ENTITY_LABELS).map(
            ([code, label]) => ({
              value: code,
              primary: label,
              secondary: code,
            }),
          )}
        />
        <label className="filter-field" htmlFor="event-entity-key">
          <span>主数据标识</span>
          <input
            id="event-entity-key"
            className="mono"
            value={eventFilters.entityKey}
            onChange={(event) =>
              updateEventFilter("entityKey", event.target.value)
            }
            placeholder="支持模糊查询"
            autoComplete="off"
          />
        </label>
        <MessageCodeCombobox
          id="event-message-code"
          label="报文编号"
          value={eventFilters.messageCode}
          onChange={(value) => updateEventFilter("messageCode", value)}
          options={eventMessageCodes}
          placeholder="输入或选择报备报文编号"
        />
        <FilterCombobox
          id="event-event-type"
          label="变更类型"
          value={eventFilters.eventType}
          onChange={(value) => updateEventFilter("eventType", value)}
          emptyLabel="全部类型"
          options={Object.entries(MASTER_EVENT_LABELS).map(([code, label]) => ({
            value: code,
            primary: label,
            secondary: code,
          }))}
        />
        <button
          type="button"
          className="ghost filter-reset"
          onClick={() => {
            setEventFilters({ ...EMPTY_EVENT_FILTERS });
            setEventPage(0);
          }}
        >
          重置筛选
        </button>
      </div>

      <div className="subject-toolbar-row">
        <span className="subject-toolbar-meta">
          共 {eventTotal} 条主数据变更事件
        </span>
        <label className="subject-diff-toggle">
          <input
            type="checkbox"
            checked={onlyChangedFields}
            onChange={(event) => setOnlyChangedFields(event.target.checked)}
          />
          <span>仅看变更字段（隐藏未变化项）</span>
        </label>
      </div>

      <div
        className="subject-event-list subject-history-list"
        data-scroll-key="subject-history"
      >
        {events.map((event) => {
          const info = describeMasterDataEvent(event);
          const isDiffMode = info.mode === "update" || info.mode === "cancel";
          const sourceChanges =
            onlyChangedFields && isDiffMode && info.changedCount > 0
              ? info.changes.filter((change) => change.changed)
              : info.changes;
          const hiddenUnchangedCount = info.changes.length - sourceChanges.length;
          const expanded = expandedEvents.has(event.id);
          const visibleChanges = expanded
            ? sourceChanges
            : sourceChanges.slice(0, 10);
          const isReturned =
            highlightedRowKey !== null &&
            highlightedRowKey !== undefined &&
            String(event.id) === String(highlightedRowKey);

          return (
            <article
              className={`subject-event-card${isReturned ? " is-returned" : ""}`}
              data-row-key={event.id}
              key={event.id}
            >
              <div className="subject-event-head">
                <span className={`event-action ${info.tone}`}>
                  {info.actionLabel}
                </span>
                <strong>{info.entityLabel}</strong>
                <span className="mono subject-event-key">{info.keyText}</span>
                <span className="subject-event-time mono">
                  {formatTime(event.createdAt)}
                </span>
              </div>
              <p className="subject-event-meta">
                <span className="mono">{event.messageCode}</span>
                {info.messageLabel && <span>{info.messageLabel}</span>}
                {event.resultMessage && <span>{event.resultMessage}</span>}
              </p>
              {((event.entityType === "ENTERPRISE" && event.entityKey) ||
                (event.messageInstanceId && onOpenMessage)) && (
                <div className="subject-event-actions">
                  {event.entityType === "ENTERPRISE" && event.entityKey && (
                    <button
                      type="button"
                      className="link-button"
                      onClick={() => onShowEnterpriseByEventKey(event.entityKey)}
                    >
                      在企业报备中查看
                    </button>
                  )}
                  {event.messageInstanceId && onOpenMessage && (
                    <button
                      type="button"
                      className="link-button"
                      onClick={() =>
                        onOpenMessage(event.messageInstanceId, {
                          sourceRowKey: event.id,
                        })
                      }
                    >
                      查看来源报文
                    </button>
                  )}
                </div>
              )}
              {info.changedCount === 0 &&
                info.note &&
                info.note.trim() !== String(event.resultMessage ?? "").trim() && (
                  <p className="subject-event-note">{info.note}</p>
                )}
              {sourceChanges.length > 0 && (
                <>
                  <div className="subject-event-diff">
                    {visibleChanges.map((change) => (
                      <div
                        className={`subject-event-change ${
                          change.changed ? "is-changed" : "is-unchanged"
                        }`}
                        key={change.key}
                      >
                        <span className="change-label">{change.label}</span>
                        <span className="change-value">
                          {isDiffMode ? (
                            change.changed ? (
                              <>
                                <span className="change-before">
                                  {change.before}
                                </span>
                                <span className="change-arrow">→</span>
                                <span className="change-after">
                                  {change.after}
                                </span>
                              </>
                            ) : (
                              <>
                                <span className="change-after">
                                  {change.after}
                                </span>
                                <span className="change-unchanged">未变化</span>
                              </>
                            )
                          ) : (
                            <span className="change-after">{change.after}</span>
                          )}
                        </span>
                      </div>
                    ))}
                  </div>
                  <div className="subject-event-footer">
                    {sourceChanges.length > 10 && (
                      <button
                        type="button"
                        className="link-button subject-event-expand"
                        onClick={() => toggleEventExpanded(event.id)}
                      >
                        {expanded
                          ? "收起"
                          : `展开全部 ${sourceChanges.length} 项`}
                      </button>
                    )}
                    {hiddenUnchangedCount > 0 && (
                      <small className="subject-hidden-unchanged">
                        已隐藏 {hiddenUnchangedCount} 个未变化字段
                      </small>
                    )}
                  </div>
                </>
              )}
            </article>
          );
        })}
        {events.length === 0 && (
          <p className="muted subject-empty-history">暂无主数据变更事件</p>
        )}
      </div>

      <PaginationBar
        total={eventTotal}
        page={eventPage}
        pageSize={eventPageSize}
        pageSizeOptions={HISTORY_PAGE_SIZE_OPTIONS}
        onPageChange={setEventPage}
        onPageSizeChange={(size) => {
          setEventPageSize(size);
          setEventPage(0);
        }}
      >
        <span>共 {eventTotal} 条</span>
        <small>
          当前 {eventRangeStart}-{eventRangeEnd}
        </small>
      </PaginationBar>
    </div>
  );
}
