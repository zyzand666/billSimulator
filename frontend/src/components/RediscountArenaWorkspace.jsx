import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  ArenaBillFilterBar,
  EMPTY_ARENA_BILL_FILTER,
  filterArenaBills,
} from "./ArenaBillFilterBar";
import { BillPackageLink } from "./BillPackageLink";
import { FilterCombobox } from "./FilterCombobox";
import { TradeFormulaAbacus } from "./TradeFormulaAbacus";
import { daysBetween } from "../utils/dates";
import { BILL_TYPE_LABELS } from "../constants/labels";
import { formatAmount } from "../utils/formatters";
import { formatSubrange, parseSubrangeNumbers } from "../utils/subrange";
import "../styles/tradeArena.css";
import "../styles/rediscountArena.css";

const REDISCOUNT_BUSI_LABELS = {
  RBT01: "买断式再贴现",
  RBT02: "质押式再贴现",
};

const RECENT_STATUS_META = {
  DEAL_DONE: { label: "已成交", cls: "status-completed" },
  RETURNED: { label: "人行退回", cls: "status-rejected" },
  VOIDED: { label: "已作废", cls: "status-rejected" },
  ABNORMAL: { label: "异常终止", cls: "status-rejected" },
  PENDING_ACCEPT: { label: "待审批", cls: "status-pending" },
};

const QUICK_CREDIT_AMOUNTS = [
  { label: "50万", value: "500000.00" },
  { label: "100万", value: "1000000.00" },
  { label: "500万", value: "5000000.00" },
  { label: "1000万", value: "10000000.00" },
];

