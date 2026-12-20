import { useEffect, useMemo, useState } from "react";
import { BillPackageLink } from "../components/BillPackageLink";
import { DatePicker } from "../components/DatePicker";
import { DetailHint } from "../components/DetailHint";
import { DirectionCell } from "../components/DirectionCell";
import { FilterCombobox } from "../components/FilterCombobox";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { PaginationBar } from "../components/PaginationBar";
import { SideDrawer } from "../components/SideDrawer";
import { StatusPill } from "../components/StatusPill";
import { SubrangeRangeFields } from "../components/SubrangeRangeFields";
import { TimeCell } from "../components/TimeCell";
import { EMPTY_TRADE_INFO_FILTERS } from "../constants/filters";
import {
  MESSAGE_LABELS,
  MESSAGE_RESULT_LABELS,
  STATUS_LABELS,
  TRADE_CONTRACT_TYPE_LABELS,
  TRADE_INFO_BEHAVIOR_LABELS,
  TRADE_INFO_MODE_LABELS,
  TRADE_INFO_REGISTRATION_TYPE_LABELS,
  TRADE_INFO_STATUS_LABELS,
  TRADE_INVOICE_TYPE_LABELS,
} from "../constants/labels";
import {
  formatAmount,
  formatTime,
  messageTypeCode,
} from "../utils/formatters";
import { formatSubrange, parseSubrangeNumbers } from "../utils/subrange";

const DOCUMENT_SECTIONS = [
  { type: "CONTRACT", label: "合同/订单", key: "contracts" },
  { type: "INVOICE", label: "发票", key: "invoices" },
  { type: "OTHER", label: "其他凭证", key: "otherVouchers" },
];

const ADVANCED_FILTER_KEYS = [
  "subrangeStart",
  "subrangeEnd",
  "registrationType",
  "tradeMode",
  "dateFrom",
  "dateTo",
];

const TRADE_STATUS_CHIPS = [
  { key: "", countKey: "TOTAL", label: "全部", tone: "all" },
  { key: "ACTIVE", countKey: "ACTIVE", label: "有效", tone: "sent" },
  { key: "DELETED", countKey: "DELETED", label: "已删除", tone: "failed" },
];

const TRADE_VALIDATION_MODE_TEXTS = {
  OFF: "OFF（仅结构）",
  BASIC: "BASIC（单据规则）",
  STRICT: "STRICT（严格校验）",
};

const PARTY_KIND_LABELS = {
  D: "直接主体",
  N: "非直接主体",
  DIRECT: "直接主体",
  INDIRECT: "非直接主体",
};

const MESSAGE_CATEGORY_TABS = [
  { key: "ALL", label: "全部" },
  { key: "REG", label: "登记 CIM.031" },
  { key: "QRY", label: "查询应答 CIM.032·033" },
  { key: "ACK", label: "确认回执 CIM.001" },
];

const RESULT_BADGE_MESSAGE_CODES = ["CIM.001.002", "CIM.033.001"];

function displayName(name, identifier) {
  if (name && identifier) return `${name}（${identifier}）`;
  return name || identifier || "-";
}

function attachmentMap(attachments) {
  const map = {};
  for (const attachment of attachments ?? []) {
    const key = `${attachment.documentType}|${attachment.documentNo}`;
    if (!map[key]) map[key] = [];
    map[key].push(attachment.attachmentNo);
  }
  return map;
}

function sumAmount(rows, field) {
  let total = 0;
  let hasValue = false;
  for (const row of rows ?? []) {
    const raw = row?.[field];
    if (raw === null || raw === undefined || raw === "") continue;
    const numeric = Number(raw);
    if (Number.isFinite(numeric)) {
      total += numeric;
      hasValue = true;
    }
  }
  return hasValue ? total : null;
}

function sameSubrange(left, right) {
  const a = String(left ?? "").trim();
  const b = String(right ?? "").trim();
  if (!a || !b) return false;
  if (a === b) return true;
  const parsedA = parseSubrangeNumbers(a);
  const parsedB = parseSubrangeNumbers(b);
  if (!parsedA || !parsedB) return false;
  return parsedA.start === parsedB.start && parsedA.end === parsedB.end;
}

function messageCategory(message) {
  const code = message?.messageCode;
  if (code === "CIM.031.001") return "REG";
  if (code === "CIM.032.001" || code === "CIM.033.001") return "QRY";
  if (code === "CIM.001.002") return "ACK";
  return "OTHER";
}

function partyEntries(record) {
  if (!record) return [];
  return [
    {
      role: "购买方",
      name: record.buyerName,
      partyKind: record.buyerPartyKind,
      channelCode: record.buyerChannelCode,
      identifier: record.buyerIdentifier,
      socCode: record.buyerSocCode,
      distType: record.buyerDistType,
      ticketAccount: record.buyerTicketAccount,
      bankAccountName: record.buyerBankAccountName,
      bankAccountNo: record.buyerBankAccountNo,
      openBranchId: record.buyerOpenBranchId,
    },
    {
      role: "销售方",
      name: record.sellerName,
      partyKind: record.sellerPartyKind,
      channelCode: record.sellerChannelCode,
      identifier: record.sellerIdentifier,
      socCode: record.sellerSocCode,
      distType: record.sellerDistType,
      ticketAccount: record.sellerTicketAccount,
      bankAccountName: record.sellerBankAccountName,
      bankAccountNo: record.sellerBankAccountNo,
      openBranchId: record.sellerOpenBranchId,
    },
    {
      role: "登记方",
      name: record.registrantName,
      partyKind: record.registrantPartyKind,
      channelCode: record.registrantChannelCode,
      identifier: record.registrantIdentifier,
      socCode: record.registrantSocCode,
      distType: record.registrantDistType,
      ticketAccount: record.registrantTicketAccount,
      bankAccountName: record.registrantBankAccountName,
      bankAccountNo: record.registrantBankAccountNo,
      openBranchId: record.registrantOpenBranchId,
    },
  ];
}

