import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { parseResponsesParallel } from "../api/client";
import { BillPackageLink } from "../components/BillPackageLink";
import { FilterCombobox } from "../components/FilterCombobox";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { BillCirculationGraphModal } from "../components/BillCirculationGraph";
import { MessageTraceSwimlaneModal } from "../components/MessageTraceSwimlaneModal";
import { TradeArenaWorkspace } from "../components/TradeArenaWorkspace";
import { TradeFormulaAbacus } from "../components/TradeFormulaAbacus";
import { BILL_TYPE_LABELS } from "../constants/labels";
import { daysBetween } from "../utils/dates";
import { formatAmount } from "../utils/formatters";
import { formatSubrange } from "../utils/subrange";
import "../styles/tradeLegacy.css";
import {
  TRADE_SCOPE_LABELS,
  BUSI_TYPE_LABELS,
  DIRECTION_LABELS,
  TRADE_TYPE_LABELS,
  QUOTE_STATUS_LABELS,
  TENOR_CODE_OPTIONS,
  CREDIT_TYPE_OPTIONS,
  BT01_INQUIRY_TENOR_OPTIONS,
  ACTION_CARDS,
  toneForStatus,
  formatRatePercent,
  formatRateShort,
  addDaysStr,
  yuanToWan,
  renderSelectedBillMeta,
} from "./tradeTransfer/tradeTransferConstants";

