import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import "../styles/security.css";
import "../styles/publicControl.css";
import { copyTextSafe } from "../utils/clipboard";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import { FilterCombobox } from "../components/FilterCombobox";
import { CryptoSignatureXRayModal } from "../components/CryptoSignatureXRay";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { PaginationBar } from "../components/PaginationBar";
import { SideDrawer } from "../components/SideDrawer";
import { StatusPill } from "../components/StatusPill";
import { TimeCell } from "../components/TimeCell";
import { STATUS_LABELS } from "../constants/labels";
import {
  recordAchievementStep,
  unlockAchievement,
} from "../utils/achievements";

import {
  PKM_MODE_001,
  PKM_MODE_003,
  PKM_MODE_ONE_STEP,
  PKM004_SCOPE_BROADCAST,
  PKM004_SCOPE_SINGLE,
  XSD_MBRPK_PATTERN,
  isSameKey,
  evaluateCertValidity,
  inspectCustomPublicKey,
  PKM004_DELIVERY_LABELS,
  KEY_TYPE_LABELS,
  KEY_STATUS_LABELS,
  CERT_STATUS_LABELS,
  PKM_POLICY_LABELS,
  SESSION_STATUS_LABELS,
  formatSignatureResult,
  shortValue,
  formatTime,
  formatDate,
  compareTimeDesc,
  copyTextFallback,
  evaluateChannelReadiness,
} from "./security/securityHelpers";

