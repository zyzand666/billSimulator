import { useEffect, useMemo, useRef, useState } from "react";
import { DatePicker } from "../components/DatePicker";
import "../styles/businessInitiation.css";
import { FilterCombobox } from "../components/FilterCombobox";
import { TradeFormulaAbacus } from "../components/TradeFormulaAbacus";
import { STATUS_LABELS } from "../constants/labels";
import { formatSubrange } from "../utils/subrange";
import "../styles/recourseMap.css";
import {
  checkDateCrossWitnessOnIssue,
  checkEarlyBirdAchievement,
  recordAchievementStep,
  unlockAchievement,
} from "../utils/achievements";

import {
  initiationStatusLabel,
  appendSubrangeParams,
  SPLIT_BUSINESSES,
  DISCOUNT_YEAR_DAYS,
  INITIATION_FAVORITES_KEY,
  INITIATION_COLLAPSED_KEY,
  INITIATION_ONLY_ELIGIBLE_KEY,
  DEFAULT_FAVORITE_CODES,
  INITIATION_GROUPS,
  INITIATION_GROUP_BY_CODE,
  loadStoredJson,
  saveStoredJson,
  shortMessageBadge,
  isDefinitionEligible,
  matchesSearchKeyword,
  BUSINESS_FLOW_LINKS,
  NEXT_STEP_SUGGESTIONS,
  RECEIVER_BECOMES_NEXT_INITIATOR,
  plusMonths,
  billOptionKey,
  isBillSplittable,
  shiftDays,
  extractPackageNo,
  messageSortOrder,
  computeSplitPreview,
  computeDiscountPreview,
  accountKey,
  accountOption,
  statusClass,
  loadInitiationPrefs,
  saveInitiationPrefs,
} from "./businessInitiation/initiationHelpers";

