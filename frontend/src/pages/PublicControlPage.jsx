import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import "../styles/publicControl.css";
import "../styles/security.css";
import { copyTextSafe } from "../utils/clipboard";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import { CHANNEL_TYPE_LABELS } from "./subjects/subjectLabels";
import { DatePicker } from "../components/DatePicker";
import { CryptoSignatureXRayModal } from "../components/CryptoSignatureXRay";
import { FilterCombobox } from "../components/FilterCombobox";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { PaginationBar } from "../components/PaginationBar";
import { SideDrawer } from "../components/SideDrawer";
import { StatusPill } from "../components/StatusPill";
import { TimeCell } from "../components/TimeCell";
import {
  MESSAGE_LABELS,
  SEND_LABELS,
  STATUS_LABELS,
} from "../constants/labels";
import {
  formatTime,
  messageTypeCode,
} from "../utils/formatters";
import {
  recordAchievementStep,
  unlockAchievement,
} from "../utils/achievements";

import {
  CCM001,
  CCM002,
  CCM005,
  CCM006,
  CCM007,
  CCM008,
  CCM009,
  CCM010,
  ALLOWED_FREE_FORMAT_SUFFIXES,
  CCM013,
  CCM014,
  MAX_ROWS,
  MAX_NOTICE_CONTENT_LENGTH,
  MAX_QUERY_CONTENT_LENGTH,
  MAX_EXTENSION_NAME_LENGTH,
  MAX_EXTENSION_VALUE_LENGTH,
  DEFAULT_NOTICE_CONTENT,
  defaultEightDigitId,
  CHANGE_TYPE_OPTIONS,
  EFFECTIVE_TYPE_OPTIONS,
  MEM_SYS_STATUS_OPTIONS,
  MEM_SYS_STATUS_LABELS,
  SESSION_ACTION_OPTIONS,
  SESSION_STATUS_LABELS,
  CHANNEL_STATUS_LABELS,
  compareTimeDesc,
  evaluateChannelCcmStatus,
  CERTIFICATE_CHANGE_TYPE_OPTIONS,
  CERTIFICATE_SCOPE_OPTIONS,
  CERTIFICATE_STATUS_LABELS,
  CERTIFICATE_TAB_DOWN,
  CERTIFICATE_TAB_UP,
  FREE_FORMAT_TAB_UP,
  FREE_FORMAT_TAB_DOWN,
  UPLINK_ATTACHMENT_MAX_LENGTH,
  DOWNLINK_ATTACHMENT_MAX_LENGTH,
  isSupplyChainChannelType,
  isPlatformChannelType,
  defaultParticipantForChannel,
  isValidIsoDate,
  defaultHolidayMarkForDate,
  validateTypedCommonDataValue,
  validateFreeFormatParticipant,
  validateFreeFormatAttachment,
  formatDownlinkSendNotice,
  DATA_TYPE_LABELS,
  DATA_TYPE_OPTIONS,
  HOLIDAY_OPTIONS,
  emptyBusinessDay,
  addDays,
  emptyCommonData,
  dataTypeLabel,
  targetOptions,
  freeFormatReceiverOptions,
  codeOptions,
  messageDirectionKind,
  messageReceiverLabel,
  emptyNotifiedChannel,
  emptyExtension,
  sendLabel,
  certificateStatusLabel,
  shortFingerprint,
  formatCertificateTime,
  copyText,
  downloadXml,
} from "./publicControl/publicControlHelpers";