function hasPartyAccountDetails(party) {
  return Boolean(
    party.socCode ||
      party.ticketAccount ||
      party.bankAccountNo ||
      party.bankAccountName ||
      party.openBranchId,
  );
}

export function TradeInfoPage({
  tradeInfos,
  tradeInfoTotal,
  tradeInfoSummary = {},
  tradeInfoPage,
  tradeInfoPageSize,
  setTradeInfoPage,
  setTradeInfoPageSize,
  tradeInfoFilters,
  updateTradeInfoFilter,
  applyTradeInfoQuickFilter,
  resetTradeInfoFilters,
  tradeInfoDetail,
  tradeInfoDetailLoading = false,
  loadTradeInfoDetail,
  onCloseTradeInfoDetail,
  onOpenBill,
  onOpenMessage,
  onOpenTradeValidationConfig,
  highlightedRowKey,
  tradeValidationMode = "OFF",
  tradeDocumentLimit = 200,
  onCopyXml,
}) {
  const [messageDetail, setMessageDetail] = useState(null);
  const [messageLoading, setMessageLoading] = useState(false);
  const [messageError, setMessageError] = useState("");
  const [selectedMessageId, setSelectedMessageId] = useState(null);
  const [messageCategoryFilter, setMessageCategoryFilter] = useState("ALL");
  const [onlyCurrentSubrange, setOnlyCurrentSubrange] = useState(false);

  const activeAdvancedCount = ADVANCED_FILTER_KEYS.filter((key) =>
    String(tradeInfoFilters[key] ?? "").trim(),
  ).length;
  const [advancedExpanded, setAdvancedExpanded] = useState(
    () => activeAdvancedCount > 0,
  );
  useEffect(() => {
    if (activeAdvancedCount > 0) {
      setAdvancedExpanded(true);
    }
  }, [activeAdvancedCount]);

  useEffect(() => {
    setSelectedMessageId(null);
    setMessageDetail(null);
    setMessageCategoryFilter("ALL");
    setOnlyCurrentSubrange(false);
  }, [tradeInfoDetail?.record?.id]);

  useEffect(() => {
    if (!selectedMessageId) {
      setMessageDetail(null);
      setMessageError("");
      return undefined;
    }
    let cancelled = false;
    setMessageLoading(true);
    setMessageError("");
    fetch(`/api/messages/${selectedMessageId}`)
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
  }, [selectedMessageId]);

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
    link.download = fileName || "trade-info-message.xml";
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  const detail = tradeInfoDetail;
  const record = detail?.record ?? null;
  const attachments = useMemo(
    () => attachmentMap(detail?.attachments),
    [detail?.attachments],
  );
  const invoiceUsage = detail?.invoiceUsage ?? {};
  const messages = useMemo(
    () => (Array.isArray(detail?.messages) ? detail.messages : []),
    [detail?.messages],
  );
  const latestMessageId = record?.lastMessageInstanceId ?? null;
  const hasSplitSubrange = Boolean(
    record?.subrange && String(record.subrange).trim() !== "0",
  );

  const messageCounts = useMemo(() => {
    const base =
      onlyCurrentSubrange && hasSplitSubrange
        ? messages.filter((msg) =>
            sameSubrange(msg.businessSubrange, record?.subrange),
          )
        : messages;
    const counts = { ALL: base.length, REG: 0, QRY: 0, ACK: 0 };
    for (const msg of base) {
      const cat = messageCategory(msg);
      if (counts[cat] !== undefined) counts[cat] += 1;
    }
    return counts;
  }, [hasSplitSubrange, messages, onlyCurrentSubrange, record?.subrange]);

  const filteredMessages = useMemo(() => {
    return messages.filter((msg) => {
      if (
        onlyCurrentSubrange &&
        hasSplitSubrange &&
        !sameSubrange(msg.businessSubrange, record?.subrange)
      ) {
        return false;
      }
      if (messageCategoryFilter === "ALL") return true;
      return messageCategory(msg) === messageCategoryFilter;
    });
  }, [
    hasSplitSubrange,
    messageCategoryFilter,
    messages,
    onlyCurrentSubrange,
    record?.subrange,
  ]);

  const parties = useMemo(() => partyEntries(record), [record]);
  const partiesWithAccountCount = useMemo(
    () => parties.filter(hasPartyAccountDetails).length,
    [parties],
  );

  const contractTotalAmount = useMemo(
    () => sumAmount(detail?.contracts, "contAmount"),
    [detail?.contracts],
  );
  const invoiceTotalAmount = useMemo(
    () => sumAmount(detail?.invoices, "invoiceAmount"),
    [detail?.invoices],
  );
  const invoiceTotalWithTax = useMemo(
    () => sumAmount(detail?.invoices, "amountWithTax"),
    [detail?.invoices],
  );
  const invoiceTotalWithoutTax = useMemo(
    () => sumAmount(detail?.invoices, "amountWithoutTax"),
    [detail?.invoices],
  );

  const hasAnyFilter = Object.values(tradeInfoFilters).some((value) =>
    String(value ?? "").trim(),
  );

  const modeKey = String(tradeValidationMode ?? "OFF").toUpperCase();
  const modeLabel =
    TRADE_VALIDATION_MODE_TEXTS[modeKey] ?? String(tradeValidationMode);

  const lookupInvoiceRegistrations = (invoiceNo) => {
    if (!invoiceNo) return;
    onCloseTradeInfoDetail?.();
    applyTradeInfoQuickFilter?.({
      ...EMPTY_TRADE_INFO_FILTERS,
      documentNo: invoiceNo,
    });
  };

  return (
    <section className="panel trade-info-panel">
      <div className="panel-title">
        <div>
          <h2>贸易信息记录</h2>
          <p>
            展示 CIM.031.001 登记的票据行为、贸易金额、买卖双方账户、合同/订单、发票、
            其他凭证及 CIM.031/032/033 关联报文；点击行在右侧查看明细。
          </p>
        </div>
        <div className="trade-info-title-actions">
          <span className="failure-total-label">共 {tradeInfoTotal} 条</span>
          <button
            type="button"
            className={`trade-mode-badge is-${modeKey.toLowerCase()}`}
            title="点击前往参数配置定位并调整 CIM.031 贸易背景校验强度"
            onClick={() => {
              if (onOpenTradeValidationConfig) {
                onOpenTradeValidationConfig();
              } else {
                window.location.hash = "parameter-config";
              }
            }}
          >
            校验模式：{modeLabel} · 单据上限 {tradeDocumentLimit} →
          </button>
        </div>
      </div>

      <div
        className={`message-filter-bar collapsible trade-info-filter-bar${
          advancedExpanded ? " is-expanded" : ""
        }`}
        data-guide="trade-info-filters"
      >
        <label className="filter-field" htmlFor="trade-info-package">
          <span>票据包号</span>
          <input
            id="trade-info-package"
            className="mono"
            value={tradeInfoFilters.packageNo}
            onChange={(event) =>
              updateTradeInfoFilter("packageNo", event.target.value)
            }
            placeholder="输入包号片段"
            autoComplete="off"
          />
        </label>
        <FilterCombobox
          id="trade-info-filter-behavior"
          label="票据行为"
          value={tradeInfoFilters.billBehavior}
          onChange={(value) => updateTradeInfoFilter("billBehavior", value)}
          emptyLabel="全部行为"
          options={Object.entries(TRADE_INFO_BEHAVIOR_LABELS).map(
            ([code, label]) => ({
              value: code,
              primary: label,
              secondary: code,
            }),
          )}
        />
        <label className="filter-field" htmlFor="trade-info-company">
          <span>企业</span>
          <input
            id="trade-info-company"
            value={tradeInfoFilters.company}
            onChange={(event) =>
              updateTradeInfoFilter("company", event.target.value)
            }
            placeholder="名称或识别代码"
            autoComplete="off"
          />
        </label>
        <label className="filter-field" htmlFor="trade-info-document">
          <span>单据编号</span>
          <input
            id="trade-info-document"
            className="mono"
            value={tradeInfoFilters.documentNo}
            onChange={(event) =>
              updateTradeInfoFilter("documentNo", event.target.value)
            }
            placeholder="合同/发票/其他凭证"
            autoComplete="off"
          />
        </label>

        {advancedExpanded && (
          <>
            <FilterCombobox
              id="trade-info-filter-registration"
              label="登记类型"
              value={tradeInfoFilters.registrationType}
              onChange={(value) =>
                updateTradeInfoFilter("registrationType", value)
              }
              emptyLabel="全部类型"
              options={Object.entries(TRADE_INFO_REGISTRATION_TYPE_LABELS).map(
                ([code, label]) => ({
                  value: code,
                  primary: label,
                  secondary: code,
                }),
              )}
            />
            <FilterCombobox
              id="trade-info-filter-mode"
              label="贸易方式"
              value={tradeInfoFilters.tradeMode}
              onChange={(value) => updateTradeInfoFilter("tradeMode", value)}
              emptyLabel="全部方式"
              options={Object.entries(TRADE_INFO_MODE_LABELS).map(
                ([code, label]) => ({
                  value: code,
                  primary: label,
                  secondary: code,
                }),
              )}
            />
            <FilterCombobox
              id="trade-info-filter-status"
              label="状态"
              value={tradeInfoFilters.status}
              onChange={(value) => updateTradeInfoFilter("status", value)}
              emptyLabel="全部状态"
              options={Object.entries(TRADE_INFO_STATUS_LABELS).map(
                ([code, label]) => ({
                  value: code,
                  primary: label,
                  secondary: code,
                }),
              )}
            />
            <div className="filter-field">
              <label htmlFor="trade-info-date-from">登记日期起</label>
              <DatePicker
                id="trade-info-date-from"
                value={tradeInfoFilters.dateFrom}
                ariaLabel="登记日期起"
                onChange={(nextDate) =>
                  updateTradeInfoFilter("dateFrom", nextDate)
                }
              />
            </div>
            <div className="filter-field">
              <label htmlFor="trade-info-date-to">登记日期止</label>
              <DatePicker
                id="trade-info-date-to"
                value={tradeInfoFilters.dateTo}
                ariaLabel="登记日期止"
                onChange={(nextDate) =>
                  updateTradeInfoFilter("dateTo", nextDate)
                }
              />
              {tradeInfoFilters.dateFrom &&
                tradeInfoFilters.dateTo &&
                tradeInfoFilters.dateFrom > tradeInfoFilters.dateTo && (
                  <small className="range-warn-hint" role="alert">
                    登记日期起晚于登记日期止
                  </small>
                )}
            </div>
            <SubrangeRangeFields
              idPrefix="trade-info-filter"
              filters={tradeInfoFilters}
              onChange={updateTradeInfoFilter}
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
                : "展开登记类型、贸易方式、日期范围和子票区间条件"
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
            onClick={() => resetTradeInfoFilters?.()}
          >
            重置筛选
          </button>
        </div>
      </div>

      <div className="trade-info-toolbar-row">
        <div
          className="downlink-status-chips"
          role="group"
          aria-label="贸易信息状态快捷筛选"
        >
          {TRADE_STATUS_CHIPS.map((chip) => {
            const active = tradeInfoFilters.status === chip.key;
            const count =
              chip.countKey === "TOTAL"
                ? Number(tradeInfoSummary.TOTAL ?? tradeInfoTotal)
                : Number(tradeInfoSummary[chip.countKey] ?? 0);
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
                    ? "查看全部贸易信息记录"
                    : active
                      ? `点击取消「${chip.label}」筛选`
                      : `点击仅看「${chip.label}」记录`
                }
                onClick={() =>
                  applyTradeInfoQuickFilter?.({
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

      {!record && !tradeInfoDetailLoading && tradeInfos.length > 0 && (
        <DetailHint label="贸易信息明细、参与方账户与关联报文" />
      )}

      <div className="table-wrap" data-scroll-key="trade-info">
        <table>
          <thead>
            <tr>
              <th>票据包号</th>
              <th>子票区间</th>
              <th>行为 / 登记</th>
              <th>贸易金额</th>
              <th>购买方</th>
              <th>销售方</th>
              <th>跟单信息</th>
              <th>状态 / 登记日</th>
              <th>更新时间</th>
            </tr>
          </thead>
          <tbody>
            {tradeInfos.map((row) => {
              const showSeq =
                row.billBehaviorSeq && String(row.billBehaviorSeq) !== "0";
              const buyerMain =
                row.buyerDisplayName || row.buyerIdentifier || "-";
              const buyerMeta = [
                row.buyerDisplayName ? row.buyerIdentifier : null,
                row.buyerChannelCode,
              ]
                .filter(Boolean)
                .join(" · ");
              const sellerMain =
                row.sellerDisplayName || row.sellerIdentifier || "-";
              const sellerMeta = [
                row.sellerDisplayName ? row.sellerIdentifier : null,
                row.sellerChannelCode,
              ]
                .filter(Boolean)
                .join(" · ");
              return (
                <tr
                  key={row.id}
                  data-row-key={row.id}
                  className={[
                    record?.id === row.id ? "selected" : "",
                    String(row.id) === highlightedRowKey ? "is-returned" : "",
                  ]
                    .filter(Boolean)
                    .join(" ")}
                  onClick={() => loadTradeInfoDetail(row.id)}
                >
                  <td className="mono bill-package-cell" title={row.packageNo}>
                    <BillPackageLink
                      packageNo={row.packageNo}
                      subrange={row.subrange}
                      onOpenBill={onOpenBill}
                      rowKey={row.id}
                    />
                  </td>
                  <td className="mono">{formatSubrange(row.subrange) || "-"}</td>
                  <td className="trade-info-behavior-cell">
                    <div className="trade-info-behavior-head">
                      <strong>
                        {TRADE_INFO_BEHAVIOR_LABELS[row.billBehavior] ??
                          row.billBehavior}
                      </strong>
                      {showSeq && (
                        <span
                          className="trade-info-seq-badge mono"
                          title={`票据行为流水号 ${row.billBehaviorSeq}`}
                        >
                          #{row.billBehaviorSeq}
                        </span>
                      )}
                      <span className="trade-info-reg-tag">
                        {TRADE_INFO_REGISTRATION_TYPE_LABELS[
                          row.registrationType
                        ] ?? row.registrationType}
                      </span>
                    </div>
                    <small>
                      {TRADE_INFO_MODE_LABELS[row.tradeMode] ??
                        row.tradeMode ??
                        "-"}
                    </small>
                  </td>
                  <td className="mono">{formatAmount(row.tradeAmount)}</td>
                  <td
                    className="trade-info-party-cell"
                    title={displayName(row.buyerDisplayName, row.buyerIdentifier)}
                  >
                    <strong>{buyerMain}</strong>
                    {buyerMeta && <small className="mono">{buyerMeta}</small>}
                  </td>
                  <td
                    className="trade-info-party-cell"
                    title={displayName(
                      row.sellerDisplayName,
                      row.sellerIdentifier,
                    )}
                  >
                    <strong>{sellerMain}</strong>
                    {sellerMeta && <small className="mono">{sellerMeta}</small>}
                  </td>
                  <td className="mono trade-info-counts">
                    <div>
                      合同 {row.contractCount} · 发票 {row.invoiceCount} · 其他{" "}
                      {row.otherVoucherCount}
                    </div>
                    <small
                      className={
                        row.attachmentCount > 0
                          ? "trade-info-attachment-count has-files"
                          : "trade-info-attachment-count"
                      }
                    >
                      {row.attachmentCount > 0
                        ? `附件 ${row.attachmentCount}`
                        : "无附件"}
                    </small>
                  </td>
                  <td className="trade-info-status-cell">
                    <StatusPill
                      value={row.recordStatus}
                      labels={TRADE_INFO_STATUS_LABELS}
                    />
                    <small className="mono">
                      {row.registrationDate ?? "-"}
                    </small>
                  </td>
                  <TimeCell value={row.updatedAt ?? row.createdAt} />
                </tr>
              );
            })}
            {tradeInfos.length === 0 && (
              <tr>
                <td colSpan="9" className="empty">
                  {hasAnyFilter ? (
                    "当前筛选条件下没有贸易信息登记"
                  ) : (
                    <span>
                      暂无贸易信息登记，可通过 CIM.031.001 报文发起登记{" "}
                      <a href="#business-flows">查看业务流程图谱 →</a>
                    </span>
                  )}
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      <PaginationBar
        total={tradeInfoTotal}
        page={tradeInfoPage}
        pageSize={tradeInfoPageSize}
        onPageChange={setTradeInfoPage}
        onPageSizeChange={(size) => {
          setTradeInfoPageSize(size);
          setTradeInfoPage(0);
        }}
      />

      <SideDrawer
        open={Boolean(record) || tradeInfoDetailLoading}
        title="贸易信息详情"
        subtitle={
          record
            ? `${record.packageNo} · ${
                formatSubrange(record.subrange) || "-"
              } · ${
                TRADE_INFO_BEHAVIOR_LABELS[record.billBehavior] ??
                record.billBehavior
              }${
                record.billBehaviorSeq && record.billBehaviorSeq !== "0"
                  ? ` #${record.billBehaviorSeq}`
                  : ""
              }`
            : "正在加载贸易信息详情..."
        }
        hint="明细来自 CIM.031.001 登记报文；点击关联报文可查看原始 XML"
        wide
        resetKey={record?.id ?? null}
        onClose={() => onCloseTradeInfoDetail?.()}
      >
        {tradeInfoDetailLoading && !record && (
          <p className="empty">正在加载贸易信息详情...</p>
        )}
        {detail && record && (
          <>
            {tradeInfoDetailLoading && (
              <p className="trade-info-loading-banner">正在切换详情...</p>
            )}
            <section className="trade-info-summary">
              <div>
                <span>票据行为</span>
                <strong>
                  {TRADE_INFO_BEHAVIOR_LABELS[record.billBehavior] ??
                    record.billBehavior}
                  {record.billBehaviorSeq && record.billBehaviorSeq !== "0"
                    ? ` #${record.billBehaviorSeq}`
                    : ""}
                </strong>
              </div>
              <div>
                <span>登记类型</span>
                <strong>
                  {TRADE_INFO_REGISTRATION_TYPE_LABELS[
                    record.registrationType
                  ] ?? record.registrationType}
                </strong>
              </div>
              <div>
                <span>贸易金额</span>
                <strong className="mono">
                  {formatAmount(record.tradeAmount)}
                </strong>
              </div>
              <div>
                <span>贸易方式</span>
                <strong>
                  {TRADE_INFO_MODE_LABELS[record.tradeMode] ??
                    record.tradeMode ??
                    "-"}
                </strong>
              </div>
              <div>
                <span>登记日期</span>
                <strong className="mono">
                  {record.registrationDate ?? "-"}
                </strong>
              </div>
              <div>
                <span>状态</span>
                <strong>
                  <StatusPill
                    value={record.recordStatus}
                    labels={TRADE_INFO_STATUS_LABELS}
                  />
                </strong>
              </div>
              <div>
                <span>修订版本</span>
                <strong className="mono">v{record.versionNo ?? 1}</strong>
              </div>
              <div>
                <span>更新时间</span>
                <strong className="mono">
                  {formatTime(record.updatedAt ?? record.createdAt)}
                </strong>
              </div>
              <div>
                <span>供应链匹配</span>
                <strong>{record.isVerified === "1" ? "是" : "否"}</strong>
              </div>
              <div>
                <span>购买方</span>
                <strong>
                  {displayName(record.buyerName, record.buyerIdentifier)}
                </strong>
              </div>
              <div>
                <span>销售方</span>
                <strong>
                  {displayName(record.sellerName, record.sellerIdentifier)}
                </strong>
              </div>
              <div>
                <span>登记方</span>
                <strong>
                  {displayName(
                    record.registrantName,
                    record.registrantIdentifier,
                  )}
                </strong>
              </div>
            </section>

            <details className="trade-info-parties-details">
              <summary>
                <span>参与方与账户明细</span>
                <span className="trade-info-section-count">
                  {partiesWithAccountCount > 0
                    ? `含账户 ${partiesWithAccountCount}/3`
                    : "3 方"}
                </span>
              </summary>
              <div className="trade-info-party-grid">
                {parties.map((party) => (
                  <article key={party.role} className="trade-info-party-card">
                    <div className="trade-info-party-card-head">
                      <strong>{party.role}</strong>
                      <span className="trade-info-party-kind">
                        {PARTY_KIND_LABELS[party.partyKind] ??
                          party.partyKind ??
                          "未标注"}
                      </span>
                    </div>
                    <dl className="trade-info-party-dl">
                      <div>
                        <dt>名称</dt>
                        <dd>{party.name || "-"}</dd>
                      </div>
                      <div>
                        <dt>渠道 / 识别码</dt>
                        <dd className="mono">
                          {[party.channelCode, party.identifier]
                            .filter(Boolean)
                            .join(" / ") || "-"}
                        </dd>
                      </div>
                      <div>
                        <dt>信用代码</dt>
                        <dd className="mono">{party.socCode || "-"}</dd>
                      </div>
                      <div>
                        <dt>区分类型</dt>
                        <dd className="mono">{party.distType || "-"}</dd>
                      </div>
                      <div>
                        <dt>票据账号</dt>
                        <dd className="mono">{party.ticketAccount || "-"}</dd>
                      </div>
                      <div>
                        <dt>银行户名</dt>
                        <dd>{party.bankAccountName || "-"}</dd>
                      </div>
                      <div>
                        <dt>银行账号</dt>
                        <dd className="mono">{party.bankAccountNo || "-"}</dd>
                      </div>
                      <div>
                        <dt>开户行号</dt>
                        <dd className="mono">{party.openBranchId || "-"}</dd>
                      </div>
                    </dl>
                  </article>
                ))}
              </div>
            </details>

            <section className="trade-info-bill">
              <div className="trade-info-section-head">
                <h3>票据摘要</h3>
                {onOpenMessage && latestMessageId && (
                  <button
                    type="button"
                    className="link-button"
                    onClick={() => {
                      const rowKey = record.id;
                      onCloseTradeInfoDetail?.();
                      onOpenMessage(latestMessageId, { sourceRowKey: rowKey });
                    }}
                  >
                    在报文查询中打开最近登记报文 →
                  </button>
                )}
              </div>
              <div className="trade-info-bill-meta">
                <span>
                  包号{" "}
                  <BillPackageLink
                    packageNo={detail.bill?.packageNo ?? record.packageNo}
                    subrange={record.subrange}
                    onOpenBill={onOpenBill}
                    rowKey={record.id}
                  />
                </span>
                <span>
                  票面金额{" "}
                  <strong className="mono">
                    {formatAmount(detail.bill?.faceAmount)}
                  </strong>
                </span>
                <span>
                  票据状态{" "}
                  {detail.bill?.billStatus ? (
                    <span
                      className={`bill-status-pill ${
                        detail.bill.billStatus === "已结清"
                          ? "bill-status-settled"
                          : detail.bill.billStatus === "已收票" ||
                              detail.bill.billStatus === "已背书"
                            ? "bill-status-active"
                            : detail.bill.billStatus === "已出票" ||
                                detail.bill.billStatus === "已承兑"
                              ? "bill-status-pending"
                              : "bill-status-warning"
                      }`}
                    >
                      {detail.bill.billStatus}
                    </span>
                  ) : (
                    "-"
                  )}
                </span>
                <span>流通标志 {detail.bill?.circulationFlag ?? "-"}</span>
                <span>
                  到期日{" "}
                  <strong className="mono">
                    {detail.bill?.dueDate ?? "-"}
                  </strong>
                </span>
              </div>
              {record.notes && (
                <p className="trade-info-bill-notes">备注：{record.notes}</p>
              )}
            </section>

            {DOCUMENT_SECTIONS.map((section) => {
              const rows = detail[section.key] ?? [];
              return (
                <section key={section.type} className="trade-info-documents">
                  <h3>
                    {section.label}
                    <span className="trade-info-section-count">
                      {rows.length}
                    </span>
                  </h3>
                  {rows.length === 0 && <p className="empty">暂无明细</p>}
                  {section.type === "CONTRACT" && rows.length > 0 && (
                    <div className="trade-info-table-wrap">
                      <table>
                        <thead>
                          <tr>
                            <th>分类</th>
                            <th>贸易方式</th>
                            <th>编号</th>
                            <th>日期</th>
                            <th>金额</th>
                            <th>附件</th>
                          </tr>
                        </thead>
                        <tbody>
                          {rows.map((item) => (
                            <tr key={item.id}>
                              <td>
                                {TRADE_CONTRACT_TYPE_LABELS[item.contType] ??
                                  item.contType}
                              </td>
                              <td>
                                {TRADE_INFO_MODE_LABELS[item.contTradeMode] ??
                                  item.contTradeMode ??
                                  "-"}
                              </td>
                              <td className="mono">{item.contNo}</td>
                              <td className="mono">{item.contDate ?? "-"}</td>
                              <td className="mono">
                                {formatAmount(item.contAmount)}
                              </td>
                              <td className="mono">
                                {(
                                  attachments[`CONTRACT|${item.contNo}`] ?? []
                                ).join("、") || "-"}
                              </td>
                            </tr>
                          ))}
                        </tbody>
                        <tfoot>
                          <tr className="trade-info-total-row">
                            <td colSpan="4">
                              合计（{rows.length} 份）
                            </td>
                            <td className="mono">
                              {formatAmount(contractTotalAmount)}
                            </td>
                            <td>
                              {contractTotalAmount !== null &&
                              record.tradeAmount !== null &&
                              record.tradeAmount !== undefined
                                ? contractTotalAmount >=
                                  Number(record.tradeAmount)
                                  ? "已覆盖贸易金额"
                                  : "低于贸易金额"
                                : "-"}
                            </td>
                          </tr>
                        </tfoot>
                      </table>
                    </div>
                  )}
                  {section.type === "INVOICE" && rows.length > 0 && (
                    <div className="trade-info-table-wrap">
                      <table className="trade-info-invoice-table">
                        <thead>
                          <tr>
                            <th>发票号码 / 代码</th>
                            <th>发票金额</th>
                            <th>含税 / 不含税</th>
                            <th>开票日期 / 种类</th>
                            <th>使用次数</th>
                            <th>附件</th>
                          </tr>
                        </thead>
                        <tbody>
                          {rows.map((item) => {
                            const usage = Number(invoiceUsage[item.id] ?? 1);
                            const reused = usage > 1;
                            return (
                              <tr key={item.id}>
                                <td className="trade-info-stacked-cell">
                                  <strong className="mono">
                                    {item.invoiceNo}
                                  </strong>
                                  <small className="mono">
                                    代码 {item.invoiceCode || "-"}
                                    {item.checkCode
                                      ? ` · 校验 ${item.checkCode}`
                                      : ""}
                                  </small>
                                </td>
                                <td className="mono">
                                  {formatAmount(item.invoiceAmount)}
                                </td>
                                <td className="trade-info-stacked-cell mono">
                                  <span>
                                    含税 {formatAmount(item.amountWithTax)}
                                  </span>
                                  <small>
                                    不含税 {formatAmount(item.amountWithoutTax)}
                                  </small>
                                </td>
                                <td className="trade-info-stacked-cell">
                                  <span className="mono">
                                    {item.invoiceDate ?? "-"}
                                  </span>
                                  <small>
                                    {TRADE_INVOICE_TYPE_LABELS[
                                      item.invoiceType
                                    ] ??
                                      item.invoiceType ??
                                      "-"}
                                  </small>
                                </td>
                                <td>
                                  <button
                                    type="button"
                                    className={`trade-info-usage-pill${
                                      reused ? " is-reused" : ""
                                    }`}
                                    title={
                                      reused
                                        ? `该发票在 ${usage} 条有效登记中复用，点击按发票号反查全部记录`
                                        : "点击按该发票号筛选列表"
                                    }
                                    onClick={() =>
                                      lookupInvoiceRegistrations(item.invoiceNo)
                                    }
                                  >
                                    {reused ? `复用 ${usage} 次` : `${usage} 次`}
                                  </button>
                                </td>
                                <td className="mono">
                                  {(
                                    attachments[
                                      `INVOICE|${item.invoiceCode}${item.invoiceNo}`
                                    ] ?? []
                                  ).join("、") || "-"}
                                </td>
                              </tr>
                            );
                          })}
                        </tbody>
                        <tfoot>
                          <tr className="trade-info-total-row">
                            <td>合计（{rows.length} 张）</td>
                            <td className="mono">
                              {formatAmount(invoiceTotalAmount)}
                            </td>
                            <td className="trade-info-stacked-cell mono">
                              <span>
                                含税 {formatAmount(invoiceTotalWithTax)}
                              </span>
                              <small>
                                不含税 {formatAmount(invoiceTotalWithoutTax)}
                              </small>
                            </td>
                            <td colSpan="3">
                              {invoiceTotalAmount !== null &&
                              record.tradeAmount !== null &&
                              record.tradeAmount !== undefined
                                ? invoiceTotalAmount >=
                                  Number(record.tradeAmount)
                                  ? "发票合计已覆盖贸易金额"
                                  : "发票合计低于贸易金额"
                                : "-"}
                            </td>
                          </tr>
                        </tfoot>
                      </table>
                    </div>
                  )}
                  {section.type === "OTHER" && rows.length > 0 && (
                    <div className="trade-info-table-wrap">
                      <table>
                        <thead>
                          <tr>
                            <th>凭证编号</th>
                            <th>用途</th>
                            <th>附件</th>
                          </tr>
                        </thead>
                        <tbody>
                          {rows.map((item) => (
                            <tr key={item.id}>
                              <td className="mono">{item.voucherNo}</td>
                              <td>{item.purpose ?? "-"}</td>
                              <td className="mono">
                                {(
                                  attachments[`OTHER|${item.voucherNo}`] ?? []
                                ).join("、") || "-"}
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                </section>
              );
            })}

            {(detail.extensions ?? []).length > 0 && (
              <section className="trade-info-documents">
                <h3>
                  扩展属性
                  <span className="trade-info-section-count">
                    {detail.extensions.length}
                  </span>
                </h3>
                <div className="trade-info-table-wrap">
                  <table>
                    <thead>
                      <tr>
                        <th>属性名</th>
                        <th>属性值</th>
                      </tr>
                    </thead>
                    <tbody>
                      {detail.extensions.map((item) => (
                        <tr key={item.id}>
                          <td className="mono">{item.extName}</td>
                          <td>{item.extValue ?? "-"}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            )}

            <section className="trade-info-messages">
              <div className="trade-info-section-head">
                <h3>
                  贸易关联报文
                  <span className="trade-info-section-count">
                    {filteredMessages.length}
                  </span>
                </h3>
                <small>
                  按接收时间倒序展示该包号最近 100 条 CIM.031 / CIM.001 /
                  CIM.032 / CIM.033 报文；「本记录」标记当前登记最近一次报文
                </small>
              </div>
              {messages.length > 0 && (
                <div className="trade-info-message-controls">
                  <div
                    className="trade-info-message-tabs"
                    role="tablist"
                    aria-label="关联报文分类"
                  >
                    {MESSAGE_CATEGORY_TABS.map((tab) => (
                      <button
                        key={tab.key}
                        type="button"
                        role="tab"
                        aria-selected={messageCategoryFilter === tab.key}
                        className={`trade-info-message-tab${
                          messageCategoryFilter === tab.key ? " is-active" : ""
                        }`}
                        onClick={() => setMessageCategoryFilter(tab.key)}
                      >
                        <span>{tab.label}</span>
                        <small>{messageCounts[tab.key] ?? 0}</small>
                      </button>
                    ))}
                  </div>
                  {hasSplitSubrange && (
                    <label className="trade-info-subrange-toggle">
                      <input
                        type="checkbox"
                        checked={onlyCurrentSubrange}
                        onChange={(event) =>
                          setOnlyCurrentSubrange(event.target.checked)
                        }
                      />
                      <span>仅看当前子票区间</span>
                    </label>
                  )}
                </div>
              )}
              {filteredMessages.length === 0 && (
                <p className="empty trade-info-empty">
                  {messages.length === 0
                    ? "暂无贸易信息关联报文"
                    : "当前分类或子票区间筛选下没有报文"}
                </p>
              )}
              {filteredMessages.length > 0 && (
                <div className="trade-info-table-wrap">
                  <table className="trade-info-message-table">
                    <thead>
                      <tr>
                        <th className="trade-info-message-seq">序号</th>
                        <th>报文 / 消息 ID</th>
                        <th>收发方向</th>
                        <th>子票区间</th>
                        <th>时间</th>
                        <th>处理状态</th>
                      </tr>
                    </thead>
                    <tbody>
                      {filteredMessages.map((message, index) => {
                        const isLatest = message.id === latestMessageId;
                        const showResultBadge =
                          RESULT_BADGE_MESSAGE_CODES.includes(
                            message.messageCode,
                          ) && Boolean(message.businessResultStatus);
                        return (
                          <tr
                            key={message.id}
                            className={isLatest ? "latest" : ""}
                            title="点击查看报文详情与原始 XML"
                            onClick={() => setSelectedMessageId(message.id)}
                          >
                            <td className="trade-info-message-seq mono">
                              {String(index + 1).padStart(2, "0")}
                            </td>
                            <td>
                              <div className="trade-info-message-name">
                                <strong>
                                  {MESSAGE_LABELS[message.messageCode] ??
                                    message.messageCode}
                                </strong>
                                <span className="message-type-code mono">
                                  {messageTypeCode(message.messageCode)}
                                </span>
                                {showResultBadge && (
                                  <span
                                    className={`message-result-inline message-result-${String(
                                      message.businessResultStatus,
                                    ).toLowerCase()}`}
                                  >
                                    {MESSAGE_RESULT_LABELS[
                                      message.businessResultStatus
                                    ] ?? message.businessResultStatus}
                                  </span>
                                )}
                                {isLatest && (
                                  <span
                                    className="trade-info-latest-badge"
                                    title="当前贸易信息记录最近一次登记报文"
                                  >
                                    本记录
                                  </span>
                                )}
                              </div>
                              <small
                                className="mono trade-info-message-id"
                                title={message.messageId}
                              >
                                {message.messageId}
                              </small>
                            </td>
                            <td>
                              <DirectionCell message={message} />
                            </td>
                            <td className="mono">
                              {message.businessSubrange
                                ? formatSubrange(message.businessSubrange)
                                : "-"}
                            </td>
                            <TimeCell
                              value={message.receivedAt ?? message.createdAt}
                            />
                            <td>
                              <StatusPill
                                value={message.processingStatus}
                                labels={STATUS_LABELS}
                              />
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              )}
            </section>
          </>
        )}
      </SideDrawer>

      <MessageDetailDrawer
        open={Boolean(selectedMessageId)}
        detail={messageDetail}
        detailOriginalMessageCode={
          messageDetail?.message?.originalMessageCode
        }
        loading={messageLoading}
        error={messageError}
        sendAction={async () => {}}
        copyXml={copyXml}
        downloadXml={downloadXml}
        onOpenBill={onOpenBill}
        nested
        nestedOverlay
        hint="按 Esc 关闭报文详情，返回贸易信息详情"
        headerExtra={
          onOpenMessage && selectedMessageId ? (
            <div className="trade-info-nested-actions">
              <button
                type="button"
                className="link-button"
                onClick={() => {
                  const targetId = selectedMessageId;
                  const rowKey = record?.id;
                  setSelectedMessageId(null);
                  onCloseTradeInfoDetail?.();
                  onOpenMessage(targetId, { sourceRowKey: rowKey });
                }}
              >
                在报文查询中打开 →
              </button>
            </div>
          ) : null
        }
        onClose={() => setSelectedMessageId(null)}
      />
    </section>
  );
}