export function TradeTransferPage({
  refreshTick = 0,
  onOpenBill,
  onOpenMessage,
  copyXml,
  downloadXml,
  showNotice,
}) {
  const [pageView, setPageView] = useState("arena");
  const [activeTab, setActiveTab] = useState("quotes");
  const [ledgerKeyword, setLedgerKeyword] = useState("");
  const [ledgerStatus, setLedgerStatus] = useState("");
  const [quotes, setQuotes] = useState([]);
  const [inquiries, setInquiries] = useState([]);
  const [clickQuotes, setClickQuotes] = useState([]);
  const [anonymousQuotes, setAnonymousQuotes] = useState([]);
  const [deals, setDeals] = useState([]);
  const [eligibleBills, setEligibleBills] = useState([]);
  const [participants, setParticipants] = useState([]);
  const [businessDate, setBusinessDate] = useState("");
  const [loading, setLoading] = useState(false);
  const [busyKey, setBusyKey] = useState(null);

  const [modalAction, setModalAction] = useState(null);
  const [formState, setFormState] = useState({});
  const [modalError, setModalError] = useState("");
  const [submitBillsQuote, setSubmitBillsQuote] = useState(null);
  const [submitBillsPkg, setSubmitBillsPkg] = useState("");

  const [modifyQuoteTarget, setModifyQuoteTarget] = useState(null);
  const [modifyQuoteForm, setModifyQuoteForm] = useState({});
  const [graphDealId, setGraphDealId] = useState(null);
  const [traceTarget, setTraceTarget] = useState(null);

  const [modifyInquiryTarget, setModifyInquiryTarget] = useState(null);
  const [modifyInquiryForm, setModifyInquiryForm] = useState({});

  const [clickRespondTarget, setClickRespondTarget] = useState(null);
  const [clickRespondForm, setClickRespondForm] = useState({
    responderBranch: "",
    billId: "",
    packageNo: "",
  });

  const [messageDetail, setMessageDetail] = useState(null);
  const [messageLoading, setMessageLoading] = useState(false);

  const metadataLoadedRef = useRef(false);
  const loadAbortRef = useRef(null);

  const loadAll = useCallback(
    async ({ silent = false, includeMeta = true } = {}) => {
      if (loadAbortRef.current) {
        loadAbortRef.current.abort();
      }
      const controller = new AbortController();
      loadAbortRef.current = controller;
      if (!silent) setLoading(true);
      try {
        const fetchMeta = includeMeta || !metadataLoadedRef.current;
        const requests = [
          fetch("/api/trades/quotes", { signal: controller.signal }),
          fetch("/api/trades/inquiries", { signal: controller.signal }),
          fetch("/api/trades/click-quotes", { signal: controller.signal }),
          fetch("/api/trades/anonymous-quotes", { signal: controller.signal }),
          fetch("/api/trades/deals", { signal: controller.signal }),
          fetch("/api/trades/eligible-bills", { signal: controller.signal }),
          fetchMeta
            ? fetch("/api/trades/participants", { signal: controller.signal })
            : Promise.resolve(null),
          fetchMeta
            ? fetch("/api/system/business-date", { signal: controller.signal })
            : Promise.resolve(null),
        ];
        const responses = await Promise.all(requests);
        const [qData, iData, cData, aData, dData, bData, pData, dtData] =
          await parseResponsesParallel(responses);
        if (controller.signal.aborted) return;
        // 并行解析后在同一同步块提交状态更新，确保 React 18 批处理为单次渲染
        if (qData !== null) setQuotes(qData);
        if (iData !== null) setInquiries(iData);
        if (cData !== null) setClickQuotes(cData);
        if (aData !== null) setAnonymousQuotes(aData);
        if (dData !== null) setDeals(dData);
        if (bData !== null) setEligibleBills(bData);
        if (pData !== null) {
          setParticipants(pData);
          metadataLoadedRef.current = true;
        }
        if (dtData !== null) {
          setBusinessDate(dtData.businessDate || "");
        }
      } catch (err) {
        if (err?.name === "AbortError") return;
        if (!silent) {
          showNotice?.(`加载转贴现交易台账失败：${err.message || "网络异常"}`);
        }
      } finally {
        if (!silent && !controller.signal.aborted) {
          setLoading(false);
        }
      }
    },
    [showNotice],
  );

  const activeParticipants = useMemo(() => {
    const withTrader = participants.filter((p) => p.hasActiveTrader);
    return withTrader.length > 0 ? withTrader : participants;
  }, [participants]);

  const pickActiveParticipant = useCallback(
    (excludeBranch, sameChannelAsBranch = null) => {
      const pool = activeParticipants;
      if (!pool.length) return excludeBranch === "200000001" ? "100000001" : "200000001";
      if (sameChannelAsBranch) {
        const ref = participants.find((p) => p.participantCode === sameChannelAsBranch);
        if (ref?.channelCode) {
          const sameCh = pool.find(
            (p) => p.channelCode === ref.channelCode && p.participantCode !== excludeBranch,
          );
          if (sameCh) return sameCh.participantCode;
          const exact = pool.find((p) => p.channelCode === ref.channelCode);
          if (exact) return exact.participantCode;
        }
      }
      const other = pool.find((p) => p.participantCode !== excludeBranch);
      return (other || pool[0]).participantCode;
    },
    [activeParticipants, participants],
  );

  const pickActiveTrader = useCallback(
    (branchCode) => {
      const target = participants.find((p) => p.participantCode === branchCode);
      if (target?.activeTraders?.length) return target.activeTraders[0];
      const fallback = activeParticipants.find((p) => p.activeTraders?.length);
      return fallback?.activeTraders?.[0] || "TRADER2";
    },
    [activeParticipants, participants],
  );

  const initialLoadedRef = useRef(false);
  useEffect(() => {
    const isInitial = !initialLoadedRef.current;
    initialLoadedRef.current = true;
    loadAll({ silent: !isInitial, includeMeta: isInitial });
  }, [loadAll, refreshTick]);

  useEffect(
    () => () => {
      loadAbortRef.current?.abort();
    },
    [],
  );

  const anyModalOpen = Boolean(
    modalAction || submitBillsQuote || modifyQuoteTarget || modifyInquiryTarget || clickRespondTarget,
  );

  useEffect(() => {
    if (!anyModalOpen) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        if (
          document.querySelector(
            '[data-popup-layer="true"], .dp-popover, [role="listbox"]',
          )
        ) {
          return;
        }
        event.preventDefault();
        event.stopPropagation();
        if (!busyKey) {
          setModalAction(null);
          setSubmitBillsQuote(null);
          setModifyQuoteTarget(null);
          setModifyInquiryTarget(null);
          setClickRespondTarget(null);
        }
      }
    };
    document.addEventListener("keydown", handleKeyDown, true);
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", handleKeyDown, true);
      document.body.style.overflow = previousOverflow;
    };
  }, [anyModalOpen, busyKey]);

  const billOptions = useMemo(
    () =>
      eligibleBills.map((bill) => ({
        value: String(bill.id),
        primary: `¥${formatAmount(bill.faceAmount)} · ${bill.billType || "电票"} · 持票 ${bill.holderParticipantCode}`,
        secondary: `${bill.packageNo} · 区间 ${formatSubrange(bill.subrange)}${
          bill.dueDate ? ` · 到期 ${bill.dueDate}` : ""
        }`,
      })),
    [eligibleBills],
  );

  const selectedModalBill = useMemo(
    () =>
      eligibleBills.find((item) => String(item.id) === String(formState.billId ?? "")) ??
      null,
    [eligibleBills, formState.billId],
  );

  const selectedSubmitBill = useMemo(
    () =>
      eligibleBills.find((item) => String(item.id) === String(submitBillsPkg ?? "")) ??
      null,
    [eligibleBills, submitBillsPkg],
  );

  const selectedClickRespondBill = useMemo(
    () =>
      eligibleBills.find((item) => String(item.id) === String(clickRespondForm.billId ?? "")) ??
      null,
    [eligibleBills, clickRespondForm.billId],
  );

  const dialoguePreview = useMemo(() => {
    if (!modalAction || !["CES001", "CES004", "CES007"].includes(modalAction.key)) return null;
    if (!selectedModalBill) return null;
    const face = Number(selectedModalBill.faceAmount || 0);
    const rate1 = Number(formState.tradeRate || 0);
    const rate2 = Number(formState.secondTradeRate || formState.tradeRate || 0);
    if (!Number.isFinite(face) || face <= 0 || !Number.isFinite(rate1)) return null;
    const effectiveSetDate =
      formState.settlementSpeed === "CS01" ? addDaysStr(businessDate, 1) : businessDate;
    const remToMat = daysBetween(effectiveSetDate, selectedModalBill.dueDate) ?? 30;
    const speedTag = formState.settlementSpeed === "CS01" ? "T+1" : "T+0";
    if (modalAction.key === "CES001") {
      const payInt = Number(((face * rate1 * remToMat) / 360).toFixed(2));
      const setAmt = Number((face - payInt).toFixed(2));
      const yieldRate = setAmt > 0 ? ((face / setAmt - 1) * 360) / remToMat : rate1;
      return {
        label: `${speedTag} · 剩余期限 ${remToMat} 天`,
        principal: face,
        rate: rate1,
        days: remToMat,
        payInt,
        setAmt,
        setAmt2: null,
        yieldRate,
      };
    }
    const repoDays = Math.max(1, Number(formState.tenorDays || 7));
    if (modalAction.key === "CES004") {
      const buyAmt = Number(formState.buyAmount || face);
      const payInt = Number(((buyAmt * rate1 * repoDays) / 360).toFixed(2));
      const setAmt = Number((buyAmt - payInt).toFixed(2));
      const setAmt2 = Number(buyAmt.toFixed(2));
      const yieldRate = setAmt > 0 ? ((setAmt2 / setAmt - 1) * 360) / repoDays : rate1;
      return {
        label: `${speedTag} · 回购期限 ${repoDays} 天`,
        principal: buyAmt,
        rate: rate1,
        days: repoDays,
        payInt,
        setAmt,
        setAmt2,
        yieldRate,
      };
    }
    const t1 = remToMat;
    const t2 = Math.max(1, remToMat - repoDays);
    const payInt = Number(((face * rate1 * t1) / 360).toFixed(2));
    const setAmt = Number((face - payInt).toFixed(2));
    const payInt2 = Number(((face * rate2 * t2) / 360).toFixed(2));
    const setAmt2 = Number((face - payInt2).toFixed(2));
    const yieldRate = setAmt > 0 ? ((setAmt2 / setAmt - 1) * 360) / repoDays : rate1;
    return {
      label: `${speedTag} · 首期 ${t1} 天 / 到期 ${t2} 天`,
      principal: face,
      rate: rate1,
      days: t1,
      payInt,
      setAmt,
      setAmt2,
      yieldRate,
    };
  }, [modalAction, selectedModalBill, formState, businessDate]);

  const modalValidation = useMemo(() => {
    if (!modalAction) return { blocked: false, hint: "" };
    if (["CES001", "CES004", "CES007"].includes(modalAction.key)) {
      if (!formState.packageNo) {
        return { blocked: true, hint: "请先选择可流通的标的票据包" };
      }
      const cp = String(formState.counterpartyBranch ?? "").trim();
      if (!cp) {
        return { blocked: true, hint: "请填写 9 位交易对手机构代码" };
      }
      if (selectedModalBill?.holderParticipantCode && cp === selectedModalBill.holderParticipantCode) {
        return { blocked: true, hint: "交易对手不能与当前持票机构相同（不允许自交易）" };
      }
      const rateNum = Number(formState.tradeRate);
      if (!String(formState.tradeRate ?? "").trim() || !Number.isFinite(rateNum) || rateNum <= 0 || rateNum >= 1) {
        return { blocked: true, hint: "请填写有效的交易/回购年利率（0–1 小数，如 0.022000）" };
      }
      if (modalAction.key === "CES004") {
        if (!String(formState.buyAmount ?? "").trim()) {
          return { blocked: true, hint: "请填写回购金额" };
        }
        if (formState.selectType === "CSM02" && !String(formState.packSeq ?? "").trim()) {
          return { blocked: true, hint: "票据包模式须填写票据包编号（PackSeq）" };
        }
      }
      if (["CES004", "CES007"].includes(modalAction.key)) {
        if (!String(formState.tenorDays ?? "").trim()) {
          return { blocked: true, hint: "请填写回购期限（天）" };
        }
      }
      if (modalAction.key === "CES007" && !String(formState.secondTradeRate ?? "").trim()) {
        return { blocked: true, hint: "请填写到期交易利率" };
      }
      return {
        blocked: false,
        hint: "按 CPES V1.4 上行规范组装对话报价报文并走统一入站流水线处理",
      };
    }
    if (modalAction.key === "INQUIRY") {
      if (!String(formState.buyAmount ?? "").trim()) {
        return { blocked: true, hint: "请填写票据总额/回购金额" };
      }
      if (formState.sendRange === "0" && !String(formState.sendUsers ?? "").trim()) {
        return { blocked: true, hint: "指定发送范围（SendRange=0）须填写目标交易员列表" };
      }
      if (
        formState.businessType === "BT02" &&
        formState.selectType === "CSM02" &&
        !String(formState.packSeq ?? "").trim()
      ) {
        return { blocked: true, hint: "票据包模式须填写票据包编号（PackSeq）" };
      }
      if (!String(formState.tradeRate ?? "").trim()) {
        return { blocked: true, hint: "请填写交易/回购利率" };
      }
      if (formState.businessType === "BT03" && !String(formState.secondTradeRate ?? "").trim()) {
        return { blocked: true, hint: "买断式回购询价请填写到期交易利率" };
      }
      return {
        blocked: false,
        hint: "意向询价不锁定票据；发送后可在台账点击「修改」或「撤销 (CES.019)」",
      };
    }
    if (modalAction.key === "CES028") {
      if (formState.tradeDirection === "TDD02" && !formState.packageNo) {
        return { blocked: true, hint: "卖出点击报价（TDD02）须先选择标的票据包" };
      }
      if (formState.tradeDirection === "TDD01" && !String(formState.buyAmount ?? "").trim()) {
        return { blocked: true, hint: "买入点击报价（TDD01）须填写目标买入总额" };
      }
      if (
        (formState.tradeScope === "TS01" || formState.tradeScope === "TS03") &&
        formState.settlementMode !== "ST01"
      ) {
        return { blocked: true, hint: "全市场/外部点击成交（TS01/TS03）仅允许 ST01 票款对付（DVP）" };
      }
      return {
        blocked: false,
        hint: formState.autoRespond
          ? "已开启对手方自动应答，提交后将自动进入成交链路"
          : "挂单后可在台账点击「点击应答 (CES.030)」或「撤销 (CES.031)」",
      };
    }
    if (modalAction.key === "CES033") {
      if (!String(formState.buyAmount ?? "").trim()) {
        return { blocked: true, hint: "请填写回购金额" };
      }
      if (!String(formState.tradeRate ?? "").trim()) {
        return { blocked: true, hint: "请填写回购利率" };
      }
      return {
        blocked: false,
        hint: formState.autoMatch
          ? "优先与订单簿反向挂单撮合，无对手时自动撮合下发 CES.034"
          : "仅挂单进入匿名订单簿等待真实反向报价撮合或 CES.036 撤销",
      };
    }
    return { blocked: false, hint: "确认关键要素无误后即可发送" };
  }, [modalAction, formState, selectedModalBill]);

  const activeInquiryCode =
    modalAction?.key === "INQUIRY"
      ? formState.businessType === "BT02"
        ? "CES.015.002"
        : formState.businessType === "BT03"
          ? "CES.017.002"
          : "CES.013.002"
      : modalAction?.code;

  const matchLedgerRow = useCallback(
    (fields, statusValue) => {
      if (ledgerStatus && String(statusValue ?? "") !== ledgerStatus) {
        return false;
      }
      const kw = ledgerKeyword.trim().toLowerCase();
      if (!kw) return true;
      return fields.some((field) =>
        String(field ?? "").toLowerCase().includes(kw),
      );
    },
    [ledgerKeyword, ledgerStatus],
  );

  const filteredQuotes = useMemo(
    () =>
      quotes.filter((r) =>
        matchLedgerRow(
          [r.quoteId, r.dealId, r.packageNo, r.sellerBranch, r.buyerBranch, r.businessType],
          r.quoteStatus,
        ),
      ),
    [matchLedgerRow, quotes],
  );
  const filteredInquiries = useMemo(
    () =>
      inquiries.filter((r) =>
        matchLedgerRow(
          [r.reqId, r.initiatorBranch, r.packageNo, r.businessType],
          r.inquiryStatus,
        ),
      ),
    [inquiries, matchLedgerRow],
  );
  const filteredClickQuotes = useMemo(
    () =>
      clickQuotes.filter((r) =>
        matchLedgerRow(
          [r.quoteId, r.initiatorBranch, r.packageNo, r.businessType],
          r.quoteStatus,
        ),
      ),
    [clickQuotes, matchLedgerRow],
  );
  const filteredAnonymousQuotes = useMemo(
    () =>
      anonymousQuotes.filter((r) =>
        matchLedgerRow(
          [r.quoteId, r.initiatorBranch, r.matchedBranch, r.packageNo, r.dealId],
          r.quoteStatus,
        ),
      ),
    [anonymousQuotes, matchLedgerRow],
  );
  const filteredDeals = useMemo(
    () =>
      deals.filter((r) =>
        matchLedgerRow(
          [r.dealId, r.quoteId, r.packageNo, r.sellerBranch, r.buyerBranch, r.businessType],
          r.dealStatus,
        ),
      ),
    [deals, matchLedgerRow],
  );

  const openMessageDrawer = async (messageInstanceId) => {
    if (!messageInstanceId) return;
    setMessageLoading(true);
    try {
      const res = await fetch(`/api/messages/${messageInstanceId}`);
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      setMessageDetail(await res.json());
    } catch (err) {
      showNotice?.(`读取报文详情失败：${err.message}`);
    } finally {
      setMessageLoading(false);
    }
  };

  const openActionModal = (card) => {
    const firstBill = eligibleBills[0];
    const defaultInitiator =
      firstBill?.holderParticipantCode ||
      activeParticipants[0]?.participantCode ||
      "100000001";
    const defaultCounterparty = pickActiveParticipant(defaultInitiator);
    const defaultAmount =
      card.key === "INQUIRY"
        ? firstBill?.faceAmount
          ? yuanToWan(firstBill.faceAmount)
          : "10.00"
        : firstBill?.faceAmount
          ? String(firstBill.faceAmount)
          : "100000.00";
    setModalAction(card);
    setFormState({
      businessType: card.busiType || "BT01",
      tradeDirection:
        card.key === "CES028"
          ? "TDD02"
          : card.busiType === "BT01"
            ? "TDD02"
            : "CRD02",
      billId: firstBill?.id != null ? String(firstBill.id) : "",
      packageNo: firstBill?.packageNo || "",
      counterpartyBranch: defaultCounterparty,
      initiatorBranch: defaultInitiator,
      buyAmount: defaultAmount,
      tenorDays: "7",
      tenorCode: "TM007",
      minTenorCode: card.busiType === "BT01" ? "TM000" : "TM001",
      maxTenorCode: card.busiType === "BT01" ? "TM360" : "TM007",
      tradeRate: "0.022000",
      secondTradeRate: "0.021000",
      settlementMode: card.key === "CES028" ? "ST01" : "ST02",
      settlementSpeed: "CS00",
      tradeScope: "TS03",
      minimumBillAmount: "1.00",
      sendRange: "1",
      sendUsers: pickActiveTrader(defaultCounterparty),
      billType: firstBill?.billType || "AC01",
      acceptType: "202",
      acceptingBranchType: "202",
      selectType: "CSM01",
      packSeq: "",
      partialDeal: false,
      sameParticipant: false,
      autoRespond: true,
      autoMatch: true,
      notes: "",
    });
  };

  const handleBillSelect = (selectedId) => {
    const bill = eligibleBills.find((item) => String(item.id) === String(selectedId));
    const isInquiry = modalAction?.key === "INQUIRY";
    setFormState((prev) => {
      const nextCounterparty =
        bill?.holderParticipantCode &&
        prev.counterpartyBranch === bill.holderParticipantCode
          ? pickActiveParticipant(bill.holderParticipantCode)
          : prev.counterpartyBranch;
      return {
        ...prev,
        billId: selectedId,
        packageNo: bill?.packageNo || "",
        counterpartyBranch: nextCounterparty,
        buyAmount: bill?.faceAmount
          ? isInquiry
            ? yuanToWan(bill.faceAmount)
            : String(bill.faceAmount)
          : prev.buyAmount,
        billType: bill?.billType || prev.billType,
      };
    });
  };

  useEffect(() => {
    setModalError("");
  }, [modalAction, modifyQuoteTarget, modifyInquiryTarget, clickRespondTarget, submitBillsQuote]);

  const postJson = async (url, payload, successHint) => {
    setBusyKey(url);
    setModalError("");
    try {
      const res = await fetch(url, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload ?? {}),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        throw new Error(data.message || data.error || `HTTP ${res.status}`);
      }
      const desc = data.detail || data.resultMessage || data.status || data.businessStatus || data.message || successHint;
      showNotice?.(`${successHint}：${desc}`);
      setModalAction(null);
      setSubmitBillsQuote(null);
      setModifyQuoteTarget(null);
      setModifyInquiryTarget(null);
      setClickRespondTarget(null);
      setModalError("");
      await loadAll();
    } catch (err) {
      const msg = `操作失败：${err.message}`;
      setModalError(msg);
      showNotice?.(msg);
    } finally {
      setBusyKey(null);
    }
  };

  const handleSubmitModal = async (event) => {
    event.preventDefault();
    if (!modalAction) return;
    if (["CES001", "CES004", "CES007"].includes(modalAction.key)) {
      await postJson(
        "/api/trades/dialogue/initiate",
        {
          businessType: modalAction.busiType,
          billId: formState.billId ? Number(formState.billId) : null,
          packageNo: formState.packageNo,
          counterpartyBranch: formState.counterpartyBranch,
          buyAmount: formState.buyAmount,
          tenorDays: Number(formState.tenorDays || 7),
          tradeRate: formState.tradeRate,
          secondTradeRate: formState.secondTradeRate,
          settlementMode: formState.settlementMode,
          settlementSpeed: formState.settlementSpeed,
          partialDeal: formState.partialDeal,
          selectType: formState.selectType,
          packSeq: formState.packSeq,
        },
        `${modalAction.title}已提交`,
      );
      setActiveTab("quotes");
    } else if (modalAction.key === "INQUIRY") {
      await postJson(
        "/api/trades/inquiries/initiate",
        {
          businessType: formState.businessType,
          tradeDirection: formState.tradeDirection,
          billId: formState.billId ? Number(formState.billId) : null,
          packageNo: formState.packageNo,
          amount: formState.buyAmount,
          tradeRate: formState.tradeRate,
          secondTradeRate: formState.secondTradeRate,
          sendRange: formState.sendRange,
          sendUsers: formState.sendRange === "0" ? formState.sendUsers : null,
          billType: formState.billType,
          minTenorCode: formState.minTenorCode,
          maxTenorCode: formState.maxTenorCode,
          selectType: formState.selectType,
          packSeq: formState.packSeq,
          notes: formState.notes,
        },
        "意向询价已提交",
      );
      setActiveTab("inquiries");
    } else if (modalAction.key === "CES028") {
      await postJson(
        "/api/trades/click-quotes/initiate",
        {
          tradeDirection: formState.tradeDirection,
          billId:
            formState.tradeDirection === "TDD02" && formState.billId
              ? Number(formState.billId)
              : null,
          packageNo: formState.tradeDirection === "TDD02" ? formState.packageNo : null,
          billType: formState.tradeDirection === "TDD01" ? formState.billType : null,
          sumAmount: formState.buyAmount,
          tradeRate: formState.tradeRate,
          settlementMode: formState.settlementMode,
          settlementSpeed: formState.settlementSpeed,
          tradeScope: formState.tradeScope,
          partialDeal: formState.partialDeal,
          minimumBillAmount:
            formState.tradeDirection === "TDD01" ? formState.minimumBillAmount : null,
          sameParticipant: formState.sameParticipant,
          autoRespond: formState.autoRespond,
          initiatorBranch: formState.initiatorBranch,
        },
        "转贴现点击成交报价已提交",
      );
      setActiveTab("click");
    } else if (modalAction.key === "CES033") {
      const matchedTenor = TENOR_CODE_OPTIONS.find((item) => item.value === formState.tenorCode);
      await postJson(
        "/api/trades/anonymous-quotes/initiate",
        {
          initiatorBranch: formState.initiatorBranch,
          tradeDirection: formState.tradeDirection,
          buyAmount: formState.buyAmount,
          tenorCode: formState.tenorCode,
          tenorDays: matchedTenor ? matchedTenor.days : Number(formState.tenorDays || 7),
          tradeRate: formState.tradeRate,
          billType: formState.billType,
          acceptType: formState.acceptType,
          acceptingBranchType: formState.acceptingBranchType,
          settlementSpeed: "CS00",
          autoMatch: formState.autoMatch,
          sameParticipant: formState.sameParticipant,
        },
        "质押式回购匿名点击报价已提交",
      );
      setActiveTab("anonymous");
    }
  };

  return (
    <div className="trade-console-page">
      {pageView === "arena" ? (
        <TradeArenaWorkspace
          participants={participants}
          eligibleBills={eligibleBills}
          quotes={quotes}
          clickQuotes={clickQuotes}
          anonymousQuotes={anonymousQuotes}
          businessDate={businessDate}
          busyKey={busyKey}
          postJson={postJson}
          onOpenBill={onOpenBill}
          onOpenTraceCase={(caseId) =>
            setTraceTarget({ businessCaseId: caseId, messageInstanceId: null })
          }
          ledgerCount={quotes.length + clickQuotes.length + anonymousQuotes.length}
          onSwitchToLedger={() => setPageView("ledger")}
          onOpenInquiry={() => openActionModal(ACTION_CARDS[3])}
        />
      ) : (
        <>
          <div className="trade-view-switcher-bar">
            <div className="trade-view-switcher-left">
              <div className="trade-view-switcher-tabs" role="tablist" aria-label="转贴现工作台视角">
                <button
                  type="button"
                  role="tab"
                  aria-selected={false}
                  className="trade-view-tab"
                  onClick={() => setPageView("arena")}
                >
                  双机构分屏交易台
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={true}
                  className="trade-view-tab is-active"
                >
                  完整台账与发单（{quotes.length + clickQuotes.length + anonymousQuotes.length}）
                </button>
              </div>
              <span className="trade-view-summary">
                候选可流通电票 <b>{eligibleBills.length}</b> 张 · 成交单 <b>{deals.length}</b> 笔
              </span>
            </div>
          </div>

          <section className="panel trade-launch-panel" data-guide="trade-transfer-actions">
        <div className="panel-head-inline">
          <div>
            <h2>发起转贴现 / 回购交易报文</h2>
            <p className="panel-subtitle">
              覆盖转贴现（BT01）、质押式回购（BT02）与买断式回购（BT03）全套交易报文；当前候选可流通电票{" "}
              <strong>{eligibleBills.length}</strong> 张
            </p>
          </div>
          <span className="pill-badge">6 个交易入口</span>
        </div>

        <div className="trade-action-grid">
          {ACTION_CARDS.map((card) => (
            <button
              key={card.key}
              type="button"
              className="trade-action-card"
              onClick={() => openActionModal(card)}
            >
              <div className="trade-action-card-top">
                <span className="mono trade-action-code">{card.code}</span>
                <span className="trade-action-badge">{card.badge}</span>
              </div>
              <strong>{card.title}</strong>
              <p>{card.description}</p>
              <span className="trade-action-cta">点击填写并发送 →</span>
            </button>
          ))}
        </div>
      </section>

      <section className="panel trade-ledger-panel">
        <div className="trade-tab-bar" role="tablist" aria-label="转贴现台账分类">
          {[
            ["quotes", `对话报价 (${quotes.length})`],
            ["inquiries", `意向询价 (${inquiries.length})`],
            ["click", `点击成交 (${clickQuotes.length})`],
            ["anonymous", `匿名点击 (${anonymousQuotes.length})`],
            ["deals", `成交单 (${deals.length})`],
          ].map(([key, label]) => (
            <button
              key={key}
              type="button"
              role="tab"
              aria-selected={activeTab === key}
              className={activeTab === key ? "trade-tab active" : "trade-tab"}
              onClick={() => {
                setActiveTab(key);
                setLedgerStatus("");
              }}
            >
              {label}
            </button>
          ))}
        </div>

        <div className="message-filter-bar trade-filter-bar">
          <label className="filter-field" htmlFor="trade-ledger-keyword">
            <span>搜索单号 / 票据包号 / 机构</span>
            <input
              id="trade-ledger-keyword"
              className="mono"
              value={ledgerKeyword}
              onChange={(e) => setLedgerKeyword(e.target.value)}
              placeholder="报价单号、成交单号、30 位包号或 9 位机构码"
              autoComplete="off"
            />
          </label>
          <FilterCombobox
            id="trade-ledger-status"
            label="台账状态"
            value={ledgerStatus}
            onChange={setLedgerStatus}
            emptyLabel="全部状态"
            options={Object.entries(QUOTE_STATUS_LABELS).map(([code, label]) => ({
              value: code,
              primary: label,
              secondary: code,
            }))}
          />
          {(ledgerKeyword || ledgerStatus) && (
            <div className="filter-bar-actions">
              <button
                type="button"
                className="ghost"
                onClick={() => {
                  setLedgerKeyword("");
                  setLedgerStatus("");
                }}
              >
                清空筛选
              </button>
            </div>
          )}
        </div>

        {loading && quotes.length === 0 ? (
          <p className="empty">正在加载票据交易台账...</p>
        ) : null}

        {activeTab === "quotes" && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>报价单 / 业务类型</th>
                  <th>卖方/正回购 → 买方/逆回购</th>
                  <th>票面 / 回购金额</th>
                  <th>利率 / 结算日</th>
                  <th>状态</th>
                  <th>成交单号</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {filteredQuotes.length === 0 ? (
                  <tr>
                    <td colSpan={7} className="empty">
                      {quotes.length === 0
                        ? "暂无对话报价记录，可点击上方卡片发起 CES.001 / CES.004 / CES.007"
                        : "当前筛选条件下没有匹配的对话报价"}
                    </td>
                  </tr>
                ) : (
                  filteredQuotes.map((row) => (
                    <tr key={row.id}>
                      <td>
                        <div className="mono">{row.quoteId}</div>
                        <div className="trade-cell-tags">
                          <span className="trade-type-chip">
                            {BUSI_TYPE_LABELS[row.businessType] ?? row.businessType}
                          </span>
                          <span className="trade-dir-chip">
                            {DIRECTION_LABELS[row.tradeDirection] ?? row.tradeDirection}
                          </span>
                        </div>
                        {row.packageNo && (
                          <div className="trade-cell-sub">
                            {onOpenBill ? (
                              <BillPackageLink
                                packageNo={row.packageNo}
                                subrange={row.subrange}
                                onOpenBill={onOpenBill}
                              />
                            ) : (
                              <span className="mono">{row.packageNo}</span>
                            )}
                          </div>
                        )}
                      </td>
                      <td className="mono">
                        <div>{row.sellerBranch || "-"}</div>
                        <div className="trade-cell-muted">→ {row.buyerBranch || "-"}</div>
                      </td>
                      <td className="mono">
                        <div>{formatAmount(row.sumAmount)}</div>
                        {row.buyAmount ? (
                          <div className="trade-cell-muted">回购 {formatAmount(row.buyAmount)}</div>
                        ) : null}
                      </td>
                      <td className="mono" title={String(row.tradeRate ?? "")}>
                        <div>
                          {formatRateShort(row.tradeRate)}
                          {row.secondTradeRate ? ` / ${formatRateShort(row.secondTradeRate)}` : ""}
                        </div>
                        <div className="trade-cell-muted">
                          {row.settlementDate || "-"}
                          {row.secondSettlementDate ? ` → ${row.secondSettlementDate}` : ""}
                        </div>
                      </td>
                      <td>
                        <span className={`pill ${toneForStatus(row.quoteStatus)}`}>
                          {QUOTE_STATUS_LABELS[row.quoteStatus] ?? row.quoteStatus}
                        </span>
                      </td>
                      <td className="mono">{row.dealId || "-"}</td>
                      <td>
                        <div className="operation-group compact-actions trade-row-actions">
                          {["SENT", "RECEIVED"].includes(row.quoteStatus) && (
                            <>
                              <button
                                type="button"
                                className="ghost"
                                disabled={Boolean(busyKey)}
                                onClick={() =>
                                  postJson(
                                    `/api/trades/dialogue/${encodeURIComponent(row.quoteId)}/respond`,
                                    { accepted: true },
                                    "已发送 CES.011 同意成交",
                                  )
                                }
                              >
                                同意成交
                              </button>
                              <button
                                type="button"
                                className="ghost"
                                disabled={Boolean(busyKey)}
                                onClick={() => {
                                  const nextIsBuyer = Boolean(
                                    row.lastSenderBranch &&
                                      row.lastSenderBranch === row.sellerBranch &&
                                      row.sellerBranch !== row.buyerBranch,
                                  );
                                  setModifyQuoteTarget(row);
                                  setModifyQuoteForm({
                                    tradeRate: String(row.tradeRate ?? "0.020000"),
                                    secondTradeRate: String(
                                      row.secondTradeRate ?? row.tradeRate ?? "0.020000",
                                    ),
                                    buyAmount: row.buyAmount ? String(row.buyAmount) : "",
                                    tenorDays: String(row.tenorDays ?? 7),
                                    settlementMode: row.settlementMode || "ST02",
                                    senderIsBuyer: nextIsBuyer,
                                  });
                                }}
                              >
                                修改报价
                              </button>
                              <button
                                type="button"
                                className="ghost danger-action"
                                disabled={Boolean(busyKey)}
                                onClick={() =>
                                  postJson(
                                    `/api/trades/dialogue/${encodeURIComponent(row.quoteId)}/respond`,
                                    { accepted: false },
                                    "已发送 CES.011 终止报价",
                                  )
                                }
                              >
                                终止
                              </button>
                            </>
                          )}
                          <button
                            type="button"
                            className="ghost"
                            onClick={() => openMessageDrawer(row.applicationMessageInstanceId)}
                          >
                            看报文
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}

        {activeTab === "inquiries" && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>询价单号</th>
                  <th>业务类型</th>
                  <th>方向</th>
                  <th>发起机构</th>
                  <th>金额 / 回购金额（万元）</th>
                  <th>利率</th>
                  <th>修改次数</th>
                  <th>状态</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {filteredInquiries.length === 0 ? (
                  <tr>
                    <td colSpan={9} className="empty">
                      {inquiries.length === 0
                        ? "暂无意向询价记录，可点击上方「意向询价」卡片发起 CES.013 / CES.015 / CES.017"
                        : "当前筛选条件下没有匹配的意向询价"}
                    </td>
                  </tr>
                ) : (
                  filteredInquiries.map((row) => (
                    <tr key={row.id}>
                      <td className="mono">{row.reqId}</td>
                      <td>
                        <span className="trade-type-chip">
                          {BUSI_TYPE_LABELS[row.businessType] ?? row.businessType}
                        </span>
                      </td>
                      <td>{DIRECTION_LABELS[row.tradeDirection] ?? row.tradeDirection}</td>
                      <td className="mono">{row.initiatorBranch}</td>
                      <td className="mono">
                        {formatAmount(row.buyAmount ?? row.sumAmount)}
                      </td>
                      <td className="mono" title={String(row.tradeRate ?? "")}>
                        {formatRateShort(row.tradeRate)}
                        {row.secondTradeRate ? ` / ${formatRateShort(row.secondTradeRate)}` : ""}
                      </td>
                      <td className="mono">{row.modificationCount ?? 0}</td>
                      <td>
                        <span className={`pill ${toneForStatus(row.inquiryStatus)}`}>
                          {QUOTE_STATUS_LABELS[row.inquiryStatus] ?? row.inquiryStatus}
                        </span>
                      </td>
                      <td>
                        <div className="operation-group compact-actions trade-row-actions">
                          {row.inquiryStatus === "SENT" && (
                            <>
                              <button
                                type="button"
                                className="ghost"
                                disabled={Boolean(busyKey)}
                                onClick={() => {
                                  setModifyInquiryTarget(row);
                                  setModifyInquiryForm({
                                    amount: String(row.buyAmount ?? row.sumAmount ?? ""),
                                    tradeRate: String(row.tradeRate ?? "0.020000"),
                                    secondTradeRate: String(
                                      row.secondTradeRate ?? row.tradeRate ?? "0.020000",
                                    ),
                                    notes: row.notes || "",
                                  });
                                }}
                              >
                                修改
                              </button>
                              <button
                                type="button"
                                className="ghost danger-action"
                                disabled={Boolean(busyKey)}
                                onClick={() =>
                                  postJson(
                                    `/api/trades/inquiries/${encodeURIComponent(row.reqId)}/cancel`,
                                    { notes: "前端撤销意向询价" },
                                    "已发送 CES.019 撤销意向询价",
                                  )
                                }
                              >
                                撤销 (CES.019)
                              </button>
                            </>
                          )}
                          <button
                            type="button"
                            className="ghost"
                            onClick={() => openMessageDrawer(row.applicationMessageInstanceId)}
                          >
                            看报文
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}

        {activeTab === "click" && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>点击报价号</th>
                  <th>方向</th>
                  <th>发起机构</th>
                  <th>总额</th>
                  <th>已成交 / 剩余</th>
                  <th>利率</th>
                  <th>部分成交</th>
                  <th>状态</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {filteredClickQuotes.length === 0 ? (
                  <tr>
                    <td colSpan={9} className="empty">
                      {clickQuotes.length === 0
                        ? "暂无转贴现点击成交报价记录"
                        : "当前筛选条件下没有匹配的点击成交报价"}
                    </td>
                  </tr>
                ) : (
                  filteredClickQuotes.map((row) => (
                    <tr key={row.id}>
                      <td className="mono">{row.quoteId}</td>
                      <td>{DIRECTION_LABELS[row.tradeDirection] ?? row.tradeDirection}</td>
                      <td className="mono">{row.initiatorBranch}</td>
                      <td className="mono">{formatAmount(row.sumAmount)}</td>
                      <td className="mono">
                        {formatAmount(row.filledAmount)} / {formatAmount(row.remainingAmount)}
                      </td>
                      <td className="mono" title={String(row.tradeRate ?? "")}>
                        {formatRateShort(row.tradeRate)}
                      </td>
                      <td>{row.partialDeal === "1" ? "允许" : "不允许"}</td>
                      <td>
                        <span className={`pill ${toneForStatus(row.quoteStatus)}`}>
                          {QUOTE_STATUS_LABELS[row.quoteStatus] ?? row.quoteStatus}
                        </span>
                      </td>
                      <td>
                        <div className="operation-group compact-actions trade-row-actions">
                          {["SENT", "PARTIALLY_FILLED"].includes(row.quoteStatus) && (
                            <>
                              <button
                                type="button"
                                className="ghost"
                                disabled={Boolean(busyKey)}
                                onClick={() => {
                                  if (row.tradeDirection === "TDD02") {
                                    const defaultResponder =
                                      row.tradeScope === "TS02"
                                        ? pickActiveParticipant(null, row.initiatorBranch)
                                        : pickActiveParticipant(row.initiatorBranch);
                                    setClickRespondTarget(row);
                                    setClickRespondForm({
                                      responderBranch: defaultResponder,
                                      billId: "",
                                      packageNo: "",
                                    });
                                  } else {
                                    const firstBill = eligibleBills[0];
                                    setClickRespondTarget(row);
                                    setClickRespondForm({
                                      responderBranch:
                                        firstBill?.holderParticipantCode ||
                                        pickActiveParticipant(row.initiatorBranch),
                                      billId: firstBill?.id != null ? String(firstBill.id) : "",
                                      packageNo: firstBill?.packageNo || "",
                                    });
                                  }
                                }}
                              >
                                点击应答 (CES.030)
                              </button>
                              <button
                                type="button"
                                className="ghost danger-action"
                                disabled={Boolean(busyKey)}
                                onClick={() =>
                                  postJson(
                                    `/api/trades/click-quotes/${encodeURIComponent(row.quoteId)}/cancel`,
                                    {},
                                    "已发送 CES.031 撤销点击报价",
                                  )
                                }
                              >
                                撤销 (CES.031)
                              </button>
                            </>
                          )}
                          <button
                            type="button"
                            className="ghost"
                            onClick={() => openMessageDrawer(row.applicationMessageInstanceId)}
                          >
                            看报文
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}

        {activeTab === "anonymous" && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>匿名报价号</th>
                  <th>方向</th>
                  <th>发起 → 匹配对手</th>
                  <th>回购金额</th>
                  <th>期限</th>
                  <th>首期 → 到期日</th>
                  <th>状态</th>
                  <th>成交单号</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {filteredAnonymousQuotes.length === 0 ? (
                  <tr>
                    <td colSpan={9} className="empty">
                      {anonymousQuotes.length === 0
                        ? "暂无质押式回购匿名点击报价记录"
                        : "当前筛选条件下没有匹配的匿名点击报价"}
                    </td>
                  </tr>
                ) : (
                  filteredAnonymousQuotes.map((row) => (
                    <tr key={row.id}>
                      <td className="mono">{row.quoteId}</td>
                      <td>{DIRECTION_LABELS[row.tradeDirection] ?? row.tradeDirection}</td>
                      <td className="mono">
                        {row.initiatorBranch} → {row.matchedBranch || "待撮合"}
                      </td>
                      <td className="mono">{formatAmount(row.buyAmount)}</td>
                      <td className="mono">{row.tenorDays} 天</td>
                      <td className="mono">
                        {row.firstSettlementDate} → {row.secondSettlementDate}
                      </td>
                      <td>
                        <span className={`pill ${toneForStatus(row.quoteStatus)}`}>
                          {QUOTE_STATUS_LABELS[row.quoteStatus] ?? row.quoteStatus}
                        </span>
                      </td>
                      <td className="mono">{row.dealId || "-"}</td>
                      <td>
                        <div className="operation-group compact-actions trade-row-actions">
                          {row.quoteStatus === "MATCHED" && (
                            <button
                              type="button"
                              className="ghost"
                              disabled={Boolean(busyKey)}
                              onClick={() => {
                                setSubmitBillsQuote(row);
                                setSubmitBillsPkg(
                                  eligibleBills[0]?.id != null
                                    ? String(eligibleBills[0].id)
                                    : "",
                                );
                              }}
                            >
                              提票 (CES.035)
                            </button>
                          )}
                          {row.quoteStatus === "SENT" && (
                            <button
                              type="button"
                              className="ghost danger-action"
                              disabled={Boolean(busyKey)}
                              onClick={() =>
                                postJson(
                                  `/api/trades/anonymous-quotes/${encodeURIComponent(row.quoteId)}/cancel`,
                                  {},
                                  "已发送 CES.036 撤销匿名报价",
                                )
                              }
                            >
                              撤销 (CES.036)
                            </button>
                          )}
                          <button
                            type="button"
                            className="ghost"
                            onClick={() => openMessageDrawer(row.applicationMessageInstanceId)}
                          >
                            看报文
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}

        {activeTab === "deals" && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>成交单 / 类型</th>
                  <th>卖方/正回购 → 买方/逆回购</th>
                  <th>成交 / 结算金额</th>
                  <th>利率 / 结算日</th>
                  <th>清算 / 成交状态</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {filteredDeals.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="empty">
                      {deals.length === 0 ? "暂无成交单记录" : "当前筛选条件下没有匹配的成交单"}
                    </td>
                  </tr>
                ) : (
                  filteredDeals.map((row) => (
                    <tr key={row.id}>
                      <td>
                        <div className="mono">{row.dealId}</div>
                        <div className="trade-cell-tags">
                          <span className="trade-type-chip">
                            {BUSI_TYPE_LABELS[row.businessType] ?? row.businessType}
                          </span>
                          <span className="trade-dir-chip">
                            {TRADE_TYPE_LABELS[row.tradeType] ?? row.tradeType}
                          </span>
                        </div>
                        {row.packageNo && onOpenBill && (
                          <div className="trade-cell-sub">
                            <BillPackageLink
                              packageNo={row.packageNo}
                              subrange={row.subrange}
                              onOpenBill={onOpenBill}
                            />
                          </div>
                        )}
                      </td>
                      <td className="mono">
                        <div>{row.sellerBranch || "-"}</div>
                        <div className="trade-cell-muted">→ {row.buyerBranch || "-"}</div>
                      </td>
                      <td className="mono">
                        <div>{formatAmount(row.dealAmount)}</div>
                        <div className="trade-cell-muted">
                          首期 {formatAmount(row.settlementAmount)}
                          {row.secondSettlementAmount
                            ? ` / 到期 ${formatAmount(row.secondSettlementAmount)}`
                            : ""}
                        </div>
                      </td>
                      <td className="mono" title={String(row.tradeRate ?? "")}>
                        <div>
                          {formatRateShort(row.tradeRate)}
                          {row.secondTradeRate ? ` / ${formatRateShort(row.secondTradeRate)}` : ""}
                        </div>
                        <div className="trade-cell-muted">
                          {row.firstSettlementDate || "-"}
                          {row.secondSettlementDate ? ` → ${row.secondSettlementDate}` : ""}
                        </div>
                      </td>
                      <td>
                        <span className={`pill ${toneForStatus(row.dealStatus)}`}>
                          {QUOTE_STATUS_LABELS[row.dealStatus] ?? row.dealStatus}
                        </span>
                        {row.clearingStatus && row.clearingStatus !== row.dealStatus && (
                          <div className="trade-cell-muted mono" style={{ marginTop: 2 }}>
                            清算：{QUOTE_STATUS_LABELS[row.clearingStatus] ?? row.clearingStatus}
                          </div>
                        )}
                        {row.failureReason && (
                          <div
                            className="trade-cell-error"
                            title={row.failureReason}
                          >
                            {row.failureReason}
                          </div>
                        )}
                      </td>
                      <td>
                        <div className="operation-group compact-actions trade-row-actions">
                          {row.dealId && (
                            <button
                              type="button"
                              className="gt-trigger-btn is-compact"
                              onClick={() => setGraphDealId(row.dealId)}
                              title="打开该笔交易的票据流转与 DVP 资金关系图"
                            >
                              交易图谱
                            </button>
                          )}
                          {(row.businessCaseId || row.responseMessageInstanceId) && (
                            <button
                              type="button"
                              className="gt-trigger-btn is-compact"
                              onClick={() =>
                                setTraceTarget({
                                  businessCaseId: row.businessCaseId ?? null,
                                  messageInstanceId: row.businessCaseId
                                    ? null
                                    : row.responseMessageInstanceId,
                                })
                              }
                              title="打开该笔交易的实景报文链路泳道"
                            >
                              报文链路
                            </button>
                          )}
                          {row.responseMessageInstanceId && (
                            <button
                              type="button"
                              className="ghost"
                              onClick={() => openMessageDrawer(row.responseMessageInstanceId)}
                            >
                              看报文
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}
      </section>
        </>
      )}

      {modalAction &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(e) => {
              if (e.target === e.currentTarget && !busyKey) setModalAction(null);
            }}
          >
            <div
              className="dialog-card form-dialog-card is-wide"
              role="dialog"
              aria-modal="true"
              aria-label={modalAction.title}
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow mono">{activeInquiryCode}</span>
                  <h2>{modalAction.title}</h2>
                  <p>{modalAction.description}</p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  disabled={Boolean(busyKey)}
                  onClick={() => setModalAction(null)}
                >
                  关闭
                </button>
              </div>

              <form className="form-dialog-form" onSubmit={handleSubmitModal}>
                <div className="form-dialog-body">
                  {modalError && (
                    <div className="notice notice-error" role="alert">
                      <span>{modalError}</span>
                    </div>
                  )}
                  {["CES001", "CES004", "CES007"].includes(modalAction.key) && (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">标的票据与交易对手</span>
                          </div>
                          <span className="form-section-note">
                            {eligibleBills.length > 0
                              ? `已筛选 ${eligibleBills.length} 张可流通电票（ME02）`
                              : "当前暂无可流通电票"}
                          </span>
                        </div>

                        <FilterCombobox
                          id="trade-dialogue-bill"
                          label="标的票据包（已收票 · 可流通电票）*"
                          variant="dialog"
                          includeEmpty={eligibleBills.length === 0}
                          disabled={eligibleBills.length === 0}
                          emptyLabel="当前暂无可流通电票"
                          value={formState.billId ?? ""}
                          onChange={handleBillSelect}
                          options={billOptions}
                        />

                        {renderSelectedBillMeta(selectedModalBill)}

                        <div className="form-section-grid cols-2">
                          <label className="dialog-field">
                            <span>交易对手机构代码（9 位）*</span>
                            <input
                              className="mono"
                              maxLength={9}
                              list="trade-active-participants"
                              placeholder="选择或输入 9 位机构代码"
                              value={formState.counterpartyBranch}
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  counterpartyBranch: e.target.value,
                                }))
                              }
                              required
                            />
                            <small className="dialog-field-hint">
                              买方 / 逆回购方 9 位机构参与者代码（仅展示含有效交易员的在用机构）
                            </small>
                          </label>

                          <div className="dialog-field">
                            <span>结算方式 *</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="结算方式"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.settlementMode === "ST02"}
                                className={`form-seg-btn${
                                  formState.settlementMode === "ST02" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    settlementMode: "ST02",
                                  }))
                                }
                              >
                                纯票过户（ST02）
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.settlementMode === "ST01"}
                                className={`form-seg-btn${
                                  formState.settlementMode === "ST01" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    settlementMode: "ST01",
                                  }))
                                }
                              >
                                票款对付（ST01）
                              </button>
                            </div>
                            <small className="dialog-field-hint">
                              ST02 纯票过户不受日终清算截止时点限制
                            </small>
                          </div>
                        </div>
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">定价、清算速度与试算</span>
                          </div>
                          <span className="form-section-note">
                            {modalAction.key === "CES001"
                              ? "BT01 转贴现卖出（TDD02）"
                              : modalAction.key === "CES004"
                                ? "BT02 质押式回购（CRD02）"
                                : "BT03 买断式回购（CRD02 · 双期双利率）"}
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <span>清算速度（SetSpeed）</span>
                            <div className="form-segmented" role="radiogroup" aria-label="清算速度">
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.settlementSpeed === "CS00"}
                                className={`form-seg-btn${
                                  formState.settlementSpeed === "CS00" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, settlementSpeed: "CS00" }))
                                }
                              >
                                CS00 · T+0
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.settlementSpeed === "CS01"}
                                className={`form-seg-btn${
                                  formState.settlementSpeed === "CS01" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, settlementSpeed: "CS01" }))
                                }
                              >
                                CS01 · T+1
                              </button>
                            </div>
                          </div>

                          <div className="dialog-field">
                            <div className="form-field-label-row">
                              <label htmlFor="trade-rate-1">
                                {modalAction.key === "CES007"
                                  ? "首期交易利率（0–1 小数）*"
                                  : modalAction.key === "CES004"
                                    ? "回购年利率（0–1 小数）*"
                                    : "转贴现年利率（0–1 小数）*"}
                              </label>
                              <span className="form-rate-preview">
                                ≈ {formatRatePercent(formState.tradeRate)}
                              </span>
                            </div>
                            <input
                              id="trade-rate-1"
                              className="mono"
                              placeholder="如 0.022000"
                              value={formState.tradeRate}
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  tradeRate: e.target.value,
                                }))
                              }
                              required
                            />
                          </div>

                          {modalAction.key === "CES004" && (
                            <div className="dialog-field">
                              <div className="form-field-label-row">
                                <label htmlFor="trade-buy-amount">回购金额（元）*</label>
                                {selectedModalBill?.faceAmount && (
                                  <div className="form-inline-chips">
                                    <button
                                      type="button"
                                      className="form-inline-chip"
                                      onClick={() =>
                                        setFormState((prev) => ({
                                          ...prev,
                                          buyAmount: String(selectedModalBill.faceAmount),
                                        }))
                                      }
                                    >
                                      按票面全额
                                    </button>
                                  </div>
                                )}
                              </div>
                              <input
                                id="trade-buy-amount"
                                type="number"
                                step="0.01"
                                min="0.01"
                                value={formState.buyAmount}
                                onChange={(e) =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    buyAmount: e.target.value,
                                  }))
                                }
                                required
                              />
                            </div>
                          )}

                          {["CES004", "CES007"].includes(modalAction.key) && (
                            <div className="dialog-field">
                              <div className="form-field-label-row">
                                <label htmlFor="trade-tenor-days">回购期限（天）*</label>
                                <div className="form-inline-chips">
                                  {["7", "14", "30", "90"].map((days) => (
                                    <button
                                      key={days}
                                      type="button"
                                      className="form-inline-chip"
                                      onClick={() =>
                                        setFormState((prev) => ({ ...prev, tenorDays: days }))
                                      }
                                    >
                                      {days}天
                                    </button>
                                  ))}
                                </div>
                              </div>
                              <input
                                id="trade-tenor-days"
                                type="number"
                                min="1"
                                max="365"
                                value={formState.tenorDays}
                                onChange={(e) =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    tenorDays: e.target.value,
                                  }))
                                }
                                required
                              />
                            </div>
                          )}

                          {modalAction.key === "CES007" && (
                            <div className="dialog-field">
                              <div className="form-field-label-row">
                                <label htmlFor="trade-rate-2">
                                  到期交易利率（0–1 小数）*
                                </label>
                                <span className="form-rate-preview">
                                  ≈ {formatRatePercent(formState.secondTradeRate)}
                                </span>
                              </div>
                              <input
                                id="trade-rate-2"
                                className="mono"
                                placeholder="如 0.021000"
                                value={formState.secondTradeRate}
                                onChange={(e) =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    secondTradeRate: e.target.value,
                                  }))
                                }
                                required
                              />
                            </div>
                          )}

                          {modalAction.key === "CES004" && (
                            <>
                              <div className="dialog-field">
                                <span>挑票类型</span>
                                <div
                                  className="form-segmented"
                                  role="radiogroup"
                                  aria-label="挑票类型"
                                >
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={formState.selectType === "CSM01"}
                                    className={`form-seg-btn${
                                      formState.selectType === "CSM01" ? " is-active" : ""
                                    }`}
                                    onClick={() =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        selectType: "CSM01",
                                      }))
                                    }
                                  >
                                    CSM01 · 单票
                                  </button>
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={formState.selectType === "CSM02"}
                                    className={`form-seg-btn${
                                      formState.selectType === "CSM02" ? " is-active" : ""
                                    }`}
                                    onClick={() =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        selectType: "CSM02",
                                      }))
                                    }
                                  >
                                    CSM02 · 票据包
                                  </button>
                                </div>
                              </div>

                              {formState.selectType === "CSM02" && (
                                <label className="dialog-field">
                                  <span>票据包编号（PackSeq）*</span>
                                  <input
                                    className="mono"
                                    value={formState.packSeq}
                                    onChange={(e) =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        packSeq: e.target.value,
                                      }))
                                    }
                                    placeholder="如 PKG202612010001"
                                    required
                                  />
                                </label>
                              )}
                            </>
                          )}

                          <div className="dialog-field">
                            <span>部分成交标志（SubDeal）</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="对话报价部分成交标志"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={!formState.partialDeal}
                                className={`form-seg-btn${
                                  !formState.partialDeal ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, partialDeal: false }))
                                }
                              >
                                不允许（0）
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={Boolean(formState.partialDeal)}
                                className={`form-seg-btn${
                                  formState.partialDeal ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, partialDeal: true }))
                                }
                              >
                                允许（1）
                              </button>
                            </div>
                          </div>
                        </div>

                        {dialoguePreview && (
                          <TradeFormulaAbacus
                            title="交易定价双色实时算盘"
                            basisLabel={dialoguePreview.label}
                            principalAmount={dialoguePreview.principal}
                            payInt={dialoguePreview.payInt}
                            setAmt={dialoguePreview.setAmt}
                            setAmt2={dialoguePreview.setAmt2}
                            yieldRate={dialoguePreview.yieldRate}
                            rate={dialoguePreview.rate}
                            days={dialoguePreview.days}
                            principalLabel={modalAction.key === "CES004" ? "回购金额" : "票面本金"}
                            rateLabel={modalAction.key === "CES007" ? "首期利率" : "交易年利率"}
                            daysLabel={modalAction.key === "CES004" ? "回购期限" : "计息天数"}
                            fieldTargets={{
                              principal: modalAction.key === "CES004" ? "trade-buy-amount" : null,
                              rate: "trade-rate-1",
                              days: modalAction.key === "CES001" ? null : "trade-tenor-days",
                              secondRate: modalAction.key === "CES007" ? "trade-rate-2" : null,
                            }}
                          />
                        )}
                      </section>
                    </>
                  )}

                  {modalAction.key === "INQUIRY" && (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">询价类型、方向与发送范围</span>
                          </div>
                          <span className="form-section-note">
                            意向询价不锁定标的票据，可选择不携带票据明细
                          </span>
                        </div>

                        <div className="dialog-field">
                          <span>业务类型 *</span>
                          <div
                            className="form-segmented cols-3"
                            role="radiogroup"
                            aria-label="意向询价业务类型"
                          >
                            {[
                              { value: "BT01", title: "转贴现", sub: "CES.013 · BT01" },
                              { value: "BT02", title: "质押式回购", sub: "CES.015 · BT02" },
                              { value: "BT03", title: "买断式回购", sub: "CES.017 · BT03" },
                            ].map((opt) => (
                              <button
                                key={opt.value}
                                type="button"
                                role="radio"
                                aria-checked={formState.businessType === opt.value}
                                className={`form-segmented-btn${
                                  formState.businessType === opt.value ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    businessType: opt.value,
                                    tradeDirection:
                                      opt.value === "BT01" ? "TDD02" : "CRD02",
                                    minTenorCode: opt.value === "BT01" ? "TM000" : "TM001",
                                    maxTenorCode: opt.value === "BT01" ? "TM360" : "TM007",
                                  }))
                                }
                              >
                                <strong>{opt.title}</strong>
                                <small>{opt.sub}</small>
                              </button>
                            ))}
                          </div>
                        </div>

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <span>交易方向 *</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="交易方向"
                            >
                              {formState.businessType === "BT01" ? (
                                <>
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={formState.tradeDirection === "TDD02"}
                                    className={`form-seg-btn${
                                      formState.tradeDirection === "TDD02" ? " is-active" : ""
                                    }`}
                                    onClick={() =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        tradeDirection: "TDD02",
                                      }))
                                    }
                                  >
                                    TDD02 · 卖出
                                  </button>
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={formState.tradeDirection === "TDD01"}
                                    className={`form-seg-btn${
                                      formState.tradeDirection === "TDD01" ? " is-active" : ""
                                    }`}
                                    onClick={() =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        tradeDirection: "TDD01",
                                      }))
                                    }
                                  >
                                    TDD01 · 买入
                                  </button>
                                </>
                              ) : (
                                <>
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={formState.tradeDirection === "CRD02"}
                                    className={`form-seg-btn${
                                      formState.tradeDirection === "CRD02" ? " is-active" : ""
                                    }`}
                                    onClick={() =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        tradeDirection: "CRD02",
                                      }))
                                    }
                                  >
                                    CRD02 · 正回购
                                  </button>
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={formState.tradeDirection === "CRD01"}
                                    className={`form-seg-btn${
                                      formState.tradeDirection === "CRD01" ? " is-active" : ""
                                    }`}
                                    onClick={() =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        tradeDirection: "CRD01",
                                      }))
                                    }
                                  >
                                    CRD01 · 逆回购
                                  </button>
                                </>
                              )}
                            </div>
                          </div>

                          <div className="dialog-field">
                            <span>发送范围（SendRange）*</span>
                            <div className="form-segmented" role="radiogroup" aria-label="发送范围">
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.sendRange === "1"}
                                className={`form-seg-btn${
                                  formState.sendRange === "1" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, sendRange: "1" }))
                                }
                              >
                                1 · 全市场
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.sendRange === "0"}
                                className={`form-seg-btn${
                                  formState.sendRange === "0" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, sendRange: "0" }))
                                }
                              >
                                0 · 指定交易员
                              </button>
                            </div>
                          </div>

                          {formState.sendRange === "0" && (
                            <label className="dialog-field">
                              <span>目标交易员列表（SndList，逗号分隔）*</span>
                              <input
                                className="mono"
                                value={formState.sendUsers}
                                onChange={(e) =>
                                  setFormState((prev) => ({ ...prev, sendUsers: e.target.value }))
                                }
                                placeholder="如 TRADER2"
                                required
                              />
                            </label>
                          )}

                          <FilterCombobox
                            id="trade-inquiry-bill"
                            label="标的票据包（可选）"
                            variant="dialog"
                            includeEmpty={true}
                            emptyLabel="不携带票据明细（纯意向询价）"
                            value={formState.billId ?? ""}
                            onChange={handleBillSelect}
                            options={billOptions}
                          />
                        </div>

                        {renderSelectedBillMeta(selectedModalBill)}
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">金额、期限与利率要素</span>
                          </div>
                          <span className="form-section-note">
                            发送 {activeInquiryCode} 意向询价报文
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <div className="form-field-label-row">
                              <label htmlFor="inquiry-buy-amount">
                                {formState.businessType === "BT02"
                                  ? "回购金额（万元，CurrencyOfTenThous）*"
                                  : "票据总额（万元，CurrencyOfTenThous）*"}
                              </label>
                              {selectedModalBill?.faceAmount && (
                                <div className="form-inline-chips">
                                  <button
                                    type="button"
                                    className="form-inline-chip"
                                    onClick={() =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        buyAmount: yuanToWan(selectedModalBill.faceAmount),
                                      }))
                                    }
                                  >
                                    按票面全额（万元）
                                  </button>
                                </div>
                              )}
                            </div>
                            <input
                              id="inquiry-buy-amount"
                              type="number"
                              step="0.01"
                              min="0.01"
                              value={formState.buyAmount}
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  buyAmount: e.target.value,
                                }))
                              }
                              required
                            />
                            <small className="dialog-field-hint">
                              按 CPES V1.4 XSD 规范，意向询价金额单位为万元（如 10.00 表示 10 万元）
                            </small>
                          </div>

                          <div className="dialog-field">
                            <span>票据种类（CdType）*</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="意向询价票据种类"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.billType === "AC01"}
                                className={`form-seg-btn${
                                  formState.billType === "AC01" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, billType: "AC01" }))
                                }
                              >
                                AC01 · 银票
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.billType === "AC02"}
                                className={`form-seg-btn${
                                  formState.billType === "AC02" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, billType: "AC02" }))
                                }
                              >
                                AC02 · 商票
                              </button>
                            </div>
                          </div>

                          <div className="dialog-field">
                            <div className="form-field-label-row">
                              <label htmlFor="inquiry-rate-1">
                                {formState.businessType === "BT03"
                                  ? "首期交易利率（0–1 小数）*"
                                  : "交易/回购利率（0–1 小数）*"}
                              </label>
                              <span className="form-rate-preview">
                                ≈ {formatRatePercent(formState.tradeRate)}
                              </span>
                            </div>
                            <input
                              id="inquiry-rate-1"
                              className="mono"
                              placeholder="如 0.022000"
                              value={formState.tradeRate}
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  tradeRate: e.target.value,
                                }))
                              }
                              required
                            />
                          </div>

                          {formState.businessType === "BT03" && (
                            <div className="dialog-field">
                              <div className="form-field-label-row">
                                <label htmlFor="inquiry-rate-2">
                                  到期交易利率（0–1 小数）*
                                </label>
                                <span className="form-rate-preview">
                                  ≈ {formatRatePercent(formState.secondTradeRate)}
                                </span>
                              </div>
                              <input
                                id="inquiry-rate-2"
                                className="mono"
                                placeholder="如 0.021000"
                                value={formState.secondTradeRate}
                                onChange={(e) =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    secondTradeRate: e.target.value,
                                  }))
                                }
                                required
                              />
                            </div>
                          )}

                          <FilterCombobox
                            id="inquiry-min-tenor"
                            label="最短期限码（MinTenorDays）"
                            variant="dialog"
                            includeEmpty={false}
                            value={formState.minTenorCode}
                            onChange={(val) =>
                              setFormState((prev) => ({ ...prev, minTenorCode: val }))
                            }
                            options={
                              formState.businessType === "BT01"
                                ? BT01_INQUIRY_TENOR_OPTIONS
                                : TENOR_CODE_OPTIONS
                            }
                          />

                          <FilterCombobox
                            id="inquiry-max-tenor"
                            label="最长期限码（MaxTenorDays）"
                            variant="dialog"
                            includeEmpty={false}
                            value={formState.maxTenorCode}
                            onChange={(val) =>
                              setFormState((prev) => ({ ...prev, maxTenorCode: val }))
                            }
                            options={
                              formState.businessType === "BT01"
                                ? BT01_INQUIRY_TENOR_OPTIONS
                                : TENOR_CODE_OPTIONS
                            }
                          />

                          {formState.businessType === "BT02" && (
                            <>
                              <div className="dialog-field">
                                <span>挑票类型</span>
                                <div
                                  className="form-segmented"
                                  role="radiogroup"
                                  aria-label="挑票类型"
                                >
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={formState.selectType === "CSM01"}
                                    className={`form-seg-btn${
                                      formState.selectType === "CSM01" ? " is-active" : ""
                                    }`}
                                    onClick={() =>
                                      setFormState((prev) => ({ ...prev, selectType: "CSM01" }))
                                    }
                                  >
                                    CSM01 · 单票
                                  </button>
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={formState.selectType === "CSM02"}
                                    className={`form-seg-btn${
                                      formState.selectType === "CSM02" ? " is-active" : ""
                                    }`}
                                    onClick={() =>
                                      setFormState((prev) => ({ ...prev, selectType: "CSM02" }))
                                    }
                                  >
                                    CSM02 · 票据包
                                  </button>
                                </div>
                              </div>

                              {formState.selectType === "CSM02" && (
                                <label className="dialog-field">
                                  <span>票据包编号（PackSeq）*</span>
                                  <input
                                    className="mono"
                                    value={formState.packSeq}
                                    onChange={(e) =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        packSeq: e.target.value,
                                      }))
                                    }
                                    placeholder="如 PKG202612010001"
                                    required
                                  />
                                </label>
                              )}
                            </>
                          )}

                          <label className="dialog-field is-span-full">
                            <span>附言备注（可选）</span>
                            <input
                              value={formState.notes}
                              onChange={(e) =>
                                setFormState((prev) => ({ ...prev, notes: e.target.value }))
                              }
                              placeholder="可填写意向报价说明或交易偏好"
                            />
                          </label>
                        </div>
                      </section>
                    </>
                  )}

                  {modalAction.key === "CES028" && (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">报价方向与标的票据</span>
                          </div>
                          <span className="form-section-note">
                            卖出（TDD02）需指定电票，买入（TDD01）无需预选票
                          </span>
                        </div>

                        <div className="dialog-field">
                          <span>交易方向 *</span>
                          <div
                            className="form-segmented"
                            role="radiogroup"
                            aria-label="点击成交交易方向"
                          >
                            <button
                              type="button"
                              role="radio"
                              aria-checked={formState.tradeDirection === "TDD02"}
                              className={`form-segmented-btn${
                                formState.tradeDirection === "TDD02" ? " is-active" : ""
                              }`}
                              onClick={() =>
                                setFormState((prev) => ({
                                  ...prev,
                                  tradeDirection: "TDD02",
                                }))
                              }
                            >
                              <strong>卖出报价（TDD02）</strong>
                              <small>需选择标的电票，可配置部分成交</small>
                            </button>
                            <button
                              type="button"
                              role="radio"
                              aria-checked={formState.tradeDirection === "TDD01"}
                              className={`form-segmented-btn${
                                formState.tradeDirection === "TDD01" ? " is-active" : ""
                              }`}
                              onClick={() =>
                                setFormState((prev) => ({
                                  ...prev,
                                  tradeDirection: "TDD01",
                                }))
                              }
                            >
                              <strong>买入报价（TDD01）</strong>
                              <small>无需预选标的电票，由卖方点击提票成交</small>
                            </button>
                          </div>
                        </div>

                        {formState.tradeDirection === "TDD02" ? (
                          <>
                            <FilterCombobox
                              id="trade-click-bill"
                              label="标的票据包（已收票 · 可流通电票）*"
                              variant="dialog"
                              includeEmpty={eligibleBills.length === 0}
                              disabled={eligibleBills.length === 0}
                              emptyLabel="当前暂无可流通电票"
                              value={formState.billId ?? ""}
                              onChange={handleBillSelect}
                              options={billOptions}
                            />
                            {renderSelectedBillMeta(selectedModalBill)}
                          </>
                        ) : (
                          <div className="form-section-grid cols-2">
                            <label className="dialog-field">
                              <span>目标买入总额（SumAmt，元）*</span>
                              <input
                                type="number"
                                step="0.01"
                                min="0.01"
                                value={formState.buyAmount}
                                onChange={(e) =>
                                  setFormState((prev) => ({ ...prev, buyAmount: e.target.value }))
                                }
                                required
                              />
                            </label>
                            <label className="dialog-field">
                              <span>发起买方机构（9 位）*</span>
                              <input
                                className="mono"
                                maxLength={9}
                                list="trade-active-participants"
                                value={formState.initiatorBranch}
                                onChange={(e) =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    initiatorBranch: e.target.value,
                                  }))
                                }
                                required
                              />
                            </label>
                            <div className="dialog-field">
                              <span>票据种类（CdType）*</span>
                              <div
                                className="form-segmented"
                                role="radiogroup"
                                aria-label="买入点击报价票据种类"
                              >
                                <button
                                  type="button"
                                  role="radio"
                                  aria-checked={formState.billType === "AC01"}
                                  className={`form-seg-btn${
                                    formState.billType === "AC01" ? " is-active" : ""
                                  }`}
                                  onClick={() =>
                                    setFormState((prev) => ({ ...prev, billType: "AC01" }))
                                  }
                                >
                                  AC01 · 银票
                                </button>
                                <button
                                  type="button"
                                  role="radio"
                                  aria-checked={formState.billType === "AC02"}
                                  className={`form-seg-btn${
                                    formState.billType === "AC02" ? " is-active" : ""
                                  }`}
                                  onClick={() =>
                                    setFormState((prev) => ({ ...prev, billType: "AC02" }))
                                  }
                                >
                                  AC02 · 商票
                                </button>
                              </div>
                            </div>
                          </div>
                        )}
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">利率、范围、清算与应答配置</span>
                          </div>
                          <span className="form-section-note">
                            TT03 点击成交 · 支持部分成交（CES.030）与撤销（CES.031）
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <div className="form-field-label-row">
                              <label htmlFor="click-trade-rate">交易年利率（0–1 小数）*</label>
                              <span className="form-rate-preview">
                                ≈ {formatRatePercent(formState.tradeRate)}
                              </span>
                            </div>
                            <input
                              id="click-trade-rate"
                              className="mono"
                              value={formState.tradeRate}
                              onChange={(e) =>
                                setFormState((prev) => ({ ...prev, tradeRate: e.target.value }))
                              }
                              required
                            />
                          </div>

                          <div className="dialog-field">
                            <span>清算速度（SetSpeed）</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="点击成交清算速度"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.settlementSpeed === "CS00"}
                                className={`form-seg-btn${
                                  formState.settlementSpeed === "CS00" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, settlementSpeed: "CS00" }))
                                }
                              >
                                CS00 · T+0
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.settlementSpeed === "CS01"}
                                className={`form-seg-btn${
                                  formState.settlementSpeed === "CS01" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, settlementSpeed: "CS01" }))
                                }
                              >
                                CS01 · T+1
                              </button>
                            </div>
                          </div>

                          {formState.tradeDirection === "TDD01" && (
                            <label className="dialog-field">
                              <span>单张最小面额（MinCdAmt，元）</span>
                              <input
                                type="number"
                                step="0.01"
                                min="0.01"
                                value={formState.minimumBillAmount}
                                onChange={(e) =>
                                  setFormState((prev) => ({
                                    ...prev,
                                    minimumBillAmount: e.target.value,
                                  }))
                                }
                              />
                            </label>
                          )}

                          <div className="dialog-field">
                            <span>交易范围（TrdScope）</span>
                            <div className="form-segmented cols-3" role="radiogroup" aria-label="交易范围">
                              {[
                                ["TS03", "TS03 外部"],
                                ["TS02", "TS02 内部"],
                                ["TS01", "TS01 不限"],
                              ].map(([code, label]) => (
                                <button
                                  key={code}
                                  type="button"
                                  role="radio"
                                  aria-checked={formState.tradeScope === code}
                                  className={`form-seg-btn${
                                    formState.tradeScope === code ? " is-active" : ""
                                  }`}
                                  onClick={() =>
                                    setFormState((prev) => ({
                                      ...prev,
                                      tradeScope: code,
                                      settlementMode:
                                        code === "TS02" ? prev.settlementMode : "ST01",
                                    }))
                                  }
                                >
                                  {label}
                                </button>
                              ))}
                            </div>
                          </div>

                          <div className="dialog-field">
                            <span>结算方式（SetMode）</span>
                            <div className="form-segmented" role="radiogroup" aria-label="点击成交结算方式">
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.settlementMode === "ST01"}
                                className={`form-seg-btn${
                                  formState.settlementMode === "ST01" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, settlementMode: "ST01" }))
                                }
                              >
                                ST01 · DVP
                              </button>
                              <button
                                type="button"
                                role="radio"
                                disabled={formState.tradeScope !== "TS02"}
                                aria-checked={formState.settlementMode === "ST02"}
                                className={`form-seg-btn${
                                  formState.settlementMode === "ST02" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, settlementMode: "ST02" }))
                                }
                              >
                                ST02 · FOP（仅内部）
                              </button>
                            </div>
                          </div>

                          <div className="dialog-field">
                            <span>部分成交标志（SubDeal）</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="部分成交标志"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={!formState.partialDeal}
                                className={`form-seg-btn${
                                  !formState.partialDeal ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, partialDeal: false }))
                                }
                              >
                                不允许（0）
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={Boolean(formState.partialDeal)}
                                className={`form-seg-btn${
                                  formState.partialDeal ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, partialDeal: true }))
                                }
                              >
                                允许部分成交（1）
                              </button>
                            </div>
                          </div>

                          <div className="dialog-field">
                            <span>对手方仿真应答</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="对手方仿真应答"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={Boolean(formState.autoRespond)}
                                className={`form-seg-btn${
                                  formState.autoRespond ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, autoRespond: true }))
                                }
                              >
                                自动应答成交
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={!formState.autoRespond}
                                className={`form-seg-btn${
                                  !formState.autoRespond ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, autoRespond: false }))
                                }
                              >
                                仅挂单待应答
                              </button>
                            </div>
                          </div>
                        </div>
                      </section>
                    </>
                  )}

                  {modalAction.key === "CES033" && (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">匿名点击报价要素</span>
                          </div>
                          <span className="form-section-note">
                            TT02 匿名点击 · 先撮合（CES.034）后提票（CES.035）
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <span>回购方向 *</span>
                            <div className="form-segmented" role="radiogroup" aria-label="匿名回购方向">
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.tradeDirection === "CRD02"}
                                className={`form-seg-btn${
                                  formState.tradeDirection === "CRD02" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, tradeDirection: "CRD02" }))
                                }
                              >
                                CRD02 · 正回购（融资）
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.tradeDirection === "CRD01"}
                                className={`form-seg-btn${
                                  formState.tradeDirection === "CRD01" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, tradeDirection: "CRD01" }))
                                }
                              >
                                CRD01 · 逆回购（融券）
                              </button>
                            </div>
                          </div>

                          <label className="dialog-field">
                            <span>发起机构代码（9 位）*</span>
                            <input
                              className="mono"
                              maxLength={9}
                              list="trade-active-participants"
                              value={formState.initiatorBranch}
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  initiatorBranch: e.target.value,
                                }))
                              }
                              required
                            />
                          </label>

                          <div className="dialog-field">
                            <span>票据种类（CdType）*</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="匿名点击票据种类"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.billType === "AC01"}
                                className={`form-seg-btn${
                                  formState.billType === "AC01" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, billType: "AC01" }))
                                }
                              >
                                AC01 · 银票
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.billType === "AC02"}
                                className={`form-seg-btn${
                                  formState.billType === "AC02" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, billType: "AC02" }))
                                }
                              >
                                AC02 · 商票
                              </button>
                            </div>
                          </div>

                          <label className="dialog-field">
                            <span>回购金额（BuyAmt，元）*</span>
                            <input
                              type="number"
                              step="0.01"
                              min="0.01"
                              value={formState.buyAmount}
                              onChange={(e) =>
                                setFormState((prev) => ({ ...prev, buyAmount: e.target.value }))
                              }
                              required
                            />
                          </label>

                          <div className="dialog-field">
                            <div className="form-field-label-row">
                              <label htmlFor="anon-trade-rate">回购年利率（0–1 小数）*</label>
                              <span className="form-rate-preview">
                                ≈ {formatRatePercent(formState.tradeRate)}
                              </span>
                            </div>
                            <input
                              id="anon-trade-rate"
                              className="mono"
                              value={formState.tradeRate}
                              onChange={(e) =>
                                setFormState((prev) => ({ ...prev, tradeRate: e.target.value }))
                              }
                              required
                            />
                          </div>

                          <FilterCombobox
                            id="anon-tenor-code"
                            label="标准期限（TenorCode）*"
                            variant="dialog"
                            includeEmpty={false}
                            value={formState.tenorCode}
                            onChange={(val) =>
                              setFormState((prev) => ({ ...prev, tenorCode: val }))
                            }
                            options={TENOR_CODE_OPTIONS}
                          />

                          <FilterCombobox
                            id="anon-accept-type"
                            label="承兑行类型（AcceptType）"
                            variant="dialog"
                            includeEmpty={false}
                            value={formState.acceptType}
                            onChange={(val) =>
                              setFormState((prev) => ({ ...prev, acceptType: val }))
                            }
                            options={CREDIT_TYPE_OPTIONS}
                          />

                          <FilterCombobox
                            id="anon-acptbh-type"
                            label="贴现行类型（AcptbhType）"
                            variant="dialog"
                            includeEmpty={false}
                            value={formState.acceptingBranchType || formState.acceptType}
                            onChange={(val) =>
                              setFormState((prev) => ({
                                ...prev,
                                acceptingBranchType: val,
                              }))
                            }
                            options={CREDIT_TYPE_OPTIONS}
                          />
                        </div>
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">撮合模式配置</span>
                          </div>
                          <span className="form-section-note">
                            优先撮合真实反向挂单，无对手时按此开关决定是否虚拟撮合
                          </span>
                        </div>

                        <div className="dialog-field">
                          <div
                            className="form-segmented"
                            role="radiogroup"
                            aria-label="匿名点击撮合模式"
                          >
                            <button
                              type="button"
                              role="radio"
                              aria-checked={Boolean(formState.autoMatch)}
                              className={`form-segmented-btn${
                                formState.autoMatch ? " is-active" : ""
                              }`}
                              onClick={() =>
                                setFormState((prev) => ({ ...prev, autoMatch: true }))
                              }
                            >
                              <strong>自动撮合对手（推荐）</strong>
                              <small>生成 CES.034 并进入「已匹配待提票」状态</small>
                            </button>
                            <button
                              type="button"
                              role="radio"
                              aria-checked={!formState.autoMatch}
                              className={`form-segmented-btn${
                                !formState.autoMatch ? " is-active" : ""
                              }`}
                              onClick={() =>
                                setFormState((prev) => ({ ...prev, autoMatch: false }))
                              }
                            >
                              <strong>仅挂单进入订单簿</strong>
                              <small>等待真实反向报价撮合或发起 CES.036 撤销</small>
                            </button>
                          </div>
                        </div>
                      </section>
                    </>
                  )}
                </div>

                <div className="form-dialog-footer">
                  <span
                    className={`form-dialog-footer-hint${
                      modalValidation.blocked ? " is-warn" : ""
                    }`}
                  >
                    {modalValidation.hint}
                  </span>
                  <div className="dialog-actions">
                    <button
                      type="button"
                      className="ghost"
                      disabled={Boolean(busyKey)}
                      onClick={() => setModalAction(null)}
                    >
                      取消
                    </button>
                    <button
                      type="submit"
                      className="dialog-confirm"
                      disabled={modalValidation.blocked || Boolean(busyKey)}
                    >
                      {busyKey ? "发送中…" : `发送 ${activeInquiryCode}`}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      {modifyQuoteTarget &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(e) => {
              if (e.target === e.currentTarget && !busyKey) setModifyQuoteTarget(null);
            }}
          >
            <div
              className="dialog-card form-dialog-card is-medium"
              role="dialog"
              aria-modal="true"
              aria-label="修改对话报价"
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow mono">QuoteOp=1</span>
                  <h2>修改对话报价</h2>
                  <p>
                    报价单号：<span className="mono">{modifyQuoteTarget.quoteId}</span> ·{" "}
                    {BUSI_TYPE_LABELS[modifyQuoteTarget.businessType] ?? modifyQuoteTarget.businessType}
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  disabled={Boolean(busyKey)}
                  onClick={() => setModifyQuoteTarget(null)}
                >
                  关闭
                </button>
              </div>
              <form
                className="form-dialog-form"
                onSubmit={(e) => {
                  e.preventDefault();
                  postJson(
                    `/api/trades/dialogue/${encodeURIComponent(modifyQuoteTarget.quoteId)}/modify`,
                    {
                      tradeRate: modifyQuoteForm.tradeRate,
                      secondTradeRate: modifyQuoteForm.secondTradeRate,
                      buyAmount: modifyQuoteForm.buyAmount || null,
                      tenorDays: modifyQuoteForm.tenorDays ? Number(modifyQuoteForm.tenorDays) : null,
                      settlementMode: modifyQuoteForm.settlementMode,
                      senderIsBuyer: Boolean(modifyQuoteForm.senderIsBuyer),
                    },
                    "已发送修改对话报价",
                  );
                }}
              >
                <div className="form-dialog-body">
                  {modalError && (
                    <div className="notice notice-error" role="alert">
                      <span>{modalError}</span>
                    </div>
                  )}
                  <section className="form-section">
                    <div className="form-section-grid cols-2">
                      <div className="dialog-field is-span-full">
                        <span>修改发起方</span>
                        <div className="form-segmented" role="radiogroup" aria-label="修改发起方">
                          <button
                            type="button"
                            role="radio"
                            aria-checked={!modifyQuoteForm.senderIsBuyer}
                            className={`form-seg-btn${!modifyQuoteForm.senderIsBuyer ? " is-active" : ""}`}
                            onClick={() =>
                              setModifyQuoteForm((prev) => ({ ...prev, senderIsBuyer: false }))
                            }
                          >
                            卖方/正回购方修改
                          </button>
                          <button
                            type="button"
                            role="radio"
                            aria-checked={Boolean(modifyQuoteForm.senderIsBuyer)}
                            className={`form-seg-btn${modifyQuoteForm.senderIsBuyer ? " is-active" : ""}`}
                            onClick={() =>
                              setModifyQuoteForm((prev) => ({ ...prev, senderIsBuyer: true }))
                            }
                          >
                            买方/逆回购方还价修改
                          </button>
                        </div>
                      </div>
                      <label className="dialog-field">
                        <span>新利率（0–1 小数）*</span>
                        <input
                          className="mono"
                          value={modifyQuoteForm.tradeRate}
                          onChange={(e) =>
                            setModifyQuoteForm((prev) => ({ ...prev, tradeRate: e.target.value }))
                          }
                          required
                        />
                      </label>
                      {modifyQuoteTarget.businessType === "BT03" && (
                        <label className="dialog-field">
                          <span>到期利率（0–1 小数）*</span>
                          <input
                            className="mono"
                            value={modifyQuoteForm.secondTradeRate}
                            onChange={(e) =>
                              setModifyQuoteForm((prev) => ({
                                ...prev,
                                secondTradeRate: e.target.value,
                              }))
                            }
                            required
                          />
                        </label>
                      )}
                      {modifyQuoteTarget.businessType === "BT02" && (
                        <label className="dialog-field">
                          <span>回购金额（元）</span>
                          <input
                            type="number"
                            step="0.01"
                            value={modifyQuoteForm.buyAmount}
                            onChange={(e) =>
                              setModifyQuoteForm((prev) => ({ ...prev, buyAmount: e.target.value }))
                            }
                          />
                        </label>
                      )}
                      {["BT02", "BT03"].includes(modifyQuoteTarget.businessType) && (
                        <label className="dialog-field">
                          <span>回购期限（天）</span>
                          <input
                            type="number"
                            min="1"
                            max="365"
                            value={modifyQuoteForm.tenorDays}
                            onChange={(e) =>
                              setModifyQuoteForm((prev) => ({ ...prev, tenorDays: e.target.value }))
                            }
                          />
                        </label>
                      )}
                    </div>
                  </section>
                </div>
                <div className="form-dialog-footer">
                  <span className="form-dialog-footer-hint">
                    将发送 QuoteOp=1 修改报文并重新向对方转发
                  </span>
                  <div className="dialog-actions">
                    <button
                      type="button"
                      className="ghost"
                      disabled={Boolean(busyKey)}
                      onClick={() => setModifyQuoteTarget(null)}
                    >
                      取消
                    </button>
                    <button type="submit" className="dialog-confirm" disabled={Boolean(busyKey)}>
                      {busyKey ? "发送中…" : "确认修改报价"}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      {modifyInquiryTarget &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(e) => {
              if (e.target === e.currentTarget && !busyKey) setModifyInquiryTarget(null);
            }}
          >
            <div
              className="dialog-card form-dialog-card is-medium"
              role="dialog"
              aria-modal="true"
              aria-label="修改意向询价"
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow mono">QuoteOp=1</span>
                  <h2>修改意向询价</h2>
                  <p>
                    询价单号：<span className="mono">{modifyInquiryTarget.reqId}</span>
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  disabled={Boolean(busyKey)}
                  onClick={() => setModifyInquiryTarget(null)}
                >
                  关闭
                </button>
              </div>
              <form
                className="form-dialog-form"
                onSubmit={(e) => {
                  e.preventDefault();
                  postJson(
                    `/api/trades/inquiries/${encodeURIComponent(modifyInquiryTarget.reqId)}/modify`,
                    modifyInquiryForm,
                    "已发送意向询价修改报文",
                  );
                }}
              >
                <div className="form-dialog-body">
                  {modalError && (
                    <div className="notice notice-error" role="alert">
                      <span>{modalError}</span>
                    </div>
                  )}
                  <section className="form-section">
                    <div className="form-section-grid cols-2">
                      <label className="dialog-field">
                        <span>金额（万元，CurrencyOfTenThous）*</span>
                        <input
                          type="number"
                          step="0.01"
                          min="0.01"
                          value={modifyInquiryForm.amount}
                          onChange={(e) =>
                            setModifyInquiryForm((prev) => ({ ...prev, amount: e.target.value }))
                          }
                          required
                        />
                      </label>
                      <label className="dialog-field">
                        <span>新利率（0–1 小数）*</span>
                        <input
                          className="mono"
                          value={modifyInquiryForm.tradeRate}
                          onChange={(e) =>
                            setModifyInquiryForm((prev) => ({ ...prev, tradeRate: e.target.value }))
                          }
                          required
                        />
                      </label>
                      {modifyInquiryTarget.businessType === "BT03" && (
                        <label className="dialog-field">
                          <span>到期利率（0–1 小数）</span>
                          <input
                            className="mono"
                            value={modifyInquiryForm.secondTradeRate}
                            onChange={(e) =>
                              setModifyInquiryForm((prev) => ({
                                ...prev,
                                secondTradeRate: e.target.value,
                              }))
                            }
                          />
                        </label>
                      )}
                      <label className="dialog-field is-span-full">
                        <span>附言备注</span>
                        <input
                          value={modifyInquiryForm.notes}
                          onChange={(e) =>
                            setModifyInquiryForm((prev) => ({ ...prev, notes: e.target.value }))
                          }
                        />
                      </label>
                    </div>
                  </section>
                </div>
                <div className="form-dialog-footer">
                  <span className="form-dialog-footer-hint">
                    递增 ModTimes 并保持交易方向、发送范围等不可变字段一致
                  </span>
                  <div className="dialog-actions">
                    <button
                      type="button"
                      className="ghost"
                      disabled={Boolean(busyKey)}
                      onClick={() => setModifyInquiryTarget(null)}
                    >
                      取消
                    </button>
                    <button type="submit" className="dialog-confirm" disabled={Boolean(busyKey)}>
                      {busyKey ? "发送中…" : "确认修改询价"}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      {clickRespondTarget &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(e) => {
              if (e.target === e.currentTarget && !busyKey) setClickRespondTarget(null);
            }}
          >
            <div
              className="dialog-card form-dialog-card is-medium"
              role="dialog"
              aria-modal="true"
              aria-label="点击成交应答"
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow mono">CES.030.002</span>
                  <h2>
                    {clickRespondTarget.tradeDirection === "TDD02"
                      ? "卖出点击报价应答（买方点击成交）"
                      : "买入点击报价应答（卖方提票）"}
                  </h2>
                  <p>
                    报价单号：<span className="mono">{clickRespondTarget.quoteId}</span> · 剩余金额 ¥
                    {formatAmount(clickRespondTarget.remainingAmount)}
                    {clickRespondTarget.tradeScope
                      ? ` · 范围 ${TRADE_SCOPE_LABELS[clickRespondTarget.tradeScope] ?? clickRespondTarget.tradeScope}`
                      : ""}
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  disabled={Boolean(busyKey)}
                  onClick={() => setClickRespondTarget(null)}
                >
                  关闭
                </button>
              </div>
              <form
                className="form-dialog-form"
                onSubmit={(e) => {
                  e.preventDefault();
                  const payload =
                    clickRespondTarget.tradeDirection === "TDD02"
                      ? { responderBranch: clickRespondForm.responderBranch }
                      : {
                          billId: clickRespondForm.billId ? Number(clickRespondForm.billId) : null,
                          packageNo: selectedClickRespondBill?.packageNo || "",
                        };
                  postJson(
                    `/api/trades/click-quotes/${encodeURIComponent(clickRespondTarget.quoteId)}/respond`,
                    payload,
                    "已发送 CES.030 点击应答成交",
                  );
                }}
              >
                <div className="form-dialog-body">
                  {modalError && (
                    <div className="notice notice-error" role="alert">
                      <span>{modalError}</span>
                    </div>
                  )}
                  <section className="form-section">
                    {clickRespondTarget.tradeDirection === "TDD02" ? (
                      <label className="dialog-field">
                        <span>应答买方机构代码（9 位）*</span>
                        <input
                          className="mono"
                          maxLength={9}
                          list="trade-active-participants"
                          placeholder="选择或输入 9 位机构参与者代码"
                          value={clickRespondForm.responderBranch}
                          onChange={(e) =>
                            setClickRespondForm((prev) => ({
                              ...prev,
                              responderBranch: e.target.value,
                            }))
                          }
                          required
                        />
                        <small className="dialog-field-hint">
                          {clickRespondTarget.tradeScope === "TS02"
                            ? "内部范围（TS02）须选择与原报价机构同渠道的在用机构"
                            : "外部范围（TS03）须选择不同于原报价机构的在用机构"}
                        </small>
                      </label>
                    ) : (
                      <>
                        <FilterCombobox
                          id="click-respond-bill"
                          label="卖方提供标的票据包 *"
                          variant="dialog"
                          includeEmpty={eligibleBills.length === 0}
                          disabled={eligibleBills.length === 0}
                          emptyLabel="当前暂无可流通电票"
                          value={clickRespondForm.billId}
                          onChange={(selectedId) => {
                            const b = eligibleBills.find((item) => String(item.id) === String(selectedId));
                            setClickRespondForm((prev) => ({
                              ...prev,
                              billId: selectedId,
                              packageNo: b?.packageNo || "",
                            }));
                          }}
                          options={billOptions}
                        />
                        {renderSelectedBillMeta(selectedClickRespondBill)}
                      </>
                    )}
                  </section>
                </div>
                <div className="form-dialog-footer">
                  <span className="form-dialog-footer-hint">
                    {clickRespondTarget.tradeDirection === "TDD02"
                      ? "将由所选买方机构发送 CES.030.002 承接原卖出报价票据"
                      : "将由该票据当前持票机构作为应答卖方发送 CES.030.002"}
                  </span>
                  <div className="dialog-actions">
                    <button
                      type="button"
                      className="ghost"
                      disabled={Boolean(busyKey)}
                      onClick={() => setClickRespondTarget(null)}
                    >
                      取消
                    </button>
                    <button
                      type="submit"
                      className="dialog-confirm"
                      disabled={
                        (clickRespondTarget.tradeDirection === "TDD02"
                          ? !String(clickRespondForm.responderBranch ?? "").trim()
                          : !clickRespondForm.billId) || Boolean(busyKey)
                      }
                    >
                      {busyKey ? "发送中…" : "确认应答 (CES.030)"}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      {submitBillsQuote &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(e) => {
              if (e.target === e.currentTarget && !busyKey) setSubmitBillsQuote(null);
            }}
          >
            <div
              className="dialog-card form-dialog-card is-medium"
              role="dialog"
              aria-modal="true"
              aria-label="匿名点击提交标的票据"
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow mono">CES.035.002</span>
                  <h2>匿名点击提交标的票据</h2>
                  <p>
                    报价单号：<span className="mono">{submitBillsQuote.quoteId}</span>
                    {submitBillsQuote.matchedBranch
                      ? ` · 匹配对手 ${submitBillsQuote.matchedBranch}`
                      : ""}
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  disabled={Boolean(busyKey)}
                  onClick={() => setSubmitBillsQuote(null)}
                >
                  关闭
                </button>
              </div>

              <form
                className="form-dialog-form"
                onSubmit={(e) => {
                  e.preventDefault();
                  postJson(
                    `/api/trades/anonymous-quotes/${encodeURIComponent(submitBillsQuote.quoteId)}/submit-bills`,
                    {
                      billId: submitBillsPkg ? Number(submitBillsPkg) : null,
                      packageNo: selectedSubmitBill?.packageNo || "",
                    },
                    "已发送 CES.035 提交标的票据",
                  );
                }}
              >
                <div className="form-dialog-body">
                  {modalError && (
                    <div className="notice notice-error" role="alert">
                      <span>{modalError}</span>
                    </div>
                  )}
                  <section className="form-section">
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className="form-section-num is-primary">1</span>
                        <span className="form-section-title">选择质押标的电票</span>
                      </div>
                      <span className="form-section-note">
                        {eligibleBills.length > 0
                          ? `候选可流通电票 ${eligibleBills.length} 张`
                          : "当前暂无可流通电票"}
                      </span>
                    </div>

                    <FilterCombobox
                      id="trade-submit-bills-pkg"
                      label="标的票据包（质押提交）*"
                      variant="dialog"
                      includeEmpty={eligibleBills.length === 0}
                      disabled={eligibleBills.length === 0}
                      emptyLabel="当前暂无可流通电票"
                      value={submitBillsPkg}
                      onChange={setSubmitBillsPkg}
                      options={billOptions}
                    />

                    {renderSelectedBillMeta(selectedSubmitBill)}
                  </section>
                </div>

                <div className="form-dialog-footer">
                  <span
                    className={`form-dialog-footer-hint${
                      !submitBillsPkg ? " is-warn" : ""
                    }`}
                  >
                    {!submitBillsPkg
                      ? "请先选择要质押提交的电票"
                      : "提交后将发送 CES.035.002 并生成 CES.006 成交单与 CAS.001 结算结果"}
                  </span>
                  <div className="dialog-actions">
                    <button
                      type="button"
                      className="ghost"
                      disabled={Boolean(busyKey)}
                      onClick={() => setSubmitBillsQuote(null)}
                    >
                      取消
                    </button>
                    <button
                      type="submit"
                      className="dialog-confirm"
                      disabled={!submitBillsPkg || Boolean(busyKey)}
                    >
                      {busyKey ? "提交中…" : "确认提交 (CES.035)"}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      <datalist id="trade-active-participants">
        {activeParticipants.map((p) => (
          <option
            key={p.participantCode}
            value={p.participantCode}
            label={`${p.participantName || p.participantCode}（渠道 ${p.channelCode || "-"}）`}
          />
        ))}
      </datalist>

      <MessageDetailDrawer
        open={Boolean(messageDetail) || messageLoading}
        loading={messageLoading}
        detail={messageDetail}
        onClose={() => setMessageDetail(null)}
        copyXml={copyXml}
        downloadXml={downloadXml}
        onOpenBill={onOpenBill}
        headerExtra={
          onOpenMessage && messageDetail?.message?.id ? (
            <button
              type="button"
              className="ghost"
              onClick={() => {
                const id = messageDetail.message.id;
                setMessageDetail(null);
                onOpenMessage(id);
              }}
            >
              在报文查询中打开 →
            </button>
          ) : null
        }
      />

      <BillCirculationGraphModal
        open={Boolean(graphDealId)}
        dealId={graphDealId}
        onClose={() => setGraphDealId(null)}
        onOpenMessage={onOpenMessage}
        copyText={copyXml}
      />

      <MessageTraceSwimlaneModal
        open={Boolean(traceTarget)}
        businessCaseId={traceTarget?.businessCaseId ?? null}
        messageInstanceId={traceTarget?.messageInstanceId ?? null}
        onClose={() => setTraceTarget(null)}
        onOpenMessage={onOpenMessage}
        copyText={copyXml}
      />
    </div>
  );
}