export function PublicControlPage({ businessDate, linkedChannel, onCopyXml }) {
  const defaultBusinessDate = businessDate || "";
  const [targets, setTargets] = useState([]);
  const [messages, setMessages] = useState([]);
  const [activeDataTab, setActiveDataTab] = useState("certs");
  const [certViewMode, setCertViewMode] = useState("channel");
  const [channelQuery, setChannelQuery] = useState("");
  const [certStatusFilter, setCertStatusFilter] = useState("");
  const [sessionFilter, setSessionFilter] = useState("");
  const [faultFilter, setFaultFilter] = useState("");
  const [rawCertStatusFilter, setRawCertStatusFilter] = useState("");
  const [channelPage, setChannelPage] = useState(0);
  const [rawCertPage, setRawCertPage] = useState(0);
  const [certPageSize, setCertPageSize] = useState(10);
  const [selectedChannelCode, setSelectedChannelCode] = useState(null);
  const [channelDrawerOpen, setChannelDrawerOpen] = useState(false);
  const [showCertHistory, setShowCertHistory] = useState(false);
  const [recordKeyword, setRecordKeyword] = useState("");
  const [debouncedRecordKeyword, setDebouncedRecordKeyword] = useState("");
  const [recordTypeFilter, setRecordTypeFilter] = useState("ALL");
  const [recordDirFilter, setRecordDirFilter] = useState("ALL");
  const [copiedCertId, setCopiedCertId] = useState("");
  const copyCertTimerRef = useRef(null);
  const [messagePage, setMessagePage] = useState(0);
  const [messagePageSize, setMessagePageSize] = useState(10);
  const [messageTotal, setMessageTotal] = useState(0);
  const [commonDataCatalog, setCommonDataCatalog] = useState([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNoticeState] = useState("");
  const setNotice = useCallback((next) => {
    const text = String(next ?? "");
    setNoticeState(text);
    if (text.trim()) {
      emitAppEvent(APP_EVENTS.NOTIFY, { message: text });
    }
  }, []);
  const [notificationResult, setNotificationResult] = useState(null);
  const [dialogCode, setDialogCode] = useState(null);
  const [targetChannelCode, setTargetChannelCode] = useState("");
  const [businessDays, setBusinessDays] = useState([]);
  const [commonData, setCommonData] = useState([]);
  const [noticeContent, setNoticeContent] = useState("");
  const [statusType, setStatusType] = useState("FA00");
  const [notifiedChannels, setNotifiedChannels] = useState([]);
  const [extensions, setExtensions] = useState([]);
  const [submitting, setSubmitting] = useState(false);
  const [formError, setFormError] = useState("");
  const [detailOpen, setDetailOpen] = useState(false);
  const [detail, setDetail] = useState(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState("");
  const [selectedMessageId, setSelectedMessageId] = useState(null);
  const [certificates, setCertificates] = useState(null);
  const [certificateLoading, setCertificateLoading] = useState(false);
  const [certificateError, setCertificateError] = useState("");
  const [xrayTarget, setXrayTarget] = useState(null);
  const [certificateTab, setCertificateTab] = useState(CERTIFICATE_TAB_DOWN);
  const [certificateChangeType, setCertificateChangeType] = useState("CC00");
  const [certificateScope, setCertificateScope] = useState("SINGLE");
  const [rotateExchangeCertificate, setRotateExchangeCertificate] =
    useState(false);
  const [noticeScope, setNoticeScope] = useState("SINGLE");
  const [showNonDistributedCommonData, setShowNonDistributedCommonData] =
    useState(false);
  const [recentDownlinkQueries, setRecentDownlinkQueries] = useState([]);
  const [certificateResult, setCertificateResult] = useState(null);
  const [sessionActionType, setSessionActionType] = useState("TM00");
  const [sessionResult, setSessionResult] = useState(null);
  const [ffTab, setFfTab] = useState(FREE_FORMAT_TAB_UP);
  const [ffDownScope, setFfDownScope] = useState("SINGLE");
  const [ffDownReceiverParticipant, setFfDownReceiverParticipant] =
    useState("");
  const [ffSenderChannel, setFfSenderChannel] = useState("");
  const [ffSenderParticipant, setFfSenderParticipant] = useState("");
  const [ffReceiverChannel, setFfReceiverChannel] = useState("");
  const [ffReceiverParticipant, setFfReceiverParticipant] = useState("");
  const [ffContent, setFfContent] = useState("");
  const [ffAttachmentBase64, setFfAttachmentBase64] = useState("");
  const [ffFileSuffix, setFfFileSuffix] = useState("");
  const [queryChannel, setQueryChannel] = useState("");
  const [queryParticipant, setQueryParticipant] = useState("");
  const [responderChannel, setResponderChannel] = useState("");
  const [responderParticipant, setResponderParticipant] = useState("");
  const [queryDate, setQueryDate] = useState("");
  const [queryId, setQueryId] = useState("");
  const [queryContent, setQueryContent] = useState("");
  const [originalQueryInstanceId, setOriginalQueryInstanceId] = useState("");
  const [replyChannel, setReplyChannel] = useState("");
  const [replyParticipant, setReplyParticipant] = useState("");
  const [replyDate, setReplyDate] = useState("");
  const [replyId, setReplyId] = useState("");
  const [replyContent, setReplyContent] = useState("");
  const overviewRequestIdRef = useRef(0);
  const ccm010SyncRequestIdRef = useRef(0);

  const participantTargets = useMemo(
    () =>
      targets.filter((target) => {
        if (isPlatformChannelType(target?.channelType)) return false;
        const code = String(target?.participantCode ?? "").trim();
        return /^\d{9}$/.test(code) && code !== "000000000";
      }),
    [targets],
  );

  // 按《附录1：报文清单》，CCM.005 / CCM.007 / CCM.014 适用于 B,F,I,E，不含 R（供应链平台 MT05）
  const ccm007Targets = useMemo(
    () => targets.filter((target) => !isSupplyChainChannelType(target?.channelType)),
    [targets],
  );
  const ccm005Targets = ccm007Targets;
  const ccm014Targets = ccm007Targets;

  const activeCommonDataCatalog = useMemo(
    () =>
      showNonDistributedCommonData
        ? commonDataCatalog
        : commonDataCatalog.filter((entry) => entry.distributed !== false),
    [commonDataCatalog, showNonDistributedCommonData],
  );

  const targetByCode = useMemo(() => {
    const map = new Map();
    for (const target of targets) {
      if (target?.channelCode) {
        map.set(target.channelCode, target);
      }
    }
    return map;
  }, [targets]);

  useEffect(() => {
    const timer = setTimeout(() => {
      setDebouncedRecordKeyword(recordKeyword.trim());
    }, 250);
    return () => clearTimeout(timer);
  }, [recordKeyword]);

  const overviewMetaLoadedRef = useRef(false);

  const loadOverview = useCallback(
    async (
      page = messagePage,
      size = messagePageSize,
      typeFilter = recordTypeFilter,
      dirFilter = recordDirFilter,
      keyword = debouncedRecordKeyword,
      { messagesOnly = false } = {},
    ) => {
      const requestId = ++overviewRequestIdRef.current;
      setLoading(true);
      setError("");
      try {
        const messageParams = new URLSearchParams({
          page: String(page),
          size: String(size),
        });
        if (typeFilter && typeFilter !== "ALL") {
          messageParams.set("messageCode", typeFilter);
        }
        if (dirFilter && dirFilter !== "ALL") {
          messageParams.set("direction", dirFilter);
        }
        if (keyword && keyword.trim()) {
          messageParams.set("keyword", keyword.trim());
        }
        const needFullMeta = !messagesOnly || !overviewMetaLoadedRef.current;
        const [targetsResponse, messagesResponse, catalogResponse, queriesResponse] =
          await Promise.all([
            needFullMeta ? fetch("/api/public-control/targets") : Promise.resolve(null),
            fetch(`/api/public-control/messages?${messageParams.toString()}`),
            needFullMeta ? fetch("/api/public-control/common-data") : Promise.resolve(null),
            needFullMeta
              ? fetch("/api/public-control/queries/downlinks?limit=50")
              : Promise.resolve(null),
          ]);
        if (requestId !== overviewRequestIdRef.current) return;
        if (targetsResponse && !targetsResponse.ok) {
          throw new Error(`加载目标渠道失败：HTTP ${targetsResponse.status}`);
        }
        if (!messagesResponse.ok) {
          throw new Error(`加载发送记录失败：HTTP ${messagesResponse.status}`);
        }
        if (catalogResponse && !catalogResponse.ok) {
          throw new Error(`加载公共数据目录失败：HTTP ${catalogResponse.status}`);
        }
        const [nextTargets, nextMessages, nextCatalog, nextDownlinkQueries] =
          await Promise.all([
            targetsResponse ? targetsResponse.json() : Promise.resolve(null),
            messagesResponse.json(),
            catalogResponse ? catalogResponse.json() : Promise.resolve(null),
            queriesResponse && queriesResponse.ok
              ? queriesResponse.json()
              : Promise.resolve(null),
          ]);
        if (requestId !== overviewRequestIdRef.current) return;
        if (nextTargets !== null) {
          const safeTargets = Array.isArray(nextTargets) ? nextTargets : [];
          setTargets(safeTargets);
          setTargetChannelCode((current) => {
            if (current) return current;
            return safeTargets[0]?.channelCode ?? "";
          });
        }
        setMessages(Array.isArray(nextMessages?.records) ? nextMessages.records : []);
        setMessageTotal(Number(nextMessages?.total ?? 0));
        if (nextCatalog !== null) {
          setCommonDataCatalog(Array.isArray(nextCatalog) ? nextCatalog : []);
        }
        if (nextDownlinkQueries !== null) {
          setRecentDownlinkQueries(
            Array.isArray(nextDownlinkQueries) ? nextDownlinkQueries : [],
          );
        }
        if (needFullMeta) {
          overviewMetaLoadedRef.current = true;
        }
      } catch (exception) {
        if (requestId === overviewRequestIdRef.current) {
          setError(exception.message);
        }
      } finally {
        if (requestId === overviewRequestIdRef.current) {
          setLoading(false);
        }
      }
    },
    [
      messagePage,
      messagePageSize,
      recordTypeFilter,
      recordDirFilter,
      debouncedRecordKeyword,
    ],
  );

  useEffect(() => {
    loadOverview(
      messagePage,
      messagePageSize,
      recordTypeFilter,
      recordDirFilter,
      debouncedRecordKeyword,
      { messagesOnly: overviewMetaLoadedRef.current },
    );
  }, [
    loadOverview,
    messagePage,
    messagePageSize,
    recordTypeFilter,
    recordDirFilter,
    debouncedRecordKeyword,
  ]);

  useEffect(() => {
    setMessagePage(0);
  }, [recordTypeFilter, recordDirFilter, debouncedRecordKeyword]);

  const loadCertificates = useCallback(async () => {
    setCertificateLoading(true);
    setCertificateError("");
    try {
      const response = await fetch("/api/public-control/certificates");
      if (!response.ok) {
        throw new Error(`加载数字证书失败：HTTP ${response.status}`);
      }
      const body = await response.json();
      setCertificates({
        exchange: body?.exchange ?? null,
        bindings: Array.isArray(body?.bindings) ? body.bindings : [],
      });
    } catch (exception) {
      setCertificateError(exception.message);
    } finally {
      setCertificateLoading(false);
    }
  }, []);

  useEffect(() => {
    loadCertificates();
  }, [loadCertificates]);

  useEffect(() => {
    const handleRefresh = () => {
      loadOverview();
      loadCertificates();
    };
    window.addEventListener("public-control-refresh", handleRefresh);
    return () =>
      window.removeEventListener("public-control-refresh", handleRefresh);
  }, [loadOverview, loadCertificates]);

  const selectedTarget = targets.find(
    (target) => target.channelCode === targetChannelCode,
  );

  const certificateBindings = certificates?.bindings ?? [];
  const scopedCertificateBindings = linkedChannel
    ? certificateBindings.filter((binding) => binding.channelCode === linkedChannel)
    : certificateBindings;

  useEffect(() => {
    return () => {
      if (copyCertTimerRef.current) clearTimeout(copyCertTimerRef.current);
    };
  }, []);

  const handleCopyCertificateField = async (value, id) => {
    if (!value) return;
    await copyText(value);
    setCopiedCertId(id);
    if (copyCertTimerRef.current) clearTimeout(copyCertTimerRef.current);
    copyCertTimerRef.current = setTimeout(() => setCopiedCertId(""), 2000);
    emitAppEvent(APP_EVENTS.NOTIFY, {
      message: "已复制证书字段",
      tone: "success",
      variant: "pill",
    });
  };

  useEffect(() => {
    setChannelPage(0);
    setRawCertPage(0);
    if (linkedChannel) {
      setActiveDataTab("certs");
      setChannelQuery("");
      setCertStatusFilter("");
      setSessionFilter("");
      setFaultFilter("");
      setRawCertStatusFilter("");
      document
        .getElementById("ccm013-channel-certificates")
        ?.scrollIntoView();
    }
  }, [linkedChannel]);
  const activeCertificateByChannel = useMemo(() => {
    const result = new Map();
    for (const binding of certificateBindings) {
      if (binding.status === "ACTIVE") {
        result.set(binding.channelCode, binding);
      }
    }
    return result;
  }, [certificateBindings]);
  const selectedActiveCertificate =
    activeCertificateByChannel.get(targetChannelCode) ?? null;

  const allChannelSummaries = useMemo(() => {
    const map = new Map();
    const ensure = (channelCode, fallback = null) => {
      if (!map.has(channelCode)) {
        map.set(channelCode, {
          channelCode,
          channelName: fallback?.channelName || "",
          participantCode: fallback?.participantCode || "",
          channelType: fallback?.channelType || "",
          channelStatus: fallback?.channelStatus || "",
          memSysStatus: fallback?.memSysStatus ?? null,
          sessionStatus: fallback?.sessionStatus ?? "LOGGED_OUT",
          internal: Boolean(fallback?.internal),
          activeCert: null,
          latestCert: null,
          certHistory: [],
          latestTime: null,
        });
      }
      return map.get(channelCode);
    };

    for (const target of targets) {
      if (target?.channelCode) {
        ensure(target.channelCode, target);
      }
    }

    for (const binding of certificateBindings) {
      if (!binding?.channelCode) continue;
      const entry = ensure(binding.channelCode, binding);
      if (binding.channelName && !entry.channelName) {
        entry.channelName = binding.channelName;
      }
      entry.certHistory.push(binding);
      if (binding.status === "ACTIVE" && !entry.activeCert) {
        entry.activeCert = binding;
      }
    }

    const list = Array.from(map.values()).map((entry) => {
      entry.certHistory.sort((left, right) =>
        compareTimeDesc(
          left.revokedAt || left.boundAt || left.updatedAt,
          right.revokedAt || right.boundAt || right.updatedAt,
        ),
      );
      const latestCert = entry.activeCert ?? entry.certHistory[0] ?? null;
      const latestTime =
        entry.activeCert?.boundAt ||
        latestCert?.revokedAt ||
        latestCert?.boundAt ||
        latestCert?.updatedAt ||
        null;
      const ccmStatus = evaluateChannelCcmStatus({
        ...entry,
        latestCert,
      });
      return {
        ...entry,
        latestCert,
        latestTime,
        ccmStatus,
      };
    });

    list.sort((left, right) => {
      const timeDiff = compareTimeDesc(left.latestTime, right.latestTime);
      if (timeDiff !== 0) return timeDiff;
      return String(left.channelCode).localeCompare(String(right.channelCode));
    });
    return list;
  }, [targets, certificateBindings]);

  const scopedChannelSummaries = useMemo(
    () =>
      linkedChannel
        ? allChannelSummaries.filter(
            (item) => item.channelCode === linkedChannel,
          )
        : allChannelSummaries,
    [allChannelSummaries, linkedChannel],
  );

  const normalizedChannelQuery = channelQuery.trim().toLowerCase();

  const filteredChannelSummaries = useMemo(
    () =>
      scopedChannelSummaries.filter((item) => {
        if (certStatusFilter === "bound" && !item.ccmStatus.hasCert) {
          return false;
        }
        if (certStatusFilter === "unbound" && item.ccmStatus.hasCert) {
          return false;
        }
        if (certStatusFilter === "revoked" && !item.ccmStatus.isRevoked) {
          return false;
        }
        if (sessionFilter && item.sessionStatus !== sessionFilter) {
          return false;
        }
        if (faultFilter === "FA00" && !item.ccmStatus.isFaulted) {
          return false;
        }
        if (faultFilter === "NORMAL" && item.ccmStatus.isFaulted) {
          return false;
        }
        if (!normalizedChannelQuery) return true;
        return (
          String(item.channelCode ?? "")
            .toLowerCase()
            .includes(normalizedChannelQuery) ||
          String(item.channelName ?? "")
            .toLowerCase()
            .includes(normalizedChannelQuery)
        );
      }),
    [
      scopedChannelSummaries,
      certStatusFilter,
      sessionFilter,
      faultFilter,
      normalizedChannelQuery,
    ],
  );

  const filteredRawBindings = useMemo(
    () =>
      scopedCertificateBindings.filter((binding) => {
        if (rawCertStatusFilter && binding.status !== rawCertStatusFilter) {
          return false;
        }
        if (!normalizedChannelQuery) return true;
        return (
          String(binding.channelCode ?? "")
            .toLowerCase()
            .includes(normalizedChannelQuery) ||
          String(binding.channelName ?? "")
            .toLowerCase()
            .includes(normalizedChannelQuery) ||
          String(binding.certificateSerial ?? "")
            .toLowerCase()
            .includes(normalizedChannelQuery)
        );
      }),
    [scopedCertificateBindings, rawCertStatusFilter, normalizedChannelQuery],
  );

  const hasChannelFilters = Boolean(
    normalizedChannelQuery || certStatusFilter || sessionFilter || faultFilter,
  );
  const hasRawCertFilters = Boolean(
    normalizedChannelQuery || rawCertStatusFilter,
  );
  const hasActiveCertTabFilters =
    certViewMode === "channel" ? hasChannelFilters : hasRawCertFilters;

  const resetCertTabFilters = () => {
    setChannelQuery("");
    if (certViewMode === "channel") {
      setCertStatusFilter("");
      setSessionFilter("");
      setFaultFilter("");
      setChannelPage(0);
    } else {
      setRawCertStatusFilter("");
      setRawCertPage(0);
    }
  };

  const activeCertRowsCount =
    certViewMode === "channel"
      ? filteredChannelSummaries.length
      : filteredRawBindings.length;
  const activeCertScopedCount =
    certViewMode === "channel"
      ? scopedChannelSummaries.length
      : scopedCertificateBindings.length;
  const currentCertPage =
    certViewMode === "channel" ? channelPage : rawCertPage;
  const setCurrentCertPage =
    certViewMode === "channel" ? setChannelPage : setRawCertPage;
  const maxCertPage = Math.max(
    0,
    Math.ceil(activeCertRowsCount / certPageSize) - 1,
  );
  const safeCertPage = Math.min(currentCertPage, maxCertPage);
  const certRangeStart =
    activeCertRowsCount === 0 ? 0 : safeCertPage * certPageSize + 1;
  const certRangeEnd = Math.min(
    (safeCertPage + 1) * certPageSize,
    activeCertRowsCount,
  );

  useEffect(() => {
    if (currentCertPage > maxCertPage) {
      setCurrentCertPage(maxCertPage);
    }
  }, [currentCertPage, maxCertPage, setCurrentCertPage]);

  const pagedChannelSummaries = filteredChannelSummaries.slice(
    safeCertPage * certPageSize,
    (safeCertPage + 1) * certPageSize,
  );
  const pagedRawBindings = filteredRawBindings.slice(
    safeCertPage * certPageSize,
    (safeCertPage + 1) * certPageSize,
  );

  const scopedActiveCertChannelCount = scopedChannelSummaries.filter(
    (item) => item.ccmStatus.hasCert,
  ).length;
  const scopedLoggedInCount = scopedChannelSummaries.filter(
    (item) => item.ccmStatus.isLoggedIn,
  ).length;
  const scopedFaultCount = scopedChannelSummaries.filter(
    (item) => item.ccmStatus.isFaulted,
  ).length;

  const selectedChannelSummary = useMemo(
    () =>
      selectedChannelCode
        ? allChannelSummaries.find(
            (item) => item.channelCode === selectedChannelCode,
          ) ?? null
        : null,
    [allChannelSummaries, selectedChannelCode],
  );

  const openChannelDrawer = useCallback((channelCode) => {
    if (!channelCode) return;
    setDetailOpen(false);
    setSelectedChannelCode(channelCode);
    setChannelDrawerOpen(true);
    setShowCertHistory(false);
  }, []);

  const closeChannelDrawer = useCallback(() => {
    setChannelDrawerOpen(false);
    setSelectedChannelCode(null);
  }, []);

  const exchangeCertificate = certificates?.exchange ?? null;
  const downlinkQueries = useMemo(() => {
    if (recentDownlinkQueries.length > 0) {
      return recentDownlinkQueries;
    }
    return messages.filter(
      (message) =>
        message.messageCode === CCM009 && message.direction === "D",
    );
  }, [recentDownlinkQueries, messages]);
  const selectedOriginalQuery = useMemo(() => {
    const key = String(originalQueryInstanceId ?? "").trim();
    if (!key) return null;
    return downlinkQueries.find((item) => String(item.id) === key) ?? null;
  }, [downlinkQueries, originalQueryInstanceId]);
  const ccm013Up =
    dialogCode === CCM013 && certificateTab === CERTIFICATE_TAB_UP;
  const ccm013Down =
    dialogCode === CCM013 && certificateTab === CERTIFICATE_TAB_DOWN;
  const ccm008Up =
    dialogCode === CCM008 && ffTab === FREE_FORMAT_TAB_UP;
  const ccm008Down =
    dialogCode === CCM008 && ffTab === FREE_FORMAT_TAB_DOWN;
  const isValidNineDigitParticipant = (value) => {
    const exact = String(value ?? "").trim();
    return /^\d{9}$/.test(exact) && exact !== "000000000";
  };
  const isParsedDownlinkQuery = (item) =>
    Boolean(
      item &&
        item.id != null &&
        isValidNineDigitParticipant(item.receiverParticipantCode) &&
        item.queryId,
    );
  const resolveResponderParticipant = (queryMessage) => {
    const exact = String(queryMessage?.receiverParticipantCode ?? "").trim();
    if (isValidNineDigitParticipant(exact)) {
      return exact;
    }
    const target = participantTargets.find(
      (item) => item.channelCode === queryMessage?.receiverChannelCode,
    );
    return target?.participantCode ?? "";
  };
  const mergeDownlinkQueryView = useCallback((parsedView) => {
    if (!parsedView || parsedView.id == null) return;
    setRecentDownlinkQueries((prev) => {
      const targetId = String(parsedView.id);
      const exists = prev.some((item) => String(item.id) === targetId);
      if (exists) {
        return prev.map((item) =>
          String(item.id) === targetId ? parsedView : item,
        );
      }
      return [parsedView, ...prev];
    });
  }, []);
  const syncDownlinkQueryDetail = useCallback(
    (instanceId, syncId) => {
      const numericId = Number(String(instanceId ?? "").trim());
      if (!numericId || Number.isNaN(numericId) || numericId <= 0) return;
      fetch(`/api/public-control/queries/downlinks/${numericId}`)
        .then((res) => (res.ok ? res.json() : null))
        .then((parsedView) => {
          if (!parsedView || parsedView.id == null) return;
          mergeDownlinkQueryView(parsedView);
          if (syncId !== ccm010SyncRequestIdRef.current) return;
          if (parsedView.receiverChannelCode) {
            setReplyChannel(parsedView.receiverChannelCode);
          }
          const parsedParticipant = resolveResponderParticipant(parsedView);
          if (parsedParticipant) {
            setReplyParticipant(parsedParticipant);
          }
        })
        .catch(() => {});
    },
    [mergeDownlinkQueryView, participantTargets],
  );
  const dialogTitle =
    dialogCode === CCM001
      ? "发送 CCM001 营业日调整通知"
      : dialogCode === CCM002
        ? "发送 CCM002 基础数据变更通知"
        : dialogCode === CCM005
          ? "渠道上送 CCM005 登录/退出申请"
          : dialogCode === CCM007
            ? "发送 CCM007 强制退出登录通知"
          : dialogCode === CCM008
            ? ccm008Down
              ? "票交所发送 CCM008 自由格式信息（下行）"
              : "渠道上送 CCM008 自由格式信息（上行）"
            : dialogCode === CCM009
              ? "上送 CCM009 业务查询"
              : dialogCode === CCM010
                ? "上送 CCM010 业务查复"
                : dialogCode === CCM013
                  ? ccm013Up
                    ? "渠道上送 CCM013 数字证书绑定通知"
                    : "发送 CCM013 数字证书绑定通知"
                  : "发送 CCM014 故障通知";

  const openDialog = (messageCode, prefill = null) => {
    if (
      messageCode !== CCM005 &&
      messageCode !== CCM007 &&
      messageCode !== CCM008 &&
      messageCode !== CCM013 &&
      messageCode !== CCM014 &&
      !defaultBusinessDate
    ) {
      setNotice("票交所业务日期尚未加载，请稍后重试");
      return;
    }
    // 默认选内部虚拟渠道，避免直接提交默认值时登记真实下行；没有内部渠道时再回退首个渠道。
    const internalTarget = targets.find((target) => target.internal);
    const defaultTarget = internalTarget ?? targets[0];
    const secondTarget =
      targets.find((target) => target.channelCode !== defaultTarget?.channelCode) ??
      defaultTarget;
    setDialogCode(messageCode);
    setTargetChannelCode(prefill?.channelCode ?? defaultTarget?.channelCode ?? "");
    setFormError("");
    setNotice("");
    setNotificationResult(null);
    setCertificateResult(null);
    setSessionResult(null);
    if (messageCode === CCM001) {
      setNoticeScope("SINGLE");
      setBusinessDays([emptyBusinessDay(defaultBusinessDate)]);
      setCommonData([]);
      setNoticeContent("");
      setStatusType("FA00");
      setNotifiedChannels([]);
      setExtensions([]);
    } else if (messageCode === CCM002) {
      const distributedCatalog = commonDataCatalog.filter(
        (entry) => entry.distributed !== false,
      );
      setShowNonDistributedCommonData(false);
      setNoticeScope("SINGLE");
      setBusinessDays([]);
      setCommonData([
        emptyCommonData(
          distributedCatalog.length > 0 ? distributedCatalog : commonDataCatalog,
          defaultBusinessDate,
        ),
      ]);
      setNoticeContent("");
      setStatusType("FA00");
      setNotifiedChannels([]);
      setExtensions([]);
    } else if (messageCode === CCM005) {
      const nextAction = prefill?.sessionActionType ?? "TM00";
      const preferredTarget =
        nextAction === "TM01"
          ? ccm005Targets.find(
              (target) => target.sessionStatus === "LOGGED_IN" && target.internal,
            ) ??
            ccm005Targets.find((target) => target.sessionStatus === "LOGGED_IN") ??
            ccm005Targets.find((target) => target.internal) ??
            ccm005Targets[0] ??
            defaultTarget
          : ccm005Targets.find(
              (target) => target.sessionStatus !== "LOGGED_IN" && target.internal,
            ) ??
            ccm005Targets.find((target) => target.sessionStatus !== "LOGGED_IN") ??
            ccm005Targets.find((target) => target.internal) ??
            ccm005Targets[0] ??
            defaultTarget;
      setSessionActionType(nextAction);
      setTargetChannelCode(
        prefill?.channelCode ?? preferredTarget?.channelCode ?? "",
      );
      setBusinessDays([]);
      setCommonData([]);
      setNoticeContent("");
      setStatusType("FA00");
      setNotifiedChannels([]);
      setExtensions([]);
    } else if (messageCode === CCM008) {
      setBusinessDays([]);
      setCommonData([]);
      setNoticeContent("");
      setNotifiedChannels([]);
      setExtensions([]);
      setFfTab(prefill?.ffTab ?? FREE_FORMAT_TAB_UP);
      setFfDownScope("SINGLE");
      setFfDownReceiverParticipant(defaultParticipantForChannel(defaultTarget));
      setFfSenderChannel(defaultTarget?.channelCode ?? "");
      setFfSenderParticipant(defaultParticipantForChannel(defaultTarget));
      const hasDistinctSecond =
        secondTarget &&
        secondTarget.channelCode !== defaultTarget?.channelCode;
      setFfReceiverChannel(
        hasDistinctSecond ? secondTarget.channelCode : "000000",
      );
      setFfReceiverParticipant(
        hasDistinctSecond
          ? defaultParticipantForChannel(secondTarget)
          : "000000000",
      );
      setFfContent("业务联调测试自由格式信息");
      setFfAttachmentBase64("");
      setFfFileSuffix("");
    } else if (messageCode === CCM009) {
      setBusinessDays([]);
      setCommonData([]);
      setNoticeContent("");
      setNotifiedChannels([]);
      setExtensions([]);
      const firstParticipantTarget =
        participantTargets.find((item) => item.internal) ??
        participantTargets[0] ??
        null;
      const firstChannelCode = firstParticipantTarget?.channelCode ?? "";
      const firstParticipantCode = firstParticipantTarget?.participantCode ?? "";
      const otherInternalTarget =
        participantTargets.find(
          (item) => item.internal && item.channelCode !== firstChannelCode,
        ) ?? null;
      const sameChannelSecondParticipant =
        (firstParticipantTarget?.participants ?? []).find(
          (p) => p.participantCode && p.participantCode !== firstParticipantCode,
        ) ?? null;
      const fallbackSecondTarget =
        participantTargets.find(
          (item) =>
            item.channelCode !== firstChannelCode ||
            item.participantCode !== firstParticipantCode,
        ) ?? null;
      const secondChannelCode =
        otherInternalTarget?.channelCode ??
        (sameChannelSecondParticipant ? firstChannelCode : fallbackSecondTarget?.channelCode ?? "");
      const secondParticipantCode =
        otherInternalTarget?.participantCode ??
        sameChannelSecondParticipant?.participantCode ??
        fallbackSecondTarget?.participantCode ??
        "";
      setQueryChannel(firstChannelCode);
      setQueryParticipant(firstParticipantCode);
      setResponderChannel(secondChannelCode);
      setResponderParticipant(secondParticipantCode);
      setQueryDate(defaultBusinessDate);
      setQueryId(defaultEightDigitId());
      setQueryContent("请核对当日票据业务处理状态并予以查复。");
    } else if (messageCode === CCM010) {
      setBusinessDays([]);
      setCommonData([]);
      setNoticeContent("");
      setNotifiedChannels([]);
      setExtensions([]);
      const syncId = ++ccm010SyncRequestIdRef.current;
      const rawPrefillQuery = prefill?.originalQueryMessage ?? null;
      const matchedParsedQuery = rawPrefillQuery
        ? recentDownlinkQueries.find(
            (item) =>
              String(item.id) === String(rawPrefillQuery.id) &&
              isParsedDownlinkQuery(item),
          ) ?? null
        : null;
      const selectedQuery =
        matchedParsedQuery ??
        rawPrefillQuery ??
        downlinkQueries.find((item) => !item.replied) ??
        downlinkQueries[0] ??
        null;
      const defaultReplyTarget =
        participantTargets.find(
          (target) => target.channelCode === selectedQuery?.receiverChannelCode,
        ) ?? participantTargets[0] ?? null;
      setOriginalQueryInstanceId(selectedQuery ? String(selectedQuery.id) : "");
      setReplyChannel(
        selectedQuery?.receiverChannelCode ?? defaultReplyTarget?.channelCode ?? "",
      );
      setReplyParticipant(
        selectedQuery
          ? resolveResponderParticipant(selectedQuery) ||
              defaultReplyTarget?.participantCode ||
              ""
          : defaultReplyTarget?.participantCode ?? "",
      );
      if (rawPrefillQuery && !matchedParsedQuery && rawPrefillQuery.id) {
        syncDownlinkQueryDetail(rawPrefillQuery.id, syncId);
      } else if (!rawPrefillQuery) {
        // 主动点击“上送查复”时实时拉取最新已解析的下行 CCM.009 列表，
        // 避免外部系统刚发完查询或列表处于仅刷消息模式时误用未解析的 6 位渠道回退数据。
        fetch("/api/public-control/queries/downlinks?limit=50")
          .then((res) => (res.ok ? res.json() : null))
          .then((list) => {
            if (!Array.isArray(list) || list.length === 0) return;
            setRecentDownlinkQueries(list);
            if (syncId !== ccm010SyncRequestIdRef.current) return;
            const preferred =
              list.find((item) => !item.replied) ?? list[0] ?? null;
            if (!preferred) return;
            setOriginalQueryInstanceId(String(preferred.id));
            if (preferred.receiverChannelCode) {
              setReplyChannel(preferred.receiverChannelCode);
            }
            const parsedParticipant = resolveResponderParticipant(preferred);
            if (parsedParticipant) {
              setReplyParticipant(parsedParticipant);
            }
          })
          .catch(() => {});
      }
      setReplyDate(defaultBusinessDate);
      setReplyId(defaultEightDigitId());
      setReplyContent("已核对，相关业务已按规定处理完毕。");
    } else if (messageCode === CCM013) {
      const nextScope = prefill?.certificateScope ?? "SINGLE";
      const nextChangeType = prefill?.certificateChangeType ?? "CC00";
      setBusinessDays([]);
      setCommonData([]);
      setNoticeContent("");
      setStatusType("FA00");
      setNotifiedChannels([]);
      setExtensions([]);
      setCertificateTab(prefill?.certificateTab ?? CERTIFICATE_TAB_DOWN);
      setCertificateChangeType(nextChangeType);
      setCertificateScope(nextScope);
      setRotateExchangeCertificate(
        nextScope === "BROADCAST" && nextChangeType === "CC00",
      );
      setTargetChannelCode(
        prefill?.channelCode ?? defaultTarget?.channelCode ?? "",
      );
    } else if (messageCode === CCM014) {
      const nextStatusType = prefill?.statusType ?? "FA00";
      setBusinessDays([]);
      setCommonData([]);
      setNoticeContent("");
      setTargetChannelCode("");
      setStatusType(nextStatusType);
      const faultedEligible = ccm014Targets.filter(
        (item) => item.memSysStatus === "FA00",
      );
      const fallbackEligible =
        (nextStatusType === "FA01" && faultedEligible.length > 0
          ? faultedEligible[0]
          : ccm014Targets.find((item) => item.internal) ?? ccm014Targets[0]) ??
        defaultTarget;
      const presetCodes =
        Array.isArray(prefill?.channelCodes) && prefill.channelCodes.length > 0
          ? prefill.channelCodes
          : [fallbackEligible?.channelCode ?? ""];
      setNotifiedChannels(
        presetCodes.map((code) => emptyNotifiedChannel(code)),
      );
      setExtensions([]);
    } else {
      const loggedInTarget =
        ccm007Targets.find(
          (target) => target.sessionStatus === "LOGGED_IN" && target.internal,
        ) ??
        ccm007Targets.find((target) => target.sessionStatus === "LOGGED_IN") ??
        ccm007Targets.find((target) => target.internal) ??
        ccm007Targets[0] ??
        defaultTarget;
      setTargetChannelCode(
        prefill?.channelCode ?? loggedInTarget?.channelCode ?? "",
      );
      setBusinessDays([]);
      setCommonData([]);
      setNoticeContent(DEFAULT_NOTICE_CONTENT);
      setStatusType("FA00");
      setNotifiedChannels([]);
      setExtensions([]);
    }
  };

  const closeDialog = () => {
    if (submitting) return;
    setDialogCode(null);
    setFormError("");
  };

  const updateBusinessDay = (index, field, value) => {
    setBusinessDays((rows) =>
      rows.map((row, rowIndex) => {
        if (rowIndex !== index) return row;
        if (field === "date") {
          return {
            ...row,
            date: value,
            holidayMark: defaultHolidayMarkForDate(value),
          };
        }
        return { ...row, [field]: value };
      }),
    );
  };

  const updateCommonData = (index, field, value) => {
    setCommonData((rows) =>
      rows.map((row, rowIndex) => {
        if (rowIndex !== index) return row;
        const next = { ...row, [field]: value };
        if (field === "changeType" && value !== "CC00" && row.customMode) {
          next.customMode = false;
          const catalogSource =
            activeCommonDataCatalog.length > 0
              ? activeCommonDataCatalog
              : commonDataCatalog;
          const matchedClass = catalogSource.find(
            (entry) => entry.dataClass === row.dataClass,
          );
          const matchedItem = matchedClass?.items?.find(
            (item) => item.dataCode === row.dataCode,
          );
          if (!matchedItem) {
            const firstClass = catalogSource[0];
            const firstItem = firstClass?.items?.[0];
            next.dataClass = firstClass?.dataClass ?? "";
            next.dataCode = firstItem?.dataCode ?? "";
            next.dataType = firstItem?.dataType ?? "CT01";
            next.dataValue = firstItem?.sampleValue ?? "";
          } else {
            next.dataType = matchedItem.dataType ?? row.dataType;
          }
        }
        if (field === "customMode") {
          if (!value) {
            const catalogSource =
              activeCommonDataCatalog.length > 0
                ? activeCommonDataCatalog
                : commonDataCatalog;
            const matchedClass =
              catalogSource.find((entry) => entry.dataClass === row.dataClass) ??
              catalogSource[0];
            const matchedItem =
              matchedClass?.items?.find((item) => item.dataCode === row.dataCode) ??
              matchedClass?.items?.[0];
            next.dataClass = matchedClass?.dataClass ?? "";
            next.dataCode = matchedItem?.dataCode ?? "";
            next.dataType = matchedItem?.dataType ?? "CT01";
            next.dataValue = matchedItem?.sampleValue ?? "";
          }
        }
        if (field === "effectiveType" && value === "FT00") {
          next.effectiveDate = defaultBusinessDate;
        }
        if (field === "effectiveType" && value === "FT01") {
          if (
            !next.effectiveDate ||
            (defaultBusinessDate && next.effectiveDate < defaultBusinessDate)
          ) {
            next.effectiveDate = addDays(
              defaultBusinessDate,
              1,
              defaultBusinessDate,
            );
          }
        }
        if (field === "dataClass" && !next.customMode) {
          const selectedClass = commonDataCatalog.find(
            (entry) => entry.dataClass === value,
          );
          const firstItem = selectedClass?.items?.[0];
          next.dataCode = firstItem?.dataCode ?? "";
          next.dataType = firstItem?.dataType ?? "CT01";
          next.dataValue = firstItem?.sampleValue ?? "";
        }
        if (field === "dataCode" && !next.customMode) {
          const selectedClass = commonDataCatalog.find(
            (entry) => entry.dataClass === row.dataClass,
          );
          const selectedItem = selectedClass?.items?.find(
            (item) => item.dataCode === value,
          );
          next.dataType = selectedItem?.dataType ?? row.dataType;
          next.dataValue = selectedItem?.sampleValue ?? row.dataValue;
        }
        if (field === "dataType" && next.customMode) {
          if (value === "CT00" && !isValidIsoDate(next.dataValue)) {
            next.dataValue = defaultBusinessDate || "";
          }
        }
        return next;
      }),
    );
  };

  const addBusinessDay = () => {
    if (businessDays.length >= MAX_ROWS) return;
    setBusinessDays((rows) => {
      const last = rows[rows.length - 1];
      const nextDate = addDays(last?.date, 1, defaultBusinessDate);
      return [
        ...rows,
        {
          date: nextDate,
          holidayMark: defaultHolidayMarkForDate(nextDate),
        },
      ];
    });
  };

  const addCommonData = () => {
    if (commonData.length >= MAX_ROWS) return;
    setCommonData((rows) => {
      const usedKeys = new Set(
        rows.map(
          (row) =>
            `${String(row.dataClass ?? "").trim()}|${String(row.dataCode ?? "").trim()}|${String(row.dataType ?? "").trim()}`,
        ),
      );
      const catalogSource =
        activeCommonDataCatalog.length > 0
          ? activeCommonDataCatalog
          : commonDataCatalog;
      return [
        ...rows,
        emptyCommonData(catalogSource, defaultBusinessDate, usedKeys),
      ];
    });
  };

  const removeBusinessDay = (index) => {
    if (businessDays.length <= 1) return;
    setBusinessDays((rows) => rows.filter((_, rowIndex) => rowIndex !== index));
  };

  const removeCommonData = (index) => {
    if (commonData.length <= 1) return;
    setCommonData((rows) => rows.filter((_, rowIndex) => rowIndex !== index));
  };

  const updateNotifiedChannel = (index, channelCode) => {
    setNotifiedChannels((rows) =>
      rows.map((row, rowIndex) =>
        rowIndex === index ? { ...row, channelCode } : row,
      ),
    );
  };

  const addNotifiedChannel = () => {
    if (notifiedChannels.length >= MAX_ROWS) return;
    setNotifiedChannels((rows) => {
      const used = new Set(rows.map((row) => row.channelCode.trim()));
      const nextCandidate =
        (statusType === "FA01"
          ? ccm014Targets.find(
              (target) =>
                target.memSysStatus === "FA00" &&
                !used.has(target.channelCode),
            )
          : null) ??
        ccm014Targets.find((target) => !used.has(target.channelCode));
      if (!nextCandidate) {
        return rows;
      }
      return [...rows, emptyNotifiedChannel(nextCandidate.channelCode)];
    });
  };

  const removeNotifiedChannel = (index) => {
    if (notifiedChannels.length <= 1) return;
    setNotifiedChannels((rows) =>
      rows.filter((_, rowIndex) => rowIndex !== index),
    );
  };

  const updateExtension = (index, field, value) => {
    setExtensions((rows) =>
      rows.map((row, rowIndex) =>
        rowIndex === index ? { ...row, [field]: value } : row,
      ),
    );
  };

  const addExtension = () => {
    if (extensions.length >= MAX_ROWS) return;
    setExtensions((rows) => [...rows, emptyExtension()]);
  };

  const removeExtension = (index) => {
    setExtensions((rows) => rows.filter((_, rowIndex) => rowIndex !== index));
  };

  const submit = async (event) => {
    event.preventDefault();
    if (!dialogCode || submitting) return;
    if (dialogCode === CCM005) {
      await submitSessionAction();
      return;
    }
    if (dialogCode === CCM013) {
      if (certificateTab === CERTIFICATE_TAB_UP) {
        await submitCertificateAnnouncement();
      } else {
        await submitCertificateDownlink();
      }
      return;
    }
    if (dialogCode === CCM008) {
      if (ffTab === FREE_FORMAT_TAB_DOWN) {
        await submitFreeFormatDownlink();
      } else {
        await submitFreeFormat();
      }
      return;
    }
    if (dialogCode === CCM009) {
      await submitQuery();
      return;
    }
    if (dialogCode === CCM010) {
      await submitReply();
      return;
    }
    if (
      dialogCode !== CCM007 &&
      dialogCode !== CCM014 &&
      !defaultBusinessDate
    ) {
      setFormError("票交所业务日期尚未加载，请稍后重试");
      return;
    }
    const trimmedNoticeContent = noticeContent.trim();
    if (dialogCode === CCM007) {
      if (!targetChannelCode) {
        setFormError("请选择目标渠道");
        return;
      }
      if (isSupplyChainChannelType(selectedTarget?.channelType)) {
        setFormError("按附录1规范，供应链平台渠道（MT05）不适用 CCM.007.002 强制退出登录通知");
        return;
      }
      if (!trimmedNoticeContent) {
        setFormError("请填写强制退出原因");
        return;
      }
      if (trimmedNoticeContent.length > MAX_NOTICE_CONTENT_LENGTH) {
        setFormError(`强制退出原因不能超过 ${MAX_NOTICE_CONTENT_LENGTH} 字`);
        return;
      }
    }
    let normalizedBusinessDays = businessDays;
    if (dialogCode === CCM001) {
      if (noticeScope === "SINGLE" && !targetChannelCode) {
        setFormError("请选择目标渠道");
        return;
      }
      if (businessDays.length === 0) {
        setFormError("至少填写一条营业日明细");
        return;
      }
      const seenDates = new Set();
      normalizedBusinessDays = [];
      for (let i = 0; i < businessDays.length; i += 1) {
        const rowDate = String(businessDays[i]?.date ?? "").trim();
        const rowMark = String(businessDays[i]?.holidayMark ?? "0").trim();
        if (!isValidIsoDate(rowDate)) {
          setFormError(`第 ${i + 1} 条营业日期格式非法，必须为 yyyy-MM-dd`);
          return;
        }
        if (seenDates.has(rowDate)) {
          setFormError(`同一请求内不能重复填写营业日期：${rowDate}`);
          return;
        }
        seenDates.add(rowDate);
        if (rowMark !== "0" && rowMark !== "1") {
          setFormError(`第 ${i + 1} 条节假日标识必须为 0 或 1`);
          return;
        }
        normalizedBusinessDays.push({ date: rowDate, holidayMark: rowMark });
      }
    }
    let normalizedCommonData = [];
    if (dialogCode === CCM002) {
      if (noticeScope === "SINGLE" && !targetChannelCode) {
        setFormError("请选择目标渠道");
        return;
      }
      if (commonData.length === 0) {
        setFormError("至少填写一条公共数据变更明细");
        return;
      }
      const seenKeys = new Set();
      for (let i = 0; i < commonData.length; i += 1) {
        const row = commonData[i];
        const rowNo = i + 1;
        const dataClass = String(row.dataClass ?? "").trim();
        const dataCode = String(row.dataCode ?? "").trim();
        const dataType = String(row.dataType ?? "").trim();
        const dataValue = String(row.dataValue ?? "").trim();
        const effectiveType = String(row.effectiveType ?? "").trim();
        const effectiveDate =
          effectiveType === "FT00"
            ? defaultBusinessDate
            : String(row.effectiveDate ?? "").trim();
        if (!dataClass || dataClass.length > 8) {
          setFormError(`第 ${rowNo} 条公共数据类别代码长度必须为 1 至 8`);
          return;
        }
        if (!dataCode || dataCode.length > 8) {
          setFormError(`第 ${rowNo} 条公共数据代码长度必须为 1 至 8`);
          return;
        }
        if (!DATA_TYPE_LABELS[dataType]) {
          setFormError(`第 ${rowNo} 条公共数据类型必须为 CT00—CT04`);
          return;
        }
        if (!isValidIsoDate(effectiveDate)) {
          setFormError(`第 ${rowNo} 条生效日期格式非法，必须为 yyyy-MM-dd`);
          return;
        }
        if (
          effectiveType === "FT01" &&
          defaultBusinessDate &&
          effectiveDate < defaultBusinessDate
        ) {
          setFormError(
            `第 ${rowNo} 条指定日生效的生效日期不能早于当前营业日（${defaultBusinessDate}）`,
          );
          return;
        }
        const valueError = validateTypedCommonDataValue(dataType, dataValue);
        if (valueError) {
          setFormError(`第 ${rowNo} 条数据值校验失败：${valueError}`);
          return;
        }
        const dupKey = `${dataClass}|${dataCode}|${dataType}`;
        if (seenKeys.has(dupKey)) {
          setFormError(
            `同一请求内不能重复填写相同数据项：${dataClass} / ${dataCode}（${dataType}）`,
          );
          return;
        }
        seenKeys.add(dupKey);
        normalizedCommonData.push({
          changeType: row.changeType,
          effectiveType,
          effectiveDate,
          dataClass,
          dataCode,
          dataType,
          dataValue,
        });
      }
    }
    if (dialogCode === CCM014) {
      const channelCodes = notifiedChannels.map((row) =>
        row.channelCode.trim(),
      );
      if (
        channelCodes.length === 0 ||
        channelCodes.some((code) => !/^[0-9]{6}$/.test(code))
      ) {
        setFormError("被通知渠道代码必须为 6 位数字");
        return;
      }
      if (new Set(channelCodes).size !== channelCodes.length) {
        setFormError("同一请求内不能重复填写被通知渠道");
        return;
      }
      const scChannel = channelCodes.find((code) =>
        isSupplyChainChannelType(targetByCode.get(code)?.channelType),
      );
      if (scChannel) {
        setFormError(
          `按附录1规范，供应链平台渠道（MT05）不适用 CCM.014.002 故障通知：${scChannel}`,
        );
        return;
      }
    }
    for (let i = 0; i < extensions.length; i += 1) {
      const extName = String(extensions[i]?.name ?? "").trim();
      const extVal = String(extensions[i]?.value ?? "").trim();
      if (!extName || !extVal) {
        setFormError("扩展信息的属性名和属性值都必须填写");
        return;
      }
      if (extName.length > MAX_EXTENSION_NAME_LENGTH) {
        setFormError(
          `扩展属性名长度不能超过 ${MAX_EXTENSION_NAME_LENGTH} 字`,
        );
        return;
      }
      if (extVal.length > MAX_EXTENSION_VALUE_LENGTH) {
        setFormError(
          `扩展属性值长度不能超过 ${MAX_EXTENSION_VALUE_LENGTH} 字`,
        );
        return;
      }
    }
    setSubmitting(true);
    setFormError("");
    try {
      const normalizedExtensions = extensions.map((row) => ({
        name: row.name.trim(),
        value: row.value.trim(),
      }));
      let requestBody;
      if (dialogCode === CCM001) {
        requestBody = {
          messageCode: CCM001,
          deliveryScope: noticeScope,
          targetChannelCode: noticeScope === "SINGLE" ? targetChannelCode : "",
          businessDays: normalizedBusinessDays,
          extensions: normalizedExtensions,
        };
      } else if (dialogCode === CCM002) {
        requestBody = {
          messageCode: CCM002,
          deliveryScope: noticeScope,
          targetChannelCode: noticeScope === "SINGLE" ? targetChannelCode : "",
          commonData: normalizedCommonData,
          extensions: normalizedExtensions,
        };
      } else if (dialogCode === CCM014) {
        requestBody = {
          messageCode: CCM014,
          statusType,
          notifiedChannelCodes: notifiedChannels.map((row) =>
            row.channelCode.trim(),
          ),
          extensions: normalizedExtensions,
        };
      } else {
        requestBody = {
          messageCode: CCM007,
          targetChannelCode,
          noticeContent: trimmedNoticeContent,
          extensions: normalizedExtensions,
        };
      }
      const response = await fetch("/api/public-control/messages", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(requestBody),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(
          body.code ? `${body.code}：${body.message}` : body.message,
        );
      }
      setDialogCode(null);
      unlockAchievement("ccm-launcher", {
        context: `发送 ${body.messageCode ?? dialogCode ?? "CCM"}`,
      });
      const ccmStep =
        body.messageCode === CCM001
          ? "CCM001"
          : body.messageCode === CCM002
            ? "CCM002"
            : body.messageCode === CCM007
              ? "CCM007"
              : body.messageCode === CCM013
                ? "CCM013"
                : body.messageCode === CCM014
                  ? "CCM014"
                  : null;
      if (ccmStep) {
        recordAchievementStep("ccm-collector", ccmStep, `集齐 ${ccmStep}`);
      }
      if (body.messageCode === CCM007 || body.messageCode === CCM014) {
        const stateChange = body.messageCode === CCM007
          ? `渠道 ${body.targetChannelCode} 会话已置为强制退出（FORCED_OUT）`
          : `被通知渠道 ${notifiedChannels.map((row) => row.channelCode.trim()).join("、")} 的运行状态已置为${MEM_SYS_STATUS_LABELS[statusType] ?? statusType}（${statusType}）`;
        setNotificationResult({ ...body, stateChange });
      } else {
        setNotice(formatDownlinkSendNotice(body));
      }
      await loadOverview(0, messagePageSize);
      setMessagePage(0);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      setSubmitting(false);
    }
  };

  const buildCertificateExtensionPayload = () => {
    const result = [];
    for (const row of extensions) {
      const name = String(row?.name ?? "").trim();
      const value = String(row?.value ?? "").trim();
      if (!name || !value) {
        throw new Error("扩展信息的属性名和属性值都必须填写");
      }
      if (name.length > MAX_EXTENSION_NAME_LENGTH) {
        throw new Error(
          `扩展属性名长度不能超过 ${MAX_EXTENSION_NAME_LENGTH} 字`,
        );
      }
      if (value.length > MAX_EXTENSION_VALUE_LENGTH) {
        throw new Error(
          `扩展属性值长度不能超过 ${MAX_EXTENSION_VALUE_LENGTH} 字`,
        );
      }
      result.push({ name, value });
    }
    return result;
  };

  const submitCertificateDownlink = async () => {
    setFormError("");
    if (certificateScope === "SINGLE" && !targetChannelCode.trim()) {
      setFormError("请选择目标渠道");
      return;
    }
    let normalizedExtensions;
    try {
      normalizedExtensions = buildCertificateExtensionPayload();
    } catch (validationError) {
      setFormError(validationError.message);
      return;
    }
    setSubmitting(true);
    try {
      const requestBody = {
        messageCode: CCM013,
        deliveryScope: certificateScope,
        certificateChangeType,
        rotateExchangeCertificate:
          certificateChangeType === "CC00" ? rotateExchangeCertificate : false,
        targetChannelCode:
          certificateScope === "SINGLE" ? targetChannelCode : "",
        extensions: normalizedExtensions,
      };
      const response = await fetch("/api/public-control/messages", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(requestBody),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(
          body.code ? `${body.code}：${body.message}` : body.message,
        );
      }
      setDialogCode(null);
      unlockAchievement("ccm-launcher", {
        context: `发送 ${body.messageCode ?? dialogCode ?? "CCM"}`,
      });
      const ccmStep =
        body.messageCode === CCM001
          ? "CCM001"
          : body.messageCode === CCM002
            ? "CCM002"
            : body.messageCode === CCM007
              ? "CCM007"
              : body.messageCode === CCM013
                ? "CCM013"
                : body.messageCode === CCM014
                  ? "CCM014"
                  : null;
      if (ccmStep) {
        recordAchievementStep("ccm-collector", ccmStep, `集齐 ${ccmStep}`);
      }
      setNotice(
        `${body.messageCode}（${certificateChangeType}）：${body.resultMessage ?? ""}；报文实例 #${body.messageInstanceId}`,
      );
      await Promise.all([
        loadOverview(0, messagePageSize),
        loadCertificates(),
      ]);
      setMessagePage(0);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      setSubmitting(false);
    }
  };

  const submitSessionAction = async () => {
    setFormError("");
    setSessionResult(null);
    const channelCode = String(targetChannelCode ?? "").trim();
    if (!channelCode) {
      setFormError("请选择办理登录/退出的业务渠道");
      return;
    }
    if (isSupplyChainChannelType(selectedTarget?.channelType)) {
      setFormError(
        "按附录1规范，供应链平台渠道（MT05）不适用 CCM.005.002 登录/退出申请",
      );
      return;
    }
    let normalizedExtensions;
    try {
      normalizedExtensions = buildCertificateExtensionPayload();
    } catch (validationError) {
      setFormError(validationError.message);
      return;
    }
    const isLogout = sessionActionType === "TM01";
    const endpoint = isLogout
      ? "/api/channel-sessions/logout"
      : "/api/channel-sessions/login";
    setSubmitting(true);
    try {
      const response = await fetch(endpoint, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          channelCode,
          extensions: normalizedExtensions,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(
          body.code ? `${body.code}：${body.message}` : body.message,
        );
      }
      setSessionResult({ ...body, actionType: sessionActionType });
      unlockAchievement("ccm-launcher", {
        context: `渠道 ${body.channelCode} 发送 CCM.005.002（${sessionActionType}）`,
      });
      if (body.status === "COMPLETED" && !isLogout) {
        recordAchievementStep(
          "security-gate-master",
          "login",
          `渠道 ${body.channelCode} 完成 CCM.005 登录`,
        );
      }
      const actionLabel = isLogout ? "退出（TM01）" : "登录（TM00）";
      setNotice(
        body.status === "COMPLETED"
          ? `渠道 ${body.channelCode} 已发送 CCM.005.002 ${actionLabel}，票交所回 CCM.006.002（${body.ccm006ProcessCode ?? "R0I000000"} · ${body.ccm006ProcessMessage ?? "处理成功"}），当前会话：${SESSION_STATUS_LABELS[body.sessionStatus] ?? body.sessionStatus}`
          : `渠道 ${body.channelCode} 发送 CCM.005.002 ${actionLabel} 被拒绝（${body.status}）：${body.ccm006ProcessMessage ?? body.resultMessage ?? "请查看明细"}`,
      );
      await Promise.all([
        loadOverview(0, messagePageSize),
        loadCertificates(),
      ]);
      setMessagePage(0);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      setSubmitting(false);
    }
  };

  const submitCertificateAnnouncement = async () => {
    setSubmitting(true);
    setFormError("");
    setCertificateResult(null);
    try {
      if (!targetChannelCode) {
        throw new Error("请选择上送渠道");
      }
      const requestBody = {
        channelCode: targetChannelCode,
        changeType: certificateChangeType,
        extensions: buildCertificateExtensionPayload(),
      };
      const response = await fetch(
        "/api/public-control/certificates/announcements",
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(requestBody),
        },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(
          body.code ? `${body.code}：${body.message}` : body.message,
        );
      }
      setCertificateResult(body);
      unlockAchievement("ccm-launcher", {
        context: `渠道 ${body.channelCode} 上送 CCM.013.002`,
      });
      recordAchievementStep("ccm-collector", "CCM013", `渠道 ${body.channelCode} CCM.013`);
      if (body.processingStatus === "COMPLETED" && body.changeType === "CC00") {
        recordAchievementStep(
          "security-gate-master",
          "cert",
          `渠道 ${body.channelCode} 绑定 CCM.013 数字证书`,
        );
      }
      setNotice(
        body.processingStatus === "COMPLETED"
          ? `渠道 ${body.channelCode} 已上送 CCM.013.002（${body.changeType}），票交所确认 ${body.confirmationResultCode}：${body.confirmationResultMessage ?? "已确认"}`
          : `渠道 ${body.channelCode} 上送 CCM.013.002（${body.changeType}）被票交所拒绝，确认 ${body.confirmationResultCode}：${body.confirmationResultMessage ?? body.resultMessage}`,
      );
      await Promise.all([
        loadOverview(0, messagePageSize),
        loadCertificates(),
      ]);
      setMessagePage(0);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      setSubmitting(false);
    }
  };

  const handleAttachmentFileSelect = (event) => {
    const file = event.target.files?.[0];
    if (!file) return;
    setFormError("");
    const extMatch = /\.([^.]+)$/.exec(file.name);
    const ext = extMatch ? extMatch[1].trim().toLowerCase() : "";
    const maxLen =
      ffTab === FREE_FORMAT_TAB_DOWN
        ? DOWNLINK_ATTACHMENT_MAX_LENGTH
        : UPLINK_ATTACHMENT_MAX_LENGTH;
    const reader = new FileReader();
    reader.onload = () => {
      const result = String(reader.result ?? "");
      const commaIdx = result.indexOf(",");
      const base64 = commaIdx >= 0 ? result.slice(commaIdx + 1) : result;
      if (base64.length > maxLen) {
        setFormError(
          `所选文件 Base64 长度为 ${base64.length.toLocaleString()}，超过规范上限 ${maxLen.toLocaleString()} 字符`,
        );
        return;
      }
      if (!ext) {
        setFfAttachmentBase64("");
        setFfFileSuffix("");
        setFormError(
          "所选文件缺少扩展名，请重新选择带白名单扩展名的文件（支持 pdf/png/jpg/docx/xlsx/zip 等，最长 4 位）",
        );
        return;
      }
      if (!/^[a-z0-9]{1,4}$/.test(ext) || !ALLOWED_FREE_FORMAT_SUFFIXES.has(ext)) {
        setFfAttachmentBase64("");
        setFfFileSuffix("");
        setFormError(
          `所选文件扩展名「${ext}」不在公共控制分册白名单内（支持 pdf/png/jpg/docx/xlsx/zip 等，最长 4 位）`,
        );
        return;
      }
      setFfAttachmentBase64(base64);
      setFfFileSuffix(ext);
    };
    reader.onerror = () => {
      setFormError("读取本地附件文件失败，请重试或直接粘贴 Base64 文本");
    };
    reader.readAsDataURL(file);
    event.target.value = "";
  };

  const submitFreeFormatDownlink = async () => {
    setFormError("");
    const trimmedContent = ffContent.trim();
    if (!trimmedContent) {
      setFormError("自由格式正文内容（Cnts）不能为空");
      return;
    }
    if (trimmedContent.length > MAX_QUERY_CONTENT_LENGTH) {
      setFormError(`自由格式正文不能超过 ${MAX_QUERY_CONTENT_LENGTH} 字`);
      return;
    }
    if (ffDownScope === "SINGLE") {
      if (!targetChannelCode.trim()) {
        setFormError("请选择目标渠道");
        return;
      }
      const partError = validateFreeFormatParticipant(
        ffDownReceiverParticipant,
        { roleLabel: "接收方" },
      );
      if (partError) {
        setFormError(partError);
        return;
      }
    }
    const attCheck = validateFreeFormatAttachment(
      ffAttachmentBase64,
      ffFileSuffix,
      DOWNLINK_ATTACHMENT_MAX_LENGTH,
    );
    if (attCheck.error) {
      setFormError(attCheck.error);
      return;
    }
    let normalizedExtensions;
    try {
      normalizedExtensions = buildCertificateExtensionPayload();
    } catch (validationError) {
      setFormError(validationError.message);
      return;
    }
    setSubmitting(true);
    try {
      const response = await fetch("/api/public-control/messages", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          messageCode: CCM008,
          deliveryScope: ffDownScope,
          targetChannelCode:
            ffDownScope === "SINGLE" ? targetChannelCode.trim() : "",
          targetParticipantCode:
            ffDownScope === "SINGLE" ? ffDownReceiverParticipant.trim() : "",
          freeFormatContent: trimmedContent,
          attachmentBase64: attCheck.attachment,
          fileSuffix: attCheck.suffix,
          extensions: normalizedExtensions,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(
          body.code ? `${body.code}：${body.message}` : body.message,
        );
      }
      setDialogCode(null);
      unlockAchievement("ccm-launcher", {
        context: `发送 ${body.messageCode ?? dialogCode ?? "CCM"}`,
      });
      setNotice(formatDownlinkSendNotice(body));
      await loadOverview(0, messagePageSize);
      setMessagePage(0);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      setSubmitting(false);
    }
  };

  const submitFreeFormat = async () => {
    setFormError("");
    const trimmedContent = ffContent.trim();
    const senderChannel = ffSenderChannel.trim();
    const receiverChannel = ffReceiverChannel.trim();
    if (!senderChannel || !receiverChannel) {
      setFormError("请选择发起方渠道和接收方渠道");
      return;
    }
    if (receiverChannel === "999999") {
      setFormError("参与者只能发送点对点自由格式信息，不允许向 999999 广播");
      return;
    }
    const senderPartError = validateFreeFormatParticipant(ffSenderParticipant, {
      roleLabel: "发起方",
    });
    if (senderPartError) {
      setFormError(senderPartError);
      return;
    }
    const receiverPartError = validateFreeFormatParticipant(
      ffReceiverParticipant,
      {
        roleLabel: "接收方",
        isExchange: receiverChannel === "000000",
      },
    );
    if (receiverPartError) {
      setFormError(receiverPartError);
      return;
    }
    if (!trimmedContent) {
      setFormError("自由格式正文内容（Cnts）不能为空");
      return;
    }
    if (trimmedContent.length > MAX_QUERY_CONTENT_LENGTH) {
      setFormError(`自由格式正文不能超过 ${MAX_QUERY_CONTENT_LENGTH} 字`);
      return;
    }
    const attCheck = validateFreeFormatAttachment(
      ffAttachmentBase64,
      ffFileSuffix,
      UPLINK_ATTACHMENT_MAX_LENGTH,
    );
    if (attCheck.error) {
      setFormError(attCheck.error);
      return;
    }
    let normalizedExtensions;
    try {
      normalizedExtensions = buildCertificateExtensionPayload();
    } catch (validationError) {
      setFormError(validationError.message);
      return;
    }
    setSubmitting(true);
    try {
      const response = await fetch("/api/public-control/free-format", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          senderChannelCode: senderChannel,
          senderParticipantCode: ffSenderParticipant.trim() || null,
          receiverChannelCode: receiverChannel,
          receiverParticipantCode:
            receiverChannel === "000000"
              ? "000000000"
              : ffReceiverParticipant.trim() || null,
          content: trimmedContent,
          attachmentBase64: attCheck.attachment,
          fileSuffix: attCheck.suffix,
          extensions: normalizedExtensions,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(
          body.code ? `${body.code}：${body.message}` : body.message,
        );
      }
      setDialogCode(null);
      unlockAchievement("ccm-launcher", {
        context: `发送 ${body.messageCode ?? dialogCode ?? "CCM"}`,
      });
      const toExchange = receiverChannel === "000000";
      setNotificationResult({
        messageInstanceId: body.messageInstanceId,
        heading: body.status === "COMPLETED" ? "上行报文已受理" : "上行报文被拒绝",
        rejected: body.status !== "COMPLETED",
        deliveryNote:
          body.status === "COMPLETED"
            ? toExchange
              ? "接收方为票交所（000000），已返回 CIM.001 确认，按规范不转发第三方渠道"
              : "确认与转发由票交所按接收渠道路由自动投递（可在下方记录或异步下行页查看）"
            : "已返回失败确认，未生成转发任务",
        stateChange:
          body.status === "COMPLETED"
            ? toExchange
              ? `CCM.008.002 已受理（${ffSenderChannel} → 000000 票交所），已生成 CIM.001 确认（无第三方转发）`
              : `CCM.008.002 已受理（${ffSenderChannel} → ${receiverChannel}），已生成 CIM.001 确认与转发报文`
            : `CCM.008.002 被拒绝（${body.status}）：${body.resultMessage ?? "请查看 CIM.001 失败确认"}`,
      });
      await loadOverview(0, messagePageSize);
      setMessagePage(0);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      setSubmitting(false);
    }
  };

  const submitQuery = async () => {
    setFormError("");
    const qChannel = queryChannel.trim();
    const qParticipant = queryParticipant.trim();
    const rChannel = responderChannel.trim();
    const rParticipant = responderParticipant.trim();
    const qId = queryId.trim();
    if (!qChannel || !rChannel) {
      setFormError("请选择已登记机构参与者的查询方与查复方渠道");
      return;
    }
    if (
      !/^\d{9}$/.test(qParticipant) ||
      qParticipant === "000000000" ||
      !/^\d{9}$/.test(rParticipant) ||
      rParticipant === "000000000"
    ) {
      setFormError("查询方与查复方须填写有效的 9 位机构参与者代码（不支持平台渠道 000000000）");
      return;
    }
    if (qChannel === rChannel && qParticipant === rParticipant) {
      setFormError("查询方与查复方不能为同一参与机构");
      return;
    }
    if (!/^\d{8}$/.test(qId)) {
      setFormError("查询书号必须为 8 位数字");
      return;
    }
    const trimmedQueryContent = queryContent.trim();
    if (!trimmedQueryContent) {
      setFormError("查询内容不能为空");
      return;
    }
    if (trimmedQueryContent.length > MAX_QUERY_CONTENT_LENGTH) {
      setFormError(`查询内容不能超过 ${MAX_QUERY_CONTENT_LENGTH} 字`);
      return;
    }
    let normalizedExtensions;
    try {
      normalizedExtensions = buildCertificateExtensionPayload();
    } catch (validationError) {
      setFormError(validationError.message);
      return;
    }
    setSubmitting(true);
    try {
      const response = await fetch("/api/public-control/queries", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          queryChannelCode: qChannel,
          queryParticipantCode: qParticipant,
          responderChannelCode: rChannel,
          responderParticipantCode: rParticipant,
          queryDate: defaultBusinessDate || queryDate,
          queryId: qId,
          content: trimmedQueryContent,
          extensions: normalizedExtensions,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(
          body.code ? `${body.code}：${body.message}` : body.message,
        );
      }
      setDialogCode(null);
      unlockAchievement("ccm-launcher", {
        context: `发送 ${body.messageCode ?? dialogCode ?? "CCM"}`,
      });
      const ccmStep =
        body.messageCode === CCM001
          ? "CCM001"
          : body.messageCode === CCM002
            ? "CCM002"
            : body.messageCode === CCM007
              ? "CCM007"
              : body.messageCode === CCM013
                ? "CCM013"
                : body.messageCode === CCM014
                  ? "CCM014"
                  : null;
      if (ccmStep) {
        recordAchievementStep("ccm-collector", ccmStep, `集齐 ${ccmStep}`);
      }
      setNotificationResult({
        messageInstanceId: body.messageInstanceId,
        heading: body.status === "COMPLETED" ? "业务查询已受理" : "业务查询被拒绝",
        rejected: body.status !== "COMPLETED",
        deliveryNote:
          body.status === "COMPLETED"
            ? `已按查复方渠道 ${responderChannel} 路由转发（外部渠道自动登记异步下行）`
            : "已返回失败确认，未生成转发任务",
        stateChange:
          body.status === "COMPLETED"
            ? `CCM.009.002 业务查询已受理（书号 ${qId}），已生成 CIM.001 确认并转发查复方 ${responderChannel}`
            : `CCM.009.002 业务查询被拒绝（${body.status}）：${body.resultMessage ?? ""}`,
      });
      await loadOverview(0, messagePageSize);
      setMessagePage(0);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      setSubmitting(false);
    }
  };

  const submitReply = async () => {
    setFormError("");
    const parsedId = Number(originalQueryInstanceId);
    if (!parsedId || Number.isNaN(parsedId)) {
      setFormError("请选择或输入有效的原下行 CCM009 报文实例 ID");
      return;
    }
    const rChannel = replyChannel.trim();
    const rParticipant = replyParticipant.trim();
    const rId = replyId.trim();
    if (!rChannel) {
      setFormError("请选择已登记机构参与者的查复方渠道");
      return;
    }
    if (!/^\d{9}$/.test(rParticipant) || rParticipant === "000000000") {
      setFormError("查复方须填写有效的 9 位机构参与者代码（不支持平台渠道 000000000）");
      return;
    }
    if (!/^\d{8}$/.test(rId)) {
      setFormError("查复书号必须为 8 位数字");
      return;
    }
    const trimmedReplyContent = replyContent.trim();
    if (!trimmedReplyContent) {
      setFormError("查复内容不能为空");
      return;
    }
    if (trimmedReplyContent.length > MAX_QUERY_CONTENT_LENGTH) {
      setFormError(`查复内容不能超过 ${MAX_QUERY_CONTENT_LENGTH} 字`);
      return;
    }
    const effectiveReplyDate = defaultBusinessDate || String(replyDate ?? "").trim();
    if (!isValidIsoDate(effectiveReplyDate)) {
      setFormError("查复日期不能为空且必须为 yyyy-MM-dd");
      return;
    }
    if (
      selectedOriginalQuery?.queryDate &&
      effectiveReplyDate < selectedOriginalQuery.queryDate
    ) {
      setFormError(
        `查复日期不能早于原查询日期（${selectedOriginalQuery.queryDate}）`,
      );
      return;
    }
    const expectedRspnrParticipant = isValidNineDigitParticipant(
      selectedOriginalQuery?.receiverParticipantCode,
    )
      ? String(selectedOriginalQuery.receiverParticipantCode).trim()
      : "";
    if (
      selectedOriginalQuery?.receiverChannelCode &&
      (rChannel !== selectedOriginalQuery.receiverChannelCode ||
        (expectedRspnrParticipant && rParticipant !== expectedRspnrParticipant))
    ) {
      setFormError(
        `查复方必须与原查询 Rspnr（${selectedOriginalQuery.receiverChannelCode} / ${expectedRspnrParticipant || "-"}）完全一致`,
      );
      return;
    }
    let normalizedExtensions;
    try {
      normalizedExtensions = buildCertificateExtensionPayload();
    } catch (validationError) {
      setFormError(validationError.message);
      return;
    }
    setSubmitting(true);
    try {
      const response = await fetch("/api/public-control/replies", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          originalQueryInstanceId: parsedId,
          replyChannelCode: rChannel,
          replyParticipantCode: rParticipant,
          replyDate: effectiveReplyDate,
          replyId: rId,
          content: trimmedReplyContent,
          extensions: normalizedExtensions,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(
          body.code ? `${body.code}：${body.message}` : body.message,
        );
      }
      setDialogCode(null);
      unlockAchievement("ccm-launcher", {
        context: `发送 ${body.messageCode ?? dialogCode ?? "CCM"}`,
      });
      const ccmStep =
        body.messageCode === CCM001
          ? "CCM001"
          : body.messageCode === CCM002
            ? "CCM002"
            : body.messageCode === CCM007
              ? "CCM007"
              : body.messageCode === CCM013
                ? "CCM013"
                : body.messageCode === CCM014
                  ? "CCM014"
                  : null;
      if (ccmStep) {
        recordAchievementStep("ccm-collector", ccmStep, `集齐 ${ccmStep}`);
      }
      setNotificationResult({
        messageInstanceId: body.messageInstanceId,
        heading: body.status === "COMPLETED" ? "业务查复已受理" : "业务查复被拒绝",
        rejected: body.status !== "COMPLETED",
        deliveryNote:
          body.status === "COMPLETED"
            ? "已按原查询方渠道路由转发（外部渠道自动登记异步下行）"
            : "已返回失败确认，未生成转发任务",
        stateChange:
          body.status === "COMPLETED"
            ? `CCM.010.002 业务查复已受理（书号 ${replyId.trim()}），已生成 CIM.001 确认并转发原查询方`
            : `CCM.010.002 业务查复被拒绝（${body.status}）：${body.resultMessage ?? ""}`,
      });
      await loadOverview(0, messagePageSize);
      setMessagePage(0);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      setSubmitting(false);
    }
  };

  const detailRequestIdRef = useRef(0);

  useEffect(() => {
    if (!dialogCode) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape" && !submitting) {
        event.preventDefault();
        event.stopPropagation();
        setDialogCode(null);
        setFormError("");
      }
    };
    document.addEventListener("keydown", handleKeyDown, true);
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", handleKeyDown, true);
      document.body.style.overflow = previousOverflow;
    };
  }, [dialogCode, submitting]);

  const openDetail = async (messageInstanceId, { nested = false } = {}) => {
    if (!messageInstanceId) return;
    const requestId = ++detailRequestIdRef.current;
    if (!nested) {
      setChannelDrawerOpen(false);
    }
    setSelectedMessageId(messageInstanceId);
    setDetailOpen(true);
    setDetailLoading(true);
    setDetailError("");
    setDetail(null);
    try {
      const response = await fetch(`/api/messages/${messageInstanceId}`);
      if (requestId !== detailRequestIdRef.current) return;
      if (!response.ok) {
        throw new Error(`加载报文详情失败：HTTP ${response.status}`);
      }
      const data = await response.json();
      if (requestId !== detailRequestIdRef.current) return;
      setDetail(data);
    } catch (exception) {
      if (requestId !== detailRequestIdRef.current) return;
      setDetailError(exception.message);
    } finally {
      if (requestId === detailRequestIdRef.current) {
        setDetailLoading(false);
      }
    }
  };

  const closeDetail = () => {
    detailRequestIdRef.current += 1;
    setDetailOpen(false);
    setSelectedMessageId(null);
  };

  const renderExtensionSection = (stepNumber, placeholder = "例如 RemarkKey") => (
    <section className="form-section is-white">
      <div className="form-section-head">
        <div className="form-section-heading">
          <span className="form-section-num">{stepNumber}</span>
          <span className="form-section-title">扩展信息（ExtInfs，可选）</span>
        </div>
        <span className="form-section-note">
          填写时须同时提供属性名和属性值
        </span>
      </div>
      {extensions.length > 0 && (
        <div className="public-control-rows">
          {extensions.map((row, index) => (
            <div className="public-control-row" key={`ext-${index}`}>
              <label className="dialog-field">
                <span>属性名</span>
                <input
                  value={row.name}
                  maxLength={MAX_EXTENSION_NAME_LENGTH}
                  placeholder={placeholder}
                  onChange={(event) =>
                    updateExtension(index, "name", event.target.value)
                  }
                />
              </label>
              <label className="dialog-field is-wide">
                <span>属性值</span>
                <input
                  value={row.value}
                  maxLength={MAX_EXTENSION_VALUE_LENGTH}
                  placeholder="扩展属性值"
                  onChange={(event) =>
                    updateExtension(index, "value", event.target.value)
                  }
                />
              </label>
              <button
                type="button"
                className="ghost public-control-row-remove"
                onClick={() => removeExtension(index)}
              >
                删除
              </button>
            </div>
          ))}
        </div>
      )}
      <div className="toolbar public-control-row-tools">
        <button
          type="button"
          className="ghost"
          onClick={addExtension}
          disabled={extensions.length >= MAX_ROWS}
        >
          添加扩展信息
        </button>
        <span className="muted">
          {extensions.length > 0
            ? `已添加 ${extensions.length} 项扩展属性`
            : "不填写则不生成 ExtInfs 节点"}
        </span>
      </div>
    </section>
  );

  const onlineTargetsCount = targets.filter(
    (target) => target.sessionStatus === "LOGGED_IN",
  ).length;
  const forcedOutTargetsCount = targets.filter(
    (target) => target.sessionStatus === "FORCED_OUT",
  ).length;
  const faultTargets = targets.filter(
    (target) => target.memSysStatus === "FA00",
  );
  const totalActiveCertCount = certificateBindings.filter(
    (binding) => binding.status === "ACTIVE",
  ).length;

  const actionGroups = [
    {
      id: "notice",
      title: "系统通知与基础参数",
      badge: "票交所下行",
      actions: [
        {
          code: "CCM001",
          title: "营业日调整通知",
          dirLabel: "下行",
          dirTone: "status-info",
          description: "维护营业日与节假日日历，不推进业务日期",
          disabled: targets.length === 0 || !defaultBusinessDate || submitting,
          disabledReason: !defaultBusinessDate
            ? "票交所业务日期尚未加载"
            : "暂无可用目标渠道",
          onSelect: () => openDialog(CCM001),
        },
        {
          code: "CCM002",
          title: "基础数据变更通知",
          dirLabel: "下行",
          dirTone: "status-info",
          description: "新增、变更或撤销公共基础数据",
          disabled:
            targets.length === 0 ||
            commonDataCatalog.length === 0 ||
            !defaultBusinessDate ||
            submitting,
          disabledReason: !defaultBusinessDate
            ? "票交所业务日期尚未加载"
            : "公共数据目录或目标渠道尚未加载",
          onSelect: () => openDialog(CCM002),
        },
      ],
    },
    {
      id: "control",
      title: "渠道安全与运行管控",
      badge: "证书 / 登录 / 强退 / 故障",
      actions: [
        {
          code: "CCM013",
          title: "数字证书绑定通知",
          dirLabel: "双向",
          dirTone: "status-completed",
          description: "票交所下发证书，或渠道上送证书并取得确认",
          disabled: targets.length === 0 || submitting,
          disabledReason: "暂无可用目标渠道",
          onSelect: () => openDialog(CCM013),
        },
        {
          code: "CCM005",
          title: "登录/退出申请",
          dirLabel: "上行 + CCM006",
          dirTone: "status-pending",
          description: "代表渠道发起 TM00 登录或 TM01 退出，回 CCM.006 应答",
          disabled: ccm005Targets.length === 0 || submitting,
          disabledReason: "暂无适用渠道（供应链平台 MT05 不适用）",
          onSelect: () => openDialog(CCM005),
        },
        {
          code: "CCM007",
          title: "强制退出登录通知",
          dirLabel: "管控下行",
          dirTone: "status-rejected",
          danger: true,
          description: "强制指定渠道退出登录，会话置为 FORCED_OUT",
          disabled: ccm007Targets.length === 0 || submitting,
          disabledReason: "暂无适用渠道（供应链平台 MT05 不适用）",
          onSelect: () => openDialog(CCM007),
        },
        {
          code: "CCM014",
          title: "故障通知广播",
          dirLabel: "广播 999999",
          dirTone: "status-rejected",
          danger: true,
          description: "向全市场广播渠道 FA00 故障或 FA01 恢复正常",
          disabled: ccm014Targets.length === 0 || submitting,
          disabledReason: "暂无适用渠道（供应链平台 MT05 不适用）",
          onSelect: () => openDialog(CCM014),
        },
      ],
    },
    {
      id: "collab",
      title: "渠道间协同通信",
      badge: "上行点对点转发",
      actions: [
        {
          code: "CCM008",
          title: "自由格式信息",
          dirLabel: "双向",
          dirTone: "status-completed",
          description: "票交所单发/全市场广播，或渠道点对点上送与转发",
          disabled: targets.length === 0 || submitting,
          disabledReason: "暂无可用目标渠道",
          onSelect: () => openDialog(CCM008),
        },
        {
          code: "CCM009",
          title: "业务查询",
          dirLabel: "上行转发",
          dirTone: "status-pending",
          description: "代表查询方发起业务查询并转发查复方",
          disabled:
            participantTargets.length === 0 || !defaultBusinessDate || submitting,
          disabledReason: !defaultBusinessDate
            ? "票交所业务日期尚未加载"
            : "暂无已登记 9 位机构参与者的非平台渠道",
          onSelect: () => openDialog(CCM009),
        },
        {
          code: "CCM010",
          title: "业务查复",
          dirLabel: "上行转发",
          dirTone: "status-pending",
          description: "关联原下行 CCM009 上送查复并回传查询方",
          disabled:
            participantTargets.length === 0 || !defaultBusinessDate || submitting,
          disabledReason: !defaultBusinessDate
            ? "票交所业务日期尚未加载"
            : "暂无已登记 9 位机构参与者的非平台渠道",
          onSelect: () => openDialog(CCM010),
        },
      ],
    },
  ];

  const hasActiveRecordFilter =
    recordTypeFilter !== "ALL" ||
    recordDirFilter !== "ALL" ||
    debouncedRecordKeyword !== "";
  const filteredMessages = messages;

  return (
    <section className="public-control-workspace">
      {/* 1. 顶部市场渠道态势条 */}
      <div className="panel public-control-status-bar">
        <div className="public-control-status-items">
          <strong className="public-control-status-title">市场渠道态势</strong>
          <span
            className={`pill ${
              onlineTargetsCount > 0 ? "status-completed" : "status-neutral"
            }`}
          >
            在线渠道 {onlineTargetsCount} / {targets.length}
          </span>
          {forcedOutTargetsCount > 0 && (
            <span className="pill status-rejected">
              强制退出 {forcedOutTargetsCount} 个
            </span>
          )}
          <span
            className={`pill ${
              faultTargets.length > 0 ? "status-rejected" : "status-completed"
            }`}
          >
            {faultTargets.length > 0
              ? `故障渠道（FA00）：${faultTargets
                  .map((target) => target.channelCode)
                  .join("、")}`
              : "全部渠道运行正常"}
          </span>
          <button
            type="button"
            className="pill status-info public-control-status-btn"
            onClick={() => setActiveDataTab("certs")}
          >
            生效证书 {totalActiveCertCount} 个
          </button>
          {downlinkQueries.length > 0 && (
            <button
              type="button"
              className="pill status-pending public-control-status-btn"
              onClick={() => {
                setActiveDataTab("records");
                setRecordTypeFilter("CCM009");
                setRecordDirFilter("D");
                setMessagePage(0);
              }}
            >
              近期可查复 CCM009：{downlinkQueries.length} 笔
            </button>
          )}
        </div>
        {faultTargets.length > 0 && (
          <button
            type="button"
            className="ghost public-control-recover-btn"
            disabled={submitting}
            onClick={() =>
              openDialog(CCM014, {
                statusType: "FA01",
                channelCodes: faultTargets.map((target) => target.channelCode),
              })
            }
          >
            一键广播恢复 FA01（{faultTargets[0].channelCode}
            {faultTargets.length > 1 ? ` 等 ${faultTargets.length} 个` : ""}）→
          </button>
        )}
      </div>

      {/* 2. 按 3 大业务域紧凑分组的 CCM 发起台 */}
      <div className="panel public-control-action-panel">
        <div className="panel-title">
          <div>
            <h2>发起 CCM 报文业务</h2>
            <p>
              按“系统通知 / 安全管控 / 渠道协同”分组发起；下行通知按 down XSD
              组装，渠道上行（CCM005/008/009/010/013）按 up XSD 走统一入站。内部虚拟渠道仅本机记录，外部渠道登记真实下行任务。
            </p>
          </div>
          <span className="ccm-action-count">3 组 · 9 个动作</span>
        </div>
        <div
          className="ccm-action-groups"
          role="group"
          aria-label="发起公共控制报文"
          data-guide="ccm-action-bar"
        >
          {actionGroups.map((group) => (
            <div className="ccm-group-box" key={group.id}>
              <div className="ccm-group-head">
                <strong>{group.title}</strong>
                <span>{group.badge}</span>
              </div>
              <div className="ccm-group-list">
                {group.actions.map((action) => (
                  <button
                    type="button"
                    key={action.code}
                    className={`ccm-compact-action ${
                      action.danger ? "is-danger" : ""
                    }`}
                    data-guide={`ccm-${action.code.toLowerCase()}`}
                    onClick={action.onSelect}
                    disabled={action.disabled}
                    title={
                      action.disabled
                        ? action.disabledReason
                        : action.description
                    }
                  >
                    <div className="ccm-compact-main">
                      <div className="ccm-compact-title-row">
                        <span className="ccm-action-code">{action.code}</span>
                        <strong className="ccm-compact-title">
                          {action.title}
                        </strong>
                        <span className={`pill ${action.dirTone}`}>
                          {action.dirLabel}
                        </span>
                      </div>
                      <small className="ccm-compact-desc">
                        {action.disabled
                          ? action.disabledReason
                          : action.description}
                      </small>
                    </div>
                    <span className="ccm-action-launch" aria-hidden="true">
                      ＋
                    </span>
                  </button>
                ))}
              </div>
            </div>
          ))}
        </div>
        {error && <p className="public-control-error">{error}</p>}
        {notice && <p className="public-control-notice">{notice}</p>}
        {notificationResult && (
          <div
            className={`${
              notificationResult.rejected
                ? "public-control-error"
                : "public-control-notice"
            } channel-notification-result`}
            role={notificationResult.rejected ? "alert" : "status"}
          >
            <div>
              <strong>{notificationResult.heading ?? "模拟器状态已更新"}</strong>
              <span>{notificationResult.stateChange}</span>
            </div>
            <div>
              <strong>通知投递状态</strong>
              {notificationResult.deliveryMode === "BROADCAST" && (
                <span>
                  全市场广播（接收方 999999
                  {Array.isArray(notificationResult.outboxIds) &&
                  notificationResult.outboxIds.length > 1
                    ? `，已按外部回调地址去重扇出 ${notificationResult.outboxIds.length} 条下行任务`
                    : ""}
                  ）
                </span>
              )}
              <span>
                {notificationResult.deliveryNote
                  ? notificationResult.deliveryNote
                  : notificationResult.outboxId
                    ? `登记时：${sendLabel(notificationResult.sendStatus)}`
                    : "内部处理，无 HTTP 下行任务"}
              </span>
            </div>
            <div className="operation-group compact-actions">
              {notificationResult.messageInstanceId && (
                <button
                  type="button"
                  className="ghost"
                  onClick={() => openDetail(notificationResult.messageInstanceId)}
                >
                  查看通知报文
                </button>
              )}
              {notificationResult.outboxId && (
                <a
                  className="ghost button-link"
                  href={`#downlinks?taskId=${notificationResult.outboxId}`}
                >
                  {Array.isArray(notificationResult.outboxIds) &&
                  notificationResult.outboxIds.length > 1
                    ? `查看首条下行任务 #${notificationResult.outboxId}（共 ${notificationResult.outboxIds.length} 条）`
                    : `查看下行任务 #${notificationResult.outboxId}`}
                </a>
              )}
            </div>
          </div>
        )}
        {!loading && targets.length === 0 && !error && (
          <p className="empty">暂无可用目标渠道，请先完成业务渠道登记。</p>
        )}
      </div>

      {/* 3. 下半区：双 Tab 数据工作区（默认数字证书与渠道 CCM 状态，支持切换公共控制记录） */}
      <div
        className="panel public-control-data-panel"
        id="ccm013-channel-certificates"
      >
        <div className="public-control-tab-header">
          <div className="public-control-tabs" role="tablist" aria-label="公共控制数据视图">
            <button
              type="button"
              role="tab"
              aria-selected={activeDataTab === "certs"}
              className={`public-control-tab ${
                activeDataTab === "certs" ? "is-active" : ""
              }`}
              onClick={() => setActiveDataTab("certs")}
            >
              数字证书与 CCM013 绑定
              <span className="public-control-tab-count">
                {scopedActiveCertChannelCount} / {scopedChannelSummaries.length} 渠道
              </span>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={activeDataTab === "records"}
              className={`public-control-tab ${
                activeDataTab === "records" ? "is-active" : ""
              }`}
              onClick={() => setActiveDataTab("records")}
            >
              公共控制记录
              <span className="public-control-tab-count">{messageTotal}</span>
            </button>
          </div>

          {activeDataTab === "records" ? (
            <div className="toolbar public-control-tab-tools">
              <div
                className="security-view-switch"
                role="group"
                aria-label="按方向筛选当前页记录"
              >
                {[
                  { value: "ALL", label: "全部方向" },
                  { value: "D", label: "下行" },
                  { value: "U", label: "上行" },
                  { value: "B", label: "广播" },
                ].map((opt) => (
                  <button
                    type="button"
                    key={opt.value}
                    className={recordDirFilter === opt.value ? "is-active" : ""}
                    onClick={() => setRecordDirFilter(opt.value)}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
              <input
                type="search"
                className="public-control-record-search"
                value={recordKeyword}
                placeholder="按报文号 / 渠道 / 消息 ID 过滤"
                aria-label="过滤当前页公共控制记录"
                onChange={(event) => setRecordKeyword(event.target.value)}
              />
            </div>
          ) : (
            <div className="toolbar certificate-toolbar public-control-tab-tools">
              <div
                className="security-view-switch"
                role="tablist"
                aria-label="证书视图切换"
              >
                <button
                  type="button"
                  role="tab"
                  aria-selected={certViewMode === "channel"}
                  className={certViewMode === "channel" ? "is-active" : ""}
                  onClick={() => setCertViewMode("channel")}
                >
                  按渠道聚合 ({filteredChannelSummaries.length})
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={certViewMode === "raw"}
                  className={certViewMode === "raw" ? "is-active" : ""}
                  onClick={() => setCertViewMode("raw")}
                >
                  绑定流水 ({filteredRawBindings.length})
                </button>
              </div>
              <button
                type="button"
                className="ghost"
                onClick={() => {
                  loadOverview();
                  loadCertificates();
                }}
                disabled={certificateLoading || loading}
              >
                {certificateLoading || loading ? "刷新中" : "刷新状态"}
              </button>
            </div>
          )}
        </div>

        {linkedChannel && (
          <div className="toolbar compact-actions channel-scope">
            <strong>渠道 {linkedChannel}</strong>
            <a
              className="ghost button-link"
              href={`#subjects?channel=${linkedChannel}`}
            >
              返回渠道详情
            </a>
            <a
              className="ghost button-link"
              href={`#security?channel=${linkedChannel}`}
            >
              查看 PKM 公钥登记
            </a>
            <a className="ghost button-link" href="#public-control">
              查看全部渠道
            </a>
          </div>
        )}

        {activeDataTab === "records" ? (
          <>
            <div
              className="public-control-chip-bar"
              role="group"
              aria-label="按报文类型过滤当前页"
            >
              {[
                "ALL",
                "CCM001",
                "CCM002",
                "CCM005",
                "CCM006",
                "CCM007",
                "CCM008",
                "CCM009",
                "CCM010",
                "CCM013",
                "CCM014",
              ].map((chip) => (
                <button
                  type="button"
                  key={chip}
                  className={`public-control-chip ${
                    recordTypeFilter === chip ? "is-active" : ""
                  }`}
                  onClick={() => setRecordTypeFilter(chip)}
                >
                  {chip === "ALL" ? "全部类型" : chip}
                </button>
              ))}
              {(recordTypeFilter !== "ALL" ||
                recordDirFilter !== "ALL" ||
                recordKeyword.trim() !== "") && (
                <button
                  type="button"
                  className="link-button public-control-chip-reset"
                  onClick={() => {
                    setRecordTypeFilter("ALL");
                    setRecordDirFilter("ALL");
                    setRecordKeyword("");
                  }}
                >
                  重置过滤
                </button>
              )}
            </div>

            {loading && messages.length === 0 ? (
              <p className="empty">正在加载公共控制记录</p>
            ) : (
              <div className={`table-wrap${loading ? " is-refreshing" : ""}`}>
                <table className="public-control-records-table">
                  <thead>
                    <tr>
                      <th>时间</th>
                      <th>方向</th>
                      <th>报文</th>
                      <th>路由 / 报文标识</th>
                      <th>处理状态</th>
                      <th>发送状态</th>
                      <th>快捷联动</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredMessages.map((message) => {
                      const dirKind = messageDirectionKind(message);
                      const isDownlinkQuery =
                        message.messageCode === CCM009 &&
                        message.direction === "D";
                      return (
                        <tr
                          key={message.id}
                          className={
                            message.id === selectedMessageId ? "selected" : ""
                          }
                          onClick={() => openDetail(message.id)}
                        >
                          <TimeCell value={message.createdAt} />
                          <td>
                            <span
                              className={`pill ${
                                dirKind === "U"
                                  ? "status-pending"
                                  : dirKind === "B"
                                    ? "status-rejected"
                                    : "status-info"
                              }`}
                            >
                              {dirKind === "U"
                                ? "上行 U"
                                : dirKind === "B"
                                  ? "广播 999999"
                                  : "下行 D"}
                            </span>
                          </td>
                          <td>
                            <strong>
                              {MESSAGE_LABELS[message.messageCode] ??
                                message.messageCode}
                            </strong>
                            <small className="public-control-cell-sub mono">
                              {messageTypeCode(message.messageCode)}
                            </small>
                          </td>
                          <td>
                            <div>{messageReceiverLabel(message)}</div>
                            <small
                              className="public-control-cell-sub mono"
                              title={message.messageId}
                            >
                              {message.messageId ?? "-"}
                            </small>
                          </td>
                          <td>
                            <StatusPill
                              value={message.processingStatus}
                              labels={STATUS_LABELS}
                            />
                          </td>
                          <td>
                            {message.sendStatus ? (
                              <StatusPill
                                value={message.sendStatus}
                                labels={SEND_LABELS}
                              />
                            ) : (
                              "-"
                            )}
                          </td>
                          <td className="public-control-row-actions">
                            {isDownlinkQuery && (
                              <button
                                type="button"
                                className="ghost certificate-message-link"
                                disabled={!defaultBusinessDate || submitting}
                                onClick={(event) => {
                                  event.stopPropagation();
                                  openDialog(CCM010, {
                                    originalQueryMessage: message,
                                  });
                                }}
                              >
                                去查复 →
                              </button>
                            )}
                            <button
                              type="button"
                              className="link-button"
                              onClick={(event) => {
                                event.stopPropagation();
                                openDetail(message.id);
                              }}
                            >
                              详情
                            </button>
                          </td>
                        </tr>
                      );
                    })}
                    {filteredMessages.length === 0 && (
                      <tr>
                        <td colSpan="7" className="empty">
                          {hasActiveRecordFilter
                            ? "当前筛选条件下无匹配公共控制记录"
                            : "暂无公共控制发送记录"}
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>
            )}
            {messageTotal > 0 && (
              <PaginationBar
                total={messageTotal}
                page={messagePage}
                pageSize={messagePageSize}
                pageSizeOptions={[10, 20, 50, 100]}
                onPageChange={setMessagePage}
                onPageSizeChange={(size) => {
                  setMessagePageSize(size);
                  setMessagePage(0);
                }}
              >
                <span>
                  {hasActiveRecordFilter
                    ? `筛选命中 ${messageTotal} 条（本页 ${filteredMessages.length} 条）`
                    : `公共控制记录 共 ${messageTotal} 条`}
                </span>
              </PaginationBar>
            )}
          </>
        ) : (
          <div className="public-control-certs-pane">
            {certificateError && (
              <p className="public-control-error">{certificateError}</p>
            )}
            <div className="certificate-overview">
              <div className="certificate-card certificate-card--exchange">
                <div className="certificate-card-head">
                  <span className="certificate-card-label">
                    票交所当前签名证书（SM3withSM2 · PKCS#7）
                  </span>
                  {exchangeCertificate?.fingerprint && (
                    <div className="security-inline-actions">
                      {exchangeCertificate.publicKey && (
                        <button
                          type="button"
                          className="link-button"
                          onClick={() =>
                            setXrayTarget({
                              title: "票交所当前签名证书 · X 光解剖台",
                              subtitle: `${exchangeCertificate.subject} · SM2 公钥曲线方程与有效期透视`,
                              rawValue: exchangeCertificate.publicKey,
                              tagName: "Cert",
                              certificateMeta: exchangeCertificate,
                            })
                          }
                        >
                          X 光解剖
                        </button>
                      )}
                      <button
                        type="button"
                        className="link-button"
                        onClick={() =>
                          handleCopyCertificateField(
                            exchangeCertificate.fingerprint,
                            "exchange-fp",
                          )
                        }
                      >
                        {copiedCertId === "exchange-fp"
                          ? "✓ 已复制指纹"
                          : "复制 SHA-256 指纹"}
                      </button>
                    </div>
                  )}
                </div>
                {exchangeCertificate ? (
                  <>
                    <strong>{exchangeCertificate.subject}</strong>
                    <dl className="certificate-meta">
                      <dt>序列号</dt>
                      <dd className="mono">{exchangeCertificate.serialNumber}</dd>
                      <dt>签名算法</dt>
                      <dd>{exchangeCertificate.signatureAlgorithm}</dd>
                      <dt>有效期</dt>
                      <dd>
                        {formatCertificateTime(exchangeCertificate.validFrom)}{" "}
                        至 {formatCertificateTime(exchangeCertificate.validTo)}
                      </dd>
                      <dt>SHA-256</dt>
                      <dd
                        className="mono certificate-fingerprint"
                        title={exchangeCertificate.fingerprint}
                      >
                        {shortFingerprint(exchangeCertificate.fingerprint)}
                      </dd>
                    </dl>
                  </>
                ) : (
                  <p className="muted">
                    {certificateLoading
                      ? "正在读取票交所证书"
                      : "尚未生成票交所证书"}
                  </p>
                )}
              </div>
              <div className="certificate-card">
                <span className="certificate-card-label">
                  渠道 CCM 状态与证书概况
                </span>
                <strong>
                  {scopedActiveCertChannelCount} / {scopedChannelSummaries.length}{" "}
                  个渠道已绑定生效证书
                </strong>
                <p className="muted">
                  按渠道聚合展示 CCM.013 证书绑定、CCM.005/007 会话登录与
                  CCM.014 运行状态；点击任意渠道行可查看完整证书信息及历史替换/撤销记录。
                </p>
                <div className="certificate-metric-row is-four">
                  <div>
                    <span>生效证书</span>
                    <strong>{scopedActiveCertChannelCount}</strong>
                  </div>
                  <div>
                    <span>会话在线</span>
                    <strong>{scopedLoggedInCount}</strong>
                  </div>
                  <div>
                    <span>未登录 / 强退</span>
                    <strong>
                      {scopedChannelSummaries.length - scopedLoggedInCount}
                    </strong>
                  </div>
                  <div>
                    <span>故障 FA00</span>
                    <strong>{scopedFaultCount}</strong>
                  </div>
                </div>
              </div>
            </div>

            <div
              className={`message-filter-bar ${
                certViewMode === "channel"
                  ? "public-control-channel-filter-grid"
                  : "public-control-raw-filter-grid"
              }`}
              role="search"
              aria-label="渠道 CCM 状态与证书筛选"
            >
              <label className="filter-field" htmlFor="ccm-filter-channel">
                <span>业务渠道</span>
                <input
                  id="ccm-filter-channel"
                  type="search"
                  value={channelQuery}
                  placeholder={
                    certViewMode === "channel"
                      ? "6 位渠道号或渠道名称"
                      : "6 位渠道号、名称或证书序列号"
                  }
                  autoComplete="off"
                  onChange={(event) => {
                    setChannelQuery(event.target.value);
                    setChannelPage(0);
                    setRawCertPage(0);
                  }}
                />
              </label>

              {certViewMode === "channel" ? (
                <>
                  <FilterCombobox
                    id="ccm-filter-cert"
                    label="CCM.013 证书"
                    value={certStatusFilter}
                    emptyLabel="全部"
                    onChange={(value) => {
                      setCertStatusFilter(value);
                      setChannelPage(0);
                    }}
                    options={[
                      { value: "bound", primary: "已绑定（生效中）" },
                      { value: "unbound", primary: "未绑定（含已撤销）" },
                      { value: "revoked", primary: "已撤销（CC02）" },
                    ]}
                  />
                  <FilterCombobox
                    id="ccm-filter-session"
                    label="CCM.005/007 登录"
                    value={sessionFilter}
                    emptyLabel="全部"
                    onChange={(value) => {
                      setSessionFilter(value);
                      setChannelPage(0);
                    }}
                    options={[
                      { value: "LOGGED_IN", primary: "已登录", secondary: "LOGGED_IN" },
                      { value: "LOGGED_OUT", primary: "未登录", secondary: "LOGGED_OUT" },
                      { value: "FORCED_OUT", primary: "强制退出", secondary: "FORCED_OUT" },
                    ]}
                  />
                  <FilterCombobox
                    id="ccm-filter-fault"
                    label="CCM.014 运行"
                    value={faultFilter}
                    emptyLabel="全部"
                    onChange={(value) => {
                      setFaultFilter(value);
                      setChannelPage(0);
                    }}
                    options={[
                      { value: "NORMAL", primary: "正常（FA01 / 未登记）" },
                      { value: "FA00", primary: "故障（FA00）", secondary: "门禁拦截" },
                    ]}
                  />
                </>
              ) : (
                <FilterCombobox
                  id="ccm-filter-raw-status"
                  label="证书记录状态"
                  value={rawCertStatusFilter}
                  emptyLabel="全部状态"
                  onChange={(value) => {
                    setRawCertStatusFilter(value);
                    setRawCertPage(0);
                  }}
                  options={[
                    { value: "ACTIVE", primary: "当前生效", secondary: "ACTIVE" },
                    { value: "REPLACED", primary: "已替换", secondary: "REPLACED" },
                    { value: "REVOKED", primary: "已撤销", secondary: "REVOKED" },
                    { value: "REJECTED", primary: "未绑定", secondary: "REJECTED" },
                  ]}
                />
              )}

              <div className="filter-bar-actions security-filter-actions">
                <button
                  type="button"
                  className="ghost filter-reset"
                  disabled={!hasActiveCertTabFilters}
                  onClick={resetCertTabFilters}
                >
                  重置筛选
                </button>
              </div>
            </div>

            {activeCertRowsCount === 0 ? (
              <div className="empty security-empty-state">
                <span>
                  {certificateLoading || loading
                    ? "正在加载渠道状态与证书…"
                    : certViewMode === "channel"
                      ? hasActiveCertTabFilters
                        ? "当前筛选条件下无匹配渠道"
                        : "暂无已登记渠道"
                      : hasActiveCertTabFilters
                        ? "当前筛选条件下无匹配证书记录"
                        : "暂无渠道证书绑定流水，可点击上方 CCM013 发起上送。"}
                </span>
                {hasActiveCertTabFilters && (
                  <button
                    type="button"
                    className="link-button"
                    onClick={resetCertTabFilters}
                  >
                    重置筛选
                  </button>
                )}
              </div>
            ) : certViewMode === "channel" ? (
              <div className="table-wrap public-control-channel-table-wrap">
                <table className="security-channel-table">
                  <thead>
                    <tr>
                      <th>业务渠道</th>
                      <th>CCM.013 证书</th>
                      <th>CCM.005/007 登录</th>
                      <th>CCM.014 运行</th>
                      <th>CCM 综合态</th>
                      <th>最近证书变更</th>
                      <th>快捷操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedChannelSummaries.map((item) => {
                      const { ccmStatus, activeCert, latestCert } = item;
                      const isSelected =
                        channelDrawerOpen &&
                        selectedChannelCode === item.channelCode;
                      return (
                        <tr
                          key={item.channelCode}
                          className={`security-clickable-row ${
                            isSelected ? "is-selected" : ""
                          }`}
                          onClick={() => openChannelDrawer(item.channelCode)}
                        >
                          <td>
                            <div className="mono security-channel-code">
                              {item.channelCode}
                              <small className="certificate-internal">
                                {item.internal ? "内部" : "外部"}
                              </small>
                            </div>
                            <small
                              className="security-cell-sub public-control-channel-name"
                              title={item.channelName || "未登记渠道名称"}
                            >
                              {item.channelName || "未登记渠道名称"}
                            </small>
                          </td>
                          <td>
                            <span
                              className={`pill ${
                                ccmStatus.hasCert
                                  ? "status-completed"
                                  : "status-rejected"
                              }`}
                            >
                              {ccmStatus.hasCert
                                ? "已绑定"
                                : ccmStatus.isRevoked
                                  ? "已撤销"
                                  : "未绑定"}
                            </span>
                            <small
                              className="security-cell-sub mono"
                              title={
                                activeCert?.certificateFingerprint ||
                                latestCert?.certificateFingerprint ||
                                ""
                              }
                            >
                              {activeCert
                                ? `至 ${formatCertificateTime(activeCert.validTo).slice(0, 10)}${
                                    item.certHistory.length > 1
                                      ? ` · ${item.certHistory.length}条`
                                      : ""
                                  }`
                                : ccmStatus.isRevoked
                                  ? `原证已撤销 · ${item.certHistory.length}条`
                                  : "需上送 CCM.013"}
                            </small>
                          </td>
                          <td>
                            <span
                              className={`pill ${
                                ccmStatus.isLoggedIn
                                  ? "status-completed"
                                  : ccmStatus.isForcedOut
                                    ? "status-rejected"
                                    : "status-pending"
                              }`}
                            >
                              {SESSION_STATUS_LABELS[item.sessionStatus] ??
                                "未登录"}
                            </span>
                            <small className="security-cell-sub">
                              {ccmStatus.isLoggedIn
                                ? "会话在线"
                                : ccmStatus.isForcedOut
                                  ? "CCM.007 已强退"
                                  : "需发 CCM.005 登录"}
                            </small>
                          </td>
                          <td>
                            <span
                              className={`pill ${
                                ccmStatus.isFaulted
                                  ? "status-rejected"
                                  : item.memSysStatus === "FA01"
                                    ? "status-completed"
                                    : "status-neutral"
                              }`}
                            >
                              {ccmStatus.isFaulted
                                ? "故障 (FA00)"
                                : item.memSysStatus === "FA01"
                                  ? "正常 (FA01)"
                                  : "正常（未登记）"}
                            </span>
                            <small className="security-cell-sub">
                              {ccmStatus.isFaulted
                                ? "门禁拦截 · 需发 FA01"
                                : item.memSysStatus === "FA01"
                                  ? "运行正常"
                                  : "默认按正常放行"}
                            </small>
                          </td>
                          <td>
                            <span className={`pill ${ccmStatus.overallTone}`}>
                              {ccmStatus.overallLabel}
                            </span>
                            <small className="security-cell-sub">
                              {ccmStatus.overallHint}
                            </small>
                          </td>
                          <TimeCell value={item.latestTime} />
                          <td className="public-control-row-actions">
                            {!isSupplyChainChannelType(item.channelType) && (
                              <button
                                type="button"
                                className="link-button"
                                disabled={submitting}
                                onClick={(event) => {
                                  event.stopPropagation();
                                  openDialog(CCM005, {
                                    channelCode: item.channelCode,
                                    sessionActionType: ccmStatus.isLoggedIn
                                      ? "TM01"
                                      : "TM00",
                                  });
                                }}
                              >
                                {ccmStatus.isLoggedIn ? "退出" : "登录"}
                              </button>
                            )}
                            <button
                              type="button"
                              className="link-button"
                              disabled={submitting}
                              onClick={(event) => {
                                event.stopPropagation();
                                openDialog(CCM013, {
                                  certificateTab: CERTIFICATE_TAB_UP,
                                  channelCode: item.channelCode,
                                  certificateChangeType: "CC00",
                                });
                              }}
                            >
                              {ccmStatus.hasCert ? "换证" : "绑证"}
                            </button>
                            {ccmStatus.hasCert && (
                              <button
                                type="button"
                                className="link-button public-control-danger-link"
                                disabled={submitting}
                                onClick={(event) => {
                                  event.stopPropagation();
                                  openDialog(CCM013, {
                                    certificateTab: CERTIFICATE_TAB_UP,
                                    channelCode: item.channelCode,
                                    certificateChangeType: "CC02",
                                  });
                                }}
                              >
                                撤销
                              </button>
                            )}
                            {ccmStatus.isFaulted && (
                              <button
                                type="button"
                                className="link-button"
                                disabled={submitting}
                                onClick={(event) => {
                                  event.stopPropagation();
                                  openDialog(CCM014, {
                                    statusType: "FA01",
                                    channelCodes: [item.channelCode],
                                  });
                                }}
                              >
                                恢复
                              </button>
                            )}
                            <button
                              type="button"
                              className="link-button"
                              onClick={(event) => {
                                event.stopPropagation();
                                openChannelDrawer(item.channelCode);
                              }}
                            >
                              详情 →
                            </button>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            ) : (
              <div className="table-wrap public-control-channel-table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>渠道</th>
                      <th>状态 / 变更</th>
                      <th>序列号 / SHA-256 指纹</th>
                      <th>有效期</th>
                      <th>最近绑定 / 撤销</th>
                      <th>快捷操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRawBindings.map((binding) => (
                      <tr
                        key={`${binding.channelCode}-${binding.certificateFingerprint}`}
                        className="security-clickable-row"
                        onClick={() => openChannelDrawer(binding.channelCode)}
                      >
                        <td>
                          <div className="mono public-control-cert-code">
                            {binding.channelCode}
                            {binding.internal && (
                              <small className="certificate-internal">内部</small>
                            )}
                          </div>
                          <small className="public-control-cell-sub">
                            {binding.channelName ?? binding.channelCode}
                          </small>
                        </td>
                        <td>
                          <StatusPill
                            value={binding.status}
                            labels={CERTIFICATE_STATUS_LABELS}
                          />
                          <small className="public-control-cell-sub mono">
                            {binding.changeType ?? "-"}
                          </small>
                        </td>
                        <td>
                          <div
                            className="mono"
                            title={binding.certificateSubject}
                          >
                            SN: {binding.certificateSerial}
                          </div>
                          <small
                            className="public-control-cell-sub mono"
                            title={binding.certificateFingerprint}
                          >
                            FP: {shortFingerprint(binding.certificateFingerprint, 12, 6)}
                          </small>
                        </td>
                        <td className="mono">
                          {formatCertificateTime(binding.validFrom).slice(0, 10)}
                          <small className="public-control-cell-sub">
                            至 {formatCertificateTime(binding.validTo).slice(0, 10)}
                          </small>
                        </td>
                        <TimeCell
                          value={binding.revokedAt || binding.boundAt}
                        />
                        <td className="public-control-row-actions">
                          <button
                            type="button"
                            className="link-button"
                            disabled={submitting}
                            onClick={(event) => {
                              event.stopPropagation();
                              openDialog(CCM013, {
                                certificateTab: CERTIFICATE_TAB_UP,
                                channelCode: binding.channelCode,
                                certificateChangeType: "CC00",
                              });
                            }}
                          >
                            {binding.status === "ACTIVE" ? "换证" : "重绑"}
                          </button>
                          {binding.status === "ACTIVE" && (
                            <button
                              type="button"
                              className="link-button public-control-danger-link"
                              disabled={submitting}
                              onClick={(event) => {
                                event.stopPropagation();
                                openDialog(CCM013, {
                                  certificateTab: CERTIFICATE_TAB_UP,
                                  channelCode: binding.channelCode,
                                  certificateChangeType: "CC02",
                                });
                              }}
                            >
                              撤销
                            </button>
                          )}
                          <button
                            type="button"
                            className="link-button"
                            onClick={(event) => {
                              event.stopPropagation();
                              openDetail(
                                binding.revokedMessageInstanceId ??
                                  binding.boundMessageInstanceId,
                              );
                            }}
                            disabled={
                              !binding.revokedMessageInstanceId &&
                              !binding.boundMessageInstanceId
                            }
                            title={
                              binding.revokedMessageId ??
                              binding.boundMessageId ??
                              "无关联报文"
                            }
                          >
                            报文
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            {activeCertRowsCount > 0 && (
              <PaginationBar
                total={activeCertRowsCount}
                page={safeCertPage}
                pageSize={certPageSize}
                pageSizeOptions={[5, 10, 20, 50]}
                onPageChange={setCurrentCertPage}
                onPageSizeChange={(size) => {
                  setCertPageSize(size);
                  setChannelPage(0);
                  setRawCertPage(0);
                }}
              >
                <span>
                  {certViewMode === "channel"
                    ? `共 ${activeCertRowsCount} 个渠道`
                    : `共 ${activeCertRowsCount} 条证书流水`}
                  {hasActiveCertTabFilters &&
                  activeCertScopedCount !== activeCertRowsCount
                    ? `（筛选自 ${activeCertScopedCount} ${
                        certViewMode === "channel" ? "个" : "条"
                      }）`
                    : ""}
                </span>
                <small>
                  当前 {certRangeStart}-{certRangeEnd}
                </small>
              </PaginationBar>
            )}
          </div>
        )}
      </div>

      {dialogCode &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(event) => {
              if (event.target === event.currentTarget) closeDialog();
            }}
          >
            <div
              className="dialog-card form-dialog-card public-control-dialog"
              role="dialog"
              aria-modal="true"
              aria-labelledby="public-control-dialog-title"
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow">{dialogCode}</span>
                  <h2 id="public-control-dialog-title">{dialogTitle}</h2>
                  <p>
                    {dialogCode === CCM005
                      ? "代表业务办理渠道按 up/CCM.005.002 XSD 组装登录/退出申请报文（含 PtcptSgntr）并进入统一入站；票交所校验后返回 CCM.006.002 应答并更新渠道会话状态。"
                      : dialogCode === CCM013
                      ? ccm013Up
                        ? "选择渠道和证书变更类型，使用渠道本机 SM2 证书加 PKCS#7 签名上送；票交所验签后更新证书并回 CIM.001.002。"
                        : "选择下发范围、变更类型和可选扩展属性，使用票交所当前证书加签下发；单渠道走内部记录或真实下行，广播发往 999999。"
                      : dialogCode === CCM008
                        ? ccm008Down
                          ? "由票交所按 down XSD 组装自由格式下行报文（无签名节点），支持单渠道或全市场广播（999999）。"
                          : "代表渠道按 up XSD 组装自由格式上行报文并进入统一入站流程；票交所返回 CIM.001.002，接收方非票交所时点对点转发。"
                        : dialogCode === CCM009
                          ? "代表查询方按 up XSD 组装业务查询上行报文；票交所校验书号当日唯一后返回 CIM.001.002 并转发给查复方。"
                          : dialogCode === CCM010
                            ? "关联已转发给查复方的下行 CCM009，按 up XSD 组装业务查复上行报文；票交所确认并回传原查询方。"
                            : dialogCode === CCM014
                              ? "填写状态变更类型、故障渠道和可选扩展属性，按 down XSD 组装全市场广播报文并在同事务更新渠道运行状态。"
                              : dialogCode === CCM007
                                ? "向目标渠道单方面下发强制退出通知，发送成功后目标渠道会话在同一事务内置为强制退出。"
                                : "填写目标渠道和报文关键字段，按 down XSD 组装报文；内部虚拟渠道仅本机记录，外部渠道登记真实下行任务。"}
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  onClick={closeDialog}
                  disabled={submitting}
                >
                  关闭
                </button>
              </div>

              <form className="form-dialog-form" onSubmit={submit}>
                <div className="form-dialog-body">
                  {dialogCode === CCM013 && (
                    <div className="certificate-tabs" role="tablist">
                      <button
                        type="button"
                        role="tab"
                        aria-selected={certificateTab === CERTIFICATE_TAB_DOWN}
                        className={
                          certificateTab === CERTIFICATE_TAB_DOWN
                            ? "active"
                            : ""
                        }
                        onClick={() => {
                          setCertificateTab(CERTIFICATE_TAB_DOWN);
                          setRotateExchangeCertificate(
                            certificateScope === "BROADCAST" &&
                              certificateChangeType === "CC00",
                          );
                          setCertificateResult(null);
                          setFormError("");
                        }}
                      >
                        票交所 → 渠道（下行）
                      </button>
                      <button
                        type="button"
                        role="tab"
                        aria-selected={certificateTab === CERTIFICATE_TAB_UP}
                        className={
                          certificateTab === CERTIFICATE_TAB_UP ? "active" : ""
                        }
                        onClick={() => {
                          setCertificateTab(CERTIFICATE_TAB_UP);
                          setCertificateResult(null);
                          setFormError("");
                        }}
                      >
                        渠道 → 票交所（上行 + CIM001）
                      </button>
                    </div>
                  )}

                  {dialogCode === CCM008 && (
                    <div className="certificate-tabs" role="tablist">
                      <button
                        type="button"
                        role="tab"
                        aria-selected={ffTab === FREE_FORMAT_TAB_UP}
                        className={ffTab === FREE_FORMAT_TAB_UP ? "active" : ""}
                        onClick={() => {
                          setFfTab(FREE_FORMAT_TAB_UP);
                          setFormError("");
                        }}
                      >
                        渠道 → 票交所 / 渠道（上行点对点）
                      </button>
                      <button
                        type="button"
                        role="tab"
                        aria-selected={ffTab === FREE_FORMAT_TAB_DOWN}
                        className={
                          ffTab === FREE_FORMAT_TAB_DOWN ? "active" : ""
                        }
                        onClick={() => {
                          setFfTab(FREE_FORMAT_TAB_DOWN);
                          setFormError("");
                        }}
                      >
                        票交所 → 渠道 / 全市场广播（下行）
                      </button>
                    </div>
                  )}

                  <div className="form-info-banner">
                    <span>
                      {dialogCode === CCM005
                        ? "公共控制分册 §5.5–§5.6：登录与退出共用 CCM.005.002，通过 ActnTp/TpMk 区分（TM00 登录 / TM01 退出）；除 CCM.013 外发送任何业务报文前须先登录。票交所返回 CCM.006.002（无签名节点）同步当前业务日期与系统状态；非平台渠道首次登录成功将自动下发票交所当前数字证书（CCM.013.002）；重复登录/退出按幂等成功处理；按附录1规范供应链平台（MT05）不适用。"
                        : dialogCode === CCM013
                        ? ccm013Up
                          ? "CCM.013.002 支持未登录时上送（登录门禁唯一例外）。ChngTp 仅允许 CC00 新增/更换和 CC02 撤销，公钥随 PtcptSgntr 的 PKCS#7 证书链携带；供应链/B2B 平台绑定 CC00 成功后票交所将自动下发下行 CCM.013.002。"
                          : "CCM.013.002 下行使用 CdesSgntr 携带票交所数字证书签名；单渠道用于首次登录告知或补发，全市场广播（999999）配合“先轮换票交所证书”用于票交所换证。"
                        : dialogCode === CCM008
                          ? ccm008Down
                            ? "票交所主动下发场景：Sndr 固定为 000000 / 000000000，支持单渠道（9 位机构参与者、平台填 0 或留空）或全市场广播（999999 / 999999999）；下行附件上限 2,097,152 字符，无签名节点。"
                            : "渠道上行仅支持点对点发送（不允许 999999 广播）；平台渠道参与者填 0、发往票交所填 000000000；正文必填（1—1000 字），上行附件上限 2,000,000 字符且须与白名单后缀成对填写。"
                          : dialogCode === CCM009
                            ? "需在营业阶段（SS00）和日间营业窗口内提交；8 位查询书号在同渠道当日与查复书号共同唯一，接收方故障（FA00）时会拒绝。仅支持已登记 9 位机构参与者的非平台渠道。"
                            : dialogCode === CCM010
                              ? "必须关联已转发给查复方的下行 CCM009；查复方须与原 Rspnr 一致，查复日期锁定为当前系统营业日且不得早于原查询日期，8 位查复书号同渠道当日与查询书号共同唯一。"
                              : dialogCode === CCM007
                                ? "由票交所单方面下发，渠道无应答报文；按附录1仅适用于银行/非银/资管/存托/B2B 渠道（不含供应链平台 MT05）。退出原因写入 NtInf/Cnts（1—150 字）。"
                                : dialogCode === CCM014
                                  ? "向全市场直连渠道广播（接收方固定 999999），按附录1不含供应链平台（MT05）；StsInf/Tp 取 FA00 故障或 FA01 正常；故障渠道提交的报文会被拒绝，收到 FA01 后恢复受理。"
                                  : dialogCode === CCM001
                                    ? "CCM.001.002 节假日标识 1=是（节假日）、0=否（营业日），支持单渠道或全市场广播（999999）；仅维护营业日历，不推进系统业务日期。"
                                    : "CCM.002.002 默认仅展示附录2「下发」清单；FT00 立即生效日期锁定为当前业务日期，FT01 指定日生效不得早于当前营业日；CC00 支持手动录入未收录新数据项。"}
                    </span>
                  </div>

                  {dialogCode === CCM008 ? (
                    <>
                      {ccm008Down ? (
                        <section className="form-section">
                          <div className="form-section-head">
                            <div className="form-section-heading">
                              <span className="form-section-num is-primary">
                                1
                              </span>
                              <span className="form-section-title">
                                票交所下行范围与接收方
                              </span>
                            </div>
                            <span className="form-section-note">
                              发起方固定为 000000 / 000000000（票交所）
                            </span>
                          </div>
                          <div
                            className="certificate-scope-group"
                            role="radiogroup"
                            aria-label="自由格式下行范围"
                          >
                            {CERTIFICATE_SCOPE_OPTIONS.map((option) => (
                              <label
                                key={`ccm008-${option.value}`}
                                className={`certificate-scope-option${
                                  ffDownScope === option.value
                                    ? " is-selected"
                                    : ""
                                }`}
                              >
                                <input
                                  type="radio"
                                  name="ccm008DownScope"
                                  value={option.value}
                                  checked={ffDownScope === option.value}
                                  onChange={() => setFfDownScope(option.value)}
                                />
                                <strong>{option.label}</strong>
                                <small>
                                  {option.value === "SINGLE"
                                    ? "票交所向所选业务办理渠道点对点下发"
                                    : "票交所向全市场广播（Rcvr=999999/999999999）"}
                                </small>
                              </label>
                            ))}
                          </div>
                          {ffDownScope === "SINGLE" && (() => {
                            const downTarget = targetByCode.get(targetChannelCode);
                            const downParticipants = downTarget?.participants ?? [];
                            return (
                              <div className="form-section-grid cols-2">
                                <FilterCombobox
                                  id="public-control-ccm008-down-target"
                                  label="接收方渠道 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={targetChannelCode}
                                  onChange={(value) => {
                                    setTargetChannelCode(value);
                                    const match = targetByCode.get(value);
                                    setFfDownReceiverParticipant(
                                      defaultParticipantForChannel(match),
                                    );
                                  }}
                                  options={targetOptions(targets, {
                                    withFault: true,
                                  })}
                                  hint={
                                    selectedTarget?.internal
                                      ? "内部虚拟渠道：仅本机保存报文，不创建 HTTP 下行。"
                                      : "外部渠道：保存报文并登记 PENDING 下行任务。"
                                  }
                                />
                                {downParticipants.length > 1 ? (
                                  <FilterCombobox
                                    id="public-control-ccm008-down-participant"
                                    label="接收方参与者（RvBrId，可选）"
                                    variant="dialog"
                                    includeEmpty={true}
                                    emptyLabel="留空（渠道级）"
                                    value={ffDownReceiverParticipant}
                                    onChange={setFfDownReceiverParticipant}
                                    options={downParticipants.map((item) => ({
                                      value: item.participantCode,
                                      primary:
                                        item.participantName ?? item.participantCode,
                                      secondary: item.participantCode,
                                    }))}
                                    hint={`该渠道已登记 ${downParticipants.length} 个 9 位机构参与者`}
                                  />
                                ) : (
                                  <label className="dialog-field">
                                    <span>接收方参与者（RvBrId，可选）</span>
                                    <input
                                      className="mono"
                                      value={ffDownReceiverParticipant}
                                      maxLength={9}
                                      placeholder="9 位数字、平台 0 或留空"
                                      onChange={(event) =>
                                        setFfDownReceiverParticipant(
                                          event.target.value,
                                        )
                                      }
                                    />
                                  </label>
                                )}
                              </div>
                            );
                          })()}
                        </section>
                      ) : (
                        (() => {
                          const senderTarget = targetByCode.get(ffSenderChannel);
                          const receiverTarget =
                            targetByCode.get(ffReceiverChannel);
                          const senderParticipants =
                            senderTarget?.participants ?? [];
                          const receiverParticipants =
                            receiverTarget?.participants ?? [];
                          const toExchange = ffReceiverChannel === "000000";
                          return (
                            <section className="form-section">
                              <div className="form-section-head">
                                <div className="form-section-heading">
                                  <span className="form-section-num is-primary">
                                    1
                                  </span>
                                  <span className="form-section-title">
                                    收发参与方
                                  </span>
                                </div>
                                <span className="form-section-note">
                                  点对点路由；平台渠道自动带出 0，发往票交所锁定 000000000
                                </span>
                              </div>
                              <div className="form-section-grid cols-2">
                                <FilterCombobox
                                  id="public-control-ccm008-sender"
                                  label="发起方渠道 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={ffSenderChannel}
                                  onChange={(value) => {
                                    setFfSenderChannel(value);
                                    const match = targetByCode.get(value);
                                    setFfSenderParticipant(
                                      defaultParticipantForChannel(match),
                                    );
                                  }}
                                  options={targetOptions(targets, {
                                    withSession: true,
                                    withFault: true,
                                  })}
                                  hint={
                                    senderTarget?.memSysStatus === "FA00"
                                      ? "注意：发起方处于 FA00 故障态，入站将被故障门禁拒绝。"
                                      : senderTarget &&
                                          senderTarget.sessionStatus !==
                                            "LOGGED_IN"
                                        ? "提示：发起方当前未登录，开启登录门禁时入站会被拒绝。"
                                        : undefined
                                  }
                                />
                                {senderParticipants.length > 1 ? (
                                  <FilterCombobox
                                    id="public-control-ccm008-sender-participant"
                                    label="发起方参与者（BrId，可选）"
                                    variant="dialog"
                                    includeEmpty={true}
                                    emptyLabel="留空（渠道级）"
                                    value={ffSenderParticipant}
                                    onChange={setFfSenderParticipant}
                                    options={senderParticipants.map((item) => ({
                                      value: item.participantCode,
                                      primary:
                                        item.participantName ?? item.participantCode,
                                      secondary: item.participantCode,
                                    }))}
                                    hint={`该渠道已登记 ${senderParticipants.length} 个 9 位机构参与者`}
                                  />
                                ) : (
                                  <label className="dialog-field">
                                    <span>发起方参与者（BrId，可选）</span>
                                    <input
                                      className="mono"
                                      value={ffSenderParticipant}
                                      maxLength={9}
                                      placeholder="9 位数字、平台填 0 或留空"
                                      onChange={(event) =>
                                        setFfSenderParticipant(event.target.value)
                                      }
                                    />
                                  </label>
                                )}
                                <FilterCombobox
                                  id="public-control-ccm008-receiver"
                                  label="接收方渠道 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={ffReceiverChannel}
                                  onChange={(value) => {
                                    setFfReceiverChannel(value);
                                    if (value === "000000") {
                                      setFfReceiverParticipant("000000000");
                                      return;
                                    }
                                    const match = targetByCode.get(value);
                                    setFfReceiverParticipant(
                                      defaultParticipantForChannel(match),
                                    );
                                  }}
                                  options={freeFormatReceiverOptions(targets)}
                                  hint={
                                    receiverTarget?.memSysStatus === "FA00"
                                      ? "注意：接收方处于 FA00 故障态，按规范票交所将拒绝受理。"
                                      : undefined
                                  }
                                />
                                {!toExchange && receiverParticipants.length > 1 ? (
                                  <FilterCombobox
                                    id="public-control-ccm008-receiver-participant"
                                    label="接收方参与者（RvBrId，可选）"
                                    variant="dialog"
                                    includeEmpty={true}
                                    emptyLabel="留空（渠道级）"
                                    value={ffReceiverParticipant}
                                    onChange={setFfReceiverParticipant}
                                    options={receiverParticipants.map((item) => ({
                                      value: item.participantCode,
                                      primary:
                                        item.participantName ?? item.participantCode,
                                      secondary: item.participantCode,
                                    }))}
                                    hint={`该渠道已登记 ${receiverParticipants.length} 个 9 位机构参与者`}
                                  />
                                ) : (
                                  <label className="dialog-field">
                                    <span>
                                      接收方参与者（RvBrId
                                      {toExchange ? " · 票交所锁定" : "，可选"}）
                                    </span>
                                    <input
                                      className="mono"
                                      value={
                                        toExchange
                                          ? "000000000"
                                          : ffReceiverParticipant
                                      }
                                      maxLength={9}
                                      readOnly={toExchange}
                                      aria-readonly={toExchange || undefined}
                                      placeholder="9 位数字、平台填 0 或留空（票交所 000000000）"
                                      onChange={(event) => {
                                        if (!toExchange) {
                                          setFfReceiverParticipant(
                                            event.target.value,
                                          );
                                        }
                                      }}
                                    />
                                  </label>
                                )}
                              </div>
                            </section>
                          );
                        })()
                      )}

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">正文与附件</span>
                          </div>
                          <span className="form-section-note">
                            正文必填（1—1000 字）；附件上限{" "}
                            {ccm008Down ? "2,097,152" : "2,000,000"} 字符且与白名单后缀成对填写
                          </span>
                        </div>
                        <label className="dialog-field">
                          <span>正文内容（Cnts）*</span>
                          <textarea
                            value={ffContent}
                            maxLength={MAX_QUERY_CONTENT_LENGTH}
                            rows={3}
                            required
                            placeholder="必填：填写自由格式正文（1—1000 字）"
                            onChange={(event) =>
                              setFfContent(event.target.value)
                            }
                          />
                        </label>
                        <div className="form-section-grid cols-2">
                          <label className="dialog-field">
                            <span>附件后缀（FileSuffix，可选）</span>
                            <input
                              className="mono"
                              value={ffFileSuffix}
                              maxLength={5}
                              placeholder="例如 pdf / png / docx（最长 4 位，自动去除前导点）"
                              onChange={(event) =>
                                setFfFileSuffix(
                                  event.target.value
                                    .replace(/^\./, "")
                                    .slice(0, 4),
                                )
                              }
                            />
                          </label>
                          <label className="dialog-field">
                            <span>从本地文件载入（可选，自动转 Base64）</span>
                            <input
                              type="file"
                              accept=".jpg,.jpeg,.png,.gif,.bmp,.xls,.xlsx,.et,.doc,.docx,.wps,.ppt,.pps,.dps,.pdf,.zip,.rar"
                              onChange={handleAttachmentFileSelect}
                            />
                          </label>
                        </div>
                        <label className="dialog-field">
                          <span>
                            附件 Base64（Att，可选 · 当前{" "}
                            {ffAttachmentBase64.replace(/\s+/g, "").length.toLocaleString()}{" "}
                            /{" "}
                            {(ccm008Down
                              ? DOWNLINK_ATTACHMENT_MAX_LENGTH
                              : UPLINK_ATTACHMENT_MAX_LENGTH
                            ).toLocaleString()}{" "}
                            字符）
                          </span>
                          <textarea
                            className="mono"
                            rows={3}
                            value={ffAttachmentBase64}
                            placeholder="可直接粘贴标准 Base64 文本或通过上方文件选择器导入；填写时须同步填写合法附件后缀"
                            onChange={(event) =>
                              setFfAttachmentBase64(event.target.value)
                            }
                          />
                        </label>
                        {(ffAttachmentBase64 || ffFileSuffix) && (
                          <div className="toolbar public-control-row-tools">
                            <button
                              type="button"
                              className="ghost"
                              onClick={() => {
                                setFfAttachmentBase64("");
                                setFfFileSuffix("");
                              }}
                            >
                              清空附件与后缀
                            </button>
                          </div>
                        )}
                      </section>
                      {renderExtensionSection(3, "例如 FreeFormatTag")}
                    </>
                  ) : dialogCode === CCM009 ? (
                    (() => {
                      const qTarget = targetByCode.get(queryChannel);
                      const rTarget = targetByCode.get(responderChannel);
                      const qParticipants = qTarget?.participants ?? [];
                      const rParticipants = rTarget?.participants ?? [];
                      return (
                        <>
                          <section className="form-section">
                            <div className="form-section-head">
                              <div className="form-section-heading">
                                <span className="form-section-num is-primary">
                                  1
                                </span>
                                <span className="form-section-title">
                                  查询与查复方
                                </span>
                              </div>
                              <span className="form-section-note">
                                仅支持已登记 9 位机构参与者的非平台渠道
                              </span>
                            </div>
                            <div className="form-section-grid cols-2">
                              <FilterCombobox
                                id="public-control-ccm009-query-channel"
                                label="查询方渠道 *"
                                variant="dialog"
                                includeEmpty={false}
                                value={queryChannel}
                                onChange={(value) => {
                                  setQueryChannel(value);
                                  const match = participantTargets.find(
                                    (t) => t.channelCode === value,
                                  );
                                  setQueryParticipant(
                                    match?.participantCode ?? "",
                                  );
                                }}
                                options={targetOptions(participantTargets, {
                                  withSession: true,
                                  withFault: true,
                                })}
                                hint={
                                  qTarget?.memSysStatus === "FA00"
                                    ? "注意：查询方处于 FA00 故障态，入站将被故障门禁拒绝。"
                                    : qTarget &&
                                        qTarget.sessionStatus !== "LOGGED_IN"
                                      ? "提示：查询方当前未登录，开启登录门禁时入站会被拒绝。"
                                      : undefined
                                }
                              />
                              {qParticipants.length > 1 ? (
                                <FilterCombobox
                                  id="public-control-ccm009-query-participant"
                                  label="查询方参与者 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={queryParticipant}
                                  onChange={setQueryParticipant}
                                  options={qParticipants.map((item) => ({
                                    value: item.participantCode,
                                    primary:
                                      item.participantName ??
                                      item.participantCode,
                                    secondary: item.participantCode,
                                  }))}
                                  hint={`该渠道已登记 ${qParticipants.length} 个机构参与者`}
                                />
                              ) : (
                                <label className="dialog-field">
                                  <span>查询方参与者 *</span>
                                  <input
                                    className="mono"
                                    value={queryParticipant}
                                    maxLength={9}
                                    required
                                    placeholder="9 位已登记机构参与者代码"
                                    onChange={(event) =>
                                      setQueryParticipant(event.target.value)
                                    }
                                  />
                                </label>
                              )}
                              <FilterCombobox
                                id="public-control-ccm009-responder-channel"
                                label="查复方渠道 *"
                                variant="dialog"
                                includeEmpty={false}
                                value={responderChannel}
                                onChange={(value) => {
                                  setResponderChannel(value);
                                  const match = participantTargets.find(
                                    (t) => t.channelCode === value,
                                  );
                                  setResponderParticipant(
                                    match?.participantCode ?? "",
                                  );
                                }}
                                options={targetOptions(participantTargets, {
                                  withFault: true,
                                })}
                                hint={
                                  rTarget?.memSysStatus === "FA00"
                                    ? "注意：查复方处于 FA00 故障态，票交所将拒绝受理。"
                                    : undefined
                                }
                              />
                              {rParticipants.length > 1 ? (
                                <FilterCombobox
                                  id="public-control-ccm009-responder-participant"
                                  label="查复方参与者 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={responderParticipant}
                                  onChange={setResponderParticipant}
                                  options={rParticipants.map((item) => ({
                                    value: item.participantCode,
                                    primary:
                                      item.participantName ??
                                      item.participantCode,
                                    secondary: item.participantCode,
                                  }))}
                                  hint={`该渠道已登记 ${rParticipants.length} 个机构参与者`}
                                />
                              ) : (
                                <label className="dialog-field">
                                  <span>查复方参与者 *</span>
                                  <input
                                    className="mono"
                                    value={responderParticipant}
                                    maxLength={9}
                                    required
                                    placeholder="9 位已登记机构参与者代码"
                                    onChange={(event) =>
                                      setResponderParticipant(event.target.value)
                                    }
                                  />
                                </label>
                              )}
                            </div>
                          </section>

                          <section className="form-section is-white">
                            <div className="form-section-head">
                              <div className="form-section-heading">
                                <span className="form-section-num">2</span>
                                <span className="form-section-title">
                                  查询书信息与内容
                                </span>
                              </div>
                              <span className="form-section-note">
                                8 位查询书号同渠道当日与查复书号共同唯一
                              </span>
                            </div>
                            <div className="form-section-grid cols-2">
                              <div className="dialog-field">
                                <span>查询日期 *（当日锁定）</span>
                                <input
                                  className="mono"
                                  value={defaultBusinessDate || queryDate}
                                  readOnly
                                  aria-readonly="true"
                                  title="CCM009 查询日期固定为当前票交所系统营业日"
                                />
                              </div>
                              <label className="dialog-field">
                                <span>查询书号（8 位数字）*</span>
                                <input
                                  className="mono"
                                  value={queryId}
                                  maxLength={8}
                                  required
                                  placeholder="8 位当日唯一数字"
                                  onChange={(event) =>
                                    setQueryId(event.target.value)
                                  }
                                />
                              </label>
                            </div>
                            <label className="dialog-field">
                              <span>
                                查询内容（{queryContent.trim().length}/
                                {MAX_QUERY_CONTENT_LENGTH} 字）*
                              </span>
                              <textarea
                                value={queryContent}
                                maxLength={MAX_QUERY_CONTENT_LENGTH}
                                rows={3}
                                required
                                onChange={(event) =>
                                  setQueryContent(event.target.value)
                                }
                              />
                            </label>
                          </section>
                          {renderExtensionSection(3, "例如 QueryTraceId")}
                        </>
                      );
                    })()
                  ) : dialogCode === CCM010 ? (
                    (() => {
                      const lockedChannelByOriginal = Boolean(
                        selectedOriginalQuery?.receiverChannelCode,
                      );
                      const lockedParticipantByOriginal =
                        isValidNineDigitParticipant(
                          selectedOriginalQuery?.receiverParticipantCode,
                        );
                      const origInitiatorTarget = selectedOriginalQuery
                        ?.senderChannelCode
                        ? targetByCode.get(
                            selectedOriginalQuery.senderChannelCode,
                          )
                        : null;
                      const replyTarget = targetByCode.get(replyChannel);
                      const replyParticipants = replyTarget?.participants ?? [];
                      return (
                        <>
                          <section className="form-section">
                            <div className="form-section-head">
                              <div className="form-section-heading">
                                <span className="form-section-num is-primary">
                                  1
                                </span>
                                <span className="form-section-title">
                                  关联原查询与查复方
                                </span>
                              </div>
                              <span className="form-section-note">
                                查复方须与原 CCM009 的 Rspnr 一致
                              </span>
                            </div>
                            {downlinkQueries.length > 0 ? (
                              <FilterCombobox
                                id="public-control-ccm010-query-select"
                                label="选择原下行 CCM009 报文"
                                variant="dialog"
                                includeEmpty={true}
                                emptyLabel="手动输入实例 ID"
                                value={
                                  selectedOriginalQuery
                                    ? String(selectedOriginalQuery.id)
                                    : ""
                                }
                                onChange={(value) => {
                                  const syncId =
                                    ++ccm010SyncRequestIdRef.current;
                                  setOriginalQueryInstanceId(value);
                                  const matched = downlinkQueries.find(
                                    (item) => String(item.id) === value,
                                  );
                                  if (matched?.receiverChannelCode) {
                                    setReplyChannel(matched.receiverChannelCode);
                                    setReplyParticipant(
                                      resolveResponderParticipant(matched),
                                    );
                                  }
                                  if (value && !isParsedDownlinkQuery(matched)) {
                                    syncDownlinkQueryDetail(value, syncId);
                                  }
                                }}
                                options={downlinkQueries.map((item) => ({
                                  value: String(item.id),
                                  primary: `#${item.id} · ${
                                    item.queryId ? `书号 ${item.queryId}` : "CCM009"
                                  } · ${item.senderChannelCode ?? "-"} → ${
                                    item.receiverChannelCode ?? "-"
                                  }${item.replied ? "（已查复）" : "（待查复）"}`,
                                  secondary: `${item.queryDate ?? "-"} · ${item.messageId ?? ""}`,
                                }))}
                              />
                            ) : (
                              <p className="dialog-warning">
                                当前暂无已转发给查复方的下行 CCM.009.002 记录，请先发起业务查询后再执行查复（或手动输入原下行实例 ID）。
                              </p>
                            )}
                            <div className="form-section-grid cols-3">
                              <label className="dialog-field">
                                <span>原下行 CCM009 实例 ID *</span>
                                <input
                                  className="mono"
                                  value={originalQueryInstanceId}
                                  required
                                  placeholder="输入下行 CCM009 主键 ID"
                                  onChange={(event) => {
                                    const nextId = event.target.value;
                                    const syncId =
                                      ++ccm010SyncRequestIdRef.current;
                                    setOriginalQueryInstanceId(nextId);
                                    const trimmed = nextId.trim();
                                    const matched = downlinkQueries.find(
                                      (item) => String(item.id) === trimmed,
                                    );
                                    if (matched?.receiverChannelCode) {
                                      setReplyChannel(
                                        matched.receiverChannelCode,
                                      );
                                      setReplyParticipant(
                                        resolveResponderParticipant(matched),
                                      );
                                    }
                                    if (
                                      /^\d+$/.test(trimmed) &&
                                      !isParsedDownlinkQuery(matched)
                                    ) {
                                      syncDownlinkQueryDetail(trimmed, syncId);
                                    }
                                  }}
                                />
                              </label>
                              <FilterCombobox
                                id="public-control-ccm010-reply-channel"
                                label={
                                  lockedChannelByOriginal
                                    ? "查复方渠道 *（按原查询锁定）"
                                    : "查复方渠道 *"
                                }
                                variant="dialog"
                                includeEmpty={false}
                                disabled={lockedChannelByOriginal}
                                value={replyChannel}
                                onChange={(value) => {
                                  setReplyChannel(value);
                                  const match = participantTargets.find(
                                    (t) => t.channelCode === value,
                                  );
                                  setReplyParticipant(
                                    match?.participantCode ?? "",
                                  );
                                }}
                                options={targetOptions(participantTargets, {
                                  withSession: true,
                                  withFault: true,
                                })}
                                hint={
                                  replyTarget?.memSysStatus === "FA00"
                                    ? "注意：查复方处于 FA00 故障态，入站将被拒绝。"
                                    : replyTarget &&
                                        replyTarget.sessionStatus !==
                                          "LOGGED_IN"
                                      ? "提示：查复方当前未登录，开启登录门禁时会被拒绝。"
                                      : undefined
                                }
                              />
                              {!lockedParticipantByOriginal &&
                              replyParticipants.length > 1 ? (
                                <FilterCombobox
                                  id="public-control-ccm010-reply-participant"
                                  label="查复方参与者 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={replyParticipant}
                                  onChange={setReplyParticipant}
                                  options={replyParticipants.map((item) => ({
                                    value: item.participantCode,
                                    primary:
                                      item.participantName ??
                                      item.participantCode,
                                    secondary: item.participantCode,
                                  }))}
                                />
                              ) : (
                                <label className="dialog-field">
                                  <span>
                                    查复方参与者 *
                                    {lockedParticipantByOriginal
                                      ? "（按原查询锁定）"
                                      : ""}
                                  </span>
                                  <input
                                    className="mono"
                                    value={replyParticipant}
                                    maxLength={9}
                                    readOnly={lockedParticipantByOriginal}
                                    aria-readonly={
                                      lockedParticipantByOriginal || undefined
                                    }
                                    required
                                    placeholder="须与原 CCM009 一致"
                                    onChange={(event) => {
                                      if (!lockedParticipantByOriginal) {
                                        setReplyParticipant(event.target.value);
                                      }
                                    }}
                                  />
                                </label>
                              )}
                            </div>
                            {selectedOriginalQuery && (
                              <div className="certificate-current ccm010-original-preview">
                                <div className="ccm010-original-head">
                                  <span>原查询书规范要素回显（自动带入 CCM.010 报文）</span>
                                  <span
                                    className={`pill ${
                                      selectedOriginalQuery.replied
                                        ? "status-completed"
                                        : "status-pending"
                                    }`}
                                  >
                                    {selectedOriginalQuery.replied
                                      ? "已有查复记录"
                                      : "待查复"}
                                  </span>
                                </div>
                                <dl className="certificate-meta">
                                  <dt>原报文标识（OrgnlMsgId）</dt>
                                  <dd className="mono">
                                    {selectedOriginalQuery.messageId ?? "-"}
                                  </dd>
                                  <dt>原报文时间（CreDtTm）</dt>
                                  <dd className="mono">
                                    {formatCertificateTime(
                                      selectedOriginalQuery.messageCreatedAt,
                                    )}
                                  </dd>
                                  <dt>原查询方（Qryr）</dt>
                                  <dd className="mono">
                                    {selectedOriginalQuery.senderChannelCode ??
                                      "-"}{" "}
                                    /{" "}
                                    {selectedOriginalQuery.senderParticipantCode ??
                                      "-"}
                                    {origInitiatorTarget?.memSysStatus ===
                                      "FA00" && " · ⚠ FA00故障"}
                                  </dd>
                                  <dt>原查询日期 / 书号</dt>
                                  <dd className="mono">
                                    {selectedOriginalQuery.queryDate ?? "-"} ·{" "}
                                    {selectedOriginalQuery.queryId ?? "-"}
                                  </dd>
                                  <dt>原查询正文（Cnts）</dt>
                                  <dd>
                                    {selectedOriginalQuery.queryContent || "-"}
                                  </dd>
                                </dl>
                                {origInitiatorTarget?.memSysStatus ===
                                  "FA00" && (
                                  <p className="dialog-warning">
                                    原查询方渠道 {selectedOriginalQuery.senderChannelCode} 当前处于 FA00 故障状态，按规范票交所将拒绝受理发往该渠道的查复。
                                  </p>
                                )}
                              </div>
                            )}
                          </section>

                          <section className="form-section is-white">
                            <div className="form-section-head">
                              <div className="form-section-heading">
                                <span className="form-section-num">2</span>
                                <span className="form-section-title">
                                  查复书信息与内容
                                </span>
                              </div>
                              <span className="form-section-note">
                                查复日期当日锁定且不得早于原查询日期
                              </span>
                            </div>
                            <div className="form-section-grid cols-2">
                              <div className="dialog-field">
                                <span>查复日期 *（当日锁定）</span>
                                <input
                                  className="mono"
                                  value={defaultBusinessDate || replyDate}
                                  readOnly
                                  aria-readonly="true"
                                  title="CCM010 查复日期锁定为当前票交所系统营业日，保证本渠道当日书号唯一"
                                />
                              </div>
                              <label className="dialog-field">
                                <span>查复书号（8 位数字）*</span>
                                <input
                                  className="mono"
                                  value={replyId}
                                  maxLength={8}
                                  required
                                  placeholder="8 位当日唯一数字"
                                  onChange={(event) =>
                                    setReplyId(event.target.value)
                                  }
                                />
                              </label>
                            </div>
                            <label className="dialog-field">
                              <span>
                                查复内容（{replyContent.trim().length}/
                                {MAX_QUERY_CONTENT_LENGTH} 字）*
                              </span>
                              <textarea
                                value={replyContent}
                                maxLength={MAX_QUERY_CONTENT_LENGTH}
                                rows={3}
                                required
                                onChange={(event) =>
                                  setReplyContent(event.target.value)
                                }
                              />
                            </label>
                          </section>
                          {renderExtensionSection(3, "例如 ReplyTraceId")}
                        </>
                      );
                    })()
                  ) : dialogCode === CCM013 ? (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">
                              {ccm013Up ? "上送渠道与证书变更" : "下发范围与变更配置"}
                            </span>
                          </div>
                          <span className="form-section-note">
                            {ccm013Up
                              ? "ChngTp 仅允许 CC00 / CC02"
                              : "签名值内嵌票交所当前 SM2 证书"}
                          </span>
                        </div>

                        {ccm013Up ? (
                          <>
                            <FilterCombobox
                              id="public-control-ccm013-up-channel"
                              label="上送渠道 *"
                              variant="dialog"
                              includeEmpty={false}
                              value={targetChannelCode}
                              onChange={(value) => {
                                setTargetChannelCode(value);
                                setCertificateResult(null);
                                setFormError("");
                              }}
                              options={targets.map((target) => ({
                                value: target.channelCode,
                                primary: target.channelName ?? target.channelCode,
                                secondary: `${target.channelCode} · ${
                                  target.participantCode
                                    ? `参与者 ${target.participantCode}`
                                    : "平台渠道（000000000）"
                                }${target.memSysStatus === "FA00" ? " · FA00故障" : ""}`,
                              }))}
                              hint="上送报文头 OrigSender 取该渠道；渠道级 CCM013 报文标识号参与者段固定为 000000000。"
                            />
                            <div className="form-section-grid cols-2">
                              <FilterCombobox
                                id="public-control-ccm013-up-type"
                                label="证书变更类型 *"
                                variant="dialog"
                                includeEmpty={false}
                                value={certificateChangeType}
                                onChange={(value) => {
                                  setCertificateChangeType(value);
                                  setCertificateResult(null);
                                  setFormError("");
                                }}
                                options={codeOptions(
                                  CERTIFICATE_CHANGE_TYPE_OPTIONS,
                                )}
                                hint="CC00 生成新渠道证书加签；CC02 使用当前证书加签撤销。"
                              />
                              <div className="certificate-current">
                                <span>渠道当前生效证书</span>
                                {selectedActiveCertificate ? (
                                  <>
                                    <strong
                                      className="mono"
                                      title={
                                        selectedActiveCertificate.certificateFingerprint
                                      }
                                    >
                                      {shortFingerprint(
                                        selectedActiveCertificate.certificateFingerprint,
                                      )}
                                    </strong>
                                    <small>
                                      {selectedActiveCertificate.changeType} ·{" "}
                                      {formatCertificateTime(
                                        selectedActiveCertificate.boundAt,
                                      )}
                                    </small>
                                  </>
                                ) : (
                                  <>
                                    <strong>未绑定</strong>
                                    <small>
                                      上送 CC00 后票交所会登记该渠道证书。
                                    </small>
                                  </>
                                )}
                              </div>
                            </div>
                            {certificateChangeType === "CC02" &&
                              !selectedActiveCertificate && (
                                <p className="dialog-warning">
                                  该渠道当前没有生效证书，票交所会返回失败确认（CIM.001.002），
                                  不会写入证书状态。可先上送 CC00 新增证书。
                                </p>
                              )}
                          </>
                        ) : (
                          <>
                            <div
                              className="certificate-scope-group"
                              role="radiogroup"
                              aria-label="证书下发范围"
                            >
                              {CERTIFICATE_SCOPE_OPTIONS.map((option) => (
                                <label
                                  key={option.value}
                                  className={`certificate-scope-option${
                                    certificateScope === option.value
                                      ? " is-selected"
                                      : ""
                                  }`}
                                >
                                  <input
                                    type="radio"
                                    name="certificateScope"
                                    value={option.value}
                                    checked={certificateScope === option.value}
                                    onChange={() => {
                                      setCertificateScope(option.value);
                                      setRotateExchangeCertificate(
                                        option.value === "BROADCAST" &&
                                          certificateChangeType === "CC00",
                                      );
                                    }}
                                  />
                                  <strong>{option.label}</strong>
                                  <small>
                                    {option.value === "SINGLE"
                                      ? "票交所向所选渠道点对点下发证书"
                                      : "票交所更换证书时向全市场广播"}
                                  </small>
                                </label>
                              ))}
                            </div>
                            <div
                              className={`form-section-grid ${
                                certificateScope === "SINGLE"
                                  ? "cols-2"
                                  : "cols-1"
                              }`}
                            >
                              {certificateScope === "SINGLE" && (
                                <FilterCombobox
                                  id="public-control-ccm013-down-channel"
                                  label="目标渠道 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={targetChannelCode}
                                  onChange={setTargetChannelCode}
                                  options={targetOptions(targets)}
                                  hint={
                                    selectedTarget?.internal
                                      ? "内部虚拟渠道：只保存报文，不创建 HTTP 下行任务。"
                                      : "外部渠道：保存报文并登记 PENDING 下行任务。"
                                  }
                                />
                              )}
                              <FilterCombobox
                                id="public-control-ccm013-down-type"
                                label="证书变更类型 *"
                                variant="dialog"
                                includeEmpty={false}
                                value={certificateChangeType}
                                onChange={(value) => {
                                  setCertificateChangeType(value);
                                  if (value !== "CC00") {
                                    setRotateExchangeCertificate(false);
                                  } else if (certificateScope === "BROADCAST") {
                                    setRotateExchangeCertificate(true);
                                  }
                                }}
                                options={codeOptions(
                                  CERTIFICATE_CHANGE_TYPE_OPTIONS,
                                )}
                                hint="ChngTp 只允许 CC00 新增/更换和 CC02 撤销；CC01 不适用于 CCM013。"
                              />
                            </div>
                            {certificateChangeType === "CC00" && (
                              <label className="ccm-inline-checkbox">
                                <input
                                  type="checkbox"
                                  checked={rotateExchangeCertificate}
                                  onChange={(event) =>
                                    setRotateExchangeCertificate(
                                      event.target.checked,
                                    )
                                  }
                                />
                                <span>
                                  先轮换生成新的票交所 SM2 证书再签发（符合规范「票交所换证用新证书广播」场景；取消勾选则沿用当前票交所证书补发）
                                </span>
                              </label>
                            )}
                            {certificateChangeType === "CC02" && (
                              <p className="dialog-warning">
                                下行 CC02 仅以当前票交所证书签发撤销通知报文供接收端联调解析，不会删除本机票交所密钥。
                              </p>
                            )}
                            <div className="certificate-current certificate-current--signature">
                              <span>CdesSgntr 签名证书</span>
                              <strong
                                className="mono"
                                title={exchangeCertificate?.fingerprint}
                              >
                                {exchangeCertificate
                                  ? shortFingerprint(
                                      exchangeCertificate.fingerprint,
                                    )
                                  : "尚未加载"}
                              </strong>
                              <small>
                                {certificateChangeType === "CC00" &&
                                rotateExchangeCertificate
                                  ? "发送前将自动轮换生成全新票交所 SM2 证书并写入 CdesSgntr，接收渠道须用新证书验签。"
                                  : "签名值内嵌票交所当前 SM2 证书，接收渠道据此更新票交所信任证书。"}
                              </small>
                            </div>
                          </>
                        )}
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">
                              扩展信息（ExtInfs，可选）
                            </span>
                          </div>
                          <span className="form-section-note">
                            填写时须同时提供属性名和属性值
                          </span>
                        </div>
                        {extensions.length > 0 && (
                          <div className="public-control-rows">
                            {extensions.map((row, index) => (
                              <div
                                className="public-control-row"
                                key={`ext-${index}`}
                              >
                                <label className="dialog-field">
                                  <span>属性名</span>
                                  <input
                                    value={row.name}
                                    maxLength={MAX_EXTENSION_NAME_LENGTH}
                                    placeholder="例如 CertificateScene"
                                    onChange={(event) =>
                                      updateExtension(
                                        index,
                                        "name",
                                        event.target.value,
                                      )
                                    }
                                  />
                                </label>
                                <label className="dialog-field is-wide">
                                  <span>属性值</span>
                                  <input
                                    value={row.value}
                                    maxLength={MAX_EXTENSION_VALUE_LENGTH}
                                    placeholder="扩展属性值"
                                    onChange={(event) =>
                                      updateExtension(
                                        index,
                                        "value",
                                        event.target.value,
                                      )
                                    }
                                  />
                                </label>
                                <button
                                  type="button"
                                  className="ghost public-control-row-remove"
                                  onClick={() => removeExtension(index)}
                                >
                                  删除
                                </button>
                              </div>
                            ))}
                          </div>
                        )}
                        <div className="toolbar public-control-row-tools">
                          <button
                            type="button"
                            className="ghost"
                            onClick={addExtension}
                            disabled={extensions.length >= MAX_ROWS}
                          >
                            添加扩展信息
                          </button>
                          <span className="muted">
                            {extensions.length > 0
                              ? `已添加 ${extensions.length} 项扩展属性`
                              : "不填写则不生成 ExtInfs 节点"}
                          </span>
                        </div>
                      </section>

                      {ccm013Up && certificateResult && (
                        <div
                          className={`certificate-result ${
                            certificateResult.processingStatus === "COMPLETED"
                              ? "is-success"
                              : "is-failure"
                          }`}
                        >
                          <div className="certificate-result-head">
                            <strong>
                              {certificateResult.processingStatus ===
                              "COMPLETED"
                                ? certificateResult.changeType === "CC02"
                                  ? "票交所已确认证书撤销"
                                  : "票交所已确认证书绑定"
                                : "票交所拒绝了证书上送"}
                            </strong>
                            <StatusPill
                              value={certificateResult.processingStatus}
                              labels={STATUS_LABELS}
                            />
                          </div>
                          <dl className="certificate-meta">
                            <dt>证书状态</dt>
                            <dd>
                              {certificateStatusLabel(
                                certificateResult.certificateStatus,
                              )}
                            </dd>
                            {certificateResult.processingStatus ===
                              "COMPLETED" && (
                              <>
                                <dt>证书主体</dt>
                                <dd className="mono">
                                  {certificateResult.certificateSubject ?? "-"}
                                </dd>
                                <dt>序列号</dt>
                                <dd className="mono">
                                  {certificateResult.certificateSerial ?? "-"}
                                </dd>
                                <dt>SHA-256</dt>
                                <dd
                                  className="mono certificate-fingerprint"
                                  title={
                                    certificateResult.certificateFingerprint
                                  }
                                >
                                  {shortFingerprint(
                                    certificateResult.certificateFingerprint,
                                  )}
                                </dd>
                              </>
                            )}
                            <dt>CIM001</dt>
                            <dd>
                              {certificateResult.confirmationResultCode ?? "-"}{" "}
                              ·{" "}
                              {certificateResult.confirmationResultMessage ??
                                certificateResult.resultMessage}
                            </dd>
                            {certificateResult.autoDownlinkMessageInstanceId && (
                              <>
                                <dt>平台自动下发 CCM013</dt>
                                <dd className="mono">
                                  {certificateResult.autoDownlinkMessageId ??
                                    `报文 #${certificateResult.autoDownlinkMessageInstanceId}`}
                                  （按规范 5.13 平台绑证后自动下发票交所证书）
                                </dd>
                              </>
                            )}
                          </dl>
                          <div className="toolbar certificate-result-actions">
                            <button
                              type="button"
                              className="ghost"
                              onClick={() => {
                                setDialogCode(null);
                                openDetail(certificateResult.messageInstanceId);
                              }}
                            >
                              查看上行 CCM013
                            </button>
                            <button
                              type="button"
                              className="ghost"
                              disabled={
                                !certificateResult.confirmationMessageInstanceId
                              }
                              onClick={() => {
                                setDialogCode(null);
                                openDetail(
                                  certificateResult.confirmationMessageInstanceId,
                                );
                              }}
                            >
                              查看 CIM001 确认
                            </button>
                            {certificateResult.autoDownlinkMessageInstanceId && (
                              <button
                                type="button"
                                className="ghost"
                                onClick={() => {
                                  setDialogCode(null);
                                  openDetail(
                                    certificateResult.autoDownlinkMessageInstanceId,
                                  );
                                }}
                              >
                                查看自动下发 CCM013
                              </button>
                            )}
                          </div>
                        </div>
                      )}
                    </>
                  ) : dialogCode === CCM005 ? (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">
                              操作类型与申请渠道
                            </span>
                          </div>
                          <span className="form-section-note">
                            ActnTp/TpMk · 渠道级报文（MsgId 第 7—15 位固定 000000000）
                          </span>
                        </div>
                        <div
                          className="certificate-scope-group"
                          role="radiogroup"
                          aria-label="登录退出操作类型"
                        >
                          {SESSION_ACTION_OPTIONS.map((option) => (
                            <label
                              key={`ccm005-${option.value}`}
                              className={`certificate-scope-option${
                                sessionActionType === option.value
                                  ? " is-selected"
                                  : ""
                              }`}
                            >
                              <input
                                type="radio"
                                name="ccm005ActionType"
                                value={option.value}
                                checked={sessionActionType === option.value}
                                onChange={(event) => {
                                  setSessionActionType(event.target.value);
                                  setSessionResult(null);
                                  setFormError("");
                                }}
                              />
                              <span>{option.label}</span>
                            </label>
                          ))}
                        </div>
                        <FilterCombobox
                          id="public-control-ccm005-channel"
                          label="申请渠道（6 位业务办理渠道代码）*"
                          variant="dialog"
                          includeEmpty={false}
                          value={targetChannelCode}
                          onChange={(value) => {
                            setTargetChannelCode(value);
                            setSessionResult(null);
                            setFormError("");
                          }}
                          options={targetOptions(ccm005Targets, {
                            withSession: true,
                            withFault: true,
                          })}
                          hint={
                            selectedTarget?.memSysStatus === "FA00"
                              ? "注意：该渠道处于 CCM.014 故障态（FA00），发起登录/退出会被故障门禁拒绝，请先广播 FA01 恢复。"
                              : sessionActionType === "TM00" &&
                                  selectedTarget?.sessionStatus === "LOGGED_IN"
                                ? "提示：该渠道当前已在线（LOGGED_IN），重复发送 TM00 登录按幂等成功处理并回 CCM.006.002。"
                                : sessionActionType === "TM00" &&
                                    selectedTarget?.sessionStatus === "FORCED_OUT"
                                  ? "提示：该渠道当前处于强制退出（FORCED_OUT），发送 TM00 登录成功后将恢复在线会话。"
                                  : sessionActionType === "TM01" &&
                                      selectedTarget &&
                                      selectedTarget.sessionStatus !== "LOGGED_IN"
                                    ? `提示：该渠道当前状态为 ${SESSION_STATUS_LABELS[selectedTarget.sessionStatus] ?? selectedTarget.sessionStatus}，发送 TM01 退出按幂等处理。`
                                    : selectedTarget?.internal
                                      ? "内部虚拟渠道：本机入站受理并生成 CCM.006.002（NOT_REQUIRED，不创建 HTTP 下行任务）。"
                                      : "外部直连渠道：本机入站受理并生成 CCM.006.002，同时登记 PENDING 异步下行任务。"
                          }
                        />
                        {selectedTarget &&
                          !selectedActiveCertificate && (
                            <p className="field-hint">
                              提示：该渠道当前尚未绑定生效中的 CCM.013 数字证书；若系统开启了「证书绑定门禁」，登录/退出请求均将被拦截，可先在本页上送 CCM.013（CC00）。
                            </p>
                          )}
                      </section>

                      {renderExtensionSection(2, "例如 ClientVersion")}

                      {sessionResult && (
                        <div
                          className={`certificate-result ${
                            sessionResult.status === "COMPLETED"
                              ? "is-success"
                              : "is-failure"
                          }`}
                        >
                          <div className="certificate-result-head">
                            <strong>
                              {sessionResult.status === "COMPLETED"
                                ? sessionResult.actionType === "TM01"
                                  ? "票交所已应答退出申请（CCM.006.002）"
                                  : "票交所已应答登录申请（CCM.006.002）"
                                : "票交所拒绝了登录/退出申请"}
                            </strong>
                            <StatusPill
                              value={sessionResult.status}
                              labels={STATUS_LABELS}
                            />
                          </div>
                          <dl className="certificate-meta">
                            <dt>最新会话状态</dt>
                            <dd>
                              {SESSION_STATUS_LABELS[sessionResult.sessionStatus] ??
                                sessionResult.sessionStatus ??
                                "-"}
                            </dd>
                            <dt>上行 CCM005</dt>
                            <dd className="mono">
                              {sessionResult.ccm005MessageId ?? "-"}
                            </dd>
                            <dt>下行 CCM006</dt>
                            <dd className="mono">
                              {sessionResult.ccm006MessageId ?? "-"}
                            </dd>
                            <dt>应答结果（BizCtrlInf）</dt>
                            <dd>
                              {sessionResult.ccm006ProcessCode ?? "-"} ·{" "}
                              {sessionResult.ccm006ProcessMessage ??
                                sessionResult.resultMessage ??
                                "-"}
                            </dd>
                            <dt>CCM006 投递</dt>
                            <dd>
                              {sessionResult.deliveryMode === "INTERNAL"
                                ? "内部虚拟渠道（本机留痕 · NOT_REQUIRED）"
                                : sessionResult.deliveryMode === "DOWNLINK"
                                  ? `外部直连下行（${SEND_LABELS[sessionResult.sendStatus] ?? sessionResult.sendStatus ?? "PENDING"}）`
                                  : "-"}
                            </dd>
                          </dl>
                          <div className="toolbar certificate-result-actions">
                            <button
                              type="button"
                              className="ghost"
                              disabled={!sessionResult.messageInstanceId}
                              onClick={() => {
                                setDialogCode(null);
                                openDetail(sessionResult.messageInstanceId);
                              }}
                            >
                              查看上行 CCM005
                            </button>
                            <button
                              type="button"
                              className="ghost"
                              disabled={!sessionResult.ccm006InstanceId}
                              onClick={() => {
                                setDialogCode(null);
                                openDetail(sessionResult.ccm006InstanceId);
                              }}
                            >
                              查看下行 CCM006
                            </button>
                          </div>
                        </div>
                      )}
                    </>
                  ) : dialogCode === CCM007 ? (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">目标渠道</span>
                          </div>
                          <span className="form-section-note">
                            仅已登录的适用渠道可触发强制退出（不含供应链平台 MT05）
                          </span>
                        </div>
                        <FilterCombobox
                          id="public-control-target"
                          label="目标渠道 *"
                          variant="dialog"
                          includeEmpty={false}
                          value={targetChannelCode}
                          onChange={setTargetChannelCode}
                          options={targetOptions(ccm007Targets, {
                            withSession: true,
                          })}
                          hint={
                            selectedTarget &&
                            selectedTarget.sessionStatus === "FORCED_OUT"
                              ? "提示：该渠道已处于强制退出状态（FORCED_OUT），再次发送 CCM007 会被拒绝，需先通过本页 CCM005 重新登录。"
                              : selectedTarget &&
                                  selectedTarget.sessionStatus !== "LOGGED_IN"
                                ? "提示：该渠道当前未登录（LOGGED_OUT），发送 CCM007 强制退出会被拒绝，请先通过本页 CCM005 登录该渠道。"
                                : selectedTarget?.internal
                                  ? "内部虚拟渠道：只保存报文，不创建 HTTP 下行任务。"
                                  : "外部渠道：保存报文并登记 PENDING 下行任务。"
                          }
                        />
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">
                              强制退出原因
                            </span>
                          </div>
                          <span className="form-section-note">
                            {noticeContent.length}/{MAX_NOTICE_CONTENT_LENGTH} 字
                          </span>
                        </div>
                        <label className="dialog-field">
                          <span>退出原因（NtInf/Cnts）*</span>
                          <textarea
                            value={noticeContent}
                            maxLength={MAX_NOTICE_CONTENT_LENGTH}
                            rows={3}
                            required
                            placeholder="填写票交所强制退出该渠道的登录原因"
                            onChange={(event) =>
                              setNoticeContent(event.target.value)
                            }
                          />
                        </label>
                      </section>
                      {renderExtensionSection(3, "例如 ForceLogoutScene")}
                    </>
                  ) : dialogCode === CCM014 ? (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">
                              状态变更与被通知渠道
                            </span>
                          </div>
                          <span className="form-section-note">
                            已填写 {notifiedChannels.length} 个渠道（不含供应链平台 MT05）
                          </span>
                        </div>
                        <FilterCombobox
                          id="public-control-ccm014-status-type"
                          label="状态变更类型 *"
                          variant="dialog"
                          includeEmpty={false}
                          value={statusType}
                          onChange={(nextStatus) => {
                            setStatusType(nextStatus);
                            if (nextStatus === "FA01") {
                              const faultedList = ccm014Targets.filter(
                                (t) => t.memSysStatus === "FA00",
                              );
                              if (
                                faultedList.length > 0 &&
                                notifiedChannels.every(
                                  (row) =>
                                    targetByCode.get(row.channelCode)
                                      ?.memSysStatus !== "FA00",
                                )
                              ) {
                                setNotifiedChannels(
                                  faultedList.map((t) =>
                                    emptyNotifiedChannel(t.channelCode),
                                  ),
                                );
                              }
                            }
                          }}
                          options={codeOptions(MEM_SYS_STATUS_OPTIONS)}
                          hint="对应 StsInf/Tp；FA00 表示故障，FA01 表示恢复正常运行。"
                        />
                        <div className="public-control-rows">
                          {notifiedChannels.map((row, index) => (
                            <div
                              className="public-control-row"
                              key={`channel-${index}`}
                            >
                              <FilterCombobox
                                id={`public-control-ccm014-channel-${index}`}
                                label={
                                  statusType === "FA01"
                                    ? "恢复渠道（MbrId）*"
                                    : "故障渠道（MbrId）*"
                                }
                                variant="dialog"
                                fieldClassName="dialog-field is-wide filter-combobox-field"
                                includeEmpty={false}
                                value={row.channelCode}
                                onChange={(value) =>
                                  updateNotifiedChannel(index, value)
                                }
                                options={ccm014Targets.map((target) => ({
                                  value: target.channelCode,
                                  primary:
                                    target.channelName ?? target.channelCode,
                                  secondary: `${target.channelCode} · ${
                                    target.memSysStatus
                                      ? `当前${MEM_SYS_STATUS_LABELS[target.memSysStatus] ?? target.memSysStatus}`
                                      : "状态未登记"
                                  }`,
                                }))}
                              />
                              <button
                                type="button"
                                className="ghost public-control-row-remove"
                                onClick={() => removeNotifiedChannel(index)}
                                disabled={notifiedChannels.length <= 1}
                              >
                                删除
                              </button>
                            </div>
                          ))}
                        </div>
                        <div className="toolbar public-control-row-tools">
                          <button
                            type="button"
                            className="ghost"
                            onClick={addNotifiedChannel}
                            disabled={
                              notifiedChannels.length >= MAX_ROWS ||
                              notifiedChannels.length >= ccm014Targets.length
                            }
                          >
                            添加渠道
                          </button>
                          <span className="muted">
                            {notifiedChannels.length >= ccm014Targets.length
                              ? "已列出全部适用渠道"
                              : "自动选取未添加的适用渠道（6 位渠道号）"}
                          </span>
                        </div>
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">
                              扩展信息（ExtInfs，可选）
                            </span>
                          </div>
                          <span className="form-section-note">
                            不填写则不生成 ExtInfs
                          </span>
                        </div>
                        {extensions.length > 0 && (
                          <div className="public-control-rows">
                            {extensions.map((row, index) => (
                              <div
                                className="public-control-row"
                                key={`ext-${index}`}
                              >
                                <label className="dialog-field">
                                  <span>属性名 *</span>
                                  <input
                                    value={row.name}
                                    maxLength={MAX_EXTENSION_NAME_LENGTH}
                                    placeholder="例如 FaultReason"
                                    onChange={(event) =>
                                      updateExtension(
                                        index,
                                        "name",
                                        event.target.value,
                                      )
                                    }
                                  />
                                </label>
                                <label className="dialog-field is-wide">
                                  <span>属性值 *</span>
                                  <input
                                    value={row.value}
                                    maxLength={MAX_EXTENSION_VALUE_LENGTH}
                                    placeholder="扩展属性值"
                                    onChange={(event) =>
                                      updateExtension(
                                        index,
                                        "value",
                                        event.target.value,
                                      )
                                    }
                                  />
                                </label>
                                <button
                                  type="button"
                                  className="ghost public-control-row-remove"
                                  onClick={() => removeExtension(index)}
                                >
                                  删除
                                </button>
                              </div>
                            ))}
                          </div>
                        )}
                        <div className="toolbar public-control-row-tools">
                          <button
                            type="button"
                            className="ghost"
                            onClick={addExtension}
                            disabled={extensions.length >= MAX_ROWS}
                          >
                            添加扩展信息
                          </button>
                          <span className="muted">
                            {extensions.length > 0
                              ? `已添加 ${extensions.length} 项扩展属性`
                              : "扩展信息可选"}
                          </span>
                        </div>
                      </section>
                    </>
                  ) : dialogCode === CCM001 ? (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">下发范围与目标渠道</span>
                          </div>
                          <span className="form-section-note">
                            {noticeScope === "BROADCAST"
                              ? "全市场广播（999999）"
                              : selectedTarget?.internal
                                ? "内部虚拟渠道"
                                : "外部直连渠道"}
                          </span>
                        </div>
                        <div
                          className="certificate-scope-group"
                          role="radiogroup"
                          aria-label="营业日通知下发范围"
                        >
                          {CERTIFICATE_SCOPE_OPTIONS.map((option) => (
                            <label
                              key={`ccm001-${option.value}`}
                              className={`certificate-scope-option${
                                noticeScope === option.value
                                  ? " is-selected"
                                  : ""
                              }`}
                            >
                              <input
                                type="radio"
                                name="ccm001Scope"
                                value={option.value}
                                checked={noticeScope === option.value}
                                onChange={() => setNoticeScope(option.value)}
                              />
                              <strong>{option.label}</strong>
                              <small>
                                {option.value === "SINGLE"
                                  ? "向指定业务办理渠道点对点下发"
                                  : "按规范向全市场广播（999999）"}
                              </small>
                            </label>
                          ))}
                        </div>
                        {noticeScope === "SINGLE" && (
                          <FilterCombobox
                            id="public-control-target"
                            label="目标渠道 *"
                            variant="dialog"
                            includeEmpty={false}
                            value={targetChannelCode}
                            onChange={setTargetChannelCode}
                            options={targetOptions(targets)}
                            hint={
                              selectedTarget?.internal
                                ? "内部虚拟渠道：只保存报文，不创建 HTTP 下行任务。"
                                : "外部渠道：保存报文并登记 PENDING 下行任务。"
                            }
                          />
                        )}
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">
                              营业日历明细
                            </span>
                          </div>
                          <span className="form-section-note">
                            已填写 {businessDays.length} 条
                          </span>
                        </div>
                        <div className="public-control-rows">
                          {businessDays.map((row, index) => (
                            <div
                              className="public-control-row"
                              key={`day-${index}`}
                            >
                              <div className="dialog-field">
                                <span>营业日期 *</span>
                                <DatePicker
                                  value={row.date}
                                  required
                                  clearable={false}
                                  ariaLabel="营业日期"
                                  onChange={(nextDate) =>
                                    updateBusinessDay(index, "date", nextDate)
                                  }
                                />
                              </div>
                              <FilterCombobox
                                id={`public-control-world-holiday-${index}`}
                                label="节假日标识 *"
                                variant="dialog"
                                includeEmpty={false}
                                value={row.holidayMark}
                                onChange={(value) =>
                                  updateBusinessDay(index, "holidayMark", value)
                                }
                                options={codeOptions(HOLIDAY_OPTIONS)}
                              />
                              <button
                                type="button"
                                className="ghost public-control-row-remove"
                                onClick={() => removeBusinessDay(index)}
                                disabled={businessDays.length <= 1}
                              >
                                删除
                              </button>
                            </div>
                          ))}
                        </div>
                        <div className="toolbar public-control-row-tools">
                          <button
                            type="button"
                            className="ghost"
                            onClick={addBusinessDay}
                            disabled={businessDays.length >= MAX_ROWS}
                          >
                            添加日期
                          </button>
                          <span className="muted">
                            最多可一次下发 {MAX_ROWS} 条日历记录（切换日期时自动按周六/日预设节假日标识）
                          </span>
                        </div>
                        {defaultBusinessDate &&
                          businessDays.some(
                            (row) =>
                              row.date && row.date < defaultBusinessDate,
                          ) && (
                            <p className="dialog-warning">
                              提示：包含早于当前票交所营业日（{defaultBusinessDate}）的历史日期，请确认是否确需回溯调整历史日历。
                            </p>
                          )}
                      </section>
                      {renderExtensionSection(3, "例如 CalendarBatch")}
                    </>
                  ) : (
                    <>
                      <section className="form-section">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num is-primary">1</span>
                            <span className="form-section-title">下发范围与目标渠道</span>
                          </div>
                          <span className="form-section-note">
                            {noticeScope === "BROADCAST"
                              ? "全市场广播（999999）"
                              : selectedTarget?.internal
                                ? "内部虚拟渠道"
                                : "外部直连渠道"}
                          </span>
                        </div>
                        <div
                          className="certificate-scope-group"
                          role="radiogroup"
                          aria-label="基础数据变更下发范围"
                        >
                          {CERTIFICATE_SCOPE_OPTIONS.map((option) => (
                            <label
                              key={`ccm002-${option.value}`}
                              className={`certificate-scope-option${
                                noticeScope === option.value
                                  ? " is-selected"
                                  : ""
                              }`}
                            >
                              <input
                                type="radio"
                                name="ccm002Scope"
                                value={option.value}
                                checked={noticeScope === option.value}
                                onChange={() => setNoticeScope(option.value)}
                              />
                              <strong>{option.label}</strong>
                              <small>
                                {option.value === "SINGLE"
                                  ? "向指定业务办理渠道点对点下发"
                                  : "按规范向全市场广播（999999）"}
                              </small>
                            </label>
                          ))}
                        </div>
                        {noticeScope === "SINGLE" && (
                          <FilterCombobox
                            id="public-control-target"
                            label="目标渠道 *"
                            variant="dialog"
                            includeEmpty={false}
                            value={targetChannelCode}
                            onChange={setTargetChannelCode}
                            options={targetOptions(targets)}
                            hint={
                              selectedTarget?.internal
                                ? "内部虚拟渠道：只保存报文，不创建 HTTP 下行任务。"
                                : "外部渠道：保存报文并登记 PENDING 下行任务。"
                            }
                          />
                        )}
                      </section>

                      <section className="form-section is-white">
                        <div className="form-section-head">
                          <div className="form-section-heading">
                            <span className="form-section-num">2</span>
                            <span className="form-section-title">
                              公共数据变更明细
                            </span>
                          </div>
                          <span className="form-section-note">
                            已填写 {commonData.length} 条（默认仅显示附录2下发类）
                          </span>
                        </div>
                        <label className="ccm-inline-checkbox">
                          <input
                            type="checkbox"
                            checked={showNonDistributedCommonData}
                            onChange={(event) =>
                              setShowNonDistributedCommonData(
                                event.target.checked,
                              )
                            }
                          />
                          <span>
                            同时显示附录2「不下发」参考类（CDS00018 / CDS00019 / CDS00021，仅供特殊联调使用）
                          </span>
                        </label>
                        <div className="public-control-rows">
                          {commonData.map((row, index) => {
                            const rowCatalog = activeCommonDataCatalog.some(
                              (entry) => entry.dataClass === row.dataClass,
                            )
                              ? activeCommonDataCatalog
                              : commonDataCatalog;
                            const classDefinition = commonDataCatalog.find(
                              (entry) => entry.dataClass === row.dataClass,
                            );
                            const items = classDefinition?.items ?? [];
                            const selectedItem = items.find(
                              (item) => item.dataCode === row.dataCode,
                            );
                            const isCustom =
                              row.changeType === "CC00" &&
                              Boolean(row.customMode);
                            const showScMismatch =
                              !isCustom &&
                              noticeScope === "SINGLE" &&
                              isSupplyChainChannelType(
                                selectedTarget?.channelType,
                              ) &&
                              selectedItem &&
                              selectedItem.supplyChainApplicable === false;
                            return (
                              <div
                                className="public-control-row public-control-row--data"
                                key={`data-${index}`}
                              >
                                <FilterCombobox
                                  id={`public-control-common-change-${index}`}
                                  label="变更类型 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={row.changeType}
                                  onChange={(value) =>
                                    updateCommonData(index, "changeType", value)
                                  }
                                  options={codeOptions(CHANGE_TYPE_OPTIONS)}
                                />
                                <FilterCombobox
                                  id={`public-control-common-effective-${index}`}
                                  label="生效类型 *"
                                  variant="dialog"
                                  includeEmpty={false}
                                  value={row.effectiveType}
                                  onChange={(value) =>
                                    updateCommonData(
                                      index,
                                      "effectiveType",
                                      value,
                                    )
                                  }
                                  options={codeOptions(EFFECTIVE_TYPE_OPTIONS)}
                                />
                                <div className="dialog-field">
                                  <span>
                                    生效日期 *
                                    {row.effectiveType === "FT00"
                                      ? "（当日锁定）"
                                      : "（≥ 当日）"}
                                  </span>
                                  {row.effectiveType === "FT00" ? (
                                    <input
                                      className="mono"
                                      value={defaultBusinessDate}
                                      readOnly
                                      aria-readonly="true"
                                      title="FT00 立即生效固定为当前票交所业务日期"
                                    />
                                  ) : (
                                    <DatePicker
                                      value={row.effectiveDate}
                                      required
                                      clearable={false}
                                      ariaLabel="生效日期"
                                      onChange={(nextDate) =>
                                        updateCommonData(
                                          index,
                                          "effectiveDate",
                                          nextDate,
                                        )
                                      }
                                    />
                                  )}
                                </div>
                                {isCustom ? (
                                  <>
                                    <label className="dialog-field">
                                      <span>新数据类别（1—8位）*</span>
                                      <input
                                        className="mono"
                                        value={row.dataClass}
                                        maxLength={8}
                                        required
                                        placeholder="如 CDS00099"
                                        onChange={(event) =>
                                          updateCommonData(
                                            index,
                                            "dataClass",
                                            event.target.value,
                                          )
                                        }
                                      />
                                    </label>
                                    <label className="dialog-field">
                                      <span>新数据代码（1—8位）*</span>
                                      <input
                                        className="mono"
                                        value={row.dataCode}
                                        maxLength={8}
                                        required
                                        placeholder="如 CD000999"
                                        onChange={(event) =>
                                          updateCommonData(
                                            index,
                                            "dataCode",
                                            event.target.value,
                                          )
                                        }
                                      />
                                    </label>
                                    <FilterCombobox
                                      id={`public-control-common-type-${index}`}
                                      label="数据类型 *"
                                      variant="dialog"
                                      includeEmpty={false}
                                      value={row.dataType}
                                      onChange={(value) =>
                                        updateCommonData(
                                          index,
                                          "dataType",
                                          value,
                                        )
                                      }
                                      options={codeOptions(DATA_TYPE_OPTIONS)}
                                    />
                                  </>
                                ) : (
                                  <>
                                    <FilterCombobox
                                      id={`public-control-common-class-${index}`}
                                      label="数据类别 *"
                                      variant="dialog"
                                      includeEmpty={false}
                                      value={row.dataClass}
                                      onChange={(value) =>
                                        updateCommonData(
                                          index,
                                          "dataClass",
                                          value,
                                        )
                                      }
                                      options={rowCatalog.map((entry) => ({
                                        value: entry.dataClass,
                                        primary: `${entry.dataClassName ?? entry.dataClass}${
                                          entry.distributed === false
                                            ? "（附录2不下发）"
                                            : ""
                                        }`,
                                        secondary: entry.dataClass,
                                      }))}
                                    />
                                    <FilterCombobox
                                      id={`public-control-common-code-${index}`}
                                      label="数据代码 *"
                                      variant="dialog"
                                      includeEmpty={false}
                                      value={row.dataCode}
                                      onChange={(value) =>
                                        updateCommonData(
                                          index,
                                          "dataCode",
                                          value,
                                        )
                                      }
                                      options={items.map((item) => ({
                                        value: item.dataCode,
                                        primary: item.dataName ?? item.dataCode,
                                        secondary: item.dataCode,
                                      }))}
                                    />
                                    <label className="dialog-field">
                                      <span>数据类型</span>
                                      <input
                                        value={dataTypeLabel(row.dataType)}
                                        readOnly
                                        aria-readonly="true"
                                      />
                                    </label>
                                  </>
                                )}
                                {row.dataType === "CT00" ? (
                                  <div className="dialog-field is-wide">
                                    <span>数据值（CT00 日期）*</span>
                                    <DatePicker
                                      value={row.dataValue}
                                      required
                                      clearable={false}
                                      ariaLabel="公共数据日期值"
                                      onChange={(nextDate) =>
                                        updateCommonData(
                                          index,
                                          "dataValue",
                                          nextDate,
                                        )
                                      }
                                    />
                                  </div>
                                ) : (
                                  <label className="dialog-field is-wide">
                                    <span>数据值 *</span>
                                    <input
                                      value={row.dataValue}
                                      maxLength={300}
                                      onChange={(event) =>
                                        updateCommonData(
                                          index,
                                          "dataValue",
                                          event.target.value,
                                        )
                                      }
                                      placeholder={
                                        !isCustom && selectedItem?.sampleValue
                                          ? selectedItem.sampleValue
                                          : row.dataType === "CT04"
                                            ? "如 08:00:00"
                                            : "按 CmonDtTp 格式填写"
                                      }
                                      required
                                    />
                                  </label>
                                )}
                                {row.changeType === "CC00" && (
                                  <label className="ccm-inline-checkbox public-control-row-note">
                                    <input
                                      type="checkbox"
                                      checked={Boolean(row.customMode)}
                                      onChange={(event) =>
                                        updateCommonData(
                                          index,
                                          "customMode",
                                          event.target.checked,
                                        )
                                      }
                                    />
                                    <span>
                                      自定义录入未收录的新数据类别/代码与数据类型（CC00 新增）
                                    </span>
                                  </label>
                                )}
                                {!isCustom && selectedItem?.remark && (
                                  <small className="public-control-row-note">
                                    附录2：
                                    {row.dataType === "CT04" &&
                                    selectedItem.remark === "HH:MM"
                                      ? "HH:MM（支持 HH:mm 或 HH:mm:ss，推荐 HH:mm:ss）"
                                      : selectedItem.remark}
                                  </small>
                                )}
                                {showScMismatch && (
                                  <small className="public-control-row-note is-warn">
                                    提示：附录2标注该项不适用于供应链平台（MT05），单渠道定向下发请确认联调意图。
                                  </small>
                                )}
                                <button
                                  type="button"
                                  className="ghost public-control-row-remove"
                                  onClick={() => removeCommonData(index)}
                                  disabled={commonData.length <= 1}
                                >
                                  删除
                                </button>
                              </div>
                            );
                          })}
                        </div>
                        <div className="toolbar public-control-row-tools">
                          <button
                            type="button"
                            className="ghost"
                            onClick={addCommonData}
                            disabled={commonData.length >= MAX_ROWS}
                          >
                            添加数据项
                          </button>
                          <span className="muted">
                            数据值需满足附录2 CmonDtTp 规范校验
                          </span>
                        </div>
                      </section>
                      {renderExtensionSection(3, "例如 DataChangeBatch")}
                    </>
                  )}

                  {formError && (
                    <p className="public-control-error">{formError}</p>
                  )}
                </div>

                <div className="form-dialog-footer">
                  <span
                    className={`form-dialog-footer-hint ${
                      dialogCode === CCM007 &&
                      selectedTarget &&
                      selectedTarget.sessionStatus !== "LOGGED_IN"
                        ? "is-warn"
                        : ""
                    }`.trim()}
                  >
                    {dialogCode === CCM007 &&
                    selectedTarget &&
                    selectedTarget.sessionStatus !== "LOGGED_IN"
                      ? selectedTarget.sessionStatus === "FORCED_OUT"
                        ? "当前目标渠道已处于强制退出状态（FORCED_OUT），再次发送会被拒绝"
                        : "当前目标渠道未登录（LOGGED_OUT），发送强制退出会被拒绝"
                      : dialogCode === CCM005
                        ? selectedTarget?.internal
                          ? "按 up/CCM.005.002 走统一入站，内部渠道本机生成 CCM.006.002"
                          : "按 up/CCM.005.002 走统一入站，外部渠道生成 CCM.006.002 并登记异步下行"
                        : dialogCode === CCM014
                        ? "全市场广播（999999），运行状态与报文同事务提交"
                        : dialogCode === CCM013
                          ? ccm013Up
                            ? "使用所选渠道 SM2 证书 PKCS#7 加签上送"
                            : certificateScope === "BROADCAST"
                              ? "使用票交所证书加签并向全市场（999999）广播"
                              : "使用票交所证书加签并向所选渠道点对点下发"
                          : dialogCode === CCM008
                            ? ccm008Down
                              ? ffDownScope === "BROADCAST"
                                ? "按 down XSD 向全市场广播（999999，无签名节点）"
                                : selectedTarget?.internal
                                  ? "按 down XSD 路由至内部虚拟渠道，仅本机留痕"
                                  : "按 down XSD 路由至外部直连渠道并登记异步下行任务"
                              : "按 up XSD 组装后走统一入站流程并返回 CIM.001.002"
                            : dialogCode === CCM009 || dialogCode === CCM010
                              ? "按 up XSD 组装后走统一入站流程并返回 CIM.001.002"
                              : (dialogCode === CCM001 ||
                                    dialogCode === CCM002) &&
                                  noticeScope === "BROADCAST"
                                ? "按全市场广播（999999）下发并由票交所 SM2 签名"
                                : selectedTarget?.internal
                                  ? "路由至内部虚拟渠道，仅本机留痕不建下行任务"
                                  : "路由至外部直连渠道，同时登记异步下行任务"}
                  </span>
                  <div className="dialog-actions">
                    <button
                      type="button"
                      className="ghost"
                      onClick={closeDialog}
                      disabled={submitting}
                    >
                      {(ccm013Up &&
                        certificateResult?.processingStatus === "COMPLETED") ||
                      (dialogCode === CCM005 &&
                        sessionResult?.status === "COMPLETED")
                        ? "关闭"
                        : "取消"}
                    </button>
                    {ccm013Up && certificateResult?.processingStatus === "COMPLETED" ? (
                      <button
                        type="button"
                        className="secondary"
                        onClick={() => {
                          setCertificateResult(null);
                          setFormError("");
                        }}
                      >
                        继续上送下一笔
                      </button>
                    ) : dialogCode === CCM005 &&
                      sessionResult?.status === "COMPLETED" ? (
                      <button
                        type="button"
                        className="secondary"
                        onClick={() => {
                          setSessionResult(null);
                          setFormError("");
                        }}
                      >
                        继续发起下一笔
                      </button>
                    ) : (
                      <button
                        type="submit"
                        className="dialog-confirm"
                        disabled={
                          submitting ||
                          ((dialogCode !== CCM014 &&
                            !ccm008Up &&
                            dialogCode !== CCM009 &&
                            dialogCode !== CCM010 &&
                            !(ccm008Down && ffDownScope === "BROADCAST") &&
                            !(
                              (dialogCode === CCM001 ||
                                dialogCode === CCM002) &&
                              noticeScope === "BROADCAST"
                            ) &&
                            !(ccm013Down && certificateScope === "BROADCAST")) &&
                            !targetChannelCode)
                        }
                      >
                        {submitting
                          ? dialogCode === CCM005 ||
                            ccm013Up ||
                            ccm008Up ||
                            dialogCode === CCM009 ||
                            dialogCode === CCM010
                            ? "上送中"
                            : "发送中"
                          : dialogCode === CCM005
                            ? sessionActionType === "TM01"
                              ? "发送 CCM005 退出"
                              : "发送 CCM005 登录"
                            : ccm013Up
                              ? "以渠道证书上送"
                              : ccm008Up ||
                                  dialogCode === CCM009 ||
                                  dialogCode === CCM010
                                ? "组装并上送"
                                : ccm013Down || ccm008Down
                                  ? "组装并下发"
                                  : "组装并发送"}
                      </button>
                    )}
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      <SideDrawer
        open={channelDrawerOpen}
        title={
          selectedChannelSummary
            ? `渠道 ${selectedChannelSummary.channelCode} CCM 状态与证书详情`
            : "渠道 CCM 状态详情"
        }
        subtitle={
          selectedChannelSummary
            ? `${selectedChannelSummary.channelName || "未登记渠道名称"} · ${
                selectedChannelSummary.internal ? "内部模拟渠道" : "外部直连渠道"
              }`
            : "证书绑定、会话登录与故障运行状态"
        }
        hint="关闭后返回公共控制页面；点击任意报文编号可叠加查看原报文 XML"
        resetKey={selectedChannelCode}
        onClose={closeChannelDrawer}
      >
        {selectedChannelSummary && (
          <div className="security-drawer-stack">
            <section className="security-drawer-card security-diagnosis-card">
              <div className="security-drawer-card-head">
                <h3>渠道 CCM 综合运行状态</h3>
                <span
                  className={`pill ${selectedChannelSummary.ccmStatus.overallTone}`}
                >
                  {selectedChannelSummary.ccmStatus.overallLabel}
                </span>
              </div>
              <p className="security-diagnosis-text">
                {selectedChannelSummary.ccmStatus.nextStep}
              </p>
              <dl className="metadata security-drawer-meta">
                <div>
                  <dt>CCM.013 证书</dt>
                  <dd>
                    <span
                      className={`pill ${
                        selectedChannelSummary.ccmStatus.hasCert
                          ? "status-completed"
                          : "status-rejected"
                      }`}
                    >
                      {selectedChannelSummary.ccmStatus.hasCert
                        ? "已绑定（生效中）"
                        : selectedChannelSummary.ccmStatus.isRevoked
                          ? "已撤销"
                          : "未绑定"}
                    </span>
                  </dd>
                </div>
                <div>
                  <dt>CCM.005/007 会话</dt>
                  <dd>
                    <span
                      className={`pill ${
                        selectedChannelSummary.ccmStatus.isLoggedIn
                          ? "status-completed"
                          : selectedChannelSummary.ccmStatus.isForcedOut
                            ? "status-rejected"
                            : "status-pending"
                      }`}
                    >
                      {SESSION_STATUS_LABELS[
                        selectedChannelSummary.sessionStatus
                      ] ?? "未登录"}
                    </span>
                  </dd>
                </div>
                <div>
                  <dt>CCM.014 运行状态</dt>
                  <dd>
                    <span
                      className={`pill ${
                        selectedChannelSummary.ccmStatus.isFaulted
                          ? "status-rejected"
                          : selectedChannelSummary.memSysStatus === "FA01"
                            ? "status-completed"
                            : "status-neutral"
                      }`}
                    >
                      {selectedChannelSummary.ccmStatus.isFaulted
                        ? "故障 (FA00)"
                        : selectedChannelSummary.memSysStatus === "FA01"
                          ? "正常 (FA01)"
                          : "正常（未登记）"}
                    </span>
                  </dd>
                </div>
                <div>
                  <dt>渠道基础信息</dt>
                  <dd className="mono">
                    {CHANNEL_TYPE_LABELS[selectedChannelSummary.channelType] ||
                      selectedChannelSummary.channelType ||
                      "-"}{" "}
                    ·{" "}
                    {CHANNEL_STATUS_LABELS[
                      selectedChannelSummary.channelStatus
                    ] ||
                      selectedChannelSummary.channelStatus ||
                      "-"}
                    {selectedChannelSummary.participantCode
                      ? ` · 参与者 ${selectedChannelSummary.participantCode}`
                      : ""}
                  </dd>
                </div>
              </dl>
              <div className="security-drawer-links">
                {!isSupplyChainChannelType(selectedChannelSummary.channelType) && (
                  <button
                    type="button"
                    className="secondary"
                    disabled={submitting}
                    onClick={() =>
                      openDialog(CCM005, {
                        channelCode: selectedChannelSummary.channelCode,
                        sessionActionType: selectedChannelSummary.ccmStatus
                          .isLoggedIn
                          ? "TM01"
                          : "TM00",
                      })
                    }
                  >
                    {selectedChannelSummary.ccmStatus.isLoggedIn
                      ? "发起 CCM005 退出"
                      : "发起 CCM005 登录"}
                  </button>
                )}
                <button
                  type="button"
                  className="secondary"
                  disabled={submitting}
                  onClick={() =>
                    openDialog(CCM013, {
                      certificateTab: CERTIFICATE_TAB_UP,
                      channelCode: selectedChannelSummary.channelCode,
                      certificateChangeType: "CC00",
                    })
                  }
                >
                  {selectedChannelSummary.ccmStatus.hasCert
                    ? "上送 CCM013 换证"
                    : "上送 CCM013 绑证"}
                </button>
                {selectedChannelSummary.ccmStatus.hasCert && (
                  <button
                    type="button"
                    className="ghost public-control-danger-link"
                    disabled={submitting}
                    onClick={() =>
                      openDialog(CCM013, {
                        certificateTab: CERTIFICATE_TAB_UP,
                        channelCode: selectedChannelSummary.channelCode,
                        certificateChangeType: "CC02",
                      })
                    }
                  >
                    撤销当前证书 (CC02)
                  </button>
                )}
                {selectedChannelSummary.ccmStatus.isLoggedIn &&
                  !isSupplyChainChannelType(selectedChannelSummary.channelType) && (
                  <button
                    type="button"
                    className="ghost public-control-danger-link"
                    disabled={submitting}
                    onClick={() =>
                      openDialog(CCM007, {
                        channelCode: selectedChannelSummary.channelCode,
                      })
                    }
                  >
                    强制退出 (CCM007)
                  </button>
                )}
                {!isSupplyChainChannelType(selectedChannelSummary.channelType) && (
                  <button
                    type="button"
                    className="ghost"
                    disabled={submitting}
                    onClick={() =>
                      openDialog(CCM014, {
                        statusType: selectedChannelSummary.ccmStatus.isFaulted
                          ? "FA01"
                          : "FA00",
                        channelCodes: [selectedChannelSummary.channelCode],
                      })
                    }
                  >
                    {selectedChannelSummary.ccmStatus.isFaulted
                      ? "广播恢复 FA01"
                      : "广播故障 FA00"}
                  </button>
                )}
                <a
                  className="ghost button-link"
                  href={`#subjects?channel=${encodeURIComponent(selectedChannelSummary.channelCode)}`}
                  onClick={closeChannelDrawer}
                >
                  去业务主体页管理登录 →
                </a>
                <a
                  className="ghost button-link"
                  href={`#security?channel=${encodeURIComponent(selectedChannelSummary.channelCode)}`}
                  onClick={closeChannelDrawer}
                >
                  查看 PKM 安全控制 →
                </a>
              </div>
            </section>

            <section className="security-drawer-card">
              <div className="security-drawer-card-head">
                <h3>CCM.013 当前生效数字证书</h3>
                <div className="security-inline-actions">
                  {selectedChannelSummary.activeCert?.publicKey && (
                    <button
                      type="button"
                      className="link-button"
                      onClick={() => {
                        const c = selectedChannelSummary.activeCert;
                        setXrayTarget({
                          title: `渠道 ${selectedChannelSummary.channelCode} 生效证书 · X 光解剖台`,
                          subtitle: `${c.certificateSubject || ""} · SM2 公钥曲线方程与有效期透视`,
                          rawValue: c.publicKey,
                          tagName: "Cert",
                          certificateMeta: {
                            subject: c.certificateSubject,
                            issuer: c.certificateIssuer,
                            serialNumber: c.certificateSerial,
                            fingerprint: c.certificateFingerprint,
                            signatureAlgorithm: c.signatureAlgorithm,
                            validFrom: c.validFrom,
                            validTo: c.validTo,
                          },
                        });
                      }}
                    >
                      X 光解剖
                    </button>
                  )}
                  <span
                    className={`pill ${
                      selectedChannelSummary.activeCert
                        ? "status-completed"
                        : "status-rejected"
                    }`}
                  >
                    {selectedChannelSummary.activeCert
                      ? "当前生效"
                      : selectedChannelSummary.ccmStatus.isRevoked
                        ? "已撤销"
                        : "未绑定"}
                  </span>
                </div>
              </div>

              {selectedChannelSummary.activeCert ? (
                <dl className="metadata security-drawer-meta">
                  <div>
                    <dt>证书序列号</dt>
                    <dd className="mono">
                      {selectedChannelSummary.activeCert.certificateSerial || "-"}
                    </dd>
                  </div>
                  <div>
                    <dt>签名算法</dt>
                    <dd className="mono">
                      {selectedChannelSummary.activeCert.signatureAlgorithm || "-"}
                    </dd>
                  </div>
                  <div>
                    <dt>证书有效期</dt>
                    <dd className="mono">
                      {formatCertificateTime(
                        selectedChannelSummary.activeCert.validFrom,
                      ).slice(0, 10)}{" "}
                      ~{" "}
                      {formatCertificateTime(
                        selectedChannelSummary.activeCert.validTo,
                      ).slice(0, 10)}
                    </dd>
                  </div>
                  <div>
                    <dt>绑定时间</dt>
                    <dd>
                      {formatCertificateTime(
                        selectedChannelSummary.activeCert.boundAt,
                      )}
                    </dd>
                  </div>
                  <div className="security-meta-wide">
                    <dt>证书主体（Subject）</dt>
                    <dd className="mono">
                      {selectedChannelSummary.activeCert.certificateSubject || "-"}
                    </dd>
                  </div>
                  <div className="security-meta-wide">
                    <dt>SHA-256 指纹</dt>
                    <dd className="mono public-control-drawer-fp">
                      <span>
                        {selectedChannelSummary.activeCert
                          .certificateFingerprint || "-"}
                      </span>
                      {selectedChannelSummary.activeCert
                        .certificateFingerprint && (
                        <button
                          type="button"
                          className="link-button"
                          onClick={() =>
                            handleCopyCertificateField(
                              selectedChannelSummary.activeCert
                                .certificateFingerprint,
                              `drawer-fp-${selectedChannelSummary.channelCode}`,
                            )
                          }
                        >
                          {copiedCertId ===
                          `drawer-fp-${selectedChannelSummary.channelCode}`
                            ? "✓ 已复制"
                            : "复制"}
                        </button>
                      )}
                    </dd>
                  </div>
                  <div className="security-meta-wide">
                    <dt>绑定报文（CCM.013）</dt>
                    <dd className="mono">
                      {selectedChannelSummary.activeCert.boundMessageInstanceId ? (
                        <button
                          type="button"
                          className="link-button mono"
                          onClick={() =>
                            openDetail(
                              selectedChannelSummary.activeCert
                                .boundMessageInstanceId,
                              { nested: true },
                            )
                          }
                        >
                          {selectedChannelSummary.activeCert.boundMessageId ||
                            `报文 #${selectedChannelSummary.activeCert.boundMessageInstanceId}`}
                        </button>
                      ) : (
                        selectedChannelSummary.activeCert.boundMessageId || "-"
                      )}
                    </dd>
                  </div>
                </dl>
              ) : (
                <p className="security-empty-inline">
                  该渠道当前无生效中的数字证书，可点击上方按钮上送 CCM.013.002（CC00）完成绑定。
                </p>
              )}

              {(() => {
                const historicalCerts =
                  selectedChannelSummary.certHistory.filter(
                    (cert) =>
                      cert.certificateFingerprint !==
                      selectedChannelSummary.activeCert?.certificateFingerprint,
                  );
                if (historicalCerts.length === 0) return null;
                return (
                  <div className="security-cert-history-wrap">
                    <button
                      type="button"
                      className="link-button"
                      onClick={() => setShowCertHistory((value) => !value)}
                    >
                      {showCertHistory
                        ? "收起历史证书记录 ▲"
                        : `查看历史 / 已替换 / 已撤销证书记录（共 ${historicalCerts.length} 条）▼`}
                    </button>
                    {showCertHistory && (
                      <div className="security-cert-history-list">
                        {historicalCerts.map((cert) => {
                          const msgInstanceId =
                            cert.revokedMessageInstanceId ??
                            cert.boundMessageInstanceId;
                          return (
                            <div
                              className="security-cert-history-item"
                              key={`${cert.channelCode}-${cert.certificateFingerprint}`}
                            >
                              <div className="security-drawer-card-head">
                                <span className="mono">
                                  SN: {cert.certificateSerial || "-"}
                                </span>
                                <div className="public-control-history-badges">
                                  <StatusPill
                                    value={cert.status}
                                    labels={CERTIFICATE_STATUS_LABELS}
                                  />
                                  {msgInstanceId && (
                                    <button
                                      type="button"
                                      className="link-button"
                                      onClick={() =>
                                        openDetail(msgInstanceId, {
                                          nested: true,
                                        })
                                      }
                                    >
                                      查看报文
                                    </button>
                                  )}
                                </div>
                              </div>
                              <small className="security-cell-sub mono">
                                FP:{" "}
                                {shortFingerprint(
                                  cert.certificateFingerprint,
                                  16,
                                  8,
                                )}
                              </small>
                              <small className="security-cell-sub">
                                绑定：{formatCertificateTime(cert.boundAt)}
                                {cert.revokedAt
                                  ? ` · 撤销：${formatCertificateTime(cert.revokedAt)}`
                                  : ""}
                              </small>
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </div>
                );
              })()}
            </section>
          </div>
        )}
      </SideDrawer>

      <MessageDetailDrawer
        open={detailOpen}
        detail={detail}
        detailOriginalMessageCode={detail?.message?.originalMessageCode}
        loading={detailLoading}
        error={detailError}
        sendAction={async () => {}}
        copyXml={onCopyXml ?? copyText}
        downloadXml={downloadXml}
        nested={channelDrawerOpen}
        nestedOverlay={channelDrawerOpen}
        onClose={closeDetail}
        sourceLabel={
          channelDrawerOpen ? "来自渠道 CCM 证书详情" : "来自公共控制发送记录"
        }
        hint={
          channelDrawerOpen
            ? "关闭后返回渠道 CCM 详情抽屉"
            : "关闭后返回公共控制页面"
        }
      />
      <CryptoSignatureXRayModal
        open={Boolean(xrayTarget)}
        onClose={() => setXrayTarget(null)}
        title={xrayTarget?.title || "国密证书与公钥 X 光解剖台"}
        subtitle={xrayTarget?.subtitle || ""}
        rawValue={xrayTarget?.rawValue || ""}
        tagName={xrayTarget?.tagName || ""}
        certificateMeta={xrayTarget?.certificateMeta || null}
      />
    </section>
  );
}
