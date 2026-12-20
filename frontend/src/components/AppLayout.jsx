import { Fragment, Suspense, lazy, memo, useEffect, useRef, useState } from "react";
import { ENABLE_DEMO_THEATER, PAGE_DEFINITIONS, PAGE_GROUPS } from "../constants/labels";
import { environmentBadge } from "../utils/environmentBadge";
import { formatClock } from "../utils/formatters";
import { AchievementDock } from "./AchievementDock";
import { BusinessDateBadge } from "./BusinessDateBadge";
import { ErrorBoundary } from "./ErrorBoundary";
import { GlobalSearch } from "./GlobalSearch";
import { NoticeToastStack } from "./NoticeToastStack";
import { SearchGuide } from "./SearchGuide";
import { SplitModeTrigger } from "./SplitWorkspaceShell";
import { SystemMonitor } from "./SystemMonitor";
import "../styles/chaosBanner.css";

const OnboardingDrawer = lazy(() =>
  import("./OnboardingDrawer").then((m) => ({ default: m.OnboardingDrawer })),
);

function NavIcon({ pageId }) {
  const props = {
    viewBox: "0 0 24 24",
    fill: "none",
    stroke: "currentColor",
    strokeWidth: "1.8",
    strokeLinecap: "round",
    strokeLinejoin: "round",
    "aria-hidden": "true",
  };
  switch (pageId) {
    case "messages":
      return (
        <svg {...props}>
          <rect x="3" y="5" width="18" height="14" rx="2" />
          <path d="m3 7 9 6 9-6" />
        </svg>
      );
    case "exceptions":
      return (
        <svg {...props}>
          <path d="M10.3 3.9 1.8 18.5A2 2 0 0 0 3.5 21.5h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0Z" />
          <path d="M12 9.5v4.5" />
          <path d="M12 17.5h.01" />
        </svg>
      );
    case "downlinks":
      return (
        <svg {...props}>
          <path d="M22 2 11 13" />
          <path d="m22 2-7 20-4-9-9-4 20-7Z" />
        </svg>
      );
    case "command-center":
      return (
        <svg {...props}>
          <rect x="2" y="3" width="20" height="14" rx="2" />
          <path d="M8 21h8" />
          <path d="M12 17v4" />
          <path d="m7 12 3-3 2.5 2.5L17 7" />
        </svg>
      );
    case "bills":
      return (
        <svg {...props}>
          <rect x="3" y="5" width="18" height="14" rx="2" />
          <path d="M3 10h18" />
          <path d="M7 15h4" />
          <path d="M15 15h2" />
        </svg>
      );
    case "business-initiation":
      return (
        <svg {...props}>
          <rect x="3" y="3" width="18" height="18" rx="3" />
          <path d="M12 8v8" />
          <path d="M8 12h8" />
        </svg>
      );
    case "response-policies":
      return (
        <svg {...props}>
          <rect x="8" y="2" width="8" height="4" rx="1" />
          <path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2" />
          <path d="m9 14 2 2 4-4" />
        </svg>
      );
    case "trade-info":
      return (
        <svg {...props}>
          <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z" />
          <path d="M14 2v6h6" />
          <path d="M8 13h8" />
          <path d="M8 17h5" />
        </svg>
      );
    case "cancellations":
      return (
        <svg {...props}>
          <path d="M3 12a9 9 0 1 0 3-6.7L3 8" />
          <path d="M3 3v5h5" />
        </svg>
      );
    case "trade-transfer":
      return (
        <svg {...props}>
          <path d="M17 3l4 4-4 4" />
          <path d="M3 7h18" />
          <path d="M7 21l-4-4 4-4" />
          <path d="M21 17H3" />
        </svg>
      );
    case "rediscount":
      return (
        <svg {...props}>
          <path d="M3 10h18" />
          <path d="M12 3l9 5H3l9-5Z" />
          <path d="M5 10v8" />
          <path d="M10 10v8" />
          <path d="M14 10v8" />
          <path d="M19 10v8" />
          <path d="M3 20h18" />
        </svg>
      );
    case "scenario-factory":
      return (
        <svg {...props}>
          <path d="M10 2v7.31L4.72 18.6A2 2 0 0 0 6.45 21.5h11.1a2 2 0 0 0 1.73-2.9L14 9.31V2" />
          <path d="M8.5 2h7" />
          <path d="M7 16h10" />
        </svg>
      );
    case "load-test":
      return (
        <svg {...props}>
          <path d="M12 13l4-4" />
          <path d="M3.34 19a10 10 0 1 1 17.32 0" />
          <path d="M6 19h12" />
        </svg>
      );
    case "chaos-studio":
      return (
        <svg {...props}>
          <path d="M13 2 3 14h7l-1 8 10-12h-7l1-8Z" />
        </svg>
      );
    case "subjects":
      return (
        <svg {...props}>
          <path d="M4 21h16" />
          <path d="M6 21V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v16" />
          <path d="M10 7h.01" />
          <path d="M14 7h.01" />
          <path d="M10 11h.01" />
          <path d="M14 11h.01" />
          <path d="M10 15h4v6h-4Z" />
        </svg>
      );
    case "public-control":
      return (
        <svg {...props}>
          <circle cx="12" cy="12" r="2" />
          <path d="M16.2 7.8a6 6 0 0 1 0 8.4" />
          <path d="M7.8 16.2a6 6 0 0 1 0-8.4" />
          <path d="M19.1 4.9a10 10 0 0 1 0 14.2" />
          <path d="M4.9 19.1a10 10 0 0 1 0-14.2" />
        </svg>
      );
    case "security":
      return (
        <svg {...props}>
          <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10Z" />
          <path d="m9 12 2 2 4-4" />
        </svg>
      );
    case "day-end":
      return (
        <svg {...props}>
          <path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8Z" />
        </svg>
      );
    case "reconciliation":
      return (
        <svg {...props}>
          <path d="M4 20h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.6-.8L9.6 4a2 2 0 0 0-1.6-.8H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2Z" />
          <path d="m9 13 2 2 4-4" />
        </svg>
      );
    case "parameter-config":
      return (
        <svg {...props}>
          <path d="M4 21v-7" />
          <path d="M4 10V3" />
          <path d="M12 21v-9" />
          <path d="M12 8V3" />
          <path d="M20 21v-5" />
          <path d="M20 12V3" />
          <path d="M2 14h4" />
          <path d="M10 8h4" />
          <path d="M18 16h4" />
        </svg>
      );
    case "business-flows":
      return (
        <svg {...props}>
          <circle cx="6" cy="6" r="2.5" />
          <circle cx="18" cy="8" r="2.5" />
          <circle cx="6" cy="18" r="2.5" />
          <path d="M6 8.5v7" />
          <path d="M18 10.5c0 4-3 5.5-9.5 5.5" />
        </svg>
      );
    default:
      return (
        <svg {...props}>
          <circle cx="12" cy="12" r="4" />
        </svg>
      );
  }
}

