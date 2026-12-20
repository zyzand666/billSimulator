import { useEffect, useMemo, useRef, useState } from "react";
import "../styles/billGenealogy.css";
import {
  BillGenealogyModal,
  BillMiniGenealogyBar,
} from "../components/BillGenealogyModal";
import { BillClaimQuickButton } from "../components/BillClaimQuickButton";
import { BillSpecimenModal } from "../components/BillSpecimenModal";
import {
  RadialPieMenu,
  shouldBypassRadialMenu,
} from "../components/RadialPieMenu";
import { RecourseLiabilityModal } from "../components/RecourseLiabilityModal";
import { DatePicker } from "../components/DatePicker";
import { FilterCombobox } from "../components/FilterCombobox";
import { DetailHint } from "../components/DetailHint";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { PaginationBar } from "../components/PaginationBar";
import { ReturnBar } from "../components/ReturnNavigation";
import { StatusPill } from "../components/StatusPill";
import { SubrangeRangeFields } from "../components/SubrangeRangeFields";
import { EMPTY_BILL_FILTERS } from "../constants/filters";
import {
  BILL_CIRCULATION_LABELS,
  BILL_RISK_LABELS,
  BILL_STATUS_LABELS,
  BILL_TYPE_LABELS,
  MESSAGE_LABELS,
  STATUS_LABELS,
} from "../constants/labels";
import {
  directionLabel,
  formatAmount,
  formatTime,
} from "../utils/formatters";
import {
  formatBillRange,
  formatRangePair,
  formatSubrange,
} from "../utils/subrange";
import {
  buildSplitSteps,
  resolveSplitSourceRange,
} from "../utils/splitSteps";
import { buildTransactionGroups } from "../utils/transactions";
import { TimeCell } from "../components/TimeCell";

function billStatusTone(status) {
  if (status === "已收票") return "active";
  if (status === "已结清" || status === "已结束") return "settled";
  if (status === "已到期" || status === "已拒付" || status === "已终止") {
    return "warning";
  }
  if (status === "已出票" || status === "已承兑") return "pending";
  return "neutral";
}

const TRANSFERABILITY_LABELS = {
  EM00: "可转让",
  EM01: "不得转让",
};

const BILL_RESTRICTION_OPTIONS = [
  { value: "FROZEN", primary: "已冻结", secondary: "frozen_flag=1" },
  { value: "STOP_PAYMENT", primary: "已止付", secondary: "stop_payment_flag=1" },
  { value: "OVERDUE", primary: "已逾期", secondary: "overdue_flag=1" },
  { value: "SETTLED", primary: "已结清", secondary: "settled_flag=1" },
  { value: "NON_TRANSFERABLE", primary: "不得转让", secondary: "EM01" },
  { value: "NON_SPLITTABLE", primary: "不可分包", secondary: "split_flag=0" },
  { value: "HAS_RISK", primary: "存在风险状态", secondary: "risk_status≠RS00" },
  { value: "BACK_ENDORSED", primary: "回头票", secondary: "回头背书/前手回流" },
];

const BILL_QUICK_CHIPS = [
  { key: "ALL", label: "全部", countKey: "total", tone: "all" },
  {
    key: "CIRCULABLE",
    label: "可流通",
    countKey: "in_circulation_count",
    tone: "active",
  },
  {
    key: "BACK_ENDORSED",
    label: "回头票",
    countKey: "back_endorsed_count",
    tone: "danger",
  },
  { key: "FROZEN", label: "冻结", countKey: "frozen_count", tone: "warning" },
  {
    key: "STOP_PAYMENT",
    label: "止付",
    countKey: "stop_payment_count",
    tone: "danger",
  },
  { key: "OVERDUE", label: "逾期", countKey: "overdue_count", tone: "warning" },
  { key: "SETTLED", label: "已结清", countKey: "settled_count", tone: "settled" },
];

const ADVANCED_BILL_FILTER_KEYS = [
  "billType",
  "dueDateFrom",
  "dueDateTo",
  "drawerName",
  "acceptorName",
  "currentHolderName",
];

function transferabilityLabel(mark) {
  if (!mark) return "-";
  return TRANSFERABILITY_LABELS[mark] ?? mark;
}

function splitFlagLabel(flag) {
  if (flag === null || flag === undefined || flag === "") return "-";
  return Number(flag) === 0 ? "不可分包" : "可分包";
}

/**
 * 汇总票据列表“限制标记”列。
 *
 * <p>票面登记属性（BnedMtmrk=EM01 不得转让、CdSplit=0 不可分包）排在动态限制
 * （冻结、止付、逾期、风险状态）之前，并用 `is-mark` 区分配色：前者是出票登记后
 * 固定的票面标记，后者是业务处理中产生的临时状态。
 */
function billFlags(bill) {
  const flags = [];
  if (bill.transferabilityMark === "EM01") {
    flags.push({
      label: "不可转让",
      title: "BnedMtmrk=EM01：票面登记不得转让",
      isMark: true,
    });
  }
  if (
    bill.splitFlag !== null &&
    bill.splitFlag !== undefined &&
    Number(bill.splitFlag) === 0
  ) {
    flags.push({
      label: "不可拆分",
      title: "CdSplit=0：票面登记不可分包",
      isMark: true,
    });
  }
  if (bill.backEndorsed) {
    flags.push({
      label: bill.currentlyBackEndorsed ? "回头票·当前" : "回头票",
      title: `${bill.backEndorseLabel ?? "回头背书"}${
        bill.backEndorseLoopSummary ? `：${bill.backEndorseLoopSummary}` : ""
      }${bill.backEndorseLegalNotice ? `\n${bill.backEndorseLegalNotice}` : ""}`,
      isBackEndorse: true,
    });
  }
  if (bill.frozenFlag) {
    flags.push({ label: "冻结", title: "票据当前处于冻结状态" });
  }
  if (bill.stopPaymentFlag) {
    flags.push({ label: "止付", title: "票据当前处于止付状态" });
  }
  if (bill.overdueFlag) {
    flags.push({ label: "逾期", title: "票据已逾期" });
  }
  if (bill.riskStatus && bill.riskStatus !== "RS00") {
    flags.push({
      label: BILL_RISK_LABELS[bill.riskStatus] ?? bill.riskStatus,
      title: `风险状态 ${bill.riskStatus}`,
    });
  }
  return flags;
}

function splitBadgeLabel(kind) {
  if (kind === "in") return "拆入本票";
  if (kind === "out") return "拆出子票";
  return "拆票";
}

const QUICK_RESTRICTION_KEYS = new Set([
  "BACK_ENDORSED",
  "FROZEN",
  "STOP_PAYMENT",
  "OVERDUE",
  "SETTLED",
]);

