import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { ChannelDiagnostics } from "../components/ChannelDiagnostics";
import { ReturnPill } from "../components/ReturnNavigation";
import "../styles/subjects.css";
import {
  EMPTY_EVENT_FILTERS,
  EMPTY_SUBJECT_FILTERS,
} from "../constants/filters";
import { BranchParticipantsTab } from "./subjects/BranchParticipantsTab";
import { ChannelRelationsTab } from "./subjects/ChannelRelationsTab";
import { EnterpriseDetailDrawer } from "./subjects/EnterpriseDetailDrawer";
import { EnterpriseMasterTab } from "./subjects/EnterpriseMasterTab";
import { MasterHistoryTab } from "./subjects/MasterHistoryTab";
import { MemUplinkDialog } from "./subjects/MemUplinkDialog";
import { SettlementAccountsTab } from "./subjects/SettlementAccountsTab";
import {
  checkEarlyBirdAchievement,
  recordAchievementStep,
} from "../utils/achievements";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import {
  buildBranchParticipantXml,
  buildEnterpriseParticipantXml,
  CHANNEL_STATUS_LABELS,
  CHANNEL_TYPE_LABELS,
  copyTextToClipboard,
  PLATFORM_CHANNEL_TYPES,
  SESSION_STATUS_LABELS,
} from "./subjects/subjectLabels";
import { TicketAccountsTab } from "./subjects/TicketAccountsTab";

const LAUNCH_STRIP_STORAGE_KEY = "subjects-mem-launch-collapsed";

const MEM_LAUNCH_ACTIONS = [
  {
    kind: "channel",
    code: "MEM001",
    fullCode: "MEM.001.002",
    title: "渠道信息通知",
    compactTitle: "渠道广播",
    dirLabel: "全市场广播",
    description: "新增或修改业务办理渠道主数据，接收方固定 999999 全市场广播",
    tooltip: "填写被变更渠道信息，向全市场 999999 广播 MEM.001.002",
    guide: "mem001",
  },
  {
    kind: "branch",
    code: "MEM002",
    fullCode: "MEM.002.002",
    title: "机构参与者通知",
    compactTitle: "机构广播",
    dirLabel: "全市场广播",
    description: "场务创建或修改 9 位机构参与者公开主数据，接收方固定 999999 广播",
    tooltip: "填写机构参与者公开信息，向全市场 999999 广播 MEM.002.002",
    guide: "mem002",
  },
  {
    kind: "trader",
    code: "MEM003",
    fullCode: "MEM.003.002",
    title: "交易员信息通知",
    compactTitle: "交易员广播",
    dirLabel: "非平台广播",
    description: "创建或修改机构交易员用户，接收方 999999 广播给非平台直连渠道",
    tooltip: "填写交易员信息，向非平台直连渠道广播 MEM.003.002",
    guide: "mem003",
  },
  {
    kind: "relation",
    code: "MEM004",
    fullCode: "MEM.004.002",
    title: "机构承接关系通知",
    compactTitle: "承接关系广播",
    dirLabel: "全市场广播",
    description: "新增、变更或撤销 9 位机构承接关系（CC00/01/02），全市场 999999 广播",
    tooltip: "填写原机构与承接机构关系，向全市场 999999 广播 MEM.004.002",
    guide: "mem004",
  },
  {
    kind: "branchUnicast",
    code: "MEM005",
    fullCode: "MEM.005.002",
    title: "创建修改机构通知",
    compactTitle: "机构定向",
    dirLabel: "所属渠道定向",
    dirTone: "status-info",
    description: "向所属渠道定向下发含内部账户/管理员全量机构数据，可联动广播 MEM002",
    tooltip: "向机构所属渠道定向发送 MEM.005.002，并可联动广播 MEM.002.002",
    guide: "mem005",
  },
  {
    kind: "uplinkMem006",
    code: "MEM006",
    fullCode: "MEM.006.001",
    title: "机构信息维护申请",
    compactTitle: "机构维护",
    dirLabel: "渠道上行",
    dirTone: "status-pending",
    description: "模拟渠道上送机构参与者局部信息维护申请，走统一入站并联动下发 MEM005/002",
    tooltip: "组装并上送 MEM.006.001 机构参与者信息维护申请（up XSD）",
    guide: "mem006",
  },
  {
    kind: "uplinkMem007",
    code: "MEM007",
    fullCode: "MEM.007.001",
    title: "企业信息维护申请",
    compactTitle: "企业报备/维护",
    dirLabel: "渠道上行",
    dirTone: "status-pending",
    description: "模拟银行/非银/供应链渠道上送企业新增（CC00）、分项维护（CC01）或注销（CC02）",
    tooltip: "组装并上送 MEM.007.001 企业参与者信息维护申请（up XSD）",
    guide: "mem007",
  },
];