const REJECT_NOTE_PRESETS = [
  "请补充影像批次号或调整标的票据后重新提交",
  "申请利率偏离指导水平，请修改利率后重提",
  "标的票据信息待核补，退回商业银行修改",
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

function QuotaMeter({ title, quota, previewAmount }) {
  const configured = Boolean(quota?.configured);
  const used = Number(quota?.usedAmount || 0);
  const limit = Number(quota?.limitAmount || 0);
  const preview = Math.max(0, Number(previewAmount || 0));

  if (!configured) {
    return (
      <div className="rd-quota-card">
        <div className="rd-quota-head">
          <strong>{title}</strong>
          <span className="mono">已用 ¥{formatAmount(used)}</span>
        </div>
        <div className="rd-quota-bar-track" aria-label={title} />
        <div className="rd-quota-unconfigured">未设上限（不限）· 可右侧 CES.026 设额</div>
      </div>
    );
  }

  const projected = used + preview;
  const exceeded = projected > limit;
  const usedPct = limit > 0 ? Math.min(100, (used / limit) * 100) : used > 0 ? 100 : 0;
  const projectedPct =
    limit > 0 ? Math.min(100, (projected / limit) * 100) : projected > 0 ? 100 : 0;
  const previewWidth = Math.max(0, projectedPct - usedPct);
  const exactProjectedPct = limit > 0 ? (projected / limit) * 100 : 0;
  const exceedDiff = Math.max(0, projected - limit);

  return (
    <div className="rd-quota-card">
      <div className="rd-quota-head">
        <strong>{title}</strong>
        <span className="mono">
          ¥{formatAmount(used)} / ¥{formatAmount(limit)}
        </span>
      </div>
      <div className="rd-quota-bar-track" aria-label={title}>
        <div
          className={`rd-quota-bar-used${
            used > limit ? " is-exceeded" : usedPct >= 80 ? " is-high" : ""
          }`}
          style={{ width: `${usedPct}%` }}
        />
        {preview > 0 && (
          <div
            className={`rd-quota-bar-preview${exceeded ? " is-exceeded" : ""}`}
            style={{
              left: `${usedPct}%`,
              width: `${Math.max(previewWidth, exceeded ? Math.max(4, 100 - usedPct) : 1.5)}%`,
            }}
            title={`选票预计新增 ¥${formatAmount(preview)}，提交后合计占 ${exactProjectedPct.toFixed(2)}%`}
          />
        )}
      </div>
      <div className="rd-quota-foot">
        <span className="mono">余 ¥{formatAmount(quota.remainingAmount)}</span>
        {preview > 0 ? (
          exceeded ? (
            <span className="rd-quota-alert">超额 ¥{formatAmount(exceedDiff)}</span>
          ) : (
            <span className="mono" style={{ color: "#b45309", fontWeight: 700 }}>
              预占后 {exactProjectedPct.toFixed(1)}%
            </span>
          )
        ) : (
          <span>选票预览预占</span>
        )}
      </div>
    </div>
  );
}

/**
 * 再贴现双屏审批与授信总控台（方案 A：单行命令带 + 融合席位顶栏 + 并排授信卡 + 紧凑表行票池 + 语义定宽工单）。
 */
export function RediscountArenaWorkspace({
  participants = [],
  pbocParticipant = null,
  eligibleBills = [],
  applies = [],
  credits = [],
  relations = [],
  tradeBills = [],
  businessDate = "",
  busyKey = null,
  refreshTick = 0,
  postJson,
  onOpenBill,
  onOpenTrace,
  onOpenMessageDrawer,
  ledgerCount = 0,
  onSwitchToLedger,
}) {
  const [selectedBankBranch, setSelectedBankBranch] = useState("");
  const [productType, setProductType] = useState("RBT02");
  const [manualPboc, setManualPboc] = useState(true);

  const [quotaSummary, setQuotaSummary] = useState(null);
  const [quotaLoading, setQuotaLoading] = useState(false);

  // 左栏选票与快捷申请状态
  const [selectedBillId, setSelectedBillId] = useState("");
  const [billFilter, setBillFilter] = useState(EMPTY_ARENA_BILL_FILTER);
  const [buyAmount, setBuyAmount] = useState("");
  const [tenorDays, setTenorDays] = useState("30");
  const [tradeRate, setTradeRate] = useState("0.020000");
  const [settlementMode, setSettlementMode] = useState("ST02");

  // 右栏近期审批回执范围（本行优先 / 全市场）
  const [recentAllMarket, setRecentAllMarket] = useState(true);

  // 左栏退回待办行内修改状态
  const [editingApplyId, setEditingApplyId] = useState(null);
  const [editRate, setEditRate] = useState("0.020000");
  const [editTenor, setEditTenor] = useState("30");
  const [editSetMode, setEditSetMode] = useState("ST02");
  const editBoxRef = useRef(null);
  const editRateInputRef = useRef(null);

  // 右栏人行审批与退回意见状态
  const [showAllMarketPending, setShowAllMarketPending] = useState(false);
  const [rejectingApplyId, setRejectingApplyId] = useState(null);
  const [rejectNote, setRejectNote] = useState(REJECT_NOTE_PRESETS[0]);
  const rejectBoxRef = useRef(null);
  const rejectNoteInputRef = useRef(null);

  useEffect(() => {
    if (!editingApplyId) return undefined;
    const rafId = requestAnimationFrame(() => {
      editBoxRef.current?.scrollIntoView({ block: "nearest", behavior: "smooth" });
      editRateInputRef.current?.focus({ preventScroll: true });
    });
    return () => cancelAnimationFrame(rafId);
  }, [editingApplyId]);

  useEffect(() => {
    if (!rejectingApplyId) return undefined;
    const rafId = requestAnimationFrame(() => {
      rejectBoxRef.current?.scrollIntoView({ block: "nearest", behavior: "smooth" });
      rejectNoteInputRef.current?.focus({ preventScroll: true });
    });
    return () => cancelAnimationFrame(rafId);
  }, [rejectingApplyId]);

  // 右栏人行主动调控状态（双 Tab 收纳：credit | relation）
  const [pbocControlTab, setPbocControlTab] = useState("credit");
  const [creditAuthType, setCreditAuthType] = useState("2");
  const [creditAuthAmount, setCreditAuthAmount] = useState("1000000.00");
  const [creditIsValid, setCreditIsValid] = useState("1");

  const commercialParticipants = useMemo(
    () => participants.filter((p) => !p.pboc && p.branchClass !== "101"),
    [participants],
  );

  const selectedPbocBranch = pbocParticipant?.participantCode || "900000001";
  const pbocName = pbocParticipant?.name || "中国人民银行";
  const pbocFullName = pbocParticipant?.fullName || "中国人民银行再贴现中心";
  const pbocChannelCode = pbocParticipant?.channelCode || "900001";

  const participantMap = useMemo(() => {
    const map = new Map();
    for (const p of commercialParticipants) {
      map.set(p.participantCode, p);
    }
    return map;
  }, [commercialParticipants]);

  const billsByApplyId = useMemo(() => {
    const map = new Map();
    for (const tb of tradeBills) {
      if (tb.tradeObjectType === "REDISCOUNT_APPLY" && tb.tradeObjectId != null) {
        const list = map.get(tb.tradeObjectId) || [];
        list.push(tb);
        map.set(tb.tradeObjectId, list);
      }
    }
    return map;
  }, [tradeBills]);

  const billCountByBranch = useMemo(() => {
    const counts = new Map();
    for (const b of eligibleBills) {
      if (b.holderParticipantCode) {
        counts.set(
          b.holderParticipantCode,
          (counts.get(b.holderParticipantCode) || 0) + 1,
        );
      }
    }
    return counts;
  }, [eligibleBills]);

  useEffect(() => {
    if (!commercialParticipants.length) return;
    if (
      !selectedBankBranch ||
      !commercialParticipants.some((p) => p.participantCode === selectedBankBranch)
    ) {
      const openApplyBank = applies.find(
        (a) =>
          (a.applyStatus === "PENDING_ACCEPT" || a.applyStatus === "RETURNED") &&
          commercialParticipants.some((p) => p.participantCode === a.rqBranch),
      )?.rqBranch;
      const ranked = [...commercialParticipants].sort((a, b) => {
        const ca = billCountByBranch.get(a.participantCode) || 0;
        const cb = billCountByBranch.get(b.participantCode) || 0;
        if (cb !== ca) return cb - ca;
        return Number(Boolean(b.hasActiveTrader)) - Number(Boolean(a.hasActiveTrader));
      });
      const defaultBank = openApplyBank || ranked[0]?.participantCode || "";
      setSelectedBankBranch(defaultBank);
    }
  }, [commercialParticipants, applies, billCountByBranch, selectedBankBranch]);

  const quotaAbortRef = useRef(null);

  const loadQuotaSummary = useCallback(async () => {
    if (!selectedBankBranch) {
      setQuotaSummary(null);
      return;
    }
    if (quotaAbortRef.current) {
      quotaAbortRef.current.abort();
    }
    const controller = new AbortController();
    quotaAbortRef.current = controller;
    setQuotaLoading(true);
    try {
      const res = await fetch(
        `/api/trades/rediscount/quota-summary?branchCode=${encodeURIComponent(
          selectedBankBranch,
        )}`,
        { signal: controller.signal },
      );
      if (res.ok && !controller.signal.aborted) {
        setQuotaSummary(await res.json());
      }
    } catch (err) {
      if (err?.name === "AbortError") return;
      // 忽略单次轮询失败，保留上一帧数据
    } finally {
      if (!controller.signal.aborted) {
        setQuotaLoading(false);
      }
    }
  }, [selectedBankBranch]);

  useEffect(() => {
    loadQuotaSummary();
    return () => {
      quotaAbortRef.current?.abort();
    };
  }, [loadQuotaSummary, refreshTick]);

  const bankInfo = participantMap.get(selectedBankBranch) || null;
  const bankName = bankInfo?.name || selectedBankBranch || "未选商行";

  const bankBills = useMemo(
    () => eligibleBills.filter((b) => b.holderParticipantCode === selectedBankBranch),
    [eligibleBills, selectedBankBranch],
  );

  const filteredBankBills = useMemo(
    () => filterArenaBills(bankBills, billFilter, businessDate),
    [bankBills, billFilter, businessDate],
  );

  const totalBankBillAmt = useMemo(
    () => bankBills.reduce((acc, b) => acc + Number(b.faceAmount || 0), 0),
    [bankBills],
  );

  useEffect(() => {
    if (!filteredBankBills.length) {
      if (!bankBills.length) {
        setSelectedBillId("");
      }
      return;
    }
    if (!filteredBankBills.some((b) => String(b.id) === String(selectedBillId))) {
      const first = filteredBankBills[0];
      setSelectedBillId(String(first.id));
      setBuyAmount(String(first.faceAmount ?? ""));
    }
  }, [filteredBankBills, bankBills.length, selectedBillId]);

  const selectedBill = useMemo(
    () => bankBills.find((b) => String(b.id) === String(selectedBillId)) || null,
    [bankBills, selectedBillId],
  );

  const trialCalc = useMemo(() => {
    if (!selectedBill) return null;
    const isPledge = productType === "RBT02";
    const face = Number(selectedBill.faceAmount || 0);
    const baseAmt = isPledge ? Number(buyAmount || face) : face;
    const rate = Number(tradeRate);
    const remDays = daysBetween(businessDate, selectedBill.dueDate) ?? 30;
    const days = isPledge
      ? Math.max(1, Math.min(Number(tenorDays || 30), Math.max(1, remDays - 1)))
      : remDays;
    if (!Number.isFinite(baseAmt) || baseAmt <= 0 || !Number.isFinite(rate) || days <= 0) {
      return null;
    }
    const payInt = Number(((baseAmt * rate * days) / 360).toFixed(2));
    const firstSet = Number((baseAmt - payInt).toFixed(2));
    return {
      days,
      remDays,
      exposure: face,
      payInt,
      firstSet,
      secondSet: isPledge ? Number(baseAmt.toFixed(2)) : null,
    };
  }, [selectedBill, productType, buyAmount, tradeRate, tenorDays, businessDate]);

  const relationCheck = useMemo(() => {
    const branchRels = quotaSummary?.relations || [];
    const matchedActive = branchRels.some(
      (r) => r.cpBranchCode === selectedPbocBranch && r.relationStatus === "ACTIVE",
    );
    if (matchedActive) {
      return {
        state: "ACTIVE",
        badge: "✓ 受理关系已建立",
        detail: `${selectedBankBranch} ↔ ${selectedPbocBranch} 已建立生效受理关系`,
      };
    }
    if (branchRels.length === 0) {
      return {
        state: "UNCONFIGURED",
        badge: "未建立受理关系 · 可右侧建关",
        detail: "尚未通过 CES.027 配置专属受理关系（当前默认放行，可在右侧受理关系页签一键建立）",
      };
    }
    return {
      state: "MISSING_FOR_PBOC",
      badge: "✕ 与当前人行无有效受理关系",
      detail: `该行已配置受理关系台账，但与 ${selectedPbocBranch} 不存在 ACTIVE 关系，提交将被拦截`,
    };
  }, [quotaSummary, selectedBankBranch, selectedPbocBranch]);

  const selectedExposure = Number(selectedBill?.faceAmount || 0);

  const returnedApplies = useMemo(
    () =>
      applies.filter(
        (a) => a.rqBranch === selectedBankBranch && a.applyStatus === "RETURNED",
      ),
    [applies, selectedBankBranch],
  );

  const pendingApplies = useMemo(() => {
    const allPending = applies.filter((a) => a.applyStatus === "PENDING_ACCEPT");
    const filtered = showAllMarketPending
      ? allPending
      : allPending.filter((a) => a.rqBranch === selectedBankBranch);
    return [...filtered].sort((a, b) => {
      const aMatch = a.rqBranch === selectedBankBranch ? 0 : 1;
      const bMatch = b.rqBranch === selectedBankBranch ? 0 : 1;
      if (aMatch !== bMatch) return aMatch - bMatch;
      return (b.id || 0) - (a.id || 0);
    });
  }, [applies, selectedBankBranch, showAllMarketPending]);

  const allPendingCount = useMemo(
    () => applies.filter((a) => a.applyStatus === "PENDING_ACCEPT").length,
    [applies],
  );

  const activeCreditsCount = useMemo(
    () => credits.filter((c) => c.isValid === "1").length,
    [credits],
  );

  const activeRelationsCount = useMemo(
    () => relations.filter((r) => r.relationStatus === "ACTIVE").length,
    [relations],
  );

  const recentApplies = useMemo(() => {
    const base = recentAllMarket
      ? applies
      : applies.filter((a) => a.rqBranch === selectedBankBranch);
    return [...base]
      .sort((a, b) => (b.id || 0) - (a.id || 0))
      .slice(0, 12);
  }, [applies, recentAllMarket, selectedBankBranch]);

  const handleSubmitApply = async () => {
    if (!selectedBill || !selectedPbocBranch || busyKey) return;
    const isPledge = productType === "RBT02";
    const ok = await postJson(
      "/api/trades/rediscount/applies",
      {
        businessType: productType,
        actType: "0",
        billId: selectedBill.id,
        packageNo: selectedBill.packageNo,
        cpBranch: selectedPbocBranch,
        buyAmount: isPledge ? buyAmount || selectedBill.faceAmount : null,
        tenorDays: trialCalc?.days || Number(tenorDays || 30),
        tradeRate,
        settlementMode: isPledge ? settlementMode : "ST02",
        autoRespond: !manualPboc,
      },
      isPledge ? "再贴现质押式回购申请已提交" : "再贴现买断申请已提交",
    );
    if (ok) {
      await loadQuotaSummary();
    }
  };

  const handleModifyResubmit = async (row) => {
    if (busyKey) return;
    const linkedBills = billsByApplyId.get(row.id) || [];
    const firstBill = linkedBills[0];
    const isPledge = row.businessType === "RBT02";
    const ok = await postJson(
      "/api/trades/rediscount/applies",
      {
        businessType: row.businessType,
        actType: "1",
        applyId: row.applyId,
        applyRelId: row.applyRelId,
        packageNo: firstBill?.packageNo || "",
        cpBranch: row.cpBranch,
        buyAmount: isPledge ? row.buyAmount || row.sumAmount : null,
        tenorDays: isPledge ? Number(editTenor || row.tenorDays || 30) : row.tenorDays,
        tradeRate: editRate,
        settlementMode: isPledge ? editSetMode : "ST02",
        autoRespond: !manualPboc,
      },
      `申请单 ${row.applyId} 已修改重提 (actType=1)`,
    );
    if (ok) {
      setEditingApplyId(null);
      await loadQuotaSummary();
    }
  };

  const handleVoidApply = async (row) => {
    if (busyKey) return;
    const ok = await postJson(
      `/api/trades/rediscount/applies/${encodeURIComponent(row.applyId)}/void`,
      { note: "双屏申请席作废已退回再贴现申请" },
      `申请单 ${row.applyId} 已作废 (CES.025)`,
    );
    if (ok) {
      await loadQuotaSummary();
    }
  };

  const handlePbocApprove = async (row) => {
    if (busyKey) return;
    const isPledge = row.businessType === "RBT02";
    const ok = await postJson(
      `/api/trades/rediscount/applies/${encodeURIComponent(row.applyId)}/approve`,
      {},
      isPledge
        ? `人行已批准放款并下发 CES.021（${row.applyId}）`
        : `人行已批准买断并下发 CES.023（${row.applyId}）`,
    );
    if (ok) {
      await loadQuotaSummary();
    }
  };

  const handlePbocReject = async (row) => {
    if (busyKey || !rejectNote.trim()) return;
    const ok = await postJson(
      `/api/trades/rediscount/applies/${encodeURIComponent(row.applyId)}/reject`,
      {
        acptUsrId: "PBOC01",
        acptUsrName: "人行受理审核员",
        acptUsrNote: rejectNote.trim(),
      },
      `人行已退回申请单 ${row.applyId} (CES.024)`,
    );
    if (ok) {
      setRejectingApplyId(null);
      await loadQuotaSummary();
    }
  };

  const handleSendCredit = async () => {
    if (busyKey || !selectedBankBranch || !creditAuthAmount.trim()) return;
    const targetChannel = bankInfo?.channelCode || selectedBankBranch.slice(0, 6);
    const ok = await postJson(
      "/api/trades/rediscount/credit-notice",
      {
        branchCode: selectedBankBranch,
        targetChannelCode: targetChannel,
        authType: creditAuthType,
        authAmount: creditAuthAmount.trim(),
        isValid: creditIsValid,
      },
      `已向 ${bankName} 下发 CES.026 再贴现授信通知`,
    );
    if (ok) {
      await loadQuotaSummary();
    }
  };

  const handleSendRelation = async (tpMk) => {
    if (busyKey || !selectedBankBranch || !selectedPbocBranch) return;
    const targetChannel = bankInfo?.channelCode || selectedBankBranch.slice(0, 6);
    const ok = await postJson(
      "/api/trades/rediscount/relation-notice",
      {
        tpMk,
        cpBranchCode: selectedPbocBranch,
        branchCode: selectedBankBranch,
        targetChannelCode: targetChannel,
      },
      tpMk === "0"
        ? `已建立 ${bankName} ↔ ${pbocName} 受理关系 (CES.027)`
        : `已解除 ${bankName} ↔ ${pbocName} 受理关系 (CES.027)`,
    );
    if (ok) {
      await loadQuotaSummary();
    }
  };

  const inspectPendingApply = (row) => {
    const isSameBank = row.rqBranch === selectedBankBranch;
    const rels = relations.filter((r) => r.branchCode === row.rqBranch);
    const relOk =
      rels.length === 0 ||
      rels.some((r) => r.cpBranchCode === row.cpBranch && r.relationStatus === "ACTIVE");
    const balCredit = credits.find(
      (c) => c.branchCode === row.rqBranch && c.authType === "2" && c.isValid === "1",
    );
    const balText =
      isSameBank && quotaSummary?.balanceQuota?.configured
        ? `余额已占 ${Number(quotaSummary.balanceQuota.usagePercent || 0).toFixed(1)}%`
        : balCredit
          ? `授信上限 ¥${formatAmount(balCredit.authAmount)}`
          : "未设余额上限";
    return {
      relOk,
      summary: `${relOk ? "✓ 受理关系有效" : "✕ 受理关系缺失"} · ${balText}`,
    };
  };

  const bankSeatOptions = useMemo(
    () =>
      commercialParticipants.map((p) => ({
        value: p.participantCode,
        primary: `${p.name}（持票 ${billCountByBranch.get(p.participantCode) || 0} 张）`,
        secondary: `${p.participantCode} · 渠道 ${p.channelCode || "-"}`,
      })),
    [commercialParticipants, billCountByBranch],
  );

  const hasReturned = returnedApplies.length > 0;
  const poolStepLabel = hasReturned ? "③" : "②";
  const composerStepLabel = hasReturned ? "④" : "③";

  return (
    <div className="arena-root" data-guide="rediscount-arena">
      {/* 单行紧凑命令带 */}
      <div className="arena-command-ribbon">
        <div className="arena-ribbon-left">
          {onSwitchToLedger && (
            <>
              <div className="trade-view-switcher-tabs" role="tablist" aria-label="再贴现视图模式">
                <button
                  type="button"
                  role="tab"
                  aria-selected={true}
                  className="trade-view-tab is-active"
                >
                  商行 ↔ 人行双屏审批台
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={false}
                  className="trade-view-tab"
                  onClick={onSwitchToLedger}
                >
                  完整台账与通知（{ledgerCount}）
                </button>
              </div>
              <span className="arena-ribbon-divider" aria-hidden="true" />
            </>
          )}

          <div className="arena-mode-pills" role="tablist" aria-label="再贴现业务品种">
            <button
              type="button"
              role="tab"
              aria-selected={productType === "RBT02"}
              className={`arena-mode-pill${productType === "RBT02" ? " is-active" : ""}`}
              onClick={() => setProductType("RBT02")}
            >
              RBT02 质押式再贴现
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={productType === "RBT01"}
              className={`arena-mode-pill${productType === "RBT01" ? " is-active" : ""}`}
              onClick={() => {
                setProductType("RBT01");
                setSettlementMode("ST02");
              }}
            >
              RBT01 买断式再贴现
            </button>
          </div>
        </div>

        <div className="arena-ribbon-right">
          <button
            type="button"
            className={`rd-relation-pill${
              relationCheck.state === "ACTIVE"
                ? ""
                : relationCheck.state === "MISSING_FOR_PBOC"
                  ? " is-blocked"
                  : " is-warn"
            }`}
            style={{ cursor: "pointer" }}
            title={relationCheck.detail}
            onClick={() => setPbocControlTab("relation")}
          >
            {relationCheck.badge}
          </button>

          <label className="arena-manual-toggle">
            <input
              type="checkbox"
              checked={manualPboc}
              onChange={(e) => setManualPboc(e.target.checked)}
            />
            <span>人行人工审批</span>
          </label>
        </div>
      </div>

      {/* 双栏实时联动工作台（左右 1:1） */}
      <div className="arena-floor-grid">
        {/* 左栏 · 商业银行申请席 */}
        <section className="arena-desk is-left">
          <div className="arena-desk-head">
            <div className="arena-desk-seat-bar">
              <span className="arena-seat-tag is-left">申请商行</span>
              <FilterCombobox
                id="rediscount-arena-bank-branch"
                ariaLabel="选择申请商业银行席位"
                fieldClassName="arena-seat-combobox"
                includeEmpty={false}
                value={selectedBankBranch}
                onChange={setSelectedBankBranch}
                options={bankSeatOptions}
              />
            </div>
            <div className="arena-desk-meta mono">
              <span>渠道 {bankInfo?.channelCode || "-"}</span>
              {returnedApplies.length > 0 ? (
                <span className="arena-unread-dot">退回 {returnedApplies.length}</span>
              ) : (
                <span className="gt-tag is-blue">
                  {quotaLoading
                    ? "核额中…"
                    : (quotaSummary?.businessDate || businessDate || "-").slice(0, 7)}
                </span>
              )}
            </div>
          </div>

          <div className="arena-desk-body">
            {/* ① 双维度授信水位（横向并排 2 列，纵深减半） */}
            <div>
              <div className="arena-section-label">
                <span>① 双维度授信水位（选票实时预占）</span>
                <span className="mono">
                  {selectedExposure > 0 ? `选票敞口 ¥${formatAmount(selectedExposure)}` : "CES.026"}
                </span>
              </div>
              <div className="rd-quota-grid">
                <QuotaMeter
                  title="授信余额 (2)"
                  quota={quotaSummary?.balanceQuota}
                  previewAmount={selectedExposure}
                />
                <QuotaMeter
                  title="当月累计 (3)"
                  quota={quotaSummary?.monthlyQuota}
                  previewAmount={selectedExposure}
                />
              </div>
            </div>

            {/* ② 退回待办区（有退回件时出现） */}
            {hasReturned && (
              <div>
                <div className="arena-section-label">
                  <span>② 退回待办区（CES.024 人行退回修改）</span>
                  <span className="mono">{returnedApplies.length} 笔</span>
                </div>
                <div className="arena-inbox-list">
                  {returnedApplies.map((row) => {
                    const isEditing = editingApplyId === row.applyId;
                    const linked = billsByApplyId.get(row.id) || [];
                    const note =
                      row.acptUsrNote || row.completeUsrNote || row.approvalUsrNote || "人行退回修改";
                    return (
                      <div key={row.id} className="rd-returned-card">
                        <div className="arena-inbox-top">
                          <span className="gt-tag is-red">
                            {REDISCOUNT_BUSI_LABELS[row.businessType] || row.businessType} · 已退回
                          </span>
                          <span className="mono trade-cell-muted">{row.applyId}</span>
                        </div>
                        <div className="arena-inbox-meta">
                          <div>
                            票面 <b className="mono">¥{formatAmount(row.sumAmount)}</b> · 原利率{" "}
                            <b className="mono">{shortPct(row.tradeRate)}</b> · {row.tenorDays} 天 ·{" "}
                            {row.settlementMode || "ST02"}
                          </div>
                          {linked[0] && (
                            <div className="trade-cell-muted">
                              {onOpenBill ? (
                                <BillPackageLink
                                  packageNo={linked[0].packageNo}
                                  subrange={linked[0].subrange}
                                  onOpenBill={onOpenBill}
                                />
                              ) : (
                                <span className="mono">
                                  包号 {linked[0].packageNo} · 区间{" "}
                                  {formatSubrange(linked[0].subrange)}
                                </span>
                              )}
                            </div>
                          )}
                        </div>
                        <div className="rd-note-quote">人行退回意见：{note}</div>

                        <div className="arena-inbox-actions">
                          <button
                            type="button"
                            className="gt-btn-primary"
                            disabled={Boolean(busyKey)}
                            onClick={() => {
                              if (isEditing) {
                                setEditingApplyId(null);
                              } else {
                                setEditingApplyId(row.applyId);
                                setEditRate(String(row.tradeRate ?? "0.020000"));
                                setEditTenor(String(row.tenorDays ?? "30"));
                                setEditSetMode(
                                  row.businessType === "RBT01"
                                    ? "ST02"
                                    : row.settlementMode || "ST02",
                                );
                              }
                            }}
                          >
                            ✎ 修改重提 (actType=1)
                          </button>
                          <button
                            type="button"
                            className="gt-btn"
                            disabled={Boolean(busyKey)}
                            onClick={() => handleVoidApply(row)}
                          >
                            申请作废 (CES.025)
                          </button>
                          {(row.businessCaseId ||
                            row.responseMessageInstanceId ||
                            row.applicationMessageInstanceId) &&
                            onOpenTrace && (
                              <button
                                type="button"
                                className="gt-trigger-btn is-compact"
                                style={{ marginLeft: "auto" }}
                                onClick={() =>
                                  onOpenTrace({
                                    businessCaseId: row.businessCaseId ?? null,
                                    messageInstanceId: row.businessCaseId
                                      ? null
                                      : row.responseMessageInstanceId ||
                                        row.applicationMessageInstanceId,
                                  })
                                }
                              >
                                报文泳道
                              </button>
                            )}
                        </div>

                        {isEditing && (
                          <div ref={editBoxRef} className="arena-counter-box">
                            <div className="arena-field-row">
                              <label className="arena-field w-rate">
                                <span>新利率 (0~1)</span>
                                <div className="arena-input-affix">
                                  <input
                                    ref={editRateInputRef}
                                    className="mono has-pct"
                                    value={editRate}
                                    onChange={(e) => setEditRate(e.target.value)}
                                  />
                                  <span className="arena-input-suffix mono">
                                    {shortPct(editRate)}
                                  </span>
                                </div>
                              </label>

                              {row.businessType === "RBT02" ? (
                                <>
                                  <label className="arena-field w-tenor">
                                    <span>回购期限</span>
                                    <div className="arena-input-affix">
                                      <input
                                        className="mono has-unit"
                                        type="number"
                                        min="1"
                                        value={editTenor}
                                        onChange={(e) => setEditTenor(e.target.value)}
                                      />
                                      <span className="arena-input-suffix is-muted">天</span>
                                    </div>
                                  </label>
                                  <div className="arena-field">
                                    <span>结算方式</span>
                                    <div className="arena-seg-track" role="radiogroup" aria-label="修改结算方式">
                                      <button
                                        type="button"
                                        role="radio"
                                        aria-checked={editSetMode === "ST02"}
                                        className={`arena-seg-btn${editSetMode === "ST02" ? " is-active" : ""}`}
                                        onClick={() => setEditSetMode("ST02")}
                                      >
                                        ST02 FOP
                                      </button>
                                      <button
                                        type="button"
                                        role="radio"
                                        aria-checked={editSetMode === "ST01"}
                                        className={`arena-seg-btn${editSetMode === "ST01" ? " is-active" : ""}`}
                                        onClick={() => setEditSetMode("ST01")}
                                      >
                                        ST01 DVP
                                      </button>
                                    </div>
                                  </div>
                                </>
                              ) : (
                                <div className="arena-field">
                                  <span>结算方式</span>
                                  <span className="arena-readonly-pill">ST02 锁定</span>
                                </div>
                              )}
                            </div>

                            <div className="arena-inbox-actions">
                              <button
                                type="button"
                                className="gt-btn-primary"
                                disabled={Boolean(busyKey)}
                                onClick={() => handleModifyResubmit(row)}
                              >
                                ✓ 确认修改并重提
                              </button>
                              <button
                                type="button"
                                className="gt-btn"
                                onClick={() => setEditingApplyId(null)}
                              >
                                取消
                              </button>
                            </div>
                          </div>
                        )}
                      </div>
                    );
                  })}
                </div>
              </div>
            )}

            {/* 紧凑表行化可再贴现票池（带筛选条 + 满屏延展） */}
            <div className="arena-pool-section">
              <div className="arena-section-label" style={{ marginBottom: 0 }}>
                <span>{poolStepLabel} 可再贴现电票池（点击选票带入下方工单）</span>
                <span className="mono">
                  {bankBills.length} 张 · ¥{formatAmount(totalBankBillAmt)}
                </span>
              </div>

              {bankBills.length === 0 ? (
                <div className="arena-empty-box">
                  当前商业银行暂无可流通 ME02 电票；可切换申请商行或先在业务发起/转贴现中取得持票
                </div>
              ) : (
                <>
                  <ArenaBillFilterBar
                    idPrefix="rediscount-arena"
                    filter={billFilter}
                    onChange={setBillFilter}
                    onReset={() => setBillFilter(EMPTY_ARENA_BILL_FILTER)}
                    totalCount={bankBills.length}
                    filteredBills={filteredBankBills}
                  />
                  <div className="arena-bill-table">
                    <div className="arena-bill-table-head">
                      <span>票据包号（30 位完整） / 区间与承兑人</span>
                      <span>票面金额 / 到期日</span>
                    </div>
                    <div className="arena-bill-table-body">
                      {filteredBankBills.length === 0 ? (
                        <div className="arena-empty-box" style={{ margin: 12 }}>
                          当前筛选条件下无匹配电票，可调整条件或点击上方「重置筛选」
                        </div>
                      ) : (
                        filteredBankBills.map((bill) => {
                          const isSel = String(bill.id) === String(selectedBillId);
                          const rem = daysBetween(businessDate, bill.dueDate);
                          return (
                            <button
                              key={bill.id}
                              type="button"
                              className={`arena-bill-row${isSel ? " is-selected" : ""}`}
                              onClick={() => {
                                setSelectedBillId(String(bill.id));
                                setBuyAmount(String(bill.faceAmount ?? ""));
                              }}
                            >
                              <div className="arena-bill-line-top">
                                <div className="arena-bill-id-line">
                                  <span className="gt-tag is-blue">{shortBillType(bill.billType)}</span>
                                  <span className="arena-bill-pkg mono">{bill.packageNo}</span>
                                  {bill.backEndorsed && (
                                    <span
                                      className="arena-back-pill"
                                      title={bill.backEndorseLegalNotice || "该票据存在回头背书"}
                                    >
                                      回头
                                    </span>
                                  )}
                                </div>
                                <strong className="arena-bill-amt mono">
                                  ¥{formatAmount(bill.faceAmount)}
                                </strong>
                              </div>

                              <div className="arena-bill-line-sub">
                                <div className="arena-bill-sub-left">
                                  <span className="arena-bill-subrange mono">
                                    #{bill.id} · 区间 {formatSubrange(bill.subrange)}
                                  </span>
                                  {bill.acceptorName && (
                                    <span
                                      className="arena-bill-party"
                                      title={`承兑人：${bill.acceptorName}`}
                                    >
                                      · {bill.acceptorName}
                                    </span>
                                  )}
                                </div>
                                <div className="arena-bill-sub-right mono">
                                  <span>
                                    到期 {bill.dueDate || "-"}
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
                                        const range = parseSubrangeNumbers(bill.subrange);
                                        onOpenBill({
                                          packageNo: bill.packageNo,
                                          subrangeStart: range?.start ?? null,
                                          subrangeEnd: range?.end ?? null,
                                        });
                                      }}
                                      onKeyDown={(e) => {
                                        if (e.key === "Enter" || e.key === " ") {
                                          e.preventDefault();
                                          e.stopPropagation();
                                          const range = parseSubrangeNumbers(bill.subrange);
                                          onOpenBill({
                                            packageNo: bill.packageNo,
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

            {/* 语义定宽快捷申请工单 */}
            <div className="arena-composer">
              <div className="arena-section-label" style={{ marginBottom: 0 }}>
                <span>
                  {composerStepLabel} 再贴现申请工单（{REDISCOUNT_BUSI_LABELS[productType]}
                  {selectedBill ? ` · #${selectedBill.id}` : ""}）
                </span>
                <span className="mono" style={{ color: "#1e5aa8" }}>
                  {productType === "RBT02" ? "CES.020.002" : "CES.022.002"}
                </span>
              </div>

              <div className="arena-field-row">
                <label className="arena-field w-rate">
                  <span>再贴现年利率</span>
                  <div className="arena-input-affix">
                    <input
                      className="mono has-pct"
                      value={tradeRate}
                      onChange={(e) => setTradeRate(e.target.value)}
                      placeholder="0.020000"
                    />
                    <span className="arena-input-suffix mono">{shortPct(tradeRate)}</span>
                  </div>
                </label>

                {productType === "RBT02" ? (
                  <>
                    <label className="arena-field w-tenor">
                      <span>回购期限</span>
                      <div className="arena-input-affix">
                        <input
                          className="mono has-unit"
                          type="number"
                          min="1"
                          value={tenorDays}
                          onChange={(e) => setTenorDays(e.target.value)}
                        />
                        <span className="arena-input-suffix is-muted">天</span>
                      </div>
                    </label>
                    <label className="arena-field w-amount">
                      <span>回购金额 (CNY)</span>
                      <input
                        className="mono"
                        value={buyAmount}
                        onChange={(e) => setBuyAmount(e.target.value)}
                      />
                    </label>
                    <div className="arena-field">
                      <span>结算方式</span>
                      <div className="arena-seg-track" role="radiogroup" aria-label="再贴现结算方式">
                        <button
                          type="button"
                          role="radio"
                          aria-checked={settlementMode === "ST02"}
                          className={`arena-seg-btn${settlementMode === "ST02" ? " is-active" : ""}`}
                          onClick={() => setSettlementMode("ST02")}
                        >
                          ST02 FOP
                        </button>
                        <button
                          type="button"
                          role="radio"
                          aria-checked={settlementMode === "ST01"}
                          className={`arena-seg-btn${settlementMode === "ST01" ? " is-active" : ""}`}
                          onClick={() => setSettlementMode("ST01")}
                        >
                          ST01 DVP
                        </button>
                      </div>
                    </div>
                  </>
                ) : (
                  <>
                    <div className="arena-field">
                      <span>计息剩余天数</span>
                      <span className="arena-readonly-pill mono">
                        {trialCalc ? `${trialCalc.days} 天（至到期日）` : "-"}
                      </span>
                    </div>
                    <div className="arena-field">
                      <span>结算方式（CPES 锁定）</span>
                      <span className="arena-readonly-pill">ST02 见票付款 (FOP)</span>
                    </div>
                  </>
                )}
              </div>

              {trialCalc && (
                <TradeFormulaAbacus
                  compact
                  title="再贴现定价双色实时算盘"
                  basisLabel={`${
                    productType === "RBT02" ? "RBT02" : "RBT01"
                  } · ${trialCalc.days}天`}
                  principalAmount={
                    productType === "RBT02"
                      ? Number(buyAmount || selectedBill?.faceAmount || 0)
                      : Number(selectedBill?.faceAmount || 0)
                  }
                  payInt={trialCalc.payInt}
                  setAmt={trialCalc.firstSet}
                  setAmt2={trialCalc.secondSet}
                  rate={Number(tradeRate)}
                  days={trialCalc.days}
                />
              )}

              <div className="arena-ticket-footer">
                <div className="arena-trial-inline mono">
                  {trialCalc ? (
                    <span className="trade-cell-muted">
                      标的 #{selectedBill.id} · 首期放款 ¥{formatAmount(trialCalc.firstSet)}
                    </span>
                  ) : (
                    <span className="trade-cell-muted">点选上方票据查看实时试算</span>
                  )}
                </div>

                <button
                  type="button"
                  className="gt-btn-primary arena-submit-btn"
                  disabled={!selectedBill || !selectedPbocBranch || Boolean(busyKey)}
                  onClick={handleSubmitApply}
                >
                  {busyKey
                    ? "正在发送…"
                    : `发起${productType === "RBT02" ? "质押" : "买断"}再贴现申请 →`}
                </button>
              </div>
            </div>
          </div>
        </section>

        {/* 右栏 · 人民银行审批与调控席 */}
        <section className="arena-desk is-pboc">
          <div className="arena-desk-head">
            <div className="arena-desk-seat-bar">
              <span className="arena-seat-tag is-pboc">受理人行</span>
              <div
                className="rd-pboc-fixed-seat"
                data-testid="rediscount-fixed-pboc-seat"
                title={`${pbocFullName}（机构码 ${selectedPbocBranch} / 专用内部渠道 ${pbocChannelCode}，仅限办理再贴现业务）`}
              >
                <strong className="rd-pboc-name">{pbocName}</strong>
                <span className="rd-pboc-code mono">{selectedPbocBranch}</span>
                <span className="rd-pboc-fixed-badge">再贴现专用内部渠道</span>
              </div>
            </div>
            <div className="arena-desk-meta mono">
              <span>渠道 {pbocChannelCode}</span>
              {allPendingCount > 0 ? (
                <span className="arena-unread-dot">待审 {allPendingCount}</span>
              ) : (
                <span className="gt-tag is-green">队列清空</span>
              )}
            </div>
          </div>

          <div className="arena-desk-body">
            {/* ① 待人行受理审批队列 */}
            <div>
              <div className="arena-section-label">
                <span>① 待人行受理审批队列 (PENDING_ACCEPT)</span>
                <label
                  style={{
                    display: "inline-flex",
                    alignItems: "center",
                    gap: 4,
                    fontWeight: 600,
                    cursor: "pointer",
                  }}
                >
                  <input
                    type="checkbox"
                    checked={showAllMarketPending}
                    onChange={(e) => setShowAllMarketPending(e.target.checked)}
                    style={{ margin: 0, accentColor: "#1e5aa8" }}
                  />
                  <span>全市场 ({allPendingCount})</span>
                </label>
              </div>

              {pendingApplies.length === 0 ? (
                <div className="arena-empty-strip">
                  <span>当前暂无待审申请；左栏选票发起 CES.020 / CES.022 后将实时呈现在此</span>
                  <span className="mono">0 笔</span>
                </div>
              ) : (
                <div className="arena-inbox-list">
                  {pendingApplies.map((row) => {
                    const isRejecting = rejectingApplyId === row.applyId;
                    const linked = billsByApplyId.get(row.id) || [];
                    const firstBill = linked[0];
                    const check = inspectPendingApply(row);
                    const rqName = participantMap.get(row.rqBranch)?.name || row.rqBranch;
                    const isOther = row.rqBranch !== selectedBankBranch;
                    return (
                      <div
                        key={row.id}
                        className={`rd-pending-card${isOther ? " is-other-bank" : ""}`}
                      >
                        <div className="arena-inbox-top">
                          <span className="gt-tag is-amber">
                            {REDISCOUNT_BUSI_LABELS[row.businessType] || row.businessType} · 待审批
                          </span>
                          <span className="mono trade-cell-muted">{row.applyId}</span>
                        </div>
                        <div className="arena-inbox-meta">
                          <div>
                            申请商行：<b>{rqName}</b>{" "}
                            <span className="mono trade-cell-muted">({row.rqBranch})</span>
                          </div>
                          <div>
                            票面 <b className="mono">¥{formatAmount(row.sumAmount)}</b> · 利率{" "}
                            <b className="mono" style={{ color: "#b45309" }}>
                              {shortPct(row.tradeRate)}
                            </b>{" "}
                            · {row.tenorDays} 天 · {row.settlementMode || "ST02"}
                          </div>
                          <div className="mono" style={{ color: "#334a60" }}>
                            首期放款 ¥{formatAmount(row.firstSettlementAmount)}
                            {row.secondSettlementAmount != null
                              ? ` · 到期归还 ¥${formatAmount(row.secondSettlementAmount)}`
                              : ""}
                          </div>
                          {firstBill && (
                            <div className="trade-cell-muted">
                              {onOpenBill ? (
                                <BillPackageLink
                                  packageNo={firstBill.packageNo}
                                  subrange={firstBill.subrange}
                                  onOpenBill={onOpenBill}
                                />
                              ) : (
                                <span className="mono">
                                  包号 {firstBill.packageNo} · 区间{" "}
                                  {formatSubrange(firstBill.subrange)}
                                </span>
                              )}
                            </div>
                          )}
                          <div
                            style={{
                              marginTop: 2,
                              color: check.relOk ? "#15803d" : "#b91c1c",
                              fontWeight: 700,
                            }}
                          >
                            人行侧核验：{check.summary}
                          </div>
                        </div>

                        <div className="arena-inbox-actions">
                          <button
                            type="button"
                            className="gt-btn-primary"
                            disabled={Boolean(busyKey)}
                            onClick={() => handlePbocApprove(row)}
                          >
                            ✓ 批准放款 ({row.businessType === "RBT02" ? "CES.021" : "CES.023"})
                          </button>
                          <button
                            type="button"
                            className="gt-btn"
                            disabled={Boolean(busyKey)}
                            onClick={() => {
                              if (isRejecting) {
                                setRejectingApplyId(null);
                              } else {
                                setRejectingApplyId(row.applyId);
                                setRejectNote(REJECT_NOTE_PRESETS[0]);
                              }
                            }}
                          >
                            ✕ 退回修改 (CES.024)
                          </button>
                          {(row.businessCaseId || row.applicationMessageInstanceId) &&
                            onOpenTrace && (
                              <button
                                type="button"
                                className="gt-trigger-btn is-compact"
                                style={{ marginLeft: "auto" }}
                                onClick={() =>
                                  onOpenTrace({
                                    businessCaseId: row.businessCaseId ?? null,
                                    messageInstanceId: row.businessCaseId
                                      ? null
                                      : row.applicationMessageInstanceId,
                                  })
                                }
                              >
                                报文泳道
                              </button>
                            )}
                          {onOpenMessageDrawer &&
                            (row.lastMessageInstanceId || row.applicationMessageInstanceId) && (
                              <button
                                type="button"
                                className="gt-btn"
                                onClick={() =>
                                  onOpenMessageDrawer(
                                    row.lastMessageInstanceId || row.applicationMessageInstanceId,
                                  )
                                }
                              >
                                看报文
                              </button>
                            )}
                        </div>

                        {isRejecting && (
                          <div ref={rejectBoxRef} className="rd-reject-box">
                            <label className="arena-field w-note">
                              <span>退回审核意见（acptUsrNote）</span>
                              <input
                                ref={rejectNoteInputRef}
                                value={rejectNote}
                                onChange={(e) => setRejectNote(e.target.value)}
                                placeholder="填写退回原因"
                              />
                            </label>
                            <div className="rd-reject-presets">
                              {REJECT_NOTE_PRESETS.map((preset) => (
                                <button
                                  key={preset}
                                  type="button"
                                  className="rd-preset-chip"
                                  onClick={() => setRejectNote(preset)}
                                >
                                  {preset.slice(0, 10)}…
                                </button>
                              ))}
                            </div>
                            <div className="arena-inbox-actions">
                              <button
                                type="button"
                                className="gt-btn-primary"
                                style={{ background: "#b91c1c" }}
                                disabled={Boolean(busyKey) || !rejectNote.trim()}
                                onClick={() => handlePbocReject(row)}
                              >
                                发送 CES.024 退回商行
                              </button>
                              <button
                                type="button"
                                className="gt-btn"
                                onClick={() => setRejectingApplyId(null)}
                              >
                                取消
                              </button>
                            </div>
                          </div>
                        )}
                      </div>
                    );
                  })}
                </div>
              )}
            </div>

            {/* ② 人行主动调控（双 Tab 收纳 + 语义定宽横向工单） */}
            <div>
              <div className="arena-section-label">
                <span>② 人行主动调控快操（针对 {bankName}）</span>
                <span className="mono">CES.026 / 027</span>
              </div>

              <div className="rd-control-card">
                <div className="rd-control-head">
                  <span className="rd-control-title">
                    {pbocControlTab === "credit"
                      ? "再贴现授信调额（CES.026.002）"
                      : "再贴现受理关系（CES.027.002）"}
                  </span>
                  <div className="arena-seg-track" role="tablist" aria-label="人行主动调控方式">
                    <button
                      type="button"
                      role="tab"
                      aria-selected={pbocControlTab === "credit"}
                      className={`arena-seg-btn${pbocControlTab === "credit" ? " is-active" : ""}`}
                      onClick={() => setPbocControlTab("credit")}
                    >
                      授信调额 CES.026
                    </button>
                    <button
                      type="button"
                      role="tab"
                      aria-selected={pbocControlTab === "relation"}
                      className={`arena-seg-btn${pbocControlTab === "relation" ? " is-active" : ""}`}
                      onClick={() => setPbocControlTab("relation")}
                    >
                      受理关系 CES.027
                    </button>
                  </div>
                </div>

                <div className="rd-control-body">
                  {pbocControlTab === "credit" ? (
                    <>
                      <div className="arena-field-row">
                        <div className="arena-field">
                          <span>授信维度</span>
                          <div className="arena-seg-track" role="radiogroup" aria-label="授信维度">
                            <button
                              type="button"
                              role="radio"
                              aria-checked={creditAuthType === "2"}
                              className={`arena-seg-btn${creditAuthType === "2" ? " is-active" : ""}`}
                              onClick={() => setCreditAuthType("2")}
                            >
                              2 · 余额
                            </button>
                            <button
                              type="button"
                              role="radio"
                              aria-checked={creditAuthType === "3"}
                              className={`arena-seg-btn${creditAuthType === "3" ? " is-active" : ""}`}
                              onClick={() => setCreditAuthType("3")}
                            >
                              3 · 当月累计
                            </button>
                          </div>
                        </div>

                        <div className="arena-field">
                          <span>生效状态</span>
                          <div className="arena-seg-track" role="radiogroup" aria-label="生效状态">
                            <button
                              type="button"
                              role="radio"
                              aria-checked={creditIsValid === "1"}
                              className={`arena-seg-btn${creditIsValid === "1" ? " is-active" : ""}`}
                              onClick={() => setCreditIsValid("1")}
                            >
                              生效
                            </button>
                            <button
                              type="button"
                              role="radio"
                              aria-checked={creditIsValid === "0"}
                              className={`arena-seg-btn${creditIsValid === "0" ? " is-active" : ""}`}
                              onClick={() => setCreditIsValid("0")}
                            >
                              失效
                            </button>
                          </div>
                        </div>

                        <label className="arena-field w-amount">
                          <span>授信额度 (CNY)</span>
                          <input
                            className="mono"
                            value={creditAuthAmount}
                            onChange={(e) => setCreditAuthAmount(e.target.value)}
                            placeholder="1000000.00"
                          />
                        </label>
                      </div>

                      <div className="arena-ticket-footer">
                        <div className="rd-quick-amounts">
                          <span className="trade-cell-muted">快捷额：</span>
                          {QUICK_CREDIT_AMOUNTS.map((item) => (
                            <button
                              key={item.value}
                              type="button"
                              className={`rd-preset-chip mono${
                                creditAuthAmount === item.value ? " is-active" : ""
                              }`}
                              onClick={() => setCreditAuthAmount(item.value)}
                            >
                              {item.label}
                            </button>
                          ))}
                        </div>

                        <button
                          type="button"
                          className="gt-btn-primary arena-submit-btn"
                          disabled={
                            !selectedBankBranch || !creditAuthAmount.trim() || Boolean(busyKey)
                          }
                          onClick={handleSendCredit}
                        >
                          下发调额 (CES.026) →
                        </button>
                      </div>
                    </>
                  ) : (
                    <div className="rd-relation-panel">
                      <div className="rd-relation-summary">
                        <span>
                          目标关系：
                          <b className="mono">
                            {bankName} ({selectedBankBranch || "-"}) ↔ {pbocName} (
                            {selectedPbocBranch || "-"})
                          </b>
                        </span>
                        <small>
                          下发 CES.027 后同步更新受理关系台账并刷新顶部状态徽标
                        </small>
                      </div>
                      <div className="arena-inbox-actions">
                        <button
                          type="button"
                          className="gt-btn-primary arena-submit-btn"
                          disabled={
                            !selectedBankBranch || !selectedPbocBranch || Boolean(busyKey)
                          }
                          onClick={() => handleSendRelation("0")}
                        >
                          ✓ 建立受理关系 (0)
                        </button>
                        <button
                          type="button"
                          className="gt-btn"
                          style={{ height: 33 }}
                          disabled={
                            !selectedBankBranch || !selectedPbocBranch || Boolean(busyKey)
                          }
                          onClick={() => handleSendRelation("1")}
                        >
                          ✕ 解除关系 (1)
                        </button>
                      </div>
                    </div>
                  )}
                </div>
              </div>
            </div>

            {/* ③ 生效授信与近期审批回执（自然填满右栏下半区，左右 1:1 等高） */}
            <div className="rd-snapshot-section">
              <div className="arena-section-label" style={{ marginBottom: 0 }}>
                <span>③ 生效授信与近期审批回执</span>
                <div className="arena-filter-seg" role="radiogroup" aria-label="回执查看范围">
                  <button
                    type="button"
                    role="radio"
                    aria-checked={recentAllMarket}
                    className={`arena-filter-seg-btn${recentAllMarket ? " is-active" : ""}`}
                    onClick={() => setRecentAllMarket(true)}
                  >
                    全市场 ({applies.length})
                  </button>
                  <button
                    type="button"
                    role="radio"
                    aria-checked={!recentAllMarket}
                    className={`arena-filter-seg-btn${!recentAllMarket ? " is-active" : ""}`}
                    onClick={() => setRecentAllMarket(false)}
                  >
                    仅本商行
                  </button>
                </div>
              </div>

              <div className="rd-snapshot-card">
                <div className="rd-snapshot-bar">
                  <div className="rd-snapshot-chips">
                    <span className="gt-tag is-green">生效授信 {activeCreditsCount} 条</span>
                    <span className="gt-tag is-blue">有效受理关系 {activeRelationsCount} 条</span>
                  </div>
                  <span className="mono trade-cell-muted">
                    与完整台账实时同步 · 最近 {recentApplies.length} 笔
                  </span>
                </div>

                <div className="rd-snapshot-list">
                  {recentApplies.length === 0 ? (
                    <div className="arena-empty-box" style={{ margin: 12 }}>
                      暂无再贴现申请或审批回执记录
                    </div>
                  ) : (
                    recentApplies.map((row) => {
                      const meta = RECENT_STATUS_META[row.applyStatus] || {
                        label: row.applyStatus,
                        cls: "status-pending",
                      };
                      const rqName = participantMap.get(row.rqBranch)?.name || row.rqBranch;
                      return (
                        <div key={row.id} className="rd-snapshot-row">
                          <div className="rd-snapshot-main">
                            <div className="rd-snapshot-top">
                              <span className="mono" style={{ fontWeight: 700 }}>
                                {row.applyId}
                              </span>
                              <span className="trade-type-chip">
                                {REDISCOUNT_BUSI_LABELS[row.businessType] || row.businessType}
                              </span>
                              <span className={`pill ${meta.cls}`}>{meta.label}</span>
                            </div>
                            <div className="rd-snapshot-sub mono">
                              {rqName} · ¥{formatAmount(row.sumAmount)} ·{" "}
                              {shortPct(row.tradeRate)} · {row.tenorDays} 天
                              {row.dealId ? ` · 成交 ${row.dealId}` : ""}
                            </div>
                          </div>

                          <div className="rd-snapshot-actions">
                            {(row.businessCaseId ||
                              row.responseMessageInstanceId ||
                              row.applicationMessageInstanceId) &&
                              onOpenTrace && (
                                <button
                                  type="button"
                                  className="gt-trigger-btn is-compact"
                                  onClick={() =>
                                    onOpenTrace({
                                      businessCaseId: row.businessCaseId ?? null,
                                      messageInstanceId: row.businessCaseId
                                        ? null
                                        : row.responseMessageInstanceId ||
                                          row.applicationMessageInstanceId,
                                    })
                                  }
                                >
                                  报文链路
                                </button>
                              )}
                            {onOpenMessageDrawer &&
                              (row.responseMessageInstanceId ||
                                row.lastMessageInstanceId ||
                                row.applicationMessageInstanceId) && (
                                <button
                                  type="button"
                                  className="gt-btn"
                                  style={{ height: 24, padding: "0 8px", fontSize: 11.5 }}
                                  onClick={() =>
                                    onOpenMessageDrawer(
                                      row.responseMessageInstanceId ||
                                        row.lastMessageInstanceId ||
                                        row.applicationMessageInstanceId,
                                    )
                                  }
                                >
                                  看报文
                                </button>
                              )}
                          </div>
                        </div>
                      );
                    })
                  )}
                </div>
              </div>
            </div>
          </div>
        </section>
      </div>
    </div>
  );
}