function resolveActiveChipKey(filters) {
  if (filters.restriction === "BACK_ENDORSED") return "BACK_ENDORSED";
  if (filters.restriction === "FROZEN") return "FROZEN";
  if (filters.restriction === "STOP_PAYMENT") return "STOP_PAYMENT";
  if (filters.restriction === "OVERDUE") return "OVERDUE";
  if (filters.restriction === "SETTLED") return "SETTLED";
  if (
    !filters.restriction &&
    filters.circulationFlag === "可流通" &&
    !filters.billStatus
  ) {
    return "CIRCULABLE";
  }
  if (!filters.restriction && !filters.circulationFlag && !filters.billStatus) {
    return "ALL";
  }
  return "";
}

export function BillsPage({
  billFilters,
  updateBillFilter,
  applyBillQuickFilter,
  resetBillFilters,
  setBillFilters,
  setBillPage,
  billPagingMeta,
  onFirstBillPage,
  onPrevBillPage,
  onNextBillPage,
  onLastBillPage,
  onRequestExactBillCount,
  pendingNewBillsCount = 0,
  onJumpToLatestBills,
  bills,
  billTotal,
  billPage,
  billPageSize,
  setBillPageSize,
  billStatusCounts,
  billSummary,
  billLoading,
  selectedBillId,
  selectedBillSnapshot,
  setSelectedBillId,
  focusedBillId,
  onClearBillFocus,
  billReturn,
  onReturnFromBill,
  onDismissBillReturn,
  billConversation,
  billConversationLoading,
  onOpenMessage,
  onOpenMessageInPage,
  onOpenRelatedMessages,
  onCloseMessage,
  messageDrawerOpen,
  messageDrawerId,
  messageDrawerDetail,
  messageDrawerOriginalMessageCode,
  messageDrawerLoading,
  messageDrawerError,
  loading,
  sendAction,
  copyXml,
  downloadXml,
  highlightedRowKey,
}) {
  const rangeStart = billTotal === 0 ? 0 : billPage * billPageSize + 1;
  const rangeEnd = Math.min((billPage + 1) * billPageSize, billTotal);
  const statusCountMap = billStatusCounts ?? {};
  const statusOptions = [
    ...Object.keys(BILL_STATUS_LABELS),
    ...Object.keys(statusCountMap)
      .filter((status) => !(status in BILL_STATUS_LABELS))
      .sort((left, right) => left.localeCompare(right, "zh-CN")),
  ].map((status) => [status, statusCountMap[status] ?? 0]);

  // 优先取当前页最新票据，翻页或自动刷新导致选中票暂时不在当前页时保留快照，避免右侧详情塌陷。
  const selectedBill =
    bills.find((bill) => bill.id === selectedBillId) ??
    (selectedBillSnapshot?.id === selectedBillId ? selectedBillSnapshot : null);

  const [selectedTransactionKey, setSelectedTransactionKey] = useState(null);
  const [specimenOpen, setSpecimenOpen] = useState(false);
  const [genealogyOpen, setGenealogyOpen] = useState(false);
  const [recourseMapOpen, setRecourseMapOpen] = useState(false);
  const [genealogyInitialView, setGenealogyInitialView] = useState("starmap");
  const [genealogyData, setGenealogyData] = useState(null);
  const [radialMenu, setRadialMenu] = useState({
    open: false,
    x: 0,
    y: 0,
    bill: null,
  });
  const [radialClaimTarget, setRadialClaimTarget] = useState(null);
  const genealogyRequestIdRef = useRef(0);

  const selectedBillGenealogyKey = selectedBill
    ? `${selectedBill.id}:${selectedBill.packageNo ?? ""}:${selectedBill.versionNo ?? ""}:${selectedBill.updatedAt ?? ""}`
    : "";

  useEffect(() => {
    if (!selectedBill?.id) {
      setGenealogyData(null);
      return;
    }
    const requestId = ++genealogyRequestIdRef.current;
    fetch(`/api/bills/${selectedBill.id}/genealogy`)
      .then((response) => (response.ok ? response.json() : null))
      .then((body) => {
        if (requestId === genealogyRequestIdRef.current) {
          setGenealogyData(body);
        }
      })
      .catch(() => {
        if (requestId === genealogyRequestIdRef.current) {
          setGenealogyData(null);
        }
      });
  }, [selectedBillGenealogyKey]);

  const billRadialItems = useMemo(() => {
    const target = radialMenu.bill;
    if (!target) return [];
    const pkg = String(target.packageNo ?? "").trim();
    const rangeText = formatBillRange(target);
    return [
      {
        key: "detail",
        label: "详情与链路",
        shortLabel: "详情链路",
        hint: "展开右侧详情",
        icon: "detail",
        tone: "cyan",
        onSelect: () => setSelectedBillId(target.id),
      },
      {
        key: "specimen",
        label: "实体电票票样",
        shortLabel: "实体票样",
        hint: "查看高仿真票面",
        icon: "specimen",
        tone: "gold",
        onSelect: () => {
          setSelectedBillId(target.id);
          setSpecimenOpen(true);
        },
      },
      {
        key: "starmap",
        label: "拆票血缘星图",
        shortLabel: "血缘星图",
        hint: "全包拆分拓扑",
        icon: "starmap",
        tone: "violet",
        onSelect: () => {
          setSelectedBillId(target.id);
          setGenealogyInitialView("starmap");
          setGenealogyOpen(true);
        },
      },
      {
        key: "claim",
        label: "认领本包下行",
        shortLabel: "认领下行",
        hint: "定向推回本机",
        icon: "claim",
        tone: "amber",
        disabled: !pkg,
        disabledReason: "无票据包号",
        onSelect: () => {
          setRadialClaimTarget({
            packageNo: pkg,
            channelHint: target.currentHolderChannelCode || "*",
          });
        },
      },
      {
        key: "messages",
        label: "查相关报文",
        shortLabel: "相关报文",
        hint: "按包号检索报文",
        icon: "message",
        tone: "emerald",
        disabled: !pkg,
        disabledReason: "无票据包号",
        onSelect: () => {
          if (onOpenRelatedMessages) {
            onOpenRelatedMessages(pkg);
          } else {
            window.location.hash = `messages?packageNo=${encodeURIComponent(pkg)}`;
          }
        },
      },
      {
        key: "copy",
        label: "复制票据包号",
        shortLabel: "复制包号",
        hint: rangeText && rangeText !== "-" ? `包号 + 区间` : "30 位包号",
        icon: "copy",
        tone: "cyan",
        disabled: !pkg,
        disabledReason: "无票据包号",
        onSelect: () => {
          copyXml?.(pkg, `票据包号已复制：${pkg}`);
        },
      },
    ];
  }, [radialMenu.bill, setSelectedBillId, copyXml, onOpenRelatedMessages]);

  useEffect(() => {
    const onDemoBillModal = (event) => {
      const { mode, billId } = event?.detail ?? {};
      if (mode === "close") {
        setSpecimenOpen(false);
        setGenealogyOpen(false);
        setRecourseMapOpen(false);
        return;
      }
      const targetId = billId ?? selectedBillId ?? bills[0]?.id ?? null;
      if (!targetId) return;
      setSelectedBillId(targetId);
      if (mode === "specimen") {
        setGenealogyOpen(false);
        setRecourseMapOpen(false);
        setSpecimenOpen(true);
      } else if (mode === "genealogy") {
        setSpecimenOpen(false);
        setRecourseMapOpen(false);
        setGenealogyInitialView("starmap");
        setGenealogyOpen(true);
      }
    };
    window.addEventListener("demo:bill-modal", onDemoBillModal);
    return () => window.removeEventListener("demo:bill-modal", onDemoBillModal);
  }, [bills, selectedBillId, setSelectedBillId]);

  const hasAdvancedRestriction =
    Boolean(String(billFilters.restriction ?? "").trim()) &&
    !QUICK_RESTRICTION_KEYS.has(billFilters.restriction);
  const activeAdvancedCount =
    ADVANCED_BILL_FILTER_KEYS.filter((key) =>
      String(billFilters[key] ?? "").trim(),
    ).length + (hasAdvancedRestriction ? 1 : 0);
  const [advancedExpanded, setAdvancedExpanded] = useState(
    () => activeAdvancedCount > 0,
  );
  useEffect(() => {
    if (activeAdvancedCount > 0) {
      setAdvancedExpanded(true);
    }
  }, [activeAdvancedCount]);

  const splitSourceRange = useMemo(
    () => resolveSplitSourceRange(selectedBill),
    [selectedBill],
  );
  const splitSteps = useMemo(
    () => buildSplitSteps(selectedBill, billConversation, splitSourceRange),
    [selectedBill, billConversation, splitSourceRange],
  );
  const transactionGroups = useMemo(
    () => buildTransactionGroups(billConversation, splitSteps),
    [billConversation, splitSteps],
  );
  const selectedTransaction =
    transactionGroups.find(
      (group) => group.key === selectedTransactionKey,
    ) ?? null;

  useEffect(() => {
    setSelectedTransactionKey(null);
    if (!selectedBillId) {
      setSpecimenOpen(false);
    }
  }, [selectedBillId]);

  /**
   * 跨列表跳转定位：目标票据所在页渲染完成后滚动到可视区中间并高亮约 4 秒。
   *
   * <p>高亮计时只在首次命中时启动，票据列表的两秒自动刷新不会续期；定位期间行可能
   * 还在翻页或重新渲染，因此用短轮询等待锚点出现，超过 8 秒即放弃。
   */
  useEffect(() => {
    if (!focusedBillId) return undefined;
    let cancelled = false;
    let highlightTimer;
    let pollTimer;
    const deadline = Date.now() + 8000;
    const scrollToFocusedRow = () => {
      if (cancelled) return;
      const row = document.querySelector(
        `tr[data-bill-id="${focusedBillId}"]`,
      );
      if (row) {
        row.scrollIntoView({ block: "center", behavior: "smooth" });
        highlightTimer = window.setTimeout(() => {
          if (!cancelled) onClearBillFocus?.();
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
  }, [focusedBillId, onClearBillFocus]);

  const activeChipKey = resolveActiveChipKey(billFilters);
  const isFuzzyMatch = String(billFilters.fuzzyMatch ?? "") === "true";
  const toggleFuzzyMatch = () => {
    const nextValue = isFuzzyMatch ? "" : "true";
    if (applyBillQuickFilter) {
      applyBillQuickFilter({ fuzzyMatch: nextValue });
    } else {
      updateBillFilter("fuzzyMatch", nextValue);
    }
  };
  const handleQuickChip = (chipKey) => {
    if (chipKey === "ALL") {
      applyBillQuickFilter?.({
        circulationFlag: "",
        restriction: "",
        billStatus: "",
      });
      return;
    }
    if (chipKey === "CIRCULABLE") {
      applyBillQuickFilter?.({
        circulationFlag:
          activeChipKey === "CIRCULABLE" ? "" : "可流通",
        restriction: "",
        billStatus: "",
      });
      return;
    }
    applyBillQuickFilter?.({
      circulationFlag: "",
      restriction: activeChipKey === chipKey ? "" : chipKey,
    });
  };

  const isFilteringSamePackage =
    Boolean(selectedBill?.packageNo) &&
    billFilters.packageNo.trim() === selectedBill.packageNo &&
    !billFilters.subrangeStart &&
    !billFilters.subrangeEnd;

  const toggleSamePackageFilter = () => {
    if (!selectedBill?.packageNo) return;
    if (isFilteringSamePackage) {
      resetBillFilters?.();
    } else {
      applyBillQuickFilter?.(
        { packageNo: selectedBill.packageNo },
        { replace: true },
      );
    }
  };

  const allMessagesHash = selectedBill
    ? `#messages?${new URLSearchParams({
        packageNo: selectedBill.packageNo,
        ...(selectedBill.rangeStartNo != null &&
        selectedBill.rangeEndNo != null
          ? {
              subrangeStart: String(selectedBill.rangeStartNo),
              subrangeEnd: String(selectedBill.rangeEndNo),
            }
          : {}),
      }).toString()}`
    : "#messages";

  const selectedSubrangeText = selectedBill ? formatBillRange(selectedBill) : "";

  return (
    <section className="bill-query-page">
      {billReturn && (
        <ReturnBar
          title={`当前定位来自「${billReturn.pageLabel}」`}
          hint="点击返回并恢复来源页筛选、页码与滚动位置"
          actionLabel={`返回${billReturn.pageLabel}`}
          onReturn={onReturnFromBill}
          onDismiss={onDismissBillReturn}
        />
      )}
      <div
        className={`workspace bill-workspace ${
          selectedBill ? "" : "detail-collapsed"
        }`}
      >
        <div className="panel bill-ledger-panel">
          <div className="panel-title">
            <div>
              <h2>票据列表</h2>
              <p>查看流经模拟器的全部票据、当前权属、流通状态和限制标记</p>
            </div>
            <div className="bill-quick-chips" role="group" aria-label="快捷状态与限制筛选">
              {BILL_QUICK_CHIPS.map((chip) => {
                const count = Number(billSummary?.[chip.countKey] ?? 0);
                const active = activeChipKey === chip.key;
                return (
                  <button
                    key={chip.key}
                    type="button"
                    className={`bill-quick-chip tone-${chip.tone}${
                      active ? " active" : ""
                    }`}
                    aria-pressed={active}
                    onClick={() => handleQuickChip(chip.key)}
                  >
                    <span>{chip.label}</span>
                    <strong className="mono">{count}</strong>
                  </button>
                );
              })}
            </div>
          </div>

          <div
            className="message-filter-bar bill-filter-bar collapsible"
            data-guide="bill-filters"
          >
            <label className="filter-field" htmlFor="bill-package-no">
              <span>票据包号</span>
              <input
                id="bill-package-no"
                className="mono"
                value={billFilters.packageNo}
                onChange={(event) =>
                  updateBillFilter("packageNo", event.target.value)
                }
                placeholder={
                  isFuzzyMatch ? "任意片段模糊匹配" : "精确 / 前缀 / 尾号快查"
                }
                autoComplete="off"
              />
            </label>
            <SubrangeRangeFields
              idPrefix="bill-filter"
              filters={billFilters}
              onChange={updateBillFilter}
            />
            <FilterCombobox
              id="bill-status"
              label="票据状态"
              value={billFilters.billStatus}
              onChange={(value) => updateBillFilter("billStatus", value)}
              emptyLabel="全部状态"
              options={statusOptions.map(([status, count]) => ({
                value: status,
                primary: status,
                secondary: `${count} 笔`,
              }))}
            />
            <FilterCombobox
              id="bill-circulation"
              label="流通状态"
              value={billFilters.circulationFlag}
              onChange={(value) => updateBillFilter("circulationFlag", value)}
              emptyLabel="全部流通状态"
              options={Object.entries(BILL_CIRCULATION_LABELS).map(
                ([code, label]) => ({
                  value: code,
                  primary: label,
                }),
              )}
            />

            {advancedExpanded && (
              <>
                <FilterCombobox
                  id="bill-type"
                  label="票据种类"
                  value={billFilters.billType}
                  onChange={(value) => updateBillFilter("billType", value)}
                  emptyLabel="全部种类"
                  options={Object.entries(BILL_TYPE_LABELS).map(
                    ([code, label]) => ({
                      value: code,
                      primary: label,
                      secondary: code,
                    }),
                  )}
                />
                <FilterCombobox
                  id="bill-restriction"
                  label="限制/状态标记"
                  value={billFilters.restriction ?? ""}
                  onChange={(value) => updateBillFilter("restriction", value)}
                  emptyLabel="全部标记"
                  options={BILL_RESTRICTION_OPTIONS}
                />
                <div className="filter-field">
                  <label htmlFor="bill-due-date-from">到期日起</label>
                  <DatePicker
                    id="bill-due-date-from"
                    value={billFilters.dueDateFrom ?? ""}
                    ariaLabel="到期日起"
                    onChange={(nextDate) =>
                      updateBillFilter("dueDateFrom", nextDate)
                    }
                  />
                </div>
                <div className="filter-field">
                  <label htmlFor="bill-due-date-to">到期日止</label>
                  <DatePicker
                    id="bill-due-date-to"
                    value={billFilters.dueDateTo ?? ""}
                    ariaLabel="到期日止"
                    onChange={(nextDate) =>
                      updateBillFilter("dueDateTo", nextDate)
                    }
                  />
                  {billFilters.dueDateFrom &&
                    billFilters.dueDateTo &&
                    billFilters.dueDateFrom > billFilters.dueDateTo && (
                      <small className="range-warn-hint" role="alert">
                        到期日起晚于到期日止
                      </small>
                    )}
                </div>
                <label className="filter-field" htmlFor="bill-drawer">
                  <span>出票人账户名称</span>
                  <input
                    id="bill-drawer"
                    value={billFilters.drawerName}
                    onChange={(event) =>
                      updateBillFilter("drawerName", event.target.value)
                    }
                    placeholder="支持模糊查询"
                    autoComplete="off"
                  />
                </label>
                <label className="filter-field" htmlFor="bill-acceptor">
                  <span>承兑人账户名称</span>
                  <input
                    id="bill-acceptor"
                    value={billFilters.acceptorName}
                    onChange={(event) =>
                      updateBillFilter("acceptorName", event.target.value)
                    }
                    placeholder="支持模糊查询"
                    autoComplete="off"
                  />
                </label>
                <label className="filter-field" htmlFor="bill-holder">
                  <span>当前持票人账户名称</span>
                  <input
                    id="bill-holder"
                    value={billFilters.currentHolderName}
                    onChange={(event) =>
                      updateBillFilter("currentHolderName", event.target.value)
                    }
                    placeholder="支持模糊查询"
                    autoComplete="off"
                  />
                </label>
              </>
            )}

            <div className="filter-bar-actions">
              <button
                type="button"
                className={`message-match-mode-pill${
                  isFuzzyMatch ? " is-fuzzy" : ""
                }`}
                aria-pressed={isFuzzyMatch}
                title={
                  isFuzzyMatch
                    ? "当前为任意子串模糊匹配（可搜票据包号中间片段）；点击切回索引极速模式"
                    : "当前为索引极速模式（支持 30 位精确、前缀与尾号秒查）；如需匹配中间片段可点击切换"
                }
                onClick={toggleFuzzyMatch}
              >
                {isFuzzyMatch ? "任意子串" : "首尾快查"}
              </button>
              <button
                type="button"
                className={`filter-more-toggle${
                  activeAdvancedCount > 0 ? " has-active" : ""
                }`}
                aria-expanded={advancedExpanded}
                title={
                  activeAdvancedCount > 0
                    ? `已启用 ${activeAdvancedCount} 项更多条件`
                    : "展开票据种类、限制标记、到期日与参与方名称条件"
                }
                onClick={() => setAdvancedExpanded((current) => !current)}
              >
                {advancedExpanded ? "收起" : "展开"}
                {!advancedExpanded && activeAdvancedCount > 0 && (
                  <span className="filter-more-count">
                    {activeAdvancedCount}
                  </span>
                )}
                <span className="filter-more-caret" aria-hidden="true">
                  {advancedExpanded ? "▴" : "▾"}
                </span>
              </button>
              <button
                type="button"
                className="ghost filter-reset"
                onClick={() => {
                  if (resetBillFilters) {
                    resetBillFilters();
                  } else {
                    setBillFilters({ ...EMPTY_BILL_FILTERS });
                    setBillPage(0);
                  }
                }}
              >
                重置筛选
              </button>
            </div>
          </div>

          {pendingNewBillsCount > 0 && (
            <div className="message-fresh-banner" role="status">
              <span>
                检测到新票据动态（约 +{pendingNewBillsCount} 张），当前页面已暂停自动覆盖
              </span>
              <button
                type="button"
                className="message-fresh-banner-btn"
                onClick={() => onJumpToLatestBills?.()}
              >
                刷新查看最新
              </button>
            </div>
          )}

          {billPagingMeta?.anchorMode && (
            <div className="message-anchor-banner" role="status">
              <span>已通过主键锚点直达目标票据（零深翻页开销）</span>
              <button
                type="button"
                className="message-fresh-banner-btn"
                onClick={() => onFirstBillPage?.()}
              >
                回到最新首页
              </button>
            </div>
          )}

          {!selectedBill && bills.length > 0 && (
            <DetailHint label="票据交易链路" />
          )}

          <div className="table-wrap" data-scroll-key="bills">
            <table>
              <thead>
                <tr>
                  <th>入库时间</th>
                  <th>票据包号</th>
                  <th>子票区间</th>
                  <th>票据种类</th>
                  <th>票面金额</th>
                  <th>出票日</th>
                  <th>到期日</th>
                  <th>出票人</th>
                  <th>承兑人</th>
                  <th>收款人</th>
                  <th>当前持票人</th>
                  <th>流通状态</th>
                  <th>票据状态</th>
                  <th>限制标记</th>
                </tr>
              </thead>
              <tbody>
                {bills.map((bill) => {
                  const flags = billFlags(bill);
                  return (
                    <tr
                      key={bill.id}
                      data-bill-id={bill.id}
                      data-row-key={bill.id}
                      data-radial-row="true"
                      className={[
                        bill.id === selectedBillId ? "selected" : "",
                        bill.id === focusedBillId ? "is-focused" : "",
                        radialMenu.open && radialMenu.bill?.id === bill.id
                          ? "is-radial-target"
                          : "",
                        String(bill.id) === highlightedRowKey
                          ? "is-returned"
                          : "",
                      ]
                        .filter(Boolean)
                        .join(" ")}
                      onClick={() => setSelectedBillId(bill.id)}
                      onContextMenu={(event) => {
                        if (shouldBypassRadialMenu(event)) return;
                        event.preventDefault();
                        setRadialMenu({
                          open: true,
                          x: event.clientX,
                          y: event.clientY,
                          bill,
                        });
                      }}
                    >
                      <TimeCell value={bill.createdAt} />
                      <td
                        className="mono bill-package-cell"
                        title={bill.packageNo}
                      >
                        {bill.packageNo}
                      </td>
                      <td className="mono bill-range-cell">
                        {formatBillRange(bill)}
                      </td>
                      <td>
                        <strong>
                          {BILL_TYPE_LABELS[bill.billType] ??
                            bill.billType ??
                            "-"}
                        </strong>
                        <small>{bill.billType ?? "-"}</small>
                      </td>
                      <td className="bill-amount">
                        CNY {formatAmount(bill.faceAmount)}
                      </td>
                      <td>{bill.issueDate ?? "-"}</td>
                      <td>{bill.dueDate ?? "-"}</td>
                      <td className="bill-party-cell">
                        <strong>
                          {bill.drawerParticipantIdentifier ?? "-"}
                        </strong>
                        <small>{bill.drawerName ?? "-"}</small>
                      </td>
                      <td className="bill-party-cell">
                        <strong>
                          {bill.acceptorParticipantIdentifier ?? "-"}
                        </strong>
                        <small>{bill.acceptorName ?? "-"}</small>
                      </td>
                      <td className="bill-party-cell">
                        <strong>
                          {bill.payeeParticipantIdentifier ?? "-"}
                        </strong>
                        <small>{bill.payeeName ?? "-"}</small>
                      </td>
                      <td className="bill-party-cell">
                        <strong>
                          {bill.currentHolderParticipantIdentifier ??
                            bill.currentHolderParticipantCode ??
                            "-"}
                        </strong>
                        <small>{bill.currentHolderName ?? "-"}</small>
                      </td>
                      <td>{bill.circulationFlag ?? "-"}</td>
                      <td>
                        <span
                          className={`pill bill-status-${billStatusTone(
                            bill.billStatus,
                          )}`}
                        >
                          {bill.billStatus ?? "-"}
                        </span>
                      </td>
                      <td>
                        {flags.length ? (
                          <span className="bill-flags">
                            {flags.map((flag) => (
                              <span
                                key={flag.label}
                                className={`bill-flag ${
                                  flag.isMark ? "is-mark" : ""
                                } ${
                                  flag.isBackEndorse ? "is-back-endorse" : ""
                                }`.trim()}
                                title={flag.title}
                              >
                                {flag.label}
                              </span>
                            ))}
                          </span>
                        ) : (
                          "-"
                        )}
                      </td>
                    </tr>
                  );
                })}
                {bills.length === 0 && (
                  <tr>
                    <td colSpan="14" className="empty">
                      {billLoading ? "正在加载票据数据" : "暂无匹配票据"}
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>

          <PaginationBar
            total={billTotal}
            page={billPage}
            pageSize={billPageSize}
            hasNext={billPagingMeta?.hasNext}
            hasPrev={billPagingMeta?.hasPrev}
            totalExact={billPagingMeta?.totalExact ?? true}
            anchorMode={Boolean(billPagingMeta?.anchorMode)}
            onFirst={onFirstBillPage}
            onPrev={onPrevBillPage}
            onNext={onNextBillPage}
            onLast={onLastBillPage}
            onPageChange={setBillPage}
            onPageSizeChange={(size) => {
              setBillPageSize(size);
              setBillPage(0);
            }}
          >
            <span>
              票据总数 {Number(billSummary.total ?? 0)} · 可流通{" "}
              {Number(billSummary.in_circulation_count ?? 0)} · 回头票{" "}
              {Number(billSummary.back_endorsed_count ?? 0)} · 冻结{" "}
              {Number(billSummary.frozen_count ?? 0)} · 止付{" "}
              {Number(billSummary.stop_payment_count ?? 0)} · 逾期{" "}
              {Number(billSummary.overdue_count ?? 0)} · 已结清{" "}
              {Number(billSummary.settled_count ?? 0)}
            </span>
            <small className="message-pagination-meta">
              筛选结果{" "}
              {billPagingMeta?.totalExact === false
                ? `${(billPagingMeta?.totalCap ?? 10000).toLocaleString()}+`
                : billTotal}{" "}
              条
              {billPagingMeta?.totalExact === false && onRequestExactBillCount && (
                <button
                  type="button"
                  className="message-exact-count-btn"
                  onClick={onRequestExactBillCount}
                >
                  精确统计
                </button>
              )}
              {!billPagingMeta?.anchorMode &&
                !(
                  billPagingMeta?.totalExact === false &&
                  !billPagingMeta?.hasNext
                ) && (
                  <>
                    ，当前 {rangeStart}-{rangeEnd}
                  </>
                )}
              {typeof billPagingMeta?.queryTimeMs === "number" && (
                <span className="message-query-latency" title="服务端查询耗时">
                  {billPagingMeta.queryTimeMs} ms
                </span>
              )}
            </small>
          </PaginationBar>
        </div>

        <aside className="panel detail-panel bill-conversation-panel">
          <div className="detail-panel-head">
            <h2>票据交易链路</h2>
            <button
              type="button"
              className="ghost panel-close"
              aria-label="关闭票据交易链路"
              onClick={() => {
                onCloseMessage?.();
                setSelectedBillId(null);
              }}
            >
              关闭
            </button>
          </div>
          {!selectedBill && (
            <p className="empty">选择左侧票据查看该票据的交易链路</p>
          )}
          {selectedBill && (
            <>
              <div className="bill-detail-quick-bar">
                <button
                  type="button"
                  className="bill-specimen-trigger"
                  data-guide="bill-specimen-btn"
                  onClick={() => setSpecimenOpen(true)}
                >
                  票面正背面
                </button>
                <button
                  type="button"
                  className="bill-genealogy-trigger"
                  data-guide="bill-genealogy-btn"
                  onClick={() => {
                    setGenealogyInitialView("starmap");
                    setGenealogyOpen(true);
                  }}
                >
                  子票谱系图
                  {genealogyData?.summary?.subBillCount > 1 && (
                    <span className="bill-genealogy-count mono">
                      {genealogyData.summary.subBillCount}
                    </span>
                  )}
                </button>
                {(() => {
                  const isRecourseUrgent = Boolean(
                    !selectedBill.settledFlag &&
                      selectedBill.billStatus !== "已结清" &&
                      selectedBill.billStatus !== "已终止" &&
                      (selectedBill.circulationFlag === "追索中" ||
                        selectedBill.billStatus === "已到期" ||
                        selectedBill.billStatus === "已拒付" ||
                        Boolean(selectedBill.overdueFlag)),
                  );
                  return (
                    <button
                      type="button"
                      className={`bill-recourse-map-trigger${
                        isRecourseUrgent ? " is-urgent" : ""
                      }`}
                      data-guide="bill-recourse-map-btn"
                      onClick={() => setRecourseMapOpen(true)}
                      title={
                        isRecourseUrgent
                          ? "当前票据已进入到期/拒付/追索阶段，可打开连带责任地图直接发起追索"
                          : "打开追索权连带责任地图（拒付预演模式）"
                      }
                    >
                      ⚖️ 追索责任图
                      {isRecourseUrgent && (
                        <span className="bill-recourse-urgent-dot">实战</span>
                      )}
                    </button>
                  );
                })()}
                <BillClaimQuickButton
                  packageNo={selectedBill.packageNo}
                  channelHint={selectedBill.currentHolderChannelCode || "*"}
                />
                <button
                  type="button"
                  className={isFilteringSamePackage ? "secondary" : "ghost"}
                  onClick={toggleSamePackageFilter}
                  title={
                    isFilteringSamePackage
                      ? "点击恢复全部票据"
                      : "按当前 30 位票据包号筛选同包全部子票"
                  }
                >
                  {isFilteringSamePackage ? "已筛选同包 ×" : "同包全部子票"}
                </button>
                <a className="ghost button-link" href={allMessagesHash}>
                  全部报文 →
                </a>
                <a
                  className="ghost button-link"
                  href={`#downlinks?${new URLSearchParams({
                    packageNo: selectedBill.packageNo,
                    ...(selectedBill.rangeStartNo != null &&
                    selectedBill.rangeEndNo != null
                      ? {
                          subrangeStart: String(selectedBill.rangeStartNo),
                          subrangeEnd: String(selectedBill.rangeEndNo),
                        }
                      : {}),
                  }).toString()}`}
                >
                  异步下行 →
                </a>
                <a
                  className="ghost button-link"
                  href={`#trade-info?${new URLSearchParams({
                    packageNo: selectedBill.packageNo,
                    ...(selectedBill.rangeStartNo != null &&
                    selectedBill.rangeEndNo != null
                      ? {
                          subrangeStart: String(selectedBill.rangeStartNo),
                          subrangeEnd: String(selectedBill.rangeEndNo),
                        }
                      : {}),
                  }).toString()}`}
                >
                  贸易信息 →
                </a>
                <a
                  className="ghost button-link"
                  href={`#cancellations?${new URLSearchParams({
                    packageNo: selectedBill.packageNo,
                    ...(selectedBill.rangeStartNo != null &&
                    selectedBill.rangeEndNo != null
                      ? {
                          subrangeStart: String(selectedBill.rangeStartNo),
                          subrangeEnd: String(selectedBill.rangeEndNo),
                        }
                      : {}),
                  }).toString()}`}
                >
                  撤销记录 →
                </a>
              </div>
              <BillMiniGenealogyBar
                genealogy={genealogyData}
                selectedBillId={selectedBill.id}
                onSelectBill={(targetBillId) => setSelectedBillId(targetBillId)}
                onOpenModal={() => {
                  setGenealogyInitialView("starmap");
                  setGenealogyOpen(true);
                }}
              />
              {selectedBill.backEndorsed && (
                <div className="bill-back-endorse-alert" role="note">
                  <div className="bill-back-endorse-head">
                    <div className="bill-back-endorse-title">
                      <span className="bill-back-endorse-pill">
                        ↺ 回头票 · {selectedBill.backEndorseLabel ?? "回头背书"}
                      </span>
                      <span className="bill-back-endorse-state">
                        {selectedBill.currentlyBackEndorsed
                          ? "当前处于回头持票"
                          : "历史流转含回头背书"}
                      </span>
                    </div>
                    <button
                      type="button"
                      className="bill-back-endorse-link"
                      onClick={() => {
                        setGenealogyInitialView("circulation");
                        setGenealogyOpen(true);
                      }}
                    >
                      线性流转图 ↗
                    </button>
                  </div>
                  {selectedBill.backEndorseLoopSummary && (
                    <div className="bill-back-endorse-loop">
                      闭环路径：{selectedBill.backEndorseLoopSummary}
                    </div>
                  )}
                  {selectedBill.backEndorseLegalNotice && (
                    <div className="bill-back-endorse-legal">
                      {selectedBill.backEndorseLegalNotice}
                    </div>
                  )}
                </div>
              )}
              <dl className="metadata bill-conversation-meta">
                <div>
                  <dt className="bill-meta-dt-row">
                    <span>票据包号</span>
                    <button
                      type="button"
                      className="bill-inline-copy"
                      title="复制 30 位票据包号"
                      onClick={() =>
                        copyXml?.(selectedBill.packageNo, "票据包号已复制")
                      }
                    >
                      复制
                    </button>
                  </dt>
                  <dd className="mono">{selectedBill.packageNo}</dd>
                </div>
                <div>
                  <dt className="bill-meta-dt-row">
                    <span>子票区间</span>
                    {selectedSubrangeText && selectedSubrangeText !== "-" && (
                      <button
                        type="button"
                        className="bill-inline-copy"
                        title="复制当前子票区间"
                        onClick={() =>
                          copyXml?.(selectedSubrangeText, "子票区间已复制")
                        }
                      >
                        复制
                      </button>
                    )}
                  </dt>
                  <dd className="mono">{selectedSubrangeText}</dd>
                </div>
                <div>
                  <dt>票据状态</dt>
                  <dd>
                    <span
                      className={`pill bill-status-${billStatusTone(
                        selectedBill.billStatus,
                      )}`}
                    >
                      {selectedBill.billStatus ?? "-"}
                    </span>
                  </dd>
                </div>
                <div>
                  <dt>票面金额</dt>
                  <dd>CNY {formatAmount(selectedBill.faceAmount)}</dd>
                </div>
                <div>
                  <dt>可否转让</dt>
                  <dd>
                    {transferabilityLabel(selectedBill.transferabilityMark)}
                  </dd>
                </div>
                <div>
                  <dt>分包标识</dt>
                  <dd>{splitFlagLabel(selectedBill.splitFlag)}</dd>
                </div>
                <div>
                  <dt>当前持票人</dt>
                  <dd>
                    {selectedBill.currentHolderName ??
                      selectedBill.currentHolderParticipantIdentifier ??
                      "-"}
                  </dd>
                </div>
                {splitSourceRange && (
                  <div>
                    <dt>拆票来源区间</dt>
                    <dd className="mono">
                      {formatRangePair(splitSourceRange)}
                      <small className="bill-split-source-note">
                        拆出本子票 {selectedSubrangeText}
                      </small>
                    </dd>
                  </div>
                )}
              </dl>

              <details className="bill-internal-ledger">
                <summary>内部台账字段（开发排障）</summary>
                <dl className="bill-internal-grid">
                  <div>
                    <dt>票据主键 ID</dt>
                    <dd className="mono">#{selectedBill.id}</dd>
                  </div>
                  <div>
                    <dt>父票据 ID</dt>
                    <dd className="mono">
                      {selectedBill.parentBillId != null
                        ? `#${selectedBill.parentBillId}`
                        : "-"}
                    </dd>
                  </div>
                  <div>
                    <dt>拆票业务案例 ID</dt>
                    <dd className="mono">
                      {selectedBill.splitBusinessCaseId != null
                        ? `#${selectedBill.splitBusinessCaseId}`
                        : "-"}
                    </dd>
                  </div>
                  <div>
                    <dt>风险状态 / 逾期日</dt>
                    <dd className="mono">
                      {selectedBill.riskStatus ?? "RS00"}
                      {selectedBill.overdueDate
                        ? ` · ${selectedBill.overdueDate}`
                        : ""}
                    </dd>
                  </div>
                  <div>
                    <dt>票据来源 / 版本</dt>
                    <dd className="mono">
                      {selectedBill.billSource ?? "-"} · v
                      {selectedBill.versionNo ?? 0}
                    </dd>
                  </div>
                  <div>
                    <dt>最后更新时间</dt>
                    <dd className="mono">
                      {formatTime(selectedBill.updatedAt)}
                    </dd>
                  </div>
                  <div className="wide">
                    <dt>参与渠道（出票 / 承兑 / 持票）</dt>
                    <dd className="mono">
                      {selectedBill.drawerChannelCode ?? "-"} /{" "}
                      {selectedBill.acceptorChannelCode ?? "-"} /{" "}
                      {selectedBill.currentHolderChannelCode ?? "-"}
                    </dd>
                  </div>
                </dl>
              </details>

              <div className="conversation-heading">
                <h3>{selectedTransaction ? "交易明细" : "交易链路"}</h3>
                <span>
                  {selectedTransaction
                    ? `${selectedTransaction.label} · ${selectedTransaction.messageCount} 条明细报文`
                    : `共 ${transactionGroups.length} 笔交易 · ${billConversation.length} 条明细`}
                </span>
              </div>
              <p className="transport-meta">
                {selectedTransaction
                  ? "点击任一条报文可在右侧抽屉查看报文详情和完整 XML；返回交易链路可切换其他业务。"
                  : "点击一笔交易查看该业务的具体报文，再点击报文查看详情。"}
              </p>
              {!selectedTransaction && splitSteps.size > 0 && (
                <p className="split-legend">
                  交易链路中带
                  <span className="timeline-split-badge split-in">
                    拆入本票
                  </span>
                  的交易表示本票由该业务从更大区间拆出；带
                  <span className="timeline-split-badge split-out">
                    拆出子票
                  </span>
                  的交易表示该业务从本票拆出子票、本票保留剩余区间。
                </p>
              )}
              {billConversationLoading && (
                <p className="empty">正在加载交易链路</p>
              )}
              {!billConversationLoading && billConversation.length === 0 && (
                <p className="empty">该票据暂无报文</p>
              )}
              {selectedTransaction ? (
                <div className="transaction-detail">
                  <div className="transaction-detail-head">
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => {
                        onCloseMessage?.();
                        setSelectedTransactionKey(null);
                      }}
                    >
                      ← 返回交易链路
                    </button>
                    <div>
                      <strong className="transaction-detail-title">
                        {selectedTransaction.label}
                        {selectedTransaction.outcome && (
                          <span
                            className={`transaction-outcome-badge tone-${selectedTransaction.outcome.tone}`}
                            title={selectedTransaction.outcome.detail}
                          >
                            {selectedTransaction.outcome.label}
                          </span>
                        )}
                      </strong>
                      <small>
                        {selectedTransaction.code} ·{" "}
                        {selectedTransaction.messageCount} 条明细报文
                      </small>
                    </div>
                  </div>
                  {selectedTransaction.split && (
                    <p className="split-legend">
                      本笔交易包含拆票步骤；下方报文带
                      <span className="timeline-split-badge split-in">
                        拆入本票
                      </span>
                      表示本票由该报文拆出，带
                      <span className="timeline-split-badge split-out">
                        拆出子票
                      </span>
                      表示该报文从本票拆出子票、本票保留剩余区间。
                    </p>
                  )}
                  <div className="timeline">
                    {selectedTransaction.messages.map((message, index) => {
                      const split = splitSteps.get(message.id);
                      return (
                        <button
                          key={message.id}
                          type="button"
                          className={`timeline-item ${
                            message.id === messageDrawerId ? "active" : ""
                          } ${
                            split
                              ? `split-step split-${split.kind ?? "both"}`
                              : ""
                          }`}
                          onClick={() => onOpenMessage?.(message.id)}
                        >
                          <span className="timeline-index">{index + 1}</span>
                          <span>
                            <strong>
                              {MESSAGE_LABELS[message.messageCode] ??
                                message.messageCode}
                              {split && (
                                <span
                                  className={`timeline-split-badge split-${
                                    split.kind ?? "both"
                                  }`}
                                  title={split.note}
                                >
                                  {splitBadgeLabel(split.kind)}
                                </span>
                              )}
                            </strong>
                            <small>
                              {message.messageCode} · {directionLabel(message)}{" "}
                              ·{" "}
                              {formatTime(
                                message.receivedAt ?? message.createdAt,
                              )}
                              {formatSubrange(message.businessSubrange)
                                ? ` · ${formatSubrange(
                                    message.businessSubrange,
                                  )}`
                                : ""}
                            </small>
                            {split && (
                              <small className="timeline-split-note">
                                {split.note}
                              </small>
                            )}
                          </span>
                          <StatusPill
                            value={message.processingStatus}
                            labels={STATUS_LABELS}
                          />
                        </button>
                      );
                    })}
                  </div>
                </div>
              ) : (
                <div className="transaction-list">
                  {transactionGroups.map((group, index) => (
                    <button
                      key={group.key}
                      type="button"
                      className={`transaction-item ${
                        group.split
                          ? `split-step split-${group.splitKind ?? "both"}`
                          : ""
                      }`}
                      onClick={() => setSelectedTransactionKey(group.key)}
                    >
                      <span className="transaction-index">
                        {String(index + 1).padStart(2, "0")}
                      </span>
                      <span className="transaction-main">
                        <strong>
                          {group.label}
                          {group.split && (
                            <span
                              className={`timeline-split-badge split-${
                                group.splitKind ?? "both"
                              }`}
                              title={
                                group.messages
                                  .map((message) => splitSteps.get(message.id))
                                  .find(Boolean)?.note
                              }
                            >
                              {splitBadgeLabel(group.splitKind)}
                            </span>
                          )}
                        </strong>
                        <small>
                          {group.code} · {directionLabel(group.application)} ·{" "}
                          {formatTime(group.time)}
                          {formatSubrange(group.subrange)
                            ? ` · ${formatSubrange(group.subrange)}`
                            : ""}
                        </small>
                      </span>
                      <span className="transaction-side">
                        {group.outcome ? (
                          <span
                            className={`transaction-outcome-badge tone-${group.outcome.tone}`}
                            title={group.outcome.detail}
                          >
                            {group.outcome.label}
                          </span>
                        ) : (
                          <StatusPill
                            value={group.status}
                            labels={STATUS_LABELS}
                          />
                        )}
                        <small>{group.messageCount} 条明细</small>
                        <span
                          className="transaction-chevron"
                          aria-hidden="true"
                        >
                          ›
                        </span>
                      </span>
                    </button>
                  ))}
                </div>
              )}
            </>
          )}
        </aside>

        <MessageDetailDrawer
          open={messageDrawerOpen}
          detail={messageDrawerDetail}
          detailOriginalMessageCode={messageDrawerOriginalMessageCode}
          loading={messageDrawerLoading}
          actionLoading={loading}
          error={messageDrawerError}
          sendAction={sendAction}
          copyXml={copyXml}
          downloadXml={downloadXml}
          headerExtra={
            onOpenMessageInPage && messageDrawerId ? (
              <div className="trade-info-nested-actions">
                <button
                  type="button"
                  className="link-button"
                  onClick={() => {
                    const targetId = messageDrawerId;
                    const rowKey = selectedBill?.id;
                    onCloseMessage?.();
                    onOpenMessageInPage(targetId, { sourceRowKey: rowKey });
                  }}
                >
                  在报文查询中打开 →
                </button>
              </div>
            ) : null
          }
          onClose={onCloseMessage}
        />

        <BillSpecimenModal
          open={specimenOpen && Boolean(selectedBill)}
          billId={selectedBill?.id ?? null}
          onClose={() => setSpecimenOpen(false)}
        />

        <BillGenealogyModal
          open={genealogyOpen && Boolean(selectedBill)}
          billId={selectedBill?.id ?? null}
          initialData={genealogyData}
          initialViewMode={genealogyInitialView}
          onClose={() => setGenealogyOpen(false)}
          onSelectBill={(targetBillId) => setSelectedBillId(targetBillId)}
          onOpenSpecimen={(targetBillId) => {
            setSelectedBillId(targetBillId);
            setSpecimenOpen(true);
          }}
          onOpenMessage={onOpenMessage}
          copyText={copyXml}
        />

        <RecourseLiabilityModal
          open={recourseMapOpen && Boolean(selectedBill)}
          billId={selectedBill?.id ?? null}
          onClose={() => setRecourseMapOpen(false)}
          onOpenMessage={onOpenMessage}
          copyText={copyXml}
        />

        <RadialPieMenu
          open={radialMenu.open}
          x={radialMenu.x}
          y={radialMenu.y}
          title={
            radialMenu.bill
              ? BILL_STATUS_LABELS[radialMenu.bill.billStatus] ??
                radialMenu.bill.billStatus ??
                "票据操作"
              : "票据操作"
          }
          subtitle={
            radialMenu.bill?.packageNo
              ? `…${String(radialMenu.bill.packageNo).slice(-6)}`
              : ""
          }
          items={billRadialItems}
          onClose={() =>
            setRadialMenu((prev) => ({ ...prev, open: false }))
          }
        />

        {radialClaimTarget && (
          <BillClaimQuickButton
            packageNo={radialClaimTarget.packageNo}
            channelHint={radialClaimTarget.channelHint}
            externalOpen
            hideTrigger
            onExternalClose={() => setRadialClaimTarget(null)}
          />
        )}
      </div>
    </section>
  );
}
