import { Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { parseResponsesParallel, shallowEqualRecord } from "./api/client";
import { copyTextSafe } from "./utils/clipboard";
import { APP_EVENTS, emitAppEvent, onAppEvent } from "./utils/eventBus";
import { enqueueNotice, inferNoticeMeta } from "./utils/noticeClassifier";
import { startGuardedPoll } from "./utils/polling";
import { probeDomainChanged } from "./utils/watermark";
import { AppLayout } from "./components/AppLayout";
import { BusinessDateDialog } from "./components/BusinessDateDialog";
import { BusinessDateProvider, DatePicker } from "./components/DatePicker";
import { DemoStoryteller } from "./components/DemoStoryteller";
import { SplitWorkspaceShell } from "./components/SplitWorkspaceShell";
import { SystemDialog } from "./components/SystemDialog";
import {
  SPLIT_MIN_VIEWPORT_WIDTH,
  readStoredRightPage,
  readStoredSplitRatio,
  resolveDefaultRightPage,
  writeStoredRightPage,
  writeStoredSplitRatio,
} from "./utils/splitWorkspace";
import {
  AiHubPage,
  BillsPage,
  BusinessFlowsPage,
  BusinessInitiationPage,
  CancellationsPage,
  ChaosStudioPage,
  CommandCenterPage,
  DayEndPage,
  DownlinksPage,
  ExceptionsPage,
  LoadTestPage,
  MessagesPage,
  ParameterConfigPage,
  PublicControlPage,
  ReconciliationPage,
  RediscountPage,
  ResponsePoliciesPage,
  ScenarioFactoryPage,
  SecurityPage,
  SubjectsPage,
  TradeInfoPage,
  TradeTransferPage,
  prefetchPage,
} from "./pages/lazyPages";
import {
  EMPTY_BILL_FILTERS,
  EMPTY_CANCELLATION_FILTERS,
  EMPTY_DAY_END_FILTERS,
  EMPTY_DOWNLINK_FILTERS,
  EMPTY_EVENT_FILTERS,
  EMPTY_FAILURE_FILTERS,
  EMPTY_FILE_FILTERS,
  EMPTY_MESSAGE_FILTERS,
  EMPTY_RECON_FILTERS,
  EMPTY_SETTLEMENT_ACCOUNT_FILTERS,
  EMPTY_SUBJECT_FILTERS,
  EMPTY_TICKET_ACCOUNT_FILTERS,
  EMPTY_TRADE_INFO_FILTERS,
} from "./constants/filters";
import {
  ENABLE_COMMAND_CENTER,
  ENABLE_DEMO_THEATER,
  PAGE_DEFINITIONS,
  SEND_LABELS,
  STATUS_LABELS,
  SYSTEM_STATUS_LABELS,
} from "./constants/labels";
import {
  messageTypeCode,
  toLocalDateTimeInput,
} from "./utils/formatters";
import {
  markBusinessDateAdvanced,
  unlockAchievement,
} from "./utils/achievements";
import {
  captureBillReturnContext,
  restoreBillReturnContext,
} from "./utils/billReturn";
import { parseSubrangeNumbers, subrangeQueryValue } from "./utils/subrange";
import {
  appendQueryFilter,
  endpointLabel,
  filtersEqual,
  loadFailure,
  useLoadFeedback,
} from "./hooks/useLoadFeedback";
import { useSystemDialog } from "./hooks/useSystemDialog";
import { useUiPreferences } from "./hooks/useUiPreferences";
import { useParameterConfigDomain } from "./hooks/useParameterConfigDomain";
import { useCancellationsDomain } from "./hooks/useCancellationsDomain";
import { useTradeInfoDomain } from "./hooks/useTradeInfoDomain";
import { useDownlinksDomain } from "./hooks/useDownlinksDomain";
import { useReconciliationDomain } from "./hooks/useReconciliationDomain";
import {
  UI_ROUTE_MODES,
  getUiDownlinkRouteMode,
  setUiDownlinkRouteMode,
  subscribeUiDownlinkRouteMode,
} from "./utils/uiRouteMode";

function App() {
  const [messages, setMessages] = useState([]);
  const [dashboard, setDashboard] = useState({ total: 0, statusCounts: [] });
  const [selectedId, setSelectedId] = useState(null);
  const [detail, setDetail] = useState(null);
  const [uiRouteMode, setUiRouteMode] = useState(() => getUiDownlinkRouteMode());
  const [detailLoading, setDetailLoading] = useState(false);
  const detailRequestId = useRef(0);
  const [conversation, setConversation] = useState([]);
  const [messageFocus, setMessageFocus] = useState(null);
  const [focusedMessageId, setFocusedMessageId] = useState(null);
  const [focusedMessageToken, setFocusedMessageToken] = useState(0);
  const messageFocusFallbackRef = useRef(false);
  // 报文跨列表跳转的来源上下文：跳转前记录来源页、来源行和滚动位置，报文查询页据此提供返回入口。
  const [messageReturn, setMessageReturn] = useState(null);
  const [messageReturnRestore, setMessageReturnRestore] = useState(null);
  const [messageReturnHighlight, setMessageReturnHighlight] = useState(null);
  const messageReturnRef = useRef(null);
  const messageReturnRouteResetRef = useRef(false);
  const [messageFilters, setMessageFilters] = useState(EMPTY_MESSAGE_FILTERS);
  const [appliedMessageFilters, setAppliedMessageFilters] = useState(
    EMPTY_MESSAGE_FILTERS,
  );
  const [messageCodeOptions, setMessageCodeOptions] = useState([]);
  const [subjectFilters, setSubjectFilters] = useState(
    EMPTY_SUBJECT_FILTERS,
  );
  const [appliedSubjectFilters, setAppliedSubjectFilters] = useState(
    EMPTY_SUBJECT_FILTERS,
  );
  const [settlementAccountFilters, setSettlementAccountFilters] = useState(
    EMPTY_SETTLEMENT_ACCOUNT_FILTERS,
  );
  const [
    appliedSettlementAccountFilters,
    setAppliedSettlementAccountFilters,
  ] = useState(EMPTY_SETTLEMENT_ACCOUNT_FILTERS);
  const [ticketAccountFilters, setTicketAccountFilters] = useState(
    EMPTY_TICKET_ACCOUNT_FILTERS,
  );
  const [
    appliedTicketAccountFilters,
    setAppliedTicketAccountFilters,
  ] = useState(EMPTY_TICKET_ACCOUNT_FILTERS);
  const [eventFilters, setEventFilters] = useState(EMPTY_EVENT_FILTERS);
  const [appliedEventFilters, setAppliedEventFilters] = useState(
    EMPTY_EVENT_FILTERS,
  );
  const [subjectPage, setSubjectPage] = useState(0);
  const [subjectPageSize, setSubjectPageSize] = useState(20);
  const [subjectTotal, setSubjectTotal] = useState(0);
  const [settlementAccountPage, setSettlementAccountPage] = useState(0);
  const [settlementAccountPageSize, setSettlementAccountPageSize] =
    useState(20);
  const [settlementAccountTotal, setSettlementAccountTotal] = useState(0);
  const [ticketAccountPage, setTicketAccountPage] = useState(0);
  const [ticketAccountPageSize, setTicketAccountPageSize] = useState(20);
  const [ticketAccountTotal, setTicketAccountTotal] = useState(0);
  const [eventPage, setEventPage] = useState(0);
  const [eventPageSize, setEventPageSize] = useState(5);
  const [eventTotal, setEventTotal] = useState(0);
  const [eventMessageCodes, setEventMessageCodes] = useState([]);
  const [subjectStats, setSubjectStats] = useState({
    channelsCount: 0,
    branchesCount: 0,
    tradersCount: 0,
    activeSettlementAccountsCount: 0,
  });
  const [messagePage, setMessagePage] = useState(0);
  const [messagePageSize, setMessagePageSize] = useState(20);
  const [messageTotal, setMessageTotal] = useState(0);
  const [messageCursorReq, setMessageCursorReq] = useState({
    cursorId: null,
    cursorDirection: "",
  });
  const [messageExactCount, setMessageExactCount] = useState(false);
  const [messagePagingMeta, setMessagePagingMeta] = useState({
    hasNext: false,
    hasPrev: false,
    prevCursorId: null,
    nextCursorId: null,
    totalExact: true,
    totalCap: 10000,
    anchorMode: false,
    queryTimeMs: null,
  });
  const [pendingNewMessagesCount, setPendingNewMessagesCount] = useState(0);
  const lastMessageFeedVersionRef = useRef(null);
  const messagePageRef = useRef(messagePage);
  messagePageRef.current = messagePage;
  const messagePagingMetaRef = useRef(messagePagingMeta);
  messagePagingMetaRef.current = messagePagingMeta;
  const appliedMessageFiltersRef = useRef(appliedMessageFilters);
  appliedMessageFiltersRef.current = appliedMessageFilters;
  const dashboardTotalRef = useRef(0);
  dashboardTotalRef.current = Number(dashboard?.total) || 0;
  const messageRequestId = useRef(0);
  const [billFilters, setBillFilters] = useState(EMPTY_BILL_FILTERS);
  const [appliedBillFilters, setAppliedBillFilters] = useState(
    EMPTY_BILL_FILTERS,
  );
  const [bills, setBills] = useState([]);
  const [billPage, setBillPage] = useState(0);
  const [billPageSize, setBillPageSize] = useState(20);
  const [billTotal, setBillTotal] = useState(0);
  const [billStatusCounts, setBillStatusCounts] = useState({});
  const [billSummary, setBillSummary] = useState({});
  const [billExactCount, setBillExactCount] = useState(false);
  const [billCursorReq, setBillCursorReq] = useState({
    cursorId: null,
    cursorCreatedAt: null,
    cursorDirection: "",
  });
  const [billPagingMeta, setBillPagingMeta] = useState({
    hasNext: false,
    hasPrev: false,
    prevCursorId: null,
    prevCursorCreatedAt: null,
    nextCursorId: null,
    nextCursorCreatedAt: null,
    totalExact: true,
    totalCap: 10000,
    anchorMode: false,
    queryTimeMs: null,
  });
  const [pendingNewBillsCount, setPendingNewBillsCount] = useState(0);
  const lastBillFeedVersionRef = useRef(null);
  const skipNextBillFetchRef = useRef(false);
  const billPageRef = useRef(billPage);
  billPageRef.current = billPage;
  const billPagingMetaRef = useRef(billPagingMeta);
  billPagingMetaRef.current = billPagingMeta;
  const billSummaryTotalRef = useRef(0);
  billSummaryTotalRef.current = Number(billSummary?.total) || 0;
  const [billLoading, setBillLoading] = useState(false);
  const [selectedBillId, setSelectedBillId] = useState(null);
  const [selectedBillSnapshot, setSelectedBillSnapshot] = useState(null);
  const selectedBillRequestId = useRef(0);
  const [billFocus, setBillFocus] = useState(null);
  const [focusedBillId, setFocusedBillId] = useState(null);
  const billFocusFallbackRef = useRef(false);
  // 票据包号跳转的来源上下文：跳转前记录来源页和滚动位置，票据查询页据此提供返回入口。
  const [billReturn, setBillReturn] = useState(null);
  const [billReturnRestore, setBillReturnRestore] = useState(null);
  const [billReturnHighlight, setBillReturnHighlight] = useState(null);
  const billReturnRef = useRef(null);
  const billReturnRouteResetRef = useRef(false);
  const [billConversation, setBillConversation] = useState([]);
  const [billConversationLoading, setBillConversationLoading] = useState(false);
  const billConversationRequestId = useRef(0);
  const [billMessageDrawerId, setBillMessageDrawerId] = useState(null);
  const [billMessageDrawerDetail, setBillMessageDrawerDetail] = useState(null);
  const [billMessageDrawerLoading, setBillMessageDrawerLoading] = useState(false);
  const [billMessageDrawerError, setBillMessageDrawerError] = useState(null);
  const billMessageDrawerRequestId = useRef(0);
  const billRequestId = useRef(0);
  const [failurePage, setFailurePage] = useState(0);
  const [failurePageSize, setFailurePageSize] = useState(20);
  const [failureTotal, setFailureTotal] = useState(0);
  const [autoRefresh, setAutoRefresh] = useState(true);
  const [notices, setNotices] = useState([]);
  const noticeSeqRef = useRef(0);
  const [loadError, setLoadError] = useState(null);
  const [pendingApprovals, setPendingApprovals] = useState([]);
  const [sidebarPendingApprovalCount, setSidebarPendingApprovalCount] = useState(0);
  const [failureFilters, setFailureFilters] = useState(EMPTY_FAILURE_FILTERS);
  const [appliedFailureFilters, setAppliedFailureFilters] = useState(
    EMPTY_FAILURE_FILTERS,
  );
  const [failureSummary, setFailureSummary] = useState({
    total: 0,
    unresolved: 0,
    header: 0,
    xsd: 0,
    xml: 0,
    protocol: 0,
    system: 0,
  });
  const [protocolFailures, setProtocolFailures] = useState([]);
  const [selectedFailureId, setSelectedFailureId] = useState(null);
  const [selectedFailureSnapshot, setSelectedFailureSnapshot] = useState(null);
  const [selectedFailureAttempts, setSelectedFailureAttempts] = useState([]);
  const [selectedFailureAttemptsLoading, setSelectedFailureAttemptsLoading] =
    useState(false);
  const failureAttemptsRequestId = useRef(0);
  const [tradeRefreshTick, setTradeRefreshTick] = useState(0);
  const [chaosOverview, setChaosOverview] = useState(null);
  const [chaosEmergencyStopping, setChaosEmergencyStopping] = useState(false);
  const [dayEndRuns, setDayEndRuns] = useState([]);
  const [dayEndPipeline, setDayEndPipeline] = useState([]);
  const [dayEndTotal, setDayEndTotal] = useState(0);
  const [dayEndPage, setDayEndPage] = useState(0);
  const [dayEndPageSize, setDayEndPageSize] = useState(20);
  const [dayEndFilters, setDayEndFilters] = useState(EMPTY_DAY_END_FILTERS);
  const [dayEndDetail, setDayEndDetail] = useState(null);
  const dayEndRunsRequestId = useRef(0);
  const dayEndPipelineRequestId = useRef(0);
  const dayEndDetailRequestId = useRef(0);
  const [dayEndLoading, setDayEndLoading] = useState(false);
  const [dayEndBusinessDate, setDayEndBusinessDate] = useState("");
  const [dayEndScope, setDayEndScope] = useState("day");
  const [dayEndSelectedJob, setDayEndSelectedJob] = useState("");
  const [dayEndTriggerOpen, setDayEndTriggerOpen] = useState(false);
  const [dayEndExecuting, setDayEndExecuting] = useState(false);
  const [dayEndLastRefreshed, setDayEndLastRefreshed] = useState(null);
  const dayEndAutoSelectRef = useRef(false);
  const [businessEntities, setBusinessEntities] = useState({
    channels: [],
    branches: [],
    traders: [],
    enterprises: [],
    ticketAccounts: [],
    settlementAccounts: [],
    activeManagementAccounts: [],
    events: [],
    relations: [],
  });
  const [enterpriseDetail, setEnterpriseDetail] = useState(null);
  const [enterpriseDetailLoading, setEnterpriseDetailLoading] = useState(false);
  const enterpriseDetailCache = useRef(new Map());
  const enterpriseDetailRequestId = useRef(0);
  const [responsePolicies, setResponsePolicies] = useState([]);
  const [autoRespond, setAutoRespond] = useState(true);
  const sidebarBadgeRequestId = useRef(0);
  const pendingApprovalsRequestId = useRef(0);
  const businessDateRequestId = useRef(0);
  const dayEndActionBusyRef = useRef(false);
  const dayEndRefreshRef = useRef(null);
  const [manualRefreshing, setManualRefreshing] = useState(false);
  const [loading, setLoading] = useState(false);
  const [reprocessLoadingId, setReprocessLoadingId] = useState(null);
  const [activeHash, setActiveHash] = useState(window.location.hash);
  const [searchGuide, setSearchGuide] = useState(null);
  const [activePage, setActivePage] = useState(() => {
    const pageId = window.location.hash.slice(1).split("?")[0];
    return PAGE_DEFINITIONS.some((page) => page.id === pageId) ? pageId : "messages";
  });
  const [splitPage, setSplitPage] = useState(null);
  const [splitRatio, setSplitRatio] = useState(readStoredSplitRatio);
  const [demoTheaterOpen, setDemoTheaterOpen] = useState(false);
  const preTheaterSnapshotRef = useRef(null);

  const activePageRef = useRef(activePage);
  activePageRef.current = activePage;
  const splitPageRef = useRef(splitPage);
  splitPageRef.current = splitPage;

  const isPageActive = useCallback(
    (pageId) => activePage === pageId || splitPage === pageId,
    [activePage, splitPage],
  );

  // 视口宽度缩窄到 1180px 以下时自动优雅退出双屏，避免窗格挤压
  useEffect(() => {
    if (!splitPage) return undefined;
    const onResize = () => {
      if (window.innerWidth < SPLIT_MIN_VIEWPORT_WIDTH) {
        setSplitPage(null);
      }
    };
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, [splitPage]);

  const handleSplitRatioChange = useCallback((nextRatio) => {
    setSplitRatio(nextRatio);
    writeStoredSplitRatio(nextRatio);
  }, []);

  const validPageIds = useMemo(() => PAGE_DEFINITIONS.map((p) => p.id), []);

  const handleEnableSplitDefault = useCallback(() => {
    const remembered = readStoredRightPage();
    const candidate =
      remembered &&
      remembered !== activePageRef.current &&
      validPageIds.includes(remembered)
        ? remembered
        : resolveDefaultRightPage(activePageRef.current, validPageIds);
    prefetchPage(candidate);
    setSplitPage(candidate);
    writeStoredRightPage(candidate);
  }, [validPageIds]);

  const handleDisableSplit = useCallback(() => {
    setSplitPage(null);
  }, []);

  const handleApplySplitPreset = useCallback((preset) => {
    if (!preset) return;
    prefetchPage(preset.left);
    prefetchPage(preset.right);
    setActivePage(preset.left);
    if (window.location.hash !== `#${preset.left}`) {
      window.location.hash = preset.left;
    }
    setSplitPage(preset.right);
    writeStoredRightPage(preset.right);
    if (preset.ratio) {
      handleSplitRatioChange(preset.ratio);
    }
  }, [handleSplitRatioChange]);

  const handleChangeLeftPage = useCallback((nextLeft) => {
    if (!nextLeft) return;
    prefetchPage(nextLeft);
    setActivePage(nextLeft);
    if (window.location.hash !== `#${nextLeft}`) {
      window.location.hash = nextLeft;
    }
  }, []);

  const handleChangeRightPage = useCallback((nextRight) => {
    if (!nextRight) return;
    prefetchPage(nextRight);
    setSplitPage(nextRight);
    writeStoredRightPage(nextRight);
  }, []);

  const handleSwapSplitPanes = useCallback(() => {
    const prevLeft = activePageRef.current;
    const prevRight = splitPageRef.current;
    if (!prevRight) return;
    setActivePage(prevRight);
    setSplitPage(prevLeft);
    writeStoredRightPage(prevLeft);
    if (window.location.hash !== `#${prevRight}`) {
      window.location.hash = prevRight;
    }
  }, []);
  const autoRefreshRef = useRef(autoRefresh);
  autoRefreshRef.current = autoRefresh;
  const initialCoreLoadedRef = useRef(false);
  const routeParams = new URLSearchParams(activeHash.split("?")[1]);
  const routeId = (name) => {
    const value = routeParams.get(name) ?? "";
    return /^[1-9][0-9]{0,18}$/.test(value) ? value : "";
  };
  const routeChannel = routeParams.get("channel") ?? "";
  const linkedChannel = /^[0-9]{6}$/.test(routeChannel) ? routeChannel : "";
  const linkedDayEndRun = activePage === "day-end" ? routeId("runId") : "";
  const linkedDownlink = activePage === "downlinks" ? routeId("taskId") : "";
  const rawRoutingTab =
    activePage === "downlinks" ? (routeParams.get("routingTab") ?? "") : "";
  const linkedRoutingTab = [
    "channels",
    "workstations",
    "rules",
    "claims",
    "dryrun",
  ].includes(rawRoutingTab)
    ? rawRoutingTab
    : "";
  const linkedFileRun = activePage === "reconciliation" ? routeId("dayEndRunId") : "";
  const linkedFileDate = activePage === "reconciliation" ? routeParams.get("businessDate") : "";
  const [environmentName, setEnvironmentName] = useState("DEV");
  const [databaseInfo, setDatabaseInfo] = useState(null);
  const [businessDateInfo, setBusinessDateInfo] = useState(null);
  const [businessDateDialogOpen, setBusinessDateDialogOpen] = useState(false);
  const [businessDateAdjusting, setBusinessDateAdjusting] = useState(false);
  const businessDateInitializedRef = useRef(false);
  const lastKnownBusinessDateRef = useRef(null);

  const showNotice = useCallback((message, options = {}, legacyTone = undefined) => {
    const cleanText = String(message ?? "").trim();
    if (!cleanText) return;
    const normalizedOptions =
      typeof options === "string"
        ? {
            pageId: options.trim() || undefined,
            tone: typeof legacyTone === "string" ? legacyTone : undefined,
          }
        : options && typeof options === "object"
          ? options
          : {};
    const meta = inferNoticeMeta(cleanText, normalizedOptions);
    const pageId = normalizedOptions.global
      ? null
      : (normalizedOptions.pageId ?? activePageRef.current);
    const now = Date.now();
    setNotices((prev) =>
      enqueueNotice(
        prev,
        {
          id: ++noticeSeqRef.current,
          ...meta,
          pageId,
          createdAt: now,
          updatedAt: now,
        },
        3,
      ),
    );
  }, []);

  const dismissNotice = useCallback((id) => {
    setNotices((prev) => prev.filter((item) => item.id !== id));
  }, []);

  const clearNotice = useCallback((id) => {
    if (id !== undefined && id !== null) {
      setNotices((prev) => prev.filter((item) => item.id !== id));
      return;
    }
    const currentPage = activePageRef.current;
    setNotices((prev) => prev.filter((item) => item.pageId === null || item.pageId !== currentPage));
  }, []);

  useEffect(
    () =>
      onAppEvent(APP_EVENTS.NOTIFY, (detail) => {
        if (typeof detail === "string") {
          showNotice(detail);
        } else if (detail && typeof detail === "object" && detail.message) {
          showNotice(detail.message, detail);
        }
      }),
    [showNotice],
  );

  const matchesPageScope = useCallback((pageScope) => {
    if (!pageScope) return true;
    const active = activePageRef.current;
    const split = splitPageRef.current;
    if (Array.isArray(pageScope)) {
      return pageScope.includes(active) || (split !== null && pageScope.includes(split));
    }
    return pageScope === active || (split !== null && pageScope === split);
  }, []);

  const reportLoadError = useCallback(
    (url, error, pageScope = null) => {
      if (!matchesPageScope(pageScope)) return;
      setLoadError({
        url,
        pageId: activePageRef.current,
        detail: error?.loadUrl ?? url,
        message: error?.message ?? "网络异常",
        at: new Date(),
      });
    },
    [matchesPageScope],
  );

  const clearLoadError = useCallback(
    (url, pageScope = null) => {
      if (!matchesPageScope(pageScope)) return;
      setLoadError((current) =>
        current && current.url === url ? null : current,
      );
    },
    [matchesPageScope],
  );

  const dismissLoadError = useCallback(() => setLoadError(null), []);

  const {
    dialog,
    askConfirm,
    askForm,
    handleDialogCancel,
    handleDialogConfirm,
  } = useSystemDialog();

  const {
    density,
    handleDensityChange,
    tableFontSize,
    fontOffsetPx,
    monitorIntervalSeconds,
    updateTableFontSize,
    updateFontOffset,
    updateMonitorInterval,
  } = useUiPreferences(showNotice);

  useEffect(() => subscribeUiDownlinkRouteMode(setUiRouteMode), []);

  const handleUiRouteModeChange = useCallback(
    (nextMode) => {
      const normalized = setUiDownlinkRouteMode(nextMode);
      setUiRouteMode(normalized);
      showNotice(
        normalized === UI_ROUTE_MODES.DEFAULT_CHANNEL
          ? "当前浏览器在页面主动发起的外部渠道下行报文将跳过个人血缘/认领，统一发往渠道默认回调地址（不影响其他同事与本机直连）"
          : "已恢复：页面主动发起的外部渠道下行报文遵循四级智能分流",
        normalized === UI_ROUTE_MODES.DEFAULT_CHANNEL
          ? { tone: "info", title: "发起去向已切换 · 统一默认渠道", global: true }
          : { tone: "success", variant: "pill", global: true },
      );
    },
    [showNotice],
  );

  const {
    validateMessageLength,
    validateReportedEnterprise,
    verifyInboundSignature,
    requireCertificateBinding,
    requireLogin,
    requirePkmRegistration,
    daytimeStart,
    daytimeEnd,
    settlementCutoff,
    tradeValidationMode,
    tradeDocumentLimit,
    tradeValidationModes,
    automationSettings,
    savingParamKeys,
    loadParameterConfig,
    toggleMessageLengthValidation,
    toggleReportedEnterpriseValidation,
    toggleVerifyInboundSignature,
    toggleRequireCertificateBinding,
    toggleRequireLogin,
    toggleRequirePkmRegistration,
    updateBusinessWindow,
    updateTradeValidation,
    toggleDayEndAutomation,
    toggleMaturityPromptAutomation,
    runMaturityPromptNow,
  } = useParameterConfigDomain({
    activePage: isPageActive("parameter-config")
      ? "parameter-config"
      : isPageActive("day-end")
        ? "day-end"
        : activePage,
    askConfirm,
    showNotice,
    clearNotice,
    reportLoadError,
    clearLoadError,
    onAfterMaturityPrompt: () => dayEndRefreshRef.current?.(),
  });

  const {
    cancellations,
    cancellationTotal,
    cancellationPage,
    cancellationPageSize,
    setCancellationPage,
    setCancellationPageSize,
    cancellationFilters,
    setCancellationFilters,
    setAppliedCancellationFilters,
    updateCancellationFilter,
    applyCancellationQuickFilter,
    resetCancellationFilters,
    cancellationSummary,
    cancellationDetail,
    loadCancellations,
    loadCancellationDetail,
    closeCancellationDetail,
  } = useCancellationsDomain({
    activePage: isPageActive("cancellations") ? "cancellations" : activePage,
    autoRefresh,
    showNotice,
    reportLoadError,
    clearLoadError,
  });

  const {
    tradeInfos,
    tradeInfoTotal,
    tradeInfoPage,
    tradeInfoPageSize,
    setTradeInfoPage,
    setTradeInfoPageSize,
    tradeInfoFilters,
    setTradeInfoFilters,
    setAppliedTradeInfoFilters,
    updateTradeInfoFilter,
    applyTradeInfoQuickFilter,
    resetTradeInfoFilters,
    tradeInfoSummary,
    tradeInfoDetail,
    tradeInfoDetailLoading,
    loadTradeInfos,
    loadTradeInfoDetail,
    closeTradeInfoDetail,
  } = useTradeInfoDomain({
    activePage: isPageActive("trade-info") ? "trade-info" : activePage,
    autoRefresh,
    tradeValidationMode,
    showNotice,
    reportLoadError,
    clearLoadError,
  });

  const {
    downlinks,
    downlinkTotal,
    downlinkPage,
    downlinkPageSize,
    setDownlinkPage,
    setDownlinkPageSize,
    downlinkFilters,
    setDownlinkFilters,
    setAppliedDownlinkFilters,
    updateDownlinkFilter,
    applyDownlinkQuickFilter,
    resetDownlinkFilters,
    downlinkStatusCounts,
    setDownlinkStatusCounts,
    downlinkFilteredStatusCounts,
    downlinkTargetOptions,
    downlinkBacklog,
    downlinkMessageCodeOptions,
    downlinkDetail,
    downlinkLoadingId,
    downlinkBatchBusy,
    loadDownlinks,
    loadDownlinkDetail,
    closeDownlinkDetail,
    rescheduleDownlink,
    resendDownlink,
    resendAllFailed,
    cancelAllFailed,
    cancelDownlink,
    cancelDownlinkPlan,
  } = useDownlinksDomain({
    activePage: isPageActive("downlinks") ? "downlinks" : activePage,
    autoRefresh,
    askForm,
    showNotice,
    clearNotice,
    reportLoadError,
    clearLoadError,
  });

  const {
    fileJobs,
    fileTotal,
    fileBusinessDate,
    setFileBusinessDate,
    fileDayIndex,
    selectFileBusinessDate,
    fileGenerate,
    setFileGenerate,
    fileDetail,
    setFileDetail,
    fileOperationLoading,
    loadFiles,
    loadFileDayIndex,
    loadFileDetail,
    generateFile,
    generateDailyFileSet,
    retryFile,
    transferFile,
    importReconciliationFile,
    reconciliationRuns,
    reconciliationTotal,
    reconciliationPage,
    reconciliationPageSize,
    setReconciliationPage,
    setReconciliationPageSize,
    reconciliationFilters,
    setReconciliationFilters,
    reconciliationDetail,
    setReconciliationDetail,
    loadReconciliations,
    loadReconciliationDetail,
    rerunReconciliation,
    handleReconciliationDifference,
    batchHandleReconciliationDifferences,
    resetDetailsOnBusinessDateChange,
  } = useReconciliationDomain({
    activePage: isPageActive("reconciliation") ? "reconciliation" : activePage,
    autoRefresh,
    linkedFileRun,
    linkedFileDate,
    askForm,
    showNotice,
    clearNotice,
    reportLoadError,
    clearLoadError,
  });

  /**
   * 在报文查询中定位并打开指定报文实例。
   *
   * <p>跳转保留报文列表当前筛选和分页语义，通过后端 `focusMessageId`/`focusMessagePage`
   * 计算目标页码，只有目标确实被当前筛选排除时才由加载流程清空筛选重试一次。跳转前记录
   * 来源页、来源 hash、来源行主键和滚动位置，供报文查询页的粘性返回条原位还原。
   *
   * @param {number} messageId 报文实例主键。
   * @param {{sourceRowKey?: string|number|null}} [options] 可选来源行上下文。
   */
  const openMessage = useCallback(
    (messageId, options) => {
      if (messageId === null || messageId === undefined) return;
      const numericId = Number(messageId);
      if (!Number.isFinite(numericId)) return;
      // 双屏联动：若右屏已是「报文查询」，直接在右屏定位并打开该报文，左屏保持操作现场不跳页。
      if (splitPageRef.current === "messages" && activePageRef.current !== "messages") {
        messageFocusFallbackRef.current = false;
        setMessageFocus({ messageId: numericId });
        setFocusedMessageId(null);
        setSelectedId(numericId);
        return;
      }
      if (activePage !== "messages") {
        // 前向跳转到报文查询时清除旧的票据返回上下文，避免回跳冲突。
        billReturnRef.current = null;
        setBillReturn(null);
        setBillReturnRestore(null);
        setBillReturnHighlight(null);
        const pageLabel =
          PAGE_DEFINITIONS.find((page) => page.id === activePage)?.label ??
          activePage;
        const context = captureBillReturnContext({
          pageId: activePage,
          pageLabel,
          hash: activeHash,
          rowKey: options?.sourceRowKey,
        });
        messageReturnRef.current = context;
        setMessageReturn(context);
        setMessageReturnRestore(null);
        setMessageReturnHighlight(null);
        window.scrollTo(0, 0);
      }
      messageFocusFallbackRef.current = false;
      setMessageFocus({ messageId: numericId });
      setFocusedMessageId(null);
      setSelectedId(numericId);
      setActivePage("messages");
      if (window.location.hash !== "#messages") {
        window.location.hash = "messages";
      }
    },
    [activeHash, activePage],
  );

  const pushMessageReturnContext = useCallback((nextContext) => {
    if (!nextContext) return;
    // 限制页内回跳链深度，避免连续多跳累积过深对象链。
    const trimChain = (node, depth = 0) => {
      if (!node || depth >= 10) return null;
      return {
        ...node,
        previousReturn: trimChain(node.previousReturn, depth + 1),
      };
    };
    const chained = {
      ...nextContext,
      previousReturn: trimChain(messageReturnRef.current, 1),
    };
    messageReturnRef.current = chained;
    setMessageReturn(chained);
  }, []);

  /**
   * 按原消息 ID（33 位业务消息标识）在报文查询中定位并打开目标原报文。
   *
   * <p>若当前已在报文查询页且原报文恰好在当前页列表中，直接零延迟滚动、选中并琥珀黄高亮；
   * 否则通过后端 `/api/messages/page?focusBusinessMessageId=...` 解析目标主键并计算页码。
   * 跳转前记录筛选、页码、选中记录和滚动位置，供顶部返回条一键回到上一条报文。
   *
   * @param {{businessMessageId: string, sourceRowKey?: string|number|null, sourceMessageCode?: string|null}} target
   */
  const openOriginalMessage = useCallback(
    (target) => {
      const businessMessageId = String(target?.businessMessageId ?? "").trim();
      if (!businessMessageId) return;
      const sourceRowKey =
        target?.sourceRowKey !== null && target?.sourceRowKey !== undefined
          ? String(target.sourceRowKey)
          : null;
      const sourceCodeLabel = target?.sourceMessageCode
        ? messageTypeCode(target.sourceMessageCode)
        : "";
      const sourceLabel =
        sourceRowKey && sourceCodeLabel && sourceCodeLabel !== "-"
          ? `报文 #${sourceRowKey}（${sourceCodeLabel}）`
          : sourceRowKey
            ? `报文 #${sourceRowKey}`
            : "上一条报文";

      // 双屏联动：若右屏已是「报文查询」，直接在右屏定位并高亮原报文，左屏保持操作现场不跳页。
      if (splitPageRef.current === "messages" && activePageRef.current !== "messages") {
        const localHit = messages.find(
          (item) => item.messageId === businessMessageId,
        );
        if (localHit) {
          setMessageFocus(null);
          setSelectedId(localHit.id);
          setFocusedMessageId(localHit.id);
          setFocusedMessageToken((current) => current + 1);
          return;
        }
        messageFocusFallbackRef.current = false;
        setMessageFocus({ businessMessageId });
        setFocusedMessageId(null);
        return;
      }

      if (activePage === "messages") {
        const returnSnapshot = {
          ...captureBillReturnContext({
            pageId: "messages",
            pageLabel: "上一条报文",
            hash: activeHash,
            rowKey: sourceRowKey,
          }),
          inPage: true,
          sourceLabel,
          filters: { ...messageFilters },
          appliedFilters: { ...appliedMessageFilters },
          page: messagePage,
          pageSize: messagePageSize,
          selectedId,
        };
        const localHit = messages.find(
          (item) => item.messageId === businessMessageId,
        );
        if (localHit) {
          if (String(localHit.id) !== sourceRowKey) {
            pushMessageReturnContext(returnSnapshot);
          }
          setMessageReturnRestore(null);
          setMessageReturnHighlight(null);
          setMessageFocus(null);
          setSelectedId(localHit.id);
          setFocusedMessageId(localHit.id);
          setFocusedMessageToken((current) => current + 1);
          return;
        }
        setMessageReturnRestore(null);
        setMessageReturnHighlight(null);
        messageFocusFallbackRef.current = false;
        setMessageFocus({
          businessMessageId,
          returnContext: returnSnapshot,
        });
        return;
      }

      // 从其他页面的报文详情抽屉点击原消息 ID 时，按跨页跳转进入报文查询。
      billReturnRef.current = null;
      setBillReturn(null);
      setBillReturnRestore(null);
      setBillReturnHighlight(null);
      const pageLabel =
        PAGE_DEFINITIONS.find((page) => page.id === activePage)?.label ??
        activePage;
      const context = captureBillReturnContext({
        pageId: activePage,
        pageLabel,
        hash: activeHash,
        rowKey: sourceRowKey,
      });
      messageReturnRef.current = context;
      setMessageReturn(context);
      setMessageReturnRestore(null);
      setMessageReturnHighlight(null);
      window.scrollTo(0, 0);
      messageFocusFallbackRef.current = false;
      setMessageFocus({ businessMessageId });
      setFocusedMessageId(null);
      setActivePage("messages");
      if (window.location.hash !== "#messages") {
        window.location.hash = "messages";
      }
    },
    [
      activeHash,
      activePage,
      appliedMessageFilters,
      messageFilters,
      messagePage,
      messagePageSize,
      messages,
      pushMessageReturnContext,
      selectedId,
    ],
  );

  /**
   * 在报文查询页内（如右侧对话链或链路追踪泳道）点击某条报文时，
   * 同步切换右侧详情并让左侧列表自动聚焦定位到该报文：
   * - 若已在当前页：直接平滑滚动居中并播放 4 秒琥珀黄聚焦高亮；
   * - 若在其他页：通过后端 `focusMessageId`/`focusMessagePage` 自动翻页定位；
   * - 若被当前筛选条件排除：自动清空筛选重试并提示，同时记录原筛选/页码支持顶部一键返回。
   */
  const focusMessageInList = useCallback(
    (targetId) => {
      if (targetId === null || targetId === undefined) return;
      const numericId = Number(targetId);
      if (!Number.isFinite(numericId)) return;

      const localHit = messages.find((item) => item.id === numericId);
      if (localHit) {
        setMessageReturnRestore(null);
        setMessageReturnHighlight(null);
        setMessageFocus(null);
        setSelectedId(localHit.id);
        setFocusedMessageId(localHit.id);
        setFocusedMessageToken((current) => current + 1);
        return;
      }

      const sourceRowKey =
        selectedId !== null && selectedId !== undefined
          ? String(selectedId)
          : null;
      const sourceCode =
        detail?.message?.id === selectedId
          ? messageTypeCode(detail.message.messageCode)
          : "";
      const sourceLabel =
        sourceRowKey && sourceCode && sourceCode !== "-"
          ? `报文 #${sourceRowKey}（${sourceCode}）`
          : sourceRowKey
            ? `报文 #${sourceRowKey}`
            : "上一条报文";

      const returnSnapshot = {
        ...captureBillReturnContext({
          pageId: "messages",
          pageLabel: "上一条报文",
          hash: activeHash,
          rowKey: sourceRowKey,
        }),
        inPage: true,
        sourceLabel,
        filters: { ...messageFilters },
        appliedFilters: { ...appliedMessageFilters },
        page: messagePage,
        pageSize: messagePageSize,
        selectedId,
      };

      setMessageReturnRestore(null);
      setMessageReturnHighlight(null);
      setSelectedId(numericId);
      messageFocusFallbackRef.current = false;
      setMessageFocus({
        messageId: numericId,
        returnContext: returnSnapshot,
        pushReturnOnlyOnJump: true,
      });
    },
    [
      activeHash,
      appliedMessageFilters,
      detail,
      messageFilters,
      messagePage,
      messagePageSize,
      messages,
      selectedId,
    ],
  );

  /**
   * 从报文查询返回跳转前的来源页或上一条报文，恢复筛选/页码/滚动位置并高亮来源行约 4 秒。
   */
  const returnFromMessage = useCallback(() => {
    const context = messageReturn;
    if (!context) return;
    const nextReturn = context.previousReturn ?? null;
    messageReturnRef.current = nextReturn;
    setMessageReturn(nextReturn);
    setMessageFocus(null);
    setFocusedMessageId(null);
    if (context.inPage) {
      if (context.filters) {
        setMessageFilters({ ...context.filters });
      }
      if (context.appliedFilters) {
        setAppliedMessageFilters({ ...context.appliedFilters });
      }
      if (Number.isFinite(context.page)) {
        setMessagePage(context.page);
      }
      if (Number.isFinite(context.pageSize)) {
        setMessagePageSize(context.pageSize);
      }
      setSelectedId(context.selectedId ?? null);
      setMessageReturnRestore({ ...context, token: Date.now() });
      setMessageReturnHighlight(
        context.rowKey
          ? {
              pageId: "messages",
              rowKey: context.rowKey,
              token: Date.now(),
            }
          : null,
      );
      return;
    }
    messageReturnRouteResetRef.current = true;
    setMessageReturnRestore({ ...context, token: Date.now() });
    setMessageReturnHighlight(
      context.rowKey
        ? {
            pageId: context.pageId,
            rowKey: context.rowKey,
            token: Date.now(),
          }
        : null,
    );
    setActiveHash(context.hash);
    setActivePage(context.pageId);
    if (window.location.hash !== context.hash) {
      window.location.hash = context.hash;
    }
  }, [messageReturn]);

  const clearFocusedMessage = useCallback(() => {
    setFocusedMessageId(null);
  }, []);

  const dismissMessageReturn = useCallback(() => {
    messageReturnRef.current = null;
    setMessageReturn(null);
    setMessageReturnRestore(null);
    setMessageReturnHighlight(null);
  }, []);

  /**
   * 在票据查询中定位并打开指定票据。
   *
   * <p>报文查询、异常处理、异步下行和撤销业务列表只持有票据包号和子票区间，
   * 因此把这两项作为定位条件交给票据列表接口解析目标主键；跳转保留票据列表当前筛选，
   * 只有目标确实被当前筛选排除时才由加载流程清空筛选重新定位。跳转前记录来源页、
   * 来源 hash 和滚动位置，供票据查询页的“返回”入口还原跳转前的浏览位置。
   *
   * @param {{packageNo: string, subrangeStart?: number|null, subrangeEnd?: number|null}} target
   *        目标票据的包号和子票区间；区间缺失时按包号定位最近一张票据。
   */
  const openBill = useCallback((target, fallbackSubrange = null) => {
    const isStringTarget = typeof target === "string";
    const packageNo = String(isStringTarget ? target : (target?.packageNo ?? "")).trim();
    if (!packageNo) return;
    const parsedFallback =
      isStringTarget && fallbackSubrange ? parseSubrangeNumbers(fallbackSubrange) : null;
    const rangeStart = Number.isFinite(target?.subrangeStart)
      ? Number(target.subrangeStart)
      : (parsedFallback?.start ?? null);
    const rangeEnd = Number.isFinite(target?.subrangeEnd)
      ? Number(target.subrangeEnd)
      : (parsedFallback?.end ?? null);
    const hasRange = rangeStart !== null && rangeEnd !== null;
    // 双屏联动：若右屏已是「票据查询」，直接在右屏定位并高亮目标票据，左屏不跳页。
    if (splitPageRef.current === "bills" && activePageRef.current !== "bills") {
      billFocusFallbackRef.current = false;
      setBillFocus({
        packageNo,
        subrangeStart: hasRange ? rangeStart : null,
        subrangeEnd: hasRange ? rangeEnd : null,
      });
      setFocusedBillId(null);
      setSelectedBillId(null);
      return;
    }
    if (activePage !== "bills") {
      // 前向跳转到票据查询时清除旧的报文返回上下文，避免回跳冲突。
      messageReturnRef.current = null;
      setMessageReturn(null);
      setMessageReturnRestore(null);
      setMessageReturnHighlight(null);
      const pageLabel =
        PAGE_DEFINITIONS.find((page) => page.id === activePage)?.label ??
        activePage;
      const context = captureBillReturnContext({
        pageId: activePage,
        pageLabel,
        hash: activeHash,
        rowKey: target?.sourceRowKey,
      });
      billReturnRef.current = context;
      setBillReturn(context);
      setBillReturnRestore(null);
      setBillReturnHighlight(null);
      // 跳转前已记录来源页滚动位置，票据查询从页面顶部开始展示目标票据。
      window.scrollTo(0, 0);
    }
    billFocusFallbackRef.current = false;
    setBillFocus({
      packageNo,
      subrangeStart: hasRange ? rangeStart : null,
      subrangeEnd: hasRange ? rangeEnd : null,
    });
    setFocusedBillId(null);
    setSelectedBillId(null);
    setActivePage("bills");
    if (window.location.hash !== "#bills") {
      window.location.hash = "bills";
    }
  }, [activeHash, activePage]);

  /**
   * 从票据查询返回跳转前的来源页。
   *
   * <p>返回动作先清空来源上下文，再切回来源页 hash；滚动位置由后续的恢复副作用在
   * 来源页渲染完成后还原。筛选条件、页码和选中记录一直在 `App` 状态中，无需重新加载。
   *
   * @returns {void}
   */
  const returnFromBill = useCallback(() => {
    const context = billReturn;
    if (!context) return;
    billReturnRef.current = null;
    setBillReturn(null);
    setBillFocus(null);
    setFocusedBillId(null);
    // 返回来源页时 hash 查询参数已经体现在来源页状态中，跳过一次参数重新应用，
    // 否则带查询参数的来源 hash 会把来源页页码重置到第 1 页。
    billReturnRouteResetRef.current = true;
    setBillReturnRestore({ ...context, token: Date.now() });
    setBillReturnHighlight(
      context.rowKey
        ? {
            pageId: context.pageId,
            rowKey: context.rowKey,
            token: Date.now(),
          }
        : null,
    );
    setActiveHash(context.hash);
    setActivePage(context.pageId);
    if (window.location.hash !== context.hash) {
      window.location.hash = context.hash;
    }
  }, [billReturn]);

  const openRelatedMessagesByPackage = useCallback((packageNo) => {
    const pkg = String(packageNo ?? "").trim();
    if (!pkg) return;
    // 双屏联动：若右屏已是「报文查询」，直接在右屏按票据包号筛选，避免触发路由互换左右屏
    if (splitPageRef.current === "messages" && activePageRef.current !== "messages") {
      const next = { ...EMPTY_MESSAGE_FILTERS, packageNo: pkg };
      setMessageFilters(next);
      setAppliedMessageFilters(next);
      setMessageCursorReq({ cursorId: null, cursorDirection: "" });
      setMessageExactCount(false);
      setPendingNewMessagesCount(0);
      setMessagePage(0);
      return;
    }
    window.location.hash = `messages?packageNo=${encodeURIComponent(pkg)}`;
  }, []);

  const clearFocusedBill = useCallback(() => {
    setFocusedBillId(null);
  }, []);

  const dismissBillReturn = useCallback(() => {
    billReturnRef.current = null;
    setBillReturn(null);
    setBillReturnRestore(null);
    setBillReturnHighlight(null);
  }, []);

  const updateMessageFilter = (name, value) => {
    setMessageFilters((current) => ({ ...current, [name]: value }));
  };

  const updateBillFilter = (name, value) => {
    setBillFilters((current) => ({ ...current, [name]: value }));
  };

  // 票据快捷芯片与“同包全部子票”立即触发服务端筛选，不等 250ms 输入防抖。
  const applyBillQuickFilter = (patch, { replace = false } = {}) => {
    const base = replace ? EMPTY_BILL_FILTERS : billFilters;
    const next = { ...base, ...patch };
    setBillFilters(next);
    setAppliedBillFilters(next);
    setBillCursorReq({ cursorId: null, cursorCreatedAt: null, cursorDirection: "" });
    setBillExactCount(false);
    setPendingNewBillsCount(0);
    setBillPage(0);
  };

  const resetBillFilters = () => {
    const next = { ...EMPTY_BILL_FILTERS };
    setBillFilters(next);
    setAppliedBillFilters(next);
    setBillCursorReq({ cursorId: null, cursorCreatedAt: null, cursorDirection: "" });
    setBillExactCount(false);
    setPendingNewBillsCount(0);
    setBillPage(0);
  };

  const updateFailureFilter = (name, value) => {
    setFailureFilters((current) => ({ ...current, [name]: value }));
  };

  // 快捷阶段/状态芯片点击后立即触发服务端筛选，不等 250ms 输入防抖。
  const applyFailureQuickFilter = (patch) => {
    const next = { ...failureFilters, ...patch };
    setFailureFilters(next);
    setAppliedFailureFilters(next);
    setFailurePage(0);
  };

  const resetFailureFilters = () => {
    const next = { ...EMPTY_FAILURE_FILTERS };
    setFailureFilters(next);
    setAppliedFailureFilters(next);
    setFailurePage(0);
  };

  const updateSubjectFilter = (name, value) => {
    setSubjectFilters((current) => ({ ...current, [name]: value }));
  };

  // 从“渠道与承接关系”跳转企业报备时立即应用渠道条件，不等 250ms 防抖。
  const applySubjectChannelFilter = (channelCode) => {
    const next = { ...EMPTY_SUBJECT_FILTERS, channelCode };
    setSubjectFilters(next);
    setAppliedSubjectFilters(next);
    setSubjectPage(0);
  };

  const applySubjectQuickFilter = (patch) => {
    const next = { ...subjectFilters, ...patch };
    setSubjectFilters(next);
    setAppliedSubjectFilters(next);
    setSubjectPage(0);
  };

  const resetSubjectFilters = () => {
    const next = { ...EMPTY_SUBJECT_FILTERS };
    setSubjectFilters(next);
    setAppliedSubjectFilters(next);
    setSubjectPage(0);
  };

  const [subjectActiveTab, setSubjectActiveTab] = useState("master");

  const updateSettlementAccountFilter = (name, value) => {
    setSettlementAccountFilters((current) => ({ ...current, [name]: value }));
  };

  const updateTicketAccountFilter = (name, value) => {
    setTicketAccountFilters((current) => ({ ...current, [name]: value }));
  };

  const updateEventFilter = (name, value) => {
    setEventFilters((current) => ({ ...current, [name]: value }));
  };

  const openTradeValidationConfig = useCallback(() => {
    setActivePage("parameter-config");
    window.location.hash = "parameter-config";
    setSearchGuide({
      token: Date.now(),
      pageId: "parameter-config",
      label: "贸易背景校验模式",
      path: "日终与系统 / 参数配置",
      hint: "选择 OFF、BASIC 或 STRICT 并可调整跟单信息上限，保存后立即生效",
      target: '[data-guide="trade-validation-mode"]',
    });
  }, []);

  const loadBillsRaw = useCallback(async (signal) => {
    const requestId = ++billRequestId.current;
    const params = new URLSearchParams({
      page: String(billPage),
      size: String(billPageSize),
    });
    if (billCursorReq.cursorDirection) {
      params.set("cursorDirection", billCursorReq.cursorDirection);
      if (billCursorReq.cursorId != null) {
        params.set("cursorId", String(billCursorReq.cursorId));
      }
      if (billCursorReq.cursorCreatedAt) {
        params.set("cursorCreatedAt", String(billCursorReq.cursorCreatedAt));
      }
    }
    if (billExactCount) {
      params.set("exactCount", "true");
    }
    for (const [name, value] of Object.entries(appliedBillFilters)) {
      appendQueryFilter(params, name, value);
    }
    if (billFocus) {
      params.set("focusPackageNo", billFocus.packageNo);
      if (
        billFocus.subrangeStart !== null &&
        billFocus.subrangeStart !== undefined &&
        billFocus.subrangeEnd !== null &&
        billFocus.subrangeEnd !== undefined
      ) {
        params.set("focusSubrangeStart", String(billFocus.subrangeStart));
        params.set("focusSubrangeEnd", String(billFocus.subrangeEnd));
      }
    }
    const isSilentPoll = Boolean(signal);
    if (!isSilentPoll) setBillLoading(true);
    try {
      const response = await fetch(`/api/bills/page?${params.toString()}`, {
        signal,
      });
      if (requestId !== billRequestId.current) return;
      if (!response.ok) {
        throw loadFailure("/api/bills/page", response.status);
      }
      const page = await response.json();
      if (requestId !== billRequestId.current) return;
      const total = Number(page.total) || 0;
      const totalExact = page.totalExact !== false;
      const anchorMode = Boolean(page.anchorMode);
      setBills(Array.isArray(page.items) ? page.items : []);
      setBillTotal(total);
      setBillPagingMeta({
        hasNext: Boolean(page.hasNext),
        hasPrev: Boolean(page.hasPrev),
        prevCursorId: page.prevCursorId ?? null,
        prevCursorCreatedAt: page.prevCursorCreatedAt ?? null,
        nextCursorId: page.nextCursorId ?? null,
        nextCursorCreatedAt: page.nextCursorCreatedAt ?? null,
        totalExact,
        totalCap: Number(page.totalCap) || 10000,
        anchorMode,
        queryTimeMs:
          typeof page.queryTimeMs === "number" ? page.queryTimeMs : null,
      });
      if (page.feedVersion !== undefined && page.feedVersion !== null) {
        lastBillFeedVersionRef.current = Number(page.feedVersion);
        setPendingNewBillsCount(0);
      }
      if (
        billCursorReq.cursorDirection === "LAST" &&
        typeof page.page === "number" &&
        page.page !== billPage
      ) {
        // 末页查询已完成数据加载，仅同步页码展示，避免触发第二次冗余 cursorDirection=LAST 请求。
        skipNextBillFetchRef.current = true;
        setBillPage(page.page);
      }
      setBillStatusCounts(
        Object.fromEntries(
          (Array.isArray(page.statusCounts) ? page.statusCounts : [])
            .map((row) => [
              row.bill_status ?? row.BILL_STATUS ?? row.billStatus,
              Number(row.status_count ?? row.STATUS_COUNT ?? row.statusCount) ||
                0,
            ])
            .filter(([status]) => Boolean(status)),
        ),
      );
      setBillSummary(
        Object.fromEntries(
          Object.entries(page.summary ?? {}).map(([name, value]) => [
            name.toLowerCase(),
            value,
          ]),
        ),
      );
      const lastPage = Math.max(0, Math.ceil(total / billPageSize) - 1);
      if (totalExact && !anchorMode && billPage > lastPage) {
        setBillCursorReq({
          cursorId: null,
          cursorCreatedAt: null,
          cursorDirection: "",
        });
        setBillPage(lastPage);
      }
      // 跨列表跳转：目标票据在当前筛选结果内时翻到它所在页（或锚点直达）并选中；
      // 当前筛选确实排除目标时才清空筛选重试一次，避免为了定位把列表收敛成一行。
      if (billFocus) {
        const focusBillId = page.focusBillId ?? null;
        const focusBillFound =
          Boolean(page.focusBillFound) && focusBillId !== null;
        if (focusBillFound) {
          const focusBillPage = Math.max(Number(page.focusBillPage) || 0, 0);
          if (!anchorMode && focusBillPage !== billPage) {
            setBillCursorReq({
              cursorId: null,
              cursorCreatedAt: null,
              cursorDirection: "",
            });
            setBillPage(focusBillPage);
          } else {
            setFocusedBillId(focusBillId);
            setSelectedBillId(focusBillId);
            setBillFocus(null);
          }
        } else {
          const hasFilters = Object.values(appliedBillFilters).some(
            (value) => String(value ?? "").trim() !== "",
          );
          if (hasFilters && !billFocusFallbackRef.current) {
            billFocusFallbackRef.current = true;
            const empty = { ...EMPTY_BILL_FILTERS };
            setBillFilters(empty);
            setAppliedBillFilters(empty);
            setBillCursorReq({
              cursorId: null,
              cursorCreatedAt: null,
              cursorDirection: "",
            });
            setBillExactCount(false);
            setBillPage(0);
          } else if (!hasFilters) {
            showNotice(`未找到票据包号 ${billFocus.packageNo} 对应的票据`, {
              pageId: "bills",
              tone: "warn",
            });
            setBillFocus(null);
          }
        }
      }
    } catch (error) {
      if (requestId !== billRequestId.current) return;
      // 清空旧数据，并重新抛出让上层 useLoadFeedback 展示全局加载错误条。
      setBills([]);
      setBillTotal(0);
      throw error;
    } finally {
      if (requestId === billRequestId.current) {
        setBillLoading(false);
      }
    }
  }, [
    appliedBillFilters,
    billCursorReq,
    billExactCount,
    billFocus,
    billPage,
    billPageSize,
  ]);

  const loadBills = useLoadFeedback(
    loadBillsRaw,
    "/api/bills/page",
    reportLoadError,
    clearLoadError,
    "bills",
  );

  const loadPendingApprovalsRaw = useCallback(async () => {
    const requestId = ++pendingApprovalsRequestId.current;
    const response = await fetch("/api/approvals/pending");
    if (!response.ok) {
      throw loadFailure("/api/approvals/pending", response.status);
    }
    const items = await response.json();
    if (requestId === pendingApprovalsRequestId.current) {
      setPendingApprovals(items);
      setSidebarPendingApprovalCount(Array.isArray(items) ? items.length : 0);
    }
  }, []);

  const loadPendingApprovals = useLoadFeedback(
    loadPendingApprovalsRaw,
    "/api/approvals/pending",
    reportLoadError,
    clearLoadError,
  );

  const loadBusinessDateInfo = useCallback(async (signal) => {
    const requestId = ++businessDateRequestId.current;
    try {
      const response = await fetch("/api/system/business-date", { signal });
      if (!response.ok) return null;
      const body = await response.json();
      if (requestId === businessDateRequestId.current) {
        setBusinessDateInfo(body);
      }
      return body;
    } catch {
      // 业务日期读取失败时保留旧值，不阻塞当前页面操作。
      return null;
    }
  }, []);

  const loadMessagesRaw = useCallback(async (signal) => {
    const requestId = ++messageRequestId.current;
    const messageQuery = new URLSearchParams({
      page: String(messagePage),
      size: String(messagePageSize),
    });
    if (messageCursorReq.cursorDirection) {
      messageQuery.set("cursorDirection", messageCursorReq.cursorDirection);
      if (messageCursorReq.cursorId != null) {
        messageQuery.set("cursorId", String(messageCursorReq.cursorId));
      }
    }
    if (messageExactCount) {
      messageQuery.set("exactCount", "true");
    }
    for (const [name, value] of Object.entries(appliedMessageFilters)) {
      appendQueryFilter(messageQuery, name, value);
    }
    if (messageFocus?.messageId) {
      messageQuery.set("focusMessageId", String(messageFocus.messageId));
    } else if (messageFocus?.businessMessageId) {
      messageQuery.set(
        "focusBusinessMessageId",
        messageFocus.businessMessageId,
      );
    }
    const failureQuery = new URLSearchParams({
      page: String(failurePage),
      size: String(failurePageSize),
    });
    for (const [name, value] of Object.entries(appliedFailureFilters)) {
      appendQueryFilter(failureQuery, name, value);
    }
    const subjectScope = isPageActive("subjects") ? subjectActiveTab : "master";
    const subjectQuery = new URLSearchParams({
      page: String(subjectPage),
      size: String(subjectPageSize),
      scope: subjectScope,
      settlementPage: String(settlementAccountPage),
      settlementSize: String(settlementAccountPageSize),
      ticketPage: String(ticketAccountPage),
      ticketSize: String(ticketAccountPageSize),
      eventPage: String(eventPage),
      eventSize: String(eventPageSize),
    });
    for (const [name, value] of Object.entries(appliedSubjectFilters)) {
      const normalized = value.trim();
      if (normalized) {
        subjectQuery.set(name, normalized);
      }
    }
    for (const [name, value] of Object.entries(appliedSettlementAccountFilters)) {
      const normalized = value.trim();
      if (normalized) {
        const parameterName = `settlement${name
          .charAt(0)
          .toUpperCase()}${name.slice(1)}`;
        subjectQuery.set(parameterName, normalized);
      }
    }
    for (const [name, value] of Object.entries(appliedTicketAccountFilters)) {
      const normalized = value.trim();
      if (normalized) {
        const parameterName =
          name === "accountNo"
            ? "ticketNo"
            : `ticket${name.charAt(0).toUpperCase()}${name.slice(1)}`;
        subjectQuery.set(parameterName, normalized);
      }
    }
    for (const [name, value] of Object.entries(appliedEventFilters)) {
      const normalized = value.trim();
      if (normalized) {
        const parameterName = `event${name
          .charAt(0)
          .toUpperCase()}${name.slice(1)}`;
        subjectQuery.set(parameterName, normalized);
      }
    }
    // 按当前页（及双屏右屏页）按需加载核心接口，不再在首屏无条件并发拉取无关页面的数据
    const needDashboard = isPageActive("messages");
    const needMessages = isPageActive("messages");
    const needFailures = isPageActive("exceptions");
    const needSubjects = isPageActive("subjects");
    const needPolicies = isPageActive("response-policies");
    if (
      !needDashboard &&
      !needMessages &&
      !needFailures &&
      !needSubjects &&
      !needPolicies
    ) {
      initialCoreLoadedRef.current = true;
      return;
    }
    const [
      dashboardResponse,
      messageResponse,
      failureResponse,
      businessEntityResponse,
      responsePolicyResponse,
      globalResponsePolicyResponse,
      pendingApprovalResponse,
    ] = await Promise.all([
      needDashboard ? fetch("/api/dashboard", { signal }) : Promise.resolve(null),
      needMessages
        ? fetch(`/api/messages/page?${messageQuery.toString()}`, { signal })
        : Promise.resolve(null),
      needFailures
        ? fetch(`/api/protocol-failures/page?${failureQuery.toString()}`, { signal })
        : Promise.resolve(null),
      needSubjects
        ? fetch(`/api/business-entities/page?${subjectQuery.toString()}`, { signal })
        : Promise.resolve(null),
      needPolicies
        ? fetch("/api/response-policies", { signal })
        : Promise.resolve(null),
      needPolicies
        ? fetch("/api/response-policies/global", { signal })
        : Promise.resolve(null),
      needPolicies
        ? fetch("/api/approvals/pending", { signal })
        : Promise.resolve(null),
    ]);
    if (requestId !== messageRequestId.current) return;
    // 任一当前页所需接口失败都按整次加载失败处理，避免把 500 当成“没有数据”继续渲染旧结果。
    const failedResponse = [
      dashboardResponse,
      messageResponse,
      failureResponse,
      businessEntityResponse,
      responsePolicyResponse,
      globalResponsePolicyResponse,
      pendingApprovalResponse,
    ].find((response) => response && !response.ok);
    if (failedResponse) {
      throw loadFailure(
        endpointLabel(failedResponse.url),
        failedResponse.status,
      );
    }
    initialCoreLoadedRef.current = true;
    // 并行完成全部响应的 JSON 解析，再在单一同步块里集中提交 setState，保证 React 18 批处理为单次渲染
    const [
      dashboardData,
      messagePageData,
      failurePageData,
      businessEntityPageData,
      responsePoliciesData,
      globalPolicyData,
      pendingApprovalsData,
    ] = await parseResponsesParallel([
      dashboardResponse,
      messageResponse,
      failureResponse,
      businessEntityResponse,
      responsePolicyResponse,
      globalResponsePolicyResponse,
      pendingApprovalResponse,
    ]);
    if (requestId !== messageRequestId.current) return;
    if (dashboardData) {
      setDashboard(dashboardData);
    }
    if (messagePageData) {
      const page = messagePageData;
      const total = Number(page.total) || 0;
      const totalExact = page.totalExact !== false;
      const anchorMode = Boolean(page.anchorMode);
      setMessages(Array.isArray(page.items) ? page.items : []);
      setMessageTotal(total);
      setMessagePagingMeta({
        hasNext: Boolean(page.hasNext),
        hasPrev: Boolean(page.hasPrev),
        prevCursorId: page.prevCursorId ?? null,
        nextCursorId: page.nextCursorId ?? null,
        totalExact,
        totalCap: Number(page.totalCap) || 10000,
        anchorMode,
        queryTimeMs:
          typeof page.queryTimeMs === "number" ? page.queryTimeMs : null,
      });
      if (page.feedVersion !== undefined && page.feedVersion !== null) {
        lastMessageFeedVersionRef.current = Number(page.feedVersion);
        setPendingNewMessagesCount(0);
      }
      if (
        messageCursorReq.cursorDirection === "LAST" &&
        typeof page.page === "number" &&
        page.page !== messagePage
      ) {
        setMessagePage(page.page);
      }
      emitAppEvent(APP_EVENTS.MESSAGE_TOTAL_SYNC, total);
      setMessageCodeOptions(
        Array.from(
          new Set(
            (page.messageCodes ?? [])
              .map(messageTypeCode)
              .filter((code) => code !== "-"),
          ),
        ).sort((left, right) => left.localeCompare(right)),
      );
      const lastPage = Math.max(0, Math.ceil(total / messagePageSize) - 1);
      if (totalExact && !anchorMode && messagePage > lastPage) {
        setMessagePage(lastPage);
      }
      // 跨列表或原消息 ID 跳转：目标报文落在当前筛选结果内时翻到目标页（或锚点直达）并高亮；
      // 只有原报文确实存在但被当前筛选排除时，才清空筛选重试一次。
      if (messageFocus?.messageId || messageFocus?.businessMessageId) {
        const focusId =
          page.focusMessageId ?? messageFocus.messageId ?? null;
        const focusFound =
          Boolean(page.focusMessageFound) && focusId !== null;
        if (focusFound) {
          const focusPage = Math.max(Number(page.focusMessagePage) || 0, 0);
          if (!anchorMode && focusPage !== messagePage) {
            setMessageCursorReq({ cursorId: null, cursorDirection: "" });
            setMessagePage(focusPage);
            setMessageFocus((current) =>
              current
                ? {
                    ...current,
                    messageId: current.messageId ?? focusId,
                    jumpedPage: true,
                  }
                : current,
            );
          } else {
            const shouldPushReturn =
              messageFocus.returnContext &&
              String(focusId) !== messageFocus.returnContext.rowKey &&
              (!messageFocus.pushReturnOnlyOnJump ||
                messageFocus.jumpedPage ||
                messageFocus.clearedFilters);
            if (shouldPushReturn) {
              pushMessageReturnContext(messageFocus.returnContext);
            }
            setFocusedMessageId(focusId);
            setFocusedMessageToken((current) => current + 1);
            setSelectedId(focusId);
            if (messageFocus.clearedFilters) {
              showNotice(
                messageFocus.businessMessageId
                  ? "原报文不在当前筛选范围内，已自动清空筛选并定位"
                  : "目标报文不在当前筛选范围内，已自动清空筛选并定位",
                { pageId: "messages", tone: "info" },
              );
            }
            setMessageFocus(null);
          }
        } else if (messageFocus.businessMessageId && focusId === null) {
          // 原消息 ID 在数据库中不存在时直接提示，避免误清空用户当前筛选条件。
          showNotice(`未找到原消息 ID ${messageFocus.businessMessageId} 对应的报文`, {
            pageId: "messages",
            tone: "warn",
          });
          setMessageFocus(null);
        } else {
          const hasFilters = Object.values(appliedMessageFilters).some(
            (value) => String(value ?? "").trim() !== "",
          );
          if (hasFilters && !messageFocusFallbackRef.current) {
            messageFocusFallbackRef.current = true;
            const cleared = { ...EMPTY_MESSAGE_FILTERS };
            setMessageFilters(cleared);
            setAppliedMessageFilters(cleared);
            setMessagePage(0);
            if (window.location.hash.startsWith("#messages?")) {
              window.location.hash = "messages";
            }
            setMessageFocus((current) =>
              current
                ? {
                    ...current,
                    messageId: focusId ?? current.messageId,
                    clearedFilters: true,
                  }
                : current,
            );
          } else if (!hasFilters) {
            showNotice(
              messageFocus.businessMessageId
                ? `未找到原消息 ID ${messageFocus.businessMessageId} 对应的报文`
                : `未找到报文 #${messageFocus.messageId}`,
              { pageId: "messages", tone: "warn" },
            );
            setMessageFocus(null);
          }
        }
      }
    }
    if (failurePageData) {
      const page = failurePageData;
      const total = Number(page.total) || 0;
      const items = Array.isArray(page.items) ? page.items : [];
      const summary = page.summary ?? {};
      setProtocolFailures(items);
      const nextFailureSummary = {
        total: Number(summary.total) || 0,
        unresolved: Number(summary.unresolved) || 0,
        header: Number(summary.header) || 0,
        xsd: Number(summary.xsd) || 0,
        xml: Number(summary.xml) || 0,
        protocol: Number(summary.protocol) || 0,
        system: Number(summary.system) || 0,
      };
      setFailureSummary((prev) =>
        shallowEqualRecord(prev, nextFailureSummary) ? prev : nextFailureSummary,
      );
      setSelectedFailureSnapshot((current) => {
        if (!current) return current;
        const refreshed = items.find((item) => item.id === current.id);
        return refreshed ?? current;
      });
      setFailureTotal(total);
      const lastPage = Math.max(0, Math.ceil(total / failurePageSize) - 1);
      if (failurePage > lastPage) {
        setFailurePage(lastPage);
      }
    }
    if (businessEntityPageData) {
      const page = businessEntityPageData;
      const total = Number(page.total) || 0;
      const returnedScope = page.scope ?? "all";
      setBusinessEntities((current) => ({
        channels: Array.isArray(page.channels)
          ? page.channels
          : current.channels ?? [],
        branches:
          returnedScope === "all" ||
          returnedScope === "channel" ||
          returnedScope === "branch"
            ? Array.isArray(page.branches)
              ? page.branches
              : []
            : current.branches ?? [],
        traders:
          returnedScope === "all" ||
          returnedScope === "channel" ||
          returnedScope === "branch"
            ? Array.isArray(page.traders)
              ? page.traders
              : []
            : current.traders ?? [],
        enterprises:
          returnedScope === "all" || returnedScope === "master"
            ? Array.isArray(page.enterprises)
              ? page.enterprises
              : []
            : current.enterprises ?? [],
        enterpriseTicketAccounts:
          returnedScope === "all" || returnedScope === "master"
            ? page.enterpriseTicketAccounts ?? {}
            : current.enterpriseTicketAccounts ?? {},
        enterpriseStatusSummary:
          returnedScope === "all" || returnedScope === "master"
            ? page.enterpriseStatusSummary ?? {}
            : current.enterpriseStatusSummary ?? {},
        ticketAccounts:
          returnedScope === "all" || returnedScope === "ticket"
            ? Array.isArray(page.ticketAccounts)
              ? page.ticketAccounts
              : []
            : current.ticketAccounts ?? [],
        settlementAccounts:
          returnedScope === "all" || returnedScope === "settlement"
            ? Array.isArray(page.settlementAccounts)
              ? page.settlementAccounts
              : []
            : current.settlementAccounts ?? [],
        activeManagementAccounts: [],
        events:
          returnedScope === "all" || returnedScope === "history"
            ? Array.isArray(page.events)
              ? page.events
              : []
            : current.events ?? [],
        relations:
          returnedScope === "all" ||
          returnedScope === "channel" ||
          returnedScope === "branch"
            ? Array.isArray(page.relations)
              ? page.relations
              : []
            : current.relations ?? [],
      }));
      setSubjectTotal(total);
      const settlementTotal = Number(page.settlementAccountsTotal) || 0;
      const ticketTotal = Number(page.ticketAccountsTotal) || 0;
      const historyTotal = Number(page.eventsTotal) || 0;
      setSettlementAccountTotal(settlementTotal);
      setTicketAccountTotal(ticketTotal);
      setEventTotal(historyTotal);
      if (returnedScope === "all" || returnedScope === "history") {
        setEventMessageCodes(
          Array.isArray(page.eventMessageCodes)
            ? page.eventMessageCodes.filter(Boolean)
            : [],
        );
      }
      const nextStats = {
        channelsCount: Number(page.channelsCount) || 0,
        branchesCount: Number(page.branchesCount) || 0,
        tradersCount: Number(page.tradersCount) || 0,
        activeSettlementAccountsCount:
          Number(page.activeSettlementAccountsCount) || 0,
      };
      setSubjectStats((prev) =>
        shallowEqualRecord(prev, nextStats) ? prev : nextStats,
      );
      const lastPage = Math.max(0, Math.ceil(total / subjectPageSize) - 1);
      if (subjectPage > lastPage) {
        setSubjectPage(lastPage);
      }
      const lastSettlementPage = Math.max(
        0,
        Math.ceil(settlementTotal / settlementAccountPageSize) - 1,
      );
      if (settlementAccountPage > lastSettlementPage) {
        setSettlementAccountPage(lastSettlementPage);
      }
      const lastTicketPage = Math.max(
        0,
        Math.ceil(ticketTotal / ticketAccountPageSize) - 1,
      );
      if (ticketAccountPage > lastTicketPage) {
        setTicketAccountPage(lastTicketPage);
      }
      const lastEventPage = Math.max(
        0,
        Math.ceil(historyTotal / eventPageSize) - 1,
      );
      if (eventPage > lastEventPage) {
        setEventPage(lastEventPage);
      }
    }
    if (responsePoliciesData) {
      setResponsePolicies(responsePoliciesData);
    }
    if (globalPolicyData) {
      setAutoRespond(Boolean(globalPolicyData.autoRespond));
    }
    if (Array.isArray(pendingApprovalsData)) {
      setPendingApprovals(pendingApprovalsData);
      setSidebarPendingApprovalCount(pendingApprovalsData.length);
    }
  }, [
    activePage,
    appliedMessageFilters,
    appliedFailureFilters,
    appliedEventFilters,
    appliedSettlementAccountFilters,
    appliedSubjectFilters,
    appliedTicketAccountFilters,
    eventPage,
    eventPageSize,
    failurePage,
    failurePageSize,
    messageCursorReq,
    messageExactCount,
    messageFocus,
    messagePage,
    messagePageSize,
    pushMessageReturnContext,
    settlementAccountPage,
    settlementAccountPageSize,
    subjectActiveTab,
    subjectPage,
    subjectPageSize,
    ticketAccountPage,
    ticketAccountPageSize,
    isPageActive,
  ]);

  const CORE_MESSAGE_PAGES = useMemo(
    () => ["messages", "exceptions", "subjects", "response-policies"],
    [],
  );

  const isCorePageActive =
    CORE_MESSAGE_PAGES.includes(activePage) ||
    (splitPage !== null && CORE_MESSAGE_PAGES.includes(splitPage));

  const loadMessages = useLoadFeedback(
    loadMessagesRaw,
    "/api/messages/page",
    reportLoadError,
    clearLoadError,
    CORE_MESSAGE_PAGES,
  );

  const loadDayEndRunsRaw = useCallback(async (signal) => {
    if (!dayEndBusinessDate) return;
    const requestId = ++dayEndRunsRequestId.current;
    const params = new URLSearchParams({
      page: String(dayEndPage),
      size: String(dayEndPageSize),
    });
    if (dayEndScope === "day") {
      params.set("businessDate", dayEndBusinessDate);
    }
    if (dayEndFilters.jobCode) params.set("jobCode", dayEndFilters.jobCode);
    if (dayEndFilters.runStatus) {
      params.set("runStatus", dayEndFilters.runStatus);
    }
    const keyword = String(dayEndFilters.keyword ?? "").trim();
    if (keyword) params.set("keyword", keyword);
    if (dayEndFilters.attention) params.set("attention", "true");
    const response = await fetch(`/api/day-end/runs/page?${params.toString()}`, {
      signal,
    });
    if (requestId !== dayEndRunsRequestId.current) return;
    if (!response.ok) {
      throw loadFailure("/api/day-end/runs/page", response.status);
    }
    const page = await response.json();
    if (requestId !== dayEndRunsRequestId.current) return;
    const total = Number(page.total) || 0;
    setDayEndRuns(Array.isArray(page.items) ? page.items : []);
    setDayEndTotal(total);
    const lastPage = Math.max(0, Math.ceil(total / dayEndPageSize) - 1);
    if (dayEndPage > lastPage) setDayEndPage(lastPage);
  }, [
    dayEndBusinessDate,
    dayEndFilters,
    dayEndPage,
    dayEndPageSize,
    dayEndScope,
  ]);

  const loadDayEndRuns = useLoadFeedback(
    loadDayEndRunsRaw,
    "/api/day-end/runs/page",
    reportLoadError,
    clearLoadError,
    "day-end",
  );

  const loadDayEndPipelineRaw = useCallback(async (signal) => {
    if (!dayEndBusinessDate) return;
    const requestId = ++dayEndPipelineRequestId.current;
    const requestedDate = dayEndBusinessDate;
    const params = new URLSearchParams({ businessDate: requestedDate });
    const response = await fetch(`/api/day-end/pipeline?${params.toString()}`, {
      signal,
    });
    if (requestId !== dayEndPipelineRequestId.current) return;
    if (!response.ok) {
      throw loadFailure("/api/day-end/pipeline", response.status);
    }
    const body = await response.json();
    if (requestId !== dayEndPipelineRequestId.current) return;
    if (body.businessDate && body.businessDate !== requestedDate) return;
    setDayEndPipeline(Array.isArray(body.jobs) ? body.jobs : []);
    setDayEndLastRefreshed(Date.now());
  }, [dayEndBusinessDate]);

  const loadDayEndPipeline = useLoadFeedback(
    loadDayEndPipelineRaw,
    "/api/day-end/pipeline",
    reportLoadError,
    clearLoadError,
    "day-end",
  );

  const loadDayEndDetail = useCallback(
    async (runId, { silent = false } = {}) => {
      const requestId = ++dayEndDetailRequestId.current;
      try {
        const response = await fetch(`/api/day-end/runs/${runId}`);
        if (requestId !== dayEndDetailRequestId.current) return;
        if (!response.ok) {
          if (!silent) showNotice("日终运行详情加载失败");
          return;
        }
        const detail = await response.json();
        if (requestId !== dayEndDetailRequestId.current) return;
        setDayEndDetail(detail);
      } catch (error) {
        if (!silent && requestId === dayEndDetailRequestId.current) {
          showNotice("日终运行详情加载失败，请检查网络连接");
        }
      }
    },
    [showNotice, tradeValidationMode],
  );

  const changeDayEndBusinessDate = (value) => {
    const next = value || businessDateInfo?.businessDate || "";
    dayEndDetailRequestId.current += 1;
    setDayEndBusinessDate(next);
    setDayEndPage(0);
    setDayEndSelectedJob("");
    setDayEndDetail(null);
    dayEndAutoSelectRef.current = false;
  };

  const shiftDayEndBusinessDate = (days) => {
    const date = new Date(`${dayEndBusinessDate}T00:00:00`);
    if (Number.isNaN(date.getTime())) return;
    date.setDate(date.getDate() + days);
    const offset = date.getTimezoneOffset() * 60_000;
    changeDayEndBusinessDate(
      new Date(date.getTime() - offset).toISOString().slice(0, 10),
    );
  };

  const selectDayEndJob = (job) => {
    setDayEndSelectedJob(job.code);
    if (job.run?.id) {
      loadDayEndDetail(job.run.id);
    } else {
      dayEndDetailRequestId.current += 1;
      setDayEndDetail(null);
    }
    setDayEndScope("day");
    setDayEndFilters({
      ...EMPTY_DAY_END_FILTERS,
      jobCode: job.code,
    });
    setDayEndPage(0);
  };

  const selectDayEndRun = (run) => {
    if (run.businessDate && run.businessDate !== dayEndBusinessDate) {
      dayEndAutoSelectRef.current = true;
      setDayEndBusinessDate(run.businessDate);
    }
    setDayEndSelectedJob(run.jobCode);
    loadDayEndDetail(run.id);
    const workspace = document.getElementById("day-end-workspace");
    if (workspace) workspace.scrollIntoView({ behavior: "smooth", block: "start" });
  };

  const triggerDayEnd = async ({ jobCodes, reason }) => {
    if (dayEndActionBusyRef.current) return;
    setDayEndTriggerOpen(false);
    if (!businessDateInfo?.businessDate || !dayEndBusinessDate) {
      showNotice("票交所业务日期尚未加载，请稍后重试");
      return;
    }
    dayEndActionBusyRef.current = true;
    setDayEndExecuting(true);
    setDayEndLoading(true);
    clearNotice();
    try {
      const response = await fetch("/api/day-end/runs", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          businessDate: dayEndBusinessDate,
          jobCodes,
          reason,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "日终任务触发失败");
      }
      const runs = Array.isArray(body) ? body : [];
      const failedRuns = runs.filter(
        (run) =>
          run.failedCount > 0 ||
          run.runStatus === "FAILED" ||
          run.runStatus === "PARTIAL_FAILED",
      );
      if (runs.length > 0 && failedRuns.length === 0) {
        unlockAchievement("day-end-commander", {
          context: `业务日 ${dayEndBusinessDate} · ${runs.length} 个任务全成功`,
        });
      }
      showNotice(
        failedRuns.length > 0
          ? `日终任务执行完成：${runs.length} 个任务，${failedRuns.length} 个任务存在失败明细`
          : `日终任务执行完成：${runs.length} 个任务全部成功`,
      );
      await Promise.all([loadDayEndRuns(), loadDayEndPipeline()]);
      const latestBusinessDate = await loadBusinessDateInfo();
      const dateAdvanced = Boolean(
        latestBusinessDate?.businessDate &&
          latestBusinessDate.businessDate !== dayEndBusinessDate,
      );
      if (dateAdvanced) {
        markBusinessDateAdvanced(latestBusinessDate.businessDate);
        changeDayEndBusinessDate(latestBusinessDate.businessDate);
        setFileGenerate((current) => ({
          ...current,
          businessDate: latestBusinessDate.businessDate,
        }));
      } else {
        const focus = failedRuns[0] ?? runs[0];
        if (focus) {
          setDayEndSelectedJob(focus.jobCode);
          await loadDayEndDetail(focus.id);
        }
      }
    } catch (error) {
      showNotice(error.message);
    } finally {
      dayEndActionBusyRef.current = false;
      setDayEndExecuting(false);
      setDayEndLoading(false);
    }
  };

  const openBusinessDateDialog = () => {
    if (!businessDateInfo?.businessDate) {
      showNotice("票交所业务日期尚未加载，请稍后重试");
      return;
    }
    setBusinessDateDialogOpen(true);
  };

  const closeBusinessDateDialog = () => {
    if (businessDateAdjusting) return;
    setBusinessDateDialogOpen(false);
  };

  const confirmBusinessDateAdjustment = async (values) => {
    if (businessDateAdjusting) return;
    const targetDate = String(values?.businessDate ?? "").trim();
    const systemStatus = String(values?.systemStatus ?? "").trim();
    const reason = String(values?.reason ?? "").trim();
    if (!targetDate || !systemStatus || !reason) {
      showNotice("业务日期、营业状态和调整原因不能为空");
      return;
    }
    setBusinessDateAdjusting(true);
    clearNotice();
    try {
      const response = await fetch("/api/system/business-date/adjust", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          businessDate: targetDate,
          systemStatus,
          reason,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "业务日期调整失败");
      }
      if (body.businessDate) {
        setBusinessDateInfo(body.businessDate);
      }
      if (body.changed) {
        unlockAchievement("time-traveler", {
          context: `${body.fromDate} → ${body.toDate}（${body.toStatus ?? "SS00"}）`,
        });
        if (body.toDate && body.fromDate && body.toDate > body.fromDate) {
          markBusinessDateAdvanced(body.toDate);
        }
      }
      const adjustedDate = body.toDate ?? body.businessDate?.businessDate;
      if (adjustedDate) {
        changeDayEndBusinessDate(adjustedDate);
        setFileGenerate((currentValue) => ({
          ...currentValue,
          businessDate: adjustedDate,
        }));
      }
      const fromStatusLabel =
        SYSTEM_STATUS_LABELS[body.fromStatus] ?? body.fromStatus ?? "-";
      const toStatusLabel =
        SYSTEM_STATUS_LABELS[body.toStatus] ?? body.toStatus ?? "-";
      showNotice(
        body.changed
          ? `已调整：${body.fromDate} ${fromStatusLabel} → ${body.toDate} ${toStatusLabel}，CCM.004.002 通知 ${
              body.notificationCount ?? 0
            } 条`
          : "业务日期和营业状态未变化，未下发报文",
      );
      setBusinessDateDialogOpen(false);
      await loadBusinessDateInfo();
    } catch (error) {
      showNotice(error.message);
    } finally {
      setBusinessDateAdjusting(false);
    }
  };

  useEffect(() => {
    const now = new Date();
    const hour = now.getHours();
    if (hour >= 23 || hour < 5) {
      unlockAchievement("night-owl", {
        context: `${now.toLocaleTimeString("zh-CN", { hour: "2-digit", minute: "2-digit", hour12: false })} 深夜联调`,
      });
    }
  }, []);

  useEffect(() => {
    if (!isPageActive("day-end")) {
      dayEndAutoSelectRef.current = false;
      return;
    }
    if (linkedDayEndRun || dayEndAutoSelectRef.current || dayEndPipeline.length === 0) return;
    const preferred =
      dayEndPipeline.find((job) => job.run?.failedCount > 0) ??
      dayEndPipeline.find((job) => job.run && job.run.totalCount > 0) ??
      dayEndPipeline.find((job) => job.run) ??
      dayEndPipeline[0];
    dayEndAutoSelectRef.current = true;
    setDayEndSelectedJob(preferred.code);
    if (preferred.run?.id) {
      loadDayEndDetail(preferred.run.id);
    } else {
      setDayEndDetail(null);
    }
  }, [isPageActive, dayEndPipeline, linkedDayEndRun]);

  useEffect(() => {
    if (!linkedDayEndRun) return undefined;
    const controller = new AbortController();
    dayEndAutoSelectRef.current = true;
    setDayEndDetail(null);
    fetch(`/api/day-end/runs/${linkedDayEndRun}`, { signal: controller.signal })
      .then((response) => {
        if (!response.ok) throw new Error("日终运行详情加载失败");
        return response.json();
      })
      .then((detail) => {
        if (controller.signal.aborted) return;
        setDayEndBusinessDate(detail.run.businessDate);
        setDayEndSelectedJob(detail.run.jobCode);
        setDayEndDetail(detail);
        setDayEndPage(0);
        setDayEndScope("day");
        setDayEndFilters({ ...EMPTY_DAY_END_FILTERS, jobCode: detail.run.jobCode });
      })
      .catch((error) => {
        if (!controller.signal.aborted) showNotice(error.message, { pageId: "day-end" });
      });
    return () => controller.abort();
  }, [linkedDayEndRun]);

  useEffect(() => {
    if (!linkedDownlink) return;
    closeDownlinkDetail();
    loadDownlinkDetail(linkedDownlink);
  }, [closeDownlinkDetail, linkedDownlink, loadDownlinkDetail]);

  useEffect(() => {
    if (!isPageActive("day-end") || !autoRefresh) return undefined;
    const run = dayEndDetail?.run;
    if (!run || (run.runStatus !== "RUNNING" && run.runStatus !== "CREATED")) {
      return undefined;
    }
    return startGuardedPoll(
      () => loadDayEndDetail(run.id, { silent: true }),
      3000,
    );
  }, [
    isPageActive,
    autoRefresh,
    dayEndDetail?.run?.id,
    dayEndDetail?.run?.runStatus,
    loadDayEndDetail,
  ]);

  const retryDayEndRun = async (run) => {
    if (dayEndActionBusyRef.current) return;
    const values = await askForm({
      title: "日终重跑",
      message: `为运行 #${run.id} 创建重跑运行，失败明细会重新处理，历史运行与检查点保留。`,
      fields: [
        {
          name: "reason",
          label: "重跑原因",
          defaultValue: "失败明细人工重跑",
        },
      ],
      confirmLabel: "确认重跑",
    });
    if (!values || dayEndActionBusyRef.current) return;
    const reason = values.reason.trim();
    if (!reason) return;
    dayEndActionBusyRef.current = true;
    setDayEndLoading(true);
    clearNotice();
    try {
      const params = new URLSearchParams({ reason: reason.trim() });
      const response = await fetch(
        `/api/day-end/runs/${run.id}/retry?${params.toString()}`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "日终重跑失败");
      }
      showNotice(`已创建重跑运行 #${body.id}，运行状态 ${body.runStatus}`);
      await Promise.all([loadDayEndRuns(), loadDayEndPipeline()]);
      setDayEndSelectedJob(body.jobCode);
      await loadDayEndDetail(body.id);
    } catch (error) {
      showNotice(error.message);
    } finally {
      dayEndActionBusyRef.current = false;
      setDayEndLoading(false);
    }
  };

  const cancelDayEndRun = async (run) => {
    if (dayEndActionBusyRef.current) return;
    const confirmed = await askConfirm({
      title: "取消日终运行",
      message: `确认取消日终运行 #${run.id} 的剩余对象？已完成检查点保留，未开始的对象不再处理。`,
      confirmLabel: "确认取消",
      danger: true,
    });
    if (!confirmed || dayEndActionBusyRef.current) return;
    dayEndActionBusyRef.current = true;
    setDayEndLoading(true);
    clearNotice();
    try {
      const response = await fetch(`/api/day-end/runs/${run.id}/cancel`, {
        method: "POST",
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "取消日终运行失败");
      }
      showNotice(`日终运行 #${run.id} 已请求取消`);
      await Promise.all([
        loadDayEndRuns(),
        loadDayEndPipeline(),
        loadDayEndDetail(run.id),
      ]);
    } catch (error) {
      showNotice(error.message);
    } finally {
      dayEndActionBusyRef.current = false;
      setDayEndLoading(false);
    }
  };

  const loadDetail = useCallback(async (id, { silent = false } = {}) => {
    const requestId = ++detailRequestId.current;
    if (!id) {
      setDetail(null);
      setConversation([]);
      setDetailLoading(false);
      return;
    }
    if (!silent) {
      setDetailLoading(true);
    }
    try {
      const [detailResponse, conversationResponse] = await Promise.all([
        fetch(`/api/messages/${id}`),
        fetch(`/api/messages/${id}/conversation`),
      ]);
      if (requestId !== detailRequestId.current) return;
      if (detailResponse.ok) {
        setDetail(await detailResponse.json());
      } else if (!silent) {
        setDetail(null);
      }
      if (conversationResponse.ok) {
        setConversation(await conversationResponse.json());
      } else if (!silent) {
        setConversation([]);
      }
    } catch {
      if (requestId === detailRequestId.current && !silent) {
        setDetail(null);
        setConversation([]);
      }
    } finally {
      if (requestId === detailRequestId.current && !silent) {
        setDetailLoading(false);
      }
    }
  }, []);

  const loadBillConversation = useCallback(async (billId, options = {}) => {
    const requestId = ++billConversationRequestId.current;
    if (!billId) {
      setBillConversation([]);
      setBillConversationLoading(false);
      return;
    }
    if (!options.silent) {
      setBillConversationLoading(true);
    }
    try {
      const response = await fetch(`/api/bills/${billId}/conversation`);
      if (requestId !== billConversationRequestId.current) return;
      setBillConversation(response.ok ? await response.json() : []);
    } catch (error) {
      if (requestId === billConversationRequestId.current && !options.silent) {
        setBillConversation([]);
      }
    } finally {
      if (requestId === billConversationRequestId.current) {
        setBillConversationLoading(false);
      }
    }
  }, []);

  const loadBillMessageDrawerDetail = useCallback(async (messageId) => {
    const requestId = ++billMessageDrawerRequestId.current;
    if (!messageId) {
      setBillMessageDrawerDetail(null);
      setBillMessageDrawerError(null);
      setBillMessageDrawerLoading(false);
      return;
    }
    setBillMessageDrawerLoading(true);
    setBillMessageDrawerError(null);
    try {
      const response = await fetch(`/api/messages/${messageId}`);
      if (!response.ok) {
        throw new Error("报文详情加载失败");
      }
      const body = await response.json();
      if (requestId !== billMessageDrawerRequestId.current) return;
      setBillMessageDrawerDetail(body);
    } catch (error) {
      if (requestId !== billMessageDrawerRequestId.current) return;
      setBillMessageDrawerDetail(null);
      setBillMessageDrawerError(error.message);
    } finally {
      if (requestId === billMessageDrawerRequestId.current) {
        setBillMessageDrawerLoading(false);
      }
    }
  }, []);

  dayEndRefreshRef.current = () =>
    Promise.all([loadDayEndPipeline(), loadDayEndRuns()]);

  const loadFailureAttempts = useCallback(async (failureId) => {
    const requestId = ++failureAttemptsRequestId.current;
    if (failureId === null || failureId === undefined) {
      setSelectedFailureAttempts([]);
      setSelectedFailureAttemptsLoading(false);
      return;
    }
    setSelectedFailureAttemptsLoading(true);
    try {
      const response = await fetch(`/api/protocol-failures/${failureId}/attempts`);
      if (!response.ok) {
        if (requestId === failureAttemptsRequestId.current) {
          setSelectedFailureAttempts([]);
        }
        return;
      }
      const attempts = await response.json();
      if (requestId === failureAttemptsRequestId.current) {
        setSelectedFailureAttempts(Array.isArray(attempts) ? attempts : []);
      }
    } catch {
      if (requestId === failureAttemptsRequestId.current) {
        setSelectedFailureAttempts([]);
      }
    } finally {
      if (requestId === failureAttemptsRequestId.current) {
        setSelectedFailureAttemptsLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    setSelectedFailureAttempts([]);
    loadFailureAttempts(selectedFailureId);
  }, [loadFailureAttempts, selectedFailureId]);

  const reprocessProtocolFailure = async (failureId) => {
    setReprocessLoadingId(failureId);
    clearNotice();
    try {
      const response = await fetch(
        `/api/protocol-failures/${failureId}/reprocess`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "异常报文补收失败");
      }
      const resultCode = body.attempt?.resultCode ?? body.status;
      if (body.status === "REPROCESSED") {
        unlockAchievement("exception-hunter");
      }
      showNotice(
        body.status === "REPROCESSED"
          ? `补收成功：${body.resultMessage ?? body.status}`
          : body.status === "ALREADY_PROCESSED"
            ? `已处理：${body.resultMessage ?? body.status}`
            : `补收未完成：${resultCode} ${body.resultMessage ?? ""}`,
      );
      if (body.messageInstanceId) {
        setSelectedId(body.messageInstanceId);
      }
      setSelectedFailureSnapshot((current) => {
        if (!current || current.id !== failureId) return current;
        return {
          ...current,
          resolutionStatus: body.status ?? current.resolutionStatus,
          reprocessedMessageId:
            body.messageInstanceId ?? current.reprocessedMessageId,
        };
      });
      await loadMessages();
      if (selectedFailureId === failureId) {
        await loadFailureAttempts(failureId);
      }
    } catch (error) {
      showNotice(error.message);
    } finally {
      setReprocessLoadingId(null);
    }
  };

  const copyXml = async (xml, successLabel = "原始 XML 已复制") => {
    if (!xml) return;
    const ok = await copyTextSafe(xml);
    showNotice(ok ? successLabel : "复制失败，请手动选择内容");
  };

  const downloadXml = (xml, fileName) => {
    if (!xml) return;
    const url = URL.createObjectURL(
      new Blob([xml], { type: "application/xml;charset=utf-8" }),
    );
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = fileName;
    anchor.click();
    URL.revokeObjectURL(url);
  };

  useEffect(() => {
    let cancelled = false;
    fetch("/api/system/environment")
      .then((response) => (response.ok ? response.json() : null))
      .then((data) => {
        if (!cancelled && data?.environmentName) {
          setEnvironmentName(data.environmentName);
        }
      })
      .catch(() => {
        // 环境标识读取失败不影响页面使用，保留默认 DEV。
      });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    let cancelled = false;
    fetch("/api/system/database")
      .then((response) => (response.ok ? response.json() : null))
      .then((data) => {
        if (!cancelled && data) {
          setDatabaseInfo(data);
        }
      })
      .catch(() => {
        // 数据库诊断失败不影响页面使用，左下角显示“数据库连接中”。
      });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    loadBusinessDateInfo();
    return startGuardedPoll(
      (signal) => loadBusinessDateInfo(signal),
      30_000,
      { shouldRun: () => autoRefreshRef.current },
    );
  }, [loadBusinessDateInfo]);

  // 切页时清理上一个页面残留的加载错误条，避免切页后错报旧页面错误。
  useEffect(() => {
    setLoadError(null);
  }, [activePage]);

  // 使用后端聚合接口 /api/system/sidebar-summary，一次请求同时更新侧栏 4 项红标与成就报文总量，
  // 并通过 shallowEqualRecord 跳过无变化时的无效重渲染。
  const refreshSidebarBadgesSilently = useCallback(async (signal) => {
    const requestId = ++sidebarBadgeRequestId.current;
    const current = activePageRef.current;
    const splitCurrent = splitPageRef.current;
    const pageShown = (id) => current === id || splitCurrent === id;
    try {
      const response = await fetch("/api/system/sidebar-summary", { signal });
      if (!response.ok) return;
      const summary = await response.json();
      if (!summary || requestId !== sidebarBadgeRequestId.current) return;

      if (!pageShown("downlinks") && summary.downlinkStatusCounts) {
        const nextDl = Object.fromEntries(
          Object.entries(summary.downlinkStatusCounts).map(([k, v]) => [
            k,
            Number(v) || 0,
          ]),
        );
        setDownlinkStatusCounts((prev) =>
          shallowEqualRecord(prev, nextDl) ? prev : nextDl,
        );
      }

      if (!pageShown("exceptions") && summary.failureSummary) {
        const fs = summary.failureSummary;
        const nextFail = {
          total: Number(fs.total) || 0,
          unresolved: Number(fs.unresolved) || 0,
          header: Number(fs.header) || 0,
          xsd: Number(fs.xsd) || 0,
          xml: Number(fs.xml) || 0,
          protocol: Number(fs.protocol) || 0,
          system: Number(fs.system) || 0,
        };
        setFailureSummary((prev) =>
          shallowEqualRecord(prev, nextFail) ? prev : nextFail,
        );
      }

      if (!pageShown("response-policies")) {
        const nextPending = Number(summary.pendingApprovalCount) || 0;
        setSidebarPendingApprovalCount((prev) =>
          prev === nextPending ? prev : nextPending,
        );
      }

      if (summary.chaosOverview) {
        const nextChaos = summary.chaosOverview;
        setChaosOverview((prev) =>
          shallowEqualRecord(prev, nextChaos) ? prev : nextChaos,
        );
      }

      if (
        summary.messageTotal !== null &&
        summary.messageTotal !== undefined
      ) {
        emitAppEvent(APP_EVENTS.MESSAGE_TOTAL_SYNC, Number(summary.messageTotal) || 0);
      }
    } catch {
      // 侧栏红标静默刷新失败或中止不打扰当前页面。
    }
  }, []);

  // 启动时同步一次关键仿真开关与侧栏红标，后台低频静默刷新，避免把无关接口失败误报到当前页。
  useEffect(() => {
    loadParameterConfig();
    refreshSidebarBadgesSilently();
    return startGuardedPoll(
      (signal) => refreshSidebarBadgesSilently(signal),
      10_000,
      { shouldRun: () => autoRefreshRef.current },
    );
  }, [loadParameterConfig, refreshSidebarBadgesSilently]);

  useEffect(() => {
    const businessDate = businessDateInfo?.businessDate;
    if (!businessDate) return;
    const previous = lastKnownBusinessDateRef.current;
    if (!businessDateInitializedRef.current) {
      businessDateInitializedRef.current = true;
      if (!linkedDayEndRun) setDayEndBusinessDate(businessDate);
      // 文件页默认看当前业务日；带 businessDate 的深链接优先。
      setFileBusinessDate((current) => current || linkedFileDate || businessDate);
    } else if (previous && previous !== businessDate) {
      // 日终页允许查看历史运行；只有仍跟随上一业务日时才自动前进并清理旧详情。
      if (dayEndBusinessDate === previous) {
        dayEndDetailRequestId.current += 1;
        setDayEndBusinessDate(businessDate);
        setDayEndPage(0);
        setDayEndSelectedJob("");
        setDayEndDetail(null);
        dayEndAutoSelectRef.current = false;
      }
      // 文件页只在仍跟随上一业务日时前进，手工查看历史日期时保持不变。
      resetDetailsOnBusinessDateChange(previous, businessDate);
    }
    lastKnownBusinessDateRef.current = businessDate;
  }, [
    businessDateInfo,
    dayEndBusinessDate,
    linkedDayEndRun,
    linkedFileDate,
    resetDetailsOnBusinessDateChange,
    setFileBusinessDate,
  ]);

  useEffect(() => {
    if (!initialCoreLoadedRef.current || isCorePageActive) {
      loadMessages();
    }
  }, [isCorePageActive, activePage, splitPage, loadMessages]);

  useEffect(() => {
    if (filtersEqual(messageFilters, appliedMessageFilters)) return undefined;
    const timer = window.setTimeout(() => {
      setAppliedMessageFilters({ ...messageFilters });
      setMessageCursorReq({ cursorId: null, cursorDirection: "" });
      setMessageExactCount(false);
      setPendingNewMessagesCount(0);
      setMessagePage(0);
    }, 350);
    return () => window.clearTimeout(timer);
  }, [messageFilters, appliedMessageFilters]);

  useEffect(() => {
    if (filtersEqual(billFilters, appliedBillFilters)) return undefined;
    const timer = window.setTimeout(() => {
      setAppliedBillFilters({ ...billFilters });
      setBillCursorReq({
        cursorId: null,
        cursorCreatedAt: null,
        cursorDirection: "",
      });
      setBillExactCount(false);
      setPendingNewBillsCount(0);
      setBillPage(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [billFilters, appliedBillFilters]);

  useEffect(() => {
    if (filtersEqual(subjectFilters, appliedSubjectFilters)) return undefined;
    const timer = window.setTimeout(() => {
      setAppliedSubjectFilters({ ...subjectFilters });
      setSubjectPage(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [subjectFilters, appliedSubjectFilters]);

  useEffect(() => {
    if (filtersEqual(settlementAccountFilters, appliedSettlementAccountFilters)) {
      return undefined;
    }
    const timer = window.setTimeout(() => {
      setAppliedSettlementAccountFilters({ ...settlementAccountFilters });
      setSettlementAccountPage(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [settlementAccountFilters, appliedSettlementAccountFilters]);

  useEffect(() => {
    if (filtersEqual(ticketAccountFilters, appliedTicketAccountFilters)) {
      return undefined;
    }
    const timer = window.setTimeout(() => {
      setAppliedTicketAccountFilters({ ...ticketAccountFilters });
      setTicketAccountPage(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [ticketAccountFilters, appliedTicketAccountFilters]);

  useEffect(() => {
    if (filtersEqual(eventFilters, appliedEventFilters)) return undefined;
    const timer = window.setTimeout(() => {
      setAppliedEventFilters({ ...eventFilters });
      setEventPage(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [eventFilters, appliedEventFilters]);

  useEffect(() => {
    if (filtersEqual(failureFilters, appliedFailureFilters)) return undefined;
    const timer = window.setTimeout(() => {
      setAppliedFailureFilters({ ...failureFilters });
      setFailurePage(0);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [failureFilters, appliedFailureFilters]);

  useEffect(() => {
    const handleHashChange = () => {
      const hash = window.location.hash;
      const pageId = hash.slice(1).split("?")[0];
      const hasQuery = hash.includes("?");
      const nextPageId = PAGE_DEFINITIONS.some((page) => page.id === pageId)
        ? pageId
        : "messages";
      const pendingReturn = billReturnRef.current;
      const pendingMessageReturn = messageReturnRef.current;
      setActiveHash(hash);
      clearNotice();
      // 若开启双屏且用户点了与右屏相同的侧栏入口，自动把原左屏切到右屏，防止左右同页冲突
      if (splitPageRef.current && nextPageId === splitPageRef.current) {
        const prevLeft = activePageRef.current;
        if (prevLeft && prevLeft !== nextPageId) {
          setSplitPage(prevLeft);
          writeStoredRightPage(prevLeft);
        } else {
          setSplitPage(null);
        }
      }
      setActivePage(nextPageId);
      if (pendingReturn) {
        // 仅在真正返回来源页（无新的查询参数，或与原 hash 一致）时还原滚动和高亮；
        // 若从票据查询前向跳转到带新筛选参数的来源页（如「全部报文 →」），则丢弃旧返回上下文。
        const isReturning =
          nextPageId === pendingReturn.pageId &&
          (!hasQuery || hash === pendingReturn.hash);
        if (isReturning) {
          billReturnRef.current = null;
          setBillReturn(null);
          billReturnRouteResetRef.current = true;
          setBillReturnRestore({ ...pendingReturn, token: Date.now() });
          setBillReturnHighlight(
            pendingReturn.rowKey
              ? {
                  pageId: pendingReturn.pageId,
                  rowKey: pendingReturn.rowKey,
                  token: Date.now(),
                }
              : null,
          );
        } else if (nextPageId !== "bills") {
          billReturnRef.current = null;
          setBillReturn(null);
          setBillReturnHighlight(null);
        }
      }
      if (pendingMessageReturn) {
        if (pendingMessageReturn.inPage) {
          if (nextPageId !== "messages") {
            messageReturnRef.current = null;
            setMessageReturn(null);
            setMessageReturnHighlight(null);
          }
        } else {
          const isReturning =
            nextPageId === pendingMessageReturn.pageId &&
            (!hasQuery || hash === pendingMessageReturn.hash);
          if (isReturning) {
            messageReturnRef.current = null;
            setMessageReturn(null);
            messageReturnRouteResetRef.current = true;
            setMessageReturnRestore({
              ...pendingMessageReturn,
              token: Date.now(),
            });
            setMessageReturnHighlight(
              pendingMessageReturn.rowKey
                ? {
                    pageId: pendingMessageReturn.pageId,
                    rowKey: pendingMessageReturn.rowKey,
                    token: Date.now(),
                  }
                : null,
            );
          } else if (nextPageId !== "messages") {
            messageReturnRef.current = null;
            setMessageReturn(null);
            setMessageReturnHighlight(null);
          }
        }
      }
    };
    window.addEventListener("hashchange", handleHashChange);
    return () => window.removeEventListener("hashchange", handleHashChange);
  }, []);

  /**
   * 全局搜索跳转：hash 负责切页和带入筛选参数，searchGuide 负责跳转后的定位高亮。
   * 同时乐观更新 activePage/activeHash，避免引导层在 hashchange 之前被页面不一致清掉。
   */
  const navigateFromSearch = (entry) => {
    if (!entry) return;
    const targetHash = entry.hash || entry.pageId || "";
    const targetPageId = entry.pageId || targetHash.split("?")[0];
    if (
      targetPageId &&
      PAGE_DEFINITIONS.some((page) => page.id === targetPageId)
    ) {
      setActivePage(targetPageId);
    }
    if (targetHash) {
      const normalized = `#${targetHash}`;
      if (window.location.hash !== normalized) {
        window.location.hash = targetHash;
      }
      setActiveHash(normalized);
    }
    if (entry.guide) {
      setSearchGuide({
        token: Date.now(),
        pageId: targetPageId || activePage,
        label: entry.label,
        path: entry.path,
        hint: entry.guide.hint,
        target: entry.guide.target,
      });
    } else {
      setSearchGuide(null);
    }
  };

  useEffect(() => {
    if (searchGuide && searchGuide.pageId !== activePage) {
      setSearchGuide(null);
    }
  }, [activePage, searchGuide]);

  /**
   * 支持搜索结果直接带入筛选参数，例如
   * `#messages?packageNo=…`、`#messages?messageId=…`、`#bills?packageNo=…`。
   */
  useEffect(() => {
    if (billReturnRouteResetRef.current || messageReturnRouteResetRef.current) {
      return;
    }
    const queryIndex = activeHash.indexOf("?");
    if (queryIndex < 0) return;
    const params = new URLSearchParams(activeHash.slice(queryIndex + 1));
    if (activePage === "messages") {
      const packageNo = params.get("packageNo") ?? "";
      const messageId = params.get("messageId") ?? "";
      const messageCode = params.get("messageCode") ?? "";
      const subrangeStart = subrangeQueryValue(params.get("subrangeStart") ?? "");
      const subrangeEnd = subrangeQueryValue(params.get("subrangeEnd") ?? "");
      if (
        !packageNo &&
        !messageId &&
        !messageCode &&
        !subrangeStart &&
        !subrangeEnd
      ) {
        return;
      }
      const next = {
        ...EMPTY_MESSAGE_FILTERS,
        packageNo,
        messageId,
        messageCode,
        subrangeStart,
        subrangeEnd,
      };
      setMessageFilters(next);
      setAppliedMessageFilters(next);
      setMessagePage(0);
    } else if (activePage === "bills") {
      const packageNo = params.get("packageNo") ?? "";
      const subrangeStart = subrangeQueryValue(params.get("subrangeStart") ?? "");
      const subrangeEnd = subrangeQueryValue(params.get("subrangeEnd") ?? "");
      if (!packageNo && !subrangeStart && !subrangeEnd) return;
      const next = {
        ...EMPTY_BILL_FILTERS,
        packageNo,
        subrangeStart,
        subrangeEnd,
      };
      setBillFilters(next);
      setAppliedBillFilters(next);
      setBillPage(0);
    } else if (activePage === "exceptions") {
      const messageId = params.get("messageId") ?? "";
      const packageNo = params.get("packageNo") ?? "";
      if (!messageId && !packageNo) return;
      const next = {
        ...EMPTY_FAILURE_FILTERS,
        messageId,
        packageNo,
      };
      setFailureFilters(next);
      setAppliedFailureFilters(next);
      setFailurePage(0);
    } else if (activePage === "downlinks") {
      const packageNo = params.get("packageNo") ?? "";
      const sendStatus = params.get("sendStatus") ?? "";
      const messageCode = params.get("messageCode") ?? "";
      const messageId = params.get("messageId") ?? "";
      if (!packageNo && !sendStatus && !messageCode && !messageId) return;
      const next = {
        ...EMPTY_DOWNLINK_FILTERS,
        packageNo,
        sendStatus,
        messageCode,
        messageId,
      };
      setDownlinkFilters(next);
      setAppliedDownlinkFilters(next);
      setDownlinkPage(0);
    } else if (activePage === "cancellations") {
      const packageNo = params.get("packageNo") ?? "";
      if (!packageNo) return;
      const next = { ...EMPTY_CANCELLATION_FILTERS, packageNo };
      setCancellationFilters(next);
      setAppliedCancellationFilters(next);
      setCancellationPage(0);
    } else if (activePage === "subjects") {
      const tab = params.get("tab") ?? "";
      if (
        ["master", "ticket", "settlement", "channel", "branch", "history"].includes(
          tab,
        )
      ) {
        setSubjectActiveTab(tab);
      }
    } else if (activePage === "trade-info") {
      const packageNo = params.get("packageNo") ?? "";
      const subrangeStart = params.get("subrangeStart") ?? "";
      const subrangeEnd = params.get("subrangeEnd") ?? "";
      const documentNo = params.get("documentNo") ?? "";
      const company = params.get("company") ?? "";
      if (!packageNo && !subrangeStart && !subrangeEnd && !documentNo && !company) return;
      const next = {
        ...EMPTY_TRADE_INFO_FILTERS,
        packageNo,
        subrangeStart,
        subrangeEnd,
        documentNo,
        company,
      };
      setTradeInfoFilters(next);
      setAppliedTradeInfoFilters(next);
      setTradeInfoPage(0);
    }
  }, [activeHash, activePage]);

  useEffect(() => {
    setNotices((prev) => {
      const next = prev.filter(
        (item) =>
          item.pageId === null ||
          item.pageId === activePage ||
          (splitPage !== null && item.pageId === splitPage),
      );
      return next.length === prev.length ? prev : next;
    });
  }, [activePage, splitPage]);

  const selectedIdRef = useRef(selectedId);
  useEffect(() => {
    selectedIdRef.current = selectedId;
  }, [selectedId]);

  const coreDomainWatermarkRef = useRef(null);
  const secondaryCoreWatermarkRef = useRef(null);
  const tradeDomainWatermarkRef = useRef(null);
  const rediscountDomainWatermarkRef = useRef(null);
  const dayEndDomainWatermarkRef = useRef(null);
  const responsePolicyDvpWatermarkRef = useRef(null);

  useEffect(() => {
    if (!autoRefresh || !isCorePageActive) {
      return undefined;
    }
    const messagesActive = isPageActive("messages");
    const otherCoreDomain =
      CORE_MESSAGE_PAGES.find((pageId) => pageId !== "messages" && isPageActive(pageId)) ??
      null;
    const probeDomain = messagesActive
      ? "messages"
      : otherCoreDomain ?? activePage;
    coreDomainWatermarkRef.current = null;
    secondaryCoreWatermarkRef.current = null;
    return startGuardedPoll(async (signal) => {
      let messagesChanged = false;
      let secondaryChanged = false;
      if (messagesActive) {
        // 零 DB 负载水位线探针：仅当服务端 feedVersion 发生真实变化时才拉取列表，空闲期 DB QPS = 0。
        try {
          const wmRes = await fetch("/api/messages/watermark", { signal });
          if (wmRes.ok) {
            const wm = await wmRes.json();
            const nextVersion = Number(wm?.version);
            if (
              !Number.isFinite(nextVersion) ||
              lastMessageFeedVersionRef.current === null ||
              nextVersion !== lastMessageFeedVersionRef.current
            ) {
              const viewingLiveTail =
                messagePageRef.current === 0 &&
                !messagePagingMetaRef.current?.anchorMode &&
                !String(appliedMessageFiltersRef.current?.timeTo ?? "").trim();
              if (!viewingLiveTail) {
                const delta = Math.max(
                  1,
                  (Number(wm?.total) || 0) - dashboardTotalRef.current,
                );
                setPendingNewMessagesCount(delta);
              } else {
                messagesChanged = true;
              }
            }
          }
        } catch {
          // 探针异常或被取消时静默跳过本轮，避免打断当前浏览。
        }
        // 双屏同时打开「报文查询 + 异常/主体/应答策略」时，同步探测另一核心域水位线
        if (otherCoreDomain) {
          secondaryChanged = await probeDomainChanged(
            otherCoreDomain,
            secondaryCoreWatermarkRef,
            signal,
          );
        }
        if (!messagesChanged && !secondaryChanged) {
          return;
        }
      } else {
        const changed = await probeDomainChanged(
          probeDomain,
          coreDomainWatermarkRef,
          signal,
        );
        if (!changed) {
          return;
        }
      }
      await Promise.all([
        loadMessages(signal),
        messagesActive && messagesChanged && selectedIdRef.current
          ? loadDetail(selectedIdRef.current, { silent: true })
          : Promise.resolve(),
      ]);
    }, 2000);
  }, [
    CORE_MESSAGE_PAGES,
    activePage,
    autoRefresh,
    isCorePageActive,
    isPageActive,
    loadDetail,
    loadMessages,
  ]);

  useEffect(() => {
    if (!isPageActive("bills")) {
      skipNextBillFetchRef.current = false;
      return undefined;
    }
    if (skipNextBillFetchRef.current) {
      skipNextBillFetchRef.current = false;
    } else {
      loadBills();
    }
    if (!autoRefresh) return undefined;
    return startGuardedPoll(async (signal) => {
      // 零 DB 负载水位线探针：仅当服务端 feedVersion 发生真实变化时才拉取列表，空闲期 DB QPS = 0。
      try {
        const wmRes = await fetch("/api/bills/watermark", { signal });
        if (wmRes.ok) {
          const wm = await wmRes.json();
          const nextVersion = Number(wm?.version);
          if (
            Number.isFinite(nextVersion) &&
            lastBillFeedVersionRef.current !== null &&
            nextVersion === lastBillFeedVersionRef.current
          ) {
            return;
          }
          const viewingLiveTail =
            billPageRef.current === 0 &&
            !billPagingMetaRef.current?.anchorMode;
          if (!viewingLiveTail) {
            const delta = Math.max(
              1,
              (Number(wm?.total) || 0) - billSummaryTotalRef.current,
            );
            setPendingNewBillsCount(delta);
            return;
          }
        }
      } catch {
        return;
      }
      await loadBills(signal);
    }, 2000);
  }, [isPageActive, autoRefresh, loadBills]);

  useEffect(() => {
    const tradeOn = isPageActive("trade-transfer");
    const rediscountOn = isPageActive("rediscount");
    if (!autoRefresh || (!tradeOn && !rediscountOn)) {
      return undefined;
    }
    tradeDomainWatermarkRef.current = null;
    rediscountDomainWatermarkRef.current = null;
    return startGuardedPoll(
      async (signal) => {
        const checks = [];
        if (tradeOn) {
          checks.push(probeDomainChanged("trades", tradeDomainWatermarkRef, signal));
        }
        if (rediscountOn) {
          checks.push(
            probeDomainChanged("rediscount", rediscountDomainWatermarkRef, signal),
          );
        }
        const results = await Promise.all(checks);
        if (!results.some(Boolean)) return;
        setTradeRefreshTick((count) => count + 1);
      },
      3000,
      { pauseWhenHidden: true },
    );
  }, [isPageActive, autoRefresh]);

  useEffect(() => {
    if (!isPageActive("day-end") || !dayEndBusinessDate) return undefined;
    dayEndDomainWatermarkRef.current = null;
    loadDayEndRuns();
    loadDayEndPipeline();
    if (!autoRefresh) return undefined;
    const interval = dayEndExecuting ? 2000 : 5000;
    return startGuardedPoll(async (signal) => {
      if (!dayEndExecuting) {
        const changed = await probeDomainChanged(
          "day-end",
          dayEndDomainWatermarkRef,
          signal,
        );
        if (!changed) return;
      }
      await Promise.all([loadDayEndRuns(signal), loadDayEndPipeline(signal)]);
    }, interval);
  }, [
    isPageActive,
    autoRefresh,
    dayEndBusinessDate,
    dayEndExecuting,
    loadDayEndRuns,
    loadDayEndPipeline,
  ]);

  // 参数配置页属低频配置，仅进入页面或操作保存后加载，不再每 2 秒无意义轮询 3 个配置接口。
  useEffect(() => {
    if (!isPageActive("parameter-config") && !isPageActive("day-end")) {
      return undefined;
    }
    loadParameterConfig();
    return undefined;
  }, [isPageActive, loadParameterConfig]);

  useEffect(() => {
    if (!isPageActive("response-policies")) return undefined;
    responsePolicyDvpWatermarkRef.current = null;
    if (!autoRefresh) return undefined;
    return startGuardedPoll(async (signal) => {
      const changed = await probeDomainChanged(
        "response-policies",
        responsePolicyDvpWatermarkRef,
        signal,
      );
      if (!changed) return;
      emitAppEvent(APP_EVENTS.RESPONSE_POLICIES_REFRESH);
    }, 5000);
  }, [isPageActive, autoRefresh]);

  useEffect(() => {
    loadDetail(selectedId);
  }, [selectedId, loadDetail]);

  useEffect(() => {
    loadBillConversation(selectedBillId);
  }, [selectedBillId, loadBillConversation]);

  // 维护当前选中票据快照，避免翻页或 2 秒刷新把选中票挤出当前页时右侧交易链路突然塌陷关闭，
  // 同时避免票据已不在当前页时每 2 秒重复触发 `/api/bills/{id}` 请求。
  const selectedBillSnapshotIdRef = useRef(null);
  useEffect(() => {
    selectedBillSnapshotIdRef.current = selectedBillSnapshot?.id ?? null;
  }, [selectedBillSnapshot?.id]);

  useEffect(() => {
    if (!selectedBillId) {
      setSelectedBillSnapshot(null);
      return;
    }
    const matched = bills.find((bill) => bill.id === selectedBillId);
    if (matched) {
      setSelectedBillSnapshot(matched);
      if (Number(matched.settledFlag) === 1) {
        unlockAchievement("bill-lifecycle-master", {
          context: `查验已结清票据 ${matched.packageNo ?? `#${matched.id}`}`,
        });
      }
      return;
    }
    if (selectedBillSnapshotIdRef.current === selectedBillId) {
      return;
    }
    const requestId = ++selectedBillRequestId.current;
    setSelectedBillSnapshot(null);
    fetch(`/api/bills/${selectedBillId}`)
      .then((response) => (response.ok ? response.json() : null))
      .then((body) => {
        if (requestId === selectedBillRequestId.current && body?.id === selectedBillId) {
          setSelectedBillSnapshot(body);
        }
      })
      .catch(() => {
        // 忽略偶发网络抖动，保留已有快照。
      });
  }, [selectedBillId, bills]);

  // 票据状态或更新时间变化时，静默刷新右侧已展开的交易链路，及时看到新流转的业务交易。
  const selectedBillRefreshKey = selectedBillSnapshot
    ? `${selectedBillSnapshot.id}:${selectedBillSnapshot.versionNo ?? ""}:${selectedBillSnapshot.updatedAt ?? ""}:${selectedBillSnapshot.billStatus ?? ""}`
    : "";
  const prevBillRefreshKeyRef = useRef("");
  useEffect(() => {
    const previous = prevBillRefreshKeyRef.current;
    prevBillRefreshKeyRef.current = selectedBillRefreshKey;
    if (!selectedBillId || !selectedBillRefreshKey || !previous) return;
    const prevId = previous.split(":")[0];
    if (prevId === String(selectedBillId) && previous !== selectedBillRefreshKey) {
      loadBillConversation(selectedBillId, { silent: true });
    }
  }, [selectedBillId, selectedBillRefreshKey, loadBillConversation]);

  useEffect(() => {
    loadBillMessageDrawerDetail(billMessageDrawerId);
  }, [billMessageDrawerId, loadBillMessageDrawerDetail]);

  useEffect(() => {
    if (!isPageActive("bills")) setBillMessageDrawerId(null);
  }, [isPageActive]);

  useEffect(() => {
    // 未完成的定位请求只在票据查询页有效，离开页面后丢弃，避免下次进入时误定位。
    if (!isPageActive("bills")) setBillFocus(null);
    if (!isPageActive("messages")) setMessageFocus(null);
  }, [isPageActive]);

  useEffect(() => {
    // 从报文查询切到其他页面时丢弃旧来源，避免下次进入报文查询误显示返回入口。
    if (activePage === "messages" || !messageReturn) return;
    if (messageReturn.inPage || activePage !== messageReturn.pageId) {
      messageReturnRef.current = null;
      setMessageReturn(null);
      setMessageReturnHighlight(null);
    }
  }, [activePage, messageReturn]);

  useEffect(() => {
    if (
      messageReturnHighlight &&
      activePage !== messageReturnHighlight.pageId
    ) {
      setMessageReturnHighlight(null);
    }
  }, [activePage, messageReturnHighlight]);

  useEffect(() => {
    if (!messageReturnHighlight) return undefined;
    const timer = window.setTimeout(
      () => setMessageReturnHighlight(null),
      4000,
    );
    return () => window.clearTimeout(timer);
  }, [messageReturnHighlight]);

  useEffect(() => {
    if (!messageReturnRestore) return undefined;
    if (activePage !== messageReturnRestore.pageId) {
      messageReturnRouteResetRef.current = false;
      setMessageReturnRestore(null);
      return undefined;
    }
    let cancelled = false;
    let attempts = 0;
    let timer;
    const deadline = Date.now() + 3000;
    const applyScroll = () => {
      if (cancelled) return;
      if (messageReturnRestore.inPage && messageReturnRestore.rowKey) {
        const targetRow = document.querySelector(
          `[data-scroll-key="messages"] [data-row-key="${messageReturnRestore.rowKey}"]`,
        );
        if (!targetRow && Date.now() < deadline) {
          timer = window.setTimeout(applyScroll, 120);
          return;
        }
      }
      restoreBillReturnContext(messageReturnRestore);
      attempts += 1;
      if (attempts < 3) {
        timer = window.setTimeout(applyScroll, 120);
      } else {
        setMessageReturnRestore(null);
      }
    };
    const frame = window.requestAnimationFrame(applyScroll);
    return () => {
      cancelled = true;
      messageReturnRouteResetRef.current = false;
      window.cancelAnimationFrame(frame);
      window.clearTimeout(timer);
    };
  }, [activePage, messageReturnRestore]);

  useEffect(() => {
    // 从票据查询切到其他页面时丢弃旧来源，避免下次进入票据查询误显示返回入口。
    if (activePage === "bills" || !billReturn) return;
    if (activePage !== billReturn.pageId) {
      billReturnRef.current = null;
      setBillReturn(null);
      setBillReturnHighlight(null);
    }
  }, [activePage, billReturn]);

  useEffect(() => {
    if (billReturnHighlight && activePage !== billReturnHighlight.pageId) {
      setBillReturnHighlight(null);
    }
  }, [activePage, billReturnHighlight]);

  /**
   * 返回来源页后高亮跳转前操作的来源行约 4 秒。
   *
   * <p>高亮由状态控制而不是临时 DOM class，因此来源列表的两秒自动刷新不会把高亮刷掉；
   * 计时只启动一次，不随列表刷新续期。
   */
  useEffect(() => {
    if (!billReturnHighlight) return undefined;
    const timer = window.setTimeout(
      () => setBillReturnHighlight(null),
      4000,
    );
    return () => window.clearTimeout(timer);
  }, [billReturnHighlight]);

  /**
   * 返回来源页后还原窗口和列表滚动位置。
   *
   * <p>来源页列表数据保存在 `App` 状态中，切回时行会立即渲染；来源页的异步刷新完成后
   * 可能再次渲染，因此最多重试三次（约 240ms）后清空恢复请求，避免持续抢占用户滚动。
   */
  useEffect(() => {
    if (!billReturnRestore) return undefined;
    if (activePage !== billReturnRestore.pageId) {
      billReturnRouteResetRef.current = false;
      setBillReturnRestore(null);
      return undefined;
    }
    let cancelled = false;
    let attempts = 0;
    let timer;
    const applyScroll = () => {
      if (cancelled) return;
      restoreBillReturnContext(billReturnRestore);
      attempts += 1;
      if (attempts < 3) {
        timer = window.setTimeout(applyScroll, 120);
      } else {
        setBillReturnRestore(null);
      }
    };
    const frame = window.requestAnimationFrame(applyScroll);
    return () => {
      cancelled = true;
      billReturnRouteResetRef.current = false;
      window.cancelAnimationFrame(frame);
      window.clearTimeout(timer);
    };
  }, [activePage, billReturnRestore]);

  const messageCodesById = useMemo(() => {
    const messageCodes = new Map();
    for (const message of [...messages, ...conversation, ...billConversation]) {
      if (message.messageId && message.messageCode) {
        messageCodes.set(message.messageId, message.messageCode);
      }
    }
    return messageCodes;
  }, [billConversation, conversation, messages]);

  const resolveOriginalMessageCode = (message) =>
    message?.originalMessageCode ??
    (message?.originalMessageId
      ? messageCodesById.get(message.originalMessageId)
      : null);

  // 渠道筛选选项：票交所固定排第一，其余来自业务主体页返回的渠道主数据，
  // 同一渠道号只保留一条，避免重复 channel_code 产生重复下拉项。
  // name/code 供两行式下拉分别显示“名称”和“渠道号”，label 保留给其他调用方。
  const channelOptions = useMemo(() => {
    const options = [
      { value: "000000", code: "000000", name: "票交所", label: "票交所（000000）" },
      { value: "999999", code: "999999", name: "全市场广播", label: "全市场广播（999999）" },
    ];
    const seen = new Set(["000000", "999999"]);
    for (const channel of businessEntities.channels ?? []) {
      const code = String(
        channel.channelCode ?? channel.channel_code ?? "",
      ).trim();
      if (!code || seen.has(code)) continue;
      seen.add(code);
      const name = String(
        channel.channelName ?? channel.channel_name ?? "",
      ).trim();
      options.push({
        value: code,
        code,
        name: name || code,
        label: name ? `${name}（${code}）` : code,
      });
    }
    return options;
  }, [businessEntities.channels]);

  // 报文列表直接使用服务端分页结果：服务端已按报文号、原报文号、包号、子票区间、
  // 票据种类、消息 ID 等全部条件过滤，前端再做二次过滤会把完整报文号截成两段而误判为无结果。

  useEffect(() => {
    if (selectedFailureId === null) {
      setSelectedFailureSnapshot(null);
      return;
    }
    const found = protocolFailures.find((failure) => failure.id === selectedFailureId);
    if (found) {
      setSelectedFailureSnapshot(found);
    }
  }, [protocolFailures, selectedFailureId]);

  const selectedFailure =
    protocolFailures.find((failure) => failure.id === selectedFailureId) ??
    (selectedFailureSnapshot?.id === selectedFailureId
      ? selectedFailureSnapshot
      : null);

  const sendAction = async (url, successLabel) => {
    const confirmed = await askConfirm({
      title: `确认执行「${successLabel}」`,
      message: `将立即调用仿真模拟动作「${successLabel}」并推进对应票据/报文状态。确认继续？`,
      confirmLabel: "确认执行",
      danger: successLabel.includes("失败"),
    });
    if (!confirmed) return false;
    setLoading(true);
    clearNotice();
    try {
      const response = await fetch(url, { method: "POST" });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? `${successLabel}失败`);
      }
      showNotice(
        `${successLabel}：${body.messageCode}，状态：${STATUS_LABELS[body.status] ?? body.status}`,
      );
      await loadMessages();
      setSelectedId(body.messageInstanceId);
      return true;
    } catch (error) {
      showNotice(error.message);
      return false;
    } finally {
      setLoading(false);
    }
  };

  const sendSubjectNotification = async (kind) => {
    if (!businessDateInfo?.businessDate) {
      showNotice("票交所业务日期尚未加载，请稍后重试");
      return;
    }
    setLoading(true);
    clearNotice();
    try {
      const needEntityContext =
        kind === "channel" ||
        kind === "branch" ||
        kind === "trader" ||
        kind === "relation" ||
        kind === "branchUnicast";
      const [targetsResponse, entitiesResponse] = await Promise.all([
        fetch("/api/business-entities/notification-targets"),
        needEntityContext ? fetch("/api/business-entities") : Promise.resolve(null),
      ]);
      const body = await targetsResponse.json().catch(() => ({}));
      if (!targetsResponse.ok) {
        throw new Error(body.message ?? "查询已报备金融机构失败");
      }
      const targets = Array.isArray(body) ? body : [];
      if (targets.length === 0 && kind !== "channel") {
        throw new Error("业务主体中暂无已报备的金融机构，请先完成机构报备");
      }
      let channels = businessEntities.channels ?? [];
      let branches = businessEntities.branches ?? [];
      let traders = businessEntities.traders ?? [];
      let relations = businessEntities.relations ?? [];
      if (entitiesResponse?.ok) {
        const entitiesBody = await entitiesResponse.json();
        channels = Array.isArray(entitiesBody?.channels)
          ? entitiesBody.channels
          : channels;
        branches = Array.isArray(entitiesBody?.branches)
          ? entitiesBody.branches
          : branches;
        traders = Array.isArray(entitiesBody?.traders)
          ? entitiesBody.traders
          : traders;
        relations = Array.isArray(entitiesBody?.relations)
          ? entitiesBody.relations
          : relations;
      }
      // 84KB 业务主体通知模板模块按需动态加载，不计入首屏 index.js
      const { subjectNotificationDialog, subjectNotificationPayload } = await import(
        "./utils/businessSubjectNotifications"
      );
      const dialog = subjectNotificationDialog(
        kind,
        { targets, channels, branches, traders, relations },
        businessDateInfo.businessDate,
      );
      let values = await askForm(dialog);
      while (values) {
        setLoading(true);
        clearNotice();
        try {
          const sendResponse = await fetch(
            "/api/dev/business-subject-notification",
            {
              method: "POST",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify(subjectNotificationPayload(kind, values)),
            },
          );
          const sendBody = await sendResponse.json().catch(() => ({}));
          if (!sendResponse.ok) {
            throw new Error(sendBody.message ?? "业务主体通知发送失败");
          }
          if (sendBody.messageCode === "MEM.004.002") {
            unlockAchievement("takeover-architect", {
              context: `${values.originalParticipantCode || ""} → ${values.currentParticipantCode || ""}`.trim(),
            });
          }
          await loadMessages();
          emitAppEvent(APP_EVENTS.SUBJECTS_REFRESH);
          setLoading(false);
          if (sendBody.deliveryMode === "BROADCAST") {
            const count = Array.isArray(sendBody.outboxIds)
              ? sendBody.outboxIds.length
              : sendBody.outboxId
                ? 1
                : 0;
            const companionText = sendBody.companionMessageCode
              ? `；并已联动全市场广播 ${sendBody.companionMessageCode} 注销被承接机构（扇出 ${(sendBody.companionOutboxIds ?? []).length} 条外部下行）`
              : "";
            showNotice(
              count > 0
                ? `已按全市场广播发送 ${sendBody.messageCode}（接收方 999999），已同步主数据并扇出 ${count} 条外部下行任务（状态：${SEND_LABELS[sendBody.sendStatus] ?? sendBody.sendStatus}）${companionText}`
                : `已按全市场广播生成 ${sendBody.messageCode}（接收方 999999），已同步本机主数据（当前无外部下行目标）${companionText}`,
            );
          } else if (sendBody.deliveryMode === "INTERNAL") {
            const companionText = sendBody.companionMessageCode
              ? `；并已联动全市场广播 ${sendBody.companionMessageCode}（扇出 ${(sendBody.companionOutboxIds ?? []).length} 条外部下行）`
              : "";
            showNotice(
              `已在本机定向处理 ${sendBody.messageCode} → 内部渠道 ${sendBody.targetChannelCode}（状态：${STATUS_LABELS[sendBody.status] ?? sendBody.status}）${companionText}`,
            );
          } else {
            const companionText = sendBody.companionMessageCode
              ? `；并已联动全市场广播 ${sendBody.companionMessageCode}（扇出 ${(sendBody.companionOutboxIds ?? []).length} 条外部下行）`
              : "";
            showNotice(
              `已同步主数据并登记定向下行：${sendBody.messageCode} → 渠道 ${sendBody.targetChannelCode}，任务 #${sendBody.outboxId}，发送状态：${SEND_LABELS[sendBody.sendStatus] ?? sendBody.sendStatus}${companionText}`,
            );
          }
          return sendBody;
        } catch (error) {
          setLoading(false);
          showNotice(error.message);
          values = await askForm({
            ...dialog,
            note: `提交失败：${error.message}\n${dialog.note}`,
            fields: dialog.fields.map((field) => ({
              ...field,
              defaultValue: values[field.name] ?? field.defaultValue,
            })),
          });
        }
      }
      return null;
    } catch (error) {
      showNotice(error.message);
      return null;
    } finally {
      setLoading(false);
    }
  };

  const loadEnterpriseDetail = async (enterpriseId) => {
    const cache = enterpriseDetailCache.current;
    const cached = cache.get(enterpriseId);
    // 命中缓存时立即切换详情并静默刷新；未命中时保留旧详情并淡化，避免闪成加载态。
    if (cached) {
      setEnterpriseDetail(cached);
      setEnterpriseDetailLoading(false);
    } else {
      setEnterpriseDetailLoading(true);
    }
    const requestId = ++enterpriseDetailRequestId.current;
    clearNotice();
    try {
      const response = await fetch(`/api/business-entities/${enterpriseId}`);
      if (requestId !== enterpriseDetailRequestId.current) return;
      if (!response.ok) {
        if (!cached) {
          setEnterpriseDetail(null);
        }
        showNotice("企业报备详情加载失败");
        return;
      }
      const detail = await response.json();
      if (requestId !== enterpriseDetailRequestId.current) return;
      cache.set(enterpriseId, detail);
      setEnterpriseDetail(detail);
    } catch (error) {
      if (requestId !== enterpriseDetailRequestId.current) return;
      if (!cached) {
        setEnterpriseDetail(null);
      }
      showNotice("企业报备详情加载失败");
    } finally {
      if (!cached && requestId === enterpriseDetailRequestId.current) {
        setEnterpriseDetailLoading(false);
      }
    }
  };

  const clearEnterpriseDetail = useCallback(() => {
    enterpriseDetailRequestId.current += 1;
    setEnterpriseDetailLoading(false);
    setEnterpriseDetail(null);
  }, []);

  const deleteEnterpriseRecord = async (enterprise, impact = null) => {
    const impactSummary =
      impact && (impact.ticketCount > 0 || impact.settlementCount > 0)
        ? `将同步删除名下 ${impact.ticketCount ?? 0} 个票据账户、${
            impact.settlementCount ?? 0
          } 个结算账户及补充主数据，历史报文仍保留；删除后票据系统可以重新推送该企业。`
        : "企业账户和补充主数据会一并删除，历史报文仍保留；删除后票据系统可以重新推送该企业。";
    const confirmed = await askConfirm({
      title: "删除企业报备",
      message: `确认删除“${enterprise.customerName}”的报备记录吗？`,
      note: impactSummary,
      confirmLabel: "确认删除",
      danger: true,
    });
    if (!confirmed) return;
    setLoading(true);
    clearNotice();
    try {
      const response = await fetch(`/api/business-entities/${enterprise.id}`, {
        method: "DELETE",
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(body.message ?? "删除企业报备失败");
      }
      showNotice(
        `已删除报备记录：${body.customerName ?? enterprise.customerName}`,
      );
      enterpriseDetailCache.current.delete(enterprise.id);
      setEnterpriseDetail(null);
      await loadMessages();
    } catch (error) {
      showNotice(error.message);
    } finally {
      setLoading(false);
    }
  };

  const completeClearing = async (clearingRequestId, success) => {
    setLoading(true);
    clearNotice();
    try {
      const response = await fetch(
        `/api/dev/clearing-complete-sample?clearingRequestId=${clearingRequestId}&success=${success}`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "清算处理失败");
      }
      showNotice(`清算处理完成：${body.resultCode}`);
      await loadMessages();
    } catch (error) {
      showNotice(error.message);
    } finally {
      setLoading(false);
    }
  };

  const submitApproval = async (
    taskId,
    decision,
    accepted = false,
    customNote = "",
  ) => {
    const actionLabel =
      decision === "cancel" ? "撤销" : accepted ? "同意签收" : "拒绝";
    const confirmed = await askConfirm({
      title: `确认${actionLabel}`,
      message: `确认对人工待办任务 #${taskId} 执行「${actionLabel}」并生成应答报文？`,
      confirmLabel: `确认${actionLabel}`,
      danger: !accepted || decision === "cancel",
    });
    if (!confirmed) return;
    setLoading(true);
    clearNotice();
    try {
      const defaultNote =
        decision === "cancel"
          ? "前端人工撤销"
          : accepted
            ? "前端人工签收"
            : "前端人工拒绝";
      const response = await fetch(`/api/approvals/${taskId}/${decision}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          accepted,
          note: String(customNote ?? "").trim() || defaultNote,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "审批操作失败");
      }
      showNotice(
        `审批处理完成：${body.messageCode}，状态：${STATUS_LABELS[body.status] ?? body.status}`,
      );
      await loadMessages();
      await loadPendingApprovals();
    } catch (error) {
      showNotice(error.message);
    } finally {
      setLoading(false);
    }
  };

  const batchSubmitApprovals = async (accepted, customNote = "") => {
    if (!pendingApprovals.length) return;
    const actionLabel = accepted ? "全部同意" : "全部拒绝";
    const confirmed = await askConfirm({
      title: `批量${actionLabel}`,
      message: `确认将当前 ${pendingApprovals.length} 条待人工应答业务${actionLabel}？`,
      confirmLabel: actionLabel,
      danger: !accepted,
    });
    if (!confirmed) return;
    setLoading(true);
    clearNotice();
    let succeeded = 0;
    let failed = 0;
    const note =
      String(customNote ?? "").trim() ||
      (accepted ? "前端人工批量签收" : "前端人工批量拒绝");
    try {
      for (const approval of pendingApprovals) {
        const taskId = approval?.task_id ?? approval?.taskId;
        if (!taskId) continue;
        try {
          const response = await fetch(`/api/approvals/${taskId}/decision`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ accepted, note }),
          });
          if (response.ok) succeeded += 1;
          else failed += 1;
        } catch {
          failed += 1;
        }
      }
      showNotice(
        `批量处理完成：成功 ${succeeded} 条${failed > 0 ? `，失败 ${failed} 条` : ""}`,
      );
      await loadMessages();
      await loadPendingApprovals();
    } catch (error) {
      showNotice(error?.message ?? "批量处理失败");
    } finally {
      setLoading(false);
    }
  };

  const toggleAutoRespond = async () => {
    const next = !autoRespond;
    setLoading(true);
    clearNotice();
    try {
      const response = await fetch(
        `/api/response-policies/global?autoRespond=${next}`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "更新自动应答总开关失败");
      }
      setAutoRespond(Boolean(body.autoRespond));
      showNotice(
        body.autoRespond
          ? "已开启自动应答，业务将按默认策略立即处理"
          : "已关闭自动应答，新业务将进入人工应答待办",
      );
      await loadMessages();
      await loadPendingApprovals();
    } catch (error) {
      showNotice(error.message);
    } finally {
      setLoading(false);
    }
  };

  const toggleResponsePolicy = async (policy) => {
    setLoading(true);
    clearNotice();
    try {
      const response = await fetch(
        `/api/response-policies/${policy.businessType}/auto-accept?value=${!policy.autoAccept}`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "更新默认应答策略失败");
      }
      showNotice(
        `${body.label}已设置为${body.autoAccept ? "默认同意" : "默认拒绝"}`,
      );
      await loadMessages();
    } catch (error) {
      showNotice(error.message);
    } finally {
      setLoading(false);
    }
  };

  const statusCountMap = useMemo(
    () =>
      Object.fromEntries(
        (dashboard.statusCounts ?? []).map((row) => [
          row.STATUS_NAME ?? row.status_name,
          row.STATUS_COUNT ?? row.status_count,
        ]),
      ),
    [dashboard],
  );

  const openBillMessageDrawer = (messageId) => {
    if (!messageId) return;
    setBillMessageDrawerId(messageId);
  };

  const closeBillMessageDrawer = useCallback(() => {
    setBillMessageDrawerId(null);
  }, []);

  const refreshSinglePage = async (pageId) => {
    if (pageId === "business-flows") {
      return;
    }
    if (pageId === "bills") {
      await loadBills();
      return;
    }
    if (
      pageId === "trade-transfer" ||
      pageId === "rediscount" ||
      pageId === "scenario-factory" ||
      pageId === "load-test" ||
      pageId === "chaos-studio" ||
      pageId === "ai-hub"
    ) {
      setTradeRefreshTick((prev) => prev + 1);
      fetch("/api/chaos/overview")
        .then((res) => (res.ok ? res.json() : null))
        .then((data) => {
          if (data) setChaosOverview(data);
        })
        .catch(() => {});
      return;
    }
    if (pageId === "subjects") {
      emitAppEvent(APP_EVENTS.SUBJECTS_REFRESH);
      await loadMessages();
      return;
    }
    if (pageId === "downlinks") {
      await Promise.all([
        loadDownlinks(),
        downlinkDetail?.task?.id
          ? loadDownlinkDetail(downlinkDetail.task.id)
          : Promise.resolve(),
      ]);
      return;
    }
    if (pageId === "cancellations") {
      const cancellationId = cancellationDetail?.cancellation?.id ?? cancellationDetail?.id;
      await Promise.all([
        loadCancellations(),
        cancellationId
          ? loadCancellationDetail(cancellationId)
          : Promise.resolve(),
      ]);
      return;
    }
    if (pageId === "trade-info") {
      const currentTradeInfoId = tradeInfoDetail?.record?.id ?? null;
      await Promise.all([
        loadTradeInfos(),
        currentTradeInfoId !== null
          ? loadTradeInfoDetail(currentTradeInfoId, { silent: true })
          : Promise.resolve(),
      ]);
      return;
    }
    if (pageId === "day-end") {
      await Promise.all([loadDayEndRuns(), loadDayEndPipeline()]);
      return;
    }
    if (pageId === "reconciliation") {
      await Promise.all([loadFiles(), loadReconciliations()]);
      return;
    }
    if (pageId === "parameter-config") {
      await loadParameterConfig();
      return;
    }
    if (pageId === "security") {
      emitAppEvent(APP_EVENTS.SECURITY_REFRESH);
      return;
    }
    if (pageId === "public-control") {
      emitAppEvent(APP_EVENTS.PUBLIC_CONTROL_REFRESH);
      return;
    }
    if (pageId === "business-initiation") {
      emitAppEvent(APP_EVENTS.BUSINESS_INITIATION_REFRESH);
      return;
    }
    if (pageId === "response-policies") {
      emitAppEvent(APP_EVENTS.RESPONSE_POLICIES_REFRESH);
      await Promise.all([loadPendingApprovals(), loadMessages()]);
      return;
    }
    await Promise.all([
      loadMessages(),
      pageId === "messages" && selectedId !== null
        ? loadDetail(selectedId)
        : Promise.resolve(),
    ]);
  };

  const refreshActivePage = async () => {
    if (activePage === "business-flows" && !splitPage) {
      showNotice("业务流程展示为静态教学视图，不读取实时业务数据");
      return;
    }
    setManualRefreshing(true);
    try {
      const pagesToRefresh = splitPage ? [activePage, splitPage] : [activePage];
      await Promise.all(pagesToRefresh.map((pageId) => refreshSinglePage(pageId)));
    } finally {
      setManualRefreshing(false);
    }
  };

  const activePageDefinition =
    PAGE_DEFINITIONS.find((page) => page.id === activePage) ??
    PAGE_DEFINITIONS[0];
  const currentBusinessDate = businessDateInfo?.businessDate;
  const dayEndIsCurrentDate =
    Boolean(currentBusinessDate) && dayEndBusinessDate === currentBusinessDate;
  const dayEndTopbarExtra =
    isPageActive("day-end") ? (
      <div className="day-end-topbar">
        <div className="day-end-date-nav" data-guide="day-end-date">
          <button
            type="button"
            aria-label="前一天"
            disabled={dayEndExecuting}
            onClick={() => shiftDayEndBusinessDate(-1)}
          >
            ‹
          </button>
          <DatePicker
            variant="inline"
            ariaLabel="业务日期"
            disabled={dayEndExecuting}
            clearable={false}
            value={dayEndBusinessDate}
            onChange={(nextDate) => changeDayEndBusinessDate(nextDate)}
          />
          <button
            type="button"
            aria-label="后一天"
            disabled={dayEndExecuting}
            onClick={() => shiftDayEndBusinessDate(1)}
          >
            ›
          </button>
          <button
            type="button"
            className="day-end-today"
            disabled={dayEndExecuting || !currentBusinessDate}
            onClick={() => changeDayEndBusinessDate(currentBusinessDate)}
          >
            当前业务日
          </button>
        </div>
        <button
          type="button"
          className="day-end-execute-btn"
          data-guide="day-end-execute"
          disabled={dayEndExecuting || dayEndLoading || !dayEndIsCurrentDate}
          title={
            dayEndIsCurrentDate
              ? "执行当前票交所业务日的日终任务"
              : "历史业务日期仅支持查看，执行日终仅限当前业务日期"
          }
          onClick={() => setDayEndTriggerOpen(true)}
        >
          {dayEndExecuting ? "执行中…" : "执行日终"}
        </button>
      </div>
    ) : null;
  const detailOriginalMessageCode = detail
    ? resolveOriginalMessageCode(detail.message)
    : null;
  const messageRangeStart =
    messageTotal === 0 ? 0 : messagePage * messagePageSize + 1;
  const messageRangeEnd = Math.min(
    (messagePage + 1) * messagePageSize,
    messageTotal,
  );
  const databaseVendor = String(databaseInfo?.configuredVendor || "");
  const databaseProduct =
    databaseVendor === "dameng"
      ? "达梦 DM8"
      : databaseInfo?.productName || "数据库";
  const databaseLabel = databaseInfo
    ? [databaseProduct, databaseInfo.productVersion].filter(Boolean).join(" ")
    : "数据库连接中";
  const databaseSchema =
    databaseInfo?.currentSchema || databaseInfo?.configuredSchema || "";
  const activeGuardNotices = [];
  if (!autoRespond) {
    activeGuardNotices.push({
      key: "auto-respond-off",
      label: "人工应答模式（自动应答关闭）",
      href: "#response-policies",
      tone: "warn",
      title: "需要对方签收的业务将停留在待办队列等待人工处理",
    });
  }
  if (!requireCertificateBinding) {
    activeGuardNotices.push({
      key: "require-certificate-off",
      label: "证书门禁：关闭",
      href: "#parameter-config",
      tone: "info",
      title: "当前关闭了 CCM.013.002 数字证书绑定门禁（默认开启）",
    });
  }
  if (!requireLogin) {
    activeGuardNotices.push({
      key: "require-login-off",
      label: "登录门禁：关闭",
      href: "#parameter-config",
      tone: "info",
      title: "当前关闭了 CCM.005 渠道登录门禁（默认开启）",
    });
  }
  if (!requirePkmRegistration) {
    activeGuardNotices.push({
      key: "require-pkm-off",
      label: "PKM 密钥门禁：关闭",
      href: "#parameter-config",
      tone: "info",
      title: "当前关闭了 PKM.003 公钥登记门禁（默认开启）",
    });
  }
  if (!validateMessageLength) {
    activeGuardNotices.push({
      key: "validate-length-off",
      label: "正文长度/摘要校验：关闭",
      href: "#parameter-config",
      tone: "info",
      title: "当前跳过了 191 字节头声明的正文长度与 SHA-256 强校验（默认开启）",
    });
  }
  if (!verifyInboundSignature) {
    activeGuardNotices.push({
      key: "verify-signature-off",
      label: "入站报文验签：关闭",
      href: "#parameter-config",
      tone: "warn",
      title: "当前关闭了 CCM.013.002 / PKM.001.001 / PKM.003.001 密码学验签（默认开启）",
    });
  }
  if (!validateReportedEnterprise) {
    activeGuardNotices.push({
      key: "reported-enterprise-off",
      label: "已报备企业校验：关闭",
      href: "#parameter-config",
      tone: "info",
      title: "入站业务暂不强制校验企业在主体台账中的报备状态（默认开启）",
    });
  }
  if (tradeValidationMode && tradeValidationMode !== "OFF") {
    activeGuardNotices.push({
      key: "trade-validation",
      label: `贸易背景校验：${tradeValidationMode}`,
      href: "#parameter-config",
      tone: tradeValidationMode === "STRICT" ? "warn" : "info",
      title: `当前 CIM.031 贸易背景校验强度为 ${tradeValidationMode}`,
    });
  }
  if (!automationSettings.dayEndEnabled) {
    activeGuardNotices.push({
      key: "day-end-off",
      label: "日终自动批处理：关闭",
      href: "#parameter-config",
      tone: "info",
      title: "当前关闭了日终自动批处理定时任务（默认开启），仍可在日终页人工触发",
    });
  }
  if (!automationSettings.maturityPromptEnabled) {
    activeGuardNotices.push({
      key: "maturity-prompt-off",
      label: "到期自动提示付款：关闭",
      href: "#parameter-config",
      tone: "info",
      title: "当前关闭了到期自动提示付款定时任务（默认开启），仍可手工立即执行",
    });
  }
  if (businessDateInfo?.systemStatus === "SS01") {
    activeGuardNotices.push({
      key: "system-ss01",
      label: "系统状态：SS01 日终阶段",
      href: "#day-end",
      tone: "warn",
      title: "系统处于日终阶段，非日终切日业务可能受限",
    });
  }
  if (uiRouteMode === UI_ROUTE_MODES.DEFAULT_CHANNEL) {
    activeGuardNotices.push({
      key: "ui-route-default-channel",
      label: "页面发起去向：统一默认渠道（点击恢复智能分流）",
      tone: "warn",
      title:
        "当前浏览器在页面主动发起的外部渠道下行报文将跳过个人血缘与认领，统一发往渠道/全局默认回调地址；不影响其他同事与本机直连 /exchange/inbound",
      onClick: () => handleUiRouteModeChange(UI_ROUTE_MODES.AUTO),
    });
  }
  const refreshChaosOverview = useCallback(async () => {
    try {
      const res = await fetch("/api/chaos/overview");
      if (res.ok) {
        const data = await res.json();
        setChaosOverview(data);
      }
    } catch {
      // 忽略静默概览刷新失败
    }
  }, []);

  const handleGlobalEmergencyStopChaos = useCallback(async () => {
    setChaosEmergencyStopping(true);
    try {
      const res = await fetch("/api/chaos/emergency-stop", { method: "POST" });
      const data = await res.json().catch(() => null);
      if (!res.ok) {
        throw new Error(data?.message || `HTTP ${res.status}`);
      }
      showNotice(
        data?.message || "已紧急熔断全部活跃混沌规则",
        { pageId: activePage, tone: "success" },
      );
      await refreshChaosOverview();
      setTradeRefreshTick((prev) => prev + 1);
    } catch (err) {
      showNotice(err.message || "紧急熔断失败", { pageId: activePage, tone: "error" });
    } finally {
      setChaosEmergencyStopping(false);
    }
  }, [activePage, refreshChaosOverview, showNotice]);

  // ==================== 对外汇报剧场模式桥接 ====================
  const dispatchCloseDemoModals = useCallback(() => {
    window.dispatchEvent(
      new CustomEvent("demo:bill-modal", { detail: { mode: "close" } }),
    );
    window.dispatchEvent(
      new CustomEvent("demo:message-trace", { detail: { open: false } }),
    );
  }, []);

  const handleToggleDemoTheater = useCallback(() => {
    if (!ENABLE_DEMO_THEATER) return;
    setDemoTheaterOpen((prev) => {
      if (!prev) {
        preTheaterSnapshotRef.current = {
          activePage: activePageRef.current,
          activeHash: window.location.hash,
          splitPage: splitPageRef.current,
          splitRatio,
        };
        return true;
      }
      dispatchCloseDemoModals();
      const snap = preTheaterSnapshotRef.current;
      preTheaterSnapshotRef.current = null;
      if (snap) {
        setSplitPage(snap.splitPage ?? null);
        if (snap.splitRatio) setSplitRatio(snap.splitRatio);
        if (snap.activePage) setActivePage(snap.activePage);
        if (snap.activeHash && window.location.hash !== snap.activeHash) {
          window.location.hash = snap.activeHash.replace(/^#/, "");
        }
      }
      return false;
    });
  }, [dispatchCloseDemoModals, splitRatio]);

  const handleCloseDemoTheater = useCallback(() => {
    dispatchCloseDemoModals();
    const snap = preTheaterSnapshotRef.current;
    preTheaterSnapshotRef.current = null;
    if (snap) {
      setSplitPage(snap.splitPage ?? null);
      if (snap.splitRatio) setSplitRatio(snap.splitRatio);
      if (snap.activePage) setActivePage(snap.activePage);
      if (snap.activeHash && window.location.hash !== snap.activeHash) {
        window.location.hash = snap.activeHash.replace(/^#/, "");
      }
    }
    setDemoTheaterOpen(false);
  }, [dispatchCloseDemoModals]);

  const handleDemoNavigateStep = useCallback((step) => {
    if (!step) return;
    if (step.splitRightPage && window.innerWidth >= SPLIT_MIN_VIEWPORT_WIDTH) {
      prefetchPage(step.pageId);
      prefetchPage(step.splitRightPage);
      setActivePage(step.pageId);
      setSplitPage(step.splitRightPage);
      setSplitRatio(50);
      if (window.location.hash !== `#${step.pageId}`) {
        window.location.hash = step.pageId;
      }
      return;
    }
    setSplitPage(null);
    if (step.pageId) {
      prefetchPage(step.pageId);
      setActivePage(step.pageId);
    }
    const targetHash = step.hash || step.pageId;
    if (targetHash && window.location.hash !== `#${targetHash}`) {
      window.location.hash = targetHash;
    }
  }, []);

  const handleDemoRunStepAction = useCallback(
    async (action, forgedContext) => {
      if (action === "closeModals") {
        dispatchCloseDemoModals();
        return;
      }
      if (
        action === "openLatestBillSpecimen" ||
        action === "openLatestBillGenealogy"
      ) {
        const mode =
          action === "openLatestBillSpecimen" ? "specimen" : "genealogy";
        let targetBillId = forgedContext?.billId ?? null;
        if (!targetBillId) {
          try {
            const res = await fetch("/api/bills/page?page=0&size=1");
            if (res.ok) {
              const body = await res.json();
              targetBillId =
                body?.items?.[0]?.id ?? body?.content?.[0]?.id ?? null;
            }
          } catch {
            // 忽略，回退到页面现有首条
          }
        }
        window.dispatchEvent(
          new CustomEvent("demo:bill-modal", {
            detail: { mode, billId: targetBillId },
          }),
        );
        return;
      }
      if (action === "openLatestMessageTrace") {
        dispatchCloseDemoModals();
        let targetMsgId = forgedContext?.messageId ?? null;
        if (!targetMsgId) {
          try {
            const query = forgedContext?.packageNo
              ? `/api/messages/page?page=0&size=1&packageNo=${encodeURIComponent(forgedContext.packageNo)}`
              : "/api/messages/page?page=0&size=1";
            const res = await fetch(query);
            if (res.ok) {
              const body = await res.json();
              targetMsgId =
                body?.items?.[0]?.id ?? body?.content?.[0]?.id ?? null;
            }
          } catch {
            // 忽略
          }
        }
        window.dispatchEvent(
          new CustomEvent("demo:message-trace", {
            detail: { open: true, messageId: targetMsgId },
          }),
        );
      }
    },
    [dispatchCloseDemoModals],
  );

  const handleDemoForgeBill = useCallback(async () => {
    const runRes = await fetch("/api/test-tools/scenario-factory/runs", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        presetCode: "SPLIT_MULTI_ENDORSE",
        runName: `[剧场演示] 拆票全链路示范 ${new Date().toTimeString().slice(0, 8)}`,
        quantity: 1,
        billType: "AC01",
        amount: "500000.00",
        splitFlag: "1",
        tenorDays: 120,
        externalPolicy: "INTERNAL_ONLY",
        endorseHops: 2,
        triggerSource: "WEB_UI",
      }),
    });
    const runBody = await runRes.json().catch(() => ({}));
    if (!runRes.ok) {
      throw new Error(runBody.message || `现场造票失败（HTTP ${runRes.status}）`);
    }
    const run = runBody.run ?? runBody;
    const firstBill =
      runBody.bills?.[0] ??
      run?.bills?.[0] ??
      null;
    const packageNo =
      firstBill?.packageNo ??
      run?.rootPackageNo ??
      run?.packageNo ??
      "";
    let billId = firstBill?.id ?? run?.rootBillId ?? null;
    if (!billId && packageNo) {
      try {
        const bRes = await fetch(
          `/api/bills/page?page=0&size=1&packageNo=${encodeURIComponent(packageNo)}`,
        );
        if (bRes.ok) {
          const bBody = await bRes.json();
          billId = bBody?.items?.[0]?.id ?? bBody?.content?.[0]?.id ?? null;
        }
      } catch {
        // 忽略
      }
    }
    let messageId = null;
    if (packageNo) {
      try {
        const mRes = await fetch(
          `/api/messages/page?page=0&size=1&packageNo=${encodeURIComponent(packageNo)}`,
        );
        if (mRes.ok) {
          const mBody = await mRes.json();
          messageId = mBody?.items?.[0]?.id ?? mBody?.content?.[0]?.id ?? null;
        }
      } catch {
        // 忽略
      }
    }
    setTradeRefreshTick((prev) => prev + 1);
    return { packageNo, billId, messageId };
  }, []);

  const renderPageContent = (pageId) => (
    <Suspense
      fallback={
        <div className="page-suspense-fallback" role="status" aria-live="polite">
          <span className="page-suspense-spinner" aria-hidden="true" />
          <span>正在按需加载页面模块…</span>
        </div>
      }
    >
      {pageId === "response-policies" && (
        <ResponsePoliciesPage
          responsePolicies={responsePolicies}
          autoRespond={autoRespond}
          loading={loading}
          onToggle={toggleResponsePolicy}
          onToggleAutoRespond={toggleAutoRespond}
          pendingApprovals={pendingApprovals}
          approvalLoading={loading}
          onApprovalAction={submitApproval}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          onBatchApproval={batchSubmitApprovals}
        />
      )}

      {pageId === "downlinks" && (
        <DownlinksPage
          downlinks={downlinks}
          downlinkTotal={downlinkTotal}
          downlinkPage={downlinkPage}
          downlinkPageSize={downlinkPageSize}
          setDownlinkPage={setDownlinkPage}
          setDownlinkPageSize={setDownlinkPageSize}
          downlinkFilters={downlinkFilters}
          updateDownlinkFilter={updateDownlinkFilter}
          applyDownlinkQuickFilter={applyDownlinkQuickFilter}
          resetDownlinkFilters={resetDownlinkFilters}
          downlinkStatusCounts={downlinkStatusCounts}
          downlinkFilteredStatusCounts={downlinkFilteredStatusCounts}
          downlinkTargetOptions={downlinkTargetOptions}
          channelOptions={channelOptions}
          downlinkBacklog={downlinkBacklog}
          downlinkMessageCodeOptions={downlinkMessageCodeOptions}
          loadDownlinks={loadDownlinks}
          loadDownlinkDetail={loadDownlinkDetail}
          downlinkLoadingId={downlinkLoadingId}
          downlinkBatchBusy={downlinkBatchBusy}
          askConfirm={askConfirm}
          rescheduleDownlink={rescheduleDownlink}
          resendDownlink={resendDownlink}
          resendAllFailed={resendAllFailed}
          cancelAllFailed={cancelAllFailed}
          onRefreshDownlinks={loadDownlinks}
          cancelDownlink={cancelDownlink}
          downlinkDetail={downlinkDetail}
          onCloseDetail={closeDownlinkDetail}
          cancelDownlinkPlan={cancelDownlinkPlan}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          copyXml={copyXml}
          downloadXml={downloadXml}
          linkedRoutingTab={linkedRoutingTab}
          highlightedRowKey={
            billReturnHighlight?.pageId === "downlinks"
              ? billReturnHighlight.rowKey
              : null
          }
        />
      )}

      {pageId === "cancellations" && (
        <CancellationsPage
          cancellations={cancellations}
          cancellationTotal={cancellationTotal}
          cancellationSummary={cancellationSummary}
          cancellationPage={cancellationPage}
          cancellationPageSize={cancellationPageSize}
          setCancellationPage={setCancellationPage}
          setCancellationPageSize={setCancellationPageSize}
          cancellationFilters={cancellationFilters}
          updateCancellationFilter={updateCancellationFilter}
          applyCancellationQuickFilter={applyCancellationQuickFilter}
          resetCancellationFilters={resetCancellationFilters}
          cancellationDetail={cancellationDetail}
          loadCancellationDetail={loadCancellationDetail}
          setCancellationDetail={closeCancellationDetail}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          onCopyXml={copyXml}
          highlightedRowKey={
            billReturnHighlight?.pageId === "cancellations"
              ? billReturnHighlight.rowKey
              : messageReturnHighlight?.pageId === "cancellations"
                ? messageReturnHighlight.rowKey
                : null
          }
        />
      )}

      {pageId === "trade-transfer" && (
        <TradeTransferPage
          refreshTick={tradeRefreshTick}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          copyXml={copyXml}
          downloadXml={downloadXml}
          showNotice={showNotice}
        />
      )}

      {pageId === "rediscount" && (
        <RediscountPage
          refreshTick={tradeRefreshTick}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          copyXml={copyXml}
          downloadXml={downloadXml}
          showNotice={showNotice}
        />
      )}

      {pageId === "scenario-factory" && (
        <ScenarioFactoryPage
          refreshTick={tradeRefreshTick}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          showNotice={showNotice}
        />
      )}

      {pageId === "load-test" && (
        <LoadTestPage
          refreshTick={tradeRefreshTick}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          showNotice={showNotice}
        />
      )}

      {pageId === "chaos-studio" && (
        <ChaosStudioPage
          refreshTick={tradeRefreshTick}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          onChaosChanged={refreshChaosOverview}
          showNotice={showNotice}
        />
      )}

      {pageId === "ai-hub" && (
        <AiHubPage
          refreshTick={tradeRefreshTick}
          onOpenBill={openBill}
          onChaosChanged={refreshChaosOverview}
          showNotice={showNotice}
        />
      )}


      {pageId === "trade-info" && (
        <TradeInfoPage
          tradeInfos={tradeInfos}
          tradeInfoTotal={tradeInfoTotal}
          tradeInfoSummary={tradeInfoSummary}
          tradeInfoPage={tradeInfoPage}
          tradeInfoPageSize={tradeInfoPageSize}
          setTradeInfoPage={setTradeInfoPage}
          setTradeInfoPageSize={setTradeInfoPageSize}
          tradeInfoFilters={tradeInfoFilters}
          updateTradeInfoFilter={updateTradeInfoFilter}
          applyTradeInfoQuickFilter={applyTradeInfoQuickFilter}
          resetTradeInfoFilters={resetTradeInfoFilters}
          tradeInfoDetail={tradeInfoDetail}
          tradeInfoDetailLoading={tradeInfoDetailLoading}
          loadTradeInfoDetail={loadTradeInfoDetail}
          onCloseTradeInfoDetail={closeTradeInfoDetail}
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          onOpenTradeValidationConfig={openTradeValidationConfig}
          tradeValidationMode={tradeValidationMode}
          tradeDocumentLimit={tradeDocumentLimit}
          onCopyXml={copyXml}
          highlightedRowKey={
            billReturnHighlight?.pageId === "trade-info"
              ? billReturnHighlight.rowKey
              : messageReturnHighlight?.pageId === "trade-info"
                ? messageReturnHighlight.rowKey
                : null
          }
        />
      )}


      {pageId === "reconciliation" && (
        <ReconciliationPage
          dayEndRunId={linkedFileRun}
          onOpenMessage={openMessage}
          onOpenBill={openBill}
          copyXml={copyXml}
          downloadXml={downloadXml}
          highlightedRowKey={
            billReturnHighlight?.pageId === "reconciliation"
              ? billReturnHighlight.rowKey
              : messageReturnHighlight?.pageId === "reconciliation"
                ? messageReturnHighlight.rowKey
                : null
          }
          fileJobs={fileJobs}
          fileTotal={fileTotal}
          fileBusinessDate={fileBusinessDate}
          fileDayIndex={fileDayIndex}
          selectFileBusinessDate={selectFileBusinessDate}
          currentBusinessDate={currentBusinessDate}
          refreshFileDays={loadFileDayIndex}
          fileGenerate={fileGenerate}
          setFileGenerate={setFileGenerate}
          fileDetail={fileDetail}
          setFileDetail={setFileDetail}
          fileOperationLoading={fileOperationLoading}
          generateFile={generateFile}
          retryFile={retryFile}
          transferFile={transferFile}
          importReconciliationFile={importReconciliationFile}
          generateDailyFileSet={generateDailyFileSet}
          loadFileDetail={loadFileDetail}
          loadFiles={loadFiles}
          reconciliationRuns={reconciliationRuns}
          reconciliationTotal={reconciliationTotal}
          reconciliationPage={reconciliationPage}
          reconciliationPageSize={reconciliationPageSize}
          setReconciliationPage={setReconciliationPage}
          setReconciliationPageSize={setReconciliationPageSize}
          reconciliationFilters={reconciliationFilters}
          setReconciliationFilters={setReconciliationFilters}
          reconciliationDetail={reconciliationDetail}
          setReconciliationDetail={setReconciliationDetail}
          loadReconciliations={loadReconciliations}
          loadReconciliationDetail={loadReconciliationDetail}
          rerunReconciliation={rerunReconciliation}
          handleReconciliationDifference={handleReconciliationDifference}
          batchHandleReconciliationDifferences={batchHandleReconciliationDifferences}
        />
      )}



      {pageId === "day-end" && (
        <DayEndPage
          dayEndRuns={dayEndRuns}
          dayEndPipeline={dayEndPipeline}
          dayEndTotal={dayEndTotal}
          dayEndPage={dayEndPage}
          dayEndPageSize={dayEndPageSize}
          setDayEndPage={setDayEndPage}
          setDayEndPageSize={setDayEndPageSize}
          dayEndFilters={dayEndFilters}
          setDayEndFilters={setDayEndFilters}
          dayEndDetail={dayEndDetail}
          dayEndLoading={dayEndLoading}
          dayEndExecuting={dayEndExecuting}
          dayEndBusinessDate={dayEndBusinessDate}
          currentBusinessDate={currentBusinessDate}
          businessDateInfo={businessDateInfo}
          automationSettings={automationSettings}
          maturityPromptRunning={savingParamKeys.includes("runMaturityPrompt")}
          onRunMaturityPrompt={runMaturityPromptNow}
          onOpenBusinessDateDialog={openBusinessDateDialog}
          dayEndScope={dayEndScope}
          setDayEndScope={setDayEndScope}
          dayEndSelectedJob={dayEndSelectedJob}
          dayEndLastRefreshed={dayEndLastRefreshed}
          dayEndTriggerOpen={dayEndTriggerOpen}
          setDayEndTriggerOpen={setDayEndTriggerOpen}
          selectDayEndJob={selectDayEndJob}
          selectDayEndRun={selectDayEndRun}
          triggerDayEnd={triggerDayEnd}
          retryDayEndRun={retryDayEndRun}
          cancelDayEndRun={cancelDayEndRun}
          dateControls={dayEndTopbarExtra}
        />
      )}



      {pageId === "business-initiation" && (
        <BusinessInitiationPage
          businessDate={currentBusinessDate}
          onOpenMessage={openMessage}
        />
      )}

      {pageId === "subjects" && (
        <SubjectsPage
          activeTab={subjectActiveTab}
          onTabChange={setSubjectActiveTab}
          linkedChannel={linkedChannel}
          businessDate={currentBusinessDate}
          systemStatus={businessDateInfo?.systemStatus ?? "SS00"}
          onRefreshSubjects={async () => {
            await loadMessages();
            emitAppEvent(APP_EVENTS.SUBJECTS_REFRESH);
          }}
          onOpenMessage={openMessage}
          subjectFilters={subjectFilters}
          updateSubjectFilter={updateSubjectFilter}
          setSubjectFilters={setSubjectFilters}
          applySubjectChannelFilter={applySubjectChannelFilter}
          applySubjectQuickFilter={applySubjectQuickFilter}
          resetSubjectFilters={resetSubjectFilters}
          settlementAccountFilters={settlementAccountFilters}
          updateSettlementAccountFilter={updateSettlementAccountFilter}
          setSettlementAccountFilters={setSettlementAccountFilters}
          subjectPage={subjectPage}
          subjectPageSize={subjectPageSize}
          setSubjectPage={setSubjectPage}
          setSubjectPageSize={setSubjectPageSize}
          subjectTotal={subjectTotal}
          settlementAccountPage={settlementAccountPage}
          settlementAccountPageSize={settlementAccountPageSize}
          setSettlementAccountPage={setSettlementAccountPage}
          setSettlementAccountPageSize={setSettlementAccountPageSize}
          settlementAccountTotal={settlementAccountTotal}
          ticketAccountFilters={ticketAccountFilters}
          updateTicketAccountFilter={updateTicketAccountFilter}
          setTicketAccountFilters={setTicketAccountFilters}
          ticketAccountPage={ticketAccountPage}
          ticketAccountPageSize={ticketAccountPageSize}
          setTicketAccountPage={setTicketAccountPage}
          setTicketAccountPageSize={setTicketAccountPageSize}
          ticketAccountTotal={ticketAccountTotal}
          eventFilters={eventFilters}
          updateEventFilter={updateEventFilter}
          setEventFilters={setEventFilters}
          eventPage={eventPage}
          eventPageSize={eventPageSize}
          setEventPage={setEventPage}
          setEventPageSize={setEventPageSize}
          eventTotal={eventTotal}
          eventMessageCodes={eventMessageCodes}
          subjectStats={subjectStats}
          businessEntities={businessEntities}
          loading={loading}
          sendSubjectNotification={sendSubjectNotification}
          deleteEnterpriseRecord={deleteEnterpriseRecord}
          enterpriseDetail={enterpriseDetail}
          enterpriseDetailLoading={enterpriseDetailLoading}
          loadEnterpriseDetail={loadEnterpriseDetail}
          clearEnterpriseDetail={clearEnterpriseDetail}
          highlightedRowKey={
            messageReturnHighlight?.pageId === "subjects"
              ? messageReturnHighlight.rowKey
              : billReturnHighlight?.pageId === "subjects"
                ? billReturnHighlight.rowKey
                : null
          }
        />
      )}


      {pageId === "exceptions" && (
        <ExceptionsPage
          failureTotal={failureTotal}
          failureSummary={failureSummary}
          failurePage={failurePage}
          failurePageSize={failurePageSize}
          setFailurePage={setFailurePage}
          setFailurePageSize={setFailurePageSize}
          failureFilters={failureFilters}
          updateFailureFilter={updateFailureFilter}
          applyFailureQuickFilter={applyFailureQuickFilter}
          resetFailureFilters={resetFailureFilters}
          messageCodeOptions={messageCodeOptions}
          channelOptions={channelOptions}
          protocolFailures={protocolFailures}
          selectedFailureId={selectedFailureId}
          setSelectedFailureId={setSelectedFailureId}
          onCloseDetail={() => setSelectedFailureId(null)}
          selectedFailure={selectedFailure}
          selectedFailureAttempts={selectedFailureAttempts}
          selectedFailureAttemptsLoading={selectedFailureAttemptsLoading}
          reprocessLoadingId={reprocessLoadingId}
          reprocessProtocolFailure={reprocessProtocolFailure}
          copyXml={copyXml}
          downloadXml={downloadXml}
          openMessage={openMessage}
          onOpenBill={openBill}
          highlightedRowKey={
            billReturnHighlight?.pageId === "exceptions"
              ? billReturnHighlight.rowKey
              : messageReturnHighlight?.pageId === "exceptions"
                ? messageReturnHighlight.rowKey
                : null
          }
        />
      )}

      {pageId === "messages" && (
        <MessagesPage
          autoRefresh={autoRefresh}
          setAutoRefresh={setAutoRefresh}
          loadMessages={loadMessages}
          messageFilters={messageFilters}
          updateMessageFilter={updateMessageFilter}
          onApplyQuickDateRange={(timeFrom, timeTo) => {
            const next = { ...messageFilters, timeFrom, timeTo };
            setMessageFilters(next);
            setAppliedMessageFilters(next);
            setMessageCursorReq({ cursorId: null, cursorDirection: "" });
            setMessageExactCount(false);
            setPendingNewMessagesCount(0);
            setMessagePage(0);
          }}
          messageCodeOptions={messageCodeOptions}
          channelOptions={channelOptions}
          setMessageFilters={setMessageFilters}
          onResetMessageFilters={() => {
            const empty = { ...EMPTY_MESSAGE_FILTERS };
            setMessageFilters(empty);
            setAppliedMessageFilters(empty);
            setMessageCursorReq({ cursorId: null, cursorDirection: "" });
            setMessageExactCount(false);
            setPendingNewMessagesCount(0);
            setMessagePage(0);
            if (window.location.hash.startsWith("#messages?")) {
              window.location.hash = "messages";
            }
          }}
          setMessagePage={(nextPage) => {
            setMessageCursorReq({ cursorId: null, cursorDirection: "" });
            setMessagePage(nextPage);
          }}
          messagePagingMeta={messagePagingMeta}
          onFirstMessagePage={() => {
            setMessageCursorReq({ cursorId: null, cursorDirection: "" });
            setPendingNewMessagesCount(0);
            setMessagePage(0);
          }}
          onPrevMessagePage={() => {
            if (messagePagingMeta.prevCursorId != null) {
              setMessageCursorReq({
                cursorId: messagePagingMeta.prevCursorId,
                cursorDirection: "PREV",
              });
              setMessagePage((current) => Math.max(0, current - 1));
            } else {
              setMessageCursorReq({ cursorId: null, cursorDirection: "" });
              setMessagePage((current) => Math.max(0, current - 1));
            }
          }}
          onNextMessagePage={() => {
            if (messagePagingMeta.nextCursorId != null) {
              setMessageCursorReq({
                cursorId: messagePagingMeta.nextCursorId,
                cursorDirection: "NEXT",
              });
              setMessagePage((current) => current + 1);
            } else {
              setMessageCursorReq({ cursorId: null, cursorDirection: "" });
              setMessagePage((current) => current + 1);
            }
          }}
          onLastMessagePage={() => {
            setMessageCursorReq({ cursorId: null, cursorDirection: "LAST" });
          }}
          onRequestExactMessageCount={() => setMessageExactCount(true)}
          pendingNewMessagesCount={pendingNewMessagesCount}
          onJumpToLatestMessages={() => {
            setPendingNewMessagesCount(0);
            setMessageCursorReq({ cursorId: null, cursorDirection: "" });
            if (messagePage === 0) {
              loadMessages();
            } else {
              setMessagePage(0);
            }
          }}
          messages={messages}
          selectedId={selectedId}
          setSelectedId={setSelectedId}
          onFocusMessage={focusMessageInList}
          focusedMessageId={focusedMessageId}
          focusedMessageToken={focusedMessageToken}
          onClearMessageFocus={clearFocusedMessage}
          messageReturn={messageReturn}
          onReturnFromMessage={returnFromMessage}
          onDismissMessageReturn={dismissMessageReturn}
          resolveOriginalMessageCode={resolveOriginalMessageCode}
          messageTotal={messageTotal}
          messagePage={messagePage}
          messagePageSize={messagePageSize}
          setMessagePageSize={(size) => {
            setMessageCursorReq({ cursorId: null, cursorDirection: "" });
            setMessagePageSize(size);
          }}
          dashboard={dashboard}
          statusCountMap={statusCountMap}
          messageRangeStart={messageRangeStart}
          messageRangeEnd={messageRangeEnd}
          detail={detail}
          detailLoading={detailLoading}
          detailOriginalMessageCode={detailOriginalMessageCode}
          loading={loading}
          sendAction={sendAction}
          copyXml={copyXml}
          downloadXml={downloadXml}
          conversation={conversation}
          onOpenBill={openBill}
          onOpenOriginalMessage={openOriginalMessage}
          highlightedRowKey={
            messageReturnHighlight?.pageId === "messages"
              ? messageReturnHighlight.rowKey
              : billReturnHighlight?.pageId === "messages"
                ? billReturnHighlight.rowKey
                : null
          }
        />
      )}

      {pageId === "bills" && (
        <BillsPage
          autoRefresh={autoRefresh}
          setAutoRefresh={setAutoRefresh}
          loadBills={loadBills}
          billFilters={billFilters}
          updateBillFilter={updateBillFilter}
          applyBillQuickFilter={applyBillQuickFilter}
          resetBillFilters={resetBillFilters}
          setBillFilters={setBillFilters}
          setBillPage={(nextPage) => {
            setBillCursorReq({
              cursorId: null,
              cursorCreatedAt: null,
              cursorDirection: "",
            });
            setBillPage(nextPage);
          }}
          billPagingMeta={billPagingMeta}
          onFirstBillPage={() => {
            setBillCursorReq({
              cursorId: null,
              cursorCreatedAt: null,
              cursorDirection: "",
            });
            setPendingNewBillsCount(0);
            setBillPage(0);
          }}
          onPrevBillPage={() => {
            if (
              billPagingMeta.prevCursorId != null &&
              billPagingMeta.prevCursorCreatedAt
            ) {
              setBillCursorReq({
                cursorId: billPagingMeta.prevCursorId,
                cursorCreatedAt: billPagingMeta.prevCursorCreatedAt,
                cursorDirection: "PREV",
              });
              setBillPage((current) => Math.max(0, current - 1));
            } else {
              setBillCursorReq({
                cursorId: null,
                cursorCreatedAt: null,
                cursorDirection: "",
              });
              setBillPage((current) => Math.max(0, current - 1));
            }
          }}
          onNextBillPage={() => {
            if (
              billPagingMeta.nextCursorId != null &&
              billPagingMeta.nextCursorCreatedAt
            ) {
              setBillCursorReq({
                cursorId: billPagingMeta.nextCursorId,
                cursorCreatedAt: billPagingMeta.nextCursorCreatedAt,
                cursorDirection: "NEXT",
              });
              setBillPage((current) => current + 1);
            } else {
              setBillCursorReq({
                cursorId: null,
                cursorCreatedAt: null,
                cursorDirection: "",
              });
              setBillPage((current) => current + 1);
            }
          }}
          onLastBillPage={() => {
            setBillCursorReq({
              cursorId: null,
              cursorCreatedAt: null,
              cursorDirection: "LAST",
            });
          }}
          onRequestExactBillCount={() => setBillExactCount(true)}
          pendingNewBillsCount={pendingNewBillsCount}
          onJumpToLatestBills={() => {
            setPendingNewBillsCount(0);
            setBillCursorReq({
              cursorId: null,
              cursorCreatedAt: null,
              cursorDirection: "",
            });
            if (billPage === 0) {
              loadBills();
            } else {
              setBillPage(0);
            }
          }}
          bills={bills}
          billTotal={billTotal}
          billPage={billPage}
          billPageSize={billPageSize}
          setBillPageSize={(size) => {
            setBillCursorReq({
              cursorId: null,
              cursorCreatedAt: null,
              cursorDirection: "",
            });
            setPendingNewBillsCount(0);
            setBillPageSize(size);
            setBillPage(0);
          }}
          billStatusCounts={billStatusCounts}
          billSummary={billSummary}
          billLoading={billLoading}
          selectedBillId={selectedBillId}
          selectedBillSnapshot={selectedBillSnapshot}
          setSelectedBillId={setSelectedBillId}
          focusedBillId={focusedBillId}
          onClearBillFocus={clearFocusedBill}
          billReturn={billReturn}
          onReturnFromBill={returnFromBill}
          onDismissBillReturn={dismissBillReturn}
          billConversation={billConversation}
          billConversationLoading={billConversationLoading}
          onOpenMessage={openBillMessageDrawer}
          onOpenMessageInPage={openMessage}
          onOpenRelatedMessages={openRelatedMessagesByPackage}
          onCloseMessage={closeBillMessageDrawer}
          messageDrawerOpen={billMessageDrawerId !== null}
          messageDrawerId={billMessageDrawerId}
          messageDrawerDetail={billMessageDrawerDetail}
          messageDrawerOriginalMessageCode={
            billMessageDrawerDetail
              ? resolveOriginalMessageCode(billMessageDrawerDetail.message)
              : null
          }
          messageDrawerLoading={billMessageDrawerLoading}
          messageDrawerError={billMessageDrawerError}
          loading={loading}
          sendAction={sendAction}
          copyXml={copyXml}
          downloadXml={downloadXml}
          highlightedRowKey={
            messageReturnHighlight?.pageId === "bills"
              ? messageReturnHighlight.rowKey
              : null
          }
        />
      )}

      {pageId === "business-flows" && <BusinessFlowsPage />}

      {ENABLE_COMMAND_CENTER && pageId === "command-center" && (
        <CommandCenterPage
          onOpenBill={openBill}
          onOpenMessage={openMessage}
          onNavigatePage={(pageId) => {
            window.location.hash = pageId;
          }}
        />
      )}

      {pageId === "security" && (
        <SecurityPage
          linkedChannel={linkedChannel}
          verifyInboundSignature={verifyInboundSignature}
          requireCertificateBinding={requireCertificateBinding}
          requireLogin={requireLogin}
          requirePkmRegistration={requirePkmRegistration}
          onCopyText={copyXml}
        />
      )}

      {pageId === "public-control" && (
        <PublicControlPage
          businessDate={currentBusinessDate}
          linkedChannel={linkedChannel}
          onCopyXml={copyXml}
        />
      )}

      {pageId === "parameter-config" && (
        <ParameterConfigPage
          validateMessageLength={validateMessageLength}
          validateReportedEnterprise={validateReportedEnterprise}
          verifyInboundSignature={verifyInboundSignature}
          requireCertificateBinding={requireCertificateBinding}
          requireLogin={requireLogin}
          requirePkmRegistration={requirePkmRegistration}
          daytimeStart={daytimeStart}
          daytimeEnd={daytimeEnd}
          settlementCutoff={settlementCutoff}
          tableFontSize={tableFontSize}
          fontOffsetPx={fontOffsetPx}
          monitorIntervalSeconds={monitorIntervalSeconds}
          tradeValidationMode={tradeValidationMode}
          tradeDocumentLimit={tradeDocumentLimit}
          tradeValidationModes={tradeValidationModes}
          automationSettings={automationSettings}
          loading={savingParamKeys.length > 0}
          savingKey={savingParamKeys[0] ?? null}
          savingKeys={savingParamKeys}
          onToggle={toggleMessageLengthValidation}
          onToggleReportedEnterprise={toggleReportedEnterpriseValidation}
          onToggleVerifyInboundSignature={toggleVerifyInboundSignature}
          onToggleRequireCertificateBinding={toggleRequireCertificateBinding}
          onToggleRequireLogin={toggleRequireLogin}
          onToggleRequirePkmRegistration={toggleRequirePkmRegistration}
          onBusinessWindowChange={updateBusinessWindow}
          onTableFontSizeChange={updateTableFontSize}
          onFontOffsetChange={updateFontOffset}
          onMonitorIntervalChange={updateMonitorInterval}
          onTradeValidationChange={updateTradeValidation}
          onToggleDayEnd={toggleDayEndAutomation}
          onToggleMaturityPrompt={toggleMaturityPromptAutomation}
          onRunMaturityPrompt={runMaturityPromptNow}
        />
      )}
    </Suspense>
  );

  return (
    <BusinessDateProvider
      businessDate={currentBusinessDate}
      actualDate={businessDateInfo?.actualDate}
    >
      <AppLayout
        activePage={activePage}
        pageDefinition={activePageDefinition}
        protocolFailureCount={failureSummary.unresolved ?? 0}
        pendingApprovalCount={
          isPageActive("response-policies")
            ? pendingApprovals.length
            : sidebarPendingApprovalCount
        }
        downlinkFailedCount={downlinkStatusCounts.FAILED ?? 0}
        chaosOverview={chaosOverview}
        chaosEmergencyStopping={chaosEmergencyStopping}
        onEmergencyStopChaos={handleGlobalEmergencyStopChaos}
        activeGuardNotices={activeGuardNotices}
        monitorIntervalSeconds={monitorIntervalSeconds}
        environmentName={environmentName}
        databaseLabel={databaseLabel}
        databaseSchema={databaseSchema}
        businessDateInfo={businessDateInfo}
        onBusinessDateClick={openBusinessDateDialog}
        businessDateAdjusting={businessDateAdjusting}
        autoRefresh={autoRefresh}
        onAutoRefreshChange={setAutoRefresh}
        density={density}
        onDensityChange={handleDensityChange}
        uiRouteMode={uiRouteMode}
        onUiRouteModeChange={handleUiRouteModeChange}
        loading={loading || manualRefreshing}
        onRefresh={refreshActivePage}
        onPrefetchPage={prefetchPage}
        onSearchNavigate={navigateFromSearch}
        searchGuide={searchGuide}
        onCloseSearchGuide={() => setSearchGuide(null)}
        notices={notices}
        onDismissNotice={dismissNotice}
        loadError={loadError}
        onRetryLoad={() => {
          setLoadError(null);
          refreshActivePage();
        }}
        onDismissLoadError={dismissLoadError}
        splitActive={Boolean(splitPage)}
        splitPage={splitPage}
        onEnableSplitDefault={handleEnableSplitDefault}
        onDisableSplit={handleDisableSplit}
        onApplySplitPreset={handleApplySplitPreset}
        onSwapSplitPanes={handleSwapSplitPanes}
        demoTheaterOpen={demoTheaterOpen}
        onToggleDemoTheater={handleToggleDemoTheater}
      >
        {splitPage ? (
          <SplitWorkspaceShell
            leftPage={activePage}
            rightPage={splitPage}
            splitRatio={splitRatio}
            onSplitRatioChange={handleSplitRatioChange}
            onChangeLeftPage={handleChangeLeftPage}
            onChangeRightPage={handleChangeRightPage}
            onSwapPanes={handleSwapSplitPanes}
            onCloseSplit={handleDisableSplit}
            leftContent={renderPageContent(activePage)}
            rightContent={renderPageContent(splitPage)}
          />
        ) : (
          renderPageContent(activePage)
        )}
        <BusinessDateDialog
          open={businessDateDialogOpen}
          info={businessDateInfo}
          busy={businessDateAdjusting}
          onClose={closeBusinessDateDialog}
          onConfirm={confirmBusinessDateAdjustment}
        />
        <SystemDialog
          dialog={dialog}
          onCancel={handleDialogCancel}
          onConfirm={handleDialogConfirm}
        />
        {ENABLE_DEMO_THEATER && (
          <DemoStoryteller
            open={demoTheaterOpen}
            onClose={handleCloseDemoTheater}
            onNavigateStep={handleDemoNavigateStep}
            onRunStepAction={handleDemoRunStepAction}
            onForgeDemoBill={handleDemoForgeBill}
          />
        )}
      </AppLayout>
    </BusinessDateProvider>
  );
}

export default App;
