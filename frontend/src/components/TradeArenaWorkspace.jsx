import { useEffect, useMemo, useRef, useState } from "react";
import {
  ArenaBillFilterBar,
  EMPTY_ARENA_BILL_FILTER,
  filterArenaBills,
} from "./ArenaBillFilterBar";
import { FilterCombobox } from "./FilterCombobox";
import { TradeFormulaAbacus } from "./TradeFormulaAbacus";
import { BILL_TYPE_LABELS } from "../constants/labels";
import { daysBetween } from "../utils/dates";
import { formatAmount } from "../utils/formatters";
import { formatSubrange, parseSubrangeNumbers } from "../utils/subrange";
import "../styles/tradeArena.css";

const ARENA_MODES = [
  { key: "BT01", label: "BT01 转贴现", code: "CES.001/011" },
  { key: "BT02", label: "BT02 质押回购", code: "CES.004/011" },
  { key: "BT03", label: "BT03 买断回购", code: "CES.007/011" },
  { key: "TT03", label: "TT03 点击成交", code: "CES.028/030" },
  { key: "TT02", label: "TT02 匿名回购", code: "CES.033/035" },
];

const BUSI_LABELS = {
  BT01: "转贴现",
  BT02: "质押回购",
  BT03: "买断回购",
  RBT01: "再贴现买断",
  RBT02: "再贴现质押",
};

const TENOR_OPTIONS = [
  { value: "TM001", primary: "1天", secondary: "TM001", label: "1天 (TM001)", days: 1 },
  { value: "TM007", primary: "7天", secondary: "TM007", label: "7天 (TM007)", days: 7 },
  { value: "TM014", primary: "14天", secondary: "TM014", label: "14天 (TM014)", days: 14 },
  { value: "TM030", primary: "30天", secondary: "TM030", label: "30天 (TM030)", days: 30 },
  { value: "TM090", primary: "90天", secondary: "TM090", label: "90天 (TM090)", days: 90 },
];

function shortPct(rate) {
  const num = Number(rate);
  if (!Number.isFinite(num)) return "-";
  return `${(num * 100).toFixed(2)}%`;
}

function shortBillType(billType) {
  if (billType === "AC02") return "商票";
  if (billType === "AC01") return "银票";
  return BILL_TYPE_LABELS[billType] || billType || "电票";
}

function estimateSettlement(mode, bill, rateStr, tenorDays, businessDate) {
  if (!bill) return null;
  const face = Number(bill.faceAmount || 0);
  const rate = Number(rateStr);
  if (!Number.isFinite(face) || face <= 0 || !Number.isFinite(rate) || rate < 0) {
    return null;
  }
  const remDays = daysBetween(businessDate, bill.dueDate) ?? 90;
  if (mode === "BT01" || mode === "TT03") {
    const interest = (face * rate * remDays) / 360;
    return {
      days: remDays,
      interest,
      firstSet: Math.max(0.01, face - interest),
      secondSet: null,
    };
  }
  const repoDays = Math.max(1, Math.min(Number(tenorDays || 7), Math.max(1, remDays - 1)));
  if (mode === "BT02") {
    const interest = (face * rate * repoDays) / 360;
    return {
      days: repoDays,
      interest,
      firstSet: Math.max(0.01, face - interest),
      secondSet: face,
    };
  }
  const interest = (face * rate * remDays) / 360;
  const firstSet = Math.max(0.01, face - interest);
  const remAfterRepo = Math.max(1, remDays - repoDays);
  const secondInt = (face * rate * remAfterRepo) / 360;
  return {
    days: repoDays,
    interestDays: remDays,
    interest,
    firstSet,
    secondSet: Math.max(0.01, face - secondInt),
  };
}

