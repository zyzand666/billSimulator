import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { parseResponsesParallel } from "../api/client";
import { BillPackageLink } from "../components/BillPackageLink";
import { FilterCombobox } from "../components/FilterCombobox";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { BillCirculationGraphModal } from "../components/BillCirculationGraph";
import { MessageTraceSwimlaneModal } from "../components/MessageTraceSwimlaneModal";
import { RediscountArenaWorkspace } from "../components/RediscountArenaWorkspace";
import { TradeFormulaAbacus } from "../components/TradeFormulaAbacus";
import { TimeCell } from "../components/TimeCell";
import { BILL_TYPE_LABELS } from "../constants/labels";
import { daysBetween } from "../utils/dates";
import { formatAmount } from "../utils/formatters";
import { formatSubrange } from "../utils/subrange";
import "../styles/tradeLegacy.css";

const REDISCOUNT_BUSI_LABELS = {
  RBT01: "再贴现买断",
  RBT02: "再贴现质押式回购",
};

const REDISCOUNT_STATUS_LABELS = {
  PENDING_ACCEPT: "待人行受理审批",
  RETURNED: "人行退回机构",
  ABNORMAL: "异常/超时终止",
  DEAL_DONE: "已成交",
  VOIDED: "已作废",
};

const AUTH_TYPE_LABELS = {
  2: "2 · 授信余额",
  3: "3 · 授信当月累计发生额",
};

const ACTION_CARDS = [
  {
    key: "CES020",
    code: "CES.020.002",
    title: "再贴现质押式回购申请",
    badge: "RBT02",
    description: "申请机构向人行发起再贴现质押式回购，审批通过下发 CES.021 并置已质押，退回下发 CES.024",
  },
  {
    key: "CES022",
    code: "CES.022.002",
    title: "再贴现买断申请",
    badge: "RBT01",
    description: "申请机构向人行发起再贴现买断申请（仅支持 ST02），审批通过下发 CES.023 并过户至人行",
  },
  {
    key: "CES026",
    code: "CES.026.002",
    title: "人行再贴现授信通知",
    badge: "人行下发",
    description: "模拟人行主动调整机构再贴现授信余额/当月累计发生额，并向目标渠道下发 CES.026",
  },
  {
    key: "CES027",
    code: "CES.027.002",
    title: "人行受理关系通知",
    badge: "人行下发",
    description: "模拟人行新增或删除与申请机构的再贴现受理对应关系，并向目标渠道下发 CES.027",
  },
];

function toneForApplyStatus(status) {
  if (status === "DEAL_DONE") return "status-completed";
  if (["VOIDED", "RETURNED", "ABNORMAL"].includes(status)) return "status-rejected";
  return "status-pending";
}

function formatRatePercent(rate) {
  const text = String(rate ?? "").trim();
  if (!text) return "-";
  const num = Number(text);
  return Number.isFinite(num) ? `${(num * 100).toFixed(2)}%` : "-";
}

function renderSelectedBillMeta(bill) {
  if (!bill) return null;
  return (
    <div className="initiation-bill-meta">
      <span>
        <b>票据包号</b>
        <span className="mono">{bill.packageNo}</span>
      </span>
      <span>
        <b>子票区间</b>
        <span className="mono">{formatSubrange(bill.subrange)}</span>
      </span>
      <span>
        <b>票面金额</b>
        <span className="mono">¥{formatAmount(bill.faceAmount)}</span>
      </span>
      <span>
        <b>票据种类</b>
        {BILL_TYPE_LABELS[bill.billType] ?? bill.billType ?? "-"}
      </span>
      <span>
        <b>持票机构</b>
        <span className="mono">
          {bill.holderParticipantCode || "-"}
          {bill.holderChannelCode ? `（渠道 ${bill.holderChannelCode}）` : ""}
        </span>
      </span>
      <span>
        <b>票面到期日</b>
        <span className="mono">{bill.dueDate || "-"}</span>
      </span>
    </div>
  );
}

const DEFAULT_PBOC_PARTICIPANT = {
  participantCode: "900000001",
  name: "中国人民银行",
  fullName: "中国人民银行再贴现中心",
  channelCode: "900001",
  branchClass: "101",
  systemBankCode: "001100000001",
  internal: true,
  pboc: true,
};

