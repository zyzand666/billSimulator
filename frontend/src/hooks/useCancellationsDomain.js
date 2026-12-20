import { useCallback, useEffect, useRef, useState } from "react";
import { EMPTY_CANCELLATION_FILTERS } from "../constants/filters";
import { startGuardedPoll } from "../utils/polling";
import { probeDomainChanged } from "../utils/watermark";
import {
  appendQueryFilter,
  filtersEqual,
  loadFailure,
  useLoadFeedback,
} from "./useLoadFeedback";

/**
 * 撤销业务台账领域 Hook（列表、筛选防抖、详情抽屉与受保护轮询）。
 */
export function useCancellationsDomain({
  activePage,
  autoRefresh,
  showNotice,
  reportLoadError,
  clearLoadError,
}) {
  const [cancellations, setCancellations] = useState([]);
  const [cancellationTotal, setCancellationTotal] = useState(0);
  const [cancellationPage, setCancellationPage] = useState(0);
  const [cancellationPageSize, setCancellationPageSize] = useState(20);
  const [cancellationFilters, setCancellationFilters] = useState(
    EMPTY_CANCELLATION_FILTERS,
  );
  const [appliedCancellationFilters, setAppliedCancellationFilters] = useState(
    EMPTY_CANCELLATION_FILTERS,
  );
  const [cancellationSummary, setCancellationSummary] = useState({});
  const [cancellationDetail, setCancellationDetail] = useState(null);
  const listRequestId = useRef(0);
  const detailRequestId = useRef(0);

  useEffect(() => {
    if (filtersEqual(cancellationFilters, appliedCancellationFilters)) return undefined;
    const timer = window.setTimeout(() => {
      setAppliedCancellationFilters(cancellationFilters);
      setCancellationPage(0);
    }, 240);
    return () => window.clearTimeout(timer);
  }, [cancellationFilters, appliedCancellationFilters]);

  const updateCancellationFilter = useCallback((name, value) => {
    setCancellationFilters((current) => ({ ...current, [name]: value }));
    setCancellationPage(0);
  }, []);

  const applyCancellationQuickFilter = useCallback((patch) => {
    setCancellationFilters((current) => {
      const next = { ...current, ...patch };
      setAppliedCancellationFilters(next);
      return next;
    });
    setCancellationPage(0);
  }, []);

  const resetCancellationFilters = useCallback(() => {
    const empty = { ...EMPTY_CANCELLATION_FILTERS };
    setCancellationFilters(empty);
    setAppliedCancellationFilters(empty);
    setCancellationPage(0);
  }, []);

  const loadCancellationsRaw = useCallback(
    async (signal) => {
      const requestId = ++listRequestId.current;
      const params = new URLSearchParams({
        page: String(cancellationPage),
        size: String(cancellationPageSize),
      });
      for (const [name, value] of Object.entries(appliedCancellationFilters)) {
        appendQueryFilter(params, name, value);
      }
      const response = await fetch(`/api/cancellations/page?${params.toString()}`, {
        signal,
      });
      if (requestId !== listRequestId.current) return;
      if (!response.ok) {
        throw loadFailure("/api/cancellations/page", response.status);
      }
      const page = await response.json();
      if (requestId !== listRequestId.current) return;
      const total = Number(page.total) || 0;
      setCancellations(Array.isArray(page.items) ? page.items : []);
      setCancellationTotal(total);
      setCancellationSummary(page.summary ?? {});
      const lastPage = Math.max(0, Math.ceil(total / cancellationPageSize) - 1);
      if (cancellationPage > lastPage) setCancellationPage(lastPage);
    },
    [appliedCancellationFilters, cancellationPage, cancellationPageSize],
  );

  const loadCancellations = useLoadFeedback(
    loadCancellationsRaw,
    "/api/cancellations/page",
    reportLoadError,
    clearLoadError,
    "cancellations",
  );

  const loadCancellationDetail = useCallback(
    async (id) => {
      const requestId = ++detailRequestId.current;
      try {
        const response = await fetch(`/api/cancellations/${id}`);
        if (requestId !== detailRequestId.current) return;
        if (!response.ok) {
          showNotice("撤销详情加载失败");
          return;
        }
        const data = await response.json();
        if (requestId !== detailRequestId.current) return;
        setCancellationDetail(data);
      } catch {
        if (requestId === detailRequestId.current) {
          showNotice("撤销详情加载失败，请检查网络连接");
        }
      }
    },
    [showNotice],
  );

  const closeCancellationDetail = useCallback((nextValue = null) => {
    detailRequestId.current += 1;
    setCancellationDetail(nextValue);
  }, []);

  const cancellationWatermarkRef = useRef(null);

  useEffect(() => {
    if (activePage !== "cancellations") return undefined;
    cancellationWatermarkRef.current = null;
    loadCancellations();
    if (!autoRefresh) return undefined;
    return startGuardedPoll(async (signal) => {
      const changed = await probeDomainChanged(
        "cancellations",
        cancellationWatermarkRef,
        signal,
      );
      if (!changed) return;
      await loadCancellations(signal);
    }, 2000);
  }, [activePage, autoRefresh, loadCancellations]);

  return {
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
  };
}
