import { useCallback, useEffect, useRef, useState } from "react";
import { EMPTY_TRADE_INFO_FILTERS } from "../constants/filters";
import { unlockAchievement } from "../utils/achievements";
import { startGuardedPoll } from "../utils/polling";
import { probeDomainChanged } from "../utils/watermark";
import {
  appendQueryFilter,
  filtersEqual,
  loadFailure,
  useLoadFeedback,
} from "./useLoadFeedback";

/**
 * 贸易背景信息（CIM.031）领域 Hook（列表、筛选、详情与受保护轮询）。
 */
export function useTradeInfoDomain({
  activePage,
  autoRefresh,
  tradeValidationMode = "OFF",
  showNotice,
  reportLoadError,
  clearLoadError,
}) {
  const [tradeInfos, setTradeInfos] = useState([]);
  const [tradeInfoTotal, setTradeInfoTotal] = useState(0);
  const [tradeInfoPage, setTradeInfoPage] = useState(0);
  const [tradeInfoPageSize, setTradeInfoPageSize] = useState(20);
  const [tradeInfoFilters, setTradeInfoFilters] = useState(
    EMPTY_TRADE_INFO_FILTERS,
  );
  const [appliedTradeInfoFilters, setAppliedTradeInfoFilters] = useState(
    EMPTY_TRADE_INFO_FILTERS,
  );
  const [tradeInfoSummary, setTradeInfoSummary] = useState({});
  const [tradeInfoDetail, setTradeInfoDetail] = useState(null);
  const [tradeInfoDetailLoading, setTradeInfoDetailLoading] = useState(false);
  const listRequestId = useRef(0);
  const detailRequestId = useRef(0);

  useEffect(() => {
    if (filtersEqual(tradeInfoFilters, appliedTradeInfoFilters)) return undefined;
    const timer = window.setTimeout(() => {
      setAppliedTradeInfoFilters(tradeInfoFilters);
      setTradeInfoPage(0);
    }, 240);
    return () => window.clearTimeout(timer);
  }, [tradeInfoFilters, appliedTradeInfoFilters]);

  const updateTradeInfoFilter = useCallback((name, value) => {
    setTradeInfoFilters((current) => ({ ...current, [name]: value }));
    setTradeInfoPage(0);
  }, []);

  const applyTradeInfoQuickFilter = useCallback((patch) => {
    setTradeInfoFilters((current) => {
      const next = { ...current, ...patch };
      setAppliedTradeInfoFilters(next);
      return next;
    });
    setTradeInfoPage(0);
  }, []);

  const resetTradeInfoFilters = useCallback(() => {
    const empty = { ...EMPTY_TRADE_INFO_FILTERS };
    setTradeInfoFilters(empty);
    setAppliedTradeInfoFilters(empty);
    setTradeInfoPage(0);
  }, []);

  const loadTradeInfosRaw = useCallback(
    async (signal) => {
      const requestId = ++listRequestId.current;
      const params = new URLSearchParams({
        page: String(tradeInfoPage),
        size: String(tradeInfoPageSize),
      });
      for (const [name, value] of Object.entries(appliedTradeInfoFilters)) {
        appendQueryFilter(params, name, value);
      }
      const response = await fetch(`/api/trade-info/page?${params.toString()}`, {
        signal,
      });
      if (requestId !== listRequestId.current) return;
      if (!response.ok) {
        throw loadFailure("/api/trade-info/page", response.status);
      }
      const page = await response.json();
      if (requestId !== listRequestId.current) return;
      const total = Number(page.total) || 0;
      setTradeInfos(Array.isArray(page.items) ? page.items : []);
      setTradeInfoTotal(total);
      setTradeInfoSummary(page.summary ?? {});
      const lastPage = Math.max(0, Math.ceil(total / tradeInfoPageSize) - 1);
      if (tradeInfoPage > lastPage) setTradeInfoPage(lastPage);
    },
    [appliedTradeInfoFilters, tradeInfoPage, tradeInfoPageSize],
  );

  const loadTradeInfos = useLoadFeedback(
    loadTradeInfosRaw,
    "/api/trade-info/page",
    reportLoadError,
    clearLoadError,
    "trade-info",
  );

  const loadTradeInfoDetail = useCallback(
    async (id, { silent = false } = {}) => {
      const requestId = ++detailRequestId.current;
      if (!silent) setTradeInfoDetailLoading(true);
      try {
        const response = await fetch(`/api/trade-info/${id}`);
        if (requestId !== detailRequestId.current) return;
        if (!response.ok) {
          if (!silent) showNotice("贸易信息详情加载失败");
          return;
        }
        const data = await response.json();
        if (requestId !== detailRequestId.current) return;
        setTradeInfoDetail(data);
        if (
          !silent &&
          data &&
          ["BASIC", "STRICT"].includes(String(tradeValidationMode ?? "").toUpperCase())
        ) {
          unlockAchievement("trade-compliance", {
            context: `校验模式 ${String(tradeValidationMode).toUpperCase()} · 核验贸易登记 #${id}`,
          });
        }
      } catch {
        if (requestId === detailRequestId.current && !silent) {
          showNotice("贸易信息详情加载失败，请检查网络连接");
        }
      } finally {
        if (requestId === detailRequestId.current && !silent) {
          setTradeInfoDetailLoading(false);
        }
      }
    },
    [showNotice, tradeValidationMode],
  );

  const closeTradeInfoDetail = useCallback(() => {
    detailRequestId.current += 1;
    setTradeInfoDetailLoading(false);
    setTradeInfoDetail(null);
  }, []);

  const activeTradeInfoId = tradeInfoDetail?.record?.id ?? null;
  const activeTradeInfoIdRef = useRef(activeTradeInfoId);
  useEffect(() => {
    activeTradeInfoIdRef.current = activeTradeInfoId;
  }, [activeTradeInfoId]);

  const tradeInfoWatermarkRef = useRef(null);

  useEffect(() => {
    if (activePage !== "trade-info") return undefined;
    tradeInfoWatermarkRef.current = null;
    loadTradeInfos();
    if (!autoRefresh) return undefined;
    return startGuardedPoll(async (signal) => {
      const changed = await probeDomainChanged(
        "trade-info",
        tradeInfoWatermarkRef,
        signal,
      );
      if (!changed) return;
      await Promise.all([
        loadTradeInfos(signal),
        activeTradeInfoIdRef.current !== null
          ? loadTradeInfoDetail(activeTradeInfoIdRef.current, { silent: true })
          : Promise.resolve(),
      ]);
    }, 2000);
  }, [activePage, autoRefresh, loadTradeInfoDetail, loadTradeInfos]);

  return {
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
  };
}