export function RediscountPage({
  refreshTick = 0,
  onOpenBill,
  onOpenMessage,
  copyXml,
  downloadXml,
  showNotice,
}) {
  const [pageView, setPageView] = useState("arena");
  const [activeTab, setActiveTab] = useState("applies");
  const [ledgerKeyword, setLedgerKeyword] = useState("");
  const [ledgerStatus, setLedgerStatus] = useState("");
  const [applies, setApplies] = useState([]);
  const [credits, setCredits] = useState([]);
  const [relations, setRelations] = useState([]);
  const [tradeBills, setTradeBills] = useState([]);
  const [eligibleBills, setEligibleBills] = useState([]);
  const [participants, setParticipants] = useState([]);
  const [pbocParticipant, setPbocParticipant] = useState(DEFAULT_PBOC_PARTICIPANT);
  const [businessDate, setBusinessDate] = useState("");
  const [loading, setLoading] = useState(false);
  const [busyKey, setBusyKey] = useState(null);
  const [graphDealId, setGraphDealId] = useState(null);
  const [traceTarget, setTraceTarget] = useState(null);

  const DEFAULT_REJECT_FORM = {
    acptUsrId: "PBOC01",
    acptUsrName: "人行受理审核员",
    acptUsrNote: "请补充影像批次号或调整标的票据后重新提交",
    completeUsrId: "",
    completeUsrName: "",
    completeUsrNote: "",
    approvalUsrId: "",
    approvalUsrName: "",
    approvalUsrNote: "",
  };
  const [modalAction, setModalAction] = useState(null);
  const [formState, setFormState] = useState({});
  const [modalError, setModalError] = useState("");
  const [rejectTarget, setRejectTarget] = useState(null);
  const [rejectForm, setRejectForm] = useState(DEFAULT_REJECT_FORM);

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
        const responses = await Promise.all([
          fetch("/api/trades/rediscount/applies", { signal: controller.signal }),
          fetch("/api/trades/rediscount/credits", { signal: controller.signal }),
          fetch("/api/trades/rediscount/relations", { signal: controller.signal }),
          fetch("/api/trades/eligible-bills", { signal: controller.signal }),
          fetchMeta
            ? fetch("/api/trades/participants", { signal: controller.signal })
            : Promise.resolve(null),
          fetchMeta
            ? fetch("/api/trades/rediscount/pboc", { signal: controller.signal })
            : Promise.resolve(null),
          fetchMeta
            ? fetch("/api/system/business-date", { signal: controller.signal })
            : Promise.resolve(null),
          fetch("/api/trades/bills", { signal: controller.signal }),
        ]);
        const [aData, cData, rData, bData, pData, pbocData, dtData, tbData] =
          await parseResponsesParallel(responses);
        if (controller.signal.aborted) return;
        // 统一并行解析并在同步块内提交，避免串行 await 触发 8 次连续整页重绘
        if (aData !== null) setApplies(aData);
        if (cData !== null) setCredits(cData);
        if (rData !== null) setRelations(rData);
        if (bData !== null) setEligibleBills(bData);
        if (pData !== null) {
          setParticipants(pData);
          metadataLoadedRef.current = true;
        }
        if (pbocData?.participantCode) {
          setPbocParticipant(pbocData);
        }
        if (dtData !== null) {
          setBusinessDate(dtData.businessDate || "");
        }
        if (tbData !== null) setTradeBills(tbData);
      } catch (err) {
        if (err?.name === "AbortError") return;
        if (!silent) {
          showNotice?.(`加载再贴现台账失败：${err.message || "网络异常"}`);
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

  const anyModalOpen = Boolean(modalAction || rejectTarget);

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
          setRejectTarget(null);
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

  const derivedRbt01Days = useMemo(() => {
    if (modalAction?.key !== "CES022" || !selectedModalBill?.dueDate) return null;
    return daysBetween(businessDate, selectedModalBill.dueDate);
  }, [modalAction, selectedModalBill, businessDate]);

  const rediscountPreview = useMemo(() => {
    if (!modalAction || (modalAction.key !== "CES020" && modalAction.key !== "CES022")) {
      return null;
    }
    if (!selectedModalBill) return null;
    const isPledge = modalAction.key === "CES020";
    const baseAmt = isPledge
      ? Number(formState.buyAmount || selectedModalBill.faceAmount || 0)
      : Number(selectedModalBill.faceAmount || 0);
    const rate = Number(formState.tradeRate || 0);
    const days = isPledge
      ? Number(formState.tenorDays || 30)
      : (derivedRbt01Days ?? Number(formState.tenorDays || 30));
    if (!Number.isFinite(baseAmt) || baseAmt <= 0 || !Number.isFinite(rate) || days <= 0) {
      return null;
    }
    const payInt = Number(((baseAmt * rate * days) / 360).toFixed(2));
    const setAmt = Number((baseAmt - payInt).toFixed(2));
    return {
      principal: baseAmt,
      rate,
      days,
      payInt,
      setAmt,
      setAmt2: isPledge ? Number(baseAmt.toFixed(2)) : null,
    };
  }, [modalAction, selectedModalBill, formState, derivedRbt01Days]);

  const modalValidation = useMemo(() => {
    if (!modalAction) return { blocked: false, hint: "" };
    if (modalAction.key === "CES020" || modalAction.key === "CES022") {
      if (!formState.packageNo) {
        return { blocked: true, hint: "请先选择可流通的标的票据包" };
      }
      if (!String(formState.cpBranch ?? "").trim()) {
        return { blocked: true, hint: "请填写 9 位人行机构参与者代码" };
      }
      if (modalAction.key === "CES020") {
        if (!String(formState.buyAmount ?? "").trim()) {
          return { blocked: true, hint: "请填写回购金额" };
        }
        if (!String(formState.tenorDays ?? "").trim()) {
          return { blocked: true, hint: "请填写回购期限（天）" };
        }
      }
      if (!String(formState.tradeRate ?? "").trim()) {
        return { blocked: true, hint: "请填写再贴现利率" };
      }
      return {
        blocked: false,
        hint:
          formState.actType === "1"
            ? "修改重发将关联原申请单号并重新进入「待人行受理审批」状态"
            : "提交后可在申请单台账模拟「人行同意」或「人行退回 (CES.024)」",
      };
    }
    if (modalAction.key === "CES026") {
      if (!String(formState.branchCode ?? "").trim()) {
        return { blocked: true, hint: "请填写 9 位被授信机构参与者代码" };
      }
      if (!String(formState.targetChannelCode ?? "").trim()) {
        return { blocked: true, hint: "请填写 6 位目标接收渠道代码" };
      }
      if (!String(formState.authAmount ?? "").trim()) {
        return { blocked: true, hint: "请填写再贴现授信额度" };
      }
      return {
        blocked: false,
        hint: "下发 CES.026.002 后将同步更新授信台账，外部渠道自动生成异步下行任务",
      };
    }
    if (modalAction.key === "CES027") {
      if (!String(formState.cpBranchCode ?? "").trim()) {
        return { blocked: true, hint: "请填写 9 位人行机构参与者代码" };
      }
      if (!String(formState.branchCode ?? "").trim()) {
        return { blocked: true, hint: "请填写 9 位申请机构参与者代码" };
      }
      if (!String(formState.targetChannelCode ?? "").trim()) {
        return { blocked: true, hint: "请填写 6 位目标接收渠道代码" };
      }
      return {
        blocked: false,
        hint: "下发 CES.027.002 后将同步更新受理关系台账，外部渠道自动生成异步下行任务",
      };
    }
    return { blocked: false, hint: "确认关键要素无误后即可发送" };
  }, [modalAction, formState]);

  const rejectBlocked =
    !String(rejectForm.acptUsrId ?? "").trim() ||
    !String(rejectForm.acptUsrName ?? "").trim() ||
    !String(rejectForm.acptUsrNote ?? "").trim();

  const filteredApplies = useMemo(() => {
    const kw = ledgerKeyword.trim().toLowerCase();
    return applies.filter((row) => {
      if (ledgerStatus && row.applyStatus !== ledgerStatus) return false;
      if (!kw) return true;
      return [
        row.applyId,
        row.applyRelId,
        row.dealId,
        row.packageNo,
        row.rqBranch,
        row.cpBranch,
        row.businessType,
      ].some((v) => String(v ?? "").toLowerCase().includes(kw));
    });
  }, [applies, ledgerKeyword, ledgerStatus]);

  const filteredCredits = useMemo(() => {
    const kw = ledgerKeyword.trim().toLowerCase();
    return credits.filter((row) => {
      if (!kw) return true;
      return [row.branchCode, row.authType].some((v) =>
        String(v ?? "").toLowerCase().includes(kw),
      );
    });
  }, [credits, ledgerKeyword]);

  const filteredRelations = useMemo(() => {
    const kw = ledgerKeyword.trim().toLowerCase();
    return relations.filter((row) => {
      if (!kw) return true;
      return [row.cpBranchCode, row.branchCode, row.relationStatus].some((v) =>
        String(v ?? "").toLowerCase().includes(kw),
      );
    });
  }, [ledgerKeyword, relations]);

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

  const openActionModal = (card, modifyApply = null) => {
    setModalError("");
    const matchedBill =
      modifyApply &&
      (eligibleBills.find(
        (b) =>
          (modifyApply.billId != null && String(b.id) === String(modifyApply.billId)) ||
          (modifyApply.packageNo &&
            b.packageNo === modifyApply.packageNo &&
            (!modifyApply.subrange || b.subrange === modifyApply.subrange)),
      ) ||
        eligibleBills.find(
          (b) =>
            b.holderParticipantCode === modifyApply.rqBranch &&
            Number(b.faceAmount) === Number(modifyApply.sumAmount),
        ));
    const firstBill = matchedBill || eligibleBills[0];
    const primaryApplicant =
      participants.find((p) => p.participantCode === firstBill?.holderParticipantCode) ||
      activeParticipants[0] ||
      { participantCode: "100000001", channelCode: "100000" };
    const fixedPbocCode = pbocParticipant?.participantCode || DEFAULT_PBOC_PARTICIPANT.participantCode;
    setModalAction(card);
    if (card.key === "CES020" || card.key === "CES022") {
      const rbt01Days =
        card.key === "CES022" && firstBill?.dueDate
          ? daysBetween(businessDate, firstBill.dueDate)
          : null;
      setFormState({
        businessType: card.key === "CES020" ? "RBT02" : "RBT01",
        actType: modifyApply ? "1" : "0",
        applyId: modifyApply?.applyId || "",
        applyRelId: modifyApply?.applyRelId || "",
        billId: firstBill?.id != null ? String(firstBill.id) : "",
        packageNo: firstBill?.packageNo || "",
        cpBranch: modifyApply?.cpBranch || fixedPbocCode,
        buyAmount: modifyApply?.buyAmount
          ? String(modifyApply.buyAmount)
          : firstBill?.faceAmount
            ? String(firstBill.faceAmount)
            : "100000.00",
        tenorDays:
          card.key === "CES022"
            ? String(rbt01Days ?? modifyApply?.tenorDays ?? 30)
            : modifyApply?.tenorDays
              ? String(modifyApply.tenorDays)
              : "30",
        tradeRate: modifyApply?.tradeRate ? String(modifyApply.tradeRate) : "0.020000",
        settlementMode: card.key === "CES022" ? "ST02" : modifyApply?.settlementMode || "ST02",
      });
    } else if (card.key === "CES026") {
      setFormState({
        branchCode: primaryApplicant.participantCode,
        targetChannelCode: primaryApplicant.channelCode || "100000",
        authType: "2",
        authAmount: "5000000.00",
        isValid: "1",
      });
    } else if (card.key === "CES027") {
      setFormState({
        tpMk: "0",
        cpBranchCode: fixedPbocCode,
        branchCode: primaryApplicant.participantCode,
        targetChannelCode: primaryApplicant.channelCode || "100000",
      });
    }
  };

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
      const desc =
        data.detail ||
        data.resultMessage ||
        data.dealId ||
        data.applyRelId ||
        data.messageCode ||
        data.businessStatus ||
        "执行成功";
      showNotice?.(`${successHint}（${desc}）`);
      setModalAction(null);
      setRejectTarget(null);
      setModalError("");
      await loadAll();
      return true;
    } catch (err) {
      const msg = `操作失败：${err.message}`;
      setModalError(msg);
      showNotice?.(msg);
      return false;
    } finally {
      setBusyKey(null);
    }
  };

  const handleSubmitModal = async (event) => {
    event.preventDefault();
    if (!modalAction) return;
    if (modalAction.key === "CES020" || modalAction.key === "CES022") {
      const effectiveTenor =
        modalAction.key === "CES022"
          ? (derivedRbt01Days ?? Number(formState.tenorDays || 30))
          : Number(formState.tenorDays || 30);
      await postJson(
        "/api/trades/rediscount/applies",
        {
          businessType: formState.businessType,
          actType: formState.actType,
          applyId: formState.applyId,
          applyRelId: formState.applyRelId,
          billId: formState.billId ? Number(formState.billId) : null,
          packageNo: formState.packageNo,
          cpBranch: formState.cpBranch,
          buyAmount: formState.buyAmount,
          tenorDays: effectiveTenor,
          tradeRate: formState.tradeRate,
          settlementMode: modalAction.key === "CES022" ? "ST02" : formState.settlementMode,
        },
        formState.actType === "1" ? "再贴现修改重发已提交" : `${modalAction.title}已提交`,
      );
      setActiveTab("applies");
    } else if (modalAction.key === "CES026") {
      await postJson(
        "/api/trades/rediscount/credit-notice",
        {
          branchCode: formState.branchCode,
          targetChannelCode: formState.targetChannelCode,
          authType: formState.authType,
          authAmount: formState.authAmount,
          isValid: formState.isValid,
        },
        "已下发 CES.026 再贴现授信通知",
      );
      setActiveTab("credits");
    } else if (modalAction.key === "CES027") {
      await postJson(
        "/api/trades/rediscount/relation-notice",
        {
          tpMk: formState.tpMk,
          cpBranchCode: formState.cpBranchCode,
          branchCode: formState.branchCode,
          targetChannelCode: formState.targetChannelCode,
        },
        "已下发 CES.027 再贴现受理关系通知",
      );
      setActiveTab("relations");
    }
  };

  const pendingApplyCount = useMemo(
    () => applies.filter((a) => a.applyStatus === "PENDING_ACCEPT").length,
    [applies],
  );
  const returnedApplyCount = useMemo(
    () => applies.filter((a) => a.applyStatus === "RETURNED").length,
    [applies],
  );
  const doneApplyCount = useMemo(
    () => applies.filter((a) => a.applyStatus === "DEAL_DONE").length,
    [applies],
  );

  return (
    <div className="trade-console-page">
      {pageView === "arena" ? (
        <RediscountArenaWorkspace
          participants={participants}
          pbocParticipant={pbocParticipant}
          eligibleBills={eligibleBills}
          applies={applies}
          credits={credits}
          relations={relations}
          tradeBills={tradeBills}
          businessDate={businessDate}
          busyKey={busyKey}
          refreshTick={refreshTick}
          postJson={postJson}
          onOpenBill={onOpenBill}
          onOpenTrace={setTraceTarget}
          onOpenMessageDrawer={openMessageDrawer}
          ledgerCount={applies.length}
          onSwitchToLedger={() => setPageView("ledger")}
        />
      ) : (
        <>
          <div className="trade-view-switcher-bar">
            <div className="trade-view-switcher-left">
              <div className="trade-view-switcher-tabs" role="tablist" aria-label="再贴现视图模式">
                <button
                  type="button"
                  role="tab"
                  aria-selected={false}
                  className="trade-view-tab"
                  onClick={() => setPageView("arena")}
                >
                  商行 ↔ 人行双屏审批台
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={true}
                  className="trade-view-tab is-active"
                >
                  完整台账与通知（{applies.length}）
                </button>
              </div>
              <span className="trade-view-summary">
                待审 <b>{pendingApplyCount}</b> 笔 · 退回 <b>{returnedApplyCount}</b> 笔 · 已成交{" "}
                <b>{doneApplyCount}</b> 笔 · 可再贴现电票 <b>{eligibleBills.length}</b> 张
              </span>
            </div>
          </div>

          <section className="panel trade-launch-panel" data-guide="rediscount-actions">
        <div className="panel-head-inline">
          <div>
            <h2>发起再贴现业务与人行通知</h2>
            <p className="panel-subtitle">
              覆盖再贴现质押式回购（CES.020/021）、再贴现买断（CES.022/023）、人行审批退回（CES.024）、作废（CES.025）及人行授信/受理关系通知（CES.026/027）
            </p>
          </div>
          <span className="pill-badge">4 个再贴现入口</span>
        </div>

        <div className="trade-action-grid is-four">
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
        <div className="trade-tab-bar" role="tablist" aria-label="再贴现台账分类">
          {[
            ["applies", `再贴现申请单 (${applies.length})`],
            ["credits", `再贴现授信台账 (${credits.length})`],
            ["relations", `受理关系台账 (${relations.length})`],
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
          <label className="filter-field" htmlFor="rediscount-ledger-keyword">
            <span>搜索申请单 / 成交单 / 机构 / 票据包号</span>
            <input
              id="rediscount-ledger-keyword"
              className="mono"
              value={ledgerKeyword}
              onChange={(e) => setLedgerKeyword(e.target.value)}
              placeholder="申请单号、关联号、成交单号或 9 位机构码"
              autoComplete="off"
            />
          </label>
          {activeTab === "applies" && (
            <FilterCombobox
              id="rediscount-ledger-status"
              label="申请状态"
              value={ledgerStatus}
              onChange={setLedgerStatus}
              emptyLabel="全部状态"
              options={Object.entries(REDISCOUNT_STATUS_LABELS).map(
                ([code, label]) => ({
                  value: code,
                  primary: label,
                  secondary: code,
                }),
              )}
            />
          )}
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

        {loading && applies.length === 0 ? (
          <p className="empty">正在加载再贴现台账...</p>
        ) : null}

        {activeTab === "applies" && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>申请单 / 类型</th>
                  <th>申请机构 → 人行</th>
                  <th>总额 / 回购金额</th>
                  <th>期限利率 / 结算日</th>
                  <th>状态</th>
                  <th>成交单 / 退回意见</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {filteredApplies.length === 0 ? (
                  <tr>
                    <td colSpan={7} className="empty">
                      {applies.length === 0
                        ? "暂无再贴现申请单，可点击上方卡片发起 CES.020 或 CES.022"
                        : "当前筛选条件下没有匹配的再贴现申请单"}
                    </td>
                  </tr>
                ) : (
                  filteredApplies.map((row) => (
                    <tr key={row.id}>
                      <td>
                        <div className="mono">{row.applyId}</div>
                        <div style={{ display: "flex", gap: 6, alignItems: "center", marginTop: 2 }}>
                          <span className="trade-type-chip">
                            {REDISCOUNT_BUSI_LABELS[row.businessType] ?? row.businessType}
                          </span>
                          {row.applyRelId ? (
                            <span className="mono muted" style={{ fontSize: 11 }}>
                              关联 {row.applyRelId}
                            </span>
                          ) : null}
                        </div>
                        {row.packageNo && onOpenBill && (
                          <div style={{ marginTop: 2 }}>
                            <BillPackageLink
                              packageNo={row.packageNo}
                              subrange={row.subrange}
                              onOpenBill={onOpenBill}
                            />
                          </div>
                        )}
                      </td>
                      <td className="mono">
                        <div>{row.rqBranch}</div>
                        <div className="muted" style={{ fontSize: 11 }}>
                          → {row.cpBranch}
                        </div>
                      </td>
                      <td className="mono">
                        <div>{formatAmount(row.sumAmount)}</div>
                        {row.buyAmount ? (
                          <div className="muted" style={{ fontSize: 11 }}>
                            回购 {formatAmount(row.buyAmount)}
                          </div>
                        ) : null}
                      </td>
                      <td className="mono" title={String(row.tradeRate ?? "")}>
                        <div>
                          {row.tenorDays} 天 · {formatRatePercent(row.tradeRate)}
                        </div>
                        <div className="muted" style={{ fontSize: 11 }}>
                          {row.firstSettlementDate}
                          {row.secondSettlementDate ? ` → ${row.secondSettlementDate}` : ""}
                        </div>
                      </td>
                      <td>
                        <span className={`pill ${toneForApplyStatus(row.applyStatus)}`}>
                          {REDISCOUNT_STATUS_LABELS[row.applyStatus] ?? row.applyStatus}
                        </span>
                      </td>
                      <td
                        style={{ maxWidth: 160, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}
                        title={row.dealId || row.acptUsrNote || ""}
                      >
                        {row.dealId ? (
                          <span className="mono">{row.dealId}</span>
                        ) : row.acptUsrNote ? (
                          <span className="muted">{row.acptUsrNote}</span>
                        ) : (
                          "-"
                        )}
                      </td>
                      <td>
                        <div className="operation-group compact-actions trade-row-actions">
                          {row.applyStatus === "PENDING_ACCEPT" && (
                            <>
                              <button
                                type="button"
                                className="ghost"
                                disabled={Boolean(busyKey)}
                                onClick={() =>
                                  postJson(
                                    `/api/trades/rediscount/applies/${encodeURIComponent(row.applyId)}/approve`,
                                    {},
                                    row.businessType === "RBT02"
                                      ? "人行审批通过并下发 CES.021"
                                      : "人行审批通过并下发 CES.023",
                                  )
                                }
                              >
                                人行同意
                              </button>
                              <button
                                type="button"
                                className="ghost danger-action"
                                disabled={Boolean(busyKey)}
                                onClick={() => {
                                  setModalError("");
                                  setRejectForm({ ...DEFAULT_REJECT_FORM });
                                  setRejectTarget(row);
                                }}
                              >
                                人行退回 (CES.024)
                              </button>
                            </>
                          )}
                          {row.applyStatus === "RETURNED" && (
                            <>
                              <button
                                type="button"
                                className="ghost"
                                disabled={Boolean(busyKey)}
                                onClick={() =>
                                  openActionModal(
                                    row.businessType === "RBT02"
                                      ? ACTION_CARDS[0]
                                      : ACTION_CARDS[1],
                                    row,
                                  )
                                }
                              >
                                修改重发
                              </button>
                              <button
                                type="button"
                                className="ghost danger-action"
                                disabled={Boolean(busyKey)}
                                onClick={() =>
                                  postJson(
                                    `/api/trades/rediscount/applies/${encodeURIComponent(row.applyId)}/void`,
                                    { note: "前端作废已退回再贴现申请" },
                                    "已发送 CES.025 作废申请",
                                  )
                                }
                              >
                                作废 (CES.025)
                              </button>
                            </>
                          )}
                          {row.dealId && (
                            <button
                              type="button"
                              className="gt-trigger-btn is-compact"
                              onClick={() => setGraphDealId(row.dealId)}
                              title="打开该笔再贴现的流转与 DVP 交易关系图"
                            >
                              交易图谱
                            </button>
                          )}
                          {(row.businessCaseId ||
                            row.responseMessageInstanceId ||
                            row.applicationMessageInstanceId) && (
                            <button
                              type="button"
                              className="gt-trigger-btn is-compact"
                              onClick={() =>
                                setTraceTarget({
                                  businessCaseId: row.businessCaseId ?? null,
                                  messageInstanceId: row.businessCaseId
                                    ? null
                                    : row.responseMessageInstanceId ||
                                      row.applicationMessageInstanceId,
                                })
                              }
                              title="打开该笔再贴现的实景报文链路泳道"
                            >
                              报文链路
                            </button>
                          )}
                          <button
                            type="button"
                            className="ghost"
                            onClick={() =>
                              openMessageDrawer(
                                row.responseMessageInstanceId ||
                                  row.lastMessageInstanceId ||
                                  row.applicationMessageInstanceId,
                              )
                            }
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

        {activeTab === "credits" && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>机构参与者代码</th>
                  <th>再贴现授信类型</th>
                  <th>授信额度（CNY）</th>
                  <th>是否生效</th>
                  <th>更新时间</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {filteredCredits.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="empty">
                      {credits.length === 0
                        ? "暂无再贴现授信记录，可点击上方「人行再贴现授信通知」下发 CES.026"
                        : "当前筛选条件下没有匹配的授信记录"}
                    </td>
                  </tr>
                ) : (
                  filteredCredits.map((row) => (
                    <tr key={row.id}>
                      <td className="mono">{row.branchCode}</td>
                      <td>{AUTH_TYPE_LABELS[row.authType] ?? row.authType}</td>
                      <td className="mono">{formatAmount(row.authAmount)}</td>
                      <td>
                        <span
                          className={`pill ${
                            row.isValid === "1" ? "status-completed" : "status-rejected"
                          }`}
                        >
                          {row.isValid === "1" ? "生效" : "失效"}
                        </span>
                      </td>
                      <TimeCell value={row.updatedAt} />
                      <td>
                        {row.lastMessageInstanceId ? (
                          <div className="operation-group compact-actions trade-row-actions">
                            <button
                              type="button"
                              className="ghost"
                              onClick={() => openMessageDrawer(row.lastMessageInstanceId)}
                            >
                              看报文
                            </button>
                          </div>
                        ) : (
                          "-"
                        )}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}

        {activeTab === "relations" && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>人行机构参与者代码</th>
                  <th>申请机构参与者代码</th>
                  <th>受理关系状态</th>
                  <th>更新时间</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {filteredRelations.length === 0 ? (
                  <tr>
                    <td colSpan={5} className="empty">
                      {relations.length === 0
                        ? "暂无再贴现受理关系记录，可点击上方「人行受理关系通知」下发 CES.027"
                        : "当前筛选条件下没有匹配的受理关系"}
                    </td>
                  </tr>
                ) : (
                  filteredRelations.map((row) => (
                    <tr key={row.id}>
                      <td className="mono">{row.cpBranchCode}</td>
                      <td className="mono">{row.branchCode}</td>
                      <td>
                        <span
                          className={`pill ${
                            row.relationStatus === "ACTIVE" ? "status-completed" : "status-rejected"
                          }`}
                        >
                          {row.relationStatus === "ACTIVE" ? "有效受理关系" : "已删除"}
                        </span>
                      </td>
                      <TimeCell value={row.updatedAt} />
                      <td>
                        {row.lastMessageInstanceId ? (
                          <div className="operation-group compact-actions trade-row-actions">
                            <button
                              type="button"
                              className="ghost"
                              onClick={() => openMessageDrawer(row.lastMessageInstanceId)}
                            >
                              看报文
                            </button>
                          </div>
                        ) : (
                          "-"
                        )}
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
                  <span className="form-dialog-eyebrow mono">{modalAction.code}</span>
                  <h2>
                    {formState.actType === "1"
                      ? `${modalAction.title}（修改重发）`
                      : modalAction.title}
                  </h2>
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
                  {(modalAction.key === "CES020" || modalAction.key === "CES022") && (
                    <>
                      {formState.actType === "1" && (
                        <div className="form-info-banner">
                          正在基于人行退回记录发起修改重发（ActType=1），将沿用原申请单编号与修改关联号重新报送人行审批。
                        </div>
                      )}

                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">标的票据与受理人行</span>
                          </div>
                          <span className="form-section-note">
                            {eligibleBills.length > 0
                              ? `已筛选 ${eligibleBills.length} 张可流通电票（ME02）`
                              : "当前暂无可流通电票"}
                          </span>
                        </div>

                        {formState.actType === "1" && (
                          <div className="form-section-grid cols-2">
                            <label className="dialog-field">
                              <span>原申请单编号（ApplyId）</span>
                              <input className="mono" value={formState.applyId} readOnly />
                            </label>
                            <label className="dialog-field">
                              <span>修改关联号（ApplyRelId）</span>
                              <input className="mono" value={formState.applyRelId} readOnly />
                            </label>
                          </div>
                        )}

                        <FilterCombobox
                          id="rediscount-bill"
                          label="标的票据包（已收票 · 可流通电票）*"
                          variant="dialog"
                          includeEmpty={eligibleBills.length === 0}
                          disabled={eligibleBills.length === 0}
                          emptyLabel="当前暂无可流通电票"
                          value={formState.billId ?? ""}
                          onChange={(selectedId) => {
                            const bill = eligibleBills.find(
                              (b) => String(b.id) === String(selectedId),
                            );
                            const nextDays =
                              modalAction.key === "CES022" && bill?.dueDate
                                ? daysBetween(businessDate, bill.dueDate)
                                : null;
                            setFormState((prev) => ({
                              ...prev,
                              billId: selectedId,
                              packageNo: bill?.packageNo || "",
                              buyAmount: bill?.faceAmount
                                ? String(bill.faceAmount)
                                : prev.buyAmount,
                              tenorDays: nextDays ? String(nextDays) : prev.tenorDays,
                            }));
                          }}
                          options={billOptions}
                        />

                        {renderSelectedBillMeta(selectedModalBill)}

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <span>受理人行机构（固定专用内部渠道）*</span>
                            <div className="rd-pboc-modal-locked">
                              <strong className="rd-pboc-modal-name">
                                {pbocParticipant.name}
                              </strong>
                              <span className="mono rd-pboc-modal-code">
                                {formState.cpBranch || pbocParticipant.participantCode}
                              </span>
                              <span className="rd-pboc-fixed-badge">
                                渠道 {pbocParticipant.channelCode}
                              </span>
                            </div>
                            <small className="dialog-field-hint">
                              系统内置再贴现专用内部人行渠道，固定受理且不参与其他票据业务
                            </small>
                          </div>

                          <div className="dialog-field">
                            <span>结算方式 *</span>
                            {modalAction.key === "CES022" ? (
                              <>
                                <div className="form-segmented" role="radiogroup" aria-label="再贴现买断结算方式">
                                  <button
                                    type="button"
                                    role="radio"
                                    aria-checked={true}
                                    className="form-seg-btn is-active"
                                  >
                                    ST02 · 纯票过户 / FOP（RBT01 固定）
                                  </button>
                                </div>
                                <small className="dialog-field-hint">
                                  按 CPES V1.4 XSD 规范，再贴现买断（CES.022）仅允许 ST02 纯票过户 / 线下清算（FOP）
                                </small>
                              </>
                            ) : (
                              <div
                                className="form-segmented"
                                role="radiogroup"
                                aria-label="再贴现结算方式"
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
                                  ST02 · FOP / ACS 线下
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
                                  ST01 · DVP 票款对付
                                </button>
                              </div>
                            )}
                          </div>
                        </div>
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">金额、期限与利率定价</span>
                          </div>
                          <span className="form-section-note">
                            {modalAction.key === "CES020"
                              ? "RBT02 再贴现质押式回购"
                              : "RBT01 再贴现买断 · 剩余期限按票面到期日自动核算"}
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          {modalAction.key === "CES020" && (
                            <div className="dialog-field">
                              <div className="form-field-label-row">
                                <label htmlFor="rediscount-buy-amount">回购金额（元）*</label>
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
                                id="rediscount-buy-amount"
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

                          <div className="dialog-field">
                            <div className="form-field-label-row">
                              <label htmlFor="rediscount-tenor-days">
                                {modalAction.key === "CES020"
                                  ? "回购期限（天）*"
                                  : "剩余期限（天 · 自动核算）"}
                              </label>
                              {modalAction.key === "CES020" && (
                                <div className="form-inline-chips">
                                  {["7", "30", "90", "180"].map((days) => (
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
                              )}
                            </div>
                            <input
                              id="rediscount-tenor-days"
                              type="number"
                              min="1"
                              max="365"
                              readOnly={modalAction.key === "CES022"}
                              value={
                                modalAction.key === "CES022"
                                  ? String(derivedRbt01Days ?? formState.tenorDays ?? "")
                                  : formState.tenorDays
                              }
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  tenorDays: e.target.value,
                                }))
                              }
                              required
                            />
                          </div>

                          <div className="dialog-field">
                            <div className="form-field-label-row">
                              <label htmlFor="rediscount-rate">
                                再贴现年利率（0–1 小数）*
                              </label>
                              <span className="form-rate-preview">
                                ≈ {formatRatePercent(formState.tradeRate)}
                              </span>
                            </div>
                            <input
                              id="rediscount-rate"
                              className="mono"
                              placeholder="如 0.020000"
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
                        </div>

                        {rediscountPreview && (
                          <TradeFormulaAbacus
                            title="再贴现定价双色实时算盘"
                            basisLabel={
                              modalAction.key === "CES020"
                                ? `RBT02 质押式 · ${rediscountPreview.days} 天`
                                : `RBT01 买断式 · ${rediscountPreview.days} 天`
                            }
                            principalAmount={rediscountPreview.principal}
                            payInt={rediscountPreview.payInt}
                            setAmt={rediscountPreview.setAmt}
                            setAmt2={rediscountPreview.setAmt2}
                            rate={rediscountPreview.rate}
                            days={rediscountPreview.days}
                            principalLabel={modalAction.key === "CES020" ? "回购金额" : "票面本金"}
                            rateLabel="再贴现年利率"
                            daysLabel={modalAction.key === "CES020" ? "回购期限" : "剩余期限"}
                            fieldTargets={{
                              principal: modalAction.key === "CES020" ? "rediscount-buy-amount" : null,
                              rate: "rediscount-rate",
                              days: "rediscount-tenor-days",
                            }}
                          />
                        )}
                      </section>
                    </>
                  )}

                  {modalAction.key === "CES026" && (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">被授信机构与下发渠道</span>
                          </div>
                          <span className="form-section-note">
                            人行主动下发 CES.026.002 至目标渠道
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          <label className="dialog-field">
                            <span>被授信机构参与者代码（9 位）*</span>
                            <input
                              className="mono"
                              maxLength={9}
                              list="rediscount-active-participants"
                              placeholder="选择或输入 9 位机构代码"
                              value={formState.branchCode}
                              onChange={(e) => {
                                const code = e.target.value;
                                const match = participants.find((p) => p.participantCode === code);
                                setFormState((prev) => ({
                                  ...prev,
                                  branchCode: code,
                                  targetChannelCode: match?.channelCode || prev.targetChannelCode,
                                }));
                              }}
                              required
                            />
                          </label>
                          <label className="dialog-field">
                            <span>目标接收渠道代码（6 位）*</span>
                            <input
                              className="mono"
                              maxLength={6}
                              placeholder="如 100000"
                              value={formState.targetChannelCode}
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  targetChannelCode: e.target.value,
                                }))
                              }
                              required
                            />
                          </label>
                        </div>
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">授信类型与额度配置</span>
                          </div>
                          <span className="form-section-note">
                            同步写入本机再贴现授信台账
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <span>再贴现授信类型 *</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="再贴现授信类型"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.authType === "2"}
                                className={`form-seg-btn${
                                  formState.authType === "2" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, authType: "2" }))
                                }
                              >
                                2 · 授信余额
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.authType === "3"}
                                className={`form-seg-btn${
                                  formState.authType === "3" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, authType: "3" }))
                                }
                              >
                                3 · 当月累计发生额
                              </button>
                            </div>
                          </div>

                          <div className="dialog-field">
                            <span>是否生效标志 *</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="是否生效标志"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.isValid === "1"}
                                className={`form-seg-btn${
                                  formState.isValid === "1" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, isValid: "1" }))
                                }
                              >
                                1 · 生效
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.isValid === "0"}
                                className={`form-seg-btn${
                                  formState.isValid === "0" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, isValid: "0" }))
                                }
                              >
                                0 · 失效
                              </button>
                            </div>
                          </div>

                          <div className="dialog-field is-span-full">
                            <div className="form-field-label-row">
                              <label htmlFor="rediscount-auth-amount">
                                再贴现授信额度（元）*
                              </label>
                              <div className="form-inline-chips">
                                {[
                                  ["100万", "1000000.00"],
                                  ["500万", "5000000.00"],
                                  ["1000万", "10000000.00"],
                                  ["5000万", "50000000.00"],
                                ].map(([label, amount]) => (
                                  <button
                                    key={label}
                                    type="button"
                                    className="form-inline-chip"
                                    onClick={() =>
                                      setFormState((prev) => ({
                                        ...prev,
                                        authAmount: amount,
                                      }))
                                    }
                                  >
                                    {label}
                                  </button>
                                ))}
                              </div>
                            </div>
                            <input
                              id="rediscount-auth-amount"
                              type="number"
                              step="0.01"
                              min="0.01"
                              value={formState.authAmount}
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  authAmount: e.target.value,
                                }))
                              }
                              required
                            />
                          </div>
                        </div>
                      </section>
                    </>
                  )}

                  {modalAction.key === "CES027" && (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">操作类型与下发渠道</span>
                          </div>
                          <span className="form-section-note">
                            人行主动下发 CES.027.002 维护再贴现受理对应关系
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <span>操作类型（TpMk）*</span>
                            <div
                              className="form-segmented"
                              role="radiogroup"
                              aria-label="受理关系操作类型"
                            >
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.tpMk === "0"}
                                className={`form-seg-btn${
                                  formState.tpMk === "0" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, tpMk: "0" }))
                                }
                              >
                                0 · 新增受理关系
                              </button>
                              <button
                                type="button"
                                role="radio"
                                aria-checked={formState.tpMk === "1"}
                                className={`form-seg-btn${
                                  formState.tpMk === "1" ? " is-active" : ""
                                }`}
                                onClick={() =>
                                  setFormState((prev) => ({ ...prev, tpMk: "1" }))
                                }
                              >
                                1 · 删除受理关系
                              </button>
                            </div>
                          </div>

                          <label className="dialog-field">
                            <span>目标接收渠道代码（6 位）*</span>
                            <input
                              className="mono"
                              maxLength={6}
                              placeholder="如 100000"
                              value={formState.targetChannelCode}
                              onChange={(e) =>
                                setFormState((prev) => ({
                                  ...prev,
                                  targetChannelCode: e.target.value,
                                }))
                              }
                              required
                            />
                          </label>
                        </div>
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">受理双方机构代码</span>
                          </div>
                          <span className="form-section-note">
                            均为 9 位机构参与者代码
                          </span>
                        </div>

                        <div className="form-section-grid cols-2">
                          <div className="dialog-field">
                            <span>受理人行机构（固定专用内部渠道）*</span>
                            <div className="rd-pboc-modal-locked">
                              <strong className="rd-pboc-modal-name">
                                {pbocParticipant.name}
                              </strong>
                              <span className="mono rd-pboc-modal-code">
                                {formState.cpBranchCode || pbocParticipant.participantCode}
                              </span>
                              <span className="rd-pboc-fixed-badge">
                                渠道 {pbocParticipant.channelCode}
                              </span>
                            </div>
                            <small className="dialog-field-hint">
                              固定为中国再贴现专用人行内部渠道，无需选择其他商业银行
                            </small>
                          </div>
                          <label className="dialog-field">
                            <span>申请机构参与者代码（9 位）*</span>
                            <input
                              className="mono"
                              maxLength={9}
                              list="rediscount-active-participants"
                              placeholder="选择或输入 9 位机构代码"
                              value={formState.branchCode}
                              onChange={(e) => {
                                const code = e.target.value;
                                const match = participants.find((p) => p.participantCode === code);
                                setFormState((prev) => ({
                                  ...prev,
                                  branchCode: code,
                                  targetChannelCode: match?.channelCode || prev.targetChannelCode,
                                }));
                              }}
                              required
                            />
                          </label>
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
                      {busyKey ? "发送中…" : `发送 ${modalAction.code}`}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      {rejectTarget &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(e) => {
              if (e.target === e.currentTarget && !busyKey) setRejectTarget(null);
            }}
          >
            <div
              className="dialog-card form-dialog-card is-medium"
              role="dialog"
              aria-modal="true"
              aria-label="模拟人行审批退回"
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow mono">CES.024.002</span>
                  <h2>模拟人行审批退回</h2>
                  <p>
                    申请单号：<span className="mono">{rejectTarget.applyId}</span>
                    （退回后将生成新的修改关联号供修改重发或作废）
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  disabled={Boolean(busyKey)}
                  onClick={() => setRejectTarget(null)}
                >
                  关闭
                </button>
              </div>

              <form
                className="form-dialog-form"
                onSubmit={(e) => {
                  e.preventDefault();
                  postJson(
                    `/api/trades/rediscount/applies/${encodeURIComponent(rejectTarget.applyId)}/reject`,
                    rejectForm,
                    "人行已退回并下发 CES.024",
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
                        <span className="form-section-title">人行受理/复核/审批退回信息</span>
                      </div>
                      <span className="form-section-note">
                        受理人必填，复核与审批人可选填
                      </span>
                    </div>

                    <div className="form-section-grid cols-2">
                      <label className="dialog-field">
                        <span>受理审核人 ID *</span>
                        <input
                          className="mono"
                          value={rejectForm.acptUsrId}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              acptUsrId: e.target.value,
                            }))
                          }
                          required
                        />
                      </label>
                      <label className="dialog-field">
                        <span>受理审核人名称 *</span>
                        <input
                          value={rejectForm.acptUsrName}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              acptUsrName: e.target.value,
                            }))
                          }
                          required
                        />
                      </label>
                      <label className="dialog-field is-span-full">
                        <span>退回审批意见（AcptUsrNote）*</span>
                        <textarea
                          rows={2}
                          value={rejectForm.acptUsrNote}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              acptUsrNote: e.target.value,
                            }))
                          }
                          required
                        />
                      </label>
                      <label className="dialog-field">
                        <span>复核人 ID（可选）</span>
                        <input
                          className="mono"
                          placeholder="如 PBOC02"
                          value={rejectForm.completeUsrId}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              completeUsrId: e.target.value,
                            }))
                          }
                        />
                      </label>
                      <label className="dialog-field">
                        <span>复核人名称（可选）</span>
                        <input
                          placeholder="如 人行复核员"
                          value={rejectForm.completeUsrName}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              completeUsrName: e.target.value,
                            }))
                          }
                        />
                      </label>
                      <label className="dialog-field is-span-full">
                        <span>复核退回意见（CompleteUsrNote，可选）</span>
                        <input
                          placeholder="填写复核退回说明"
                          value={rejectForm.completeUsrNote}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              completeUsrNote: e.target.value,
                            }))
                          }
                        />
                      </label>
                      <label className="dialog-field">
                        <span>审批人 ID（可选）</span>
                        <input
                          className="mono"
                          placeholder="如 PBOC03"
                          value={rejectForm.approvalUsrId}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              approvalUsrId: e.target.value,
                            }))
                          }
                        />
                      </label>
                      <label className="dialog-field">
                        <span>审批人名称（可选）</span>
                        <input
                          placeholder="如 人行审批主管"
                          value={rejectForm.approvalUsrName}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              approvalUsrName: e.target.value,
                            }))
                          }
                        />
                      </label>
                      <label className="dialog-field is-span-full">
                        <span>审批退回意见（ApprovalUsrNote，可选）</span>
                        <input
                          placeholder="填写审批退回说明"
                          value={rejectForm.approvalUsrNote}
                          onChange={(e) =>
                            setRejectForm((prev) => ({
                              ...prev,
                              approvalUsrNote: e.target.value,
                            }))
                          }
                        />
                      </label>
                    </div>
                  </section>
                </div>

                <div className="form-dialog-footer">
                  <span
                    className={`form-dialog-footer-hint${
                      rejectBlocked ? " is-warn" : ""
                    }`}
                  >
                    {rejectBlocked
                      ? "请补全带 * 的审核人信息与退回意见"
                      : "确认退回后将下发 CES.024.002 并回退申请状态为「人行退回机构」"}
                  </span>
                  <div className="dialog-actions">
                    <button
                      type="button"
                      className="ghost"
                      disabled={Boolean(busyKey)}
                      onClick={() => setRejectTarget(null)}
                    >
                      取消
                    </button>
                    <button
                      type="submit"
                      className="dialog-confirm is-danger"
                      disabled={rejectBlocked || Boolean(busyKey)}
                    >
                      {busyKey ? "处理中…" : "确认退回并下发 CES.024"}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      <datalist id="rediscount-active-participants">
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