export function BusinessInitiationPage({ businessDate, onOpenMessage }) {
  const businessBaseDate = businessDate || "";
  const [definitions, setDefinitions] = useState([]);
  const [countsByCode, setCountsByCode] = useState(null);
  const [countsLoading, setCountsLoading] = useState(true);
  const [countsRefreshKey, setCountsRefreshKey] = useState(0);
  const [accounts, setAccounts] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [business, setBusiness] = useState(null);
  const [initiatorKey, setInitiatorKey] = useState("");
  const [eligibleInitiators, setEligibleInitiators] = useState([]);
  const [eligibleInitiatorsLoading, setEligibleInitiatorsLoading] = useState(false);
  const [bills, setBills] = useState([]);
  const [billsTotal, setBillsTotal] = useState(0);
  const [billsPage, setBillsPage] = useState(0);
  const [billsHasMore, setBillsHasMore] = useState(false);
  const [billsLoading, setBillsLoading] = useState(false);
  const [billsLoadingMore, setBillsLoadingMore] = useState(false);
  const [billSearchKeyword, setBillSearchKeyword] = useState("");
  const [debouncedBillKeyword, setDebouncedBillKeyword] = useState("");
  const [billId, setBillId] = useState("");
  const [selectedBillSnapshot, setSelectedBillSnapshot] = useState(null);
  const pendingBillPackageNoRef = useRef("");
  const [autoMatchedPackageNo, setAutoMatchedPackageNo] = useState("");
  const [billsRefreshKey, setBillsRefreshKey] = useState(0);
  const [dealAmount, setDealAmount] = useState("");
  const [receiverKey, setReceiverKey] = useState("");
  const [acceptorKey, setAcceptorKey] = useState("");
  const [payeeKey, setPayeeKey] = useState("");
  const [amount, setAmount] = useState("1000.00");
  const [dueDate, setDueDate] = useState(plusMonths(6, businessBaseDate));
  const [splitFlag, setSplitFlag] = useState("1");
  const [transferabilityMark, setTransferabilityMark] = useState("EM00");
  const [discountRate, setDiscountRate] = useState("0.02");
  const [settlementMode, setSettlementMode] = useState("ST01");
  const [businessCategory, setBusinessCategory] = useState("BC14");
  const [freezeAction, setFreezeAction] = useState("ST01");
  const [cancelNote, setCancelNote] = useState("业务发起页面主动撤销待签收业务");
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [formError, setFormError] = useState("");
  const [result, setResult] = useState(null);
  const [searchKeyword, setSearchKeyword] = useState("");
  const [activeStage, setActiveStage] = useState("all");
  const [onlyEligible, setOnlyEligible] = useState(() =>
    Boolean(loadStoredJson(INITIATION_ONLY_ELIGIBLE_KEY, false)),
  );
  const [favoriteCodes, setFavoriteCodes] = useState(() => {
    const stored = loadStoredJson(INITIATION_FAVORITES_KEY, null);
    return Array.isArray(stored) ? stored : DEFAULT_FAVORITE_CODES;
  });
  const [collapsedGroups, setCollapsedGroups] = useState(() => {
    const stored = loadStoredJson(INITIATION_COLLAPSED_KEY, []);
    return Array.isArray(stored) ? stored : [];
  });

  const favoriteSet = useMemo(() => new Set(favoriteCodes), [favoriteCodes]);
  const collapsedSet = useMemo(() => new Set(collapsedGroups), [collapsedGroups]);

  const toggleFavorite = (code, event) => {
    event?.stopPropagation();
    setFavoriteCodes((current) => {
      const next = current.includes(code)
        ? current.filter((item) => item !== code)
        : [...current, code];
      saveStoredJson(INITIATION_FAVORITES_KEY, next);
      return next;
    });
  };

  const toggleGroupCollapsed = (groupId) => {
    setCollapsedGroups((current) => {
      const next = current.includes(groupId)
        ? current.filter((item) => item !== groupId)
        : [...current, groupId];
      saveStoredJson(INITIATION_COLLAPSED_KEY, next);
      return next;
    });
  };

  const toggleOnlyEligible = (checked) => {
    setOnlyEligible(checked);
    saveStoredJson(INITIATION_ONLY_ELIGIBLE_KEY, checked);
  };

  const [dialogOpenSeq, setDialogOpenSeq] = useState(0);

  useEffect(() => {
    const handleRefresh = () => {
      setCountsRefreshKey((value) => value + 1);
      setBillsRefreshKey((value) => value + 1);
    };
    window.addEventListener("business-initiation-refresh", handleRefresh);
    return () => {
      window.removeEventListener("business-initiation-refresh", handleRefresh);
    };
  }, []);

  useEffect(() => {
    if (!business) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape" && !submitting) {
        event.preventDefault();
        setBusiness(null);
        setResult(null);
        setFormError("");
        pendingBillPackageNoRef.current = "";
        setAutoMatchedPackageNo("");
      }
    };
    document.addEventListener("keydown", handleKeyDown);
    return () => document.removeEventListener("keydown", handleKeyDown);
  }, [business, submitting]);

  useEffect(() => {
    if (!businessDate) return;
    // 业务日期异步加载完成后补齐默认到期日；用户已手填的日期不覆盖。
    setDueDate((current) => current || plusMonths(6, businessDate));
  }, [businessDate]);

  // 1. 首屏毫秒级秒开：先拉取静态业务定义（0 SQL）立即渲染工作台，与账户主数据解耦并行加载。
  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setError("");
    fetch("/api/business-initiation/catalog?includeCounts=false")
      .then(async (response) => {
        if (!response.ok) {
          throw new Error("加载业务发起目录失败");
        }
        return response.json();
      })
      .then((nextDefinitions) => {
        if (!cancelled) {
          setDefinitions(Array.isArray(nextDefinitions) ? nextDefinitions : []);
          setLoading(false);
        }
      })
      .catch((exception) => {
        if (!cancelled) {
          setError(exception.message);
          setLoading(false);
        }
      });

    fetch("/api/business-initiation/accounts")
      .then(async (response) => {
        if (!response.ok) {
          throw new Error("加载发起账户主数据失败");
        }
        return response.json();
      })
      .then((nextAccounts) => {
        if (!cancelled) {
          setAccounts(Array.isArray(nextAccounts) ? nextAccounts : []);
        }
      })
      .catch((exception) => {
        if (!cancelled) {
          setError((prev) => prev || exception.message);
        }
      });

    return () => {
      cancelled = true;
    };
  }, []);

  // 2. 异步渐进回填各业务可发起票据余量，不阻塞工作台展示与出票类业务点击。
  useEffect(() => {
    let cancelled = false;
    if (countsRefreshKey === 0) {
      setCountsLoading(true);
    }
    fetch("/api/business-initiation/counts")
      .then(async (response) => {
        if (!response.ok) {
          throw new Error("加载票据余量统计失败");
        }
        return response.json();
      })
      .then((nextCounts) => {
        if (!cancelled && nextCounts && typeof nextCounts === "object") {
          setCountsByCode(nextCounts);
        }
      })
      .catch(() => {
        // 余量加载失败时不阻断页面发起功能
      })
      .finally(() => {
        if (!cancelled) {
          setCountsLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [countsRefreshKey]);

  const definitionsWithCounts = useMemo(
    () =>
      definitions.map((definition) => {
        if (!definition.requiresBill || !countsByCode) {
          return definition;
        }
        const count = countsByCode[definition.code];
        return typeof count === "number"
          ? { ...definition, eligibleBillCount: count }
          : definition;
      }),
    [definitions, countsByCode],
  );

  const orderedDefinitions = useMemo(
    () =>
      [...definitionsWithCounts].sort(
        (left, right) => messageSortOrder(left) - messageSortOrder(right),
      ),
    [definitionsWithCounts],
  );

  const eligibleDefinitionCount = useMemo(
    () => orderedDefinitions.filter(isDefinitionEligible).length,
    [orderedDefinitions],
  );

  const filteredDefinitions = useMemo(
    () =>
      orderedDefinitions.filter(
        (definition) =>
          matchesSearchKeyword(definition, searchKeyword) &&
          (!onlyEligible || isDefinitionEligible(definition)),
      ),
    [orderedDefinitions, searchKeyword, onlyEligible],
  );

  const favoriteDefinitions = useMemo(
    () =>
      filteredDefinitions.filter((definition) =>
        favoriteSet.has(definition.code),
      ),
    [filteredDefinitions, favoriteSet],
  );

  const groupedDefinitions = useMemo(() => {
    const byGroup = new Map();
    INITIATION_GROUPS.forEach((group) => {
      byGroup.set(group.id, []);
    });
    const fallbackItems = [];
    filteredDefinitions.forEach((definition) => {
      const groupId = INITIATION_GROUP_BY_CODE[definition.code];
      if (groupId && byGroup.has(groupId)) {
        byGroup.get(groupId).push(definition);
      } else {
        fallbackItems.push(definition);
      }
    });
    const sections = INITIATION_GROUPS.map((group) => {
      const orderIndex = new Map(group.codes.map((code, idx) => [code, idx]));
      const items = [...(byGroup.get(group.id) ?? [])].sort(
        (a, b) =>
          (orderIndex.get(a.code) ?? 999) - (orderIndex.get(b.code) ?? 999),
      );
      return {
        ...group,
        items,
        eligibleCount: items.filter(isDefinitionEligible).length,
      };
    }).filter((section) => section.items.length > 0);
    if (fallbackItems.length > 0) {
      sections.push({
        id: "other",
        order: "05",
        name: "其他业务",
        desc: "未归入默认生命周期阶段的扩展业务",
        items: fallbackItems,
        eligibleCount: fallbackItems.filter(isDefinitionEligible).length,
      });
    }
    return sections;
  }, [filteredDefinitions]);

  const visibleGroups = useMemo(
    () =>
      activeStage === "all"
        ? groupedDefinitions
        : groupedDefinitions.filter((section) => section.id === activeStage),
    [groupedDefinitions, activeStage],
  );

  const allGroupsCollapsed =
    visibleGroups.length > 0 &&
    visibleGroups.every((section) => collapsedSet.has(section.id));

  const toggleAllGroups = () => {
    if (allGroupsCollapsed) {
      setCollapsedGroups([]);
      saveStoredJson(INITIATION_COLLAPSED_KEY, []);
    } else {
      const ids = visibleGroups.map((section) => section.id);
      setCollapsedGroups(ids);
      saveStoredJson(INITIATION_COLLAPSED_KEY, ids);
    }
  };

  const accountMap = useMemo(
    () => Object.fromEntries(accounts.map((account) => [accountKey(account), account])),
    [accounts],
  );
  const enterpriseAccounts = useMemo(
    () => accounts.filter((account) => account.enterprise),
    [accounts],
  );
  const branchAccounts = useMemo(
    () => accounts.filter((account) => !account.enterprise),
    [accounts],
  );

  const initiator =
    (business?.requiresBill
      ? eligibleInitiators.find((account) => accountKey(account) === initiatorKey)
      : null) ?? accountMap[initiatorKey];
  const payeeAccounts = useMemo(
    () =>
      enterpriseAccounts.filter((account) =>
        business?.receiverMode !== "ISSUE" || !initiator?.socialCode
          ? true
          : account.socialCode !== initiator.socialCode,
      ),
    [enterpriseAccounts, business, initiator],
  );

  useEffect(() => {
    if (!payeeKey) return;
    if (!payeeAccounts.some((account) => accountKey(account) === payeeKey)) {
      setPayeeKey("");
    }
  }, [payeeAccounts, payeeKey]);

  useEffect(() => {
    setReceiverKey("");
  }, [initiatorKey, business?.code]);

  useEffect(() => {
    if (!business || !business.requiresBill) {
      setEligibleInitiators([]);
      setEligibleInitiatorsLoading(false);
      return undefined;
    }
    let cancelled = false;
    setEligibleInitiatorsLoading(true);
    const params = new URLSearchParams({ businessCode: business.code });
    fetch(`/api/business-initiation/accounts?${params.toString()}`)
      .then(async (response) => {
        const body = await response.json();
        if (!response.ok) {
          throw new Error(body.message ?? "加载可发起账户失败");
        }
        return body;
      })
      .then((body) => {
        if (cancelled) return;
        const list = Array.isArray(body) ? body : [];
        setEligibleInitiators(list);
        setInitiatorKey((current) => {
          if (current && list.some((account) => accountKey(account) === current)) {
            return current;
          }
          return list[0] ? accountKey(list[0]) : "";
        });
      })
      .catch((exception) => {
        if (!cancelled) {
          setFormError(exception.message);
          setEligibleInitiators([]);
          setInitiatorKey("");
        }
      })
      .finally(() => {
        if (!cancelled) {
          setEligibleInitiatorsLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [business, billsRefreshKey, dialogOpenSeq]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedBillKeyword(billSearchKeyword.trim());
    }, 220);
    return () => window.clearTimeout(timer);
  }, [billSearchKeyword]);

  useEffect(() => {
    setBillSearchKeyword("");
    setDebouncedBillKeyword("");
    setBillId("");
    setSelectedBillSnapshot(null);
  }, [business?.code, initiatorKey]);

  const BILLS_PAGE_SIZE = 50;

  useEffect(() => {
    const initiatorEligible =
      !business?.requiresBill ||
      (!eligibleInitiatorsLoading &&
        eligibleInitiators.some((account) => accountKey(account) === initiatorKey));
    if (!business || !business.requiresBill || !initiator || !initiatorEligible) {
      setBills([]);
      setBillsTotal(0);
      setBillsPage(0);
      setBillsHasMore(false);
      setBillsLoading(false);
      setBillsLoadingMore(false);
      setBillId("");
      setSelectedBillSnapshot(null);
      return undefined;
    }
    let cancelled = false;
    setBillsLoading(true);
    setBillsLoadingMore(false);
    const wantedPackageNo = pendingBillPackageNoRef.current;
    const params = new URLSearchParams({
      businessCode: business.code,
      channelCode: initiator.channelCode,
      participantCode: initiator.participantCode,
      page: "0",
      size: String(BILLS_PAGE_SIZE),
    });
    if (debouncedBillKeyword) {
      params.set("keyword", debouncedBillKeyword);
    }
    if (wantedPackageNo) {
      params.set("focusPackageNo", wantedPackageNo);
    }
    fetch(`/api/business-initiation/bills/page?${params.toString()}`)
      .then(async (response) => {
        const body = await response.json();
        if (!response.ok) {
          throw new Error(body.message ?? "加载可发起票据失败");
        }
        return body;
      })
      .then((body) => {
        if (cancelled) return;
        const list = Array.isArray(body?.items) ? body.items : [];
        setBills(list);
        setBillsTotal(typeof body?.total === "number" ? body.total : list.length);
        setBillsPage(0);
        setBillsHasMore(Boolean(body?.hasMore));
        if (wantedPackageNo) {
          // 拆包场景同一包号可能出现多条子票，优先选中最新生成的票据记录。
          const matched = [...list]
            .filter((item) => item.packageNo === wantedPackageNo)
            .sort((left, right) => Number(right.id) - Number(left.id))[0];
          pendingBillPackageNoRef.current = "";
          if (matched) {
            setBillId(billOptionKey(matched));
            setSelectedBillSnapshot(matched);
            setAutoMatchedPackageNo(matched.packageNo);
            return;
          }
        }
      })
      .catch((exception) => {
        if (!cancelled) {
          setFormError(exception.message);
          setBills([]);
          setBillsTotal(0);
          setBillsHasMore(false);
        }
      })
      .finally(() => {
        if (!cancelled) {
          setBillsLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [
    business,
    initiator,
    initiatorKey,
    eligibleInitiators,
    eligibleInitiatorsLoading,
    billsRefreshKey,
    debouncedBillKeyword,
  ]);

  const loadMoreBills = () => {
    if (
      !business?.requiresBill ||
      !initiator ||
      billsLoading ||
      billsLoadingMore ||
      !billsHasMore
    ) {
      return;
    }
    const nextPage = billsPage + 1;
    setBillsLoadingMore(true);
    const params = new URLSearchParams({
      businessCode: business.code,
      channelCode: initiator.channelCode,
      participantCode: initiator.participantCode,
      page: String(nextPage),
      size: String(BILLS_PAGE_SIZE),
    });
    if (debouncedBillKeyword) {
      params.set("keyword", debouncedBillKeyword);
    }
    fetch(`/api/business-initiation/bills/page?${params.toString()}`)
      .then(async (response) => {
        const body = await response.json();
        if (!response.ok) {
          throw new Error(body.message ?? "加载更多票据失败");
        }
        return body;
      })
      .then((body) => {
        const extra = Array.isArray(body?.items) ? body.items : [];
        setBills((current) => {
          const seen = new Set(current.map(billOptionKey));
          const appended = extra.filter((item) => !seen.has(billOptionKey(item)));
          return [...current, ...appended];
        });
        setBillsTotal(typeof body?.total === "number" ? body.total : billsTotal);
        setBillsPage(nextPage);
        setBillsHasMore(Boolean(body?.hasMore));
      })
      .catch((exception) => {
        setFormError(exception.message);
      })
      .finally(() => {
        setBillsLoadingMore(false);
      });
  };

  const formatBillOption = (bill) => {
    const displayRange = formatSubrange(bill.availableSubrange ?? bill.subrange);
    return {
      value: billOptionKey(bill),
      primary: `¥${Number(bill.faceAmount).toFixed(2)} · ${bill.billStatus}/${bill.circulationFlag}${
        bill.dueDate ? ` · 到期 ${bill.dueDate}` : ""
      }${bill.contextLabel ? ` · ${bill.contextLabel}` : ""}`,
      secondary: `${bill.packageNo}${displayRange ? ` · ${displayRange}` : ""}${
        bill.originalMessageId
          ? ` · 原报文 ${bill.originalMessageId.slice(-8)}`
          : ""
      }`,
    };
  };

  const billOptions = useMemo(() => bills.map(formatBillOption), [bills]);

  const selectedBill =
    bills.find((bill) => billOptionKey(bill) === String(billId)) ??
    (selectedBillSnapshot && billOptionKey(selectedBillSnapshot) === String(billId)
      ? selectedBillSnapshot
      : null);

  const selectedBillOption = useMemo(
    () => (selectedBill ? formatBillOption(selectedBill) : null),
    [selectedBill],
  );
  const [recourseMapData, setRecourseMapData] = useState(null);
  const [recourseMapLoading, setRecourseMapLoading] = useState(false);
  const recourseMapReqRef = useRef(0);

  useEffect(() => {
    if (!business || business.code !== "RECOURSE_NOTICE" || !selectedBill?.id) {
      setRecourseMapData(null);
      setRecourseMapLoading(false);
      return;
    }
    const reqId = ++recourseMapReqRef.current;
    setRecourseMapLoading(true);
    fetch(`/api/bills/${selectedBill.id}/recourse-map`)
      .then((res) => (res.ok ? res.json() : null))
      .then((body) => {
        if (reqId === recourseMapReqRef.current) {
          setRecourseMapData(body);
          if (body?.summary?.recommendedCategory) {
            setBusinessCategory(body.summary.recommendedCategory);
          }
        }
      })
      .catch(() => {
        if (reqId === recourseMapReqRef.current) {
          setRecourseMapData(null);
        }
      })
      .finally(() => {
        if (reqId === recourseMapReqRef.current) {
          setRecourseMapLoading(false);
        }
      });
  }, [business, selectedBill]);

  useEffect(() => {
    if (!business || !selectedBill) return;
    if (business.code === "BILL_FREEZE") {
      setFreezeAction(selectedBill.frozenFlag ? "ST02" : "ST01");
    } else if (business.code === "RECOURSE_NOTICE") {
      setBusinessCategory(
        selectedBill.circulationFlag === "追索中" ? "BC14" : "BC15",
      );
    }
  }, [business, selectedBill]);

  useEffect(() => {
    if (!business || !selectedBill || business.receiverMode !== "FIXED") {
      return;
    }
    if (selectedBill.receiverChannelCode && selectedBill.receiverParticipantCode) {
      setReceiverKey(
        `${selectedBill.receiverChannelCode}|${selectedBill.receiverParticipantCode}`,
      );
    }
  }, [business, selectedBill]);

  useEffect(() => {
    if (!business || !selectedBill) {
      setDealAmount("");
      return;
    }
    if (SPLIT_BUSINESSES.includes(business.code)) {
      setDealAmount(
        Number(selectedBill.availableAmount ?? selectedBill.faceAmount).toFixed(2),
      );
    }
  }, [business, selectedBill]);

  const receiverOptions = useMemo(() => {
    if (!business) return [];
    if (business.receiverMode === "SELECT") {
      if (business.code === "DISCOUNT") {
        return branchAccounts.filter((account) => account.discountInvestor);
      }
      if (business.code === "RECOURSE_NOTICE") {
        return [...enterpriseAccounts, ...branchAccounts].filter(
          (account) => accountKey(account) !== initiatorKey,
        );
      }
      return enterpriseAccounts.filter(
        (account) => accountKey(account) !== initiatorKey,
      );
    }
    return [];
  }, [business, branchAccounts, enterpriseAccounts, initiatorKey]);

  const splitPreview = useMemo(
    () =>
      business && SPLIT_BUSINESSES.includes(business.code)
        ? computeSplitPreview(selectedBill, dealAmount)
        : null,
    [business, selectedBill, dealAmount],
  );

  const discountPreview = useMemo(
    () =>
      business?.requiresDiscountRate
        ? computeDiscountPreview(
            selectedBill,
            dealAmount,
            discountRate,
            businessBaseDate,
          )
        : null,
    [business, selectedBill, dealAmount, discountRate, businessBaseDate],
  );

  const [issueSubmitLocked, setIssueSubmitLocked] = useState(false);

  const openBusiness = (definition, preset = {}) => {
    const saved = loadInitiationPrefs();
    const savedEnterpriseInitiator =
      saved.initiatorKey && accountMap[saved.initiatorKey]?.enterprise
        ? saved.initiatorKey
        : "";
    const presetInitiator =
      preset.initiatorKey &&
      (definition.requiresBill || accountMap[preset.initiatorKey]?.enterprise)
        ? preset.initiatorKey
        : undefined;
    const defaultInitiator = definition.requiresBill
      ? presetInitiator ??
        (saved.initiatorKey && accountMap[saved.initiatorKey]
          ? saved.initiatorKey
          : "")
      : presetInitiator ??
        (savedEnterpriseInitiator ||
          (enterpriseAccounts[0] ? accountKey(enterpriseAccounts[0]) : ""));
    setBusiness(definition);
    setDialogOpenSeq((value) => value + 1);
    setResult(null);
    setIssueSubmitLocked(false);
    setFormError("");
    setEligibleInitiators([]);
    setEligibleInitiatorsLoading(Boolean(definition.requiresBill));
    setBills([]);
    setBillsTotal(0);
    setBillsPage(0);
    setBillsHasMore(false);
    setBillSearchKeyword("");
    setDebouncedBillKeyword("");
    setBillId("");
    setSelectedBillSnapshot(null);
    pendingBillPackageNoRef.current = preset.packageNo || "";
    setAutoMatchedPackageNo("");
    setDealAmount("");
    setReceiverKey("");
    setSettlementMode("ST01");
    setCancelNote("业务发起页面主动撤销待签收业务");
    setAcceptorKey(
      definition.receiverMode === "ISSUE" &&
        saved.acceptorKey &&
        accountMap[saved.acceptorKey]
        ? saved.acceptorKey
        : "",
    );
    setPayeeKey(
      definition.receiverMode === "ISSUE" &&
        saved.payeeKey &&
        accountMap[saved.payeeKey]
        ? saved.payeeKey
        : "",
    );
    setInitiatorKey(defaultInitiator);
    setAmount(saved.amount || "1000.00");
    setDueDate(plusMonths(6, businessBaseDate));
    setSplitFlag("1");
    setTransferabilityMark("EM00");
    setDiscountRate("0.02");
  };

  const closeDialog = () => {
    if (submitting) return;
    setBusiness(null);
    setResult(null);
    setIssueSubmitLocked(false);
    setFormError("");
    pendingBillPackageNoRef.current = "";
    setAutoMatchedPackageNo("");
  };

  const maxDueDate = useMemo(
    () => plusMonths(6, businessBaseDate),
    [businessBaseDate],
  );
  const dueDateError =
    business?.receiverMode === "ISSUE" && dueDate && businessDate
      ? dueDate <= businessDate
        ? `票面到期日必须晚于当前业务日期（${businessDate}）`
        : dueDate > maxDueDate
          ? `票面到期日不得超过业务日期后 6 个月（${maxDueDate}）`
          : ""
      : "";

  const resolveNextInitiatorKey = (currentBusinessCode, currentResult) => {
    if (RECEIVER_BECOMES_NEXT_INITIATOR.has(currentBusinessCode)) {
      return currentResult?.submittedReceiverKey || initiatorKey;
    }
    return initiatorKey;
  };

  const submit = async (event) => {
    event.preventDefault();
    if (!business || submittingRef.current) return;
    if (issueSubmitLocked && business.receiverMode === "ISSUE") {
      setFormError("本笔出票已成功发起，如需继续出票请点击「继续再出一笔」");
      return;
    }
    // 下拉改为两行式面板后不再依赖原生 required，这里做等价的存在性校验。
    if (!initiator || (!business.requiresBill && !initiator.enterprise)) {
      setFormError(
        !business.requiresBill
          ? "请选择企业发起账户（机构参与方不能直接出票）"
          : "请选择发起账户",
      );
      return;
    }
    if (business.requiresBill && !selectedBill) {
      setFormError("请选择票据");
      return;
    }
    if (
      business.receiverMode === "ISSUE" &&
      (!accountMap[acceptorKey] || !accountMap[payeeKey])
    ) {
      setFormError("请选择承兑人和收款人");
      return;
    }
    if (
      business.receiverMode === "ISSUE" &&
      initiator.socialCode &&
      accountMap[payeeKey]?.socialCode === initiator.socialCode
    ) {
      setFormError("收款人不能与出票人相同");
      return;
    }
    if (business.receiverMode === "SELECT" && !accountMap[receiverKey]) {
      setFormError("请选择接收方");
      return;
    }
    if (business.receiverMode === "ISSUE") {
      if (!(Number(amount) > 0)) {
        setFormError("票面金额必须大于 0");
        return;
      }
      if (!dueDate) {
        setFormError("请选择票面到期日");
        return;
      }
      if (dueDateError) {
        setFormError(dueDateError);
        return;
      }
    }
    if (business.requiresDiscountRate) {
      const rateNum = Number(discountRate);
      if (
        String(discountRate ?? "").trim() === "" ||
        !Number.isFinite(rateNum) ||
        rateNum < 0 ||
        rateNum >= 1
      ) {
        setFormError("贴现年利率必须为 0 到 1 之间的小数");
        return;
      }
    }
    if (!businessDate) {
      setFormError("票交所业务日期尚未加载，请稍后重试");
      return;
    }
    const currentBillPackageNo = selectedBill?.packageNo || "";
    const currentReceiverKey =
      business.receiverMode === "ISSUE"
        ? payeeKey
        : business.receiverMode === "FIXED" &&
            selectedBill?.receiverChannelCode &&
            selectedBill?.receiverParticipantCode
          ? `${selectedBill.receiverChannelCode}|${selectedBill.receiverParticipantCode}`
          : receiverKey;

    submittingRef.current = true;
    setSubmitting(true);
    setFormError("");
    setResult(null);
    try {
      const payload = {
        businessCode: business.code,
        initiatorChannelCode: initiator?.channelCode,
        initiatorParticipantCode: initiator?.participantCode,
        billId: selectedBill?.id ?? null,
        businessDate: businessBaseDate,
      };
      if (business.receiverMode === "ISSUE") {
        const acceptor = accountMap[acceptorKey];
        const payee = accountMap[payeeKey];
        payload.receiverChannelCode = acceptor?.channelCode;
        payload.receiverParticipantCode = acceptor?.participantCode;
        payload.payeeChannelCode = payee?.channelCode;
        payload.payeeParticipantCode = payee?.participantCode;
        payload.amount = amount;
        payload.dueDate = dueDate;
        payload.splitFlag = splitFlag;
        payload.transferabilityMark = transferabilityMark;
      } else if (business.receiverMode === "SELECT") {
        const receiver = accountMap[receiverKey];
        payload.receiverChannelCode = receiver?.channelCode;
        payload.receiverParticipantCode = receiver?.participantCode;
      }
      if (SPLIT_BUSINESSES.includes(business.code)) {
        payload.amount = dealAmount;
      }
      if (business.requiresDiscountRate) {
        payload.discountRate = discountRate;
      }
      if (
        business.code === "PROMPT_PAYMENT" ||
        business.code === "RECOURSE_SETTLEMENT"
      ) {
        payload.settlementMode = settlementMode;
      }
      if (business.code === "RECOURSE_NOTICE") {
        payload.businessCategory = businessCategory;
      }
      if (business.code === "BILL_FREEZE") {
        payload.freezeAction = freezeAction;
      }
      if (
        business.code === "GENERAL_CANCEL" ||
        business.code === "RECOURSE_SETTLEMENT"
      ) {
        payload.originalMessageId = selectedBill?.originalMessageId ?? "";
      }
      if (business.code === "GENERAL_CANCEL") {
        payload.note = cancelNote;
      }
      const endpoint =
        business.code === "THREE_IN_ONE"
          ? "/api/business-initiation/three-in-one"
          : "/api/business-initiation";
      const response = await fetch(endpoint, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "业务发起失败");
      }
      saveInitiationPrefs({
        initiatorKey,
        acceptorKey:
          business.receiverMode === "ISSUE"
            ? acceptorKey
            : loadInitiationPrefs().acceptorKey,
        payeeKey:
          business.receiverMode === "ISSUE"
            ? payeeKey
            : loadInitiationPrefs().payeeKey,
        amount:
          business.receiverMode === "ISSUE"
            ? amount
            : loadInitiationPrefs().amount,
      });
      const resolvedPackageNo =
        body.packageNo ||
        extractPackageNo(body.resultMessage) ||
        extractPackageNo(body.message) ||
        currentBillPackageNo;
      setResult({
        ...body,
        resolvedPackageNo,
        submittedReceiverKey: currentReceiverKey,
      });
      const succeeded = ["COMPLETED", "APPLICATION_ACCEPTED", "PENDING"].includes(
        body.status,
      );
      if (succeeded) {
        const actionLabel = business.name || business.code;
        const pkgSnippet = resolvedPackageNo
          ? ` · 包号 ${String(resolvedPackageNo).slice(-8)}`
          : "";
        unlockAchievement("first-business", {
          context: `发起「${actionLabel}」${pkgSnippet}`,
        });
        recordAchievementStep(
          "business-all-rounder",
          business.code,
          `最新完成「${actionLabel}」`,
        );
        checkEarlyBirdAchievement(`发起「${actionLabel}」`);
      }
      if (
        succeeded &&
        (business.code === "ISSUE" ||
          (business.code === "THREE_IN_ONE" && body.status === "COMPLETED"))
      ) {
        unlockAchievement("first-issue", {
          context: resolvedPackageNo
            ? `出票包号 ${resolvedPackageNo}`
            : `通过「${business.name || business.code}」完成登记`,
        });
        checkDateCrossWitnessOnIssue(body.businessDate || "");
      }
      if (
        succeeded &&
        business.code === "THREE_IN_ONE" &&
        body.status === "COMPLETED"
      ) {
        unlockAchievement("three-in-one", {
          context: resolvedPackageNo
            ? `三合一包号 ${resolvedPackageNo}`
            : "出票→承兑→收票三连完成",
        });
      }
      if (
        succeeded &&
        SPLIT_BUSINESSES.includes(business.code) &&
        Number(dealAmount) > 0 &&
        Number(dealAmount) < Number(selectedBill?.availableAmount ?? 0)
      ) {
        unlockAchievement("split-master", {
          context: `${business.name || business.code} 拆分金额 ${dealAmount}`,
        });
      }
      if (
        succeeded &&
        ["BILL_FREEZE", "BILL_WITHDRAW", "TRANSFERABILITY_REVOKE"].includes(
          business.code,
        )
      ) {
        unlockAchievement("risk-guardian", {
          context: `完成「${business.name || business.code}」`,
        });
      }
      if (
        succeeded &&
        ["RECOURSE_NOTICE", "RECOURSE_SETTLEMENT"].includes(business.code)
      ) {
        unlockAchievement("recourse-negotiator", {
          context: `完成「${business.name || business.code}」`,
        });
      }
      if (
        body.status === "COMPLETED" &&
        ["PROMPT_PAYMENT", "ACTIVE_PAYMENT", "RECOURSE_SETTLEMENT"].includes(
          business.code,
        )
      ) {
        unlockAchievement("bill-lifecycle-master", {
          context: `通过「${business.name || business.code}」完成票据结清`,
        });
      }
      if (succeeded && business.receiverMode === "ISSUE") {
        setIssueSubmitLocked(true);
      }
      setBillId("");
      setSelectedBillSnapshot(null);
      setAutoMatchedPackageNo("");
      setDealAmount("");
      setBillsRefreshKey((value) => value + 1);
      setCountsRefreshKey((value) => value + 1);
    } catch (exception) {
      setFormError(exception.message);
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  };

  const validIssueAmount =
    business?.receiverMode !== "ISSUE" ||
    (String(amount ?? "").trim() !== "" && Number(amount) > 0);
  const validDiscountRate =
    !business?.requiresDiscountRate ||
    (String(discountRate ?? "").trim() !== "" &&
      Number.isFinite(Number(discountRate)) &&
      Number(discountRate) >= 0 &&
      Number(discountRate) < 1);

  const canSubmit =
    Boolean(businessDate) &&
    Boolean(business) &&
    Boolean(initiator) &&
    (business?.requiresBill || Boolean(initiator?.enterprise)) &&
    (!business?.requiresBill || Boolean(selectedBill)) &&
    (business?.receiverMode !== "ISSUE" ||
      (Boolean(dueDate) && !dueDateError && !issueSubmitLocked)) &&
    validIssueAmount &&
    validDiscountRate &&
    (business?.receiverMode !== "SELECT" || Boolean(receiverKey)) &&
    (business?.receiverMode !== "ISSUE" || Boolean(acceptorKey && payeeKey)) &&
    (!SPLIT_BUSINESSES.includes(business?.code) ||
      (Number(dealAmount) > 0 &&
        Number(dealAmount) <= Number(selectedBill?.availableAmount)));

  let submitHint = "";
  if (business && !canSubmit) {
    if (issueSubmitLocked && business.receiverMode === "ISSUE") {
      submitHint = "已发起成功，避免误点重复出票；如需继续请点击「继续再出一笔」";
    } else if (!businessDate) {
      submitHint = "票交所业务日期尚未加载，请稍后重试";
    } else if (business.requiresBill && eligibleInitiatorsLoading) {
      submitHint = "正在筛选可发起账户，请稍候";
    } else if (business.requiresBill && eligibleInitiators.length === 0) {
      submitHint = "当前没有持有符合条件票据的发起账户";
    } else if (!initiator || (!business.requiresBill && !initiator.enterprise)) {
      submitHint = !business.requiresBill
        ? "请选择企业发起账户"
        : "请选择发起账户";
    } else if (dueDateError) {
      submitHint = dueDateError;
    } else if (business.requiresBill && billsLoading) {
      submitHint = "正在刷新票据候选，请稍候";
    } else if (business.requiresBill && !selectedBill) {
      submitHint = "请选择票据";
    } else if (business.receiverMode === "SELECT" && !receiverKey) {
      submitHint =
        business.code === "DISCOUNT"
          ? "请选择贴入银行/财务公司"
          : "请选择接收方";
    } else if (
      business.receiverMode === "ISSUE" &&
      (!acceptorKey || !payeeKey)
    ) {
      submitHint = "请选择承兑人和收款人";
    } else if (!validIssueAmount) {
      submitHint = "请填写大于 0 的票面金额";
    } else if (business.receiverMode === "ISSUE" && !dueDate) {
      submitHint = "请选择票面到期日";
    } else if (!validDiscountRate) {
      submitHint = "贴现年利率须为 0 至 1 之间的小数";
    } else if (
      SPLIT_BUSINESSES.includes(business.code) &&
      !(Number(dealAmount) > 0)
    ) {
      submitHint = "请填写交易金额";
    } else if (
      SPLIT_BUSINESSES.includes(business.code) &&
      Number(dealAmount) > Number(selectedBill?.availableAmount)
    ) {
      submitHint = "交易金额不能超过可发起金额";
    }
  }

  return (
    <section className="panel business-initiation-page">
      <div className="panel-title">
        <div>
          <h2>票据业务发起</h2>
          <p>
            按票据生命周期分组展示可发起业务；可搜索、筛选有票可办或收藏高频动作至顶部快捷区。
          </p>
        </div>
        <span className="policy-summary">
          {orderedDefinitions.length} 类业务 · {eligibleDefinitionCount} 类可办
        </span>
      </div>

      {loading && <p className="empty">正在加载业务发起参数…</p>}
      {error && <p className="form-error">{error}</p>}

      {!loading && (
        <div className="initiation-workspace" data-guide="initiation-grid">
          <div className="initiation-toolbar">
            <div className="initiation-toolbar-left">
              <div className="initiation-search-wrap">
                <input
                  type="text"
                  className="initiation-search-input"
                  value={searchKeyword}
                  onChange={(event) => setSearchKeyword(event.target.value)}
                  placeholder="快速查找业务，如：背书、贴现、NES006、冻结…"
                  aria-label="搜索可发起业务"
                  autoComplete="off"
                />
                {searchKeyword && (
                  <button
                    type="button"
                    className="initiation-search-clear"
                    onClick={() => setSearchKeyword("")}
                    aria-label="清空搜索"
                  >
                    ×
                  </button>
                )}
              </div>
              <label className="initiation-filter-toggle">
                <input
                  type="checkbox"
                  checked={onlyEligible}
                  onChange={(event) => toggleOnlyEligible(event.target.checked)}
                />
                <span>仅看当前可办（隐藏 0 张）</span>
              </label>
            </div>
            <div className="initiation-toolbar-right">
              <span className="initiation-toolbar-meta">
                已显示 <strong>{filteredDefinitions.length}</strong> /{" "}
                {orderedDefinitions.length} 类
                {favoriteCodes.length === 0 ? " · 点 ☆ 可置顶常用" : ""}
              </span>
              {visibleGroups.length > 0 && (
                <button
                  type="button"
                  className="ghost initiation-collapse-all"
                  onClick={toggleAllGroups}
                >
                  {allGroupsCollapsed ? "全部展开" : "全部收起"}
                </button>
              )}
            </div>
          </div>

          <div
            className="initiation-stage-bar"
            role="tablist"
            aria-label="按生命周期阶段快速筛选"
          >
            <button
              type="button"
              role="tab"
              aria-selected={activeStage === "all"}
              className={`initiation-stage-pill${
                activeStage === "all" ? " is-active" : ""
              }`}
              onClick={() => setActiveStage("all")}
            >
              <span>全部 4 阶段</span>
              <span className="initiation-stage-pill-num mono">
                {filteredDefinitions.length}
              </span>
            </button>
            {INITIATION_GROUPS.map((group) => {
              const matched = groupedDefinitions.find(
                (section) => section.id === group.id,
              );
              const count = matched ? matched.items.length : 0;
              const isSelected = activeStage === group.id;
              return (
                <button
                  key={group.id}
                  type="button"
                  role="tab"
                  aria-selected={isSelected}
                  data-stage={group.id}
                  className={`initiation-stage-pill${
                    isSelected ? " is-active" : ""
                  }`}
                  onClick={() => setActiveStage(isSelected ? "all" : group.id)}
                >
                  <span className="initiation-stage-dot" aria-hidden="true" />
                  <span>
                    {group.order} {group.name}
                  </span>
                  <span className="initiation-stage-pill-num mono">{count}</span>
                </button>
              );
            })}
          </div>

          {favoriteDefinitions.length > 0 && (
            <section className="initiation-favorites" aria-label="常用快捷入口">
              <div className="initiation-section-head">
                <h3>★ 常用快捷入口（{favoriteDefinitions.length}）</h3>
                <span>高频联调动作一键直达，点击 ★ 可取消置顶</span>
              </div>
              <div className="initiation-fav-grid">
                {favoriteDefinitions.map((definition) => {
                  const disabled = loading || accounts.length === 0;
                  const isCombo = definition.code === "THREE_IN_ONE";
                  const stageId =
                    INITIATION_GROUP_BY_CODE[definition.code] ?? "other";
                  const hasCount =
                    definition.requiresBill &&
                    typeof definition.eligibleBillCount === "number";
                  const eligibleCount = hasCount
                    ? definition.eligibleBillCount
                    : null;
                  return (
                    <article
                      key={`fav-${definition.code}`}
                      role="button"
                      tabIndex={disabled ? -1 : 0}
                      aria-disabled={disabled}
                      data-stage={stageId}
                      className={`initiation-fav-card${
                        isCombo ? " is-combo" : ""
                      }${
                        hasCount && eligibleCount === 0
                          ? " is-zero-eligible"
                          : ""
                      }${disabled ? " is-disabled" : ""}`}
                      title={definition.description}
                      onClick={() => {
                        if (!disabled) openBusiness(definition);
                      }}
                      onKeyDown={(event) => {
                        if (disabled) return;
                        if (event.key === "Enter" || event.key === " ") {
                          event.preventDefault();
                          openBusiness(definition);
                        }
                      }}
                    >
                      <div className="initiation-fav-top">
                        <span
                          className="initiation-code-plain mono"
                          title={definition.messageCode}
                        >
                          {shortMessageBadge(definition)}
                        </span>
                        <div className="initiation-fav-badges">
                          {isCombo && (
                            <span className="initiation-card-combo">快捷组合</span>
                          )}
                          {hasCount ? (
                            <span
                              className={`initiation-stage-count ${
                                eligibleCount > 0 ? "is-stage" : "is-zero"
                              }`}
                            >
                              {eligibleCount > 0 ? `${eligibleCount} 张` : "0 张"}
                            </span>
                          ) : definition.requiresBill && countsLoading ? (
                            <span className="initiation-stage-count is-loading">
                              统计中…
                            </span>
                          ) : (
                            !isCombo && (
                              <span className="initiation-stage-count is-stage">
                                随时可办
                              </span>
                            )
                          )}
                          <button
                            type="button"
                            className="initiation-star-btn is-starred"
                            title="取消常用置顶"
                            aria-label={`取消 ${definition.name} 常用置顶`}
                            onClick={(event) =>
                              toggleFavorite(definition.code, event)
                            }
                          >
                            ★
                          </button>
                        </div>
                      </div>
                      <div className="initiation-fav-bottom">
                        <strong>{definition.name}</strong>
                        <span className="initiation-card-action">发起 →</span>
                      </div>
                    </article>
                  );
                })}
              </div>
            </section>
          )}

          {visibleGroups.length > 0 ? (
            <div
              className={`initiation-groups${
                activeStage === "all" && visibleGroups.length > 1
                  ? " is-quadrant"
                  : " is-single"
              }`}
            >
              {visibleGroups.map((section) => {
                const isCollapsed = collapsedSet.has(section.id);
                return (
                  <section
                    key={section.id}
                    data-stage={section.id}
                    className={`initiation-group${
                      isCollapsed ? " is-collapsed" : ""
                    }`}
                  >
                    <button
                      type="button"
                      className="initiation-group-head"
                      aria-expanded={!isCollapsed}
                      onClick={() => toggleGroupCollapsed(section.id)}
                    >
                      <span className="initiation-group-title">
                        <span className="initiation-group-order mono">
                          {section.order}
                        </span>
                        <strong>{section.name}</strong>
                        <small>{section.shortHint || section.desc}</small>
                      </span>
                      <span className="initiation-group-meta">
                        <span>
                          {section.eligibleCount}/{section.items.length} 可办
                        </span>
                        <span className="initiation-group-toggle">
                          {isCollapsed ? "▾" : "▴"}
                        </span>
                      </span>
                    </button>

                    {!isCollapsed && (
                      <div className="initiation-row-grid">
                        {section.items.map((definition) => {
                          const disabled = loading || accounts.length === 0;
                          const isCombo = definition.code === "THREE_IN_ONE";
                          const isSplit = SPLIT_BUSINESSES.includes(
                            definition.code,
                          );
                          const hasCount =
                            definition.requiresBill &&
                            typeof definition.eligibleBillCount === "number";
                          const eligibleCount = hasCount
                            ? definition.eligibleBillCount
                            : null;
                          const flowId = BUSINESS_FLOW_LINKS[definition.code];
                          const starred = favoriteSet.has(definition.code);

                          return (
                            <article
                              key={definition.code}
                              role="button"
                              tabIndex={disabled ? -1 : 0}
                              aria-disabled={disabled}
                              className={`initiation-row${
                                isCombo ? " is-combo" : ""
                              }${
                                hasCount && eligibleCount === 0
                                  ? " is-zero-eligible"
                                  : ""
                              }${disabled ? " is-disabled" : ""}`}
                              data-guide={`initiation-${definition.code}`}
                              onClick={() => {
                                if (!disabled) openBusiness(definition);
                              }}
                              onKeyDown={(event) => {
                                if (disabled) return;
                                if (
                                  event.key === "Enter" ||
                                  event.key === " "
                                ) {
                                  event.preventDefault();
                                  openBusiness(definition);
                                }
                              }}
                            >
                              <div className="initiation-row-main">
                                <div className="initiation-row-head">
                                  <strong>{definition.name}</strong>
                                  <span
                                    className="initiation-code-plain mono"
                                    title={definition.messageCode}
                                  >
                                    {shortMessageBadge(definition)}
                                  </span>
                                  {isCombo && (
                                    <span className="initiation-row-tag is-combo">
                                      三步联动
                                    </span>
                                  )}
                                  {isSplit && (
                                    <span className="initiation-row-tag">
                                      可拆包
                                    </span>
                                  )}
                                </div>
                                <small title={definition.description}>
                                  {definition.description}
                                </small>
                              </div>
                              <div className="initiation-row-right">
                                {hasCount ? (
                                  <span
                                    className={`initiation-stage-count ${
                                      eligibleCount > 0 ? "is-stage" : "is-zero"
                                    }`}
                                    title={
                                      eligibleCount > 0
                                        ? `当前全部有效企业账户下共有 ${eligibleCount} 张符合条件的票据`
                                        : "当前暂无符合发起条件的存量票据"
                                    }
                                  >
                                    {eligibleCount > 0
                                      ? `${eligibleCount} 张`
                                      : "0 张"}
                                  </span>
                                ) : definition.requiresBill && countsLoading ? (
                                  <span className="initiation-stage-count is-loading">
                                    统计中…
                                  </span>
                                ) : (
                                  <span className="initiation-stage-count is-stage">
                                    随时可办
                                  </span>
                                )}
                                {flowId && (
                                  <a
                                    className="initiation-card-flow-link initiation-quiet-action"
                                    href={`#business-flows?flow=${encodeURIComponent(flowId)}`}
                                    onClick={(event) => event.stopPropagation()}
                                    title={`查看 ${flowId} 完整报文时序`}
                                  >
                                    流程↗
                                  </a>
                                )}
                                <button
                                  type="button"
                                  className={`initiation-star-btn${
                                    starred
                                      ? " is-starred"
                                      : " initiation-quiet-action"
                                  }`}
                                  title={
                                    starred
                                      ? "取消常用置顶"
                                      : "收藏至常用快捷入口"
                                  }
                                  aria-label={
                                    starred
                                      ? `取消 ${definition.name} 常用置顶`
                                      : `将 ${definition.name} 置顶到常用快捷入口`
                                  }
                                  onClick={(event) =>
                                    toggleFavorite(definition.code, event)
                                  }
                                >
                                  {starred ? "★" : "☆"}
                                </button>
                              </div>
                            </article>
                          );
                        })}
                      </div>
                    )}
                  </section>
                );
              })}
            </div>
          ) : (
            <div className="initiation-empty-state">
              <p>当前筛选条件下没有匹配的业务。</p>
              <button
                type="button"
                className="ghost"
                onClick={() => {
                  setSearchKeyword("");
                  setActiveStage("all");
                  toggleOnlyEligible(false);
                }}
              >
                重置搜索与筛选
              </button>
            </div>
          )}
        </div>
      )}

      {business && (
        <div className="dialog-layer" role="presentation" onMouseDown={closeDialog}>
          <div
            className="dialog-card form-dialog-card business-initiation-dialog"
            role="dialog"
            aria-modal="true"
            aria-label={business.name}
            onMouseDown={(event) => event.stopPropagation()}
          >
            <div className="form-dialog-header">
              <div className="form-dialog-header-main">
                <span className="form-dialog-eyebrow">{business.messageCode}</span>
                <h2>{business.name}</h2>
                <p>{business.description}</p>
              </div>
              <button
                type="button"
                className="ghost form-dialog-close"
                onClick={closeDialog}
              >
                关闭
              </button>
            </div>

            <form className="form-dialog-form" onSubmit={submit}>
              <div className="form-dialog-body">
                {business.receiverMode === "ISSUE" ? (
                  <>
                    <div className="form-section">
                      <div className="form-section-head">
                        <span className="form-section-heading">
                          <span className="form-section-num is-primary">1</span>
                          <span className="form-section-title">票据参与方</span>
                        </span>
                        <span className="form-section-note">
                          出票人与收款人不可为同一企业
                        </span>
                      </div>
                      <div className="form-section-grid cols-3">
                        <FilterCombobox
                          id="initiation-initiator"
                          label="出票人（发起账户）*"
                          variant="dialog"
                          value={initiatorKey}
                          onChange={setInitiatorKey}
                          emptyLabel="请选择发起账户"
                          options={enterpriseAccounts.map(accountOption)}
                        />
                        <FilterCombobox
                          id="initiation-acceptor"
                          label="承兑人 *"
                          variant="dialog"
                          value={acceptorKey}
                          onChange={setAcceptorKey}
                          emptyLabel="请选择承兑人"
                          options={branchAccounts.map(accountOption)}
                        />
                        <FilterCombobox
                          id="initiation-payee"
                          label="收款人 *"
                          variant="dialog"
                          value={payeeKey}
                          onChange={setPayeeKey}
                          emptyLabel="请选择收款人"
                          options={payeeAccounts.map(accountOption)}
                        />
                      </div>
                    </div>

                    <div className="form-section is-white">
                      <div className="form-section-head">
                        <span className="form-section-heading">
                          <span className="form-section-num">2</span>
                          <span className="form-section-title">票面与流转要素</span>
                        </span>
                        <span className="form-section-note">
                          CPES 电票 ME02 · 标准金额 ¥0.01
                        </span>
                      </div>
                      <div className="form-section-grid cols-2">
                        <div className="dialog-field">
                          <div className="form-field-label-row">
                            <label htmlFor="initiation-amount">出票金额（元）*</label>
                            <div className="form-inline-chips">
                              <button
                                type="button"
                                className="form-inline-chip"
                                onClick={() => setAmount("1000.00")}
                              >
                                1千
                              </button>
                              <button
                                type="button"
                                className="form-inline-chip"
                                onClick={() => setAmount("10000.00")}
                              >
                                1万
                              </button>
                              <button
                                type="button"
                                className="form-inline-chip"
                                onClick={() => setAmount("100000.00")}
                              >
                                10万
                              </button>
                            </div>
                          </div>
                          <input
                            id="initiation-amount"
                            type="number"
                            min="0.01"
                            step="0.01"
                            value={amount}
                            onChange={(event) => setAmount(event.target.value)}
                            required
                          />
                        </div>

                        <div className="dialog-field">
                          <div className="form-field-label-row">
                            <label htmlFor="initiation-due-date">到期日 *</label>
                            <div className="form-inline-chips">
                              <button
                                type="button"
                                className="form-inline-chip"
                                onClick={() =>
                                  setDueDate(shiftDays(1, businessBaseDate))
                                }
                              >
                                明日
                              </button>
                              <button
                                type="button"
                                className="form-inline-chip"
                                onClick={() =>
                                  setDueDate(shiftDays(7, businessBaseDate))
                                }
                              >
                                +7天
                              </button>
                              <button
                                type="button"
                                className="form-inline-chip"
                                onClick={() =>
                                  setDueDate(plusMonths(1, businessBaseDate))
                                }
                              >
                                +1月
                              </button>
                              <button
                                type="button"
                                className="form-inline-chip"
                                onClick={() =>
                                  setDueDate(plusMonths(6, businessBaseDate))
                                }
                              >
                                +6月
                              </button>
                            </div>
                          </div>
                          <DatePicker
                            id="initiation-due-date"
                            value={dueDate}
                            required
                            clearable={false}
                            ariaLabel="到期日"
                            onChange={(nextDate) => {
                              setDueDate(nextDate);
                              setIssueSubmitLocked(false);
                            }}
                          />
                          {dueDateError && (
                            <small className="range-warn-hint" role="alert">
                              {dueDateError}
                            </small>
                          )}
                        </div>

                        <div className="dialog-field">
                          <span>分包标识</span>
                          <div
                            className="form-segmented"
                            role="radiogroup"
                            aria-label="分包标识"
                          >
                            <button
                              type="button"
                              role="radio"
                              aria-checked={splitFlag === "1"}
                              className={`form-seg-btn${
                                splitFlag === "1" ? " is-active" : ""
                              }`}
                              onClick={() => setSplitFlag("1")}
                            >
                              可分包（1）
                            </button>
                            <button
                              type="button"
                              role="radio"
                              aria-checked={splitFlag === "0"}
                              className={`form-seg-btn${
                                splitFlag === "0" ? " is-active" : ""
                              }`}
                              onClick={() => setSplitFlag("0")}
                            >
                              不可分包（0）
                            </button>
                          </div>
                          <small className="dialog-field-hint">
                            {splitFlag === "1"
                              ? "选此项后，后续背书/贴现/质押可按金额拆成多张子票分别办理。"
                              : "选此项后，后续只能整张原额流转，不允许拆包。"}
                          </small>
                        </div>

                        <div className="dialog-field">
                          <span>转让标记</span>
                          <div
                            className="form-segmented"
                            role="radiogroup"
                            aria-label="转让标记"
                          >
                            <button
                              type="button"
                              role="radio"
                              aria-checked={transferabilityMark === "EM00"}
                              className={`form-seg-btn${
                                transferabilityMark === "EM00" ? " is-active" : ""
                              }`}
                              onClick={() => setTransferabilityMark("EM00")}
                            >
                              可转让（EM00）
                            </button>
                            <button
                              type="button"
                              role="radio"
                              aria-checked={transferabilityMark === "EM01"}
                              className={`form-seg-btn${
                                transferabilityMark === "EM01" ? " is-active" : ""
                              }`}
                              onClick={() => setTransferabilityMark("EM01")}
                            >
                              不得转让（EM01）
                            </button>
                          </div>
                          <small className="dialog-field-hint">
                            {transferabilityMark === "EM00"
                              ? "收款人签收后可继续背书转让、贴现或质押。"
                              : "禁止背书转让，持票人只能持有到期收款（可在流通阶段撤销此标记）。"}
                          </small>
                        </div>
                      </div>
                    </div>
                  </>
                ) : (
                  <>
                    <div className="form-section">
                      <div className="form-section-head">
                        <span className="form-section-heading">
                          <span className="form-section-num is-primary">1</span>
                          <span className="form-section-title">
                            交易主体与目标票据
                          </span>
                        </span>
                        <span className="form-section-note">
                          {eligibleInitiatorsLoading
                            ? "正在筛选有可发起票据的账户…"
                            : eligibleInitiators.length > 0
                              ? `已自动过滤 · ${eligibleInitiators.length} 个可发起账户`
                              : "当前暂无符合条件的发起账户"}
                        </span>
                      </div>

                      <div className="form-section-grid cols-2">
                        <FilterCombobox
                          id="initiation-initiator"
                          label="发起账户 *"
                          variant="dialog"
                          value={initiatorKey}
                          onChange={(nextKey) => {
                            setAutoMatchedPackageNo("");
                            setInitiatorKey(nextKey);
                          }}
                          disabled={
                            eligibleInitiatorsLoading ||
                            eligibleInitiators.length === 0
                          }
                          emptyLabel={
                            eligibleInitiatorsLoading
                              ? "正在筛选可发起账户…"
                              : eligibleInitiators.length === 0
                                ? "当前暂无可发起该业务的账户"
                                : "请选择发起账户"
                          }
                          options={eligibleInitiators.map(accountOption)}
                        />

                        {business.receiverMode === "SELECT" ? (
                          <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
                            {business.code === "RECOURSE_NOTICE" && selectedBill && (
                              <div className="initiation-recourse-shields">
                                <div className="initiation-recourse-shields-head">
                                  <span>
                                    ⚖️ 推荐可追索盾牌快选
                                    {recourseMapData?.summary?.recourseScope === "OP01"
                                      ? "（OP01 有限追索）"
                                      : ""}
                                  </span>
                                  {recourseMapData?.backEndorsement?.currentlyBackEndorsed && (
                                    <span style={{ color: "#b91c1c", fontSize: 11 }}>
                                      ↺ 回头票受限已标注
                                    </span>
                                  )}
                                </div>
                                {recourseMapLoading ? (
                                  <span style={{ fontSize: 11.5, color: "#5f7285" }}>
                                    正在计算连带责任顺位…
                                  </span>
                                ) : recourseMapData?.shields?.length ? (
                                  <div className="initiation-recourse-shields-list">
                                    {recourseMapData.shields.map((shield) => {
                                      const matchedAccount = receiverOptions.find((acct) => {
                                        const chMatch =
                                          !shield.channelCode ||
                                          acct.channelCode === shield.channelCode;
                                        const codeMatch = [
                                          shield.initiationParticipantCode,
                                          shield.identifier,
                                          shield.participantCode,
                                        ]
                                          .filter(Boolean)
                                          .includes(acct.participantCode);
                                        return chMatch && codeMatch;
                                      });
                                      const matchedKey = matchedAccount
                                        ? accountKey(matchedAccount)
                                        : "";
                                      const isEligible = shield.status === "ELIGIBLE";
                                      const isSelected =
                                        Boolean(matchedKey) && receiverKey === matchedKey;
                                      if (isEligible) {
                                        return (
                                          <button
                                            key={shield.id}
                                            type="button"
                                            className={`initiation-shield-pill${
                                              isSelected ? " is-selected" : ""
                                            }`}
                                            disabled={!matchedKey}
                                            title={
                                              matchedKey
                                                ? `点击自动回填被追索人：${shield.name}（${shield.reason}）`
                                                : `${shield.name}：当前账户列表中未找到匹配发起账户`
                                            }
                                            onClick={() => {
                                              if (matchedKey) {
                                                setReceiverKey(matchedKey);
                                              }
                                            }}
                                          >
                                            <span>#{shield.priority}</span>
                                            <span>{shield.shortName || shield.name}</span>
                                            <span style={{ opacity: 0.85, fontSize: 10.5 }}>
                                              {shield.roleLabel?.split("（")[0]}
                                            </span>
                                          </button>
                                        );
                                      }
                                      return (
                                        <span
                                          key={shield.id}
                                          className={`initiation-shield-pill ${
                                            shield.status === "IN_PROGRESS"
                                              ? "is-active-recourse"
                                              : "is-restricted"
                                          }`}
                                          title={`${shield.name}（${shield.statusLabel}）：${shield.reason}`}
                                        >
                                          <span>
                                            {shield.status === "IN_PROGRESS"
                                              ? "追索中"
                                              : shield.status === "SETTLED"
                                                ? "已清偿"
                                                : "✕ 受限"}
                                          </span>
                                          <span>{shield.shortName || shield.name}</span>
                                        </span>
                                      );
                                    })}
                                  </div>
                                ) : (
                                  <span style={{ fontSize: 11.5, color: "#5f7285" }}>
                                    当前票据暂无可推荐的追索责任主体
                                  </span>
                                )}
                              </div>
                            )}
                            <FilterCombobox
                              id="initiation-receiver"
                              label={
                                business.code === "DISCOUNT"
                                  ? "贴入人（银行/财务公司）*"
                                  : business.code === "RECOURSE_NOTICE"
                                    ? "被追索人 *"
                                    : "接收方 *"
                              }
                              variant="dialog"
                              value={receiverKey}
                              onChange={setReceiverKey}
                              disabled={!selectedBill}
                              emptyLabel={
                                selectedBill
                                  ? business.code === "DISCOUNT"
                                    ? "请选择贴入银行/财务公司"
                                    : business.code === "RECOURSE_NOTICE"
                                      ? "请选择被追索人（或点击上方绿盾快选）"
                                      : "请选择接收方"
                                  : "请先选择票据"
                              }
                              options={receiverOptions.map(accountOption)}
                            />
                          </div>
                        ) : business.receiverMode === "EXCHANGE" ? (
                          <div className="dialog-field">
                            <span>接收方</span>
                            <div className="initiation-fixed-value is-auto">
                              <span>票交所（系统仿真端）</span>
                              <span className="initiation-fixed-badge">系统默认</span>
                            </div>
                          </div>
                        ) : (
                          <div className="dialog-field">
                            <span>接收方</span>
                            <div className="initiation-fixed-value is-auto">
                              <span>
                                {selectedBill?.receiverDisplayName ??
                                  (selectedBill?.receiverChannelCode
                                    ? `${selectedBill.receiverChannelCode}·${selectedBill.receiverParticipantCode}`
                                    : "选择票据后由系统确定")}
                              </span>
                              <span className="initiation-fixed-badge">自动匹配</span>
                            </div>
                          </div>
                        )}
                      </div>

                      {business.requiresBill && (
                        <FilterCombobox
                          id="initiation-bill"
                          label="目标票据 *"
                          variant="dialog"
                          value={billId}
                          onChange={(nextId) => {
                            setAutoMatchedPackageNo("");
                            setBillId(nextId);
                            const matched = bills.find(
                              (item) => billOptionKey(item) === String(nextId),
                            );
                            setSelectedBillSnapshot(matched ?? null);
                          }}
                          disabled={
                            !initiator ||
                            (!billSearchKeyword &&
                              !billsLoading &&
                              billsTotal === 0)
                          }
                          emptyLabel={
                            !initiator
                              ? "请先选择发起账户"
                              : billsLoading && !billSearchKeyword && bills.length === 0
                                ? "正在刷新票据候选…"
                                : !billSearchKeyword && billsTotal === 0
                                  ? "该账户暂无符合条件票据"
                                  : billsTotal > 0
                                    ? `请选择票据（共 ${billsTotal} 张，支持搜索）`
                                    : "请选择票据"
                          }
                          searchable
                          searchValue={billSearchKeyword}
                          onSearchChange={setBillSearchKeyword}
                          searchPlaceholder="搜索包号、金额、到期日（YYYY-MM-DD）或参与方…"
                          loading={billsLoading || billsLoadingMore}
                          totalCount={billsTotal}
                          hasMore={billsHasMore}
                          onLoadMore={loadMoreBills}
                          selectedOption={selectedBillOption}
                          options={billOptions}
                        />
                      )}

                      {autoMatchedPackageNo && selectedBill && (
                        <div className="initiation-auto-match-hint">
                          已自动带出并选中刚才操作的票据：{autoMatchedPackageNo}
                        </div>
                      )}

                      {selectedBill && (
                        <div className="initiation-bill-meta">
                          <span>
                            <b>票据包号</b>
                            {selectedBill.packageNo}
                          </span>
                          <span>
                            <b>
                              {SPLIT_BUSINESSES.includes(business.code)
                                ? "可发起区间"
                                : "子票区间"}
                            </b>
                            {selectedBill.availableSubrange ?? selectedBill.subrange}
                          </span>
                          <span>
                            <b>
                              {SPLIT_BUSINESSES.includes(business.code)
                                ? "可发起金额"
                                : "票面金额"}
                            </b>
                            ¥
                            {Number(
                              SPLIT_BUSINESSES.includes(business.code)
                                ? selectedBill.availableAmount ??
                                    selectedBill.faceAmount
                                : selectedBill.faceAmount,
                            ).toFixed(2)}
                          </span>
                          <span>
                            <b>出票人</b>
                            {selectedBill.drawerName ?? "-"}
                          </span>
                          <span>
                            <b>承兑人</b>
                            {selectedBill.acceptorName ?? "-"}
                          </span>
                          <span>
                            <b>收款人</b>
                            {selectedBill.payeeName ?? "-"}
                          </span>
                          {selectedBill.dueDate && (
                            <span>
                              <b>票面到期日</b>
                              {selectedBill.dueDate}
                            </span>
                          )}
                          {selectedBill.contextLabel && (
                            <span>
                              <b>业务上下文</b>
                              {selectedBill.contextLabel}
                            </span>
                          )}
                          {selectedBill.originalMessageId && (
                            <span>
                              <b>关联原报文 ID</b>
                              <span className="mono">{selectedBill.originalMessageId}</span>
                            </span>
                          )}
                        </div>
                      )}
                    </div>

                    {selectedBill &&
                      (business.code === "PROMPT_PAYMENT" ||
                        business.code === "RECOURSE_SETTLEMENT" ||
                        business.code === "RECOURSE_NOTICE" ||
                        business.code === "BILL_FREEZE" ||
                        business.code === "GENERAL_CANCEL") && (
                        <div className="form-section is-white">
                          <div className="form-section-head">
                            <span className="form-section-heading">
                              <span className="form-section-num">2</span>
                              <span className="form-section-title">业务专项参数</span>
                            </span>
                            <span className="form-section-note">
                              按所选报文协议规范组装对应字段
                            </span>
                          </div>
                          <div className="form-section-grid cols-2">
                            {(business.code === "PROMPT_PAYMENT" ||
                              business.code === "RECOURSE_SETTLEMENT") && (
                              <div className="dialog-field">
                                <span>结算方式 *</span>
                                <div className="form-segmented" role="radiogroup" aria-label="结算方式">
                                  <button
                                    type="button"
                                    className={`form-segmented-btn${settlementMode === "ST01" ? " is-active" : ""}`}
                                    aria-pressed={settlementMode === "ST01"}
                                    onClick={() => setSettlementMode("ST01")}
                                  >
                                    <strong>ST01 · 线上清算</strong>
                                    <small>DVP 票款对付</small>
                                  </button>
                                  <button
                                    type="button"
                                    className={`form-segmented-btn${settlementMode === "ST02" ? " is-active" : ""}`}
                                    aria-pressed={settlementMode === "ST02"}
                                    onClick={() => setSettlementMode("ST02")}
                                  >
                                    <strong>ST02 · 线下清算</strong>
                                    <small>FOP 纯票过户</small>
                                  </button>
                                </div>
                                <small className="dialog-field-hint">
                                  {settlementMode === "ST01"
                                    ? "资金经票交所线上票款对付清算，受清算窗口与节假日限制。"
                                    : "资金由双方线下自行划转，票据纯过户，周末和节假日也可办理。"}
                                </small>
                              </div>
                            )}
                            {business.code === "RECOURSE_NOTICE" && (
                              <div className="dialog-field">
                                <span>追索类型 *</span>
                                <div className="form-segmented" role="radiogroup" aria-label="追索类型">
                                  <button
                                    type="button"
                                    className={`form-segmented-btn${businessCategory === "BC14" ? " is-active" : ""}`}
                                    aria-pressed={businessCategory === "BC14"}
                                    onClick={() => setBusinessCategory("BC14")}
                                  >
                                    <strong>BC14 · 拒付追索</strong>
                                    <small>到期拒付后追索</small>
                                  </button>
                                  <button
                                    type="button"
                                    className={`form-segmented-btn${businessCategory === "BC15" ? " is-active" : ""}`}
                                    aria-pressed={businessCategory === "BC15"}
                                    onClick={() => setBusinessCategory("BC15")}
                                  >
                                    <strong>BC15 · 非拒付追索</strong>
                                    <small>承兑人破产等场景</small>
                                  </button>
                                </div>
                                <small className="dialog-field-hint">
                                  {businessCategory === "BC14"
                                    ? "适用于票据到期提示付款遭拒付后，向前手追讨票款。"
                                    : "适用于票据尚未到期，但承兑人破产或被责令终止业务时提前追索。"}
                                </small>
                              </div>
                            )}
                            {business.code === "BILL_FREEZE" && (
                              <div className="dialog-field">
                                <span>冻结/解冻登记类型 *</span>
                                <div className="form-segmented" role="radiogroup" aria-label="冻结或解冻登记类型">
                                  <button
                                    type="button"
                                    className={`form-segmented-btn${freezeAction === "ST01" ? " is-active" : ""}`}
                                    aria-pressed={freezeAction === "ST01"}
                                    onClick={() => setFreezeAction("ST01")}
                                  >
                                    <strong>ST01 · 司法冻结</strong>
                                    <small>置为 RS03 冻结态</small>
                                  </button>
                                  <button
                                    type="button"
                                    className={`form-segmented-btn${freezeAction === "ST02" ? " is-active" : ""}`}
                                    aria-pressed={freezeAction === "ST02"}
                                    onClick={() => setFreezeAction("ST02")}
                                  >
                                    <strong>ST02 · 解除冻结</strong>
                                    <small>恢复 RS00 正常态</small>
                                  </button>
                                </div>
                                <small className="dialog-field-hint">
                                  {freezeAction === "ST01"
                                    ? "提交后该票将进入冻结状态，暂停背书、贴现、提示付款等一切流转。"
                                    : "提交后解除司法冻结，恢复正常可流通与到期清偿状态。"}
                                </small>
                              </div>
                            )}
                            {business.code === "GENERAL_CANCEL" && (
                              <label className="dialog-field" htmlFor="initiation-cancel-note">
                                <span>撤销原因说明（最多 150 字）</span>
                                <input
                                  id="initiation-cancel-note"
                                  type="text"
                                  maxLength={150}
                                  value={cancelNote}
                                  onChange={(event) => setCancelNote(event.target.value)}
                                  placeholder="填写撤销备注（写入 CIM.002 Note 节点）"
                                />
                                <small className="dialog-field-hint">
                                  已输入 {cancelNote.length} / 150 字
                                </small>
                              </label>
                            )}
                          </div>
                        </div>
                      )}

                    {(SPLIT_BUSINESSES.includes(business.code) ||
                      business.requiresDiscountRate) &&
                      selectedBill && (
                        <div className="form-section is-white">
                          <div className="form-section-head">
                            <span className="form-section-heading">
                              <span className="form-section-num">2</span>
                              <span className="form-section-title">
                                {business.requiresDiscountRate
                                  ? "拆包金额与贴现定价"
                                  : "交易金额（支持拆包）"}
                              </span>
                            </span>
                            <span className="form-section-note">
                              须为标准金额 ¥
                              {Number(selectedBill.standardAmount ?? 0.01).toFixed(2)}{" "}
                              整数倍 · 自动取低序号区间
                            </span>
                          </div>
                          <div
                            className={`form-section-grid ${
                              SPLIT_BUSINESSES.includes(business.code) &&
                              business.requiresDiscountRate
                                ? "cols-2"
                                : "cols-1"
                            }`}
                          >
                            {SPLIT_BUSINESSES.includes(business.code) && (
                              <div className="dialog-field">
                                <div className="form-field-label-row">
                                  <label htmlFor="initiation-deal-amount">
                                    交易金额（元）*
                                  </label>
                                  {isBillSplittable(selectedBill) ? (
                                    <div className="form-inline-chips">
                                      <button
                                        type="button"
                                        className="form-inline-chip"
                                        onClick={() => {
                                          const maxAmt = Number(
                                            selectedBill.availableAmount ??
                                              selectedBill.faceAmount,
                                          );
                                          const std =
                                            Number(selectedBill.standardAmount ?? 0.01) ||
                                            0.01;
                                          const half = Math.max(
                                            std,
                                            Math.floor(maxAmt / 2 / std) * std,
                                          );
                                          setDealAmount(half.toFixed(2));
                                        }}
                                      >
                                        拆一半 50%
                                      </button>
                                      <button
                                        type="button"
                                        className="form-inline-chip"
                                        onClick={() =>
                                          setDealAmount(
                                            Number(
                                              selectedBill.availableAmount ??
                                                selectedBill.faceAmount,
                                            ).toFixed(2),
                                          )
                                        }
                                      >
                                        整包全额
                                      </button>
                                    </div>
                                  ) : (
                                    <span className="form-rate-preview">
                                      不可分包 · 仅限全额办理
                                    </span>
                                  )}
                                </div>
                                <input
                                  id="initiation-deal-amount"
                                  type="number"
                                  min="0.01"
                                  max={Number(
                                    selectedBill.availableAmount ??
                                      selectedBill.faceAmount,
                                  ).toFixed(2)}
                                  step="0.01"
                                  value={dealAmount}
                                  readOnly={!isBillSplittable(selectedBill)}
                                  onChange={(event) =>
                                    setDealAmount(event.target.value)
                                  }
                                  required
                                />
                              </div>
                            )}

                            {business.requiresDiscountRate && (
                              <div className="dialog-field">
                                <div className="form-field-label-row">
                                  <label htmlFor="initiation-discount-rate">
                                    贴现年利率（0–1 小数）*
                                  </label>
                                  <span className="form-rate-preview">
                                    ≈{" "}
                                    {String(discountRate ?? "").trim() !== "" &&
                                    Number.isFinite(Number(discountRate))
                                      ? `${(Number(discountRate) * 100).toFixed(2)}%`
                                      : "-"}
                                  </span>
                                </div>
                                <input
                                  id="initiation-discount-rate"
                                  type="number"
                                  min="0"
                                  max="0.9999"
                                  step="0.0001"
                                  value={discountRate}
                                  onChange={(event) =>
                                    setDiscountRate(event.target.value)
                                  }
                                  required
                                />
                              </div>
                            )}
                          </div>

                          {(splitPreview || discountPreview) && (
                            <div className="initiation-calc-preview">
                              {splitPreview && (
                                <div className="initiation-calc-row">
                                  <span>
                                    <b>拆包试算</b>
                                    {splitPreview.isFull ? (
                                      <>整包全额 ¥{splitPreview.dealAmt.toFixed(2)}（无剩余）</>
                                    ) : (
                                      <>
                                        本次拆出 <strong>¥{splitPreview.dealAmt.toFixed(2)}</strong>
                                        {" · "}剩余可发起 <strong>¥{splitPreview.remainingAmt.toFixed(2)}</strong>
                                      </>
                                    )}
                                  </span>
                                  {splitPreview.slicedSubrange && (
                                    <span className="mono">
                                      本次区间：{splitPreview.slicedSubrange}
                                    </span>
                                  )}
                                </div>
                              )}
                              {discountPreview && (
                                <TradeFormulaAbacus
                                  title="贴现定价双色实时算盘"
                                  basisLabel={`计息 ${discountPreview.days} 天${
                                    discountPreview.dueDate
                                      ? `（至 ${discountPreview.dueDate}）`
                                      : ""
                                  }`}
                                  principalAmount={
                                    discountPreview.settlement + discountPreview.interest
                                  }
                                  payInt={discountPreview.interest}
                                  setAmt={discountPreview.settlement}
                                  rate={Number(discountRate)}
                                  days={discountPreview.days}
                                  yearDays={DISCOUNT_YEAR_DAYS}
                                  principalLabel="贴现金额"
                                  rateLabel="贴现年利率"
                                  daysLabel="贴现计息期"
                                  fieldTargets={{
                                    principal: "initiation-deal-amount",
                                    rate: "initiation-discount-rate",
                                  }}
                                />
                              )}
                            </div>
                          )}
                        </div>
                      )}
                  </>
                )}

                {formError && <p className="form-error">{formError}</p>}

                {result && result.stages ? (
                  <div className={`initiation-result ${statusClass(result.status)}`}>
                    <strong>
                      {result.status === "COMPLETED"
                        ? "三合一出票已完成"
                        : `流程状态：${initiationStatusLabel(result.status)}`}
                    </strong>
                    <span>票据包号：{result.resolvedPackageNo || result.packageNo || "-"}</span>
                    <span>{result.message}</span>
                    <div className="initiation-stages">
                      {result.stages.map((stage, index) => (
                        <div
                          key={stage.code}
                          className={`initiation-stage ${statusClass(stage.status)}`}
                        >
                          <span className="initiation-stage-index">{index + 1}</span>
                          <div>
                            <strong>{stage.name}</strong>
                            <small>{stage.messageCode ?? "等待发起"}</small>
                            {stage.resultMessage && (
                              <small className="initiation-stage-message">
                                {stage.resultMessage}
                              </small>
                            )}
                          </div>
                          <span className="initiation-stage-status">
                            {initiationStatusLabel(stage.status)}
                          </span>
                        </div>
                      ))}
                    </div>
                    <small>
                      内部渠道会连续完成三阶段；外部渠道受理后停在等待状态，可在报文查询和异步下行页查看后续应答。
                    </small>
                    <div className="initiation-result-links">
                      {result.resolvedPackageNo && (
                        <>
                          <a
                            className="ghost button-link"
                            href={`#bills?packageNo=${encodeURIComponent(result.resolvedPackageNo)}`}
                            onClick={closeDialog}
                          >
                            查看票据 →
                          </a>
                          <a
                            className="ghost button-link"
                            href={`#messages?packageNo=${encodeURIComponent(result.resolvedPackageNo)}`}
                            onClick={closeDialog}
                          >
                            查看报文 →
                          </a>
                          <a
                            className="ghost button-link"
                            href={`#downlinks?packageNo=${encodeURIComponent(result.resolvedPackageNo)}`}
                            onClick={closeDialog}
                          >
                            异步下行 →
                          </a>
                        </>
                      )}
                      {(NEXT_STEP_SUGGESTIONS[business?.code] ?? []).map((nextCode) => {
                        const nextDef = definitions.find((item) => item.code === nextCode);
                        if (!nextDef) return null;
                        return (
                          <button
                            key={nextCode}
                            type="button"
                            className="ghost"
                            onClick={() =>
                              openBusiness(nextDef, {
                                initiatorKey: resolveNextInitiatorKey(
                                  business?.code,
                                  result,
                                ),
                                packageNo: result.resolvedPackageNo,
                              })
                            }
                          >
                            继续发起：{nextDef.name} →
                          </button>
                        );
                      })}
                    </div>
                  </div>
                ) : result && (
                  <div className={`initiation-result ${statusClass(result.status)}`}>
                    <strong>
                      {result.status === "COMPLETED"
                        ? "业务已进入处理链路"
                        : `处理状态：${initiationStatusLabel(result.status)}`}
                    </strong>
                    <span>
                      {result.messageInstanceId && onOpenMessage ? (
                        <button
                          type="button"
                          className="link-button mono"
                          onClick={() => {
                            const id = result.messageInstanceId;
                            closeDialog();
                            onOpenMessage(id);
                          }}
                        >
                          查看报文实例 #{result.messageInstanceId} →
                        </button>
                      ) : (
                        `报文实例 #${result.messageInstanceId ?? "-"}`
                      )}
                    </span>
                    <span>{result.messageCode}</span>
                    {result.resolvedPackageNo && (
                      <span>票据包号：{result.resolvedPackageNo}</span>
                    )}
                    <span>{result.resultMessage ?? result.message ?? ""}</span>
                    <div className="initiation-result-links">
                      {result.resolvedPackageNo && (() => {
                        const linkParams = new URLSearchParams({
                          packageNo: result.resolvedPackageNo,
                        });
                        appendSubrangeParams(
                          linkParams,
                          result.resolvedSubrange ?? result.subrange,
                        );
                        const queryStr = linkParams.toString();
                        return (
                          <>
                            <a
                              className="ghost button-link"
                              href={`#bills?${queryStr}`}
                              onClick={closeDialog}
                            >
                              查看票据 →
                            </a>
                            <a
                              className="ghost button-link"
                              href={`#messages?${queryStr}`}
                              onClick={closeDialog}
                            >
                              查看报文 →
                            </a>
                            <a
                              className="ghost button-link"
                              href={`#downlinks?${queryStr}`}
                              onClick={closeDialog}
                            >
                              异步下行 →
                            </a>
                          </>
                        );
                      })()}
                      {["PENDING", "APPLICATION_ACCEPTED"].includes(result.status) && (
                        <a
                          className="ghost button-link"
                          href="#response-policies"
                          onClick={closeDialog}
                        >
                          人工应答待办 →
                        </a>
                      )}
                      {(NEXT_STEP_SUGGESTIONS[business?.code] ?? []).map((nextCode) => {
                        const nextDef = definitions.find((item) => item.code === nextCode);
                        if (!nextDef) return null;
                        return (
                          <button
                            key={nextCode}
                            type="button"
                            className="ghost"
                            onClick={() =>
                              openBusiness(nextDef, {
                                initiatorKey: resolveNextInitiatorKey(
                                  business?.code,
                                  result,
                                ),
                                packageNo: result.resolvedPackageNo,
                              })
                            }
                          >
                            继续发起：{nextDef.name} →
                          </button>
                        );
                      })}
                    </div>
                    <small>
                      {business?.code === "BILL_WITHDRAW"
                        ? "出票人为系统内默认模拟机构时本机处理；机构 A 或外部渠道会生成下行任务，实际发送结果请到异步下行页查看。"
                        : "接收方为内部虚拟渠道时本机处理；外部渠道的实际下行结果请到异步下行页查看。"}
                    </small>
                    {business?.requiresBill && (
                      <small className="initiation-result-refresh">
                        已刷新票据候选，请重新选择票据和交易金额后再发起。
                      </small>
                    )}
                  </div>
                )}
              </div>

              <div className="form-dialog-footer">
                <span
                  className={`form-dialog-footer-hint${
                    submitHint ? " is-warn" : ""
                  }`}
                >
                  {submitHint
                    ? submitHint
                    : initiator && business.code === "BILL_WITHDRAW"
                      ? initiator.internal
                        ? "提交后：出票人属于模拟器内部主体，撤票将立即在本机完成，不发外部回调。"
                        : "提交后：出票人属于外部渠道，系统将向外部推送撤票通知，可在「异步下行」查看。"
                      : business.receiverMode === "SELECT" && accountMap[receiverKey]
                        ? accountMap[receiverKey].internal
                          ? "提交后：接收方为模拟器内部虚拟主体，将按「默认应答策略」自动签收或处理。"
                          : "提交后：接收方为外部渠道，将发送真实异步下行报文并等待外部系统回复签收。"
                        : "说明：接收方为内部虚拟主体时自动处理，为外部渠道时发出真实异步下行等待外部签收"}
                </span>
                <div className="dialog-actions">
                  <button type="button" className="ghost" onClick={closeDialog}>
                    {issueSubmitLocked && business.receiverMode === "ISSUE"
                      ? "关闭"
                      : "取消"}
                  </button>
                  {issueSubmitLocked && business.receiverMode === "ISSUE" ? (
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => {
                        setIssueSubmitLocked(false);
                        setResult(null);
                        setFormError("");
                      }}
                    >
                      继续再出一笔
                    </button>
                  ) : (
                    <button
                      type="submit"
                      className="dialog-confirm"
                      disabled={!canSubmit || submitting}
                    >
                      {submitting ? "发起中…" : "发起业务"}
                    </button>
                  )}
                </div>
              </div>
            </form>
          </div>
        </div>
      )}
    </section>
  );
}
