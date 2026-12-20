import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  BILL_TYPE_LABELS,
  MESSAGE_LABELS,
  SEND_LABELS,
  STATUS_LABELS,
} from "../constants/labels";
import { ROUTE_MATCH_TYPE_OPTIONS } from "../utils/downlinkRouting";
import { DatePicker } from "./DatePicker";
import { FilterCombobox } from "./FilterCombobox";
import { SubrangeRangeFields } from "./SubrangeRangeFields";

function messageLabel(code) {
  const exact = MESSAGE_LABELS[code];
  if (exact) {
    return exact;
  }
  const matchedKey = Object.keys(MESSAGE_LABELS).find((key) =>
    key.startsWith(`${code}.`),
  );
  return matchedKey ? MESSAGE_LABELS[matchedKey] : "未知报文";
}

function compactCodeKey(value) {
  return String(value ?? "")
    .trim()
    .toLowerCase()
    .replaceAll(".", "");
}

export function MessageCodeCombobox({
  id,
  label,
  value,
  onChange,
  options,
  placeholder,
}) {
  const [open, setOpen] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const [dropUp, setDropUp] = useState(false);
  const [panelStyle, setPanelStyle] = useState(null);
  const rootRef = useRef(null);
  const panelRef = useRef(null);

  const safeValue = String(value ?? "");
  const matches = useMemo(() => {
    const list = Array.isArray(options) ? options : [];
    const keyword = safeValue.trim().toLowerCase();
    const compactKeyword = compactCodeKey(safeValue);
    const available = keyword
      ? list.filter((option) => {
          const optionLabel = messageLabel(option);
          return (
            option.toLowerCase().includes(keyword) ||
            compactCodeKey(option).includes(compactKeyword) ||
            optionLabel.toLowerCase().includes(keyword)
          );
        })
      : list;
    return available.slice(0, 50);
  }, [options, safeValue]);

  useLayoutEffect(() => {
    if (!open) {
      setPanelStyle(null);
      return undefined;
    }
    const updatePosition = () => {
      const rect = rootRef.current?.getBoundingClientRect();
      if (!rect) return;
      const margin = 12;
      const gap = 4;
      const panelWidth = Math.min(
        Math.max(rect.width, 240),
        window.innerWidth - margin * 2,
      );
      const left = Math.max(
        margin,
        Math.min(rect.left, window.innerWidth - panelWidth - margin),
      );
      const spaceBelow = window.innerHeight - rect.bottom - margin - gap;
      const spaceAbove = rect.top - margin - gap;
      const flip = spaceBelow < 220 && spaceAbove > spaceBelow;
      const maxHeight = Math.max(
        140,
        Math.min(280, flip ? spaceAbove : spaceBelow),
      );
      setDropUp(flip);
      setPanelStyle(
        flip
          ? {
              left,
              bottom: window.innerHeight - rect.top + gap,
              width: panelWidth,
              maxHeight,
            }
          : {
              left,
              top: rect.bottom + gap,
              width: panelWidth,
              maxHeight,
            },
      );
    };
    updatePosition();
    const handleScroll = (event) => {
      if (panelRef.current?.contains(event.target)) return;
      updatePosition();
    };
    window.addEventListener("resize", updatePosition);
    window.addEventListener("scroll", handleScroll, true);
    return () => {
      window.removeEventListener("resize", updatePosition);
      window.removeEventListener("scroll", handleScroll, true);
    };
  }, [open]);

  useEffect(() => {
    if (!open) {
      setActiveIndex(-1);
      return undefined;
    }
    const handlePointerDown = (event) => {
      if (
        !rootRef.current?.contains(event.target) &&
        !panelRef.current?.contains(event.target)
      ) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", handlePointerDown, true);
    return () => {
      document.removeEventListener("mousedown", handlePointerDown, true);
    };
  }, [open]);

  return (
    <label className="filter-field" htmlFor={id}>
      <span>{label}</span>
      <div className="code-combobox" ref={rootRef}>
        <input
          id={id}
          role="combobox"
          aria-autocomplete="list"
          aria-expanded={open}
          aria-controls={`${id}-options`}
          aria-activedescendant={
            open && activeIndex >= 0 ? `${id}-option-${activeIndex}` : undefined
          }
          autoComplete="off"
          value={safeValue}
          placeholder={placeholder}
          onFocus={() => setOpen(true)}
          onClick={() => setOpen(true)}
          onBlur={(event) => {
            if (
              !rootRef.current?.contains(event.relatedTarget) &&
              !panelRef.current?.contains(event.relatedTarget)
            ) {
              setOpen(false);
            }
          }}
          onChange={(event) => {
            onChange(event.target.value);
            setActiveIndex(-1);
            setOpen(true);
          }}
          onKeyDown={(event) => {
            if (event.key === "Escape" || event.key === "Tab") {
              setOpen(false);
              return;
            }
            if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              event.preventDefault();
              if (!open) {
                setOpen(true);
                setActiveIndex(0);
                return;
              }
              if (matches.length === 0) return;
              const step = event.key === "ArrowDown" ? 1 : -1;
              setActiveIndex((current) => {
                const next = current < 0 ? 0 : current + step;
                const clamped =
                  next < 0
                    ? matches.length - 1
                    : next >= matches.length
                      ? 0
                      : next;
                panelRef.current
                  ?.querySelector(`#${CSS.escape(`${id}-option-${clamped}`)}`)
                  ?.scrollIntoView({ block: "nearest" });
                return clamped;
              });
              return;
            }
            if (event.key === "Enter") {
              if (open && activeIndex >= 0 && matches[activeIndex]) {
                onChange(matches[activeIndex]);
                setOpen(false);
                event.preventDefault();
                return;
              }
              const compactInput = compactCodeKey(safeValue);
              const exactMatch = matches.find(
                (option) =>
                  option.toLowerCase() === safeValue.trim().toLowerCase() ||
                  (compactInput && compactCodeKey(option) === compactInput),
              );
              if (exactMatch) {
                onChange(exactMatch);
                setOpen(false);
                event.preventDefault();
              }
            }
          }}
        />
        <span className="combobox-caret" aria-hidden="true">
          ▾
        </span>
        {open &&
          panelStyle &&
          createPortal(
            <div
              ref={panelRef}
              tabIndex={-1}
              className={`combobox-options filter-combobox-options is-portal${
                dropUp ? " open-up" : ""
              }`}
              id={`${id}-options`}
              role="listbox"
              style={panelStyle}
            >
              {matches.map((option, index) => (
                <button
                  key={option}
                  id={`${id}-option-${index}`}
                  type="button"
                  role="option"
                  aria-selected={option === safeValue}
                  className={`filter-combobox-option${
                    option === safeValue ? " selected" : ""
                  }${index === activeIndex ? " active" : ""}`}
                  onMouseDown={(event) => event.preventDefault()}
                  onMouseEnter={() => setActiveIndex(index)}
                  onClick={() => {
                    onChange(option);
                    setOpen(false);
                  }}
                >
                  <span className="combobox-option-code">{option}</span>
                  <span className="combobox-option-label">
                    {messageLabel(option)}
                  </span>
                </button>
              ))}
              {matches.length === 0 && <span>无匹配报文号</span>}
            </div>,
            document.body,
          )}
      </div>
    </label>
  );
}