export function SecurityPage({
  linkedChannel,
  verifyInboundSignature: propVerifyInboundSignature = true,
  requireCertificateBinding: propRequireCertificateBinding = true,
  requireLogin: propRequireLogin = true,
  requirePkmRegistration: propRequirePkmRegistration = true,
  onCopyText,
}) {
  const [data, setData] = useState(null);
  const verifyInboundSignature =
    typeof data?.verifyInboundSignature === "boolean"
      ? data.verifyInboundSignature
      : propVerifyInboundSignature;
  const requireCertificateBinding =
    typeof data?.requireCertificateBinding === "boolean"
      ? data.requireCertificateBinding
      : propRequireCertificateBinding;
  const requireLogin =
    typeof data?.requireLogin === "boolean"
      ? data.requireLogin
      : propRequireLogin;
  const requirePkmRegistration =
    typeof data?.requirePkmRegistration === "boolean"
      ? data.requirePkmRegistration
      : propRequirePkmRegistration;
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [channelQuery, setChannelQuery] = useState("");
  const [xrayTarget, setXrayTarget] = useState(null);
  const [readinessFilter, setReadinessFilter] = useState("");
  const [certFilter, setCertFilter] = useState("");
  const [deliveryFilter, setDeliveryFilter] = useState("");
  const [channelKeyFilter, setChannelKeyFilter] = useState("");
  const [rawKeyTypeFilter, setRawKeyTypeFilter] = useState("");
  const [rawKeyStatusFilter, setRawKeyStatusFilter] = useState("");
  const [rawMessageQuery, setRawMessageQuery] = useState("");
  const [viewMode, setViewMode] = useState("channel");
  const [expandedSysKeys, setExpandedSysKeys] = useState({});
  const [revealed, setRevealed] = useState({});
  const [copiedId, setCopiedId] = useState("");
  const copyTimerRef = useRef(null);

  const [channelPage, setChannelPage] = useState(0);
  const [rawPage, setRawPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);

  // 渠道安全全息抽屉
  const [selectedChannelId, setSelectedChannelId] = useState(null);
  const [channelDrawerOpen, setChannelDrawerOpen] = useState(false);
  const [channelVersions, setChannelVersions] = useState({
    channel: [],
    delivery: [],
  });
  const [channelVersionsLoading, setChannelVersionsLoading] = useState(false);
  const [channelVersionsError, setChannelVersionsError] = useState("");
  const [showCertHistory, setShowCertHistory] = useState(false);

  // 报文详情抽屉（可单独打开或叠加在渠道抽屉上方）
  const [msgDrawerOpen, setMsgDrawerOpen] = useState(false);
  const [msgDrawerDetail, setMsgDrawerDetail] = useState(null);
  const [msgDrawerLoading, setMsgDrawerLoading] = useState(false);
  const [msgDrawerError, setMsgDrawerError] = useState("");

  // 替渠道发起 PKM 报文弹窗状态
  const [pkmDialogMode, setPkmDialogMode] = useState(null);
  const [pkmChannelCode, setPkmChannelCode] = useState("");
  const [pkmKeyMode, setPkmKeyMode] = useState("AUTO");
  const [pkmCustomKey, setPkmCustomKey] = useState("");
  const [pkmSubmitting, setPkmSubmitting] = useState(false);
  const [pkmFormError, setPkmFormError] = useState("");
  const [pkmResult, setPkmResult] = useState(null);
  const [pkmNotice, setPkmNotice] = useState("");
  const [pkmNoticeTone, setPkmNoticeTone] = useState("ok");
  const [showGeneratedPrivKey, setShowGeneratedPrivKey] = useState(false);

  // 票交所发起 PKM.004 系统密钥更新广播/点对点补发弹窗状态
  const [pkm004DialogOpen, setPkm004DialogOpen] = useState(false);
  const [pkm004Scope, setPkm004Scope] = useState(PKM004_SCOPE_BROADCAST);
  const [pkm004TargetChannel, setPkm004TargetChannel] = useState("");
  const [pkm004RotateKey, setPkm004RotateKey] = useState(true);
  const [pkm004Submitting, setPkm004Submitting] = useState(false);
  const [pkm004Error, setPkm004Error] = useState("");
  const [pkm004Result, setPkm004Result] = useState(null);

  useEffect(() => {
    return () => {
      if (copyTimerRef.current) clearTimeout(copyTimerRef.current);
    };
  }, []);

  const handleCopyKey = useCallback(async (value, feedbackId) => {
    if (!value) return;
    try {
      await copyTextFallback(value);
      if (feedbackId) {
        setCopiedId(feedbackId);
        if (copyTimerRef.current) clearTimeout(copyTimerRef.current);
        copyTimerRef.current = setTimeout(() => setCopiedId(""), 2000);
      }
      emitAppEvent(APP_EVENTS.NOTIFY, {
        message: "已复制密钥内容",
        tone: "success",
        variant: "pill",
      });
    } catch {
      emitAppEvent(APP_EVENTS.NOTIFY, {
        message: "复制密钥失败，请手动选择",
        tone: "error",
      });
    }
  }, []);

  const handleCopyXml = useCallback(
    async (value) => {
      if (!value) return;
      try {
        if (onCopyText) {
          await onCopyText(value);
        } else {
          await copyTextFallback(value);
        }
      } catch {
        // 忽略剪贴板异常
      }
    },
    [onCopyText],
  );

  const loadOverview = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const response = await fetch("/api/security/pkm");
      if (!response.ok) {
        throw new Error(`加载安全控制数据失败：HTTP ${response.status}`);
      }
      setData(await response.json());
    } catch (exception) {
      setError(exception.message);
    } finally {
      setLoading(false);
    }
  }, []);

  const msgDrawerRequestIdRef = useRef(0);
  const channelDrawerRequestIdRef = useRef(0);

  const loadMessageDetail = useCallback(
    async (messageInstanceId, { nested = false } = {}) => {
      if (!messageInstanceId) return;
      const requestId = ++msgDrawerRequestIdRef.current;
      if (!nested) {
        setChannelDrawerOpen(false);
      }
      setMsgDrawerOpen(true);
      setMsgDrawerLoading(true);
      setMsgDrawerError("");
      setMsgDrawerDetail(null);
      try {
        const response = await fetch(`/api/messages/${messageInstanceId}`);
        if (requestId !== msgDrawerRequestIdRef.current) return;
        if (!response.ok) {
          throw new Error(`加载报文失败：HTTP ${response.status}`);
        }
        const data = await response.json();
        if (requestId !== msgDrawerRequestIdRef.current) return;
        setMsgDrawerDetail(data);
      } catch (exception) {
        if (requestId !== msgDrawerRequestIdRef.current) return;
        setMsgDrawerError(exception.message);
      } finally {
        if (requestId === msgDrawerRequestIdRef.current) {
          setMsgDrawerLoading(false);
        }
      }
    },
    [],
  );

  const openChannelDrawer = useCallback(async (memberId) => {
    if (!memberId) return;
    const requestId = ++channelDrawerRequestIdRef.current;
    setMsgDrawerOpen(false);
    setSelectedChannelId(memberId);
    setChannelDrawerOpen(true);
    setShowCertHistory(false);
    setChannelVersionsLoading(true);
    setChannelVersionsError("");
    setChannelVersions({ channel: [], delivery: [] });
    try {
      const [channelResp, deliveryResp] = await Promise.all([
        fetch(
          `/api/security/pkm/keys?memberId=${encodeURIComponent(
            memberId,
          )}&keyType=CHANNEL`,
        ),
        fetch(
          `/api/security/pkm/keys?memberId=${encodeURIComponent(
            memberId,
          )}&keyType=SYSTEM_DELIVERY`,
        ),
      ]);
      if (requestId !== channelDrawerRequestIdRef.current) return;
      if (!channelResp.ok || !deliveryResp.ok) {
        throw new Error(
          `加载渠道密钥版本失败：HTTP ${
            !channelResp.ok ? channelResp.status : deliveryResp.status
          }`,
        );
      }
      const [channelJson, deliveryJson] = await Promise.all([
        channelResp.json(),
        deliveryResp.json(),
      ]);
      if (requestId !== channelDrawerRequestIdRef.current) return;
      setChannelVersions({
        channel: channelJson?.versions ?? [],
        delivery: deliveryJson?.versions ?? [],
      });
    } catch (exception) {
      if (requestId !== channelDrawerRequestIdRef.current) return;
      setChannelVersionsError(exception.message);
    } finally {
      if (requestId === channelDrawerRequestIdRef.current) {
        setChannelVersionsLoading(false);
      }
    }
  }, []);

  const closeChannelDrawer = useCallback(() => {
    channelDrawerRequestIdRef.current += 1;
    setChannelDrawerOpen(false);
    setSelectedChannelId(null);
  }, []);

  const closeMsgDrawer = useCallback(() => {
    msgDrawerRequestIdRef.current += 1;
    setMsgDrawerOpen(false);
  }, []);

  const downloadXml = useCallback((xml, fileName) => {
    if (!xml) return;
    const blob = new Blob([xml], { type: "application/xml;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = fileName || "pkm-message.xml";
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  }, []);

  useEffect(() => {
    loadOverview();
  }, [loadOverview]);

  useEffect(() => {
    setChannelPage(0);
    setRawPage(0);
    if (linkedChannel) {
      setReadinessFilter("");
      setCertFilter("");
      setDeliveryFilter("");
      setChannelKeyFilter("");
      setRawKeyTypeFilter("");
      setRawKeyStatusFilter("");
      setRawMessageQuery("");
      document.getElementById("pkm-channel-keys")?.scrollIntoView();
    }
  }, [linkedChannel]);

  useEffect(() => {
    const handleRefresh = () => loadOverview();
    window.addEventListener("security-refresh", handleRefresh);
    return () => window.removeEventListener("security-refresh", handleRefresh);
  }, [loadOverview]);

  const systemKeys = data?.systemKeys ?? [];
  const currentSystemEncryptionKey = useMemo(
    () => systemKeys.find((item) => item.purpose === "encryption") ?? null,
    [systemKeys],
  );
  const pkmSignaturePolicy = data?.pkmSignaturePolicy ?? "ENFORCE";
  const pkmSuccessCode = data?.pkmSuccessCode ?? "F0I002000";
  const generalSuccessCode = data?.generalSuccessCode ?? "R0I000000";
  const businessDate = data?.businessDate ?? null;
  const downlinkStatus = data?.downlinkStatus ?? null;
  const exposePrivateKeys = Boolean(data?.exposePrivateKeys);
  const targets = useMemo(
    () => (Array.isArray(data?.targets) ? data.targets : []),
    [data],
  );
  const localCertificateFingerprints = useMemo(
    () => data?.localCertificateFingerprints ?? {},
    [data],
  );
  const targetByChannel = useMemo(
    () => new Map(targets.map((target) => [target.channelCode, target])),
    [targets],
  );

  // 汇总每个渠道的证书、会话/故障状态、系统公钥交付与渠道公钥登记
  const allChannelSummaries = useMemo(() => {
    const map = new Map();
    const ensure = (memberId) => {
      if (!map.has(memberId)) {
        const target = targetByChannel.get(memberId);
        map.set(memberId, {
          memberId,
          channelName: target?.channelName || "",
          sessionStatus: target?.sessionStatus ?? null,
          memSysStatus: target?.memSysStatus ?? null,
          internal: Boolean(target?.internal),
          activeCert: null,
          certHistory: [],
          activeDelivery: null,
          deliveryRecords: [],
          activeChannelKey: null,
          channelKeyRecords: [],
          latestTime: null,
        });
      }
      return map.get(memberId);
    };

    for (const target of targets) {
      if (target?.channelCode) {
        ensure(target.channelCode);
      }
    }

    for (const key of data?.channelKeys ?? []) {
      if (!key?.memberId) continue;
      const entry = ensure(key.memberId);
      if (key.channelName && !entry.channelName) {
        entry.channelName = key.channelName;
      }
      if (key.keyType === "SYSTEM_DELIVERY") {
        entry.deliveryRecords.push(key);
        if (key.keyStatus === "ACTIVE" && !entry.activeDelivery) {
          entry.activeDelivery = key;
        }
      } else if (key.keyType === "CHANNEL") {
        entry.channelKeyRecords.push(key);
        if (key.keyStatus === "ACTIVE" && !entry.activeChannelKey) {
          entry.activeChannelKey = key;
        }
      }
    }

    for (const cert of data?.channelCertificates ?? []) {
      if (!cert?.channelCode) continue;
      const entry = ensure(cert.channelCode);
      entry.certHistory.push(cert);
      if (cert.certificateStatus === "ACTIVE" && !entry.activeCert) {
        entry.activeCert = cert;
      }
    }

    const list = Array.from(map.values()).map((entry) => {
      const timestamps = [
        entry.activeChannelKey?.registeredAt || entry.activeChannelKey?.createdAt,
        entry.activeDelivery?.registeredAt || entry.activeDelivery?.createdAt,
        entry.activeCert?.boundAt || entry.activeCert?.updatedAt,
        entry.channelKeyRecords[0]?.registeredAt ||
          entry.channelKeyRecords[0]?.createdAt,
        entry.deliveryRecords[0]?.registeredAt ||
          entry.deliveryRecords[0]?.createdAt,
      ].filter(Boolean);
      timestamps.sort(compareTimeDesc);
      const latestTime = timestamps[0] || null;
      const readiness = evaluateChannelReadiness(entry, {
        verifyInboundSignature,
        requireCertificateBinding,
        requireLogin,
        requirePkmRegistration,
        pkmSignaturePolicy,
      });
      return {
        ...entry,
        latestTime,
        readiness,
      };
    });

    list.sort((a, b) => {
      const timeDiff = compareTimeDesc(a.latestTime, b.latestTime);
      if (timeDiff !== 0) return timeDiff;
      return String(a.memberId).localeCompare(String(b.memberId));
    });
    return list;
  }, [
    data,
    targets,
    targetByChannel,
    verifyInboundSignature,
    requireCertificateBinding,
    requireLogin,
    requirePkmRegistration,
    pkmSignaturePolicy,
  ]);

  // 证书快查表（供原始流水视图使用）
  const activeCertByChannel = useMemo(
    () =>
      new Map(
        (data?.channelCertificates ?? [])
          .filter((cert) => cert.certificateStatus === "ACTIVE")
          .map((cert) => [cert.channelCode, cert]),
      ),
    [data],
  );

  // 按 linkedChannel 范围收敛渠道列表
  const scopedSummaries = useMemo(() => {
    if (!linkedChannel) return allChannelSummaries;
    return allChannelSummaries.filter((item) => item.memberId === linkedChannel);
  }, [allChannelSummaries, linkedChannel]);

  const scopedRawKeys = useMemo(() => {
    const all = data?.channelKeys ?? [];
    if (!linkedChannel) return all;
    return all.filter((key) => key.memberId === linkedChannel);
  }, [data, linkedChannel]);

  const normalizedQuery = channelQuery.trim().toLowerCase();
  const normalizedRawMsgQuery = rawMessageQuery.trim().toLowerCase();

  // 按渠道聚合过滤后列表
  const filteredChannelSummaries = useMemo(() => {
    return scopedSummaries.filter((item) => {
      if (readinessFilter === "ready" && !item.readiness.allReady) return false;
      if (readinessFilter === "incomplete" && item.readiness.allReady) {
        return false;
      }
      if (
        readinessFilter === "blocked" &&
        item.readiness.gateTone !== "status-rejected"
      ) {
        return false;
      }
      if (certFilter === "bound" && !item.readiness.hasCert) return false;
      if (certFilter === "unbound" && item.readiness.hasCert) return false;
      if (deliveryFilter === "delivered" && !item.readiness.hasDelivery) {
        return false;
      }
      if (deliveryFilter === "undelivered" && item.readiness.hasDelivery) {
        return false;
      }
      if (channelKeyFilter === "registered" && !item.readiness.hasChannelKey) {
        return false;
      }
      if (channelKeyFilter === "unregistered" && item.readiness.hasChannelKey) {
        return false;
      }
      if (!normalizedQuery) return true;
      return (
        String(item.memberId ?? "").toLowerCase().includes(normalizedQuery) ||
        String(item.channelName ?? "").toLowerCase().includes(normalizedQuery)
      );
    });
  }, [
    scopedSummaries,
    readinessFilter,
    certFilter,
    deliveryFilter,
    channelKeyFilter,
    normalizedQuery,
  ]);

  // 原始流水过滤后列表
  const filteredRawKeys = useMemo(() => {
    return scopedRawKeys.filter((key) => {
      if (rawKeyTypeFilter && key.keyType !== rawKeyTypeFilter) return false;
      if (rawKeyStatusFilter && key.keyStatus !== rawKeyStatusFilter) {
        return false;
      }
      const hasCert = Boolean(activeCertByChannel.get(key.memberId));
      if (certFilter === "bound" && !hasCert) return false;
      if (certFilter === "unbound" && hasCert) return false;
      if (normalizedQuery) {
        const channelMatched =
          String(key.memberId ?? "").toLowerCase().includes(normalizedQuery) ||
          String(key.channelName ?? "").toLowerCase().includes(normalizedQuery);
        if (!channelMatched) return false;
      }
      if (normalizedRawMsgQuery) {
        const msgMatched =
          String(key.linkedMessageCode ?? "")
            .toLowerCase()
            .includes(normalizedRawMsgQuery) ||
          String(key.linkedMessageId ?? "")
            .toLowerCase()
            .includes(normalizedRawMsgQuery) ||
          String(key.sourceMessageId ?? "")
            .toLowerCase()
            .includes(normalizedRawMsgQuery);
        if (!msgMatched) return false;
      }
      return true;
    });
  }, [
    scopedRawKeys,
    rawKeyTypeFilter,
    rawKeyStatusFilter,
    certFilter,
    activeCertByChannel,
    normalizedQuery,
    normalizedRawMsgQuery,
  ]);

  const hasChannelFilters = Boolean(
    normalizedQuery ||
      readinessFilter ||
      certFilter ||
      deliveryFilter ||
      channelKeyFilter,
  );
  const hasRawFilters = Boolean(
    normalizedQuery ||
      rawKeyTypeFilter ||
      rawKeyStatusFilter ||
      certFilter ||
      normalizedRawMsgQuery,
  );
  const hasActiveFilters =
    viewMode === "channel" ? hasChannelFilters : hasRawFilters;

  const resetActiveFilters = () => {
    setChannelQuery("");
    setCertFilter("");
    if (viewMode === "channel") {
      setReadinessFilter("");
      setDeliveryFilter("");
      setChannelKeyFilter("");
      setChannelPage(0);
    } else {
      setRawKeyTypeFilter("");
      setRawKeyStatusFilter("");
      setRawMessageQuery("");
      setRawPage(0);
    }
  };

  const activeRowsCount =
    viewMode === "channel"
      ? filteredChannelSummaries.length
      : filteredRawKeys.length;
  const activeScopedCount =
    viewMode === "channel" ? scopedSummaries.length : scopedRawKeys.length;
  const currentPage = viewMode === "channel" ? channelPage : rawPage;
  const setCurrentPage = viewMode === "channel" ? setChannelPage : setRawPage;
  const maxPage = Math.max(0, Math.ceil(activeRowsCount / pageSize) - 1);
  const safePage = Math.min(currentPage, maxPage);
  const rangeStart = activeRowsCount === 0 ? 0 : safePage * pageSize + 1;
  const rangeEnd = Math.min((safePage + 1) * pageSize, activeRowsCount);

  useEffect(() => {
    if (currentPage > maxPage) {
      setCurrentPage(maxPage);
    }
  }, [currentPage, maxPage, setCurrentPage]);

  const pagedChannelSummaries = filteredChannelSummaries.slice(
    safePage * pageSize,
    (safePage + 1) * pageSize,
  );
  const pagedRawKeys = filteredRawKeys.slice(
    safePage * pageSize,
    (safePage + 1) * pageSize,
  );

  const selectedChannel = useMemo(
    () =>
      selectedChannelId
        ? allChannelSummaries.find((item) => item.memberId === selectedChannelId) ??
          null
        : null,
    [allChannelSummaries, selectedChannelId],
  );

  const summaryByChannel = useMemo(
    () => new Map(allChannelSummaries.map((item) => [item.memberId, item])),
    [allChannelSummaries],
  );

  const openPkmDialog = useCallback(
    (mode, prefillChannelCode = null) => {
      const internalTarget = targets.find((target) => target.internal);
      const fallbackChannel =
        prefillChannelCode ||
        linkedChannel ||
        internalTarget?.channelCode ||
        targets[0]?.channelCode ||
        "";
      setPkmDialogMode(mode);
      setPkmChannelCode(fallbackChannel);
      setPkmKeyMode("AUTO");
      setPkmCustomKey("");
      setPkmFormError("");
      setPkmResult(null);
      setShowGeneratedPrivKey(false);
      // 打开弹窗时异步拉取最新证书/会话/密钥状态，避免使用页面缓存陈旧数据。
      loadOverview();
    },
    [targets, linkedChannel, loadOverview],
  );

  const closePkmDialog = useCallback(() => {
    if (pkmSubmitting) return;
    setPkmDialogMode(null);
    setPkmFormError("");
  }, [pkmSubmitting]);

  const switchPkmDialogMode = useCallback(
    (nextMode) => {
      if (pkmSubmitting) return;
      setPkmDialogMode(nextMode);
      setPkmKeyMode("AUTO");
      setPkmCustomKey("");
      setPkmFormError("");
      setPkmResult(null);
      setShowGeneratedPrivKey(false);
    },
    [pkmSubmitting],
  );

  const openPkm004Dialog = useCallback(
    ({ scope = PKM004_SCOPE_BROADCAST, channelCode = null } = {}) => {
      const targetScope =
        channelCode ? PKM004_SCOPE_SINGLE : scope || PKM004_SCOPE_BROADCAST;
      const isOutdated = (target) => {
        const delivery = summaryByChannel.get(target.channelCode)?.activeDelivery;
        return Boolean(
          delivery &&
            delivery.keyStatus === "ACTIVE" &&
            currentSystemEncryptionKey?.publicKey &&
            delivery.keyValue &&
            !isSameKey(delivery.keyValue, currentSystemEncryptionKey.publicKey),
        );
      };
      const outdatedDeliveredTarget = targets.find(isOutdated);
      const deliveredTarget = targets.find(
        (target) => summaryByChannel.get(target.channelCode)?.readiness?.hasDelivery,
      );
      const fallbackChannel =
        channelCode ||
        (linkedChannel &&
        summaryByChannel.get(linkedChannel)?.readiness?.hasDelivery
          ? linkedChannel
          : null) ||
        outdatedDeliveredTarget?.channelCode ||
        deliveredTarget?.channelCode ||
        "";
      setPkm004DialogOpen(true);
      setPkm004Scope(targetScope);
      setPkm004TargetChannel(fallbackChannel);
      setPkm004RotateKey(targetScope === PKM004_SCOPE_BROADCAST);
      setPkm004Error("");
      setPkm004Result(null);
      // 打开弹窗时异步拉取最新交付台账与回调地址配置，避免陈旧状态误锁提交按钮。
      loadOverview();
    },
    [targets, linkedChannel, summaryByChannel, currentSystemEncryptionKey, loadOverview],
  );

  const closePkm004Dialog = useCallback(() => {
    if (pkm004Submitting) return;
    setPkm004DialogOpen(false);
    setPkm004Error("");
  }, [pkm004Submitting]);

  useEffect(() => {
    if (!pkmDialogMode && !pkm004DialogOpen) return undefined;
    const handleKeyDown = (event) => {
      if (event.key !== "Escape") return;
      if (pkmDialogMode && !pkmSubmitting) {
        event.preventDefault();
        closePkmDialog();
      } else if (pkm004DialogOpen && !pkm004Submitting) {
        event.preventDefault();
        closePkm004Dialog();
      }
    };
    document.addEventListener("keydown", handleKeyDown);
    return () => document.removeEventListener("keydown", handleKeyDown);
  }, [
    pkmDialogMode,
    pkmSubmitting,
    pkm004DialogOpen,
    pkm004Submitting,
    closePkmDialog,
    closePkm004Dialog,
  ]);

  const handlePkm004ScopeChange = useCallback(
    (nextScope) => {
      setPkm004Scope(nextScope);
      setPkm004RotateKey(nextScope === PKM004_SCOPE_BROADCAST);
      if (nextScope === PKM004_SCOPE_SINGLE && !pkm004TargetChannel) {
        const firstDelivered =
          targets.find((target) => {
            const delivery = summaryByChannel.get(target.channelCode)?.activeDelivery;
            return Boolean(
              delivery &&
                delivery.keyStatus === "ACTIVE" &&
                currentSystemEncryptionKey?.publicKey &&
                delivery.keyValue &&
                !isSameKey(delivery.keyValue, currentSystemEncryptionKey.publicKey),
            );
          }) ||
          targets.find(
            (target) => summaryByChannel.get(target.channelCode)?.readiness?.hasDelivery,
          );
        if (firstDelivered) {
          setPkm004TargetChannel(firstDelivered.channelCode);
        }
      }
      setPkm004Error("");
      setPkm004Result(null);
    },
    [pkm004TargetChannel, targets, summaryByChannel, currentSystemEncryptionKey],
  );

  const selectedPkm004Target = pkm004TargetChannel
    ? targetByChannel.get(pkm004TargetChannel) ?? null
    : null;
  const selectedPkm004Summary = pkm004TargetChannel
    ? summaryByChannel.get(pkm004TargetChannel) ?? null
    : null;
  const selectedPkm004HasDelivery = Boolean(
    selectedPkm004Summary?.readiness?.hasDelivery,
  );
  const selectedPkm004DeliveryOutdated = Boolean(
    selectedPkm004HasDelivery &&
      currentSystemEncryptionKey?.publicKey &&
      selectedPkm004Summary?.activeDelivery?.keyValue &&
      !isSameKey(
        selectedPkm004Summary.activeDelivery.keyValue,
        currentSystemEncryptionKey.publicKey,
      ),
  );
  const selectedPkm004EndpointConfigured = Boolean(
    !selectedPkm004Target ||
      selectedPkm004Target.internal ||
      downlinkStatus?.channelEndpointStatus?.[selectedPkm004Target.channelCode] !==
        false,
  );
  const selectedPkm004LoggedIn =
    selectedPkm004Target?.sessionStatus === "LOGGED_IN";
  const selectedPkm004Faulted = selectedPkm004Target?.memSysStatus === "FA00";
  const deliveredChannelCount = useMemo(
    () =>
      allChannelSummaries.filter((item) => item.readiness.hasDelivery).length,
    [allChannelSummaries],
  );

  useEffect(() => {
    if (
      pkm004DialogOpen &&
      pkm004Scope === PKM004_SCOPE_SINGLE &&
      !pkm004TargetChannel &&
      deliveredChannelCount > 0
    ) {
      const firstDelivered = targets.find(
        (target) => summaryByChannel.get(target.channelCode)?.readiness?.hasDelivery,
      );
      if (firstDelivered) {
        setPkm004TargetChannel(firstDelivered.channelCode);
      }
    }
  }, [
    pkm004DialogOpen,
    pkm004Scope,
    pkm004TargetChannel,
    deliveredChannelCount,
    targets,
    summaryByChannel,
  ]);
  const missingExternalChannels = useMemo(
    () =>
      Array.isArray(downlinkStatus?.missingExternalChannels)
        ? downlinkStatus.missingExternalChannels
        : [],
    [downlinkStatus],
  );

  const submitPkm004Action = async (event) => {
    event.preventDefault();
    if (pkm004Submitting) return;
    if (pkm004Scope === PKM004_SCOPE_SINGLE && !pkm004TargetChannel) {
      setPkm004Error("点对点补发模式必须选择目标业务办理渠道");
      return;
    }
    if (pkm004Scope === PKM004_SCOPE_SINGLE && !selectedPkm004HasDelivery) {
      setPkm004Error(
        `目标渠道 ${pkm004TargetChannel} 尚未通过 PKM.001 申请系统加密公钥，按规范不能直接发起 PKM.004 点对点补发`,
      );
      return;
    }
    setPkm004Submitting(true);
    setPkm004Error("");
    setPkm004Result(null);
    try {
      const payload = {
        deliveryScope: pkm004Scope,
        rotateKey: pkm004RotateKey,
        ...(pkm004Scope === PKM004_SCOPE_SINGLE
          ? { targetChannelCode: pkm004TargetChannel }
          : {}),
      };
      const response = await fetch("/api/security/pkm/004", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      const rawText = await response.text();
      let body = null;
      if (rawText) {
        try {
          body = JSON.parse(rawText);
        } catch {
          body = null;
        }
      }
      if (!response.ok) {
        const message =
          body && (body.code || body.message)
            ? body.code
              ? `${body.code}：${body.message || "请求失败"}`
              : body.message
            : `发起 PKM.004 失败：HTTP ${response.status}`;
        throw new Error(message);
      }
      if (!body || typeof body !== "object") {
        throw new Error("服务端返回了非法的 PKM.004 响应格式");
      }
      setPkm004Result(body);
      if (body.rotatedKey) {
        unlockAchievement("key-rotator", {
          context: `PKM.004.001 · ${
            body.deliveryScope === PKM004_SCOPE_BROADCAST
              ? "全市场广播 999999"
              : `点对点 ${body.targetChannelCode}`
          }`,
        });
      }
      const pkm004Msg =
        body.resultMessage ||
        `已发起 PKM.004.001（接收方 ${body.targetChannelCode}）`;
      setPkmNoticeTone("ok");
      setPkmNotice(pkm004Msg);
      emitAppEvent(APP_EVENTS.NOTIFY, {
        message: pkm004Msg,
        tone: "success",
      });
      await loadOverview();
      if (channelDrawerOpen && selectedChannelId) {
        await openChannelDrawer(selectedChannelId);
      }
    } catch (exception) {
      setPkm004Error(exception.message);
    } finally {
      setPkm004Submitting(false);
    }
  };

  const selectedDialogTarget = pkmChannelCode
    ? targetByChannel.get(pkmChannelCode) ?? null
    : null;
  const selectedDialogSummary = pkmChannelCode
    ? summaryByChannel.get(pkmChannelCode) ?? null
    : null;
  const selectedDialogLocalFingerprint = pkmChannelCode
    ? localCertificateFingerprints[pkmChannelCode] ?? null
    : null;
  const selectedDialogActiveCert = selectedDialogSummary?.activeCert ?? null;
  const selectedDialogLocalCertMatches = Boolean(
    selectedDialogActiveCert &&
      selectedDialogLocalFingerprint &&
      selectedDialogLocalFingerprint ===
        selectedDialogActiveCert.certificateFingerprint,
  );
  const selectedDialogHasDelivery = Boolean(
    selectedDialogSummary?.readiness?.hasDelivery,
  );
  const selectedDialogDeliveryOutdated = Boolean(
    selectedDialogHasDelivery &&
      currentSystemEncryptionKey?.publicKey &&
      selectedDialogSummary?.activeDelivery?.keyValue &&
      !isSameKey(
        selectedDialogSummary.activeDelivery.keyValue,
        currentSystemEncryptionKey.publicKey,
      ),
  );
  const selectedDialogCertValidity = evaluateCertValidity(selectedDialogActiveCert);
  const selectedDialogHasChannelKey = Boolean(
    selectedDialogSummary?.readiness?.hasChannelKey,
  );
  const selectedDialogIsSupplyChain =
    selectedDialogTarget?.channelType === "MT05" ||
    selectedDialogTarget?.channelType === "SUPPLY_CHAIN";
  const selectedDialogLoggedIn =
    selectedDialogIsSupplyChain ||
    selectedDialogTarget?.sessionStatus === "LOGGED_IN";
  const selectedDialogFaulted =
    selectedDialogTarget?.memSysStatus === "FA00";
  const customKeyInspection = useMemo(
    () =>
      inspectCustomPublicKey(
        pkmCustomKey,
        selectedDialogSummary?.activeChannelKey ?? null,
      ),
    [pkmCustomKey, selectedDialogSummary],
  );

  const pkmBlockingWarnings = useMemo(() => {
    if (!pkmChannelCode) return [];
    const warnings = [];
    if (selectedDialogFaulted) {
      warnings.push(
        "渠道当前运行状态为故障（FA00），上送 PKM 报文将被故障门禁拒绝；请先在公共控制页下发 CCM.014（FA01）恢复正常。",
      );
    }
    const effectivePkmEnforce =
      verifyInboundSignature && pkmSignaturePolicy === "ENFORCE";
    if (
      selectedDialogCertValidity !== "VALID" &&
      (requireCertificateBinding || effectivePkmEnforce)
    ) {
      const reasons = [];
      if (requireCertificateBinding) reasons.push("证书门禁已开");
      if (effectivePkmEnforce) reasons.push("验签策略为 ENFORCE");
      if (selectedDialogCertValidity === "EXPIRED") {
        warnings.push(
          `渠道当前 CCM.013 证书已过有效期（当前${reasons.join("且")}），提交后将被 CERTIFICATE_EXPIRED 拒绝；请先去公共控制页上送 CCM.013（CC00）更换新证书。`,
        );
      } else if (selectedDialogCertValidity === "NOT_YET_VALID") {
        warnings.push(
          `渠道当前 CCM.013 证书尚未生效（当前${reasons.join("且")}），提交后将被 CERTIFICATE_NOT_YET_VALID 拒绝；请先去公共控制页上送 CCM.013（CC00）更换证书。`,
        );
      } else {
        warnings.push(
          `尚未绑定 CCM.013 证书（当前${reasons.join("且")}），提交后将按真实入站规则被拒绝；可先去公共控制页替该渠道上送 CCM.013（CC00）。`,
        );
      }
    } else if (
      verifyInboundSignature &&
      selectedDialogCertValidity === "VALID" &&
      !selectedDialogLocalCertMatches
    ) {
      warnings.push(
        "当前生效证书为外部签发证书，模拟器本机没有对应私钥，代发裸签将被验签拒绝；可先在公共控制页代发 CCM.013（CC00）更换为本机托管证书。",
      );
    }
    if (requireLogin && !selectedDialogLoggedIn) {
      const stateText =
        selectedDialogTarget?.sessionStatus === "FORCED_OUT"
          ? "已被强制退出（FORCED_OUT）"
          : "尚未登录";
      warnings.push(
        `登录门禁已开启，但渠道 ${pkmChannelCode} ${stateText}，提交后将返回未登录拒绝；可先去业务主体页替渠道发起 CCM.005 登录。`,
      );
    }
    if (pkmDialogMode === PKM_MODE_003 && !selectedDialogHasDelivery) {
      warnings.push(
        `渠道 ${pkmChannelCode} 尚未完成 PKM.001 系统加密公钥申请，直接发 PKM.003 将被票交所拒绝并返回 CIM.001 失败确认（仍允许提交以验证拒绝链路，或先发 PKM.001 / 切换上方「PKM.001 → 003 一键办理」）。`,
      );
    }
    return warnings;
  }, [
    pkmChannelCode,
    selectedDialogFaulted,
    selectedDialogCertValidity,
    selectedDialogLocalCertMatches,
    verifyInboundSignature,
    requireCertificateBinding,
    pkmSignaturePolicy,
    requireLogin,
    selectedDialogLoggedIn,
    selectedDialogTarget,
    pkmDialogMode,
    selectedDialogHasDelivery,
  ]);

  const pkmChannelOptions = useMemo(
    () =>
      targets.map((target) => {
        const summary = summaryByChannel.get(target.channelCode);
        const keyHint = summary?.readiness?.hasChannelKey
          ? `PKM已就绪 v${summary.activeChannelKey.keyVersion}`
          : summary?.readiness?.hasDelivery
            ? "已申请PKM001·待PKM003"
            : "未登记PKM";
        const sessionHint =
          target.memSysStatus === "FA00"
            ? "故障FA00"
            : SESSION_STATUS_LABELS[target.sessionStatus] ?? "未登录";
        return {
          value: target.channelCode,
          primary: target.channelName ?? target.channelCode,
          secondary: `${target.channelCode} · ${
            target.internal ? "内部" : "外部"
          } · ${sessionHint} · ${keyHint}`,
        };
      }),
    [targets, summaryByChannel],
  );

  const pkm004ChannelOptions = useMemo(() => {
    const rank = (target) => {
      const summary = summaryByChannel.get(target.channelCode);
      if (!summary?.readiness?.hasDelivery) return 2;
      const outdated = Boolean(
        currentSystemEncryptionKey?.publicKey &&
          summary.activeDelivery?.keyValue &&
          summary.activeDelivery.keyValue !== currentSystemEncryptionKey.publicKey,
      );
      return outdated ? 0 : 1;
    };
    const sorted = [...targets].sort((left, right) => {
      const diff = rank(left) - rank(right);
      if (diff !== 0) return diff;
      return String(left.channelCode).localeCompare(String(right.channelCode));
    });
    return sorted.map((target) => {
      const summary = summaryByChannel.get(target.channelCode);
      const hasDelivery = Boolean(summary?.readiness?.hasDelivery);
      const outdated = Boolean(
        hasDelivery &&
          currentSystemEncryptionKey?.publicKey &&
          summary?.activeDelivery?.keyValue &&
          summary.activeDelivery.keyValue !== currentSystemEncryptionKey.publicKey,
      );
      const deliveryHint = !hasDelivery
        ? "未申请PKM001·不可补发"
        : outdated
          ? `已交付 v${summary.activeDelivery.keyVersion}（旧版·待更新）`
          : `已交付 v${summary.activeDelivery.keyVersion}（当前最新）`;
      const missingCallback =
        !target.internal &&
        downlinkStatus?.channelEndpointStatus?.[target.channelCode] === false;
      return {
        value: target.channelCode,
        primary: target.channelName ?? target.channelCode,
        secondary: `${target.channelCode} · ${
          target.internal ? "内部" : "外部"
        } · ${deliveryHint}${missingCallback ? " · 缺回调地址" : ""}`,
      };
    });
  }, [targets, summaryByChannel, currentSystemEncryptionKey, downlinkStatus]);

  const submitPkmAction = async (event) => {
    event.preventDefault();
    if (!pkmDialogMode || pkmSubmitting) return;
    if (!pkmChannelCode) {
      setPkmFormError("请选择上送渠道");
      return;
    }
    const needsPublicKey =
      pkmDialogMode === PKM_MODE_003 || pkmDialogMode === PKM_MODE_ONE_STEP;
    const trimmedCustomKey = pkmCustomKey.trim();
    if (needsPublicKey && pkmKeyMode === "CUSTOM" && !trimmedCustomKey) {
      setPkmFormError("请填写渠道加密公钥 HEX，或切换为“自动生成 SM2 密钥对”");
      return;
    }
    if (
      needsPublicKey &&
      pkmKeyMode === "CUSTOM" &&
      !XSD_MBRPK_PATTERN.test(trimmedCustomKey)
    ) {
      setPkmFormError(
        /\s/.test(trimmedCustomKey)
          ? "渠道加密公钥包含空格或换行，不符合 XSD 字符集，请先点击“去除空格与换行”后再提交"
          : "渠道加密公钥包含非法字符（XSD 仅允许 1—512 位字母、数字或连字符），无法组装 PKM.003 上行报文",
      );
      return;
    }
    setPkmSubmitting(true);
    setPkmFormError("");
    setPkmResult(null);
    setShowGeneratedPrivKey(false);
    try {
      const endpoint =
        pkmDialogMode === PKM_MODE_001
          ? "/api/security/pkm/001"
          : pkmDialogMode === PKM_MODE_003
            ? "/api/security/pkm/003"
            : "/api/security/pkm/register";
      const payload = {
        channelCode: pkmChannelCode,
        ...(needsPublicKey && pkmKeyMode === "CUSTOM"
          ? { memberPublicKey: trimmedCustomKey }
          : {}),
      };
      const response = await fetch(endpoint, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      const rawText = await response.text();
      let body = null;
      if (rawText) {
        try {
          body = JSON.parse(rawText);
        } catch {
          body = null;
        }
      }
      if (!response.ok) {
        const message =
          body && (body.code || body.message)
            ? body.code
              ? `${body.code}：${body.message || "请求失败"}`
              : body.message
            : `上送 PKM 报文失败：HTTP ${response.status}`;
        throw new Error(message);
      }
      if (!body || typeof body !== "object") {
        throw new Error("服务端返回了非法的 PKM 响应格式");
      }
      setPkmResult({ mode: pkmDialogMode, data: body });
      if (pkmDialogMode === PKM_MODE_ONE_STEP) {
        if (body.completed) {
          recordAchievementStep(
            "security-gate-master",
            "pkm",
            `渠道 ${body.channelCode} 一键完成 PKM 公钥登记`,
          );
          if ((body.pkm003Result?.keyVersion ?? 0) >= 2) {
            unlockAchievement("key-rotator", {
              context: `渠道 ${body.channelCode} · PKM.003 v${body.pkm003Result.keyVersion}`,
            });
          }
        }
        const oneClickMsg =
          body.summaryMessage ||
          (body.completed
            ? `渠道 ${body.channelCode} 已完成 PKM.001 与 PKM.003 登记`
            : `渠道 ${body.channelCode} 一键登记未通过`);
        setPkmNoticeTone(body.completed ? "ok" : "err");
        setPkmNotice(oneClickMsg);
        emitAppEvent(APP_EVENTS.NOTIFY, {
          message: oneClickMsg,
          tone: body.completed ? "success" : "error",
        });
      } else {
        const ok = body.processingStatus === "COMPLETED";
        if (ok && body.messageCode === "PKM.003.001") {
          recordAchievementStep(
            "security-gate-master",
            "pkm",
            `渠道 ${body.channelCode} 完成 PKM.003 公钥登记`,
          );
          if ((body.keyVersion ?? 0) >= 2) {
            unlockAchievement("key-rotator", {
              context: `渠道 ${body.channelCode} · PKM.003 v${body.keyVersion}`,
            });
          }
        }
        setPkmNoticeTone(ok ? "ok" : "err");
        const respLabel = body.responseMessageCode || "应答";
        const respDetail =
          body.responseResultMessage || body.resultMessage || "";
        const singleMsg = ok
          ? `渠道 ${body.channelCode} 已上送 ${body.messageCode}，票交所 ${respLabel}（${body.responseResultCode ?? "-"}）：${respDetail}`
          : `渠道 ${body.channelCode} 上送 ${body.messageCode} 被拒绝，${respLabel}（${body.responseResultCode ?? "-"}）：${respDetail}`;
        setPkmNotice(singleMsg);
        emitAppEvent(APP_EVENTS.NOTIFY, {
          message: singleMsg,
          tone: ok ? "success" : "error",
        });
      }
      await loadOverview();
      if (channelDrawerOpen && selectedChannelId === pkmChannelCode) {
        await openChannelDrawer(pkmChannelCode);
      }
    } catch (exception) {
      setPkmFormError(exception.message);
    } finally {
      setPkmSubmitting(false);
    }
  };

  const activeGateSummary = useMemo(() => {
    const parts = [
      `证书门禁：${requireCertificateBinding ? "开" : "关"}`,
      `登录门禁：${requireLogin ? "开" : "关"}`,
      verifyInboundSignature
        ? `验签策略：${pkmSignaturePolicy}`
        : "入站验签：已关闭",
    ];
    return parts.join(" · ");
  }, [
    verifyInboundSignature,
    requireCertificateBinding,
    requireLogin,
    pkmSignaturePolicy,
  ]);

  const pkmDialogMeta =
    pkmDialogMode === PKM_MODE_001
      ? {
          eyebrow: "PKM.001.001",
          title: "替渠道上送 PKM.001 系统加密公钥申请",
          desc: "按 up XSD 组装 PKM.001.001 并使用渠道本机 SM2 证书生成 PtcptSgntr 裸签上送；票交所走真实入站门禁与验签后回 PKM.002.001 并写入系统公钥交付记录。",
          info: `PKM.001 是渠道级上行报文（MsgId 参与者段固定 000000000，当前配置：${activeGateSummary}）；通过后即可继续发送 PKM.003。`,
          submitLabel: "替渠道上送 PKM.001",
        }
      : pkmDialogMode === PKM_MODE_003
        ? {
            eyebrow: "PKM.003.001",
            title: "替渠道上送 PKM.003 渠道加密公钥登记",
            desc: "按 up XSD 组装 PKM.003.001 并携带渠道加密公钥（MbrPk），以渠道本机证书裸签上送；票交所验签并校验系统公钥已交付后登记公钥并回 CIM.001.002。",
            info: `PKM.003 须在完成 PKM.001 后提交（当前配置：${activeGateSummary}）；重复提交相同公钥保持幂等，提交新 SM2 公钥将自动归档旧版本并递增版本号。`,
            submitLabel: "替渠道上送 PKM.003",
          }
        : {
            eyebrow: "PKM.001.001 → PKM.003.001",
            title: "替渠道一键完成 PKM 公钥申请与登记",
            desc: "按顺序先替渠道上送 PKM.001.001 获取系统加密公钥，通过后再自动上送 PKM.003.001 登记渠道加密公钥；两步均走真实统一入站与门禁验签。",
            info: `适用于联调快速打通渠道 PKM 门禁（当前配置：${activeGateSummary}）；若第 1 步被门禁或验签拒绝，将如实返回票交所拒绝应答并停止。`,
            submitLabel: "一键上送 PKM.001 → 003",
          };

  const openMessageFromDialog = (messageInstanceId) => {
    if (!messageInstanceId) return;
    setPkmDialogMode(null);
    setPkm004DialogOpen(false);
    loadMessageDetail(messageInstanceId);
  };

  const renderPkmSingleResult = (res, { compact = false, stepTitle = "" } = {}) => {
    if (!res) return null;
    const ok = res.processingStatus === "COMPLETED";
    const pubCopyId = `pkm-res-pub-${res.messageInstanceId ?? res.messageCode}`;
    const privCopyId = `pkm-res-priv-${res.messageInstanceId ?? res.messageCode}`;
    return (
      <div
        className={
          compact
            ? "pkm-step-card"
            : `certificate-result ${ok ? "is-success" : "is-failure"}`
        }
      >
        <div className={compact ? "pkm-step-head" : "certificate-result-head"}>
          <strong>
            {stepTitle ||
              (ok
                ? res.messageCode === "PKM.001.001"
                  ? "票交所已确认系统加密公钥交付"
                  : "票交所已确认渠道加密公钥登记"
                : `票交所拒绝了 ${res.messageCode} 上送`)}
          </strong>
          <StatusPill value={res.processingStatus} labels={STATUS_LABELS} />
        </div>
        <dl className="certificate-meta">
          <dt>验签结果</dt>
          <dd className="mono">{formatSignatureResult(res.signatureResult)}</dd>
          <dt>密钥状态</dt>
          <dd>
            {KEY_STATUS_LABELS[res.keyStatus] ?? res.keyStatus ?? "-"}
            {res.keyVersion ? ` · v${res.keyVersion}` : ""}
            {res.autoGeneratedKey ? "（自动生成 SM2 DER HEX）" : ""}
          </dd>
          {res.publicKey && (
            <>
              <dt>
                {res.messageCode === "PKM.001.001"
                  ? "交付系统公钥"
                  : "上送渠道公钥"}
              </dt>
              <dd className="pkm-inline-key">
                <span className="mono" title={res.publicKey}>
                  {shortValue(res.publicKey, 18, 10)}
                </span>
                <button
                  type="button"
                  className="link-button"
                  onClick={() => handleCopyKey(res.publicKey, pubCopyId)}
                >
                  {copiedId === pubCopyId ? "✓ 已复制" : "复制公钥"}
                </button>
              </dd>
            </>
          )}
          {res.generatedPrivateKeyPkcs8Base64 && (
            <>
              <dt>临时私钥</dt>
              <dd className="pkm-inline-key">
                <span className="mono">
                  {showGeneratedPrivKey
                    ? shortValue(res.generatedPrivateKeyPkcs8Base64, 18, 10)
                    : "••••••••••••（开发联调参考）"}
                </span>
                <button
                  type="button"
                  className="link-button"
                  onClick={() => setShowGeneratedPrivKey((v) => !v)}
                >
                  {showGeneratedPrivKey ? "隐藏" : "显示"}
                </button>
                <button
                  type="button"
                  className="link-button"
                  onClick={() =>
                    handleCopyKey(
                      res.generatedPrivateKeyPkcs8Base64,
                      privCopyId,
                    )
                  }
                >
                  {copiedId === privCopyId ? "✓ 已复制" : "复制私钥"}
                </button>
              </dd>
            </>
          )}
          <dt>{res.responseMessageCode || "票交所应答"}</dt>
          <dd>
            {res.responseResultCode ?? "-"} ·{" "}
            {res.responseResultMessage ?? res.resultMessage ?? "-"}
          </dd>
        </dl>
        <div className="toolbar certificate-result-actions">
          <button
            type="button"
            className="ghost"
            disabled={!res.messageInstanceId}
            onClick={() => openMessageFromDialog(res.messageInstanceId)}
          >
            查看上行 {res.messageCode === "PKM.001.001" ? "PKM.001" : "PKM.003"}
          </button>
          <button
            type="button"
            className="ghost"
            disabled={!res.responseMessageInstanceId}
            onClick={() => openMessageFromDialog(res.responseMessageInstanceId)}
          >
            查看{" "}
            {res.responseMessageCode === "PKM.002.001" ? "PKM.002 应答" : "CIM.001 确认"}
          </button>
          {!compact && ok && res.messageCode === "PKM.001.001" && (
            <button
              type="button"
              className="secondary"
              onClick={() => switchPkmDialogMode(PKM_MODE_003)}
            >
              继续发 PKM.003 登记公钥 →
            </button>
          )}
        </div>
      </div>
    );
  };

  return (
    <section className="security-workspace">
      {/* 1. 顶部策略摘要条 */}
      <div className="panel security-overview-panel">
        <div className="panel-title security-overview-header">
          <div className="security-overview-heading">
            <div className="security-title-row">
              <h2>安全控制 / PKM 密钥</h2>
              <span
                className={`pill ${
                  requireCertificateBinding ? "status-info" : "status-neutral"
                }`}
              >
                {requireCertificateBinding ? "① 证书门禁：开" : "① 证书门禁：关"}
              </span>
              <span
                className={`pill ${
                  requireLogin ? "status-info" : "status-neutral"
                }`}
              >
                {requireLogin ? "② 登录门禁：开" : "② 登录门禁：关"}
              </span>
              <span
                className={`pill ${
                  requirePkmRegistration ? "status-info" : "status-neutral"
                }`}
              >
                {requirePkmRegistration ? "③ PKM 门禁：开" : "③ PKM 门禁：关"}
              </span>
              <span
                className={`pill ${
                  !verifyInboundSignature
                    ? "status-pending"
                    : pkmSignaturePolicy === "ENFORCE"
                      ? "status-completed"
                      : "status-pending"
                }`}
                title="可在「参数配置 → 是否校验入站报文签名」动态开启或关闭 CCM.013 / PKM.001 / PKM.003 密码学验签"
              >
                {!verifyInboundSignature
                  ? "验签：已关闭（跳过）"
                  : `验签：${PKM_POLICY_LABELS[pkmSignaturePolicy] ?? pkmSignaturePolicy}`}
              </span>
            </div>
            <div className="security-env-strip">
              <span className="security-env-item">
                算法：<strong className="mono">{data?.algorithm ?? "SM2 / sm2p256v1"}</strong>
              </span>
              <span className="security-env-sep">·</span>
              <span
                className="security-env-item security-env-dir"
                title={data?.keyDirectory ?? ""}
              >
                密钥目录：<strong className="mono">{data?.keyDirectory ?? "-"}</strong>
              </span>
              <span className="security-env-sep">·</span>
              <span className="security-env-item">
                私钥展示：
                <strong>
                  {exposePrivateKeys ? "已开启（仅开发联调）" : "已关闭"}
                </strong>
              </span>
            </div>
          </div>
          <a className="ghost button-link" href="#parameter-config">
            调整安全门禁 →
          </a>
        </div>

        {error && <p className="error-text security-error-banner">{error}</p>}
      </div>

      {/* 1.5 发起 PKM 安全控制报文动作台（支持渠道上行代发 PKM.001/003 与票交所下行 PKM.004） */}
      <div className="panel security-action-panel">
        <div className="panel-title">
          <div>
            <h3>发起 PKM 安全控制报文</h3>
            <p>
              支持替业务办理渠道按 up XSD 上送 PKM.001 / PKM.003（渠道本机证书裸签并走统一入站），以及由票交所按 down XSD 发起 PKM.004 密钥更新广播（999999）或单渠道点对点补发。
            </p>
          </div>
          <span className="ccm-action-count">4 个发起动作</span>
        </div>
        <div
          className="security-action-grid"
          role="group"
          aria-label="发起 PKM 安全控制报文"
          data-guide="pkm-action-bar"
        >
          <button
            type="button"
            className="security-action-card"
            data-guide="pkm-001"
            disabled={targets.length === 0}
            onClick={() => openPkmDialog(PKM_MODE_001)}
          >
            <div className="security-action-card-main">
              <div className="security-action-title-row">
                <span className="ccm-action-code">PKM.001</span>
                <strong className="security-action-title">申请系统加密公钥</strong>
                <span className="pill status-info">渠道上行</span>
              </div>
              <small className="security-action-desc">
                替渠道上送 PKM.001.001 获取系统加密公钥，票交所验签后回 PKM.002.001 并写入交付记录
              </small>
            </div>
            <span className="ccm-action-launch" aria-hidden="true">
              ＋
            </span>
          </button>

          <button
            type="button"
            className="security-action-card"
            data-guide="pkm-003"
            disabled={targets.length === 0}
            onClick={() => openPkmDialog(PKM_MODE_003)}
          >
            <div className="security-action-card-main">
              <div className="security-action-title-row">
                <span className="ccm-action-code">PKM.003</span>
                <strong className="security-action-title">登记渠道加密公钥</strong>
                <span className="pill status-info">渠道上行</span>
              </div>
              <small className="security-action-desc">
                替渠道上送 PKM.003.001（支持自动生成 SM2 DER HEX 或手动填入），票交所回 CIM.001.002
              </small>
            </div>
            <span className="ccm-action-launch" aria-hidden="true">
              ＋
            </span>
          </button>

          <button
            type="button"
            className="security-action-card is-primary"
            data-guide="pkm-register"
            disabled={targets.length === 0}
            onClick={() => openPkmDialog(PKM_MODE_ONE_STEP)}
          >
            <div className="security-action-card-main">
              <div className="security-action-title-row">
                <span className="ccm-action-code">PKM.001→003</span>
                <strong className="security-action-title">一键完成 PKM 登记</strong>
                <span className="pill status-completed">连续两步</span>
              </div>
              <small className="security-action-desc">
                串联执行 PKM.001 系统公钥申请与 PKM.003 渠道公钥登记，一次打通渠道 PKM 业务门禁
              </small>
            </div>
            <span className="ccm-action-launch" aria-hidden="true">
              ＋
            </span>
          </button>

          <button
            type="button"
            className="security-action-card is-downlink"
            data-guide="pkm-004"
            disabled={targets.length === 0}
            onClick={() => openPkm004Dialog()}
          >
            <div className="security-action-card-main">
              <div className="security-action-title-row">
                <span className="ccm-action-code">PKM.004</span>
                <strong className="security-action-title">系统密钥更新广播</strong>
                <span className="pill status-pending">票交所下行</span>
              </div>
              <small className="security-action-desc">
                轮换票据业务系统 SM2 加密密钥并归档旧密钥，按 down XSD 广播（999999）或点对点补发
              </small>
            </div>
            <span className="ccm-action-launch" aria-hidden="true">
              ＋
            </span>
          </button>
        </div>

        {pkmNotice && (
          <p
            className={`${
              pkmNoticeTone === "err"
                ? "public-control-error"
                : "public-control-notice"
            } security-action-notice`}
            role={pkmNoticeTone === "err" ? "alert" : "status"}
          >
            {pkmNotice}
          </p>
        )}
      </div>

      {/* 2. 系统 SM2 密钥对（默认紧凑摘要，按需展开完整 HEX 与私钥） */}
      <div className="security-system-grid" data-guide="security-system-keys">
        {systemKeys.map((key) => {
          const isEncryption = key.purpose === "encryption";
          const isExpanded = Boolean(expandedSysKeys[key.purpose]);
          const isRevealed = Boolean(revealed[key.purpose]);
          const pubCopyId = `sys-pub-${key.purpose}`;
          const privCopyId = `sys-priv-${key.purpose}`;
          const shortTitle = isEncryption ? "系统加密密钥" : "系统签名密钥";
          const purposeTag = isEncryption
            ? "PKM.002 / 004 下发"
            : "CdesSgntr · 同源 CCM.013";
          const purposeDesc = isEncryption
            ? "用于数字信封加封，渠道通过 PKM.001/002 申请或通过 PKM.004 密钥更新广播获取此公钥"
            : "用于票交所下行报文 CdesSgntr 签名，与 CCM.013 票交所自签证书同源";
          const prevPubCopyId = `sys-prev-pub-${key.purpose}`;

          return (
            <article className="panel security-key-card" key={key.purpose}>
              <div className="security-key-card-head">
                <div>
                  <div className="security-key-title-row">
                    <h3>{shortTitle}</h3>
                    <span className="pill status-info">{purposeTag}</span>
                  </div>
                  <p className="security-key-desc">{purposeDesc}</p>
                </div>
              </div>

              <div className="security-key-box">
                <div className="security-key-box-main">
                  <div className="security-key-box-label">
                    公钥（SM2 DER HEX · {key.publicKey?.length ?? 0} 字符）
                  </div>
                  <div
                    className={`mono security-key-value ${
                      isExpanded ? "is-expanded" : ""
                    }`}
                    title={key.publicKey || ""}
                  >
                    {isExpanded
                      ? key.publicKey || "-"
                      : shortValue(key.publicKey, 28, 14)}
                  </div>
                </div>
                <div className="security-inline-actions">
                  <button
                    type="button"
                    className="ghost"
                    disabled={!key.publicKey}
                    onClick={() =>
                      setXrayTarget({
                        title: `${shortTitle} · X 光解剖台`,
                        subtitle: `${purposeTag} · SM2 X.509 SPKI DER HEX 字节切面与 sm2p256v1 曲线验算`,
                        rawValue: key.publicKey,
                        tagName: isEncryption ? "CPEPk" : "Cert",
                      })
                    }
                  >
                    X 光解剖
                  </button>
                  <button
                    type="button"
                    className={copiedId === pubCopyId ? "secondary" : ""}
                    onClick={() => handleCopyKey(key.publicKey, pubCopyId)}
                    disabled={!key.publicKey}
                  >
                    {copiedId === pubCopyId ? "✓ 已复制" : "复制公钥"}
                  </button>
                </div>
              </div>

              {isExpanded && (
                <div className="security-key-box security-private-box">
                  <div className="security-private-head">
                    <span className="security-key-box-label">
                      私钥（PKCS#8 Base64 · 仅本机开发联调）
                    </span>
                    {exposePrivateKeys ? (
                      <div className="security-inline-actions">
                        <button
                          type="button"
                          className="link-button"
                          onClick={() =>
                            setRevealed((current) => ({
                              ...current,
                              [key.purpose]: !current[key.purpose],
                            }))
                          }
                        >
                          {isRevealed ? "隐藏私钥" : "显示私钥"}
                        </button>
                        <button
                          type="button"
                          className="link-button"
                          disabled={!isRevealed || !key.privateKey}
                          onClick={() =>
                            handleCopyKey(key.privateKey, privCopyId)
                          }
                        >
                          {copiedId === privCopyId ? "✓ 已复制" : "复制私钥"}
                        </button>
                      </div>
                    ) : (
                      <span className="pill status-neutral">已关闭私钥展示</span>
                    )}
                  </div>
                  <div className="mono security-key-value is-expanded">
                    {!exposePrivateKeys
                      ? "私钥已隐藏（当前环境关闭私钥展示）"
                      : isRevealed
                        ? key.privateKey || "-"
                        : "••••••••••••••••••••••••（点击“显示私钥”查看）"}
                  </div>
                </div>
              )}

              {isEncryption && key.previousPublicKey && (
                <div className="security-key-box security-archived-key-box">
                  <div className="security-key-box-main">
                    <div className="security-key-box-label">
                      共存期归档旧公钥（SM2 DER HEX · 归档于{" "}
                      {formatTime(key.previousArchivedAt)}）
                    </div>
                    <div
                      className="mono security-key-value"
                      title={key.previousPublicKey}
                    >
                      {shortValue(key.previousPublicKey, 24, 12)}
                    </div>
                  </div>
                  <div className="security-inline-actions">
                    <button
                      type="button"
                      className="ghost"
                      onClick={() =>
                        setXrayTarget({
                          title: "共存期归档旧公钥 · X 光解剖台",
                          subtitle: "上一代系统 SM2 加密公钥（X.509 SPKI DER HEX）",
                          rawValue: key.previousPublicKey,
                          tagName: "CPEPk",
                        })
                      }
                    >
                      X 光解剖
                    </button>
                    <button
                      type="button"
                      className="ghost"
                      onClick={() =>
                        handleCopyKey(key.previousPublicKey, prevPubCopyId)
                      }
                    >
                      {copiedId === prevPubCopyId ? "✓ 已复制" : "复制旧公钥"}
                    </button>
                  </div>
                </div>
              )}

              <div className="security-key-card-foot">
                <span className="security-key-time">
                  生成时间：{formatTime(key.createdAt)}
                </span>
                <div className="security-inline-actions">
                  {isEncryption && (
                    <button
                      type="button"
                      className="link-button"
                      disabled={targets.length === 0}
                      onClick={() => openPkm004Dialog()}
                    >
                      发起 PKM.004 轮换/更新
                    </button>
                  )}
                  <button
                    type="button"
                    className="link-button"
                    onClick={() => {
                      const willExpand = !expandedSysKeys[key.purpose];
                      setExpandedSysKeys((current) => ({
                        ...current,
                        [key.purpose]: willExpand,
                      }));
                      if (!willExpand) {
                        setRevealed((current) => ({
                          ...current,
                          [key.purpose]: false,
                        }));
                      }
                    }}
                  >
                    {isExpanded ? "收起完整密钥 ▲" : "展开完整公钥与私钥 ▼"}
                  </button>
                </div>
              </div>
            </article>
          );
        })}
      </div>

      {/* 3. 核心业务区：渠道安全就绪矩阵（支持切换原始流水视图） */}
      <div className="panel" id="pkm-channel-keys">
        <div className="panel-title">
          <div>
            <h3>渠道安全握手与密钥登记状态</h3>
            <p>
              按渠道聚合展示 CCM.013 证书绑定、PKM.001 系统公钥交付与 PKM.003
              渠道公钥登记进度；点击任意渠道行可在右侧查看证书详情、历史版本与来源报文。
            </p>
          </div>
          <div className="toolbar security-table-toolbar">
            <div
              className="security-view-switch"
              role="tablist"
              aria-label="视图切换"
            >
              <button
                type="button"
                role="tab"
                aria-selected={viewMode === "channel"}
                className={viewMode === "channel" ? "is-active" : ""}
                onClick={() => setViewMode("channel")}
              >
                按渠道聚合 ({filteredChannelSummaries.length})
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={viewMode === "raw"}
                className={viewMode === "raw" ? "is-active" : ""}
                onClick={() => setViewMode("raw")}
              >
                原始流水 ({filteredRawKeys.length})
              </button>
            </div>
          </div>
        </div>

        {linkedChannel && (
          <div className="toolbar compact-actions channel-scope">
            <strong>渠道 {linkedChannel}</strong>
            <a
              className="ghost button-link"
              href={`#subjects?channel=${encodeURIComponent(linkedChannel)}`}
            >
              返回渠道详情
            </a>
            <a
              className="ghost button-link"
              href={`#public-control?channel=${encodeURIComponent(linkedChannel)}`}
            >
              查看 CCM013 证书绑定
            </a>
            <a className="ghost button-link" href="#security">
              查看全部渠道
            </a>
          </div>
        )}

        <div
          className="message-filter-bar security-filter-grid"
          role="search"
          aria-label="渠道安全握手与密钥登记筛选"
        >
          <label className="filter-field" htmlFor="security-filter-channel">
            <span>业务渠道</span>
            <input
              id="security-filter-channel"
              type="search"
              value={channelQuery}
              placeholder="6 位渠道号或渠道名称"
              autoComplete="off"
              onChange={(event) => {
                setChannelQuery(event.target.value);
                setChannelPage(0);
                setRawPage(0);
              }}
            />
          </label>

          {viewMode === "channel" ? (
            <>
              <FilterCombobox
                id="security-filter-readiness"
                label="整体状态"
                value={readinessFilter}
                emptyLabel="全部状态"
                onChange={(value) => {
                  setReadinessFilter(value);
                  setChannelPage(0);
                }}
                options={[
                  { value: "ready", primary: "全链路已就绪", secondary: "证书+PKM全部完成" },
                  { value: "incomplete", primary: "握手未完成", secondary: "存在待办项" },
                  { value: "blocked", primary: "门禁拦截", secondary: "当前门禁将拦截" },
                ]}
              />
              <FilterCombobox
                id="security-filter-cert"
                label="CCM.013 证书"
                value={certFilter}
                emptyLabel="全部"
                onChange={(value) => {
                  setCertFilter(value);
                  setChannelPage(0);
                  setRawPage(0);
                }}
                options={[
                  { value: "bound", primary: "已绑定" },
                  { value: "unbound", primary: "未绑定" },
                ]}
              />
              <FilterCombobox
                id="security-filter-delivery"
                label="PKM.001 交付"
                value={deliveryFilter}
                emptyLabel="全部"
                onChange={(value) => {
                  setDeliveryFilter(value);
                  setChannelPage(0);
                }}
                options={[
                  { value: "delivered", primary: "已交付" },
                  { value: "undelivered", primary: "未申请" },
                ]}
              />
              <FilterCombobox
                id="security-filter-channel-key"
                label="PKM.003 公钥"
                value={channelKeyFilter}
                emptyLabel="全部"
                onChange={(value) => {
                  setChannelKeyFilter(value);
                  setChannelPage(0);
                }}
                options={[
                  { value: "registered", primary: "已登记" },
                  { value: "unregistered", primary: "未登记" },
                ]}
              />
            </>
          ) : (
            <>
              <FilterCombobox
                id="security-filter-raw-type"
                label="密钥类型"
                value={rawKeyTypeFilter}
                emptyLabel="全部类型"
                onChange={(value) => {
                  setRawKeyTypeFilter(value);
                  setRawPage(0);
                }}
                options={[
                  { value: "CHANNEL", primary: "渠道公钥登记", secondary: "PKM.003" },
                  { value: "SYSTEM_DELIVERY", primary: "系统公钥交付记录", secondary: "PKM.001 / PKM.004" },
                ]}
              />
              <FilterCombobox
                id="security-filter-raw-status"
                label="密钥状态"
                value={rawKeyStatusFilter}
                emptyLabel="全部状态"
                onChange={(value) => {
                  setRawKeyStatusFilter(value);
                  setRawPage(0);
                }}
                options={[
                  { value: "ACTIVE", primary: "有效", secondary: "ACTIVE" },
                  { value: "ARCHIVED", primary: "已归档", secondary: "ARCHIVED" },
                  { value: "REJECTED", primary: "未写入", secondary: "REJECTED" },
                ]}
              />
              <FilterCombobox
                id="security-filter-raw-cert"
                label="CCM.013 证书"
                value={certFilter}
                emptyLabel="全部"
                onChange={(value) => {
                  setCertFilter(value);
                  setChannelPage(0);
                  setRawPage(0);
                }}
                options={[
                  { value: "bound", primary: "已绑定" },
                  { value: "unbound", primary: "未绑定" },
                ]}
              />
              <label className="filter-field" htmlFor="security-filter-raw-msg">
                <span>来源报文</span>
                <input
                  id="security-filter-raw-msg"
                  type="search"
                  className="mono"
                  value={rawMessageQuery}
                  placeholder="报文编号或 MsgId"
                  autoComplete="off"
                  onChange={(event) => {
                    setRawMessageQuery(event.target.value);
                    setRawPage(0);
                  }}
                />
              </label>
            </>
          )}

          <div className="filter-bar-actions security-filter-actions">
            <button
              type="button"
              className="ghost filter-reset"
              disabled={!hasActiveFilters}
              onClick={resetActiveFilters}
            >
              重置筛选
            </button>
          </div>
        </div>

        {activeRowsCount === 0 ? (
          <div className="empty security-empty-state">
            <span>
              {loading
                ? "正在加载安全控制数据…"
                : error
                  ? "安全控制数据加载失败"
                  : linkedChannel
                    ? "该渠道暂无 CCM.013 证书或 PKM 公钥登记记录"
                    : "当前筛选条件下暂无匹配记录"}
            </span>
            {hasActiveFilters && (
              <button
                type="button"
                className="link-button"
                onClick={resetActiveFilters}
              >
                重置筛选
              </button>
            )}
          </div>
        ) : viewMode === "channel" ? (
          <div className="table-wrap">
            <table className="security-channel-table">
              <thead>
                <tr>
                  <th>业务渠道</th>
                  <th>① CCM.013 证书</th>
                  <th>② CCM.005 会话</th>
                  <th>③ PKM.001 交付</th>
                  <th>④ PKM.003 公钥</th>
                  <th>门禁判定</th>
                  <th>最近更新</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {pagedChannelSummaries.map((item) => {
                  const { readiness, activeCert, activeDelivery, activeChannelKey } =
                    item;
                  const isSelected =
                    channelDrawerOpen && selectedChannelId === item.memberId;
                  return (
                    <tr
                      key={item.memberId}
                      className={`security-clickable-row ${
                        isSelected ? "is-selected" : ""
                      }`}
                      onClick={() => openChannelDrawer(item.memberId)}
                    >
                      <td>
                        <div className="mono security-channel-code">
                          {item.memberId}
                        </div>
                        <small className="security-cell-sub">
                          {item.channelName || "未登记渠道名称"}
                        </small>
                      </td>
                      <td>
                        <span
                          className={`pill ${
                            readiness.hasCert
                              ? "status-completed"
                              : "status-rejected"
                          }`}
                        >
                          {readiness.hasCert ? "已绑定" : "未绑定"}
                        </span>
                        <small className="security-cell-sub mono">
                          {activeCert
                            ? `${shortValue(activeCert.certificateSerial, 6, 4)} · 至 ${formatDate(activeCert.validTo)}`
                            : "需上行 CCM.013"}
                        </small>
                      </td>
                      <td>
                        <span
                          className={`pill ${
                            readiness.isFaulted
                              ? "status-rejected"
                              : readiness.isLoggedIn
                                ? "status-completed"
                                : item.sessionStatus === "FORCED_OUT"
                                  ? "status-rejected"
                                  : "status-pending"
                          }`}
                        >
                          {readiness.isFaulted
                            ? "故障 (FA00)"
                            : SESSION_STATUS_LABELS[item.sessionStatus] ??
                              "未登录"}
                        </span>
                        <small className="security-cell-sub">
                          {readiness.isFaulted
                            ? "需 CCM.014 FA01 恢复"
                            : readiness.isLoggedIn
                              ? "会话在线"
                              : "需发 CCM.005 登录"}
                        </small>
                      </td>
                      <td>
                        {(() => {
                          const isOutdatedDelivery = Boolean(
                            readiness.hasDelivery &&
                              currentSystemEncryptionKey?.publicKey &&
                              activeDelivery?.keyValue &&
                              activeDelivery.keyValue !==
                                currentSystemEncryptionKey.publicKey,
                          );
                          return (
                            <>
                              <span
                                className={`pill ${
                                  !readiness.hasDelivery
                                    ? "status-neutral"
                                    : isOutdatedDelivery
                                      ? "status-pending"
                                      : "status-completed"
                                }`}
                              >
                                {!readiness.hasDelivery
                                  ? "未申请"
                                  : isOutdatedDelivery
                                    ? `旧版 v${activeDelivery.keyVersion} · 待更新`
                                    : `已交付 v${activeDelivery.keyVersion}`}
                              </span>
                              <small className="security-cell-sub">
                                {!activeDelivery
                                  ? "待发 PKM.001"
                                  : isOutdatedDelivery
                                    ? "系统公钥已轮换 · 需补发 PKM.004"
                                    : formatTime(
                                        activeDelivery.registeredAt ||
                                          activeDelivery.createdAt,
                                      ).slice(0, 16)}
                              </small>
                            </>
                          );
                        })()}
                      </td>
                      <td>
                        <span
                          className={`pill ${
                            readiness.hasChannelKey
                              ? "status-completed"
                              : "status-pending"
                          }`}
                        >
                          {readiness.hasChannelKey
                            ? `已登记 v${activeChannelKey.keyVersion}`
                            : "未登记"}
                        </span>
                        <small className="security-cell-sub mono">
                          {activeChannelKey
                            ? `${shortValue(activeChannelKey.keyValue, 8, 6)}${
                                item.channelKeyRecords.length > 1
                                  ? ` · ${item.channelKeyRecords.length}版`
                                  : ""
                              }`
                            : "待发 PKM.003"}
                        </small>
                      </td>
                      <td>
                        <span className={`pill ${readiness.gateTone}`}>
                          {readiness.gateLabel}
                        </span>
                        <small className="security-cell-sub">
                          {readiness.gateHint}
                        </small>
                      </td>
                      <TimeCell value={item.latestTime} />
                      <td className="security-action-cell">
                        <div className="security-row-actions">
                          <button
                            type="button"
                            className="link-button"
                            disabled={!targetByChannel.has(item.memberId)}
                            title={
                              targetByChannel.has(item.memberId)
                                ? undefined
                                : "该渠道已停用或未在有效直连渠道列表中，不能发起 PKM 报文"
                            }
                            onClick={(event) => {
                              event.stopPropagation();
                              const nextMode = !readiness.hasDelivery
                                ? PKM_MODE_ONE_STEP
                                : PKM_MODE_003;
                              openPkmDialog(nextMode, item.memberId);
                            }}
                          >
                            {!targetByChannel.has(item.memberId)
                              ? "渠道已停用"
                              : !readiness.hasDelivery
                                ? "代发 PKM"
                                : !readiness.hasChannelKey
                                  ? "发 PKM.003"
                                  : "轮换公钥"}
                          </button>
                          <button
                            type="button"
                            className="link-button"
                            onClick={(event) => {
                              event.stopPropagation();
                              openChannelDrawer(item.memberId);
                            }}
                          >
                            详情 →
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>渠道</th>
                  <th>类型</th>
                  <th>版本</th>
                  <th>状态</th>
                  <th>CCM013 证书</th>
                  <th>公钥</th>
                  <th>来源报文</th>
                  <th>时间</th>
                </tr>
              </thead>
              <tbody>
                {pagedRawKeys.map((key) => {
                  const activeCert = activeCertByChannel.get(key.memberId);
                  return (
                    <tr
                      key={key.id}
                      className="security-clickable-row"
                      onClick={() => openChannelDrawer(key.memberId)}
                    >
                      <td>
                        <div className="mono security-channel-code">
                          {key.memberId}
                        </div>
                        <small className="security-cell-sub">
                          {key.channelName || "未登记渠道名称"}
                        </small>
                      </td>
                      <td>
                        <span
                          className={`pill ${
                            key.keyType === "CHANNEL"
                              ? "status-info"
                              : "status-neutral"
                          }`}
                        >
                          {KEY_TYPE_LABELS[key.keyType] || key.keyType}
                        </span>
                      </td>
                      <td className="mono">v{key.keyVersion}</td>
                      <td>
                        <span
                          className={`pill ${
                            key.keyStatus === "ACTIVE"
                              ? "status-completed"
                              : "status-neutral"
                          }`}
                        >
                          {KEY_STATUS_LABELS[key.keyStatus] || key.keyStatus}
                        </span>
                      </td>
                      <td>
                        <span
                          className={`pill ${
                            activeCert ? "status-completed" : "status-rejected"
                          }`}
                        >
                          {activeCert ? "已绑定" : "未绑定"}
                        </span>
                      </td>
                      <td>
                        {key.keyType === "SYSTEM_DELIVERY" ? (
                          <button
                            type="button"
                            className="link-button mono"
                            title={key.keyValue}
                            onClick={(event) => {
                              event.stopPropagation();
                              openChannelDrawer(key.memberId);
                            }}
                          >
                            {shortValue(key.keyValue, 14, 6)}
                            {currentSystemEncryptionKey?.publicKey &&
                            isSameKey(key.keyValue, currentSystemEncryptionKey.publicKey)
                              ? "（当前）"
                              : "（旧版）"}
                          </button>
                        ) : (
                          <button
                            type="button"
                            className="link-button mono"
                            title={key.keyValue}
                            onClick={(event) => {
                              event.stopPropagation();
                              openChannelDrawer(key.memberId);
                            }}
                          >
                            {shortValue(key.keyValue, 16, 8)}
                          </button>
                        )}
                      </td>
                      <td>
                        <button
                          type="button"
                          className="link-button mono"
                          onClick={(event) => {
                            event.stopPropagation();
                            loadMessageDetail(key.linkedMessageInstanceId);
                          }}
                          disabled={!key.linkedMessageInstanceId}
                        >
                          {key.linkedMessageCode || "报文"}{" "}
                          {shortValue(
                            key.linkedMessageId || key.sourceMessageId,
                            12,
                            6,
                          )}
                        </button>
                      </td>
                      <TimeCell value={key.registeredAt || key.createdAt} />
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}

        <PaginationBar
          total={activeRowsCount}
          page={safePage}
          pageSize={pageSize}
          pageSizeOptions={[5, 10, 20, 50]}
          onPageChange={setCurrentPage}
          onPageSizeChange={(size) => {
            setPageSize(size);
            setChannelPage(0);
            setRawPage(0);
          }}
        >
          <span>
            {viewMode === "channel"
              ? `共 ${activeRowsCount} 个渠道`
              : `共 ${activeRowsCount} 条流水`}
            {hasActiveFilters && activeScopedCount !== activeRowsCount
              ? `（筛选自 ${activeScopedCount} ${viewMode === "channel" ? "个" : "条"}）`
              : ""}
          </span>
          <small>
            当前 {rangeStart}-{rangeEnd}
          </small>
        </PaginationBar>
      </div>

      {/* 渠道安全全息抽屉（一站式查看证书详情 + PKM.001 交付 + PKM.003 公钥及历史版本） */}
      <SideDrawer
        open={channelDrawerOpen}
        title={
          selectedChannel ? `渠道 ${selectedChannel.memberId} 安全详情` : "渠道安全详情"
        }
        subtitle={
          selectedChannel
            ? selectedChannel.channelName || "未登记渠道名称"
            : "证书与 PKM 密钥全链路状态"
        }
        hint="关闭后返回安全控制页面；点击任意报文编号可叠加查看原报文 XML"
        resetKey={selectedChannelId}
        onClose={closeChannelDrawer}
      >
        {selectedChannel && (
          <div className="security-drawer-stack">
            {/* 诊断摘要卡 */}
            <section className="security-drawer-card security-diagnosis-card">
              <div className="security-drawer-card-head">
                <h3>当前门禁与联调诊断</h3>
                <span className={`pill ${selectedChannel.readiness.gateTone}`}>
                  {selectedChannel.readiness.gateLabel}
                </span>
              </div>
              <p className="security-diagnosis-text">
                {selectedChannel.readiness.nextStep}
              </p>
              <div className="security-drawer-links">
                {!targetByChannel.has(selectedChannel.memberId) ? (
                  <span className="pill status-neutral">
                    渠道已停用或未在有效直连列表中，不可发起 PKM
                  </span>
                ) : !selectedChannel.readiness.hasDelivery ? (
                  <>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() =>
                        openPkmDialog(PKM_MODE_ONE_STEP, selectedChannel.memberId)
                      }
                    >
                      一键完成 PKM 登记
                    </button>
                    <button
                      type="button"
                      className="ghost"
                      onClick={() =>
                        openPkmDialog(PKM_MODE_001, selectedChannel.memberId)
                      }
                    >
                      代发 PKM.001
                    </button>
                  </>
                ) : !selectedChannel.readiness.hasChannelKey ? (
                  <button
                    type="button"
                    className="secondary"
                    onClick={() =>
                      openPkmDialog(PKM_MODE_003, selectedChannel.memberId)
                    }
                  >
                    代发 PKM.003 登记渠道公钥
                  </button>
                ) : (
                  <button
                    type="button"
                    className="ghost"
                    onClick={() =>
                      openPkmDialog(PKM_MODE_003, selectedChannel.memberId)
                    }
                  >
                    代发 PKM.003 轮换公钥
                  </button>
                )}
                <a
                  className="ghost button-link"
                  href={`#subjects?channel=${encodeURIComponent(selectedChannel.memberId)}`}
                  onClick={closeChannelDrawer}
                >
                  查看渠道主体信息 →
                </a>
                <a
                  className="ghost button-link"
                  href={`#public-control?channel=${encodeURIComponent(selectedChannel.memberId)}`}
                  onClick={closeChannelDrawer}
                >
                  去公共控制页管理 CCM.013 证书 →
                </a>
              </div>
            </section>

            {/* 区块 ① CCM.013 数字证书 */}
            <section className="security-drawer-card">
              <div className="security-drawer-card-head">
                <h3>① CCM.013 渠道数字证书</h3>
                <span
                  className={`pill ${
                    selectedChannel.activeCert
                      ? "status-completed"
                      : "status-rejected"
                  }`}
                >
                  {selectedChannel.activeCert ? "当前生效" : "未绑定"}
                </span>
              </div>

              {selectedChannel.activeCert ? (
                <>
                  <dl className="metadata security-drawer-meta">
                    <div>
                      <dt>证书序列号</dt>
                      <dd className="mono">
                        {selectedChannel.activeCert.certificateSerial || "-"}
                      </dd>
                    </div>
                    <div>
                      <dt>证书有效期</dt>
                      <dd className="mono">
                        {formatDate(selectedChannel.activeCert.validFrom)} ~{" "}
                        {formatDate(selectedChannel.activeCert.validTo)}
                      </dd>
                    </div>
                    <div className="security-meta-wide">
                      <dt>证书主体（Subject）</dt>
                      <dd className="mono">
                        {selectedChannel.activeCert.certificateSubject || "-"}
                      </dd>
                    </div>
                    <div className="security-meta-wide">
                      <dt>SHA-256 指纹</dt>
                      <dd className="mono">
                        {selectedChannel.activeCert.certificateFingerprint || "-"}
                      </dd>
                    </div>
                    <div>
                      <dt>绑定时间</dt>
                      <dd>{formatTime(selectedChannel.activeCert.boundAt)}</dd>
                    </div>
                    <div>
                      <dt>绑定报文（CCM.013）</dt>
                      <dd className="mono">
                        {selectedChannel.activeCert.boundMessageId ? (
                          selectedChannel.activeCert.boundMessageInstanceId ? (
                            <button
                              type="button"
                              className="link-button mono"
                              onClick={() =>
                                loadMessageDetail(
                                  selectedChannel.activeCert.boundMessageInstanceId,
                                  { nested: true },
                                )
                              }
                            >
                              {shortValue(
                                selectedChannel.activeCert.boundMessageId,
                                14,
                                8,
                              )}
                            </button>
                          ) : (
                            <a
                              className="link-button mono"
                              href={`#messages?messageId=${encodeURIComponent(
                                selectedChannel.activeCert.boundMessageId,
                              )}`}
                              onClick={closeChannelDrawer}
                            >
                              {shortValue(
                                selectedChannel.activeCert.boundMessageId,
                                14,
                                8,
                              )}
                            </a>
                          )
                        ) : (
                          "-"
                        )}
                      </dd>
                    </div>
                  </dl>
                </>
              ) : (
                <p className="security-empty-inline">
                  该渠道尚未通过 CCM.013.002 上行报文绑定生效中的数字证书。
                </p>
              )}

              {(() => {
                const historicalCerts = selectedChannel.certHistory.filter(
                  (cert) => cert.id !== selectedChannel.activeCert?.id,
                );
                if (historicalCerts.length === 0) return null;
                return (
                  <div className="security-cert-history-wrap">
                    <button
                      type="button"
                      className="link-button"
                      onClick={() => setShowCertHistory((v) => !v)}
                    >
                      {showCertHistory
                        ? "收起历史证书记录 ▲"
                        : `查看历史/已撤销证书记录（共 ${historicalCerts.length} 条）▼`}
                    </button>
                    {showCertHistory && (
                      <div className="security-cert-history-list">
                        {historicalCerts.map((cert) => (
                          <div
                            className="security-cert-history-item"
                            key={cert.id}
                          >
                            <div className="security-drawer-card-head">
                              <span className="mono">
                                SN: {cert.certificateSerial || "-"}
                              </span>
                              <span className="pill status-neutral">
                                {CERT_STATUS_LABELS[cert.certificateStatus] ||
                                  cert.certificateStatus}
                              </span>
                            </div>
                            <small className="security-cell-sub">
                              绑定：{formatTime(cert.boundAt)}
                              {cert.revokedAt
                                ? ` · 撤销：${formatTime(cert.revokedAt)}`
                                : ""}
                            </small>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                );
              })()}
            </section>

            {/* 区块 ② PKM.001 / PKM.002 / PKM.004 系统公钥交付 */}
            <section className="security-drawer-card">
              <div className="security-drawer-card-head">
                <h3>② PKM.001 / 002 / 004 系统加密公钥交付</h3>
                <div className="pkm-drawer-head-actions">
                  <button
                    type="button"
                    className="link-button"
                    disabled={!targetByChannel.has(selectedChannel.memberId)}
                    onClick={() =>
                      openPkmDialog(PKM_MODE_001, selectedChannel.memberId)
                    }
                  >
                    代发 PKM.001
                  </button>
                  <button
                    type="button"
                    className="link-button"
                    disabled={
                      !targetByChannel.has(selectedChannel.memberId) ||
                      !selectedChannel.readiness.hasDelivery
                    }
                    title={
                      !targetByChannel.has(selectedChannel.memberId)
                        ? "该渠道已停用，不可补发 PKM.004"
                        : selectedChannel.readiness.hasDelivery
                          ? "向该渠道点对点补发 PKM.004.001 系统加密公钥"
                          : "该渠道尚未完成 PKM.001 系统加密公钥申请，请先代发 PKM.001"
                    }
                    onClick={() =>
                      openPkm004Dialog({
                        scope: PKM004_SCOPE_SINGLE,
                        channelCode: selectedChannel.memberId,
                      })
                    }
                  >
                    补发 PKM.004
                  </button>
                  <span
                    className={`pill ${
                      selectedChannel.readiness.hasDelivery
                        ? "status-completed"
                        : "status-neutral"
                    }`}
                  >
                    {selectedChannel.readiness.hasDelivery
                      ? `已交付 v${selectedChannel.activeDelivery.keyVersion}`
                      : "未申请"}
                  </span>
                </div>
              </div>

              {channelVersionsLoading ? (
                <p className="security-empty-inline">正在加载交付记录…</p>
              ) : channelVersionsError ? (
                <p className="error-text">{channelVersionsError}</p>
              ) : channelVersions.delivery.length === 0 ? (
                <p className="security-empty-inline">
                  该渠道尚未发起 PKM.001.001 系统加密公钥申请，也未接收过 PKM.004.001 点对点下发。
                </p>
              ) : (
                <div className="security-version-list">
                  {channelVersions.delivery.map((version) => {
                    const isPkm004 = version.linkedMessageCode === "PKM.004.001";
                    const matchesCurrent = Boolean(
                      currentSystemEncryptionKey?.publicKey &&
                        isSameKey(version.keyValue, currentSystemEncryptionKey.publicKey),
                    );
                    const delivCopyId = `deliv-ver-${version.id}`;
                    return (
                      <div
                        className={`security-version-item ${
                          version.keyStatus === "ACTIVE" ? "is-active" : ""
                        }`}
                        key={version.id}
                      >
                        <div className="security-version-head">
                          <div className="security-version-title">
                            <strong>版本 v{version.keyVersion}</strong>
                            <span
                              className={`pill ${
                                version.keyStatus === "ACTIVE"
                                  ? "status-completed"
                                  : "status-neutral"
                              }`}
                            >
                              {KEY_STATUS_LABELS[version.keyStatus] ||
                                version.keyStatus}
                            </span>
                            {isPkm004 && (
                              <span className="pill status-pending">PKM.004 更新</span>
                            )}
                            {currentSystemEncryptionKey?.publicKey && (
                              <span
                                className={`pill ${
                                  matchesCurrent ? "status-info" : "status-neutral"
                                }`}
                              >
                                {matchesCurrent ? "当前系统公钥" : "历史系统公钥"}
                              </span>
                            )}
                          </div>
                          <span className="security-key-time">
                            {formatTime(version.registeredAt || version.createdAt)}
                          </span>
                        </div>
                        {version.keyValue && (
                          <div className="security-key-box security-version-keybox">
                            <div className="security-key-box-main">
                              <div className="security-key-box-label">
                                交付系统加密公钥（DER HEX）
                              </div>
                              <div
                                className="mono security-key-value"
                                title={version.keyValue}
                              >
                                {shortValue(version.keyValue, 22, 10)}
                              </div>
                            </div>
                            <button
                              type="button"
                              className="ghost"
                              onClick={() =>
                                handleCopyKey(version.keyValue, delivCopyId)
                              }
                            >
                              {copiedId === delivCopyId ? "✓ 已复制" : "复制公钥"}
                            </button>
                          </div>
                        )}
                        <dl className="metadata security-drawer-meta">
                          <div>
                            <dt>请求报文（PKM.001）</dt>
                            <dd className="mono">
                              {version.requestMessageId ? (
                                version.requestMessageInstanceId ? (
                                  <button
                                    type="button"
                                    className="link-button mono"
                                    onClick={() =>
                                      loadMessageDetail(
                                        version.requestMessageInstanceId,
                                        { nested: true },
                                      )
                                    }
                                  >
                                    {shortValue(version.requestMessageId, 14, 8)}
                                  </button>
                                ) : (
                                  <a
                                    className="link-button mono"
                                    href={`#messages?messageId=${encodeURIComponent(
                                      version.requestMessageId,
                                    )}`}
                                    onClick={closeChannelDrawer}
                                  >
                                    {shortValue(version.requestMessageId, 14, 8)}
                                  </a>
                                )
                              ) : isPkm004 ? (
                                "票交所主动下发"
                              ) : (
                                "-"
                              )}
                            </dd>
                          </div>
                          <div>
                            <dt>
                              {isPkm004 ? "更新报文（PKM.004）" : "应答报文（PKM.002）"}
                            </dt>
                            <dd className="mono">
                              {version.responseMessageId ? (
                                version.responseMessageInstanceId ? (
                                  <button
                                    type="button"
                                    className="link-button mono"
                                    onClick={() =>
                                      loadMessageDetail(
                                        version.responseMessageInstanceId,
                                        { nested: true },
                                      )
                                    }
                                  >
                                    {shortValue(version.responseMessageId, 14, 8)}
                                  </button>
                                ) : (
                                  <a
                                    className="link-button mono"
                                    href={`#messages?messageId=${encodeURIComponent(
                                      version.responseMessageId,
                                    )}`}
                                    onClick={closeChannelDrawer}
                                  >
                                    {shortValue(version.responseMessageId, 14, 8)}
                                  </a>
                                )
                              ) : (
                                "-"
                              )}
                            </dd>
                          </div>
                          {isPkm004 &&
                            version.pkm002MessageId &&
                            version.pkm002MessageId !==
                              version.responseMessageId && (
                              <div>
                                <dt>原应答报文（PKM.002）</dt>
                                <dd className="mono">
                                  {version.pkm002MessageInstanceId ? (
                                    <button
                                      type="button"
                                      className="link-button mono"
                                      onClick={() =>
                                        loadMessageDetail(
                                          version.pkm002MessageInstanceId,
                                          { nested: true },
                                        )
                                      }
                                    >
                                      {shortValue(
                                        version.pkm002MessageId,
                                        14,
                                        8,
                                      )}
                                    </button>
                                  ) : (
                                    <a
                                      className="link-button mono"
                                      href={`#messages?messageId=${encodeURIComponent(
                                        version.pkm002MessageId,
                                      )}`}
                                      onClick={closeChannelDrawer}
                                    >
                                      {shortValue(
                                        version.pkm002MessageId,
                                        14,
                                        8,
                                      )}
                                    </a>
                                  )}
                                </dd>
                              </div>
                            )}
                        </dl>
                      </div>
                    );
                  })}
                </div>
              )}
            </section>

            {/* 区块 ③ PKM.003 渠道加密公钥与历史版本 */}
            <section className="security-drawer-card">
              <div className="security-drawer-card-head">
                <h3>③ PKM.003 渠道加密公钥与历史版本</h3>
                <div className="pkm-drawer-head-actions">
                  <button
                    type="button"
                    className="link-button"
                    disabled={!targetByChannel.has(selectedChannel.memberId)}
                    onClick={() =>
                      openPkmDialog(PKM_MODE_003, selectedChannel.memberId)
                    }
                  >
                    代发 PKM.003
                  </button>
                  <span
                    className={`pill ${
                      selectedChannel.readiness.hasChannelKey
                        ? "status-completed"
                        : "status-pending"
                    }`}
                  >
                    {selectedChannel.readiness.hasChannelKey
                      ? `生效中 v${selectedChannel.activeChannelKey.keyVersion}`
                      : "未登记"}
                  </span>
                </div>
              </div>

              {channelVersionsLoading ? (
                <p className="security-empty-inline">正在加载渠道公钥版本…</p>
              ) : channelVersionsError ? (
                <p className="error-text">{channelVersionsError}</p>
              ) : channelVersions.channel.length === 0 ? (
                <p className="security-empty-inline">
                  该渠道尚未通过 PKM.003.001 上报自身加密公钥。
                </p>
              ) : (
                <div className="security-version-list">
                  {channelVersions.channel.map((version) => {
                    const verCopyId = `ver-${version.id}`;
                    return (
                      <div
                        className={`security-version-item ${
                          version.keyStatus === "ACTIVE" ? "is-active" : ""
                        }`}
                        key={version.id}
                      >
                        <div className="security-version-head">
                          <div className="security-version-title">
                            <strong>版本 v{version.keyVersion}</strong>
                            <span
                              className={`pill ${
                                version.keyStatus === "ACTIVE"
                                  ? "status-completed"
                                  : "status-neutral"
                              }`}
                            >
                              {KEY_STATUS_LABELS[version.keyStatus] ||
                                version.keyStatus}
                            </span>
                          </div>
                          <span className="security-key-time">
                            {formatTime(
                              version.registeredAt || version.createdAt,
                            )}
                          </span>
                        </div>

                        <div className="security-key-box security-version-keybox">
                          <div className="security-key-box-main">
                            <div className="security-key-box-label">
                              渠道加密公钥（DER HEX）
                            </div>
                            <div className="mono security-key-value is-expanded">
                              {version.keyValue || "-"}
                            </div>
                          </div>
                          <button
                            type="button"
                            className="ghost"
                            onClick={() =>
                              handleCopyKey(version.keyValue, verCopyId)
                            }
                            disabled={!version.keyValue}
                          >
                            {copiedId === verCopyId ? "✓ 已复制" : "复制公钥"}
                          </button>
                        </div>

                        <dl className="metadata security-drawer-meta">
                          <div>
                            <dt>请求报文（PKM.003）</dt>
                            <dd className="mono">
                              {version.requestMessageId ? (
                                version.requestMessageInstanceId ? (
                                  <button
                                    type="button"
                                    className="link-button mono"
                                    onClick={() =>
                                      loadMessageDetail(
                                        version.requestMessageInstanceId,
                                        { nested: true },
                                      )
                                    }
                                  >
                                    {shortValue(version.requestMessageId, 14, 8)}
                                  </button>
                                ) : (
                                  <a
                                    className="link-button mono"
                                    href={`#messages?messageId=${encodeURIComponent(
                                      version.requestMessageId,
                                    )}`}
                                    onClick={closeChannelDrawer}
                                  >
                                    {shortValue(version.requestMessageId, 14, 8)}
                                  </a>
                                )
                              ) : (
                                "-"
                              )}
                            </dd>
                          </div>
                          <div>
                            <dt>应答报文（CIM.001）</dt>
                            <dd className="mono">
                              {version.responseMessageId ? (
                                version.responseMessageInstanceId ? (
                                  <button
                                    type="button"
                                    className="link-button mono"
                                    onClick={() =>
                                      loadMessageDetail(
                                        version.responseMessageInstanceId,
                                        { nested: true },
                                      )
                                    }
                                  >
                                    {shortValue(version.responseMessageId, 14, 8)}
                                  </button>
                                ) : (
                                  <a
                                    className="link-button mono"
                                    href={`#messages?messageId=${encodeURIComponent(
                                      version.responseMessageId,
                                    )}`}
                                    onClick={closeChannelDrawer}
                                  >
                                    {shortValue(version.responseMessageId, 14, 8)}
                                  </a>
                                )
                              ) : (
                                "-"
                              )}
                            </dd>
                          </div>
                        </dl>
                      </div>
                    );
                  })}
                </div>
              )}
            </section>
          </div>
        )}
      </SideDrawer>

      <MessageDetailDrawer
        open={msgDrawerOpen}
        detail={msgDrawerDetail}
        detailOriginalMessageCode={msgDrawerDetail?.message?.originalMessageCode}
        loading={msgDrawerLoading}
        error={msgDrawerError}
        sendAction={async () => {}}
        copyXml={handleCopyXml}
        downloadXml={downloadXml}
        nested={channelDrawerOpen}
        nestedOverlay={channelDrawerOpen}
        onClose={closeMsgDrawer}
        sourceLabel="来自安全控制关联报文"
        hint={
          channelDrawerOpen
            ? "关闭后返回渠道安全详情抽屉"
            : "关闭后返回安全控制页面"
        }
      />

      {/* 替渠道发起 PKM 报文弹窗 */}
      {pkmDialogMode &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(event) => {
              if (event.target === event.currentTarget) closePkmDialog();
            }}
          >
            <div
              className="dialog-card form-dialog-card pkm-action-dialog"
              role="dialog"
              aria-modal="true"
              aria-labelledby="security-pkm-dialog-title"
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow">
                    {pkmDialogMeta.eyebrow}
                  </span>
                  <h2 id="security-pkm-dialog-title">{pkmDialogMeta.title}</h2>
                  <p>{pkmDialogMeta.desc}</p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  onClick={closePkmDialog}
                  disabled={pkmSubmitting}
                >
                  关闭
                </button>
              </div>

              <form className="form-dialog-form" onSubmit={submitPkmAction}>
                <div className="form-dialog-body">
                  <div className="certificate-tabs" role="tablist">
                    <button
                      type="button"
                      role="tab"
                      disabled={pkmSubmitting}
                      aria-selected={pkmDialogMode === PKM_MODE_001}
                      className={
                        pkmDialogMode === PKM_MODE_001 ? "active" : ""
                      }
                      onClick={() => switchPkmDialogMode(PKM_MODE_001)}
                    >
                      PKM.001 申请系统公钥
                    </button>
                    <button
                      type="button"
                      role="tab"
                      disabled={pkmSubmitting}
                      aria-selected={pkmDialogMode === PKM_MODE_003}
                      className={
                        pkmDialogMode === PKM_MODE_003 ? "active" : ""
                      }
                      onClick={() => switchPkmDialogMode(PKM_MODE_003)}
                    >
                      PKM.003 登记渠道公钥
                    </button>
                    <button
                      type="button"
                      role="tab"
                      disabled={pkmSubmitting}
                      aria-selected={pkmDialogMode === PKM_MODE_ONE_STEP}
                      className={
                        pkmDialogMode === PKM_MODE_ONE_STEP ? "active" : ""
                      }
                      onClick={() => switchPkmDialogMode(PKM_MODE_ONE_STEP)}
                    >
                      PKM.001 → 003 一键办理
                    </button>
                  </div>

                  <div className="form-info-banner">
                    <span>{pkmDialogMeta.info}</span>
                  </div>

                  <div className="pkm-protocol-strip" aria-label="报文公共协议要素">
                    <span>
                      路由：
                      <strong className="mono">
                        {pkmChannelCode || "------"} → 000000
                      </strong>
                    </span>
                    <span>
                      营业日：
                      <strong className="mono">{businessDate || "-"}</strong>
                    </span>
                    <span>
                      加密：<strong className="mono">EncryptFlag=N（明文）</strong>
                    </span>
                    <span>
                      时段：<strong className="mono">00/01 全天 · 不对账</strong>
                    </span>
                    <span>
                      预期应答：
                      <strong className="mono">
                        {pkmDialogMode === PKM_MODE_001
                          ? `PKM.002.001（${pkmSuccessCode}）`
                          : pkmDialogMode === PKM_MODE_003
                            ? `CIM.001.002（${generalSuccessCode}）`
                            : `PKM.002（${pkmSuccessCode}）→ CIM.001（${generalSuccessCode}）`}
                      </strong>
                    </span>
                  </div>

                  <section className="form-section">
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className="form-section-num is-primary">1</span>
                        <span className="form-section-title">
                          选择上送渠道与前置状态核查
                        </span>
                      </div>
                      <span className="form-section-note">
                        OrigSender / MbrId 取所选 6 位渠道号
                      </span>
                    </div>

                    <FilterCombobox
                      id="security-pkm-channel"
                      label="业务办理渠道 *"
                      variant="dialog"
                      includeEmpty={false}
                      disabled={pkmSubmitting}
                      value={pkmChannelCode}
                      onChange={(nextValue) => {
                        setPkmChannelCode(nextValue);
                        setPkmCustomKey("");
                        setPkmResult(null);
                        setPkmFormError("");
                        setShowGeneratedPrivKey(false);
                      }}
                      options={pkmChannelOptions}
                      hint={
                        selectedDialogTarget
                          ? selectedDialogTarget.internal
                            ? "内部虚拟渠道：PKM.002 / CIM.001 仅本机记录并标记完成，不创建 HTTP 下行任务。"
                            : "外部渠道：PKM.002 / CIM.001 会登记真实下行任务并推送至该渠道回调地址。"
                          : "请选择一个有效的 6 位业务办理渠道。"
                      }
                    />

                    {pkmChannelCode && (
                      <div className="pkm-readiness-grid">
                        <div className="pkm-readiness-item">
                          <div className="pkm-readiness-item-head">
                            <span className="pkm-readiness-item-label">
                              ① CCM.013 证书
                            </span>
                            <span
                              className={`pill ${
                                selectedDialogCertValidity === "VALID"
                                  ? selectedDialogLocalCertMatches
                                    ? "status-completed"
                                    : "status-pending"
                                  : requireCertificateBinding ||
                                      (verifyInboundSignature &&
                                        pkmSignaturePolicy === "ENFORCE")
                                    ? "status-rejected"
                                    : "status-pending"
                              }`}
                            >
                              {selectedDialogCertValidity === "VALID"
                                ? selectedDialogLocalCertMatches
                                  ? "已绑定（本机托管）"
                                  : "已绑定（外部证书）"
                                : selectedDialogCertValidity === "EXPIRED"
                                  ? "已过期"
                                  : selectedDialogCertValidity === "NOT_YET_VALID"
                                    ? "未生效"
                                    : requireCertificateBinding ||
                                        (verifyInboundSignature &&
                                          pkmSignaturePolicy === "ENFORCE")
                                      ? "未绑定"
                                      : "未绑定（兼容放行）"}
                            </span>
                          </div>
                          <span className="pkm-readiness-item-sub">
                            {selectedDialogCertValidity === "VALID" ? (
                              selectedDialogLocalCertMatches ? (
                                <>
                                  本机私钥与生效证书匹配，可直接裸签通过
                                </>
                              ) : !verifyInboundSignature ? (
                                <>
                                  当前入站验签已关闭，即使使用外部证书也可跳过裸签校验直接通过
                                </>
                              ) : (
                                <>
                                  当前证书非本机签发，裸签会验签失败；可先去{" "}
                                  <a
                                    href={`#public-control?channel=${encodeURIComponent(
                                      pkmChannelCode,
                                    )}`}
                                    onClick={() => setPkmDialogMode(null)}
                                  >
                                    公共控制页代发 CCM.013 CC00 →
                                  </a>
                                </>
                              )
                            ) : selectedDialogCertValidity === "EXPIRED" ||
                              selectedDialogCertValidity === "NOT_YET_VALID" ? (
                              <>
                                当前绑定证书
                                {selectedDialogCertValidity === "EXPIRED"
                                  ? "已过有效期"
                                  : "尚未生效"}
                                ，{requireCertificateBinding || verifyInboundSignature ? "将被拒绝" : "当前门禁与验签已关闭，可暂放行"}；请先去{" "}
                                <a
                                  href={`#public-control?channel=${encodeURIComponent(
                                    pkmChannelCode,
                                  )}`}
                                  onClick={() => setPkmDialogMode(null)}
                                >
                                  公共控制页代发 CCM.013 CC00 换证 →
                                </a>
                              </>
                            ) : (
                              <>
                                {!requireCertificateBinding &&
                                (!verifyInboundSignature ||
                                  pkmSignaturePolicy === "ALLOW_UNBOUND")
                                  ? !verifyInboundSignature
                                    ? "证书门禁与入站验签均已关闭，可直接放行；如需绑证可去 "
                                    : "证书门禁未开且验签为 ALLOW_UNBOUND，可兼容放行；如需绑证可去 "
                                  : "尚未绑定证书；可先去 "}
                                <a
                                  href={`#public-control?channel=${encodeURIComponent(
                                    pkmChannelCode,
                                  )}`}
                                  onClick={() => setPkmDialogMode(null)}
                                >
                                  公共控制页代发 CCM.013 →
                                </a>
                              </>
                            )}
                          </span>
                        </div>

                        <div className="pkm-readiness-item">
                          <div className="pkm-readiness-item-head">
                            <span className="pkm-readiness-item-label">
                              ② CCM.005 会话 / 故障
                            </span>
                            <span
                              className={`pill ${
                                selectedDialogFaulted
                                  ? "status-rejected"
                                  : selectedDialogLoggedIn
                                    ? "status-completed"
                                    : selectedDialogTarget?.sessionStatus ===
                                        "FORCED_OUT"
                                      ? "status-rejected"
                                      : "status-pending"
                              }`}
                            >
                              {selectedDialogFaulted
                                ? "故障 (FA00)"
                                : SESSION_STATUS_LABELS[
                                    selectedDialogTarget?.sessionStatus
                                  ] ?? "未登录"}
                            </span>
                          </div>
                          <span className="pkm-readiness-item-sub">
                            {selectedDialogFaulted ? (
                              <>
                                会话：
                                {SESSION_STATUS_LABELS[
                                  selectedDialogTarget?.sessionStatus
                                ] ?? "未登录"}
                                ；通道已被 CCM.014 标为故障，请先去{" "}
                                <a
                                  href={`#public-control?channel=${encodeURIComponent(
                                    pkmChannelCode,
                                  )}`}
                                  onClick={() => setPkmDialogMode(null)}
                                >
                                  公共控制页下发 FA01 恢复 →
                                </a>
                              </>
                            ) : selectedDialogLoggedIn ? (
                              "渠道会话已登录，可通过登录门禁"
                            ) : (
                              <>
                                {requireLogin
                                  ? "登录门禁已开，需先去 "
                                  : "当前登录门禁未开；如需登录可去 "}
                                <a
                                  href={`#subjects?channel=${encodeURIComponent(
                                    pkmChannelCode,
                                  )}`}
                                  onClick={() => setPkmDialogMode(null)}
                                >
                                  业务主体页发起 CCM.005 登录 →
                                </a>
                              </>
                            )}
                          </span>
                        </div>

                        <div className="pkm-readiness-item">
                          <div className="pkm-readiness-item-head">
                            <span className="pkm-readiness-item-label">
                              ③ PKM.001 交付
                            </span>
                            <span
                              className={`pill ${
                                !selectedDialogHasDelivery
                                  ? "status-neutral"
                                  : selectedDialogDeliveryOutdated
                                    ? "status-pending"
                                    : "status-completed"
                              }`}
                            >
                              {!selectedDialogHasDelivery
                                ? "未申请"
                                : selectedDialogDeliveryOutdated
                                  ? `旧版 v${selectedDialogSummary.activeDelivery.keyVersion} · 待更新`
                                  : `已交付 v${selectedDialogSummary.activeDelivery.keyVersion}`}
                            </span>
                          </div>
                          <span className="pkm-readiness-item-sub">
                            {!selectedDialogHasDelivery
                              ? "PKM.003 前须先完成 PKM.001 申请"
                              : selectedDialogDeliveryOutdated
                                ? "系统公钥已轮换，当前交付为历史版本；可重发 PKM.001 或由票交所补发 PKM.004"
                                : "已获取当前最新票据业务系统加密公钥"}
                          </span>
                        </div>

                        <div className="pkm-readiness-item">
                          <div className="pkm-readiness-item-head">
                            <span className="pkm-readiness-item-label">
                              ④ PKM.003 公钥
                            </span>
                            <span
                              className={`pill ${
                                selectedDialogHasChannelKey
                                  ? "status-completed"
                                  : "status-neutral"
                              }`}
                            >
                              {selectedDialogHasChannelKey
                                ? `已登记 v${selectedDialogSummary.activeChannelKey.keyVersion}`
                                : "未登记"}
                            </span>
                          </div>
                          <span className="pkm-readiness-item-sub">
                            {selectedDialogHasChannelKey
                              ? `当前公钥 ${shortValue(
                                  selectedDialogSummary.activeChannelKey
                                    .keyValue,
                                  10,
                                  6,
                                )}，再次上送新公钥可轮换升级`
                              : "完成后该渠道即可通过 PKM 门禁办理业务"}
                          </span>
                        </div>
                      </div>
                    )}

                    {pkmBlockingWarnings.length > 0 && (
                      <div className="dialog-warning" role="alert">
                        {pkmBlockingWarnings.length === 1 ? (
                          <span>{pkmBlockingWarnings[0]}</span>
                        ) : (
                          <>
                            <strong>
                              当前存在 {pkmBlockingWarnings.length}{" "}
                              项前置阻塞（仍允许提交以验证票交所真实拒绝回执）：
                            </strong>
                            <ul className="pkm-warning-list">
                              {pkmBlockingWarnings.map((item, idx) => (
                                <li key={idx}>{item}</li>
                              ))}
                            </ul>
                          </>
                        )}
                      </div>
                    )}

                    {pkmChannelCode &&
                      pkmDialogMode === PKM_MODE_ONE_STEP &&
                      selectedDialogHasDelivery && (
                        <div className="form-info-banner pkm-dialog-inline-note">
                          <span>
                            提示：渠道 {pkmChannelCode} 已完成 PKM.001 系统公钥交付（v
                            {selectedDialogSummary.activeDelivery.keyVersion}），一键办理仍会重发一次 PKM.001（幂等刷新交付时间）后再发送 PKM.003；若仅需登记或轮换渠道公钥，可直接切换上方「PKM.003 登记渠道公钥」。
                          </span>
                        </div>
                      )}
                  </section>

                  {(pkmDialogMode === PKM_MODE_003 ||
                    pkmDialogMode === PKM_MODE_ONE_STEP) && (
                    <section className="form-section is-white">
                      <div className="form-section-head">
                        <div className="form-section-heading">
                          <span className="form-section-num">2</span>
                          <span className="form-section-title">
                            渠道加密公钥（MbrPk）
                          </span>
                        </div>
                        <span className="form-section-note">
                          标准 DER HEX：X.509 SPKI（182 位）或 ASN.1 BIT STRING（136 位）
                        </span>
                      </div>

                      <div
                        className="certificate-scope-group"
                        role="radiogroup"
                        aria-label="渠道加密公钥来源"
                      >
                        <label
                          className={`certificate-scope-option${
                            pkmKeyMode === "AUTO" ? " is-selected" : ""
                          }`}
                        >
                          <input
                            type="radio"
                            name="pkmKeyMode"
                            value="AUTO"
                            disabled={pkmSubmitting}
                            checked={pkmKeyMode === "AUTO"}
                            onChange={() => {
                              setPkmKeyMode("AUTO");
                              setPkmFormError("");
                              setPkmResult(null);
                              setShowGeneratedPrivKey(false);
                            }}
                          />
                          <strong>自动生成 SM2 密钥对（推荐）</strong>
                          <small>
                            服务端实时生成真实 SM2 密钥对并取标准 X.509 DER HEX 写入 MbrPk
                          </small>
                        </label>
                        <label
                          className={`certificate-scope-option${
                            pkmKeyMode === "CUSTOM" ? " is-selected" : ""
                          }`}
                        >
                          <input
                            type="radio"
                            name="pkmKeyMode"
                            value="CUSTOM"
                            disabled={pkmSubmitting}
                            checked={pkmKeyMode === "CUSTOM"}
                            onChange={() => {
                              setPkmKeyMode("CUSTOM");
                              setPkmFormError("");
                              setPkmResult(null);
                              setShowGeneratedPrivKey(false);
                            }}
                          />
                          <strong>手动输入渠道公钥（HEX）</strong>
                          <small>
                            粘贴渠道自备的 SM2 加密公钥 HEX，或输入合法字符集异常值验证入站拒绝
                          </small>
                        </label>
                      </div>

                      {pkmKeyMode === "CUSTOM" && (
                        <div className="dialog-field">
                          <div className="pkm-key-field-head">
                            <label htmlFor="security-pkm-custom-key">
                              渠道加密公钥（MbrPk，1—512 位） *
                            </label>
                            <div className="pkm-key-field-tools">
                              {customKeyInspection.hasWhitespace && (
                                <button
                                  type="button"
                                  className="link-button"
                                  disabled={pkmSubmitting}
                                  onClick={() => {
                                    setPkmCustomKey(
                                      customKeyInspection.compacted.slice(0, 512),
                                    );
                                    setPkmFormError("");
                                    setPkmResult(null);
                                  }}
                                >
                                  去除空格与换行
                                </button>
                              )}
                              <span className="mono pkm-key-counter">
                                {customKeyInspection.length}/512 字符
                              </span>
                            </div>
                          </div>
                          <textarea
                            id="security-pkm-custom-key"
                            className="mono pkm-key-textarea"
                            disabled={pkmSubmitting}
                            value={pkmCustomKey}
                            maxLength={512}
                            placeholder="例如 3059301306072A8648CE3D020106082A811CCF5501822D03420004...（182 位 X.509 SPKI 或 136 位 03420004...）"
                            onChange={(event) => {
                              setPkmCustomKey(event.target.value);
                              if (pkmFormError) setPkmFormError("");
                              if (pkmResult) setPkmResult(null);
                            }}
                          />
                          {customKeyInspection.summary && (
                            <p
                              className={`pkm-key-hint is-${customKeyInspection.tone}`}
                            >
                              {customKeyInspection.summary}
                            </p>
                          )}
                          {customKeyInspection.isSameAsActive && (
                            <p className="pkm-key-hint is-info">
                              与该渠道当前生效公钥（v
                              {customKeyInspection.activeVersion}）一致，提交将按幂等处理、不递增版本号。
                            </p>
                          )}
                        </div>
                      )}
                    </section>
                  )}

                  {pkmFormError && (
                    <p className="error-text" role="alert">
                      {pkmFormError}
                    </p>
                  )}

                  {pkmResult &&
                    (pkmResult.mode === PKM_MODE_ONE_STEP ? (
                      <div
                        className={`certificate-result ${
                          pkmResult.data.completed ? "is-success" : "is-failure"
                        }`}
                      >
                        <div className="certificate-result-head">
                          <strong>
                            {pkmResult.data.completed
                              ? "一键 PKM 登记已完成（渠道可通过 PKM 门禁）"
                              : "一键 PKM 登记未全部通过"}
                          </strong>
                          <StatusPill
                            value={
                              pkmResult.data.completed
                                ? "COMPLETED"
                                : "REJECTED"
                            }
                            labels={STATUS_LABELS}
                          />
                        </div>
                        <p className="security-diagnosis-text">
                          {pkmResult.data.summaryMessage}
                        </p>
                        <div className="pkm-step-list">
                          {renderPkmSingleResult(pkmResult.data.pkm001Result, {
                            compact: true,
                            stepTitle: "第 1 步 · PKM.001 系统加密公钥申请",
                          })}
                          {pkmResult.data.pkm003Result ? (
                            renderPkmSingleResult(pkmResult.data.pkm003Result, {
                              compact: true,
                              stepTitle: "第 2 步 · PKM.003 渠道加密公钥登记",
                            })
                          ) : (
                            <div className="pkm-step-card">
                              <span className="security-empty-inline">
                                第 2 步 · PKM.003 渠道加密公钥登记：因第 1 步未通过，未继续发送。
                              </span>
                            </div>
                          )}
                        </div>
                      </div>
                    ) : (
                      renderPkmSingleResult(pkmResult.data)
                    ))}
                </div>

                <div className="form-dialog-footer">
                  <span className="form-dialog-footer-hint">
                    {pkmDialogMode === PKM_MODE_001
                      ? "使用所选渠道本机 SM2 证书生成 PtcptSgntr 裸签上送"
                      : pkmDialogMode === PKM_MODE_003 &&
                          pkmChannelCode &&
                          !selectedDialogHasDelivery
                        ? "未完成 PKM.001 前置申请，仍可提交以触发票交所 CIM.001 拒绝回执"
                        : pkmKeyMode === "AUTO"
                          ? "自动生成 SM2 加密公钥并以渠道本机证书裸签上送"
                          : "携带自定义 MbrPk 并以渠道本机证书裸签上送"}
                  </span>
                  <div className="form-dialog-footer-actions">
                    <button
                      type="button"
                      className="ghost"
                      onClick={closePkmDialog}
                      disabled={pkmSubmitting}
                    >
                      {pkmResult ? "关闭" : "取消"}
                    </button>
                    <button
                      type="submit"
                      disabled={pkmSubmitting || !pkmChannelCode}
                    >
                      {pkmSubmitting ? "正在上送…" : pkmDialogMeta.submitLabel}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}

      {/* 票交所发起 PKM.004 系统密钥更新广播 / 点对点补发弹窗 */}
      {pkm004DialogOpen &&
        createPortal(
          <div
            className="dialog-layer"
            role="presentation"
            onMouseDown={(event) => {
              if (event.target === event.currentTarget) closePkm004Dialog();
            }}
          >
            <div
              className="dialog-card form-dialog-card pkm-action-dialog"
              role="dialog"
              aria-modal="true"
              aria-labelledby="security-pkm004-dialog-title"
            >
              <div className="form-dialog-header">
                <div className="form-dialog-header-main">
                  <span className="form-dialog-eyebrow">
                    PKM.004.001 · 票交所下行
                  </span>
                  <h2 id="security-pkm004-dialog-title">
                    发起 PKM.004 票据业务系统密钥更新
                  </h2>
                  <p>
                    按《安全控制分册》V1.4 口径轮换票据业务系统 SM2 加密密钥对并归档旧密钥，使用与 CCM.013 同源的票交所证书生成 CdesSgntr 裸签，按 down XSD 强校验后向全市场广播（999999）或向单渠道点对点补发。
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost form-dialog-close"
                  onClick={closePkm004Dialog}
                  disabled={pkm004Submitting}
                >
                  关闭
                </button>
              </div>

              <form className="form-dialog-form" onSubmit={submitPkm004Action}>
                <div className="form-dialog-body">
                  <div className="form-info-banner">
                    <span>
                      PKM.004.001 明文传输并携带 CdesSgntr 裸签；全市场广播（999999）默认轮换生成新密钥并归档旧密钥，单渠道点对点补发默认沿用当前系统加密公钥（模拟新旧密钥共存期补发场景）。
                    </span>
                  </div>

                  <div className="pkm-protocol-strip" aria-label="PKM.004 公共协议要素">
                    <span>
                      路由：
                      <strong className="mono">
                        000000 →{" "}
                        {pkm004Scope === PKM004_SCOPE_BROADCAST
                          ? "999999"
                          : pkm004TargetChannel || "------"}
                      </strong>
                    </span>
                    <span>
                      营业日：
                      <strong className="mono">{businessDate || "-"}</strong>
                    </span>
                    <span>
                      加密：<strong className="mono">EncryptFlag=N（明文）</strong>
                    </span>
                    <span>
                      时段：<strong className="mono">00/01 全天 · 不对账</strong>
                    </span>
                  </div>

                  <section className="form-section">
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className="form-section-num is-primary">1</span>
                        <span className="form-section-title">
                          选择下发范围与接收渠道
                        </span>
                      </div>
                      <span className="form-section-note">
                        支持 999999 广播与单渠道点对点补发
                      </span>
                    </div>

                    <div
                      className="certificate-scope-group"
                      role="radiogroup"
                      aria-label="PKM.004 下发范围"
                    >
                      <label
                        className={`certificate-scope-option${
                          pkm004Scope === PKM004_SCOPE_BROADCAST
                            ? " is-selected"
                            : ""
                        }`}
                      >
                        <input
                          type="radio"
                          name="pkm004Scope"
                          value={PKM004_SCOPE_BROADCAST}
                          disabled={pkm004Submitting}
                          checked={pkm004Scope === PKM004_SCOPE_BROADCAST}
                          onChange={() =>
                            handlePkm004ScopeChange(PKM004_SCOPE_BROADCAST)
                          }
                        />
                        <strong>全市场广播（999999）</strong>
                        <small>
                          报文头接收方固定 999999，按去重外部回调地址扇出下行任务，并同步刷新已交付渠道记录
                        </small>
                      </label>
                      <label
                        className={`certificate-scope-option${
                          pkm004Scope === PKM004_SCOPE_SINGLE
                            ? " is-selected"
                            : ""
                        }`}
                      >
                        <input
                          type="radio"
                          name="pkm004Scope"
                          value={PKM004_SCOPE_SINGLE}
                          disabled={pkm004Submitting}
                          checked={pkm004Scope === PKM004_SCOPE_SINGLE}
                          onChange={() =>
                            handlePkm004ScopeChange(PKM004_SCOPE_SINGLE)
                          }
                        />
                        <strong>点对点补发（单个渠道）</strong>
                        <small>
                          向指定 6 位直连渠道单独下发 PKM.004.001，适用于错过广播或更新失败后的共存期补发
                        </small>
                      </label>
                    </div>

                    {pkm004Scope === PKM004_SCOPE_BROADCAST && (
                      <>
                        <div className="pkm-broadcast-summary">
                          <span>
                            已交付渠道台账：<strong>{deliveredChannelCount}</strong> 个
                          </span>
                          <span>
                            外部直连渠道：
                            <strong>{downlinkStatus?.externalChannelCount ?? 0}</strong> 个
                            {downlinkStatus
                              ? `（预计扇出 ${downlinkStatus.broadcastOutboxCount ?? 0} 条去重下行任务）`
                              : ""}
                          </span>
                          <span>
                            内部渠道：
                            <strong>{downlinkStatus?.internalChannelCount ?? 0}</strong> 个
                          </span>
                        </div>
                        {missingExternalChannels.length > 0 && (
                          <div className="dialog-warning" role="alert">
                            回调地址预检：外部直连渠道{" "}
                            <span className="mono">
                              {missingExternalChannels.join("、")}
                            </span>{" "}
                            未配置专属下行回调地址且未设置全局默认地址，直接广播将被服务端拒绝；请先前往{" "}
                            <a
                              href="#downlinks"
                              onClick={() => setPkm004DialogOpen(false)}
                            >
                              下行任务页配置回调地址 →
                            </a>
                          </div>
                        )}
                      </>
                    )}

                    {pkm004Scope === PKM004_SCOPE_SINGLE && (
                      <>
                        {deliveredChannelCount === 0 && !pkm004TargetChannel && (
                          <div className="form-info-banner pkm-dialog-inline-note">
                            <span>
                              当前尚无已完成 PKM.001 系统加密公钥申请的渠道；按票交所规范，点对点补发 PKM.004 仅面向已申请系统公钥的渠道，请先完成 PKM.001。
                            </span>
                          </div>
                        )}
                        <FilterCombobox
                          id="security-pkm004-channel"
                          label="接收渠道 *"
                          variant="dialog"
                          disabled={pkm004Submitting}
                          includeEmpty={deliveredChannelCount === 0}
                          emptyLabel="暂无已交付渠道（可展开查看全部）"
                          value={pkm004TargetChannel}
                          onChange={(nextValue) => {
                            setPkm004TargetChannel(nextValue);
                            setPkm004Error("");
                            setPkm004Result(null);
                          }}
                          options={pkm004ChannelOptions}
                          hint={
                            selectedPkm004Target
                              ? selectedPkm004Target.internal
                                ? "内部虚拟渠道：仅本机留痕并更新该渠道系统公钥记录，不创建 HTTP 下行任务。"
                                : "外部直连渠道：生成 PKM.004.001 并登记 PENDING 下行任务推送至该渠道回调地址。"
                              : "已按「旧版待更新 → 已交付最新 → 未申请 PKM.001」排序展示渠道。"
                          }
                        />
                        {selectedPkm004Target && !selectedPkm004HasDelivery && (
                          <div className="error-text" role="alert">
                            该渠道尚未通过 PKM.001 完成系统加密公钥申请，按票交所规范不能直接发起 PKM.004 点对点补发，请先完成 PKM.001。
                          </div>
                        )}
                        {selectedPkm004Target && selectedPkm004HasDelivery && (
                          <div className="pkm-readiness-item pkm-dialog-inline-note">
                            <div className="pkm-readiness-item-head">
                              <span className="pkm-readiness-item-label">
                                目标渠道当前系统公钥交付状态
                              </span>
                              <span
                                className={`pill ${
                                  selectedPkm004DeliveryOutdated
                                    ? "status-pending"
                                    : "status-completed"
                                }`}
                              >
                                {selectedPkm004DeliveryOutdated
                                  ? `旧版 v${selectedPkm004Summary.activeDelivery.keyVersion} · 待补发更新`
                                  : `当前最新 v${selectedPkm004Summary.activeDelivery.keyVersion}`}
                              </span>
                            </div>
                            <span className="pkm-readiness-item-sub mono">
                              持有公钥：
                              {shortValue(
                                selectedPkm004Summary.activeDelivery.keyValue,
                                18,
                                10,
                              )}
                              {selectedPkm004DeliveryOutdated
                                ? "（与当前生效系统公钥不一致）"
                                : "（与当前生效系统公钥一致）"}
                            </span>
                          </div>
                        )}
                        {selectedPkm004Target &&
                          selectedPkm004HasDelivery &&
                          !selectedPkm004EndpointConfigured && (
                            <div className="dialog-warning" role="alert">
                              回调地址预检：外部直连渠道{" "}
                              <span className="mono">
                                {selectedPkm004Target.channelCode}
                              </span>{" "}
                              未配置专属回调地址且未设置全局默认回调地址，提交将被服务端拒绝；请先前往{" "}
                              <a
                                href="#downlinks"
                                onClick={() => setPkm004DialogOpen(false)}
                              >
                                下行任务页配置回调地址 →
                              </a>
                            </div>
                          )}
                        {selectedPkm004Target &&
                          selectedPkm004HasDelivery &&
                          (selectedPkm004Faulted || !selectedPkm004LoggedIn) && (
                            <div className="form-info-banner pkm-dialog-inline-note">
                              <span>
                                状态提示：渠道 {selectedPkm004Target.channelCode} 当前
                                {selectedPkm004Faulted ? "处于故障状态（FA00）" : ""}
                                {selectedPkm004Faulted && !selectedPkm004LoggedIn
                                  ? "且"
                                  : ""}
                                {!selectedPkm004LoggedIn
                                  ? `会话为${
                                      SESSION_STATUS_LABELS[
                                        selectedPkm004Target.sessionStatus
                                      ] ?? "未登录"
                                    }`
                                  : ""}
                                ；按《公共控制分册》规范，渠道退出或故障期间的下行报文应暂存待恢复后补发，本模拟器未实现暂存队列将直接推送下行任务，联调时请确认对端回调服务可正常接收（注：《附录1》中的 00/01 指票交所营业/日终阶段全天可发）。
                              </span>
                            </div>
                          )}
                      </>
                    )}
                  </section>

                  <section className="form-section is-white">
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className="form-section-num">2</span>
                        <span className="form-section-title">
                          系统加密密钥处理方式（PukCpeEnc）
                        </span>
                      </div>
                      <span className="form-section-note">
                        标准 X.509 SPKI DER HEX（SM2 sm2p256v1）
                      </span>
                    </div>

                    {currentSystemEncryptionKey?.publicKey && (
                      <div className="security-key-box security-dialog-key-preview">
                        <div className="security-key-box-main">
                          <div className="security-key-box-label">
                            当前生效系统加密公钥（
                            {currentSystemEncryptionKey.publicKey.length} 字符）
                          </div>
                          <div
                            className="mono security-key-value"
                            title={currentSystemEncryptionKey.publicKey}
                          >
                            {shortValue(
                              currentSystemEncryptionKey.publicKey,
                              24,
                              12,
                            )}
                          </div>
                        </div>
                        <button
                          type="button"
                          className="ghost"
                          onClick={() =>
                            handleCopyKey(
                              currentSystemEncryptionKey.publicKey,
                              "pkm004-cur-pub",
                            )
                          }
                        >
                          {copiedId === "pkm004-cur-pub"
                            ? "✓ 已复制"
                            : "复制当前公钥"}
                        </button>
                      </div>
                    )}

                    <div
                      className="certificate-scope-group"
                      role="radiogroup"
                      aria-label="系统加密密钥轮换策略"
                    >
                      <label
                        className={`certificate-scope-option${
                          pkm004RotateKey ? " is-selected" : ""
                        }`}
                      >
                        <input
                          type="radio"
                          name="pkm004RotateKey"
                          value="ROTATE"
                          disabled={pkm004Submitting}
                          checked={pkm004RotateKey}
                          onChange={() => {
                            setPkm004RotateKey(true);
                            setPkm004Error("");
                            setPkm004Result(null);
                          }}
                        />
                        <strong>生成新加密密钥并归档旧密钥</strong>
                        <small>
                          新建 SM2 加密密钥对并替换当前生效密钥，旧密钥归档保留至共存区，随 PKM.004 下发新公钥
                        </small>
                      </label>
                      <label
                        className={`certificate-scope-option${
                          !pkm004RotateKey ? " is-selected" : ""
                        }`}
                      >
                        <input
                          type="radio"
                          name="pkm004RotateKey"
                          value="KEEP"
                          disabled={pkm004Submitting}
                          checked={!pkm004RotateKey}
                          onChange={() => {
                            setPkm004RotateKey(false);
                            setPkm004Error("");
                            setPkm004Result(null);
                          }}
                        />
                        <strong>沿用当前系统加密公钥下发</strong>
                        <small>
                          不重新生成密钥对，直接以当前生效系统加密公钥组装 PKM.004.001 补发给目标渠道
                        </small>
                      </label>
                    </div>
                    {pkm004Scope === PKM004_SCOPE_SINGLE && pkm004RotateKey && (
                      <p className="dialog-warning" role="alert">
                        风险提示：当前为「点对点补发（单个渠道）」模式，选择“生成新加密密钥并归档旧密钥”会轮换全市场共用的系统加密密钥，但本次仅向单个渠道下发，其他已交付渠道将停留在旧版公钥。按《安全控制分册》§4.3，密钥轮换建议使用「全市场广播（999999）」，单渠道补发建议选「沿用当前系统加密公钥下发」。
                      </p>
                    )}
                  </section>

                  {pkm004Error && (
                    <p className="error-text" role="alert">
                      {pkm004Error}
                    </p>
                  )}

                  {pkm004Result && (
                    <div className="certificate-result is-success">
                      <div className="certificate-result-head">
                        <strong>
                          {pkm004Result.rotatedKey
                            ? "已完成系统加密密钥轮换并下发 PKM.004.001"
                            : "已生成并下发 PKM.004.001 密钥更新报文"}
                        </strong>
                        <StatusPill
                          value={pkm004Result.status}
                          labels={STATUS_LABELS}
                        />
                      </div>
                      <dl className="certificate-meta">
                        <dt>下发方式</dt>
                        <dd>
                          {PKM004_DELIVERY_LABELS[pkm004Result.deliveryMode] ??
                            pkm004Result.deliveryMode}{" "}
                          · 接收方{" "}
                          <span className="mono">
                            {pkm004Result.targetChannelCode}
                          </span>
                        </dd>
                        <dt>密钥处理</dt>
                        <dd>
                          {pkm004Result.rotatedKey
                            ? "已轮换生成新密钥并归档旧密钥"
                            : "沿用当前系统加密公钥"}
                        </dd>
                        <dt>下发公钥 (PukCpeEnc)</dt>
                        <dd className="pkm-inline-key">
                          <span className="mono" title={pkm004Result.publicKey}>
                            {shortValue(pkm004Result.publicKey, 18, 10)}
                          </span>
                          <button
                            type="button"
                            className="link-button"
                            onClick={() =>
                              handleCopyKey(
                                pkm004Result.publicKey,
                                "pkm004-res-pub",
                              )
                            }
                          >
                            {copiedId === "pkm004-res-pub"
                              ? "✓ 已复制"
                              : "复制公钥"}
                          </button>
                        </dd>
                        {pkm004Result.previousPublicKey && (
                          <>
                            <dt>已归档旧公钥</dt>
                            <dd className="pkm-inline-key">
                              <span
                                className="mono"
                                title={pkm004Result.previousPublicKey}
                              >
                                {shortValue(
                                  pkm004Result.previousPublicKey,
                                  18,
                                  10,
                                )}
                              </span>
                              <button
                                type="button"
                                className="link-button"
                                onClick={() =>
                                  handleCopyKey(
                                    pkm004Result.previousPublicKey,
                                    "pkm004-res-prev",
                                  )
                                }
                              >
                                {copiedId === "pkm004-res-prev"
                                  ? "✓ 已复制"
                                  : "复制旧公钥"}
                              </button>
                            </dd>
                          </>
                        )}
                        <dt>签名审计</dt>
                        <dd className="mono">
                          {pkm004Result.signatureResult || "SIGNED_SM2"} · 证书指纹{" "}
                          {shortValue(
                            pkm004Result.exchangeCertificateFingerprint,
                            10,
                            8,
                          )}
                        </dd>
                        <dt>下行任务</dt>
                        <dd className="mono">
                          {pkm004Result.outboxIds?.length > 0
                            ? `${pkm004Result.sendStatus} · 共 ${pkm004Result.outboxIds.length} 条（#${pkm004Result.outboxIds.join(", #")}）`
                            : "内部渠道无需 HTTP 下行"}
                        </dd>
                        <dt>同步渠道台账</dt>
                        <dd>
                          {pkm004Result.updatedChannelCount > 0
                            ? `已更新 ${pkm004Result.updatedChannelCount} 个渠道（${pkm004Result.updatedChannelCodes.join("、")}）`
                            : "当前暂无已交付渠道需要同步"}
                        </dd>
                        <dt>结果说明</dt>
                        <dd>{pkm004Result.resultMessage}</dd>
                      </dl>
                      <div className="toolbar certificate-result-actions">
                        <button
                          type="button"
                          className="ghost"
                          disabled={!pkm004Result.messageInstanceId}
                          onClick={() =>
                            openMessageFromDialog(
                              pkm004Result.messageInstanceId,
                            )
                          }
                        >
                          查看 PKM.004.001 报文
                        </button>
                      </div>
                    </div>
                  )}
                </div>

                <div className="form-dialog-footer">
                  <span className="form-dialog-footer-hint">
                    {pkm004Scope === PKM004_SCOPE_BROADCAST
                      ? pkm004RotateKey
                        ? "轮换系统加密密钥并以票交所证书 CdesSgntr 裸签向 999999 广播"
                        : "沿用当前系统加密公钥并以票交所证书 CdesSgntr 裸签向 999999 广播"
                      : pkm004RotateKey
                        ? "轮换系统加密密钥并向所选渠道点对点下发 PKM.004.001"
                        : "沿用当前系统加密公钥并向所选渠道点对点补发 PKM.004.001"}
                  </span>
                  <div className="form-dialog-footer-actions">
                    <button
                      type="button"
                      className="ghost"
                      onClick={closePkm004Dialog}
                      disabled={pkm004Submitting}
                    >
                      {pkm004Result ? "关闭" : "取消"}
                    </button>
                    <button
                      type="submit"
                      disabled={
                        pkm004Submitting ||
                        (pkm004Scope === PKM004_SCOPE_SINGLE &&
                          (!pkm004TargetChannel || !selectedPkm004HasDelivery))
                      }
                    >
                      {pkm004Submitting
                        ? "正在下发…"
                        : pkm004Scope === PKM004_SCOPE_BROADCAST
                          ? pkm004RotateKey
                            ? "轮换密钥并广播 PKM.004"
                            : "广播当前公钥 PKM.004"
                          : pkm004RotateKey
                            ? "轮换密钥并点对点下发"
                            : "点对点补发 PKM.004"}
                    </button>
                  </div>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}
      <CryptoSignatureXRayModal
        open={Boolean(xrayTarget)}
        onClose={() => setXrayTarget(null)}
        title={xrayTarget?.title || "国密 SM2 公钥 X 光解剖台"}
        subtitle={xrayTarget?.subtitle || ""}
        rawValue={xrayTarget?.rawValue || ""}
        tagName={xrayTarget?.tagName || ""}
      />
    </section>
  );
}