function readLaunchStripCollapsed() {
  try {
    return window.localStorage.getItem(LAUNCH_STRIP_STORAGE_KEY) === "1";
  } catch {
    return false;
  }
}

const TABS = [
  {
    id: "master",
    label: "企业信息报备",
    description:
      "按渠道、名称、信用代码查询 MEM.007 企业主数据；悬浮一键复制标识，点击行滑出分段详情、准入体检与 XML 片段",
  },
  {
    id: "ticket",
    label: "票据账户",
    description:
      "分页查询企业票据账户、所属企业与有效期；点击记录可回到企业报备定位高亮并展开完整主数据",
  },
  {
    id: "settlement",
    label: "结算账户",
    description:
      "查询企业结算账户、开户行、账户类型和状态；点击记录滑出账户与代理人详情",
  },
  {
    id: "channel",
    label: "渠道与承接关系",
    description:
      "五维健康矩阵核对渠道主数据、CCM013 证书、CCM005 登录会话、PKM 公钥和 CCM014 运行状态，并管理机构承接关系",
  },
  {
    id: "branch",
    label: "机构参与者",
    description:
      "按渠道、9 位机构号、机构名称与状态检索 MEM.002 机构参与者主数据；点击行滑出完整身份、交易/托管账户、下属交易员与承接关系",
  },
  {
    id: "history",
    label: "变更历史",
    description:
      "查看 MEM 主数据新增、修改、注销事件，支持「仅看变更字段」去噪与一键追溯来源报文",
  },
];