/**
 * 报文与异常共用的筛选条。
 *
 * <p>`collapsible` 为真时默认只展示报文号、原报文号、票据包号和子票区间四个常用条件，
 * 票据种类、渠道、方向、处理状态、日期和消息 ID 收进“展开更多条件”，避免首屏一次铺开
 * 十余个输入框；收起状态下若隐藏条件仍有值，按钮上显示启用数量，防止出现“结果被过滤但
 * 看不到条件”的情况。异常处理页不启用折叠，保持全部条件常驻。
 */

function formatLocalYmd(date) {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

function quickDateRangeForDays(days) {
  if (!days) {
    return { timeFrom: "", timeTo: "" };
  }
  const today = new Date();
  const start = new Date(today.getFullYear(), today.getMonth(), today.getDate());
  start.setDate(start.getDate() - (days - 1));
  return {
    timeFrom: formatLocalYmd(start),
    timeTo: formatLocalYmd(today),
  };
}

export function MessageSearchFields({
  prefix,
  filters,
  onChange,
  onApplyQuickDateRange,
  options,
  onReset,
  showBillType = true,
  showDeliveryFilters = false,
  channelOptions = [],
  collapsible = false,
  leadingSlot = null,
}) {
  const quickDatePresets = useMemo(
    () => [
      { key: "today", label: "今天", ...quickDateRangeForDays(1) },
      { key: "7d", label: "近7天", ...quickDateRangeForDays(7) },
      { key: "30d", label: "近30天", ...quickDateRangeForDays(30) },
      { key: "all", label: "全部时间", timeFrom: "", timeTo: "" },
    ],
    [],
  );
  const currentTimeFrom = String(filters.timeFrom ?? "").trim();
  const currentTimeTo = String(filters.timeTo ?? "").trim();
  const isFuzzyMatch = String(filters.fuzzyMatch ?? "") === "true";

  const applyQuickDate = (preset) => {
    if (onApplyQuickDateRange) {
      onApplyQuickDateRange(preset.timeFrom, preset.timeTo);
    } else {
      onChange("timeFrom", preset.timeFrom);
      onChange("timeTo", preset.timeTo);
    }
  };
  const advancedKeys = [
    ...(showBillType ? ["billType"] : []),
    ...(showDeliveryFilters
      ? [
          "channelCode",
          "direction",
          "processingStatus",
          "sendStatus",
          "routeMatchType",
          "deliveryEndpoint",
          "timeFrom",
          "timeTo",
        ]
      : []),
    "messageId",
    "originalMessageId",
  ];
  const activeAdvancedCount = advancedKeys.filter((key) =>
    String(filters[key] ?? "").trim(),
  ).length;
  // 初次渲染时若隐藏条件已有值（例如从其他页面跳转回来），直接展开，避免条件生效但不可见。
  const [expanded, setExpanded] = useState(
    () => collapsible && activeAdvancedCount > 0,
  );
  useEffect(() => {
    if (collapsible && activeAdvancedCount > 0) {
      setExpanded(true);
    }
  }, [collapsible, activeAdvancedCount]);
  const showAdvanced = !collapsible || expanded;

  return (
    <div
      className={`message-filter-bar${collapsible ? " collapsible" : ""}`}
      data-guide="message-filters"
    >
      <MessageCodeCombobox
        id={`${prefix}-message-code`}
        label="报文号"
        value={filters.messageCode}
        onChange={(value) => onChange("messageCode", value)}
        options={options}
        placeholder="输入或选择报文号"
      />
      <MessageCodeCombobox
        id={`${prefix}-original-message-code`}
        label="原报文号"
        value={filters.originalMessageCode}
        onChange={(value) => onChange("originalMessageCode", value)}
        options={options}
        placeholder="输入或选择原报文号"
      />
      <label className="filter-field" htmlFor={`${prefix}-package-no`}>
        <span>票据包号</span>
        <input
          id={`${prefix}-package-no`}
          className="mono"
          value={filters.packageNo}
          onChange={(event) => onChange("packageNo", event.target.value)}
          placeholder={isFuzzyMatch ? "任意片段模糊匹配" : "精确 / 前缀 / 尾号快查"}
          autoComplete="off"
        />
      </label>
      <SubrangeRangeFields
        idPrefix={prefix}
        filters={filters}
        onChange={onChange}
      />
      {showAdvanced && (
        <>
          {showBillType && (
            <FilterCombobox
              id={`${prefix}-bill-type`}
              label="票据种类"
              value={filters.billType}
              onChange={(value) => onChange("billType", value)}
              emptyLabel="全部种类"
              options={Object.entries(BILL_TYPE_LABELS).map(
                ([code, label]) => ({
                  value: code,
                  primary: label,
                  secondary: code,
                }),
              )}
            />
          )}
          {showDeliveryFilters && (
            <>
              <FilterCombobox
                id={`${prefix}-channel`}
                label="渠道"
                value={filters.channelCode ?? ""}
                onChange={(value) => onChange("channelCode", value)}
                emptyLabel="全部渠道"
                options={channelOptions.map((option) => ({
                  value: option.value,
                  primary: option.name ?? option.label,
                  secondary: option.code ?? option.value,
                }))}
              />
              <FilterCombobox
                id={`${prefix}-direction`}
                label="方向"
                value={filters.direction ?? ""}
                onChange={(value) => onChange("direction", value)}
                emptyLabel="全部方向"
                options={[
                  {
                    value: "U",
                    primary: "上行",
                    secondary: "渠道 → 票交所",
                  },
                  {
                    value: "D",
                    primary: "下行",
                    secondary: "票交所 → 渠道",
                  },
                  {
                    value: "B",
                    primary: "全市场广播",
                    secondary: "票交所 → 999999",
                  },
                ]}
              />
              <FilterCombobox
                id={`${prefix}-processing-status`}
                label="处理状态"
                value={filters.processingStatus ?? ""}
                onChange={(value) => onChange("processingStatus", value)}
                emptyLabel="全部状态"
                options={Object.entries(STATUS_LABELS).map(([code, label]) => ({
                  value: code,
                  primary: label,
                  secondary: code,
                }))}
              />
              <FilterCombobox
                id={`${prefix}-send-status`}
                label="发送状态"
                value={filters.sendStatus ?? ""}
                onChange={(value) => onChange("sendStatus", value)}
                emptyLabel="全部发送状态"
                options={Object.entries(SEND_LABELS)
                  .filter(([code]) => code !== "SUCCESS" && code !== "SENDING")
                  .map(([code, label]) => ({
                    value: code,
                    primary: label,
                    secondary: code,
                  }))}
              />
              <FilterCombobox
                id={`${prefix}-route-match-type`}
                label="路由命中"
                value={filters.routeMatchType ?? ""}
                onChange={(value) => onChange("routeMatchType", value)}
                emptyLabel="全部路由级别"
                options={ROUTE_MATCH_TYPE_OPTIONS}
              />
              <label
                className="filter-field"
                htmlFor={`${prefix}-delivery-endpoint`}
              >
                <span>投递地址 / 工作站</span>
                <input
                  id={`${prefix}-delivery-endpoint`}
                  className="mono"
                  value={filters.deliveryEndpoint ?? ""}
                  onChange={(event) =>
                    onChange("deliveryEndpoint", event.target.value)
                  }
                  placeholder="IP、端口、URL 或命中标签"
                  autoComplete="off"
                />
              </label>
              <div className="filter-field">
                <label htmlFor={`${prefix}-time-from`}>起始日期</label>
                <DatePicker
                  id={`${prefix}-time-from`}
                  value={filters.timeFrom ?? ""}
                  ariaLabel="起始日期"
                  onChange={(nextDate) => onChange("timeFrom", nextDate)}
                />
              </div>
              <div className="filter-field">
                <label htmlFor={`${prefix}-time-to`}>截止日期</label>
                <DatePicker
                  id={`${prefix}-time-to`}
                  value={filters.timeTo ?? ""}
                  ariaLabel="截止日期"
                  onChange={(nextDate) => onChange("timeTo", nextDate)}
                />
                {filters.timeFrom &&
                  filters.timeTo &&
                  filters.timeFrom > filters.timeTo && (
                    <small className="range-warn-hint" role="alert">
                      起始日期晚于截止日期
                    </small>
                  )}
              </div>
            </>
          )}
          <label className="filter-field" htmlFor={`${prefix}-message-id`}>
            <span>消息 ID</span>
            <input
              id={`${prefix}-message-id`}
              className="mono"
              value={filters.messageId}
              onChange={(event) => onChange("messageId", event.target.value)}
              placeholder="输入消息 ID"
              autoComplete="off"
            />
          </label>
          <label
            className="filter-field"
            htmlFor={`${prefix}-original-message-id`}
          >
            <span>原消息 ID</span>
            <input
              id={`${prefix}-original-message-id`}
              className="mono"
              value={filters.originalMessageId}
              onChange={(event) =>
                onChange("originalMessageId", event.target.value)
              }
              placeholder="输入原消息 ID"
              autoComplete="off"
            />
          </label>
        </>
      )}
      {collapsible ? (
        <div className="filter-bar-actions">
          {leadingSlot && (
            <div className="filter-bar-leading">{leadingSlot}</div>
          )}
          {showDeliveryFilters && (
            <div className="message-quick-tools" role="group" aria-label="快捷时间与索引模式">
              <div className="message-quick-date-pills">
                {quickDatePresets.map((preset) => {
                  const active =
                    currentTimeFrom === preset.timeFrom &&
                    currentTimeTo === preset.timeTo;
                  return (
                    <button
                      key={preset.key}
                      type="button"
                      className={`message-quick-pill${active ? " is-active" : ""}`}
                      onClick={() => applyQuickDate(preset)}
                    >
                      {preset.label}
                    </button>
                  );
                })}
              </div>
              <button
                type="button"
                className={`message-match-mode-pill${isFuzzyMatch ? " is-fuzzy" : ""}`}
                title={
                  isFuzzyMatch
                    ? "当前为任意子串模糊匹配（可搜包号/消息ID中间片段）；点击切回索引极速模式"
                    : "当前为索引极速模式（支持精确、前缀与尾号秒查）；如需匹配中间片段可点击切换"
                }
                onClick={() => onChange("fuzzyMatch", isFuzzyMatch ? "" : "true")}
              >
                {isFuzzyMatch ? "任意子串" : "首尾快查"}
              </button>
            </div>
          )}
          <button
            type="button"
            className={`filter-more-toggle${
              activeAdvancedCount > 0 ? " has-active" : ""
            }`}
            aria-expanded={expanded}
            title={
              activeAdvancedCount > 0
                ? `已启用 ${activeAdvancedCount} 项更多条件`
                : "展开票据种类、渠道、方向、处理状态、日期和消息 ID 条件"
            }
            onClick={() => setExpanded((current) => !current)}
          >
            {expanded ? "收起" : "展开"}
            {!expanded && activeAdvancedCount > 0 && (
              <span className="filter-more-count">{activeAdvancedCount}</span>
            )}
            <span className="filter-more-caret" aria-hidden="true">
              {expanded ? "▴" : "▾"}
            </span>
          </button>
          <button
            type="button"
            className="ghost filter-reset"
            onClick={onReset}
          >
            重置筛选
          </button>
        </div>
      ) : (
        <button
          type="button"
          className="ghost filter-reset"
          onClick={onReset}
        >
          重置筛选
        </button>
      )}
    </div>
  );
}
