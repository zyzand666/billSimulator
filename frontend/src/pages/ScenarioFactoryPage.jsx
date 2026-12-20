import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { fetchJson } from "../api/client";
import { createPortal } from "react-dom";
import { BillGenealogyModal } from "../components/BillGenealogyModal";
import { BillSpecimenModal } from "../components/BillSpecimenModal";
import { DatePicker } from "../components/DatePicker";
import { FilterCombobox } from "../components/FilterCombobox";
import { PaginationBar } from "../components/PaginationBar";
import { RecourseLiabilityModal } from "../components/RecourseLiabilityModal";
import { TimeCell } from "../components/TimeCell";
import { copyTextSafe } from "../utils/clipboard";
import { formatAmount } from "../utils/formatters";
import {
  AMOUNT_QUICK_PICKS,
  HOPS_QUICK_PICKS,
  QUANTITY_QUICK_PICKS,
  QUICK_RECIPES,
  STEP_PALETTE,
  TENOR_QUICK_PICKS,
  describeStepToken,
  formatAmountCompact,
  loadSavedRecipes,
  persistSavedRecipes,
} from "../constants/scenarioRecipes";
import "../styles/scenarioFactory.css";

import {
  BILL_TYPE_OPTIONS,
  SPLIT_FLAG_OPTIONS,
  SETTLEMENT_MODE_OPTIONS,
  BACK_ENDORSE_TYPE_OPTIONS,
  SPLIT_BUSINESS_TYPE_OPTIONS,
  SPLIT_MODE_OPTIONS,
  SPLIT_COUNT_QUICK_PICKS,
  WARP_MODE_OPTIONS,
  RUN_STATUS_FILTER_OPTIONS,
  RUNS_PAGE_SIZE_OPTIONS,
  EXTERNAL_POLICY_LABELS,
  TRIGGER_SOURCE_LABELS,
  SfBadge,
  RUN_STATUS_META,
  STEP_STATUS_META,
  formatBillSubrange,
  TimeWarpBillCombobox,
  parsePartyKey,
  makePartyKey,
  TokenPopover,
} from "./scenarioFactory/ScenarioFactoryParts";