export function SubjectsPage({
  activeTab: controlledTab,
  onTabChange,
  linkedChannel,
  businessDate,
  systemStatus = "SS00",
  onRefreshSubjects,
  onOpenMessage,
  subjectFilters,
  updateSubjectFilter,
  setSubjectFilters,
  applySubjectChannelFilter,
  applySubjectQuickFilter,
  resetSubjectFilters,
  settlementAccountFilters,
  updateSettlementAccountFilter,
  setSettlementAccountFilters,
  subjectPage,
  subjectPageSize,
  setSubjectPage,
  setSubjectPageSize,
  subjectTotal,
  settlementAccountPage,
  settlementAccountPageSize,
  setSettlementAccountPage,
  setSettlementAccountPageSize,
  settlementAccountTotal,
  ticketAccountFilters,
  updateTicketAccountFilter,
  setTicketAccountFilters,
  ticketAccountPage,
  ticketAccountPageSize,
  setTicketAccountPage,
  setTicketAccountPageSize,
  ticketAccountTotal,
  eventFilters,
  updateEventFilter,
  setEventFilters,
  eventPage,
  eventPageSize,
  setEventPage,
  setEventPageSize,
  eventTotal,
  eventMessageCodes,
  subjectStats,
  businessEntities,
  loading,
  sendSubjectNotification,
  deleteEnterpriseRecord,
  enterpriseDetail,
  enterpriseDetailLoading,
  loadEnterpriseDetail,
  clearEnterpriseDetail,
  highlightedRowKey = null,
}) {
  const [uncontrolledTab, setUncontrolledTab] = useState("master");
  const activeTab = controlledTab ?? uncontrolledTab;
  const setActiveTab = useCallback(
    (next) => {
      if (onTabChange) onTabChange(next);
      else setUncontrolledTab(next);
    },
    [onTabChange],
  );

  const [focusedEnterpriseId, setFocusedEnterpriseId] = useState(null);
  const [selectedSettlementId, setSelectedSettlementId] = useState(null);
  const [branchChannelFilter, setBranchChannelFilter] = useState({
    channelCode: "",
    seq: 0,
  });
  const [branchFocusTarget, setBranchFocusTarget] = useState({
    branchKey: "",
    seq: 0,
  });
  const [sessionByChannel, setSessionByChannel] = useState({});
  const [readiness, setReadiness] = useState({ gates: {}, channels: {} });
  const [readinessError, setReadinessError] = useState("");
  const [sessionLoading, setSessionLoading] = useState(false);
  const [sessionError, setSessionError] = useState("");
  const [sessionNotice, setSessionNotice] = useState("");
  const [sessionBusy, setSessionBusy] = useState("");
  const [diagnosticChannel, setDiagnosticChannel] = useState(linkedChannel);
  const [diagnosticRefresh, setDiagnosticRefresh] = useState(0);
  const [xmlPreview, setXmlPreview] = useState(null);
  const [uplinkDialogMode, setUplinkDialogMode] = useState(null);
  const [launchStripCollapsed, setLaunchStripCollapsed] = useState(
    readLaunchStripCollapsed,
  );
  const [tabReturn, setTabReturn] = useState(null);

  const jumpToTab = useCallback(
    (targetTab) => {
      if (activeTab && activeTab !== targetTab) {
        const sourceTab = TABS.find((t) => t.id === activeTab);
        setTabReturn({
          tab: activeTab,
          label: sourceTab?.label ?? activeTab,
        });
      }
      setActiveTab(targetTab);
    },
    [activeTab, setActiveTab],
  );

  const toggleLaunchStrip = useCallback(() => {
    setLaunchStripCollapsed((current) => {
      const next = !current;
      try {
        window.localStorage.setItem(LAUNCH_STRIP_STORAGE_KEY, next ? "1" : "0");
      } catch {
        // 忽略无痕模式或受限环境下的存储异常
      }
      return next;
    });
  }, []);

  useEffect(() => {
    setSessionError("");
    setSessionNotice("");
  }, [activeTab, enterpriseDetail?.enterprise?.id, enterpriseDetail?.id]);

  useEffect(() => {
    if (linkedChannel) {
      setActiveTab("channel");
      setDiagnosticChannel(linkedChannel);
    }
  }, [linkedChannel, setActiveTab]);

  const showCopyToast = useCallback((message) => {
    emitAppEvent(APP_EVENTS.NOTIFY, { message });
  }, []);

  const handleCopy = useCallback(
    async (value, label = "内容") => {
      const ok = await copyTextToClipboard(value);
      showCopyToast(ok ? `已复制${label}：${value}` : `复制${label}失败`);
    },
    [showCopyToast],
  );

  const channels = businessEntities.channels ?? [];
  const branches = businessEntities.branches ?? [];
  const traders = businessEntities.traders ?? [];
  const relations = businessEntities.relations ?? [];
  const enterprises = businessEntities.enterprises ?? [];
  const enterpriseTicketAccounts =
    businessEntities.enterpriseTicketAccounts ?? {};
  const enterpriseStatusSummary =
    businessEntities.enterpriseStatusSummary ?? {};
  const settlementAccounts = businessEntities.settlementAccounts ?? [];
  const ticketAccounts = businessEntities.ticketAccounts ?? [];
  const events = businessEntities.events ?? [];

  const channelByCode = useMemo(
    () => new Map(channels.map((channel) => [channel.channelCode, channel])),
    [channels],
  );
  const branchNameByCode = useMemo(
    () =>
      new Map(
        branches.map((branch) => [
          branch.participantCode,
          branch.fullNameZh || branch.shortNameZh || branch.participantCode,
        ]),
      ),
    [branches],
  );
  const enterpriseById = useMemo(
    () => new Map(enterprises.map((enterprise) => [enterprise.id, enterprise])),
    [enterprises],
  );
  const businessChannels = useMemo(
    () =>
      channels.filter(
        (channel) =>
          channel.channelCode !== "000000" && channel.channelType !== "EXCHANGE",
      ),
    [channels],
  );

  const loadChannelReadiness = useCallback(async () => {
    setSessionLoading(true);
    setSessionError("");
    setReadinessError("");
    try {
      const [sessionsRes, readinessRes] = await Promise.all([
        fetch("/api/channel-sessions"),
        fetch("/api/channel-sessions/readiness"),
      ]);
      if (sessionsRes.ok) {
        const body = await sessionsRes.json();
        const next = {};
        (Array.isArray(body) ? body : []).forEach((session) => {
          if (session?.channelCode) next[session.channelCode] = session;
        });
        setSessionByChannel(next);
      } else {
        const body = await sessionsRes.json().catch(() => ({}));
        throw new Error(body.message ?? "加载渠道会话失败");
      }
      if (readinessRes.ok) {
        const readyBody = await readinessRes.json();
        setReadiness({
          gates: readyBody?.gates ?? {},
          channels: readyBody?.channels ?? {},
        });
      } else {
        const readyBody = await readinessRes.json().catch(() => ({}));
        setReadinessError(
          readyBody.message ?? `渠道健康状态读取失败（HTTP ${readinessRes.status}）`,
        );
      }
      setDiagnosticRefresh((count) => count + 1);
    } catch (error) {
      setSessionError(error.message);
      setReadinessError(error.message || "渠道健康状态读取失败");
    } finally {
      setSessionLoading(false);
    }
  }, []);

  useEffect(() => {
    loadChannelReadiness();
  }, [loadChannelReadiness]);

  useEffect(() => {
    const handleRefresh = () => {
      loadChannelReadiness();
    };
    window.addEventListener("subjects-refresh", handleRefresh);
    return () => window.removeEventListener("subjects-refresh", handleRefresh);
  }, [loadChannelReadiness]);

  const sessionStatusOf = (channelCode) =>
    readiness?.channels?.[channelCode]?.sessionStatus ??
    sessionByChannel[channelCode]?.sessionStatus ??
    "LOGGED_OUT";

  const sessionLabelOf = (channelCode) =>
    SESSION_STATUS_LABELS[sessionStatusOf(channelCode)] ?? "已退出";

  const handleChannelAction = async (channelCode, action) => {
    const busyKey = `${channelCode}-${action}`;
    setSessionBusy(busyKey);
    setSessionError("");
    setSessionNotice("");
    try {
      const response = await fetch(`/api/channel-sessions/${action}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ channelCode }),
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(
          body.message ?? `${action === "login" ? "登录" : "退出"}失败`,
        );
      }
      const code = body.ccm006ProcessCode ?? "-";
      const message = body.ccm006ProcessMessage ?? body.resultMessage ?? "";
      if (body.status && body.status !== "COMPLETED") {
        setSessionError(
          `${action === "login" ? "登录" : "退出"}被拒绝：${code} ${message}`.trim(),
        );
      } else {
        const msg = `${action === "login" ? "登录" : "退出"}已处理：${code} ${message}`.trim();
        setSessionNotice(msg);
        showCopyToast(`渠道 ${channelCode} ${action === "login" ? "已登录" : "已退出"}`);
        if (action === "login") {
          recordAchievementStep(
            "security-gate-master",
            "login",
            `渠道 ${channelCode} 通过 CCM.005 登录`,
          );
          checkEarlyBirdAchievement(`渠道 ${channelCode} 登录`);
        }
      }
      await loadChannelReadiness();
    } catch (error) {
      setSessionError(error.message);
    } finally {
      setSessionBusy("");
    }
  };

  const fetchEnterpriseFocusPage = async (enterpriseId, filters) => {
    const params = new URLSearchParams({
      page: "0",
      size: String(subjectPageSize),
      scope: "master",
      focusEnterpriseId: String(enterpriseId),
    });
    Object.entries(filters).forEach(([name, value]) => {
      const normalized = String(value ?? "").trim();
      if (normalized) params.set(name, normalized);
    });
    const response = await fetch(
      `/api/business-entities/page?${params.toString()}`,
    );
    if (!response.ok) return null;
    return response.json();
  };

  const openEnterpriseSeqRef = useRef(0);

  const openEnterprise = async (enterpriseId, focus = null) => {
    const seq = ++openEnterpriseSeqRef.current;
    jumpToTab("master");
    loadEnterpriseDetail(enterpriseId);
    if (!focus?.locateInList) return;
    setFocusedEnterpriseId(enterpriseId);
    try {
      let snapshot = await fetchEnterpriseFocusPage(enterpriseId, subjectFilters);
      if (seq !== openEnterpriseSeqRef.current || !snapshot) return;
      if (snapshot.focusEnterpriseFound) {
        setSubjectPage(snapshot.focusEnterprisePage ?? 0);
        return;
      }
      // 立即同步清空筛选与已生效筛选，不再依赖硬编码 setTimeout 等待防抖。
      if (resetSubjectFilters) {
        resetSubjectFilters();
      } else {
        setSubjectFilters({ ...EMPTY_SUBJECT_FILTERS });
      }
      snapshot = await fetchEnterpriseFocusPage(enterpriseId, {});
      if (seq !== openEnterpriseSeqRef.current || !snapshot) return;
      if (snapshot.focusEnterpriseFound) {
        setSubjectPage(snapshot.focusEnterprisePage ?? 0);
      }
    } catch {
      // 网络偶发失败时不清空用户当前筛选。
    }
  };

  useEffect(() => {
    if (!focusedEnterpriseId) return undefined;
    let cancelled = false;
    let highlightTimer;
    let pollTimer;
    const deadline = Date.now() + 8000;
    const scrollToFocusedRow = () => {
      if (cancelled) return;
      const row = document.querySelector(
        `tr[data-enterprise-id="${focusedEnterpriseId}"]`,
      );
      if (row) {
        row.scrollIntoView({ block: "center", behavior: "smooth" });
        highlightTimer = window.setTimeout(() => {
          if (!cancelled) setFocusedEnterpriseId(null);
        }, 4000);
        return;
      }
      if (Date.now() < deadline) {
        pollTimer = window.setTimeout(scrollToFocusedRow, 150);
      }
    };
    scrollToFocusedRow();
    return () => {
      cancelled = true;
      window.clearTimeout(highlightTimer);
      window.clearTimeout(pollTimer);
    };
  }, [focusedEnterpriseId]);

  const showEnterprisesByChannel = (channelCode) => {
    if (applySubjectChannelFilter) {
      applySubjectChannelFilter(channelCode);
    } else {
      setSubjectFilters({ ...EMPTY_SUBJECT_FILTERS, channelCode });
      setSubjectPage(0);
    }
    jumpToTab("master");
  };

  const showEnterpriseByEventKey = (entityKey) => {
    const text = String(entityKey ?? "");
    const separator = text.indexOf(":");
    const next =
      separator > 0
        ? {
            ...EMPTY_SUBJECT_FILTERS,
            channelCode: text.slice(0, separator),
            socCode: text.slice(separator + 1),
          }
        : { ...EMPTY_SUBJECT_FILTERS, subjectIdentifier: text };
    if (applySubjectQuickFilter) {
      applySubjectQuickFilter(next);
    } else {
      setSubjectFilters(next);
      setSubjectPage(0);
    }
    jumpToTab("master");
  };

  const openHistoryFor = (enterprise) => {
    setEventFilters({
      ...EMPTY_EVENT_FILTERS,
      entityType: "ENTERPRISE",
      entityKey: `${enterprise.businessChannelCode}:${enterprise.socCode}`,
    });
    setEventPage(0);
    jumpToTab("history");
  };

  const openHistoryForBranch = (branch) => {
    setEventFilters({
      ...EMPTY_EVENT_FILTERS,
      entityType: "BRANCH",
      entityKey: `${branch.businessChannelCode}:${branch.participantCode}`,
    });
    setEventPage(0);
    jumpToTab("history");
  };

  const showBranchesByChannel = (channelCode) => {
    setBranchChannelFilter((current) => ({
      channelCode,
      seq: current.seq + 1,
    }));
    setBranchFocusTarget({ branchKey: "", seq: 0 });
    jumpToTab("branch");
  };

  const openBranchDetail = (branch) => {
    const channelCode = branch?.businessChannelCode ?? "";
    const branchKey = `${channelCode}:${branch?.participantCode ?? ""}`;
    setBranchChannelFilter((current) => ({
      channelCode,
      seq: current.seq + 1,
    }));
    setBranchFocusTarget((current) => ({
      branchKey,
      seq: current.seq + 1,
    }));
    jumpToTab("branch");
  };

  const openChannelDiagnosticFromBranch = (channelCode) => {
    jumpToTab("channel");
    setDiagnosticChannel(channelCode);
  };

  const openBranchXmlPreview = (branch) => {
    setXmlPreview({
      title: branch.fullNameZh || branch.shortNameZh || branch.participantCode,
      subtitle: `渠道 ${branch.businessChannelCode} · 9 位机构号 ${branch.participantCode}`,
      xml: buildBranchParticipantXml(branch),
    });
  };

  const triggerSubjectNotification = async (kind) => {
    if (kind === "uplinkMem006") {
      setUplinkDialogMode("mem006");
      return;
    }
    if (kind === "uplinkMem007") {
      setUplinkDialogMode("mem007");
      return;
    }
    const result = await sendSubjectNotification(kind);
    if (result?.deliveryMode === "INTERNAL") {
      setActiveTab("history");
    }
  };

  const handleStepEnterprise = (delta) => {
    const currentId = enterpriseDetail?.enterprise?.id;
    if (!currentId) return;
    const index = enterprises.findIndex((item) => item.id === currentId);
    const next = enterprises[index + delta];
    if (next) loadEnterpriseDetail(next.id);
  };

  const openXmlPreview = (enterprise, tickets = [], settlements = []) => {
    setXmlPreview({
      title: enterprise.customerName,
      subtitle: `渠道 ${enterprise.businessChannelCode} · 社会信用代码 ${enterprise.socCode}`,
      xml: buildEnterpriseParticipantXml(enterprise, tickets, settlements),
    });
  };

  const openQuickXmlPreview = async (enterprise, tickets = []) => {
    const cachedSettlements =
      enterpriseDetail?.enterprise?.id === enterprise.id
        ? enterpriseDetail.settlementAccounts ?? []
        : null;
    if (cachedSettlements !== null) {
      openXmlPreview(enterprise, tickets, cachedSettlements);
      return;
    }
    openXmlPreview(enterprise, tickets, []);
    try {
      const response = await fetch(`/api/business-entities/${enterprise.id}`);
      if (!response.ok) return;
      const body = await response.json().catch(() => ({}));
      const fetchedTickets = Array.isArray(body?.ticketAccounts)
        ? body.ticketAccounts
        : tickets;
      const fetchedSettlements = Array.isArray(body?.settlementAccounts)
        ? body.settlementAccounts
        : [];
      setXmlPreview((current) =>
        current && current.title === enterprise.customerName
          ? {
              ...current,
              xml: buildEnterpriseParticipantXml(
                body?.enterprise ?? enterprise,
                fetchedTickets,
                fetchedSettlements,
              ),
            }
          : current,
      );
    } catch {
      // 详情补充失败时保留已展示的基础 XML 片段。
    }
  };

  useEffect(() => {
    if (!xmlPreview) return undefined;
    const handleKey = (event) => {
      if (event.key === "Escape") {
        event.stopPropagation();
        setXmlPreview(null);
      }
    };
    document.addEventListener("keydown", handleKey, { capture: true });
    return () =>
      document.removeEventListener("keydown", handleKey, { capture: true });
  }, [xmlPreview]);

  const tabCounts = {
    master: subjectTotal,
    ticket: ticketAccountTotal,
    settlement: settlementAccountTotal,
    channel: businessChannels.length || subjectStats.channelsCount || 0,
    branch: subjectStats.branchesCount || branches.length || 0,
    history: eventTotal,
  };

  const activeTabInfo = TABS.find((tab) => tab.id === activeTab) ?? TABS[0];
  const drawerOpen =
    activeTab === "master" &&
    (Boolean(enterpriseDetail?.enterprise) || enterpriseDetailLoading);

  return (
    <section className="subject-page">
      <div className="panel subject-header-panel subject-header-compact">
        <div className="panel-title">
          <div>
            <div className="subject-title-row">
              <h2>业务主体</h2>
              <div
                className="subject-tabs"
                role="tablist"
                aria-label="业务主体视图"
              >
                {TABS.map((tab) => (
                  <button
                    key={tab.id}
                    type="button"
                    role="tab"
                    aria-selected={activeTab === tab.id}
                    className={activeTab === tab.id ? "active" : ""}
                    data-guide={`subject-tab-${tab.id}`}
                    onClick={() => {
                      if (tabReturn?.tab === tab.id) setTabReturn(null);
                      setActiveTab(tab.id);
                    }}
                  >
                    <span>{tab.label}</span>
                    <span className="subject-tab-badge">
                      {tabCounts[tab.id] ?? 0}
                    </span>
                  </button>
                ))}
              </div>
            </div>
            <p>{activeTabInfo.description}</p>
          </div>
          <div className="subject-header-right">
            {tabReturn && tabReturn.tab !== activeTab && (
              <ReturnPill
                label={`返回${tabReturn.label}`}
                title={`切回「${tabReturn.label}」页签`}
                onReturn={() => {
                  const target = tabReturn.tab;
                  setTabReturn(null);
                  setActiveTab(target);
                }}
                onDismiss={() => setTabReturn(null)}
              />
            )}
            <button
              type="button"
              className="subject-launch-toggle"
              aria-expanded={!launchStripCollapsed}
              aria-controls="subject-mem-launch-strip"
              onClick={toggleLaunchStrip}
            >
              <span>{launchStripCollapsed ? "展开 MEM 发起带" : "收起发起带"}</span>
              <span aria-hidden="true">{launchStripCollapsed ? "▾" : "▴"}</span>
            </button>
          </div>
        </div>

        <div
          id="subject-mem-launch-strip"
          className={`subject-launch-strip${
            launchStripCollapsed ? " is-collapsed" : ""
          }`}
          role="group"
          aria-label="主动发起 MEM 主体通知报文"
        >
          {launchStripCollapsed ? (
            <>
              <span className="subject-launch-strip-label">主动发起 MEM</span>
              <div className="subject-launch-pills">
                {MEM_LAUNCH_ACTIONS.map((action) => (
                  <button
                    key={action.kind}
                    type="button"
                    className="subject-launch-pill"
                    data-guide={action.guide}
                    disabled={loading}
                    title={action.tooltip}
                    onClick={() => triggerSubjectNotification(action.kind)}
                  >
                    <span className="subject-launch-pill-code">{action.code}</span>
                    <span>{action.compactTitle}</span>
                    <span className="subject-launch-pill-plus" aria-hidden="true">
                      ＋
                    </span>
                  </button>
                ))}
              </div>
              <span className="subject-launch-strip-hint">
                已折叠 · 节省列表空间
              </span>
            </>
          ) : (
            <>
              <div className="subject-launch-strip-head">
                <strong>主动发起 MEM</strong>
                <span>下行 001–005 · 上行 006–007</span>
              </div>
              <div className="subject-launch-cards">
                {MEM_LAUNCH_ACTIONS.map((action) => (
                  <button
                    key={action.kind}
                    type="button"
                    className="ccm-compact-action subject-launch-card"
                    data-guide={action.guide}
                    disabled={loading}
                    title={action.tooltip}
                    onClick={() => triggerSubjectNotification(action.kind)}
                  >
                    <div className="ccm-compact-main">
                      <div className="ccm-compact-title-row">
                        <span className="ccm-action-code">{action.code}</span>
                        <strong className="ccm-compact-title">
                          {action.title}
                        </strong>
                        <span className={`pill ${action.dirTone ?? "status-info"}`}>
                          {action.dirLabel}
                        </span>
                      </div>
                      <small className="ccm-compact-desc">
                        {action.description}
                      </small>
                    </div>
                    <span className="ccm-action-launch" aria-hidden="true">
                      ＋
                    </span>
                  </button>
                ))}
              </div>
            </>
          )}
        </div>
      </div>

      {activeTab === "master" && (
        <EnterpriseMasterTab
          enterprises={enterprises}
          enterpriseTicketAccounts={enterpriseTicketAccounts}
          enterpriseStatusSummary={enterpriseStatusSummary}
          subjectTotal={subjectTotal}
          subjectPage={subjectPage}
          subjectPageSize={subjectPageSize}
          setSubjectPage={setSubjectPage}
          setSubjectPageSize={setSubjectPageSize}
          subjectFilters={subjectFilters}
          updateSubjectFilter={updateSubjectFilter}
          applySubjectQuickFilter={
            applySubjectQuickFilter ??
            ((patch) => {
              setSubjectFilters((current) => ({ ...current, ...patch }));
              setSubjectPage(0);
            })
          }
          resetSubjectFilters={
            resetSubjectFilters ??
            (() => {
              setSubjectFilters({ ...EMPTY_SUBJECT_FILTERS });
              setSubjectPage(0);
            })
          }
          subjectStats={subjectStats}
          channelByCode={channelByCode}
          readiness={readiness}
          sessionLabelOf={sessionLabelOf}
          selectedEnterpriseId={enterpriseDetail?.enterprise?.id ?? null}
          focusedEnterpriseId={focusedEnterpriseId}
          drawerOpen={drawerOpen}
          onOpenEnterprise={openEnterprise}
          onCopy={handleCopy}
          onQuickXml={(enterprise, tickets) =>
            openQuickXmlPreview(enterprise, tickets)
          }
        />
      )}

      {activeTab === "ticket" && (
        <TicketAccountsTab
          ticketAccounts={ticketAccounts}
          ticketAccountTotal={ticketAccountTotal}
          ticketAccountPage={ticketAccountPage}
          ticketAccountPageSize={ticketAccountPageSize}
          setTicketAccountPage={setTicketAccountPage}
          setTicketAccountPageSize={setTicketAccountPageSize}
          ticketAccountFilters={ticketAccountFilters}
          updateTicketAccountFilter={updateTicketAccountFilter}
          setTicketAccountFilters={setTicketAccountFilters}
          onOpenEnterprise={openEnterprise}
          onCopy={handleCopy}
        />
      )}

      {activeTab === "settlement" && (
        <SettlementAccountsTab
          settlementAccounts={settlementAccounts}
          settlementAccountTotal={settlementAccountTotal}
          settlementAccountPage={settlementAccountPage}
          settlementAccountPageSize={settlementAccountPageSize}
          setSettlementAccountPage={setSettlementAccountPage}
          setSettlementAccountPageSize={setSettlementAccountPageSize}
          settlementAccountFilters={settlementAccountFilters}
          updateSettlementAccountFilter={updateSettlementAccountFilter}
          setSettlementAccountFilters={setSettlementAccountFilters}
          selectedSettlementId={selectedSettlementId}
          setSelectedSettlementId={setSelectedSettlementId}
          enterpriseById={enterpriseById}
          onOpenEnterprise={openEnterprise}
          onCopy={handleCopy}
        />
      )}

      {activeTab === "channel" && (
        <ChannelRelationsTab
          businessChannels={businessChannels}
          branches={branches}
          traders={traders}
          relations={relations}
          branchNameByCode={branchNameByCode}
          readiness={readiness}
          readinessError={readinessError}
          sessionStatusOf={sessionStatusOf}
          sessionLoading={sessionLoading}
          sessionNotice={sessionNotice}
          sessionError={sessionError}
          sessionBusy={sessionBusy}
          onChannelAction={handleChannelAction}
          onShowEnterprisesByChannel={showEnterprisesByChannel}
          onShowBranchesByChannel={showBranchesByChannel}
          onOpenBranch={openBranchDetail}
          onOpenDiagnostic={setDiagnosticChannel}
          linkedChannel={linkedChannel}
          onCopy={handleCopy}
        />
      )}

      {activeTab === "branch" && (
        <BranchParticipantsTab
          branches={branches}
          traders={traders}
          relations={relations}
          channelByCode={channelByCode}
          branchNameByCode={branchNameByCode}
          initialChannelFilter={branchChannelFilter.channelCode}
          initialChannelFilterSeq={branchChannelFilter.seq}
          initialBranchKey={branchFocusTarget.branchKey}
          initialBranchSeq={branchFocusTarget.seq}
          onOpenChannelDiagnostic={openChannelDiagnosticFromBranch}
          onShowEnterprisesByChannel={showEnterprisesByChannel}
          onOpenHistoryForBranch={openHistoryForBranch}
          onPreviewBranchXml={openBranchXmlPreview}
          onCopy={handleCopy}
        />
      )}

      {activeTab === "history" && (
        <MasterHistoryTab
          events={events}
          eventTotal={eventTotal}
          eventPage={eventPage}
          eventPageSize={eventPageSize}
          setEventPage={setEventPage}
          setEventPageSize={setEventPageSize}
          eventFilters={eventFilters}
          updateEventFilter={updateEventFilter}
          setEventFilters={setEventFilters}
          eventMessageCodes={eventMessageCodes}
          onShowEnterpriseByEventKey={showEnterpriseByEventKey}
          onOpenMessage={onOpenMessage}
          highlightedRowKey={highlightedRowKey}
        />
      )}

      <EnterpriseDetailDrawer
        open={drawerOpen}
        enterpriseDetail={enterpriseDetail}
        loading={enterpriseDetailLoading}
        actionLoading={loading}
        channelByCode={channelByCode}
        readiness={readiness}
        enterprises={enterprises}
        sessionBusy={sessionBusy}
        sessionError={sessionError}
        sessionNotice={sessionNotice}
        onStepEnterprise={handleStepEnterprise}
        onClose={() => clearEnterpriseDetail?.()}
        onCopy={handleCopy}
        onPreviewXml={openXmlPreview}
        onOpenHistoryFor={openHistoryFor}
        onOpenMessage={onOpenMessage}
        onLoginChannel={(channelCode) =>
          handleChannelAction(channelCode, "login")
        }
        onDeleteEnterprise={deleteEnterpriseRecord}
      />

      {activeTab === "channel" && diagnosticChannel && (
        <ChannelDiagnostics
          key={diagnosticChannel}
          channelCode={diagnosticChannel}
          channelStatusLabels={CHANNEL_STATUS_LABELS}
          sessionStatusLabels={SESSION_STATUS_LABELS}
          channelTypeLabels={CHANNEL_TYPE_LABELS}
          refreshKey={diagnosticRefresh}
          onClose={() => setDiagnosticChannel("")}
        />
      )}

      {xmlPreview && (
        <div
          className="modal-backdrop subject-xml-modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label="参与者 XML 片段预览"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setXmlPreview(null);
          }}
        >
          <div className="modal-card subject-xml-modal">
            <div className="subject-xml-modal-head">
              <div>
                <h3>参与者 XML 片段 · {xmlPreview.title}</h3>
                <p>{xmlPreview.subtitle}</p>
              </div>
              <button
                type="button"
                className="ghost"
                onClick={() => setXmlPreview(null)}
              >
                关闭
              </button>
            </div>
            <pre className="subject-xml-code mono">{xmlPreview.xml}</pre>
            <div className="subject-xml-modal-actions">
              <button
                type="button"
                className="primary"
                onClick={async () => {
                  await handleCopy(xmlPreview.xml, "XML 参与者片段");
                  setXmlPreview(null);
                }}
              >
                一键复制 XML
              </button>
            </div>
          </div>
        </div>
      )}
      <MemUplinkDialog
        mode={uplinkDialogMode}
        businessDate={businessDate}
        systemStatus={systemStatus}
        onClose={() => setUplinkDialogMode(null)}
        onOpenMessage={onOpenMessage}
        onSuccess={async (res) => {
          showCopyToast(`${res.messageCode} 入站处理成功`);
          if (onRefreshSubjects) {
            await onRefreshSubjects();
          } else {
            window.dispatchEvent(new Event("subjects-refresh"));
          }
        }}
      />
    </section>
  );
}