const WORKBENCH_PAGES = new Set([
  "messages",
  "bills",
  "exceptions",
  "downlinks",
  "cancellations",
  "trade-info",
  "subjects",
]);

function readInitialSidebarCollapsed() {
  try {
    return window.localStorage.getItem("ui-sidebar-collapsed") === "1";
  } catch {
    return false;
  }
}

export const AppLayout = memo(function AppLayout({
  activePage,
  pageDefinition,
  protocolFailureCount,
  pendingApprovalCount = 0,
  downlinkFailedCount = 0,
  chaosOverview = null,
  chaosEmergencyStopping = false,
  onEmergencyStopChaos,
  activeGuardNotices = [],
  monitorIntervalSeconds = 5,
  environmentName = "DEV",
  databaseLabel = "数据库",
  databaseSchema = "",
  businessDateInfo,
  onBusinessDateClick,
  businessDateAdjusting,
  autoRefresh,
  onAutoRefreshChange,
  density = "comfortable",
  onDensityChange,
  uiRouteMode = "AUTO",
  onUiRouteModeChange,
  loading,
  onRefresh,
  onPrefetchPage,
  onSearchNavigate,
  searchGuide,
  onCloseSearchGuide,
  topbarExtra,
  notices = [],
  onDismissNotice,
  loadError,
  onRetryLoad,
  onDismissLoadError,
  splitActive = false,
  splitPage = null,
  onEnableSplitDefault,
  onDisableSplit,
  onApplySplitPreset,
  onSwapSplitPanes,
  demoTheaterOpen = false,
  onToggleDemoTheater,
  children,
}) {
  const envBadge = environmentBadge(environmentName);
  const navRef = useRef(null);
  const [onboardingOpen, setOnboardingOpen] = useState(false);
  const [sidebarCollapsed, setSidebarCollapsed] = useState(
    readInitialSidebarCollapsed,
  );
  const preAutoCollapseRef = useRef(null);
  const isWorkbench = WORKBENCH_PAGES.has(activePage);

  // 开启双屏分屏或汇报剧场模式时自动折叠左侧导航栏释放横向空间，退出后还原用户原有偏好
  useEffect(() => {
    const needsWide = splitActive || (ENABLE_DEMO_THEATER && demoTheaterOpen);
    if (needsWide) {
      setSidebarCollapsed((prev) => {
        if (preAutoCollapseRef.current === null) {
          preAutoCollapseRef.current = prev;
        }
        return true;
      });
    } else if (preAutoCollapseRef.current !== null) {
      const restore = preAutoCollapseRef.current;
      preAutoCollapseRef.current = null;
      setSidebarCollapsed(restore);
    }
  }, [splitActive, demoTheaterOpen]);

  const toggleSidebarCollapsed = () => {
    setSidebarCollapsed((prev) => {
      const next = !prev;
      try {
        window.localStorage.setItem("ui-sidebar-collapsed", next ? "1" : "0");
      } catch {
        // 本地存储不可用时仅影响记忆，不影响当前折叠状态。
      }
      return next;
    });
  };

  // 侧栏在 1366×768 下只能显示约一半入口，切换页面时把当前项滚到可视区，
  // 避免用户从全局搜索或深链跳进来后看不到高亮位置；等字体和徽章渲染完再滚动。
  useEffect(() => {
    const timer = window.setTimeout(() => {
      navRef.current
        ?.querySelector(".nav-item.active")
        ?.scrollIntoView({ block: "nearest" });
    }, 160);
    return () => window.clearTimeout(timer);
  }, [activePage]);
  return (
    <main
      className={`app-frame${sidebarCollapsed ? " is-sidebar-collapsed" : ""}${
        isWorkbench ? " is-workbench-frame" : ""
      }${splitActive ? " is-split-frame" : ""}`}
    >
      <aside className="sidebar">
        <div className="sidebar-brand-row">
          <a
            className="sidebar-brand"
            href="#messages"
            title={
              sidebarCollapsed
                ? `票据仿真台 · ${envBadge.label}`
                : undefined
            }
          >
            <span className="brand-mark">票</span>
            <span className="sidebar-brand-text">
              <strong>
                票据仿真台
                <span
                  className="env-badge"
                  style={envBadge.style}
                  data-environment-name={envBadge.label}
                  title={`运行环境：${envBadge.label}`}
                >
                  {envBadge.label}
                </span>
              </strong>
            </span>
          </a>
          <button
            type="button"
            className="sidebar-collapse-btn"
            aria-label={sidebarCollapsed ? "展开左侧导航栏" : "收起左侧导航栏"}
            aria-expanded={!sidebarCollapsed}
            title={
              sidebarCollapsed
                ? "展开左侧导航栏"
                : "收起左侧导航栏（释放更多横向列表空间）"
            }
            onClick={toggleSidebarCollapsed}
          >
            <svg
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
              strokeLinecap="round"
              strokeLinejoin="round"
              aria-hidden="true"
            >
              {sidebarCollapsed ? (
                <path d="m9 6 6 6-6 6" />
              ) : (
                <path d="m15 6-6 6 6 6" />
              )}
            </svg>
          </button>
        </div>
        <nav className="sidebar-nav" aria-label="主导航" ref={navRef}>
          {(() => {
            let currentGroup = null;
            return PAGE_DEFINITIONS.map((page) => {
              const showGroup = page.group !== currentGroup;
              currentGroup = page.group;
              const count =
                page.id === "exceptions"
                  ? protocolFailureCount
                  : page.id === "response-policies"
                    ? pendingApprovalCount
                    : page.id === "downlinks"
                      ? downlinkFailedCount
                      : page.id === "chaos-studio"
                        ? Number(chaosOverview?.activeRuleCount ?? 0)
                        : null;
              return (
                <Fragment key={page.id}>
                  {showGroup && (
                    <div className="nav-group-label">
                      {PAGE_GROUPS[page.group] ?? "其他"}
                    </div>
                  )}
                  <a
                    href={`#${page.id}`}
                    className={`nav-item ${
                      activePage === page.id ? "active" : ""
                    }`}
                    onMouseEnter={() => onPrefetchPage?.(page.id)}
                    onFocus={() => onPrefetchPage?.(page.id)}
                    title={
                      sidebarCollapsed
                        ? `${page.label}${
                            page.description ? ` — ${page.description}` : ""
                          }${count > 0 ? `（${count}）` : ""}`
                        : undefined
                    }
                  >
                    <span className="nav-icon" aria-hidden="true">
                      <NavIcon pageId={page.id} />
                    </span>
                    <span className="nav-label">
                      <strong>
                        {page.label}
                        {page.badge && (
                          <span className="nav-construction">
                            （{page.badge}）
                          </span>
                        )}
                      </strong>
                      <small>{page.description}</small>
                    </span>
                    {count > 0 && (
                      <span
                        className={`nav-badge${
                          page.id === "downlinks" || page.id === "chaos-studio"
                            ? " nav-badge-danger"
                            : ""
                        }`}
                        title={
                          page.id === "response-policies"
                            ? `${count} 条待人工应答`
                            : page.id === "downlinks"
                              ? `${count} 条下行发送失败`
                              : page.id === "chaos-studio"
                                ? `${count} 条活跃混沌规则生效中`
                                : `${count} 条待处理异常`
                        }
                      >
                        {count}
                      </span>
                    )}
                  </a>
                </Fragment>
              );
            });
          })()}
        </nav>
        <div className="sidebar-footer">
          <div className="sidebar-footer-actions">
            <button
              type="button"
              className="sidebar-onboarding-btn"
              data-guide="onboarding-quickstart"
              onClick={() => setOnboardingOpen(true)}
              title="联调接入速查：查看入站地址、四级染色分发、本机工作站、当前门禁与外部联调主体速查"
            >
              <span className="sidebar-onboarding-icon" aria-hidden="true">
                <svg
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="1.8"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                >
                  <circle cx="12" cy="12" r="9" />
                  <polygon points="16.2 7.8 14.1 14.1 7.8 16.2 9.9 9.9 16.2 7.8" />
                </svg>
              </span>
              <span className="sidebar-onboarding-label">联调速查</span>
            </button>
            <AchievementDock autoRefresh={autoRefresh} />
          </div>
          <div
            className="sidebar-status"
            title={`${databaseLabel} · schema ${databaseSchema || "-"}`}
          >
            <span className="sidebar-status-db">
              <span className="status-dot" />
              <strong>{databaseLabel}</strong>
            </span>
            <small className="sidebar-status-schema">
              {databaseSchema || "-"}
            </small>
          </div>
        </div>
      </aside>

      <div
        className={`app-shell${isWorkbench && !splitActive ? " is-workbench" : ""}${
          splitActive ? " is-split-workspace" : ""
        }`}
      >
        <header className="topbar">
          <div className="topbar-row">
            <div className="topbar-heading">
              <h1 title={pageDefinition.description}>{pageDefinition.title}</h1>
              {pageDefinition.description && (
                <p
                  className="page-description"
                  title={pageDefinition.description}
                >
                  {pageDefinition.description}
                </p>
              )}
            </div>
            <div className="topbar-search-slot">
              <GlobalSearch onNavigate={onSearchNavigate} />
            </div>
            <div className="topbar-right">
              <BusinessDateBadge
                info={businessDateInfo}
                onClick={onBusinessDateClick}
                disabled={businessDateAdjusting}
              />
              {topbarExtra}
              <div className="topbar-status">
                <label
                  className="refresh-toggle"
                  title="开启后每 2 秒自动刷新当前页面数据"
                >
                  <input
                    type="checkbox"
                    checked={autoRefresh}
                    onChange={(event) =>
                      onAutoRefreshChange(event.target.checked)
                    }
                  />
                  <span className="refresh-toggle-text">自动刷新</span>
                </label>
                <button
                  type="button"
                  className="ghost"
                  disabled={loading}
                  title="立即刷新当前页面数据"
                  onClick={onRefresh}
                >
                  {loading ? "刷新中" : "刷新"}
                </button>
                <button
                  type="button"
                  className={`ghost ui-route-mode-toggle ${
                    uiRouteMode === "DEFAULT_CHANNEL" ? "is-default-channel" : ""
                  }`}
                  aria-pressed={uiRouteMode === "DEFAULT_CHANNEL"}
                  title={
                    uiRouteMode === "DEFAULT_CHANNEL"
                      ? "当前页面主动发起的下行报文强制走统一默认渠道（不写入个人血缘、跳过工作站认领与分流，仅影响当前浏览器，不影响本机直连 /exchange/inbound）；点击恢复智能分流"
                      : "当前页面主动发起遵循四级智能分流（命中个人工作站时自动染色回推本机）；点击切换为强制走统一默认渠道"
                  }
                  onClick={() =>
                    onUiRouteModeChange?.(
                      uiRouteMode === "DEFAULT_CHANNEL" ? "AUTO" : "DEFAULT_CHANNEL",
                    )
                  }
                >
                  <span className="ui-route-mode-dot" aria-hidden="true" />
                  <span className="ui-route-mode-prefix">发起去向 · </span>
                  {uiRouteMode === "DEFAULT_CHANNEL" ? "统一默认渠道" : "智能分流"}
                </button>
                <SplitModeTrigger
                  active={splitActive}
                  leftPage={activePage}
                  rightPage={splitPage}
                  onEnableDefault={onEnableSplitDefault}
                  onDisable={onDisableSplit}
                  onApplyPreset={onApplySplitPreset}
                  onSwap={onSwapSplitPanes}
                />
                {ENABLE_DEMO_THEATER && (
                  <button
                    type="button"
                    className={`ghost demo-topbar-btn${
                      demoTheaterOpen ? " is-active" : ""
                    }`}
                    aria-pressed={demoTheaterOpen}
                    data-guide="demo-theater-trigger"
                    title="开启对外汇报剧场模式（聚光灯聚焦 + 激光笔 + 3 套真实业务演示剧本，默认只读零写库）"
                    onClick={() => onToggleDemoTheater?.()}
                  >
                    <span>🎬</span>
                    <span>{demoTheaterOpen ? "演示中" : "剧场"}</span>
                  </button>
                )}
                <button
                  type="button"
                  className={`ghost density-toggle ${
                    density === "compact" ? "active" : ""
                  }`}
                  aria-pressed={density === "compact"}
                  title={
                    density === "compact"
                      ? "当前为紧凑密度，点击切换为舒适"
                      : "当前为舒适密度，点击切换为紧凑"
                  }
                  onClick={() =>
                    onDensityChange?.(
                      density === "compact" ? "comfortable" : "compact",
                    )
                  }
                >
                  <span className="density-prefix">密度 · </span>
                  {density === "compact" ? "紧凑" : "舒适"}
                </button>
              </div>
            </div>
          </div>
        </header>

        {Number(chaosOverview?.activeRuleCount ?? 0) > 0 && (
          <div
            className={`chaos-global-banner${
              chaosOverview?.globalEnabled === false ? " is-paused" : ""
            }`}
            role="alert"
            aria-label="混沌工程演练生效告警"
          >
            <div className="chaos-global-banner-main">
              <span className="chaos-global-pulse" aria-hidden="true" />
              <strong>
                ⚡ 混沌演练生效中（{chaosOverview.activeRuleCount} 条活跃规则
                {chaosOverview.globalEnabled === false ? " · 全局总开关已暂停" : ""}）
              </strong>
              <span className="chaos-global-banner-sub">
                仅对已绑定的隔离作用域生效，TTL 到期将自动熔断
              </span>
            </div>
            <div className="chaos-global-banner-actions">
              {activePage !== "chaos-studio" && (
                <a className="chaos-global-link-btn" href="#chaos-studio">
                  查看规则
                </a>
              )}
              <button
                type="button"
                className="chaos-emergency-btn"
                disabled={chaosEmergencyStopping}
                onClick={onEmergencyStopChaos}
              >
                {chaosEmergencyStopping ? "正在熔断…" : "⚡ 一键全部熔断"}
              </button>
            </div>
          </div>
        )}

        {activeGuardNotices.length > 0 && (
          <div className="sim-guard-strip" role="status" aria-label="当前非默认仿真开关">
            <span className="sim-guard-prefix">当前非默认状态</span>
            <div className="sim-guard-chips">
              {activeGuardNotices.map((item) =>
                item.onClick ? (
                  <button
                    key={item.key}
                    type="button"
                    className={`sim-guard-chip is-${item.tone ?? "warn"}`}
                    title={item.title}
                    onClick={item.onClick}
                  >
                    {item.label}
                  </button>
                ) : (
                  <a
                    key={item.key}
                    href={item.href}
                    className={`sim-guard-chip is-${item.tone ?? "warn"}`}
                    title={item.title}
                  >
                    {item.label}
                  </a>
                ),
              )}
            </div>
          </div>
        )}

        {loadError && (
          <div className="notice notice-error" role="alert">
            <span>
              数据加载失败：{loadError.detail ?? loadError.url} ·{" "}
              {loadError.message} · {formatClock(loadError.at)}
              （页面可能仍显示上次成功的数据）
            </span>
            <span className="notice-actions">
              <button
                type="button"
                className="ghost"
                disabled={loading}
                onClick={onRetryLoad}
              >
                重试
              </button>
              <button
                type="button"
                className="notice-close"
                aria-label="关闭加载失败提示"
                onClick={onDismissLoadError}
              >
                关闭
              </button>
            </span>
          </div>
        )}

        <NoticeToastStack
          notices={notices.filter(
            (item) =>
              item.pageId === null ||
              item.pageId === activePage ||
              (splitActive && item.pageId === splitPage),
          )}
          onDismiss={onDismissNotice}
          sidebarCollapsed={sidebarCollapsed}
        />

        <ErrorBoundary
          resetKey={`${activePage}:${splitPage ?? ""}`}
          title="当前页面视图渲染异常"
        >
          {children}
        </ErrorBoundary>
      </div>

      <SearchGuide guide={searchGuide} onClose={onCloseSearchGuide} />
      <SystemMonitor
        intervalSeconds={monitorIntervalSeconds}
        autoRefresh={autoRefresh}
      />
      {onboardingOpen && (
        <Suspense fallback={null}>
          <OnboardingDrawer
            open={onboardingOpen}
            onClose={() => setOnboardingOpen(false)}
          />
        </Suspense>
      )}
    </main>
  );
});