export function ScenarioFactoryPage({
  refreshTick = 0,
  onOpenBill,
  onOpenMessage,
  showNotice,
}) {
  const [activeTab, setActiveTab] = useState("factory");
  const [catalog, setCatalog] = useState(null);
  const [catalogLoading, setCatalogLoading] = useState(false);
  const [errorMessage, setErrorMessage] = useState("");

  // 一句话许愿栏 + 快捷配方 + 个人收藏
  const [wishText, setWishText] = useState("");
  const [parsingWish, setParsingWish] = useState(false);
  const [activeQuickKey, setActiveQuickKey] = useState("SPLIT_MULTI_ENDORSE");
  const [savedRecipes, setSavedRecipes] = useState(() => loadSavedRecipes());
  const [complianceAdjustments, setComplianceAdjustments] = useState([]);
  const [parseWarnings, setParseWarnings] = useState([]);

  // 自由组合造票核心状态（自然语言填空句）
  const [quantity, setQuantity] = useState("1");
  const [billType, setBillType] = useState("AC01");
  const [amount, setAmount] = useState("500000.00");
  const [splitFlag, setSplitFlag] = useState("1");
  const [tenorDays, setTenorDays] = useState("120");
  const [drawerKey, setDrawerKey] = useState("");
  const [acceptorKey, setAcceptorKey] = useState("");
  const [payeeKey, setPayeeKey] = useState("");
  const [steps, setSteps] = useState(() => [
    { id: "s-init-1", stepType: "ENDORSE", hops: 2 },
    {
      id: "s-init-2",
      stepType: "SPLIT",
      splitCount: 3,
      splitBusinessType: "ENDORSEMENT",
      splitMode: "REMAINDER_CHAIN",
      customSplitAmountsText: "",
    },
  ]);
  const [runName, setRunName] = useState("");

  // 外部交付与本机工作站认领
  const [targetChannelCode, setTargetChannelCode] = useState("");
  const [targetParticipantCode, setTargetParticipantCode] = useState("");
  const [externalPolicy, setExternalPolicy] = useState("INTERNAL_ONLY");
  const [externalSyncMode, setExternalSyncMode] = useState("SYNC_FINAL_CIM025");
  const [claimWorkstationId, setClaimWorkstationId] = useState("");

  // 当前打开的词块 Popover
  const [activePopover, setActivePopover] = useState(null);

  // 右栏视图：preview（实时编排预览） / result（执行结果与批量产物）
  const [rightView, setRightView] = useState("preview");
  const [showMcpJson, setShowMcpJson] = useState(false);

  // 运行与批量详情
  const [submitting, setSubmitting] = useState(false);
  const [continuing, setContinuing] = useState(false);
  const [activeRunDetail, setActiveRunDetail] = useState(null);
  const [batchRuns, setBatchRuns] = useState([]);

  // 历史台账（服务端分页）
  const [runsData, setRunsData] = useState({
    content: [],
    totalElements: 0,
    totalPages: 1,
    page: 0,
    size: 10,
  });
  const [runsLoading, setRunsLoading] = useState(false);
  const [filterStatus, setFilterStatus] = useState("");
  const [filterPresetCode, setFilterPresetCode] = useState("");
  const [filterPackageNo, setFilterPackageNo] = useState("");
  const [debouncedPackageNo, setDebouncedPackageNo] = useState("");
  const [runsPage, setRunsPage] = useState(0);
  const [runsPageSize, setRunsPageSize] = useState(10);

  // 单票时空机状态
  const [warpPackageNo, setWarpPackageNo] = useState("");
  const [warpSelectedBill, setWarpSelectedBill] = useState(null);
  const [warpBillsRefreshTick, setWarpBillsRefreshTick] = useState(0);
  const [warpMode, setWarpMode] = useState("SET_DUE_OFFSET");
  const [warpDueOffset, setWarpDueOffset] = useState("1");
  const [warpDeltaDays, setWarpDeltaDays] = useState("-30");
  const [warpTargetIssueDate, setWarpTargetIssueDate] = useState("");
  const [warpTargetDueDate, setWarpTargetDueDate] = useState("");
  const [warpRepoOpenOffset, setWarpRepoOpenOffset] = useState("");
  const [warpRepoDueOffset, setWarpRepoDueOffset] = useState("");
  const [warpTriggerPrompt, setWarpTriggerPrompt] = useState(false);
  const [warpTriggerRepoMaturity, setWarpTriggerRepoMaturity] = useState(false);
  const [warpSubmitting, setWarpSubmitting] = useState(false);
  const [warpResult, setWarpResult] = useState(null);
  const [warpError, setWarpError] = useState("");

  // 内嵌联动弹窗（子票星图 / 仿真票面 / 追索权连带责任地图）
  const [starMapBillId, setStarMapBillId] = useState(null);
  const [specimenBillId, setSpecimenBillId] = useState(null);
  const [recourseBillId, setRecourseBillId] = useState(null);

  const loadCatalog = useCallback(async () => {
    setCatalogLoading(true);
    try {
      const data = await fetchJson("/api/test-tools/scenario-factory/presets");
      setCatalog(data);
    } catch (err) {
      setErrorMessage(err.message);
    } finally {
      setCatalogLoading(false);
    }
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedPackageNo(filterPackageNo.trim());
    }, 240);
    return () => window.clearTimeout(timer);
  }, [filterPackageNo]);

  const loadRuns = useCallback(
    async (pageIndex = runsPage, pageSizeValue = runsPageSize) => {
      setRunsLoading(true);
      try {
        const params = new URLSearchParams();
        params.set("page", String(pageIndex));
        params.set("size", String(pageSizeValue));
        if (filterStatus) params.set("runStatus", filterStatus);
        if (filterPresetCode) params.set("presetCode", filterPresetCode);
        if (debouncedPackageNo) params.set("packageNo", debouncedPackageNo);
        const data = await fetchJson(`/api/test-tools/scenario-factory/runs?${params.toString()}`);
        setRunsData(data);
        if (typeof data?.page === "number" && data.page !== pageIndex) {
          setRunsPage(data.page);
        }
      } catch (err) {
        setErrorMessage(err.message);
      } finally {
        setRunsLoading(false);
      }
    },
    [debouncedPackageNo, filterPresetCode, filterStatus, runsPage, runsPageSize],
  );

  useEffect(() => {
    loadCatalog();
  }, [loadCatalog, refreshTick]);

  useEffect(() => {
    loadRuns(runsPage, runsPageSize);
  }, [loadRuns, runsPage, runsPageSize, refreshTick]);

  // 主体候选列表（真实企业与承兑机构）
  const allEnterprises = useMemo(() => catalog?.allEnterprises ?? [], [catalog]);
  const allBranches = useMemo(() => catalog?.allBranches ?? [], [catalog]);

  const accountByKey = useMemo(() => {
    const map = {};
    allEnterprises.forEach((acc) => {
      map[makePartyKey(acc.channelCode, acc.participantCode)] = { ...acc, isEnterprise: true };
    });
    allBranches.forEach((acc) => {
      map[makePartyKey(acc.channelCode, acc.participantCode)] = { ...acc, isEnterprise: false };
    });
    return map;
  }, [allEnterprises, allBranches]);

  const drawerObj = drawerKey ? accountByKey[drawerKey] ?? null : null;
  const acceptorObj = acceptorKey ? accountByKey[acceptorKey] ?? null : null;
  const payeeObj = payeeKey ? accountByKey[payeeKey] ?? null : null;

  const drawerOptions = useMemo(
    () =>
      allEnterprises.map((ent) => ({
        value: makePartyKey(ent.channelCode, ent.participantCode),
        primary: ent.displayName || ent.participantCode,
        secondary: `${ent.internal ? "内场" : "外部"}渠道 ${ent.channelCode} · 账号 ${ent.participantCode}`,
      })),
    [allEnterprises],
  );

  const acceptorOptions = useMemo(() => {
    const list = billType === "AC02" ? allEnterprises : allBranches;
    return list.map((acc) => ({
      value: makePartyKey(acc.channelCode, acc.participantCode),
      primary: acc.displayName || acc.participantCode,
      secondary: `${acc.internal ? "内场" : "外部"}渠道 ${acc.channelCode} · ${billType === "AC02" ? "企业承兑" : "银行/财司承兑"} · ${acc.participantCode}`,
    }));
  }, [allBranches, allEnterprises, billType]);

  const payeeOptions = useMemo(() => {
    return allEnterprises
      .filter((ent) => {
        if (billType === "AC01" && drawerObj?.socialCode && ent.socialCode) {
          return ent.socialCode !== drawerObj.socialCode;
        }
        if (billType === "AC02" && acceptorObj?.socialCode && ent.socialCode) {
          return ent.socialCode !== acceptorObj.socialCode;
        }
        return true;
      })
      .map((ent) => ({
        value: makePartyKey(ent.channelCode, ent.participantCode),
        primary: ent.displayName || ent.participantCode,
        secondary: `${ent.internal ? "内场" : "外部"}渠道 ${ent.channelCode} · 账号 ${ent.participantCode}`,
      }));
  }, [allEnterprises, billType, drawerObj, acceptorObj]);

  const selectedChannelObj = useMemo(() => {
    if (!catalog?.externalChannels || !targetChannelCode) return null;
    return catalog.externalChannels.find((ch) => ch.channelCode === targetChannelCode) ?? null;
  }, [catalog, targetChannelCode]);

  const externalChannelOptions = useMemo(
    () =>
      (catalog?.externalChannels ?? []).map((ch) => ({
        value: ch.channelCode,
        primary: `外部渠道 ${ch.channelCode}`,
        secondary: `已接入 ${ch.enterprises?.length ?? 0} 家企业 · 选此项后票据将交付该系统`,
      })),
    [catalog],
  );

  const targetEnterpriseOptions = useMemo(
    () =>
      (selectedChannelObj?.enterprises ?? []).map((ent) => ({
        value: ent.participantCode,
        primary: ent.displayName || ent.participantCode,
        secondary: `渠道 ${ent.channelCode} · 电票账号 ${ent.participantCode}`,
      })),
    [selectedChannelObj],
  );

  const workstationOptions = useMemo(
    () =>
      (catalog?.workstations ?? []).map((ws) => ({
        value: String(ws.id),
        primary: ws.devName || `工作站 #${ws.id}`,
        secondary: `${ws.workstationIp || "-"} · 后续下行报文优先发往此开发者本机`,
      })),
    [catalog],
  );

  const selectedPolicyObj = useMemo(
    () => (catalog?.externalPolicies ?? []).find((p) => p.code === externalPolicy) ?? null,
    [catalog, externalPolicy],
  );

  const selectedSyncModeObj = useMemo(
    () => (catalog?.externalSyncModes ?? []).find((m) => m.code === externalSyncMode) ?? null,
    [catalog, externalSyncMode],
  );

  const selectedWorkstationObj = useMemo(
    () =>
      (catalog?.workstations ?? []).find((ws) => String(ws.id) === String(claimWorkstationId)) ??
      null,
    [catalog, claimWorkstationId],
  );

  const presetFilterOptions = useMemo(() => {
    const base = [
      {
        value: "COMPOSABLE_RECIPE",
        primary: "自由组合 / 许愿造票",
        secondary: "自然语言填空句或内网 AI MCP 自由组合编排",
      },
    ];
    (catalog?.presets ?? []).forEach((p) => {
      base.push({
        value: p.presetCode,
        primary: p.title,
        secondary: `${p.category} · ${p.chain}`,
      });
    });
    return base;
  }, [catalog]);

  const presetTitleByCode = useMemo(() => {
    const map = { COMPOSABLE_RECIPE: "自由组合 / 许愿造票" };
    (catalog?.presets ?? []).forEach((p) => {
      map[p.presetCode] = p.title;
    });
    return map;
  }, [catalog]);

  const hasHistoryFilters = Boolean(filterStatus || filterPresetCode || filterPackageNo.trim());

  const handleResetHistoryFilters = () => {
    setFilterStatus("");
    setFilterPresetCode("");
    setFilterPackageNo("");
    setDebouncedPackageNo("");
    setRunsPage(0);
  };

  // 打开某个词块的就地编辑浮层
  const openTokenPopover = (event, type, stepIndex = null) => {
    event.stopPropagation();
    const rect = event.currentTarget.getBoundingClientRect();
    setActivePopover({ type, stepIndex, anchorRect: rect });
  };

  const closePopover = useCallback(() => setActivePopover(null), []);

  // 应用快捷配方
  const applyRecipeData = (recipe, key = "") => {
    setActiveQuickKey(key);
    setComplianceAdjustments([]);
    setParseWarnings([]);
    setQuantity(String(recipe.quantity ?? 1));
    setBillType(recipe.billType ?? "AC01");
    setAmount(String(recipe.amount ?? "100000.00"));
    setSplitFlag(recipe.splitFlag ?? "1");
    setTenorDays(String(recipe.tenorDays ?? 90));
    setDrawerKey(recipe.drawerKey ?? "");
    setAcceptorKey(recipe.acceptorKey ?? "");
    setPayeeKey(recipe.payeeKey ?? "");
    setSteps(
      (recipe.steps ?? []).map((st, i) => ({
        ...st,
        id: `s-${Date.now()}-${i}`,
      })),
    );
    if (recipe.targetChannelCode !== undefined) {
      setTargetChannelCode(recipe.targetChannelCode || "");
      setTargetParticipantCode(recipe.targetParticipantCode || "");
      setExternalPolicy(
        recipe.targetChannelCode ? recipe.externalPolicy || "INTERNAL_BUILD_HANDOFF" : "INTERNAL_ONLY",
      );
      setExternalSyncMode(recipe.externalSyncMode || "SYNC_FINAL_CIM025");
    }
    setRightView("preview");
    closePopover();
  };

  const handleResetMinimal = () => {
    applyRecipeData(QUICK_RECIPES[0].recipe, QUICK_RECIPES[0].key);
    setTargetChannelCode("");
    setTargetParticipantCode("");
    setExternalPolicy("INTERNAL_ONLY");
    setClaimWorkstationId("");
    setWishText("");
    setRunName("");
  };

  // 解析一句话许愿
  const handleParseWish = async () => {
    const trimmed = wishText.trim();
    if (!trimmed) {
      showNotice?.("请先输入一句造票描述，如：出3张50万银票，背书2手，回头票，拆包3笔，明日到期");
      return;
    }
    setParsingWish(true);
    setErrorMessage("");
    try {
      const parsed = await fetchJson("/api/test-tools/scenario-factory/parse-wish", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ wishText: trimmed }),
      });
      const req = parsed?.request;
      if (req) {
        setActiveQuickKey("");
        setQuantity(String(req.quantity ?? 1));
        setBillType(req.billType ?? "AC01");
        setAmount(req.amount != null ? Number(req.amount).toFixed(2) : "100000.00");
        setSplitFlag(req.splitFlag ?? "1");
        setTenorDays(String(req.tenorDays ?? 90));
        setDrawerKey(makePartyKey(req.drawerChannelCode, req.drawerParticipantCode));
        setAcceptorKey(makePartyKey(req.acceptorChannelCode, req.acceptorParticipantCode));
        setPayeeKey(makePartyKey(req.payeeChannelCode, req.payeeParticipantCode));
        setSteps(
          (req.steps ?? []).map((st, idx) => ({
            ...st,
            id: `w-${Date.now()}-${idx}`,
            discountRate: st.discountRate != null ? String(st.discountRate) : "0.024",
            settlementMode: st.settlementMode || "ST02",
            customSplitAmountsText: Array.isArray(st.splitAmounts) ? st.splitAmounts.join(", ") : "",
          })),
        );
        if (req.targetChannelCode) {
          setTargetChannelCode(req.targetChannelCode);
          const ch = catalog?.externalChannels?.find((item) => item.channelCode === req.targetChannelCode);
          setTargetParticipantCode(
            req.targetParticipantCode || ch?.enterprises?.[0]?.participantCode || "",
          );
          setExternalPolicy(req.externalPolicy || "INTERNAL_BUILD_HANDOFF");
          setExternalSyncMode(req.externalSyncMode || "SYNC_FINAL_CIM025");
        } else {
          setTargetChannelCode("");
          setTargetParticipantCode("");
          setExternalPolicy("INTERNAL_ONLY");
        }
        setComplianceAdjustments(parsed.complianceAdjustments ?? []);
        setParseWarnings(parsed.warnings ?? []);
        setRightView("preview");
        showNotice?.(
          (parsed.warnings ?? []).length > 0
            ? "已解析填入造票句（有部分未匹配项，请查看下方提示）"
            : "已将自然语言愿望解析填入造票句，可继续点击词块微调或直接合成",
        );
      }
    } catch (err) {
      setErrorMessage(err.message);
    } finally {
      setParsingWish(false);
    }
  };

  // 流转步骤操作（增/改/移/删）
  const handleAddStep = (paletteItem) => {
    const nextStep = { ...paletteItem.defaults(), id: `s-${Date.now()}-${Math.random()}` };
    setSteps((prev) => [...prev, nextStep]);
    setActiveQuickKey("");
    if (nextStep.stepType === "SPLIT" && splitFlag !== "1") {
      setSplitFlag("1");
      setComplianceAdjustments(["添加「多次拆包」后，已自动开启可拆分标识（splitFlag=1）"]);
    }
    setRightView("preview");
    closePopover();
  };

  const handleUpdateStep = (index, patch) => {
    setSteps((prev) =>
      prev.map((item, idx) => (idx === index ? { ...item, ...patch } : item)),
    );
    setActiveQuickKey("");
    if (patch.backEndorseType === "ACCEPTOR_RETURN" && billType !== "AC02") {
      setBillType("AC02");
      setAcceptorKey("");
      setComplianceAdjustments(["「承兑人回头」仅适用于商票，已自动切换为商业承兑汇票（AC02）"]);
    }
  };

  const handleMoveStep = (index, delta) => {
    const target = index + delta;
    if (target < 0 || target >= steps.length) return;
    setSteps((prev) => {
      const next = [...prev];
      const [moved] = next.splice(index, 1);
      next.splice(target, 0, moved);
      return next;
    });
    setActiveQuickKey("");
  };

  const handleRemoveStep = (index) => {
    setSteps((prev) => prev.filter((_, idx) => idx !== index));
    setActiveQuickKey("");
    closePopover();
  };

  const handleChannelChange = (nextChannel) => {
    setTargetChannelCode(nextChannel);
    if (!nextChannel) {
      setTargetParticipantCode("");
      setExternalPolicy("INTERNAL_ONLY");
      return;
    }
    const ch = catalog?.externalChannels?.find((item) => item.channelCode === nextChannel);
    setTargetParticipantCode(ch?.enterprises?.[0]?.participantCode ?? "");
    if (externalPolicy === "INTERNAL_ONLY") {
      setExternalPolicy("INTERNAL_BUILD_HANDOFF");
    }
  };

  // 实时构建提交载荷、自然语言确认句、CPES 协议执行链与合规警告
  const buildRequestPayload = useCallback(() => {
    const drawer = parsePartyKey(drawerKey);
    const acceptor = parsePartyKey(acceptorKey);
    const payee = parsePartyKey(payeeKey);
    const hasSplit = steps.some((s) => s.stepType === "SPLIT");

    const serializedSteps = steps.map((s) => {
      const out = { stepType: s.stepType };
      if (s.stepType === "ENDORSE") {
        out.hops = Number(s.hops) || 2;
      } else if (s.stepType === "BACK_ENDORSE") {
        out.backEndorseType = s.backEndorseType || "DRAWER_RETURN";
        out.hops = Number(s.hops) || 2;
      } else if (s.stepType === "SPLIT") {
        out.splitCount = Number(s.splitCount) || 3;
        out.splitBusinessType = s.splitBusinessType || "MIXED";
        out.splitMode = s.splitMode || "REMAINDER_CHAIN";
        if (s.customSplitAmountsText?.trim()) {
          const parsedAmts = s.customSplitAmountsText
            .split(/[,，\s]+/)
            .map((v) => Number(v.trim()))
            .filter((n) => Number.isFinite(n) && n > 0);
          if (parsedAmts.length > 0) out.splitAmounts = parsedAmts;
        }
      } else if (s.stepType === "DISCOUNT_BUYOUT") {
        out.discountRate = Number(s.discountRate) || 0.024;
        out.settlementMode = s.settlementMode || "ST02";
        out.tradeReady = Boolean(s.tradeReady);
      } else if (s.stepType === "DISCOUNT_REPO") {
        out.discountRate = Number(s.discountRate) || 0.024;
        out.settlementMode = s.settlementMode || "ST02";
        out.openRepoWindow = s.openRepoWindow !== false;
      } else if (s.stepType === "TIME_WARP") {
        out.dueOffsetDays = Number.isFinite(Number(s.dueOffsetDays)) ? Number(s.dueOffsetDays) : 1;
        out.triggerPromptPayment = Boolean(s.triggerPromptPayment);
      }
      return out;
    });

    return {
      presetCode: "COMPOSABLE_RECIPE",
      quantity: Math.max(1, Math.min(20, Number(quantity) || 1)),
      runName: runName.trim() || null,
      billType,
      amount: Number(amount) || 100000,
      splitFlag: hasSplit ? "1" : splitFlag,
      tenorDays: Math.max(1, Math.min(180, Number(tenorDays) || 90)),
      drawerChannelCode: drawer.channelCode,
      drawerParticipantCode: drawer.participantCode,
      acceptorChannelCode: acceptor.channelCode,
      acceptorParticipantCode: acceptor.participantCode,
      payeeChannelCode: payee.channelCode,
      payeeParticipantCode: payee.participantCode,
      steps: serializedSteps,
      externalPolicy: targetChannelCode ? externalPolicy : "INTERNAL_ONLY",
      externalSyncMode,
      targetChannelCode: targetChannelCode || null,
      targetParticipantCode: targetParticipantCode || null,
      claimWorkstationId: claimWorkstationId ? Number(claimWorkstationId) : null,
      triggerSource: "WEB_UI",
    };
  }, [
    acceptorKey,
    amount,
    billType,
    claimWorkstationId,
    drawerKey,
    externalPolicy,
    externalSyncMode,
    payeeKey,
    quantity,
    runName,
    splitFlag,
    steps,
    targetChannelCode,
    targetParticipantCode,
    tenorDays,
  ]);

  const livePreview = useMemo(() => {
    const qty = Math.max(1, Math.min(20, Number(quantity) || 1));
    const unitAmt = Number(amount) || 0;
    let estBillsPerPkg = 1;
    const protocolSteps = [
      "NES.001 出票信息登记",
      "NES.002 提示承兑签收",
      "NES.003 提示收票签收",
    ];
    const warnings = [...parseWarnings];
    let buyoutIdx = -1;
    let dishonorIdx = -1;
    let splitIdx = -1;
    let backIdx = -1;

    if (billType === "AC01" && drawerObj?.socialCode && payeeObj?.socialCode && drawerObj.socialCode === payeeObj.socialCode) {
      warnings.push("银票 (AC01) 出票人与收票人不能为同一企业，请更换其中一方。");
    }
    if (billType === "AC02" && acceptorObj?.socialCode && payeeObj?.socialCode && acceptorObj.socialCode === payeeObj.socialCode) {
      warnings.push("商票 (AC02) 承兑人与收票人不能为同一企业，请更换其中一方。");
    }

    steps.forEach((s, i) => {
      if (s.stepType === "DISCOUNT_BUYOUT" && buyoutIdx < 0) buyoutIdx = i;
      if (s.stepType === "DISHONOR" && dishonorIdx < 0) dishonorIdx = i;
      if (s.stepType === "SPLIT" && splitIdx < 0) splitIdx = i;
      if (s.stepType === "BACK_ENDORSE" && backIdx < 0) backIdx = i;
      if (buyoutIdx >= 0 && i > buyoutIdx && ["ENDORSE", "BACK_ENDORSE", "PLEDGE"].includes(s.stepType)) {
        warnings.push(`第 ${buyoutIdx + 1} 步已买断贴现，建议把第 ${i + 1} 步移到贴现之前（点词块上的 ← 即可调整）。`);
      }
      if (dishonorIdx >= 0 && i > dishonorIdx && s.stepType !== "TIME_WARP") {
        warnings.push(`第 ${dishonorIdx + 1} 步已到期拒付，建议放在最后一步。`);
      }

      if (s.stepType === "ENDORSE") {
        protocolSteps.push(`NES.006 连续背书 × ${s.hops || 2} 手`);
      } else if (s.stepType === "SPLIT") {
        const cnt = Number(s.splitCount) || 3;
        estBillsPerPkg += cnt;
        protocolSteps.push(`拆包交易 × ${cnt} 笔（${describeStepToken(s).label}）`);
      } else if (s.stepType === "BACK_ENDORSE") {
        protocolSteps.push(`NES.006 ${describeStepToken(s).label}`);
      } else if (s.stepType === "PLEDGE") {
        protocolSteps.push("NES.009 质押申请与签收");
      } else if (s.stepType === "DISCOUNT_BUYOUT") {
        protocolSteps.push(`NES.007 买断式贴现 (${s.settlementMode || "ST02"})`);
      } else if (s.stepType === "DISCOUNT_REPO") {
        protocolSteps.push(`NES.007 回购式贴现 (BC09)`);
        if (s.openRepoWindow !== false) {
          protocolSteps.push("单票时空机 · 打开回购赎回窗口");
        }
      } else if (s.stepType === "TIME_WARP") {
        protocolSteps.push(`单票时空机 · ${describeStepToken(s).label}`);
      } else if (s.stepType === "DISHONOR") {
        protocolSteps.push("单票时空机 · 折叠至今日到期 (T=0)");
        protocolSteps.push("NES.011 提示付款并模拟拒付 (SU01)");
      }
    });

    if (targetChannelCode && externalPolicy !== "INTERNAL_ONLY") {
      protocolSteps.push(`CIM.003 + CIM.025 下行交付外部渠道 ${targetChannelCode}`);
    }

    const stepPhrases = steps.map((s) => describeStepToken(s).label);
    const naturalWish = `出${qty}张${formatAmountCompact(unitAmt)}${billType === "AC02" ? "商票" : "银票"}${
      drawerObj ? `，出票人${drawerObj.displayName}` : ""
    }${acceptorObj ? `，承兑人${acceptorObj.displayName}` : ""}${
      payeeObj ? `，收票人${payeeObj.displayName}` : ""
    }${stepPhrases.length > 0 ? `，${stepPhrases.join("，")}` : ""}${
      targetChannelCode ? `，交付外部渠道${targetChannelCode}` : ""
    }`;

    return {
      qty,
      estTotalBills: qty * estBillsPerPkg,
      totalFaceAmount: qty * unitAmt,
      protocolSteps,
      warnings,
      splitBeforeBack: splitIdx >= 0 && backIdx > splitIdx,
      splitIdx,
      backIdx,
      naturalWish,
    };
  }, [
    acceptorObj,
    amount,
    billType,
    drawerObj,
    externalPolicy,
    parseWarnings,
    payeeObj,
    quantity,
    steps,
    targetChannelCode,
  ]);

  const mcpSnippetJson = useMemo(() => {
    const payload = buildRequestPayload();
    const compactArgs = {
      wishText: livePreview.naturalWish,
      presetCode: payload.presetCode,
      quantity: payload.quantity,
      billType: payload.billType,
      amount: payload.amount,
      tenorDays: payload.tenorDays,
      ...(payload.drawerParticipantCode
        ? { drawerChannelCode: payload.drawerChannelCode, drawerParticipantCode: payload.drawerParticipantCode }
        : {}),
      ...(payload.acceptorParticipantCode
        ? { acceptorChannelCode: payload.acceptorChannelCode, acceptorParticipantCode: payload.acceptorParticipantCode }
        : {}),
      ...(payload.payeeParticipantCode
        ? { payeeChannelCode: payload.payeeChannelCode, payeeParticipantCode: payload.payeeParticipantCode }
        : {}),
      steps: payload.steps,
      externalPolicy: payload.externalPolicy,
      ...(payload.targetChannelCode ? { targetChannelCode: payload.targetChannelCode } : {}),
    };
    return JSON.stringify({ tool: "cpes_create_scenario_bill", arguments: compactArgs }, null, 2);
  }, [buildRequestPayload, livePreview.naturalWish]);

  const handleSaveRecipe = () => {
    const autoName =
      runName.trim() ||
      `${quantity}张${billType === "AC02" ? "商票" : "银票"}${
        steps.length > 0 ? `·${describeStepToken(steps[0]).label}` : ""
      }`;
    const nextItem = {
      id: `saved-${Date.now()}`,
      label: autoName,
      recipe: {
        quantity: Number(quantity) || 1,
        billType,
        amount,
        splitFlag,
        tenorDays,
        drawerKey,
        acceptorKey,
        payeeKey,
        steps: steps.map(({ id, ...rest }) => rest),
        targetChannelCode,
        targetParticipantCode,
        externalPolicy,
        externalSyncMode,
      },
    };
    const nextList = [nextItem, ...savedRecipes].slice(0, 12);
    setSavedRecipes(nextList);
    persistSavedRecipes(nextList);
    showNotice?.(`已收藏配方「${autoName}」，下次点击顶部胶囊即可一键复现`);
  };

  const handleDeleteSavedRecipe = (id) => {
    const nextList = savedRecipes.filter((item) => item.id !== id);
    setSavedRecipes(nextList);
    persistSavedRecipes(nextList);
  };

  const handleRunScenario = async (event) => {
    event?.preventDefault();
    setSubmitting(true);
    setErrorMessage("");
    closePopover();
    try {
      const payload = buildRequestPayload();
      const detail = await fetchJson("/api/test-tools/scenario-factory/runs", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      setActiveRunDetail(detail);
      setBatchRuns(Array.isArray(detail?.batchRuns) ? detail.batchRuns : []);
      setRightView("result");
      if (detail?.run?.packageNo) {
        setWarpPackageNo(detail.run.packageNo);
      }
      setWarpBillsRefreshTick((t) => t + 1);
      const countMsg = detail?.batchCount > 1 ? `批量 ${detail.batchCount} 张造票完成！` : "场景造票完成！";
      showNotice?.(
        detail?.run?.runStatus === "WAITING_EXTERNAL"
          ? `造票已停驻在外部签收步骤（票据包 ${detail.run.packageNo}），可等待外部回复或一键代签继续`
          : `${countMsg}首包号：${detail?.run?.packageNo}`,
      );
      loadRuns(0);
      setRunsPage(0);
    } catch (err) {
      setErrorMessage(err.message);
    } finally {
      setSubmitting(false);
    }
  };

  const handleProxyContinue = async (runId) => {
    setContinuing(true);
    setErrorMessage("");
    try {
      const detail = await fetchJson(
        `/api/test-tools/scenario-factory/runs/${runId}/proxy-continue`,
        { method: "POST" },
      );
      setActiveRunDetail(detail);
      setRightView("result");
      showNotice?.(`已由模拟器代签接管并完成造票：${detail?.run?.packageNo}`);
      loadRuns(runsPage);
    } catch (err) {
      setErrorMessage(err.message);
    } finally {
      setContinuing(false);
    }
  };

  const handleOpenRunDetail = async (runId) => {
    try {
      const detail = await fetchJson(`/api/test-tools/scenario-factory/runs/${runId}`);
      setActiveRunDetail(detail);
      setRightView("result");
      if (detail?.run?.packageNo) {
        setWarpPackageNo(detail.run.packageNo);
      }
      setWarpBillsRefreshTick((t) => t + 1);
      setActiveTab("factory");
    } catch (err) {
      setErrorMessage(err.message);
    }
  };

  const handleTimeWarpSubmit = async (event) => {
    event?.preventDefault();
    setWarpSubmitting(true);
    setWarpError("");
    try {
      const payload = {
        packageNo: warpPackageNo.trim(),
        mode: warpMode,
        dueOffsetDays: warpMode === "SET_DUE_OFFSET" ? Number(warpDueOffset) : null,
        deltaDays: warpMode === "SHIFT_DAYS" ? Number(warpDeltaDays) : null,
        targetIssueDate: warpMode === "EXACT_DATES" && warpTargetIssueDate ? warpTargetIssueDate : null,
        targetDueDate: warpMode === "EXACT_DATES" ? warpTargetDueDate : null,
        repoOpenOffsetDays: warpRepoOpenOffset !== "" ? Number(warpRepoOpenOffset) : null,
        repoDueOffsetDays: warpRepoDueOffset !== "" ? Number(warpRepoDueOffset) : null,
        triggerPromptPayment: warpTriggerPrompt,
        triggerRepoMaturity: warpTriggerRepoMaturity,
        operatorSource: "WEB_UI",
      };
      const res = await fetchJson("/api/test-tools/time-warp/bill", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      setWarpResult(res);
      setWarpBillsRefreshTick((t) => t + 1);
      showNotice?.(
        `调期完成：到期日已改为 ${res.newDueDate}（全局营业日 ${res.globalBusinessDate} 保持不变）`,
      );
      if (activeRunDetail?.run?.id) {
        const refreshed = await fetchJson(
          `/api/test-tools/scenario-factory/runs/${activeRunDetail.run.id}`,
        );
        setActiveRunDetail(refreshed);
      }
    } catch (err) {
      setWarpError(err.message);
    } finally {
      setWarpSubmitting(false);
    }
  };

  const applyWarpQuickPreset = (kind) => {
    setWarpMode("SET_DUE_OFFSET");
    setWarpTriggerPrompt(false);
    setWarpTriggerRepoMaturity(false);
    if (kind === "T1") {
      setWarpDueOffset("1");
      setWarpRepoOpenOffset("");
      setWarpRepoDueOffset("");
    } else if (kind === "T0_PROMPT") {
      setWarpDueOffset("0");
      setWarpRepoOpenOffset("");
      setWarpRepoDueOffset("");
      setWarpTriggerPrompt(true);
    } else if (kind === "OVERDUE") {
      setWarpDueOffset("-1");
      setWarpRepoOpenOffset("");
      setWarpRepoDueOffset("");
    } else if (kind === "REPO_OPEN") {
      setWarpDueOffset("30");
      setWarpRepoOpenOffset("-1");
      setWarpRepoDueOffset("1");
    } else if (kind === "REPO_OVERDUE") {
      setWarpDueOffset("15");
      setWarpRepoOpenOffset("-5");
      setWarpRepoDueOffset("-1");
      setWarpTriggerRepoMaturity(true);
    }
  };

  const handleCopyText = async (text, label = "内容") => {
    const ok = await copyTextSafe(text);
    if (ok) {
      showNotice?.(`已复制${label}`);
    }
  };

  const currentRun = activeRunDetail?.run ?? null;
  const currentSteps = activeRunDetail?.steps ?? [];
  const currentBills = activeRunDetail?.bills ?? [];
  const primaryBill =
    currentBills.find((b) => b.backEndorsed) ??
    currentBills.find((b) => b.billStatus !== "已终止" && b.circulationFlag !== "已结束") ??
    currentBills[0] ??
    null;

  const deliveryTokenLabel = !targetChannelCode
    ? "仅模拟器内场生成"
    : `${selectedPolicyObj?.label || EXTERNAL_POLICY_LABELS[externalPolicy] || externalPolicy}（渠道 ${targetChannelCode}${
        selectedWorkstationObj ? ` · 直推 ${selectedWorkstationObj.devName || `#${selectedWorkstationObj.id}`}` : ""
      }）`;

  // 渲染当前打开的词块浮层内容
  const renderPopoverContent = () => {
    if (!activePopover) return null;
    const { type, stepIndex } = activePopover;

    if (type === "quantity") {
      return (
        <>
          <div className="sf-quick-row">
            {QUANTITY_QUICK_PICKS.map((n) => (
              <button
                key={n}
                type="button"
                className={`sf-quick-btn ${Number(quantity) === n ? "is-active" : ""}`}
                onClick={() => {
                  setQuantity(String(n));
                  closePopover();
                }}
              >
                {n} 张
              </button>
            ))}
          </div>
          <div className="sf-field">
            <label htmlFor="sf-pop-qty">自定义张数（1~20 张）</label>
            <input
              id="sf-pop-qty"
              type="number"
              min="1"
              max="20"
              value={quantity}
              onChange={(e) => setQuantity(e.target.value)}
            />
          </div>
        </>
      );
    }

    if (type === "billType") {
      return (
        <FilterCombobox
          id="sf-pop-bill-type"
          label="选择票据类型"
          variant="dialog"
          includeEmpty={false}
          value={billType}
          onChange={(val) => {
            setBillType(val);
            setAcceptorKey("");
            closePopover();
          }}
          options={BILL_TYPE_OPTIONS}
          hint="切换票种后，承兑人候选会自动在银行/财司（AC01）与企业（AC02）间切换。"
        />
      );
    }

    if (type === "amount") {
      return (
        <>
          <div className="sf-quick-row">
            {AMOUNT_QUICK_PICKS.map((a) => (
              <button
                key={a}
                type="button"
                className={`sf-quick-btn ${Number(amount) === a ? "is-active" : ""}`}
                onClick={() => {
                  setAmount(a.toFixed(2));
                  closePopover();
                }}
              >
                {formatAmountCompact(a)}
              </button>
            ))}
          </div>
          <div className="sf-field">
            <label htmlFor="sf-pop-amt">自定义单张票面金额（元）</label>
            <input
              id="sf-pop-amt"
              type="number"
              step="0.01"
              min="1"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
            />
          </div>
        </>
      );
    }

    if (type === "splitFlag") {
      return (
        <FilterCombobox
          id="sf-pop-split-flag"
          label="可拆分标识"
          variant="dialog"
          includeEmpty={false}
          value={splitFlag}
          onChange={(val) => {
            if (val === "0" && steps.some((s) => s.stepType === "SPLIT")) {
              setComplianceAdjustments(["当前句中包含「拆包」环节，必须保持「可拆分」标识"]);
              return;
            }
            setSplitFlag(val);
            closePopover();
          }}
          options={SPLIT_FLAG_OPTIONS}
        />
      );
    }

    if (type === "tenor") {
      return (
        <>
          <div className="sf-quick-row">
            {TENOR_QUICK_PICKS.map((d) => (
              <button
                key={d}
                type="button"
                className={`sf-quick-btn ${Number(tenorDays) === d ? "is-active" : ""}`}
                onClick={() => {
                  setTenorDays(String(d));
                  closePopover();
                }}
              >
                {d} 天
              </button>
            ))}
          </div>
          <div className="sf-field">
            <label htmlFor="sf-pop-tenor">自定义初始期限（1~180 天）</label>
            <input
              id="sf-pop-tenor"
              type="number"
              min="1"
              max="180"
              value={tenorDays}
              onChange={(e) => setTenorDays(e.target.value)}
            />
            <small className="sf-field-hint">
              以当前营业日（{catalog?.businessDate ?? "--"}）为出票日向后推算；测临期/逾期请直接添加「单票调期」词块。
            </small>
          </div>
        </>
      );
    }

    if (type === "drawer") {
      return (
        <FilterCombobox
          id="sf-pop-drawer"
          label="指定出票人企业"
          variant="dialog"
          value={drawerKey}
          onChange={(val) => {
            setDrawerKey(val);
            closePopover();
          }}
          emptyLabel="自动匹配内场出票人（默认）"
          options={drawerOptions}
          hint="留空则由模拟器自动挑选合法内场企业；也可显式指定任意已报备企业。"
        />
      );
    }

    if (type === "acceptor") {
      return (
        <FilterCombobox
          id="sf-pop-acceptor"
          label={billType === "AC02" ? "指定承兑人企业（商票 AC02）" : "指定承兑银行 / 财司（银票 AC01）"}
          variant="dialog"
          value={acceptorKey}
          onChange={(val) => {
            setAcceptorKey(val);
            closePopover();
          }}
          emptyLabel={billType === "AC02" ? "自动匹配承兑企业（默认）" : "自动匹配承兑银行（默认）"}
          options={acceptorOptions}
          hint={
            billType === "AC02"
              ? "商票由企业承兑，且承兑人不能与收票人相同。"
              : "银票/财票由直连金融机构承兑。"
          }
        />
      );
    }

    if (type === "payee") {
      return (
        <FilterCombobox
          id="sf-pop-payee"
          label="指定首手收票人企业"
          variant="dialog"
          value={payeeKey}
          onChange={(val) => {
            setPayeeKey(val);
            closePopover();
          }}
          emptyLabel="自动匹配合规收票人（默认）"
          options={payeeOptions}
          hint="已自动按 CPES 同主体校验过滤不合规企业。"
        />
      );
    }

    if (type === "addStep") {
      return (
        <div className="sf-palette-grid">
          {STEP_PALETTE.map((item) => (
            <button
              key={item.stepType}
              type="button"
              className={`sf-palette-item tone-${item.tone}`}
              onClick={() => handleAddStep(item)}
            >
              <span className="sf-palette-name">{item.title}</span>
              <span className="sf-palette-sub">{item.sub}</span>
            </button>
          ))}
        </div>
      );
    }

    if (type === "step" && stepIndex != null && steps[stepIndex]) {
      const s = steps[stepIndex];
      return (
        <>
          {s.stepType === "ENDORSE" && (
            <>
              <div className="sf-quick-row">
                {HOPS_QUICK_PICKS.map((h) => (
                  <button
                    key={h}
                    type="button"
                    className={`sf-quick-btn ${Number(s.hops) === h ? "is-active" : ""}`}
                    onClick={() => handleUpdateStep(stepIndex, { hops: h })}
                  >
                    {h} 手
                  </button>
                ))}
              </div>
              <small className="sf-field-hint">连续自动背书次数（1~5 手），手数越多前手责任链越长。</small>
            </>
          )}

          {s.stepType === "SPLIT" && (
            <>
              <div className="sf-field">
                <label>拆包次数（1~20 笔）</label>
                <div className="sf-quick-row">
                  {SPLIT_COUNT_QUICK_PICKS.map((n) => (
                    <button
                      key={n}
                      type="button"
                      className={`sf-quick-btn ${Number(s.splitCount) === n ? "is-active" : ""}`}
                      onClick={() => handleUpdateStep(stepIndex, { splitCount: n })}
                    >
                      {n} 笔
                    </button>
                  ))}
                </div>
                <input
                  type="number"
                  min="1"
                  max="20"
                  value={s.splitCount ?? 3}
                  onChange={(e) => handleUpdateStep(stepIndex, { splitCount: Number(e.target.value) || 1 })}
                />
              </div>
              <FilterCombobox
                id={`sf-pop-split-biz-${stepIndex}`}
                label="拆包交易业务类型"
                variant="dialog"
                includeEmpty={false}
                value={s.splitBusinessType || "MIXED"}
                onChange={(val) => handleUpdateStep(stepIndex, { splitBusinessType: val })}
                options={SPLIT_BUSINESS_TYPE_OPTIONS}
              />
              <FilterCombobox
                id={`sf-pop-split-mode-${stepIndex}`}
                label="拆包拓扑模式"
                variant="dialog"
                includeEmpty={false}
                value={s.splitMode || "REMAINDER_CHAIN"}
                onChange={(val) => handleUpdateStep(stepIndex, { splitMode: val })}
                options={SPLIT_MODE_OPTIONS}
              />
              <div className="sf-field">
                <label>自定义每笔拆出金额（可选，逗号分隔）</label>
                <input
                  type="text"
                  placeholder="留空自动均分；如 50000, 80000"
                  value={s.customSplitAmountsText || ""}
                  onChange={(e) =>
                    handleUpdateStep(stepIndex, { customSplitAmountsText: e.target.value })
                  }
                />
              </div>
            </>
          )}

          {s.stepType === "BACK_ENDORSE" && (
            <>
              <FilterCombobox
                id={`sf-pop-back-type-${stepIndex}`}
                label="回头票闭环类型"
                variant="dialog"
                includeEmpty={false}
                value={s.backEndorseType || "DRAWER_RETURN"}
                onChange={(val) => handleUpdateStep(stepIndex, { backEndorseType: val })}
                options={BACK_ENDORSE_TYPE_OPTIONS}
              />
              <div className="sf-field">
                <label>回头前流转手数（1~5）</label>
                <div className="sf-quick-row">
                  {HOPS_QUICK_PICKS.map((h) => (
                    <button
                      key={h}
                      type="button"
                      className={`sf-quick-btn ${Number(s.hops || 2) === h ? "is-active" : ""}`}
                      onClick={() => handleUpdateStep(stepIndex, { hops: h })}
                    >
                      {h} 手
                    </button>
                  ))}
                </div>
              </div>
            </>
          )}

          {(s.stepType === "DISCOUNT_BUYOUT" || s.stepType === "DISCOUNT_REPO") && (
            <>
              <div className="sf-field">
                <label>贴现年利率（小数，如 0.024 = 2.4%）</label>
                <input
                  type="number"
                  step="0.001"
                  min="0.001"
                  max="0.2"
                  value={s.discountRate ?? "0.024"}
                  onChange={(e) => handleUpdateStep(stepIndex, { discountRate: e.target.value })}
                />
              </div>
              <FilterCombobox
                id={`sf-pop-disc-settle-${stepIndex}`}
                label="清算方式"
                variant="dialog"
                includeEmpty={false}
                value={s.settlementMode || "ST02"}
                onChange={(val) => handleUpdateStep(stepIndex, { settlementMode: val })}
                options={SETTLEMENT_MODE_OPTIONS}
              />
              {s.stepType === "DISCOUNT_BUYOUT" && (
                <div className="sf-checkbox-row">
                  <label>
                    <input
                      type="checkbox"
                      checked={Boolean(s.tradeReady)}
                      onChange={(e) => handleUpdateStep(stepIndex, { tradeReady: e.target.checked })}
                    />
                    <span>优先交由直连银行持有（方便直接进入转贴现/再贴现）</span>
                  </label>
                </div>
              )}
              {s.stepType === "DISCOUNT_REPO" && (
                <div className="sf-checkbox-row">
                  <label>
                    <input
                      type="checkbox"
                      checked={s.openRepoWindow !== false}
                      onChange={(e) =>
                        handleUpdateStep(stepIndex, { openRepoWindow: e.target.checked })
                      }
                    />
                    <span>自动用单票时空机打开回购赎回窗口（昨日开放 / 明日截止）</span>
                  </label>
                </div>
              )}
            </>
          )}

          {s.stepType === "TIME_WARP" && (
            <>
              <div className="sf-quick-row">
                {[
                  { d: 1, label: "明日到期 (T-1)" },
                  { d: 0, label: "今日到期 (T=0)" },
                  { d: -1, label: "已逾期 1 天" },
                  { d: 7, label: "7 天后临期" },
                ].map((opt) => (
                  <button
                    key={opt.d}
                    type="button"
                    className={`sf-quick-btn ${Number(s.dueOffsetDays ?? 1) === opt.d ? "is-active" : ""}`}
                    onClick={() => handleUpdateStep(stepIndex, { dueOffsetDays: opt.d })}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
              <div className="sf-field">
                <label>到期日相对当前营业日偏移（天）</label>
                <input
                  type="number"
                  value={s.dueOffsetDays ?? 1}
                  onChange={(e) =>
                    handleUpdateStep(stepIndex, { dueOffsetDays: Number(e.target.value) })
                  }
                />
              </div>
              <div className="sf-checkbox-row">
                <label>
                  <input
                    type="checkbox"
                    checked={Boolean(s.triggerPromptPayment)}
                    onChange={(e) =>
                      handleUpdateStep(stepIndex, { triggerPromptPayment: e.target.checked })
                    }
                  />
                  <span>若调期至今日/已逾期，立即触发单票提示付款</span>
                </label>
              </div>
            </>
          )}

          {(s.stepType === "PLEDGE" || s.stepType === "DISHONOR") && (
            <small className="sf-field-hint">
              {s.stepType === "PLEDGE"
                ? "自动挑选合规对手方完成 NES.009 质押申请与签收，产出已质押待解押状态票据。"
                : "自动将票据折叠至当日到期（T=0）并发起 NES.011 提示付款，由承兑人模拟 SU01 拒付，点亮追索权连带责任地图。"}
            </small>
          )}

          <div className="sf-quick-row" style={{ justifyContent: "space-between", paddingTop: 6, borderTop: "1px solid #e8f0f8" }}>
            <div className="sf-quick-row">
              <button
                type="button"
                className="sf-quick-btn"
                disabled={stepIndex <= 0}
                onClick={() => handleMoveStep(stepIndex, -1)}
              >
                ← 前移
              </button>
              <button
                type="button"
                className="sf-quick-btn"
                disabled={stepIndex >= steps.length - 1}
                onClick={() => handleMoveStep(stepIndex, 1)}
              >
                后移 →
              </button>
            </div>
            <button
              type="button"
              className="sf-quick-btn"
              style={{ color: "#b91c1c", borderColor: "#fca5a5" }}
              onClick={() => handleRemoveStep(stepIndex)}
            >
              移除此环节
            </button>
          </div>
        </>
      );
    }

    if (type === "delivery") {
      return (
        <>
          <FilterCombobox
            id="sf-pop-target-channel"
            label="接收票据的外部系统"
            variant="dialog"
            value={targetChannelCode}
            onChange={handleChannelChange}
            emptyLabel="不推送外部（仅在模拟器内生成）"
            options={externalChannelOptions}
          />
          {targetChannelCode && (
            <>
              <FilterCombobox
                id="sf-pop-target-enterprise"
                label="外部收票企业账户"
                variant="dialog"
                value={targetParticipantCode}
                onChange={setTargetParticipantCode}
                includeEmpty={false}
                options={targetEnterpriseOptions}
              />
              <div className="sf-field">
                <label>前置流程协同模式</label>
                <div className="sf-quick-row">
                  {(catalog?.externalPolicies ?? [])
                    .filter((p) => p.code !== "INTERNAL_ONLY")
                    .map((policy) => (
                      <button
                        key={policy.code}
                        type="button"
                        className={`sf-quick-btn ${externalPolicy === policy.code ? "is-active" : ""}`}
                        title={policy.description}
                        onClick={() => setExternalPolicy(policy.code)}
                      >
                        {EXTERNAL_POLICY_LABELS[policy.code] || policy.label}
                      </button>
                    ))}
                </div>
                {selectedPolicyObj?.description && (
                  <small className="sf-field-hint">{selectedPolicyObj.description}</small>
                )}
              </div>
              <div className="sf-field">
                <label>终态通知同步方式</label>
                <div className="sf-quick-row">
                  {(catalog?.externalSyncModes ?? []).map((mode) => (
                    <button
                      key={mode.code}
                      type="button"
                      className={`sf-quick-btn ${externalSyncMode === mode.code ? "is-active" : ""}`}
                      title={mode.description}
                      onClick={() => setExternalSyncMode(mode.code)}
                    >
                      {mode.label}
                    </button>
                  ))}
                </div>
                {selectedSyncModeObj?.description && (
                  <small className="sf-field-hint">{selectedSyncModeObj.description}</small>
                )}
              </div>
            </>
          )}
          <FilterCombobox
            id="sf-pop-workstation"
            label="下行报文定向发往本机工作站（防串台，可选）"
            variant="dialog"
            value={claimWorkstationId}
            onChange={setClaimWorkstationId}
            emptyLabel="按渠道默认回调地址推送"
            options={workstationOptions}
          />
        </>
      );
    }
    return null;
  };

  const popoverTitleMap = {
    quantity: "设置批量造票张数",
    billType: "选择票据类型",
    amount: "设置单张票面金额",
    splitFlag: "设置可拆分标识",
    tenor: "设置初始到期天数",
    drawer: "指定出票人",
    acceptor: "指定承兑人",
    payee: "指定收票人",
    addStep: "添加流转 / 融资 / 调期环节",
    step:
      activePopover?.stepIndex != null && steps[activePopover.stepIndex]
        ? `调整环节：${describeStepToken(steps[activePopover.stepIndex]).label}`
        : "调整环节",
    delivery: "交付外部被测系统与本机防串台设置",
  };

  return (
    <div className="sf-page">
      <div className="sf-hero-bar">
        <div className="sf-hero-title-group">
          <h2 className="sf-hero-title">测试工具 · 自由组合造票工厂 &amp; 单票时空机</h2>
          <p className="sf-hero-sub">
            一句话许愿或点选词块自由拼装任意票据场景（支持批量、三方主体、背书/回头/拆包/融资/调期自由叠加与内网 AI MCP 许愿造票），全程走真实 CPES 协议（当前营业日：
            <strong className="sf-mono">{catalog?.businessDate ?? "--"}</strong>）
          </p>
        </div>
        <div className="sf-tabs" role="tablist">
          <button
            type="button"
            className={`sf-tab-btn ${activeTab === "factory" ? "is-active" : ""}`}
            onClick={() => setActiveTab("factory")}
          >
            场景造票工厂
          </button>
          <button
            type="button"
            className={`sf-tab-btn ${activeTab === "timewarp" ? "is-active" : ""}`}
            onClick={() => setActiveTab("timewarp")}
            data-guide="scenario-factory-time-warp"
          >
            单票时空机
          </button>
          <button
            type="button"
            className={`sf-tab-btn ${activeTab === "history" ? "is-active" : ""}`}
            onClick={() => setActiveTab("history")}
          >
            造票运行台账 ({runsData.totalElements ?? 0})
          </button>
        </div>
      </div>

      {errorMessage && <div className="sf-error-box">{errorMessage}</div>}

      {activeTab === "factory" && (
        <>
          {/* 顶部紧凑区（方案三精华）：一句话许愿栏 + 1行快捷配方胶囊 + 个人收藏 */}
          <section className="sf-command-strip" data-guide="scenario-factory-presets">
            <div className="sf-wish-row">
              <div className="sf-wish-input-wrap">
                <span className="sf-wish-prefix" aria-hidden="true">✦</span>
                <input
                  type="text"
                  className="sf-wish-input"
                  placeholder="一句话许愿造票，如：出3张50万银票，出票人A，背书2手，回头票，拆包3笔，明日到期（回车自动解析）"
                  value={wishText}
                  onChange={(e) => setWishText(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") {
                      e.preventDefault();
                      handleParseWish();
                    }
                  }}
                />
              </div>
              <button
                type="button"
                className="sf-wish-parse-btn"
                disabled={parsingWish}
                onClick={handleParseWish}
              >
                {parsingWish ? "解析中..." : "✨ 解析填入造票句"}
              </button>
              <button
                type="button"
                className="sf-ghost-btn"
                title="复制当前配方的自然语言与 MCP JSON 参数，可直接发给内网 AI 助手许愿造票"
                onClick={() => handleCopyText(mcpSnippetJson, "内网 AI / MCP 造票指令 JSON")}
              >
                复制 MCP 指令
              </button>
            </div>

            <div className="sf-quick-recipes-row">
              <span className="sf-quick-recipes-label">高频速选：</span>
              {QUICK_RECIPES.map((item) => (
                <button
                  key={item.key}
                  type="button"
                  className={`sf-recipe-pill ${activeQuickKey === item.key ? "is-active" : ""}`}
                  onClick={() => applyRecipeData(item.recipe, item.key)}
                >
                  <span
                    className="sf-recipe-pill-dot"
                    style={{
                      backgroundColor: activeQuickKey === item.key ? "#ffffff" : item.dotColor,
                    }}
                  />
                  <span>{item.label}</span>
                </button>
              ))}
              {savedRecipes.map((item) => (
                <span key={item.id} className="sf-recipe-pill is-saved">
                  <span
                    role="button"
                    tabIndex={0}
                    onClick={() => applyRecipeData(item.recipe, item.id)}
                    onKeyDown={(e) => {
                      if (e.key === "Enter") applyRecipeData(item.recipe, item.id);
                    }}
                  >
                    ★ {item.label}
                  </span>
                  <span
                    role="button"
                    tabIndex={0}
                    className="sf-recipe-pill-del"
                    title="删除此收藏配方"
                    onClick={(e) => {
                      e.stopPropagation();
                      handleDeleteSavedRecipe(item.id);
                    }}
                  >
                    ×
                  </span>
                </span>
              ))}
            </div>
          </section>

          <div className="sf-workspace-grid">
            {/* 左栏（方案一主体 + 方案二调序能力）：自然语言造票句画布 */}
            <form className="sf-panel" onSubmit={handleRunScenario}>
              <div className="sf-panel-head">
                <h3 className="sf-panel-title">自然语言造票句（点击任意词块就地修改）</h3>
                <button type="button" className="sf-ghost-btn" onClick={handleResetMinimal}>
                  恢复极简默认
                </button>
              </div>

              <div className="sf-sentence-canvas">
                {/* 1. 票面基本要素 */}
                <div className="sf-sentence-line">
                  <span className="sf-sentence-line-label">票面</span>
                  <span>我要造</span>
                  <button
                    type="button"
                    className="sf-token sf-token-blue"
                    onClick={(e) => openTokenPopover(e, "quantity")}
                  >
                    {quantity} 张 ▾
                  </button>
                  <button
                    type="button"
                    className="sf-token sf-token-blue"
                    onClick={(e) => openTokenPopover(e, "billType")}
                  >
                    {billType === "AC02" ? "商业承兑汇票 AC02" : "银票 / 财票 AC01"} ▾
                  </button>
                  <span>，单张面额</span>
                  <button
                    type="button"
                    className="sf-token sf-token-blue"
                    onClick={(e) => openTokenPopover(e, "amount")}
                  >
                    {formatAmountCompact(amount)} ▾
                  </button>
                  <span>，</span>
                  <button
                    type="button"
                    className="sf-token sf-token-blue"
                    onClick={(e) => openTokenPopover(e, "splitFlag")}
                  >
                    {splitFlag === "0" ? "不可拆分" : "可拆分"} ▾
                  </button>
                  <span>，初始</span>
                  <button
                    type="button"
                    className="sf-token sf-token-blue"
                    onClick={(e) => openTokenPopover(e, "tenor")}
                  >
                    {tenorDays} 天后到期 ▾
                  </button>
                  <span>；</span>
                </div>

                {/* 2. 三方主体链 */}
                <div className="sf-sentence-line">
                  <span className="sf-sentence-line-label">主体</span>
                  <span>由</span>
                  <button
                    type="button"
                    className={`sf-token ${drawerObj ? "sf-token-teal" : "sf-token-muted"}`}
                    onClick={(e) => openTokenPopover(e, "drawer")}
                  >
                    {drawerObj ? drawerObj.displayName : "自动匹配出票人"} ▾
                  </button>
                  <span>出票、</span>
                  <button
                    type="button"
                    className={`sf-token ${acceptorObj ? "sf-token-teal" : "sf-token-muted"}`}
                    onClick={(e) => openTokenPopover(e, "acceptor")}
                  >
                    {acceptorObj
                      ? acceptorObj.displayName
                      : billType === "AC02"
                        ? "自动匹配承兑企业"
                        : "自动匹配承兑行"}{" "}
                    ▾
                  </button>
                  <span>承兑、签发给</span>
                  <button
                    type="button"
                    className={`sf-token ${payeeObj ? "sf-token-teal" : "sf-token-muted"}`}
                    onClick={(e) => openTokenPopover(e, "payee")}
                  >
                    {payeeObj ? payeeObj.displayName : "自动匹配收票人"} ▾
                  </button>
                  <span>；</span>
                </div>

                {/* 3. 自由叠加且可调序的流转与特征 */}
                <div className="sf-sentence-line">
                  <span className="sf-sentence-line-label">流转</span>
                  {steps.length === 0 ? (
                    <span style={{ fontSize: "13px", color: "#5f7285" }}>
                      直接保持已收票可流通状态
                    </span>
                  ) : (
                    steps.map((step, idx) => {
                      const meta = describeStepToken(step);
                      return (
                        <span key={step.id} className="sf-clause-group">
                          {idx > 0 && <span className="sf-clause-arrow">→</span>}
                          <button
                            type="button"
                            className={`sf-token sf-token-${meta.tone}`}
                            onClick={(e) => openTokenPopover(e, "step", idx)}
                          >
                            <span>{meta.label}</span>
                            {steps.length > 1 && idx > 0 && (
                              <span
                                role="button"
                                tabIndex={0}
                                className="sf-token-mini-act"
                                title="前移一步"
                                onClick={(e) => {
                                  e.stopPropagation();
                                  handleMoveStep(idx, -1);
                                }}
                              >
                                ←
                              </span>
                            )}
                            {steps.length > 1 && idx < steps.length - 1 && (
                              <span
                                role="button"
                                tabIndex={0}
                                className="sf-token-mini-act"
                                title="后移一步"
                                onClick={(e) => {
                                  e.stopPropagation();
                                  handleMoveStep(idx, 1);
                                }}
                              >
                                →
                              </span>
                            )}
                            <span
                              role="button"
                              tabIndex={0}
                              className="sf-token-mini-act"
                              title="移除此环节"
                              onClick={(e) => {
                                e.stopPropagation();
                                handleRemoveStep(idx);
                              }}
                            >
                              ×
                            </span>
                          </button>
                        </span>
                      );
                    })
                  )}
                  <button
                    type="button"
                    className="sf-token sf-token-add"
                    onClick={(e) => openTokenPopover(e, "addStep")}
                  >
                    + 添加流转 / 场景
                  </button>
                  <span>；</span>
                </div>

                {/* 4. 交付与联调 */}
                <div className="sf-sentence-line">
                  <span className="sf-sentence-line-label">交付</span>
                  <span>最终</span>
                  <button
                    type="button"
                    className={`sf-token ${targetChannelCode ? "sf-token-teal" : "sf-token-muted"}`}
                    onClick={(e) => openTokenPopover(e, "delivery")}
                  >
                    {deliveryTokenLabel} ▾
                  </button>
                  <span>。</span>
                </div>
              </div>

              {/* 颜色语义图例 */}
              <div className="sf-legend-row">
                <div className="sf-legend-items">
                  <span className="sf-legend-item">
                    <span className="sf-legend-dot" style={{ background: "#1e5aa8" }} />
                    票面与融资
                  </span>
                  <span className="sf-legend-item">
                    <span className="sf-legend-dot" style={{ background: "#0f766e" }} />
                    主体 / 流通拆包 / 外部交付
                  </span>
                  <span className="sf-legend-item">
                    <span className="sf-legend-dot" style={{ background: "#b45309" }} />
                    单票调期
                  </span>
                  <span className="sf-legend-item">
                    <span className="sf-legend-dot" style={{ background: "#b43432" }} />
                    回头 / 拒付异常
                  </span>
                </div>
                <span>点击词块可微调参数，多步骤支持 ← → 调整先后顺序</span>
              </div>

              {/* CPES 合规联动 / 顺序警告提示 */}
              {livePreview.splitBeforeBack && (
                <div className="sf-compliance-box">
                  <div className="sf-step-top">
                    <span>
                      💡 当前为「先拆包 → 后回头」：仅母票主尾票形成回头闭环；若希望拆出的全部子票都带回头票标记，建议把「回头票」移到「拆包」之前。
                    </span>
                    <button
                      type="button"
                      className="sf-ghost-btn"
                      style={{ padding: "3px 9px", fontSize: "11.5px" }}
                      onClick={() => {
                        setSteps((prev) => {
                          const next = [...prev];
                          const [backStep] = next.splice(livePreview.backIdx, 1);
                          next.splice(livePreview.splitIdx, 0, backStep);
                          return next;
                        });
                      }}
                    >
                      一键调为「先回头再拆包」
                    </button>
                  </div>
                </div>
              )}
              {complianceAdjustments.length > 0 && (
                <div className="sf-compliance-box">
                  {complianceAdjustments.map((msg, i) => (
                    <div key={i}>⚡ 合规自动联动：{msg}</div>
                  ))}
                </div>
              )}
              {livePreview.warnings.length > 0 && (
                <div className="sf-compliance-box is-error">
                  {livePreview.warnings.map((w, i) => (
                    <div key={i}>⚠ {w}</div>
                  ))}
                </div>
              )}

              <div className="sf-actions-bar">
                <div className="sf-quick-bar">
                  <input
                    type="text"
                    className="sf-remark-input"
                    placeholder="可选：给本次造票起个备注名..."
                    value={runName}
                    onChange={(e) => setRunName(e.target.value)}
                  />
                  <button type="button" className="sf-ghost-btn" onClick={handleSaveRecipe}>
                    ★ 存为配方
                  </button>
                </div>
                <button
                  type="submit"
                  className="sf-primary-btn"
                  disabled={submitting || catalogLoading}
                  data-guide="scenario-factory-run"
                >
                  {submitting
                    ? "正在编排造票..."
                    : Number(quantity) > 1
                      ? `一键批量合成 ${quantity} 张合规票`
                      : "一键合成合规场景票"}
                </button>
              </div>
            </form>

            {/* 右栏（方案二精华）：实时编排预览 ↔ 最近运行结果与批量产物 */}
            <div className="sf-panel">
              <div className="sf-panel-head">
                <h3 className="sf-panel-title">
                  {rightView === "result" && currentRun
                    ? `运行 #${currentRun.id} · ${currentRun.runName}`
                    : "实时编排预览 & MCP 映射"}
                </h3>
                <div className="sf-right-switch">
                  <button
                    type="button"
                    className={`sf-right-switch-btn ${rightView === "preview" ? "is-active" : ""}`}
                    onClick={() => setRightView("preview")}
                  >
                    编排预览
                  </button>
                  <button
                    type="button"
                    className={`sf-right-switch-btn ${rightView === "result" ? "is-active" : ""}`}
                    disabled={!currentRun}
                    onClick={() => setRightView("result")}
                  >
                    产出结果{batchRuns.length > 1 ? ` (${batchRuns.length}包)` : currentRun ? " ✓" : ""}
                  </button>
                </div>
              </div>

              {rightView === "preview" || !currentRun ? (
                <>
                  <div className="sf-kpi-row">
                    <div className="sf-kpi-card">
                      <span className="sf-kpi-label">预计票据包 / 子票</span>
                      <span className="sf-kpi-value">
                        {livePreview.qty} 包 · 约 {livePreview.estTotalBills} 张
                      </span>
                    </div>
                    <div className="sf-kpi-card">
                      <span className="sf-kpi-label">合计票面总额</span>
                      <span className="sf-kpi-value">
                        {formatAmountCompact(livePreview.totalFaceAmount)}
                      </span>
                    </div>
                    <div className="sf-kpi-card">
                      <span className="sf-kpi-label">单包协议步数</span>
                      <span className="sf-kpi-value">{livePreview.protocolSteps.length} 步</span>
                    </div>
                  </div>

                  <div>
                    <div className="sf-section-label">
                      预计执行的 CPES 真实协议编排链（{livePreview.protocolSteps.length} 步）
                    </div>
                    <div className="sf-preview-chain">
                      {livePreview.protocolSteps.map((st, idx) => (
                        <div key={`${idx}-${st}`} className="sf-preview-step">
                          <span className="sf-preview-idx">{idx + 1}</span>
                          <span>{st}</span>
                        </div>
                      ))}
                    </div>
                  </div>

                  <div className="sf-mcp-preview-box">
                    <div className="sf-step-top">
                      <span className="sf-section-label" style={{ marginBottom: 0 }}>
                        内网 AI / MCP 同款许愿指令
                      </span>
                      <div className="sf-quick-bar">
                        <button
                          type="button"
                          className="sf-ghost-btn"
                          style={{ padding: "3px 8px", fontSize: "11.5px" }}
                          onClick={() => setShowMcpJson((v) => !v)}
                        >
                          {showMcpJson ? "收起 JSON" : "查看 MCP JSON"}
                        </button>
                        <button
                          type="button"
                          className="sf-ghost-btn"
                          style={{ padding: "3px 8px", fontSize: "11.5px" }}
                          onClick={() =>
                            handleCopyText(
                              `请调用模拟器 MCP 工具 cpes_create_scenario_bill 帮我造票：${livePreview.naturalWish}`,
                              "AI 许愿话术",
                            )
                          }
                        >
                          复制许愿话术
                        </button>
                      </div>
                    </div>
                    <div className="sf-step-detail">“{livePreview.naturalWish}”</div>
                    {showMcpJson && <pre className="sf-mcp-code">{mcpSnippetJson}</pre>}
                  </div>
                </>
              ) : (
                <>
                  {batchRuns.length > 1 && (
                    <div className="sf-batch-strip">
                      <div className="sf-step-top">
                        <span className="sf-section-label" style={{ marginBottom: 0 }}>
                          批量合成产物切换（共 {batchRuns.length} 个票据包）
                        </span>
                        <button
                          type="button"
                          className="sf-ghost-btn"
                          style={{ padding: "3px 9px", fontSize: "11.5px" }}
                          onClick={() =>
                            handleCopyText(
                              batchRuns.map((r) => r.packageNo).filter(Boolean).join("\n"),
                              `全部 ${batchRuns.length} 个票据包号`,
                            )
                          }
                        >
                          复制全部包号
                        </button>
                      </div>
                      <div className="sf-batch-pills">
                        {batchRuns.map((item) => (
                          <button
                            key={item.runId}
                            type="button"
                            className={`sf-quick-btn ${currentRun?.id === item.runId ? "is-active" : ""}`}
                            onClick={() => handleOpenRunDetail(item.runId)}
                          >
                            包 #{item.index} · {item.billCount} 张子票
                          </button>
                        ))}
                      </div>
                    </div>
                  )}

                  {currentRun.runStatus === "WAITING_EXTERNAL" && (
                    <div className="sf-banner-waiting">
                      <div>
                        <strong>任务已停驻在外部签收步骤</strong>
                        <div>
                          已向外部渠道发出真实 CIM.003 + CIM.025 下行。若外部系统尚未实现该签收功能，可直接由模拟器代签接管继续跑完。
                        </div>
                      </div>
                      <button
                        type="button"
                        className="sf-warn-btn"
                        disabled={continuing}
                        onClick={() => handleProxyContinue(currentRun.id)}
                      >
                        {continuing ? "代签续跑中..." : "一键改为模拟器代签继续"}
                      </button>
                    </div>
                  )}

                  {currentRun.packageNo && (
                    <div className="sf-bill-card">
                      <div className="sf-step-top">
                        <div>
                          <div className="sf-result-kv-label">生成 30 位票据包号</div>
                          <div className="sf-step-name sf-mono">{currentRun.packageNo}</div>
                        </div>
                        <div className="sf-quick-bar">
                          <SfBadge
                            tone={RUN_STATUS_META[currentRun.runStatus]?.tone ?? "neutral"}
                            label={RUN_STATUS_META[currentRun.runStatus]?.label ?? currentRun.runStatus}
                          />
                          <button
                            type="button"
                            className="sf-ghost-btn"
                            onClick={() => handleCopyText(currentRun.packageNo, "票据包号")}
                          >
                            复制包号
                          </button>
                        </div>
                      </div>

                      <div className="sf-quick-bar">
                        {primaryBill && (
                          <>
                            <button
                              type="button"
                              className="sf-ghost-btn"
                              onClick={() => setStarMapBillId(primaryBill.id)}
                            >
                              打开子票星图
                            </button>
                            <button
                              type="button"
                              className="sf-ghost-btn"
                              onClick={() => setSpecimenBillId(primaryBill.id)}
                            >
                              查看仿真票面
                            </button>
                            <button
                              type="button"
                              className="sf-ghost-btn"
                              onClick={() => setRecourseBillId(primaryBill.id)}
                            >
                              追索权责任地图
                            </button>
                          </>
                        )}
                        <button
                          type="button"
                          className="sf-ghost-btn"
                          onClick={() => {
                            setWarpPackageNo(currentRun.packageNo);
                            setActiveTab("timewarp");
                          }}
                        >
                          送入单票时空机
                        </button>
                        {onOpenBill && (
                          <button
                            type="button"
                            className="sf-ghost-btn"
                            onClick={() => onOpenBill(currentRun.packageNo)}
                          >
                            跳转票据查询
                          </button>
                        )}
                      </div>
                    </div>
                  )}

                  {currentBills.length > 0 && (
                    <div>
                      <div className="sf-section-label">
                        产出票据 / 子票清单（{currentBills.length} 张）
                      </div>
                      <div className="sf-bill-cards">
                        {currentBills.map((bill) => (
                          <div key={bill.id} className="sf-bill-card">
                            <div className="sf-step-top">
                              <span className="sf-mono" style={{ fontSize: "12px", fontWeight: 700 }}>
                                #{bill.id} · {formatBillSubrange(bill)}
                              </span>
                              <span className="sf-step-meta">
                                <strong>{formatAmount(bill.faceAmount)}</strong>
                                {bill.backEndorsed && (
                                  <SfBadge
                                    tone="error"
                                    label={`↺ ${bill.backEndorseLabel || "回头票"}`}
                                  />
                                )}
                                <SfBadge tone="info" label={bill.billStatus || "-"} />
                                <SfBadge tone="ok" label={bill.circulationFlag || "-"} />
                              </span>
                            </div>
                            <div className="sf-step-top">
                              <div className="sf-step-meta">
                                <span>
                                  持票人：{bill.currentHolderChannelCode} /{" "}
                                  {bill.currentHolderParticipantIdentifier}
                                </span>
                                <span>
                                  日期：{bill.issueDate} ~ {bill.dueDate}
                                </span>
                              </div>
                              {currentBills.length > 1 && (
                                <div className="sf-quick-bar">
                                  <button
                                    type="button"
                                    className="sf-ghost-btn"
                                    style={{ padding: "2px 7px", fontSize: "11px" }}
                                    onClick={() => setStarMapBillId(bill.id)}
                                  >
                                    星图
                                  </button>
                                  <button
                                    type="button"
                                    className="sf-ghost-btn"
                                    style={{ padding: "2px 7px", fontSize: "11px" }}
                                    onClick={() => setSpecimenBillId(bill.id)}
                                  >
                                    票面
                                  </button>
                                </div>
                              )}
                            </div>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  <div>
                    <div className="sf-section-label">
                      协议执行步骤链（{currentSteps.length} 步）
                    </div>
                    <div className="sf-step-list">
                      {currentSteps.map((step) => {
                        const statusMeta = STEP_STATUS_META[step.stepStatus] ?? {
                          label: step.stepStatus,
                          tone: "neutral",
                        };
                        return (
                          <div
                            key={step.id}
                            className={`sf-step-item ${
                              step.proxySigned === 1
                                ? "is-proxy"
                                : step.stepStatus === "WAITING_EXTERNAL"
                                  ? "is-waiting"
                                  : step.stepStatus === "FAILED"
                                    ? "is-failed"
                                    : ""
                            }`}
                          >
                            <div className="sf-step-top">
                              <span className="sf-step-name">
                                {step.stepOrder}. {step.stepName}
                              </span>
                              <span className="sf-step-meta">
                                <SfBadge tone={statusMeta.tone} label={statusMeta.label} />
                                <span>{step.elapsedMs ?? 0} ms</span>
                                {step.messageInstanceId && onOpenMessage && (
                                  <button
                                    type="button"
                                    className="sf-ghost-btn"
                                    style={{ padding: "2px 8px", fontSize: "11.5px" }}
                                    onClick={() => onOpenMessage(step.messageInstanceId)}
                                  >
                                    报文 #{step.messageInstanceId}
                                  </button>
                                )}
                              </span>
                            </div>
                            {step.detailMessage && (
                              <div className="sf-step-detail">{step.detailMessage}</div>
                            )}
                          </div>
                        );
                      })}
                    </div>
                  </div>
                </>
              )}
            </div>
          </div>

          {activePopover && (
            <TokenPopover
              anchorRect={activePopover.anchorRect}
              title={popoverTitleMap[activePopover.type] || "调整参数"}
              wide={
                activePopover.type === "addStep" ||
                activePopover.type === "delivery" ||
                (activePopover.type === "step" &&
                  steps[activePopover.stepIndex]?.stepType === "SPLIT")
              }
              onClose={closePopover}
            >
              {renderPopoverContent()}
            </TokenPopover>
          )}
        </>
      )}

      {activeTab === "timewarp" && (
        <div className="sf-workspace-grid">
          <form className="sf-panel" onSubmit={handleTimeWarpSubmit}>
            <div className="sf-panel-head">
              <h3 className="sf-panel-title">单票时空机（单独调整单张票据日期）</h3>
              <span className="sf-preset-cat">不影响全局营业日</span>
            </div>

            <div className="sf-banner-safe">
              安全范围说明：仅修改这一张票（含拆分子票与关联回购记录）的出票日/到期日，绝不改动全局营业日（
              {catalog?.businessDate ?? "--"}），不会影响同环境其他同事。
            </div>

            {warpError && <div className="sf-error-box">{warpError}</div>}

            <TimeWarpBillCombobox
              id="sf-warp-pkg"
              value={warpPackageNo}
              onChange={setWarpPackageNo}
              selectedBill={warpSelectedBill}
              onSelectBill={setWarpSelectedBill}
              refreshSignal={refreshTick + warpBillsRefreshTick}
            />

            <div>
              <div className="sf-section-label">常用调期快捷预设</div>
              <p className="sf-section-desc">
                点击下方任意场景会自动填好下方的天数和联动选项，不会立刻执行，确认无误后再点底部按钮即可生效。
              </p>
              <div className="sf-quick-bar">
                <button
                  type="button"
                  className="sf-ghost-btn"
                  onClick={() => applyWarpQuickPreset("T1")}
                >
                  T-1 明日到期
                </button>
                <button
                  type="button"
                  className="sf-ghost-btn"
                  onClick={() => applyWarpQuickPreset("T0_PROMPT")}
                >
                  T=0 今日到期并立刻触发提示付款
                </button>
                <button
                  type="button"
                  className="sf-ghost-btn"
                  onClick={() => applyWarpQuickPreset("OVERDUE")}
                >
                  T+1 已逾期 1 天
                </button>
                <button
                  type="button"
                  className="sf-ghost-btn"
                  onClick={() => applyWarpQuickPreset("REPO_OPEN")}
                >
                  回购贴现打开赎回窗口
                </button>
                <button
                  type="button"
                  className="sf-ghost-btn"
                  onClick={() => applyWarpQuickPreset("REPO_OVERDUE")}
                >
                  回购贴现逾期并立刻解押
                </button>
              </div>
            </div>

            <div className="sf-form-grid">
              <FilterCombobox
                id="sf-warp-mode"
                label="调期方式"
                variant="dialog"
                includeEmpty={false}
                value={warpMode}
                onChange={setWarpMode}
                options={WARP_MODE_OPTIONS}
                hint={
                  warpMode === "SET_DUE_OFFSET"
                    ? "按当前营业日加减天数计算新到期日，最适合测临期/到期/逾期。"
                    : warpMode === "SHIFT_DAYS"
                      ? "原有出票日与到期日同步平移相同天数，票据总期限保持不变。"
                      : "直接用日历指定新的出票日和到期日。"
                }
              />

              {warpMode === "SET_DUE_OFFSET" && (
                <div className="sf-field">
                  <label htmlFor="sf-warp-offset">到期日偏移（天）</label>
                  <input
                    id="sf-warp-offset"
                    type="number"
                    value={warpDueOffset}
                    onChange={(e) => setWarpDueOffset(e.target.value)}
                  />
                  <small className="sf-field-hint">
                    以当前营业日为基准：1=明日到期，0=今日到期，-1=昨日已逾期。
                  </small>
                </div>
              )}

              {warpMode === "SHIFT_DAYS" && (
                <div className="sf-field">
                  <label htmlFor="sf-warp-delta">整体平移（天）</label>
                  <input
                    id="sf-warp-delta"
                    type="number"
                    value={warpDeltaDays}
                    onChange={(e) => setWarpDeltaDays(e.target.value)}
                  />
                  <small className="sf-field-hint">
                    填负数表示提前到期（如 -30 提前 30 天），填正数表示延后。
                  </small>
                </div>
              )}

              {warpMode === "EXACT_DATES" && (
                <>
                  <div className="sf-field">
                    <label htmlFor="sf-warp-issue">新出票日（可选）</label>
                    <DatePicker
                      id="sf-warp-issue"
                      value={warpTargetIssueDate}
                      ariaLabel="新出票日"
                      onChange={setWarpTargetIssueDate}
                    />
                    <small className="sf-field-hint">留空则保持原出票日不变。</small>
                  </div>
                  <div className="sf-field">
                    <label htmlFor="sf-warp-due">新到期日</label>
                    <DatePicker
                      id="sf-warp-due"
                      value={warpTargetDueDate}
                      required
                      clearable={false}
                      ariaLabel="新到期日"
                      onChange={setWarpTargetDueDate}
                    />
                    <small className="sf-field-hint">票据到期日将直接修改为所选日期。</small>
                  </div>
                </>
              )}

              <div className="sf-field">
                <label htmlFor="sf-repo-open">回购开放日偏移（可选）</label>
                <input
                  id="sf-repo-open"
                  type="number"
                  placeholder="如 -1 表示昨日已开放"
                  value={warpRepoOpenOffset}
                  onChange={(e) => setWarpRepoOpenOffset(e.target.value)}
                />
                <small className="sf-field-hint">
                  仅回购式贴现票需要：相对营业日偏移（-1=昨日开放赎回），留空不改。
                </small>
              </div>

              <div className="sf-field">
                <label htmlFor="sf-repo-due">回购截止日偏移（可选）</label>
                <input
                  id="sf-repo-due"
                  type="number"
                  placeholder="如 1=明日，-1=已逾期"
                  value={warpRepoDueOffset}
                  onChange={(e) => setWarpRepoDueOffset(e.target.value)}
                />
                <small className="sf-field-hint">
                  仅回购式贴现票需要：1=明日截止，-1=已逾期可测解押，留空不改。
                </small>
              </div>
            </div>

            <div className="sf-checkbox-row">
              <label>
                <input
                  type="checkbox"
                  checked={warpTriggerPrompt}
                  onChange={(e) => setWarpTriggerPrompt(e.target.checked)}
                />
                <span>
                  调期后立即触发到期自动提示付款
                  <span className="sf-checkbox-hint">
                    （勾选后仅针对本票发起提示付款，不扫全库；新到期日 ≤ 当前营业日时生效）
                  </span>
                </span>
              </label>
              <label>
                <input
                  type="checkbox"
                  checked={warpTriggerRepoMaturity}
                  onChange={(e) => setWarpTriggerRepoMaturity(e.target.checked)}
                />
                <span>
                  调期后立即执行回购逾期解押
                  <span className="sf-checkbox-hint">
                    （勾选后仅针对本票关联的回购式贴现记录执行到期解押）
                  </span>
                </span>
              </label>
            </div>

            <div className="sf-actions-bar">
              <span className="sf-hero-sub">
                所有调期记录都会写入票据状态轨迹，可在票据详情中追溯查看。
              </span>
              <button
                type="submit"
                className="sf-primary-btn"
                disabled={warpSubmitting || !warpPackageNo.trim()}
              >
                {warpSubmitting ? "正在调整日期..." : "立即调整该票日期"}
              </button>
            </div>
          </form>

          <div className="sf-panel">
            <div className="sf-panel-head">
              <h3 className="sf-panel-title">调期执行回执</h3>
              {warpResult && <SfBadge tone="ok" label="已完成" />}
            </div>

            {!warpResult ? (
              <div className="sf-hero-sub">
                执行调期后，此处展示调整前后的日期对比、受影响子票张数、回购台账调整结果，以及到期提示付款/回购解押的即时触发结果。
              </div>
            ) : (
              <>
                <div className="sf-result-kv">
                  <div className="sf-result-kv-item">
                    <span className="sf-result-kv-label">目标票据包号</span>
                    <span className="sf-result-kv-val sf-mono">{warpResult.packageNo}</span>
                  </div>
                  <div className="sf-result-kv-item">
                    <span className="sf-result-kv-label">全局营业日状态</span>
                    <span className="sf-result-kv-val" style={{ color: "#15803d" }}>
                      {warpResult.globalBusinessDate}（未变动）
                    </span>
                  </div>
                  <div className="sf-result-kv-item">
                    <span className="sf-result-kv-label">原出票日 ~ 原到期日</span>
                    <span className="sf-result-kv-val sf-mono">
                      {warpResult.originalIssueDate} ~ {warpResult.originalDueDate}
                    </span>
                  </div>
                  <div className="sf-result-kv-item">
                    <span className="sf-result-kv-label">新出票日 ~ 新到期日</span>
                    <span className="sf-result-kv-val sf-mono" style={{ color: "#1e5aa8" }}>
                      {warpResult.newIssueDate} ~ {warpResult.newDueDate}
                    </span>
                  </div>
                  <div className="sf-result-kv-item">
                    <span className="sf-result-kv-label">同步更新子票数</span>
                    <span className="sf-result-kv-val">{warpResult.updatedBillCount} 张</span>
                  </div>
                  <div className="sf-result-kv-item">
                    <span className="sf-result-kv-label">同步更新回购贴现</span>
                    <span className="sf-result-kv-val">
                      {warpResult.updatedRepoDiscountCount} 笔
                    </span>
                  </div>
                </div>

                {warpResult.promptPaymentResults?.length > 0 && (
                  <div>
                    <div className="sf-section-label">单票到期提示付款触发结果</div>
                    <div className="sf-step-list">
                      {warpResult.promptPaymentResults.map((item) => (
                        <div key={item.billId} className="sf-step-item">
                          <div className="sf-step-top">
                            <span className="sf-mono">
                              票据 #{item.billId} ({item.subrange})
                            </span>
                            <SfBadge tone="info" label={item.outcome} />
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                )}

                {warpResult.repoMaturityResults?.length > 0 && (
                  <div>
                    <div className="sf-section-label">单票回购逾期解押触发结果</div>
                    <div className="sf-step-list">
                      {warpResult.repoMaturityResults.map((item) => (
                        <div key={item.discountId} className="sf-step-item">
                          <div className="sf-step-top">
                            <span>贴现 #{item.discountId} · {item.resultCode}</span>
                            <SfBadge
                              tone={item.status === "SUCCEEDED" ? "ok" : "warn"}
                              label={item.status}
                            />
                          </div>
                          <div className="sf-step-detail">{item.message}</div>
                        </div>
                      ))}
                    </div>
                  </div>
                )}

                <div className="sf-quick-bar">
                  {onOpenBill && (
                    <button
                      type="button"
                      className="sf-ghost-btn"
                      onClick={() => onOpenBill(warpResult.packageNo)}
                    >
                      去票据查询核验最新状态
                    </button>
                  )}
                </div>
              </>
            )}
          </div>
        </div>
      )}

      {activeTab === "history" && (
        <div className="sf-panel">
          <div className="sf-panel-head">
            <h3 className="sf-panel-title">场景造票运行台账</h3>
            <div className="sf-history-filters">
              <FilterCombobox
                id="sf-history-preset"
                ariaLabel="按造票模板筛选"
                variant="filter"
                compact
                fieldClassName="sf-filter-combo sf-filter-combo-wide"
                value={filterPresetCode}
                onChange={(nextVal) => {
                  setFilterPresetCode(nextVal);
                  setRunsPage(0);
                }}
                emptyLabel="全部场景模板"
                options={presetFilterOptions}
              />
              <FilterCombobox
                id="sf-history-status"
                ariaLabel="按造票状态筛选"
                variant="filter"
                compact
                fieldClassName="sf-filter-combo"
                value={filterStatus}
                onChange={(nextVal) => {
                  setFilterStatus(nextVal);
                  setRunsPage(0);
                }}
                emptyLabel="全部状态"
                options={RUN_STATUS_FILTER_OPTIONS}
              />
              <input
                type="text"
                className="sf-filter-input"
                placeholder="按票据包号片段模糊筛选"
                value={filterPackageNo}
                onChange={(e) => {
                  setFilterPackageNo(e.target.value);
                  setRunsPage(0);
                }}
              />
              {hasHistoryFilters && (
                <button
                  type="button"
                  className="sf-ghost-btn sf-filter-reset-btn"
                  onClick={handleResetHistoryFilters}
                >
                  重置筛选
                </button>
              )}
            </div>
          </div>

          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>任务 #</th>
                  <th>场景名称 / 模板</th>
                  <th>状态</th>
                  <th>交付方式 / 目标渠道</th>
                  <th>票据包号</th>
                  <th>发起方式</th>
                  <th>创建时间</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {runsLoading ? (
                  <tr>
                    <td colSpan={8} style={{ textAlign: "center", color: "#5f7285" }}>
                      正在加载造票台账...
                    </td>
                  </tr>
                ) : (runsData.content ?? []).length === 0 ? (
                  <tr>
                    <td colSpan={8} style={{ textAlign: "center", color: "#5f7285" }}>
                      暂无造票记录
                    </td>
                  </tr>
                ) : (
                  (runsData.content ?? []).map((row) => {
                    const meta = RUN_STATUS_META[row.runStatus] ?? {
                      label: row.runStatus,
                      tone: "neutral",
                    };
                    return (
                      <tr key={row.id}>
                        <td className="sf-mono">#{row.id}</td>
                        <td>
                          <strong>{row.runName}</strong>
                          <div style={{ fontSize: "11.5px", color: "#5f7285" }}>
                            {presetTitleByCode[row.presetCode] || row.presetCode}
                          </div>
                        </td>
                        <td>
                          <SfBadge tone={meta.tone} label={meta.label} />
                        </td>
                        <td>
                          <div style={{ fontSize: "12px" }}>
                            {EXTERNAL_POLICY_LABELS[row.externalPolicy] || row.externalPolicy}
                          </div>
                          <div style={{ fontSize: "11.5px", color: "#5f7285" }}>
                            {row.targetChannelCode ? `外部渠道 ${row.targetChannelCode}` : "仅模拟器内场"}
                          </div>
                        </td>
                        <td className="sf-mono">{row.packageNo || "-"}</td>
                        <td>{TRIGGER_SOURCE_LABELS[row.triggerSource] || row.triggerSource}</td>
                        <td>
                          <TimeCell value={row.createdAt} />
                        </td>
                        <td>
                          <div className="sf-quick-bar">
                            <button
                              type="button"
                              className="sf-ghost-btn"
                              onClick={() => handleOpenRunDetail(row.id)}
                            >
                              查看步骤
                            </button>
                            {row.runStatus === "WAITING_EXTERNAL" && (
                              <button
                                type="button"
                                className="sf-warn-btn"
                                style={{ padding: "5px 9px", fontSize: "12px" }}
                                onClick={() => handleProxyContinue(row.id)}
                              >
                                代签继续
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>

          <PaginationBar
            total={Number(runsData.totalElements ?? 0)}
            page={runsPage}
            pageSize={runsPageSize}
            pageSizeOptions={RUNS_PAGE_SIZE_OPTIONS}
            onPageChange={(nextPage) => setRunsPage(nextPage)}
            onPageSizeChange={(nextSize) => {
              setRunsPageSize(nextSize);
              setRunsPage(0);
            }}
          />
        </div>
      )}

      <BillGenealogyModal
        open={starMapBillId != null}
        billId={starMapBillId}
        onClose={() => setStarMapBillId(null)}
        onOpenSpecimen={(id) => {
          setStarMapBillId(null);
          setSpecimenBillId(id);
        }}
        onOpenMessage={onOpenMessage}
        copyText={handleCopyText}
      />

      <BillSpecimenModal
        open={specimenBillId != null}
        billId={specimenBillId}
        onClose={() => setSpecimenBillId(null)}
      />

      <RecourseLiabilityModal
        open={recourseBillId != null}
        billId={recourseBillId}
        onClose={() => setRecourseBillId(null)}
        onOpenMessage={onOpenMessage}
        copyText={handleCopyText}
        showNotice={showNotice}
      />
    </div>
  );
}