function InstitutionDesk({
  side,
  branchCode,
  onBranchChange,
  seatBranchOptions,
  otherBranchCode,
  branchInfo,
  otherBranchInfo,
  arenaMode,
  manualArena,
  businessDate,
  heldBills,
  inboxQuotes,
  sentQuotes,
  clickableQuotes,
  matchedAnonQuotes,
  busyKey,
  onSendAction,
  onOpenBill,
  onOpenTraceCase,
}) {
  const isLeft = side === "left";
  const [selectedBillId, setSelectedBillId] = useState("");
  const [rate, setRate] = useState("0.022000");
  const [secondRate, setSecondRate] = useState("0.021500");
  const [tenorDays, setTenorDays] = useState("7");
  const [settlementMode, setSettlementMode] = useState("ST01");
  const [settlementSpeed, setSettlementSpeed] = useState("CS00");
  const [clickDirection, setClickDirection] = useState("TDD02");
  const [buyTargetAmt, setBuyTargetAmt] = useState("100.00");
  const [buyBillType, setBuyBillType] = useState("AC01");
  const [anonDirection, setAnonDirection] = useState(isLeft ? "CRD02" : "CRD01");
  const [anonTenorCode, setAnonTenorCode] = useState("TM007");
  const [anonAmount, setAnonAmount] = useState("100.00");
  const [counterEditId, setCounterEditId] = useState(null);
  const [counterRate, setCounterRate] = useState("");
  const [counterSecondRate, setCounterSecondRate] = useState("");
  const counterBoxRef = useRef(null);
  const counterRateInputRef = useRef(null);

  useEffect(() => {
    if (!counterEditId) return undefined;
    const rafId = requestAnimationFrame(() => {
      counterBoxRef.current?.scrollIntoView({ block: "nearest", behavior: "smooth" });
      counterRateInputRef.current?.focus({ preventScroll: true });
    });
    return () => cancelAnimationFrame(rafId);
  }, [counterEditId]);
  const [anonSubmitBillMap, setAnonSubmitBillMap] = useState({});
  const [clickSellBillMap, setClickSellBillMap] = useState({});
  const [billFilter, setBillFilter] = useState(EMPTY_ARENA_BILL_FILTER);

  const filteredBills = useMemo(
    () => filterArenaBills(heldBills, billFilter, businessDate),
    [heldBills, billFilter, businessDate],
  );

  useEffect(() => {
    if (filteredBills.length === 0) {
      if (heldBills.length === 0) {
        setSelectedBillId("");
      }
      return;
    }
    if (!filteredBills.some((b) => String(b.id) === String(selectedBillId))) {
      setSelectedBillId(String(filteredBills[0].id));
    }
  }, [filteredBills, heldBills.length, selectedBillId]);

  const selectedBill = useMemo(
    () => heldBills.find((b) => String(b.id) === String(selectedBillId)) || null,
    [heldBills, selectedBillId],
  );

  const heldBillOptions = useMemo(
    () =>
      heldBills.map((b) => ({
        value: String(b.id),
        primary: `#${b.id} · ¥${formatAmount(b.faceAmount)}${b.backEndorsed ? " [回头票]" : ""}`,
        secondary: `${b.packageNo} · 区间 ${formatSubrange(b.subrange)}`,
      })),
    [heldBills],
  );

  const totalHeldAmt = useMemo(
    () => heldBills.reduce((acc, b) => acc + Number(b.faceAmount || 0), 0),
    [heldBills],
  );

  const trial = useMemo(
    () => estimateSettlement(arenaMode, selectedBill, rate, tenorDays, businessDate),
    [arenaMode, selectedBill, rate, tenorDays, businessDate],
  );

  const actionCount =
    inboxQuotes.length + clickableQuotes.length + matchedAnonQuotes.length;
  const myName = branchInfo?.name || branchCode || "未选机构";
  const otherName = otherBranchInfo?.name || otherBranchCode || "对手机构";
  const currentModeInfo = ARENA_MODES.find((m) => m.key === arenaMode);

  const handleLaunch = async () => {
    if (!branchCode) return;
    if (["BT01", "BT02", "BT03"].includes(arenaMode)) {
      if (!selectedBill || !otherBranchCode) return;
      await onSendAction({
        endpoint: "/api/trades/dialogue/initiate",
        payload: {
          businessType: arenaMode,
          billId: selectedBill.id,
          packageNo: selectedBill.packageNo,
          counterpartyBranch: otherBranchCode,
          buyAmount: arenaMode === "BT02" ? selectedBill.faceAmount : null,
          tenorDays: arenaMode === "BT01" ? null : Number(tenorDays || 7),
          tradeRate: rate,
          secondTradeRate: arenaMode === "BT03" ? secondRate : null,
          settlementMode,
          settlementSpeed,
          partialDeal: "0",
          selectType: arenaMode === "BT02" ? "CSM01" : null,
          autoRespond: !manualArena,
        },
        feedSummary: `${myName} 向 ${otherName} 发起 ${BUSI_LABELS[arenaMode]} 报价 ¥${formatAmount(selectedBill.faceAmount)} @ ${shortPct(rate)}${manualArena ? "（待对手应答）" : ""}`,
        feedCode:
          arenaMode === "BT02"
            ? "CES.004.002"
            : arenaMode === "BT03"
              ? "CES.007.002"
              : "CES.001.002",
        fromSide: side,
      });
      return;
    }

    if (arenaMode === "TT03") {
      const isSell = clickDirection === "TDD02";
      if (isSell && !selectedBill) return;
      await onSendAction({
        endpoint: "/api/trades/click-quotes/initiate",
        payload: {
          tradeDirection: clickDirection,
          billId: isSell ? selectedBill.id : null,
          packageNo: isSell ? selectedBill.packageNo : null,
          billType: isSell ? null : buyBillType,
          sumAmount: isSell ? selectedBill.faceAmount : buyTargetAmt,
          tradeRate: rate,
          settlementMode: "ST01",
          settlementSpeed,
          tradeScope: "TS01",
          partialDeal: false,
          autoRespond: !manualArena,
          sameParticipant: false,
          initiatorBranch: branchCode,
        },
        feedSummary: `${myName} 发布点击成交${isSell ? "卖出" : "买入"}挂单 ¥${formatAmount(isSell ? selectedBill.faceAmount : buyTargetAmt)} @ ${shortPct(rate)}`,
        feedCode: "CES.028.002",
        fromSide: side,
      });
      return;
    }

    if (arenaMode === "TT02") {
      const matchedTenor =
        TENOR_OPTIONS.find((t) => t.value === anonTenorCode) || TENOR_OPTIONS[1];
      await onSendAction({
        endpoint: "/api/trades/anonymous-quotes/initiate",
        payload: {
          initiatorBranch: branchCode,
          tradeDirection: anonDirection,
          buyAmount: anonAmount,
          tenorCode: matchedTenor.value,
          tenorDays: matchedTenor.days,
          tradeRate: rate,
          billType: buyBillType,
          acceptType: "AT01",
          acceptingBranchType: "202",
          settlementSpeed: "CS00",
          autoMatch: !manualArena,
          sameParticipant: false,
        },
        feedSummary: `${myName} 发布匿名${anonDirection === "CRD02" ? "正回购" : "逆回购"}挂单 ¥${formatAmount(anonAmount)} (${matchedTenor.label}) @ ${shortPct(rate)}`,
        feedCode: "CES.033.002",
        fromSide: side,
      });
    }
  };

  return (
    <section className={`arena-desk ${isLeft ? "is-left" : "is-right"}`}>
      {/* 融合席位顶栏：机构徽标 + 云隙下拉 + 渠道/交易员 */}
      <div className="arena-desk-head">
        <div className="arena-desk-seat-bar">
          <span className={`arena-seat-tag ${isLeft ? "is-left" : "is-right"}`}>
            {isLeft ? "机构 A" : "机构 B"}
          </span>
          <FilterCombobox
            id={`trade-arena-${side}-branch`}
            ariaLabel={isLeft ? "选择机构 A 席位" : "选择机构 B 席位"}
            fieldClassName="arena-seat-combobox"
            includeEmpty={false}
            value={branchCode}
            onChange={onBranchChange}
            options={seatBranchOptions}
          />
        </div>
        <div className="arena-desk-meta mono">
          <span>
            渠道 {branchInfo?.channelCode || "-"} · {branchInfo?.activeTraders?.[0] || "未配置"}
          </span>
          {actionCount > 0 ? (
            <span className="arena-unread-dot">待办 {actionCount}</span>
          ) : (
            <span className="gt-tag is-blue">持票 {heldBills.length}</span>
          )}
        </div>
      </div>

      <div className="arena-desk-body">
        {/* ① 本行待办收件箱（空态收敛为单行轻量条） */}
        {actionCount === 0 && sentQuotes.length === 0 ? (
          <div className="arena-empty-strip">
            <span>① 待办收件箱：当前无待应答报价，选票发单后对手应答与还盘将显示于此</span>
            <span className="mono">0 笔</span>
          </div>
        ) : (
          <div>
            <div className="arena-section-label">
              <span>① 待办收件箱（对手发来待我方处理）</span>
              <span className="mono">{actionCount} 笔待办</span>
            </div>

            <div className="arena-inbox-list">
              {inboxQuotes.map((q) => {
                const iAmBuyer = q.buyerBranch === branchCode;
                const isEditing = counterEditId === q.quoteId;
                return (
                  <div key={q.quoteId} className="arena-inbox-card">
                    <div className="arena-inbox-top">
                      <span className="gt-tag is-amber">
                        {BUSI_LABELS[q.businessType] || q.businessType} · 待我方应答
                      </span>
                      <span className="mono trade-cell-muted">{q.quoteId}</span>
                    </div>
                    <div className="arena-inbox-meta">
                      <div>
                        对手发来：<b>{iAmBuyer ? "卖出/正回购" : "买方还盘"}</b> · 票面{" "}
                        <b className="mono">¥{formatAmount(q.sumAmount)}</b> · 利率{" "}
                        <b className="mono" style={{ color: "#b45309" }}>
                          {shortPct(q.tradeRate)}
                        </b>
                        {q.secondTradeRate ? ` / 到期 ${shortPct(q.secondTradeRate)}` : ""} ·{" "}
                        {q.settlementMode || "ST01"}
                      </div>
                      <div className="mono trade-cell-muted">
                        包号 {q.packageNo || "-"} · 区间 {formatSubrange(q.subrange)}
                        {q.settlementAmount != null
                          ? ` · 首期实付 ¥${formatAmount(q.settlementAmount)}`
                          : ""}
                        {q.secondSettlementAmount != null
                          ? ` · 到期 ¥${formatAmount(q.secondSettlementAmount)}`
                          : ""}
                      </div>
                    </div>

                    <div className="arena-inbox-actions">
                      <button
                        type="button"
                        className="gt-btn-primary"
                        disabled={Boolean(busyKey)}
                        onClick={() =>
                          onSendAction({
                            endpoint: `/api/trades/dialogue/${encodeURIComponent(q.quoteId)}/respond`,
                            payload: { accepted: true },
                            feedSummary: `${myName} 同意成交 ${q.quoteId}（¥${formatAmount(q.sumAmount)} @ ${shortPct(q.tradeRate)}），票交所触发双向成交与清算`,
                          })
                        }
                      >
                        ✓ 同意成交
                      </button>
                      <button
                        type="button"
                        className="gt-btn"
                        disabled={Boolean(busyKey)}
                        onClick={() => {
                          if (isEditing) {
                            setCounterEditId(null);
                          } else {
                            setCounterEditId(q.quoteId);
                            setCounterRate(String(q.tradeRate ?? "0.023000"));
                            setCounterSecondRate(
                              String(q.secondTradeRate ?? q.tradeRate ?? "0.022000"),
                            );
                          }
                        }}
                      >
                        ✎ 还盘改价
                      </button>
                      <button
                        type="button"
                        className="gt-btn"
                        disabled={Boolean(busyKey)}
                        onClick={() =>
                          onSendAction({
                            endpoint: `/api/trades/dialogue/${encodeURIComponent(q.quoteId)}/respond`,
                            payload: { accepted: false },
                            feedSummary: `${myName} 终止拒绝报价 ${q.quoteId}`,
                          })
                        }
                      >
                        ✕ 拒绝
                      </button>
                      {q.businessCaseId && onOpenTraceCase && (
                        <button
                          type="button"
                          className="gt-trigger-btn is-compact"
                          style={{ marginLeft: "auto" }}
                          onClick={() => onOpenTraceCase(q.businessCaseId)}
                        >
                          报文泳道
                        </button>
                      )}
                    </div>

                    {isEditing && (
                      <div ref={counterBoxRef} className="arena-counter-box">
                        <div className="arena-field-row">
                          <label className="arena-field w-rate">
                            <span>我方还盘利率</span>
                            <div className="arena-input-affix">
                              <input
                                ref={counterRateInputRef}
                                className="mono has-pct"
                                value={counterRate}
                                onChange={(e) => setCounterRate(e.target.value)}
                                placeholder="0.023500"
                              />
                              <span className="arena-input-suffix mono">
                                {shortPct(counterRate)}
                              </span>
                            </div>
                          </label>
                          {q.businessType === "BT03" && (
                            <label className="arena-field w-rate">
                              <span>到期利率</span>
                              <div className="arena-input-affix">
                                <input
                                  className="mono has-pct"
                                  value={counterSecondRate}
                                  onChange={(e) => setCounterSecondRate(e.target.value)}
                                />
                                <span className="arena-input-suffix mono">
                                  {shortPct(counterSecondRate)}
                                </span>
                              </div>
                            </label>
                          )}
                          <div className="arena-inbox-actions" style={{ marginLeft: "auto" }}>
                            <button
                              type="button"
                              className="gt-btn-primary"
                              disabled={Boolean(busyKey)}
                              onClick={async () => {
                                const oldBp = Math.round(Number(q.tradeRate || 0) * 10000);
                                const newBp = Math.round(Number(counterRate || 0) * 10000);
                                const delta = newBp - oldBp;
                                const deltaStr =
                                  delta === 0
                                    ? "利率不变"
                                    : `${delta > 0 ? "+" : ""}${delta}bp`;
                                await onSendAction({
                                  endpoint: `/api/trades/dialogue/${encodeURIComponent(q.quoteId)}/modify`,
                                  payload: {
                                    buyAmount: q.buyAmount,
                                    tenorDays: q.tenorDays,
                                    tradeRate: counterRate,
                                    secondTradeRate:
                                      q.businessType === "BT03" ? counterSecondRate : null,
                                    settlementMode: q.settlementMode,
                                    senderIsBuyer: iAmBuyer,
                                    autoRespond: !manualArena,
                                  },
                                  feedSummary: `${myName} 发起还盘改价 ${q.quoteId}：${shortPct(q.tradeRate)} → ${shortPct(counterRate)}（${deltaStr}），弹回 ${otherName}`,
                                  feedCode: "QuoteOp=1",
                                  fromSide: side,
                                });
                                setCounterEditId(null);
                              }}
                            >
                              发送还盘 →
                            </button>
                            <button
                              type="button"
                              className="gt-btn"
                              onClick={() => setCounterEditId(null)}
                            >
                              取消
                            </button>
                          </div>
                        </div>
                      </div>
                    )}
                  </div>
                );
              })}

              {/* 点击成交可吃单挂单 */}
              {clickableQuotes.map((cq) => {
                const isBuyOrder = cq.tradeDirection === "TDD01";
                const chosenBillId =
                  clickSellBillMap[cq.quoteId] || (heldBills[0] ? String(heldBills[0].id) : "");
                const chosenBill = heldBills.find((b) => String(b.id) === String(chosenBillId));
                return (
                  <div key={cq.quoteId} className="arena-inbox-card is-click">
                    <div className="arena-inbox-top">
                      <span className="gt-tag is-blue">
                        TT03 对手{isBuyOrder ? "买入挂单" : "卖出挂单"}
                      </span>
                      <span className="mono trade-cell-muted">{cq.quoteId}</span>
                    </div>
                    <div className="arena-inbox-meta">
                      金额 <b className="mono">¥{formatAmount(cq.sumAmount)}</b> · 利率{" "}
                      <b className="mono">{shortPct(cq.tradeRate)}</b> · 结算 {cq.settlementMode}
                    </div>
                    <div className="arena-field-row">
                      {isBuyOrder && heldBills.length > 0 && (
                        <FilterCombobox
                          id={`arena-click-sell-bill-${side}-${cq.quoteId}`}
                          label="选择我方卖出票据"
                          fieldClassName="arena-field w-bill-select arena-mini-combobox"
                          includeEmpty={false}
                          value={chosenBillId}
                          onChange={(val) =>
                            setClickSellBillMap((prev) => ({
                              ...prev,
                              [cq.quoteId]: val,
                            }))
                          }
                          options={heldBillOptions}
                        />
                      )}
                      <button
                        type="button"
                        className="gt-btn-primary arena-submit-btn"
                        disabled={Boolean(busyKey) || (isBuyOrder && !chosenBill)}
                        onClick={() =>
                          onSendAction({
                            endpoint: `/api/trades/click-quotes/${encodeURIComponent(cq.quoteId)}/respond`,
                            payload: {
                              responderBranch: branchCode,
                              billId: isBuyOrder && chosenBill ? chosenBill.id : null,
                              packageNo: isBuyOrder && chosenBill ? chosenBill.packageNo : null,
                            },
                            feedSummary: `${myName} 点击吃单成交 ${cq.quoteId}（¥${formatAmount(cq.sumAmount)} @ ${shortPct(cq.tradeRate)}）`,
                            feedCode: "CES.030.002",
                            fromSide: side,
                          })
                        }
                      >
                        点击成交 (CES.030)
                      </button>
                    </div>
                  </div>
                );
              })}

              {/* 匿名回购已撮合待提票 */}
              {matchedAnonQuotes.map((aq) => {
                const chosenBillId =
                  anonSubmitBillMap[aq.quoteId] || (heldBills[0] ? String(heldBills[0].id) : "");
                const chosenBill = heldBills.find((b) => String(b.id) === String(chosenBillId));
                return (
                  <div key={aq.quoteId} className="arena-inbox-card is-anon">
                    <div className="arena-inbox-top">
                      <span className="gt-tag is-indigo">TT02 匿名撮合成功 · 待提票</span>
                      <span className="mono trade-cell-muted">{aq.quoteId}</span>
                    </div>
                    <div className="arena-inbox-meta">
                      成交额 <b className="mono">¥{formatAmount(aq.buyAmount)}</b> · 利率{" "}
                      <b className="mono">{shortPct(aq.tradeRate)}</b>
                    </div>
                    {heldBills.length > 0 ? (
                      <div className="arena-field-row">
                        <FilterCombobox
                          id={`arena-anon-submit-bill-${side}-${aq.quoteId}`}
                          label="提交质押标的票据"
                          fieldClassName="arena-field w-bill-select arena-mini-combobox"
                          includeEmpty={false}
                          value={chosenBillId}
                          onChange={(val) =>
                            setAnonSubmitBillMap((prev) => ({
                              ...prev,
                              [aq.quoteId]: val,
                            }))
                          }
                          options={heldBillOptions}
                        />
                        <button
                          type="button"
                          className="gt-btn-primary arena-submit-btn"
                          disabled={Boolean(busyKey) || !chosenBill}
                          onClick={() =>
                            onSendAction({
                              endpoint: `/api/trades/anonymous-quotes/${encodeURIComponent(aq.quoteId)}/submit-bills`,
                              payload: {
                                billId: chosenBill.id,
                                packageNo: chosenBill.packageNo,
                              },
                              feedSummary: `${myName} 向匿名回购 ${aq.quoteId} 提交质押票据 #${chosenBill.id}（¥${formatAmount(chosenBill.faceAmount)}）`,
                              feedCode: "CES.035.002",
                              fromSide: side,
                            })
                          }
                        >
                          提交质押票据 (CES.035)
                        </button>
                      </div>
                    ) : (
                      <div className="arena-empty-box">当前无可流通票据可提交</div>
                    )}
                  </div>
                );
              })}

              {/* 我方已发等待对方处理 */}
              {sentQuotes.map((sq) => (
                <div key={`sent-${sq.quoteId}`} className="arena-inbox-card is-waiting">
                  <div className="arena-inbox-top">
                    <span className="gt-tag is-blue">已发给 {otherName} · 等待应答</span>
                    <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                      <span className="mono trade-cell-muted">{sq.quoteId}</span>
                      {sq.businessCaseId && onOpenTraceCase && (
                        <button
                          type="button"
                          className="gt-trigger-btn is-compact"
                          onClick={() => onOpenTraceCase(sq.businessCaseId)}
                        >
                          报文泳道
                        </button>
                      )}
                    </div>
                  </div>
                  <div className="arena-inbox-meta">
                    <div>
                      {BUSI_LABELS[sq.businessType] || sq.businessType} · 票面{" "}
                      <b className="mono">¥{formatAmount(sq.sumAmount)}</b> @{" "}
                      <b className="mono">{shortPct(sq.tradeRate)}</b> · {sq.settlementMode || "ST01"}
                    </div>
                    {sq.packageNo && (
                      <div className="mono trade-cell-muted">
                        包号 {sq.packageNo} · 区间 {formatSubrange(sq.subrange)}
                      </div>
                    )}
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}

        {/* ② 紧凑表行化持票库存（带筛选条 + 满屏延展） */}
        <div className="arena-pool-section">
          <div className="arena-section-label" style={{ marginBottom: 0 }}>
            <span>② 可交易持票库存（点击选票带入下方工单）</span>
            <span className="mono">
              {heldBills.length} 张 · ¥{formatAmount(totalHeldAmt)}
            </span>
          </div>
          {heldBills.length === 0 ? (
            <div className="arena-empty-box">
              本机构暂无可流通电票；可由对侧向本行卖出，或在点击/匿名模式下发起买入/逆回购
            </div>
          ) : (
            <>
              <ArenaBillFilterBar
                idPrefix={`trade-arena-${side}`}
                filter={billFilter}
                onChange={setBillFilter}
                onReset={() => setBillFilter(EMPTY_ARENA_BILL_FILTER)}
                totalCount={heldBills.length}
                filteredBills={filteredBills}
              />
              <div className="arena-bill-table">
                <div className="arena-bill-table-head">
                  <span>票据包号（30 位完整） / 区间与承兑人</span>
                  <span>票面金额 / 到期日</span>
                </div>
                <div className="arena-bill-table-body">
                  {filteredBills.length === 0 ? (
                    <div className="arena-empty-box" style={{ margin: 12 }}>
                      当前筛选条件下无匹配电票，可调整条件或点击上方「重置筛选」
                    </div>
                  ) : (
                    filteredBills.map((b) => {
                      const isSel = String(b.id) === String(selectedBillId);
                      const rem = daysBetween(businessDate, b.dueDate);
                      return (
                        <button
                          key={b.id}
                          type="button"
                          className={`arena-bill-row${isSel ? " is-selected" : ""}`}
                          onClick={() => setSelectedBillId(String(b.id))}
                        >
                          <div className="arena-bill-line-top">
                            <div className="arena-bill-id-line">
                              <span className="gt-tag is-blue">{shortBillType(b.billType)}</span>
                              <span className="arena-bill-pkg mono">{b.packageNo}</span>
                              {b.backEndorsed && (
                                <span
                                  className="arena-back-pill"
                                  title={`${b.backEndorseLoopSummary || ""}\n${b.backEndorseLegalNotice || ""}`}
                                >
                                  回头
                                </span>
                              )}
                            </div>
                            <strong className="arena-bill-amt mono">
                              ¥{formatAmount(b.faceAmount)}
                            </strong>
                          </div>

                          <div className="arena-bill-line-sub">
                            <div className="arena-bill-sub-left">
                              <span className="arena-bill-subrange mono">
                                #{b.id} · 区间 {formatSubrange(b.subrange)}
                              </span>
                              {b.acceptorName && (
                                <span
                                  className="arena-bill-party"
                                  title={`承兑人：${b.acceptorName}`}
                                >
                                  · {b.acceptorName}
                                </span>
                              )}
                            </div>
                            <div className="arena-bill-sub-right mono">
                              <span>
                                到期 {b.dueDate || "-"}
                                {rem != null ? `（剩 ${rem} 天）` : ""}
                              </span>
                              {onOpenBill && (
                                <span
                                  className="arena-bill-detail-link"
                                  role="link"
                                  tabIndex={0}
                                  onClick={(e) => {
                                    e.preventDefault();
                                    e.stopPropagation();
                                    const range = parseSubrangeNumbers(b.subrange);
                                    onOpenBill({
                                      packageNo: b.packageNo,
                                      subrangeStart: range?.start ?? null,
                                      subrangeEnd: range?.end ?? null,
                                    });
                                  }}
                                  onKeyDown={(e) => {
                                    if (e.key === "Enter" || e.key === " ") {
                                      e.preventDefault();
                                      e.stopPropagation();
                                      const range = parseSubrangeNumbers(b.subrange);
                                      onOpenBill({
                                        packageNo: b.packageNo,
                                        subrangeStart: range?.start ?? null,
                                        subrangeEnd: range?.end ?? null,
                                      });
                                    }
                                  }}
                                >
                                  详情
                                </span>
                              )}
                            </div>
                          </div>
                        </button>
                      );
                    })
                  )}
                </div>
              </div>
            </>
          )}
        </div>

        {/* ③ 语义定宽快捷发单工单 */}
        <div className="arena-composer">
          <div className="arena-section-label" style={{ marginBottom: 0 }}>
            <span>
              ③ 快捷报价工单（{currentModeInfo?.label}
              {selectedBill && ["BT01", "BT02", "BT03"].includes(arenaMode)
                ? ` · #${selectedBill.id}`
                : ""}
              ）
            </span>
            <span className="mono" style={{ color: "#1e5aa8" }}>
              {currentModeInfo?.code}
            </span>
          </div>

          {["BT01", "BT02", "BT03"].includes(arenaMode) && (
            <>
              <div className="arena-field-row">
                <label className="arena-field w-rate">
                  <span>年利率 (0~1)</span>
                  <div className="arena-input-affix">
                    <input
                      className="mono has-pct"
                      value={rate}
                      onChange={(e) => setRate(e.target.value)}
                      placeholder="0.022000"
                    />
                    <span className="arena-input-suffix mono">{shortPct(rate)}</span>
                  </div>
                </label>

                {arenaMode !== "BT01" && (
                  <label className="arena-field w-tenor">
                    <span>回购期限</span>
                    <div className="arena-input-affix">
                      <input
                        className="mono has-unit"
                        type="number"
                        min={1}
                        value={tenorDays}
                        onChange={(e) => setTenorDays(e.target.value)}
                      />
                      <span className="arena-input-suffix is-muted">天</span>
                    </div>
                  </label>
                )}

                {arenaMode === "BT03" && (
                  <label className="arena-field w-rate">
                    <span>到期利率</span>
                    <div className="arena-input-affix">
                      <input
                        className="mono has-pct"
                        value={secondRate}
                        onChange={(e) => setSecondRate(e.target.value)}
                      />
                      <span className="arena-input-suffix mono">{shortPct(secondRate)}</span>
                    </div>
                  </label>
                )}

                <div className="arena-field">
                  <span>结算方式</span>
                  <div className="arena-seg-track" role="radiogroup" aria-label="结算方式">
                    <button
                      type="button"
                      role="radio"
                      aria-checked={settlementMode === "ST01"}
                      className={`arena-seg-btn${settlementMode === "ST01" ? " is-active" : ""}`}
                      onClick={() => setSettlementMode("ST01")}
                    >
                      ST01 DVP
                    </button>
                    <button
                      type="button"
                      role="radio"
                      aria-checked={settlementMode === "ST02"}
                      className={`arena-seg-btn${settlementMode === "ST02" ? " is-active" : ""}`}
                      onClick={() => setSettlementMode("ST02")}
                    >
                      ST02 FOP
                    </button>
                  </div>
                </div>

                {arenaMode === "BT02" && (
                  <div className="arena-field">
                    <span>清算速度</span>
                    <div className="arena-seg-track" role="radiogroup" aria-label="清算速度">
                      <button
                        type="button"
                        role="radio"
                        aria-checked={settlementSpeed === "CS00"}
                        className={`arena-seg-btn${settlementSpeed === "CS00" ? " is-active" : ""}`}
                        onClick={() => setSettlementSpeed("CS00")}
                      >
                        T+0
                      </button>
                      <button
                        type="button"
                        role="radio"
                        aria-checked={settlementSpeed === "CS01"}
                        className={`arena-seg-btn${settlementSpeed === "CS01" ? " is-active" : ""}`}
                        onClick={() => setSettlementSpeed("CS01")}
                      >
                        T+1
                      </button>
                    </div>
                  </div>
                )}
              </div>

              {selectedBill?.backEndorsed && (
                <div className="arena-back-warning">
                  提示：所选票据为回头票（{selectedBill.backEndorseLabel}），允许继续演示流转。
                </div>
              )}

              {trial && (
                <TradeFormulaAbacus
                  compact
                  title="交易定价双色实时算盘"
                  basisLabel={`${arenaMode} · ${
                    settlementSpeed === "CS01" ? "T+1" : "T+0"
                  } · ${trial.days}天`}
                  principalAmount={Number(selectedBill?.faceAmount || 0)}
                  payInt={trial.interest}
                  setAmt={trial.firstSet}
                  setAmt2={trial.secondSet}
                  rate={Number(rate)}
                  days={trial.interestDays ?? trial.days}
                />
              )}

              <div className="arena-ticket-footer">
                <div className="arena-trial-inline mono">
                  {trial ? (
                    <span className="trade-cell-muted">
                      标的 #{selectedBill.id} · 实付 ¥{formatAmount(trial.firstSet)}
                    </span>
                  ) : (
                    <span className="trade-cell-muted">点选上方票据查看实时试算</span>
                  )}
                </div>
                <button
                  type="button"
                  className="gt-btn-primary arena-submit-btn"
                  disabled={
                    Boolean(busyKey) ||
                    !selectedBill ||
                    !otherBranchCode ||
                    branchCode === otherBranchCode
                  }
                  onClick={handleLaunch}
                >
                  {selectedBill
                    ? `向 ${otherName} 报价（¥${formatAmount(selectedBill.faceAmount)}）→`
                    : "请先选择可流通持票"}
                </button>
              </div>
            </>
          )}

          {arenaMode === "TT03" && (
            <>
              <div className="arena-field-row">
                <div className="arena-field">
                  <span>挂单方向</span>
                  <div className="arena-seg-track" role="radiogroup" aria-label="挂单方向">
                    <button
                      type="button"
                      role="radio"
                      aria-checked={clickDirection === "TDD02"}
                      className={`arena-seg-btn${clickDirection === "TDD02" ? " is-active" : ""}`}
                      onClick={() => setClickDirection("TDD02")}
                    >
                      TDD02 卖出
                    </button>
                    <button
                      type="button"
                      role="radio"
                      aria-checked={clickDirection === "TDD01"}
                      className={`arena-seg-btn${clickDirection === "TDD01" ? " is-active" : ""}`}
                      onClick={() => setClickDirection("TDD01")}
                    >
                      TDD01 买入
                    </button>
                  </div>
                </div>

                <label className="arena-field w-rate">
                  <span>挂单利率</span>
                  <div className="arena-input-affix">
                    <input
                      className="mono has-pct"
                      value={rate}
                      onChange={(e) => setRate(e.target.value)}
                    />
                    <span className="arena-input-suffix mono">{shortPct(rate)}</span>
                  </div>
                </label>

                {clickDirection === "TDD01" && (
                  <>
                    <label className="arena-field w-amount">
                      <span>目标买入金额 (CNY)</span>
                      <input
                        className="mono"
                        value={buyTargetAmt}
                        onChange={(e) => setBuyTargetAmt(e.target.value)}
                      />
                    </label>
                    <div className="arena-field">
                      <span>票据种类</span>
                      <div className="arena-seg-track" role="radiogroup" aria-label="票据种类">
                        <button
                          type="button"
                          role="radio"
                          aria-checked={buyBillType === "AC01"}
                          className={`arena-seg-btn${buyBillType === "AC01" ? " is-active" : ""}`}
                          onClick={() => setBuyBillType("AC01")}
                        >
                          AC01 银承
                        </button>
                        <button
                          type="button"
                          role="radio"
                          aria-checked={buyBillType === "AC02"}
                          className={`arena-seg-btn${buyBillType === "AC02" ? " is-active" : ""}`}
                          onClick={() => setBuyBillType("AC02")}
                        >
                          AC02 商承
                        </button>
                      </div>
                    </div>
                  </>
                )}
              </div>

              <div className="arena-ticket-footer">
                <div className="arena-trial-inline mono">
                  <span>
                    {clickDirection === "TDD02"
                      ? selectedBill
                        ? `卖出标的 #${selectedBill.id} · ¥${formatAmount(selectedBill.faceAmount)}`
                        : "请先点选上方持票"
                      : `目标买入 ¥${formatAmount(buyTargetAmt)}`}
                  </span>
                </div>
                <button
                  type="button"
                  className="gt-btn-primary arena-submit-btn"
                  disabled={Boolean(busyKey) || (clickDirection === "TDD02" && !selectedBill)}
                  onClick={handleLaunch}
                >
                  发布点击挂单 (CES.028) →
                </button>
              </div>
            </>
          )}

          {arenaMode === "TT02" && (
            <>
              <div className="arena-field-row">
                <div className="arena-field">
                  <span>回购方向</span>
                  <div className="arena-seg-track" role="radiogroup" aria-label="回购方向">
                    <button
                      type="button"
                      role="radio"
                      aria-checked={anonDirection === "CRD02"}
                      className={`arena-seg-btn${anonDirection === "CRD02" ? " is-active" : ""}`}
                      onClick={() => setAnonDirection("CRD02")}
                    >
                      正回购
                    </button>
                    <button
                      type="button"
                      role="radio"
                      aria-checked={anonDirection === "CRD01"}
                      className={`arena-seg-btn${anonDirection === "CRD01" ? " is-active" : ""}`}
                      onClick={() => setAnonDirection("CRD01")}
                    >
                      逆回购
                    </button>
                  </div>
                </div>

                <FilterCombobox
                  id={`arena-anon-tenor-${side}`}
                  label="回购期限"
                  fieldClassName="arena-field w-select arena-mini-combobox"
                  includeEmpty={false}
                  value={anonTenorCode}
                  onChange={setAnonTenorCode}
                  options={TENOR_OPTIONS}
                />

                <label className="arena-field w-amount">
                  <span>回购金额 (CNY)</span>
                  <input
                    className="mono"
                    value={anonAmount}
                    onChange={(e) => setAnonAmount(e.target.value)}
                  />
                </label>

                <label className="arena-field w-rate">
                  <span>回购利率</span>
                  <div className="arena-input-affix">
                    <input
                      className="mono has-pct"
                      value={rate}
                      onChange={(e) => setRate(e.target.value)}
                    />
                    <span className="arena-input-suffix mono">{shortPct(rate)}</span>
                  </div>
                </label>
              </div>

              <div className="arena-ticket-footer">
                <div className="arena-trial-inline mono">
                  <span>
                    {anonDirection === "CRD02" ? "正回购（融入）" : "逆回购（融出）"} ·{" "}
                    {anonTenorCode} · ¥{formatAmount(anonAmount)}
                  </span>
                </div>
                <button
                  type="button"
                  className="gt-btn-primary arena-submit-btn"
                  disabled={Boolean(busyKey)}
                  onClick={handleLaunch}
                >
                  发送匿名挂单 (CES.033) →
                </button>
              </div>
            </>
          )}
        </div>
      </div>
    </section>
  );
}

/**
 * 转贴现双机构分屏交易实战台（方案 A：单行命令带 + 融合席位顶栏 + 紧凑表行票池 + 语义定宽工单）。
 */
export function TradeArenaWorkspace({
  participants,
  eligibleBills,
  quotes,
  clickQuotes,
  anonymousQuotes,
  businessDate,
  busyKey,
  postJson,
  onOpenBill,
  onOpenTraceCase,
  ledgerCount = 0,
  onSwitchToLedger,
  onOpenInquiry,
}) {
  const activeBranches = useMemo(
    () => (participants || []).filter((p) => p.participantCode),
    [participants],
  );

  const heldCountByBranch = useMemo(() => {
    const m = new Map();
    for (const b of eligibleBills || []) {
      const code = b.holderParticipantCode;
      if (code) m.set(code, (m.get(code) || 0) + 1);
    }
    return m;
  }, [eligibleBills]);

  const [leftBranch, setLeftBranch] = useState("");
  const [rightBranch, setRightBranch] = useState("");
  const [arenaMode, setArenaMode] = useState("BT01");
  const [manualArena, setManualArena] = useState(true);

  useEffect(() => {
    if (activeBranches.length === 0) return;
    const sorted = [...activeBranches].sort((a, b) => {
      const ca = heldCountByBranch.get(a.participantCode) || 0;
      const cb = heldCountByBranch.get(b.participantCode) || 0;
      if (cb !== ca) return cb - ca;
      return Number(Boolean(b.hasActiveTrader)) - Number(Boolean(a.hasActiveTrader));
    });
    if (!leftBranch || !activeBranches.some((b) => b.participantCode === leftBranch)) {
      setLeftBranch(sorted[0].participantCode);
    }
    if (!rightBranch || !activeBranches.some((b) => b.participantCode === rightBranch)) {
      const second = sorted.find((b) => b.participantCode !== (leftBranch || sorted[0].participantCode));
      setRightBranch(second ? second.participantCode : sorted[0].participantCode);
    }
  }, [activeBranches, heldCountByBranch, leftBranch, rightBranch]);

  const branchByCode = useMemo(() => {
    const m = new Map();
    for (const p of activeBranches) {
      m.set(p.participantCode, p);
    }
    return m;
  }, [activeBranches]);

  const leftInfo = branchByCode.get(leftBranch) || null;
  const rightInfo = branchByCode.get(rightBranch) || null;

  const leftBills = useMemo(
    () => (eligibleBills || []).filter((b) => b.holderParticipantCode === leftBranch),
    [eligibleBills, leftBranch],
  );
  const rightBills = useMemo(
    () => (eligibleBills || []).filter((b) => b.holderParticipantCode === rightBranch),
    [eligibleBills, rightBranch],
  );

  const openPairQuotes = useMemo(() => {
    return (quotes || []).filter((q) => {
      if (!["SENT", "RECEIVED"].includes(q.quoteStatus)) return false;
      const involvesPair =
        (q.sellerBranch === leftBranch && q.buyerBranch === rightBranch) ||
        (q.sellerBranch === rightBranch && q.buyerBranch === leftBranch);
      return involvesPair;
    });
  }, [quotes, leftBranch, rightBranch]);

  const expectedResponderOf = (q) => {
    if (q.lastSenderBranch && q.lastSenderBranch === q.buyerBranch && q.sellerBranch !== q.buyerBranch) {
      return q.sellerBranch;
    }
    return q.buyerBranch;
  };

  const leftInboxQuotes = openPairQuotes.filter((q) => expectedResponderOf(q) === leftBranch);
  const rightInboxQuotes = openPairQuotes.filter((q) => expectedResponderOf(q) === rightBranch);
  const leftSentQuotes = openPairQuotes.filter((q) => expectedResponderOf(q) === rightBranch);
  const rightSentQuotes = openPairQuotes.filter((q) => expectedResponderOf(q) === leftBranch);

  const openClickOrders = useMemo(
    () =>
      (clickQuotes || []).filter((cq) =>
        ["SENT", "RECEIVED", "PARTIALLY_FILLED"].includes(cq.quoteStatus),
      ),
    [clickQuotes],
  );
  const leftClickable = openClickOrders.filter((cq) => cq.initiatorBranch === rightBranch);
  const rightClickable = openClickOrders.filter((cq) => cq.initiatorBranch === leftBranch);

  const leftMatchedAnon = useMemo(
    () =>
      (anonymousQuotes || []).filter(
        (aq) =>
          ["MATCHED", "DS03"].includes(aq.quoteStatus) &&
          aq.initiatorBranch === leftBranch,
      ),
    [anonymousQuotes, leftBranch],
  );
  const rightMatchedAnon = useMemo(
    () =>
      (anonymousQuotes || []).filter(
        (aq) =>
          ["MATCHED", "DS03"].includes(aq.quoteStatus) &&
          aq.initiatorBranch === rightBranch,
      ),
    [anonymousQuotes, rightBranch],
  );

  const seatBranchOptions = useMemo(
    () =>
      activeBranches.map((b) => ({
        value: b.participantCode,
        primary: `${b.name}（持票 ${heldCountByBranch.get(b.participantCode) || 0}）`,
        secondary: `${b.participantCode} · 渠道 ${b.channelCode || "-"}`,
      })),
    [activeBranches, heldCountByBranch],
  );

  const handleArenaAction = async ({ endpoint, payload, feedSummary }) => {
    await postJson(endpoint, payload, feedSummary);
  };

  return (
    <div className="arena-root">
      {/* 单行紧凑命令带 */}
      <div className="arena-command-ribbon">
        <div className="arena-ribbon-left">
          {onSwitchToLedger && (
            <>
              <div className="trade-view-switcher-tabs" role="tablist" aria-label="转贴现工作台视角">
                <button
                  type="button"
                  role="tab"
                  aria-selected={true}
                  className="trade-view-tab is-active"
                >
                  双机构分屏交易台
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={false}
                  className="trade-view-tab"
                  onClick={onSwitchToLedger}
                >
                  完整台账与发单（{ledgerCount}）
                </button>
              </div>
              <span className="arena-ribbon-divider" aria-hidden="true" />
            </>
          )}

          <div className="arena-mode-pills" role="tablist" aria-label="双机构博弈业务模式">
            {ARENA_MODES.map((m) => (
              <button
                key={m.key}
                type="button"
                role="tab"
                aria-selected={arenaMode === m.key}
                className={`arena-mode-pill${arenaMode === m.key ? " is-active" : ""}`}
                onClick={() => setArenaMode(m.key)}
              >
                {m.label}
              </button>
            ))}
          </div>
        </div>

        <div className="arena-ribbon-right">
          <button
            type="button"
            className="arena-swap-btn"
            onClick={() => {
              setLeftBranch(rightBranch);
              setRightBranch(leftBranch);
            }}
          >
            ⇄ 互换席位
          </button>

          <label
            className="arena-manual-toggle"
            title="开启后，一侧发单会停留在对方收件箱，支持真实还盘改价与人工点击同意；关闭则由模拟器虚拟对手自动即时应答"
          >
            <input
              type="checkbox"
              checked={manualArena}
              onChange={(e) => setManualArena(e.target.checked)}
            />
            <span>人工双边博弈</span>
          </label>

          {onOpenInquiry && (
            <button type="button" className="gt-btn" onClick={onOpenInquiry}>
              意向询价
            </button>
          )}
        </div>
      </div>

      {/* 双栏实战主台（左右 1:1） */}
      <div className="arena-floor-grid">
        <InstitutionDesk
          side="left"
          branchCode={leftBranch}
          onBranchChange={setLeftBranch}
          seatBranchOptions={seatBranchOptions}
          otherBranchCode={rightBranch}
          branchInfo={leftInfo}
          otherBranchInfo={rightInfo}
          arenaMode={arenaMode}
          manualArena={manualArena}
          businessDate={businessDate}
          heldBills={leftBills}
          inboxQuotes={leftInboxQuotes}
          sentQuotes={leftSentQuotes}
          clickableQuotes={leftClickable}
          matchedAnonQuotes={leftMatchedAnon}
          busyKey={busyKey}
          onSendAction={handleArenaAction}
          onOpenBill={onOpenBill}
          onOpenTraceCase={onOpenTraceCase}
        />

        <InstitutionDesk
          side="right"
          branchCode={rightBranch}
          onBranchChange={setRightBranch}
          seatBranchOptions={seatBranchOptions}
          otherBranchCode={leftBranch}
          branchInfo={rightInfo}
          otherBranchInfo={leftInfo}
          arenaMode={arenaMode}
          manualArena={manualArena}
          businessDate={businessDate}
          heldBills={rightBills}
          inboxQuotes={rightInboxQuotes}
          sentQuotes={rightSentQuotes}
          clickableQuotes={rightClickable}
          matchedAnonQuotes={rightMatchedAnon}
          busyKey={busyKey}
          onSendAction={handleArenaAction}
          onOpenBill={onOpenBill}
          onOpenTraceCase={onOpenTraceCase}
        />
      </div>
    </div>
  );
}
