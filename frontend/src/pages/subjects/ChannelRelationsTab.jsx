import { useCallback, useEffect, useMemo, useState } from "react";
import { PaginationBar } from "../../components/PaginationBar";
import { StatusPill } from "../../components/StatusPill";
import { TimeCell } from "../../components/TimeCell";
import {
  BRANCH_STATUS_LABELS,
  CHANNEL_STATUS_LABELS,
  CHANNEL_TYPE_LABELS,
  CLEARING_MODE_LABELS,
  formatDate,
  isChannelInactive,
  RELATION_STATUS_LABELS,
  RELATION_TYPE_LABELS,
  resolveBranchStatus,
  SESSION_STATUS_LABELS,
  SETTLE_CONFIRM_LABELS,
} from "./subjectLabels";

const CHANNEL_PAGE_SIZE_OPTIONS = [5, 10, 20, 50];

const EMPTY_CHANNEL_FILTERS = {
  keyword: "",
  deliveryScope: "",
  sessionStatus: "",
  healthStatus: "",
};

export function ChannelRelationsTab({
  businessChannels,
  branches,
  traders = [],
  relations,
  branchNameByCode,
  readiness,
  readinessError = "",
  sessionStatusOf,
  sessionLoading,
  sessionNotice,
  sessionError,
  sessionBusy,
  onChannelAction,
  onShowEnterprisesByChannel,
  onShowBranchesByChannel,
  onOpenBranch,
  onOpenDiagnostic,
  linkedChannel = "",
  onCopy,
}) {
  const [expandedChannels, setExpandedChannels] = useState(() => new Set());
  const [channelFilters, setChannelFilters] = useState(EMPTY_CHANNEL_FILTERS);
  const [channelPage, setChannelPage] = useState(0);
  const [channelPageSize, setChannelPageSize] = useState(5);

  // 从公共控制/安全控制带 ?channel=XXXXXX 跳入时，同步过滤卡片列表，避免关闭诊断抽屉后找不到目标渠道。
  useEffect(() => {
    const code = String(linkedChannel ?? "").trim();
    if (!code) return;
    setChannelFilters((prev) =>
      prev.keyword === code ? prev : { ...prev, keyword: code },
    );
    setChannelPage(0);
  }, [linkedChannel]);
  const [endpointInfo, setEndpointInfo] = useState(null);
  const [editingChannel, setEditingChannel] = useState("");
  const [editingUrl, setEditingUrl] = useState("");
  const [endpointSaving, setEndpointSaving] = useState(false);
  const [probeBusyChannel, setProbeBusyChannel] = useState("");
  const [channelProbeByCode, setChannelProbeByCode] = useState({});
  const [endpointBanner, setEndpointBanner] = useState({ type: "", text: "" });

  const loadDownlinkEndpoints = useCallback(async () => {
    try {
      const response = await fetch("/api/downlinks/endpoints");
      if (!response.ok) return;
      setEndpointInfo(await response.json());
    } catch {
      // 忽略偶发加载失败
    }
  }, []);

  useEffect(() => {
    loadDownlinkEndpoints();
    const handleRefresh = () => loadDownlinkEndpoints();
    window.addEventListener("subjects-refresh", handleRefresh);
    return () => window.removeEventListener("subjects-refresh", handleRefresh);
  }, [loadDownlinkEndpoints]);

  const externalEndpointByChannel = useMemo(() => {
    const map = new Map();
    for (const item of endpointInfo?.externalChannels ?? []) {
      if (item?.channelCode) map.set(item.channelCode, item);
    }
    return map;
  }, [endpointInfo]);

  const startEditCallback = (channelCode) => {
    const info = externalEndpointByChannel.get(channelCode);
    setEditingChannel(channelCode);
    setEditingUrl(info?.overrideUrl || info?.effectiveUrl || "");
    setEndpointBanner({ type: "", text: "" });
  };

  const saveChannelCallback = async (channelCode) => {
    setEndpointSaving(true);
    setEndpointBanner({ type: "", text: "" });
    try {
      const response = await fetch(`/api/downlinks/endpoints/channels/${channelCode}`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ endpointUrl: editingUrl.trim() }),
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(body.message ?? "保存渠道下行回调地址失败");
      }
      setEndpointInfo(body);
      setEditingChannel("");
      setChannelProbeByCode((current) => {
        if (!(channelCode in current)) return current;
        const next = { ...current };
        delete next[channelCode];
        return next;
      });
      setEndpointBanner({
        type: "ok",
        text: editingUrl.trim()
          ? `渠道 ${channelCode} 专属回调地址已热更新为 ${editingUrl.trim()}`
          : `渠道 ${channelCode} 已恢复使用全局默认回调地址`,
      });
    } catch (error) {
      setEndpointBanner({ type: "error", text: error.message });
    } finally {
      setEndpointSaving(false);
    }
  };

  const resetChannelCallback = async (channelCode) => {
    setEndpointSaving(true);
    setEndpointBanner({ type: "", text: "" });
    try {
      const response = await fetch(`/api/downlinks/endpoints/channels/${channelCode}`, {
        method: "DELETE",
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(body.message ?? "恢复默认回调地址失败");
      }
      setEndpointInfo(body);
      setEditingChannel("");
      setChannelProbeByCode((current) => {
        if (!(channelCode in current)) return current;
        const next = { ...current };
        delete next[channelCode];
        return next;
      });
      setEndpointBanner({
        type: "ok",
        text: `渠道 ${channelCode} 已恢复使用全局默认回调地址`,
      });
    } catch (error) {
      setEndpointBanner({ type: "error", text: error.message });
    } finally {
      setEndpointSaving(false);
    }
  };

  const probeChannelCallback = async (channelCode, overrideUrl = "") => {
    setProbeBusyChannel(channelCode);
    try {
      const response = await fetch("/api/downlinks/endpoints/probe", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          targetChannelCode: channelCode,
          endpointUrl: overrideUrl,
        }),
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(body.message ?? "探测失败");
      }
      setChannelProbeByCode((current) => ({ ...current, [channelCode]: body }));
    } catch (error) {
      setChannelProbeByCode((current) => ({
        ...current,
        [channelCode]: { reachable: false, summary: error.message },
      }));
    } finally {
      setProbeBusyChannel("");
    }
  };

  const branchesByChannel = useMemo(() => {
    const map = new Map();
    for (const branch of branches ?? []) {
      const key = branch.businessChannelCode;
      if (!key) continue;
      if (!map.has(key)) map.set(key, []);
      map.get(key).push(branch);
    }
    return map;
  }, [branches]);

  const tradersByBranch = useMemo(() => {
    const map = new Map();
    for (const trader of traders ?? []) {
      const key = trader.participantCode;
      if (!key) continue;
      if (!map.has(key)) map.set(key, []);
      map.get(key).push(trader);
    }
    return map;
  }, [traders]);

  const toggleExpand = (channelCode) => {
    setExpandedChannels((current) => {
      const next = new Set(current);
      if (next.has(channelCode)) next.delete(channelCode);
      else next.add(channelCode);
      return next;
    });
  };

  const gates = readiness?.gates ?? {};

  const filteredChannels = useMemo(() => {
    const kw = channelFilters.keyword.trim().toLowerCase();
    const scope = channelFilters.deliveryScope;
    const sessionFilter = channelFilters.sessionStatus;
    const healthFilter = channelFilters.healthStatus;
    return businessChannels.filter((channel) => {
      if (kw) {
        const haystack = [
          channel.channelCode,
          channel.channelName,
          channel.socCode,
          channel.clearingBankCode,
          CHANNEL_TYPE_LABELS[channel.channelType],
        ]
          .filter(Boolean)
          .join(" ")
          .toLowerCase();
        if (!haystack.includes(kw)) return false;
      }
      if (scope && endpointInfo) {
        const isExternal = externalEndpointByChannel.has(channel.channelCode);
        if (scope === "EXTERNAL" && !isExternal) return false;
        if (scope === "INTERNAL" && isExternal) return false;
      }
      const chReadiness = readiness?.channels?.[channel.channelCode];
      if (sessionFilter) {
        const currentSession =
          chReadiness?.sessionStatus ?? sessionStatusOf(channel.channelCode);
        if (currentSession !== sessionFilter) return false;
      }
      if (healthFilter) {
        const inactive = isChannelInactive(channel.channelStatus);
        const fault = Boolean(chReadiness?.operatingFault);
        if (healthFilter === "ACTIVE" && (inactive || fault)) return false;
        if (healthFilter === "INACTIVE" && !inactive) return false;
        if (healthFilter === "FAULT" && !fault) return false;
      }
      return true;
    });
  }, [
    businessChannels,
    channelFilters,
    endpointInfo,
    externalEndpointByChannel,
    readiness,
    sessionStatusOf,
  ]);

  const channelTotal = filteredChannels.length;
  const maxChannelPage = Math.max(0, Math.ceil(channelTotal / channelPageSize) - 1);
  const safeChannelPage = Math.min(channelPage, maxChannelPage);

  useEffect(() => {
    if (channelPage !== safeChannelPage) setChannelPage(safeChannelPage);
  }, [channelPage, safeChannelPage]);

  const pagedChannels = useMemo(
    () =>
      filteredChannels.slice(
        safeChannelPage * channelPageSize,
        safeChannelPage * channelPageSize + channelPageSize,
      ),
    [channelPageSize, filteredChannels, safeChannelPage],
  );

  const channelRangeStart =
    channelTotal === 0 ? 0 : safeChannelPage * channelPageSize + 1;
  const channelRangeEnd = Math.min(
    (safeChannelPage + 1) * channelPageSize,
    channelTotal,
  );

  const updateChannelFilter = (field, value) => {
    setChannelFilters((current) => ({ ...current, [field]: value }));
    setChannelPage(0);
  };

  const resetChannelFilters = () => {
    setChannelFilters({ ...EMPTY_CHANNEL_FILTERS });
    setChannelPage(0);
  };

  return (
    <div className="subject-channel-panel">
      <section className="panel message-panel">
        <div className="panel-title">
          <div>
            <h3>业务办理渠道 · 五维健康矩阵</h3>
            <p>
              一屏核对主数据、CCM013 证书、CCM005 会话、PKM 公钥与 CCM014 运行状态；展开可查看下属 9 位机构参与者与交易员。
            </p>
          </div>
          <div className="subject-gate-summary">
            <span>当前门禁：</span>
            <span
              className={`subject-gate-tag${
                gates.requireCertificateBinding ? " is-on" : ""
              }`}
            >
              证书 {gates.requireCertificateBinding ? "开" : "关"}
            </span>
            <span
              className={`subject-gate-tag${gates.requireLogin ? " is-on" : ""}`}
            >
              登录 {gates.requireLogin ? "开" : "关"}
            </span>
            <span
              className={`subject-gate-tag${
                gates.requirePkmRegistration ? " is-on" : ""
              }`}
            >
              PKM {gates.requirePkmRegistration ? "开" : "关"}
            </span>
          </div>
        </div>

        {sessionLoading && (
          <p className="muted subject-session-feedback">正在加载渠道会话与门禁状态…</p>
        )}
        {sessionNotice && (
          <p className="public-control-notice subject-session-feedback">
            {sessionNotice}
          </p>
        )}
        {sessionError && (
          <p className="public-control-error subject-session-feedback">
            {sessionError}
          </p>
        )}
        {endpointBanner.text && (
          <p
            className={`${
              endpointBanner.type === "error"
                ? "public-control-error"
                : "public-control-notice"
            } subject-session-feedback`}
            role="status"
          >
            {endpointBanner.text}
          </p>
        )}

        <div className="message-filter-bar channel-filter-bar subject-filter-bar">
          <label className="filter-field" htmlFor="channel-matrix-keyword">
            <span>渠道代码 / 名称</span>
            <input
              id="channel-matrix-keyword"
              value={channelFilters.keyword}
              onChange={(event) =>
                updateChannelFilter("keyword", event.target.value)
              }
              placeholder="渠道代码、名称、信用代码或清算行号"
              autoComplete="off"
            />
          </label>
          <label className="filter-field" htmlFor="channel-matrix-scope">
            <span>渠道属性</span>
            <select
              id="channel-matrix-scope"
              value={channelFilters.deliveryScope}
              onChange={(event) =>
                updateChannelFilter("deliveryScope", event.target.value)
              }
            >
              <option value="">全部渠道</option>
              <option value="EXTERNAL">外部直连渠道</option>
              <option value="INTERNAL">内部虚拟渠道</option>
            </select>
          </label>
          <label className="filter-field" htmlFor="channel-matrix-session">
            <span>会话状态</span>
            <select
              id="channel-matrix-session"
              value={channelFilters.sessionStatus}
              onChange={(event) =>
                updateChannelFilter("sessionStatus", event.target.value)
              }
            >
              <option value="">全部会话</option>
              <option value="LOGGED_IN">已登录（LOGGED_IN）</option>
              <option value="LOGGED_OUT">已退出（LOGGED_OUT）</option>
              <option value="FORCED_OUT">强制退出（FORCED_OUT）</option>
            </select>
          </label>
          <label className="filter-field" htmlFor="channel-matrix-health">
            <span>运行与主数据状态</span>
            <select
              id="channel-matrix-health"
              value={channelFilters.healthStatus}
              onChange={(event) =>
                updateChannelFilter("healthStatus", event.target.value)
              }
            >
              <option value="">全部状态</option>
              <option value="ACTIVE">有效且运行正常</option>
              <option value="INACTIVE">主数据停用</option>
              <option value="FAULT">FA00 故障拦截</option>
            </select>
          </label>
          <button
            type="button"
            className="ghost filter-reset"
            onClick={resetChannelFilters}
          >
            重置筛选
          </button>
        </div>

        <div className="subject-channel-card-list">
          {pagedChannels.map((channel) => {
            const inactive = isChannelInactive(channel.channelStatus);
            const chReadiness = readiness?.channels?.[channel.channelCode];
            const sessionStatus =
              chReadiness?.sessionStatus ?? sessionStatusOf(channel.channelCode);
            const sessionLabel =
              SESSION_STATUS_LABELS[sessionStatus] ?? sessionStatus;
            const certBound = Boolean(chReadiness?.certBound);
            const pkmRegistered = Boolean(chReadiness?.pkmRegistered);
            const operatingFault = Boolean(chReadiness?.operatingFault);
            const channelBranches =
              branchesByChannel.get(channel.channelCode) ?? [];
            const expanded = expandedChannels.has(channel.channelCode);

            return (
              <article
                key={channel.channelCode}
                className={`subject-channel-card${
                  inactive ? " is-inactive" : ""
                }${operatingFault ? " is-fault" : ""}`}
              >
                <div className="subject-channel-card-main">
                  <div className="subject-channel-card-info">
                    <div className="subject-channel-card-head">
                      <span className="subject-copy-line">
                        <strong className="mono subject-channel-code-chip">
                          {channel.channelCode}
                        </strong>
                        <button
                          type="button"
                          className="subject-copy-btn"
                          title="复制渠道代码"
                          onClick={() =>
                            onCopy(channel.channelCode, "渠道代码")
                          }
                        >
                          复制
                        </button>
                      </span>
                      <strong className="subject-channel-name">
                        {channel.channelName}
                      </strong>
                      <span className="subject-channel-type-badge">
                        {CHANNEL_TYPE_LABELS[channel.channelType] ??
                          channel.channelType ??
                          "-"}
                      </span>
                    </div>

                    {/* 5-Dimension Readiness Matrix */}
                    <div
                      className="subject-health-matrix"
                      aria-label="五维联调健康状态"
                    >
                      <span
                        className={`subject-health-pill ${
                          inactive ? "is-error" : "is-ok"
                        }`}
                      >
                        {inactive ? "✕ 主数据停用" : "✓ 主数据有效"}
                      </span>
                      {!chReadiness && readinessError ? (
                        <span
                          className="subject-health-pill is-warn"
                          title={readinessError}
                        >
                          ! 准入/健康状态读取失败
                        </span>
                      ) : (
                        <>
                          <a
                            className={`subject-health-pill ${
                              certBound
                                ? "is-ok"
                                : gates.requireCertificateBinding
                                  ? "is-error"
                                  : "is-warn"
                            }`}
                            href="#public-control"
                            title="前往公共控制 / CCM.013 管理证书绑定"
                          >
                            {certBound ? "✓ CCM013 已绑证" : "! CCM013 未绑证 →"}
                          </a>
                          <span
                            className={`subject-health-pill ${
                              sessionStatus === "LOGGED_IN"
                                ? "is-ok"
                                : sessionStatus === "FORCED_OUT" ||
                                    gates.requireLogin
                                  ? "is-error"
                                  : "is-warn"
                            }`}
                          >
                            {sessionStatus === "LOGGED_IN"
                              ? "✓ 会话已登录"
                              : `! 会话${sessionLabel}`}
                          </span>
                          <a
                            className={`subject-health-pill ${
                              pkmRegistered
                                ? "is-ok"
                                : gates.requirePkmRegistration
                                  ? "is-error"
                                  : "is-warn"
                            }`}
                            href="#security"
                            title="前往安全控制 / PKM 管理公钥登记"
                          >
                            {pkmRegistered ? "✓ PKM 已登记" : "! PKM 未登记 →"}
                          </a>
                          <span
                            className={`subject-health-pill ${
                              operatingFault ? "is-error" : "is-ok"
                            }`}
                          >
                            {operatingFault
                              ? "✕ FA00 故障拦截"
                              : "✓ FA01 运行正常"}
                          </span>
                        </>
                      )}
                    </div>

                    <div className="subject-channel-meta-line">
                      <span>
                        信用代码{" "}
                        <strong className="mono">
                          {channel.socCode ?? "-"}
                        </strong>
                      </span>
                      <span>
                        清算行号{" "}
                        <strong className="mono">
                          {channel.clearingBankCode ?? "-"}
                        </strong>
                      </span>
                      <span>
                        清算模式{" "}
                        <strong>
                          {CLEARING_MODE_LABELS[channel.clearingMode] ??
                            channel.clearingMode ??
                            "-"}
                        </strong>
                      </span>
                      <span>
                        结算确认{" "}
                        <strong>
                          {SETTLE_CONFIRM_LABELS[
                            channel.settlementConfirmation
                          ] ??
                            channel.settlementConfirmation ??
                            "-"}
                        </strong>
                      </span>
                      <span>
                        生效{" "}
                        <strong className="mono">
                          {formatDate(channel.effectiveFrom)}
                        </strong>
                      </span>
                    </div>

                    {endpointInfo &&
                      (externalEndpointByChannel.has(channel.channelCode) ? (
                        (() => {
                          const ep = externalEndpointByChannel.get(
                            channel.channelCode,
                          );
                          const hasOverride = Boolean(ep?.overrideUrl);
                          const isEditing = editingChannel === channel.channelCode;
                          const probe = channelProbeByCode[channel.channelCode];
                          return (
                            <div className="subject-channel-callback-bar">
                              {isEditing ? (
                                <div className="subject-channel-callback-editor">
                                  <span className="subject-callback-badge is-override">
                                    配置 {channel.channelCode} 下行回调
                                  </span>
                                  <input
                                    type="text"
                                    className="mono"
                                    value={editingUrl}
                                    onChange={(event) =>
                                      setEditingUrl(event.target.value)
                                    }
                                    placeholder="如 http://10.0.0.12:8081/cpes/downlink"
                                    autoComplete="off"
                                  />
                                  <button
                                    type="button"
                                    className="primary"
                                    disabled={endpointSaving}
                                    onClick={() =>
                                      saveChannelCallback(channel.channelCode)
                                    }
                                  >
                                    保存分流
                                  </button>
                                  <button
                                    type="button"
                                    className="secondary"
                                    disabled={
                                      probeBusyChannel === channel.channelCode
                                    }
                                    onClick={() =>
                                      probeChannelCallback(
                                        channel.channelCode,
                                        editingUrl.trim(),
                                      )
                                    }
                                  >
                                    {probeBusyChannel === channel.channelCode
                                      ? "探测中…"
                                      : "探测"}
                                  </button>
                                  {hasOverride && (
                                    <button
                                      type="button"
                                      className="ghost"
                                      disabled={endpointSaving}
                                      onClick={() =>
                                        resetChannelCallback(channel.channelCode)
                                      }
                                    >
                                      恢复全局默认
                                    </button>
                                  )}
                                  <button
                                    type="button"
                                    className="ghost"
                                    onClick={() => setEditingChannel("")}
                                  >
                                    取消
                                  </button>
                                </div>
                              ) : (
                                <div className="subject-channel-callback-summary">
                                  <span
                                    className={`subject-callback-badge ${
                                      hasOverride ? "is-override" : ""
                                    }`}
                                  >
                                    {hasOverride ? "专属分流" : "全局默认回调"}
                                  </span>
                                  <span
                                    className="mono subject-callback-url"
                                    title={ep?.effectiveUrl || "未配置回调地址"}
                                  >
                                    {ep?.effectiveUrl || "未配置回调地址"}
                                  </span>
                                  <button
                                    type="button"
                                    className="subject-copy-btn"
                                    onClick={() =>
                                      startEditCallback(channel.channelCode)
                                    }
                                  >
                                    配置回调地址
                                  </button>
                                  <button
                                    type="button"
                                    className="subject-copy-btn"
                                    disabled={
                                      probeBusyChannel === channel.channelCode
                                    }
                                    onClick={() =>
                                      probeChannelCallback(channel.channelCode)
                                    }
                                  >
                                    {probeBusyChannel === channel.channelCode
                                      ? "探测中…"
                                      : "探测"}
                                  </button>
                                </div>
                              )}
                              {probe && (
                                <small
                                  className={`subject-callback-probe ${
                                    probe.reachable ? "is-ok" : "is-fail"
                                  }`}
                                >
                                  {probe.reachable ? "✓ " : "✕ "}
                                  {probe.summary}
                                </small>
                              )}
                            </div>
                          );
                        })()
                      ) : (
                        <div className="subject-channel-callback-bar is-internal">
                          <div className="subject-channel-callback-summary">
                            <span className="subject-callback-badge is-internal">
                              内部虚拟渠道
                            </span>
                            <span className="subject-callback-internal-note">
                              本机模拟闭环处理，不创建 HTTP 下行任务，无需配置回调地址
                            </span>
                          </div>
                        </div>
                      ))}
                  </div>

                  <div className="subject-channel-card-actions">
                    <div className="operation-group">
                      {(() => {
                        const isSupplyChain =
                          String(channel.channelType ?? "")
                            .trim()
                            .toUpperCase() === "MT05" ||
                          String(channel.channelType ?? "")
                            .trim()
                            .toUpperCase() === "SUPPLY_CHAIN";
                        const canLogout = sessionStatus === "LOGGED_IN";
                        return (
                          <>
                            <button
                              type="button"
                              className={
                                sessionStatus === "LOGGED_IN"
                                  ? "ghost"
                                  : "primary"
                              }
                              disabled={
                                Boolean(sessionBusy) ||
                                inactive ||
                                isSupplyChain
                              }
                              title={
                                isSupplyChain
                                  ? "按附录1规范，供应链平台（MT05）不适用 CCM.005 登录/退出"
                                  : inactive
                                    ? "停用渠道不能登录"
                                    : "发送 CCM005 登录"
                              }
                              onClick={() =>
                                onChannelAction(channel.channelCode, "login")
                              }
                            >
                              {sessionBusy === `${channel.channelCode}-login`
                                ? "登录中…"
                                : "登录"}
                            </button>
                            <button
                              type="button"
                              className="ghost"
                              disabled={
                                Boolean(sessionBusy) ||
                                inactive ||
                                isSupplyChain ||
                                !canLogout
                              }
                              title={
                                isSupplyChain
                                  ? "按附录1规范，供应链平台（MT05）不适用 CCM.005 登录/退出"
                                  : inactive
                                    ? "停用渠道不能退出"
                                    : !canLogout
                                      ? "当前非已登录状态，无需退出"
                                      : "发送 CCM005 退出"
                              }
                              onClick={() =>
                                onChannelAction(channel.channelCode, "logout")
                              }
                            >
                              {sessionBusy === `${channel.channelCode}-logout`
                                ? "退出中…"
                                : "退出"}
                            </button>
                          </>
                        );
                      })()}
                    </div>
                    <div className="operation-group">
                      <button
                        type="button"
                        className="ghost"
                        onClick={() =>
                          onShowEnterprisesByChannel(channel.channelCode)
                        }
                      >
                        查看企业报备 →
                      </button>
                      <button
                        type="button"
                        className="ghost"
                        onClick={() =>
                          onShowBranchesByChannel?.(channel.channelCode)
                        }
                      >
                        机构列表 ({channelBranches.length}) →
                      </button>
                      <button
                        type="button"
                        className="ghost"
                        onClick={() => onOpenDiagnostic(channel.channelCode)}
                      >
                        渠道详情
                      </button>
                      <button
                        type="button"
                        className="ghost"
                        aria-expanded={expanded}
                        onClick={() => toggleExpand(channel.channelCode)}
                      >
                        {expanded
                          ? `收起预览 ▴`
                          : `展开预览 (${channelBranches.length}) ▾`}
                      </button>
                    </div>
                  </div>
                </div>

                {expanded && (
                  <div className="subject-channel-branches">
                    {channelBranches.length === 0 ? (
                      <p className="muted">该渠道下暂无登记机构参与者</p>
                    ) : (
                      <div className="subject-branch-grid">
                        {channelBranches.map((branch) => {
                          const branchTraders =
                            tradersByBranch.get(branch.participantCode) ?? [];
                          return (
                            <div
                              className="subject-branch-card"
                              key={branch.participantCode}
                            >
                              <div className="subject-branch-head">
                                <span className="subject-copy-line">
                                  <strong className="mono">
                                    {branch.participantCode}
                                  </strong>
                                  <button
                                    type="button"
                                    className="subject-copy-btn"
                                    title="复制 9 位机构参与者代码"
                                    onClick={() =>
                                      onCopy(
                                        branch.participantCode,
                                        "机构参与者代码",
                                      )
                                    }
                                  >
                                    复制机构号
                                  </button>
                                </span>
                                <StatusPill
                                  value={resolveBranchStatus(branch)}
                                  labels={BRANCH_STATUS_LABELS}
                                />
                              </div>
                              <div className="subject-branch-name">
                                {branch.fullNameZh ||
                                  branch.shortNameZh ||
                                  "未登记机构名称"}
                              </div>
                              <div className="subject-branch-traders">
                                <span>交易员（{branchTraders.length}）：</span>
                                {branchTraders.length === 0 ? (
                                  <span className="muted">暂无</span>
                                ) : (
                                  branchTraders.map((trader) => (
                                    <span
                                      key={`${trader.participantCode}-${trader.userId}`}
                                      className="subject-trader-chip mono"
                                      title={trader.userName || trader.userId}
                                    >
                                      {trader.userId}
                                      {trader.userName
                                        ? ` ${trader.userName}`
                                        : ""}
                                    </span>
                                  ))
                                )}
                                {onOpenBranch && (
                                  <button
                                    type="button"
                                    className="subject-copy-btn subject-branch-detail-link"
                                    onClick={() => onOpenBranch(branch)}
                                  >
                                    查看机构详情 →
                                  </button>
                                )}
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </div>
                )}
              </article>
            );
          })}
          {pagedChannels.length === 0 && (
            <p className="empty">
              {businessChannels.length === 0
                ? "暂无可展示的业务办理渠道"
                : "暂无符合筛选条件的业务办理渠道"}
            </p>
          )}
        </div>

        <PaginationBar
          total={channelTotal}
          page={safeChannelPage}
          pageSize={channelPageSize}
          pageSizeOptions={CHANNEL_PAGE_SIZE_OPTIONS}
          onPageChange={setChannelPage}
          onPageSizeChange={(size) => {
            setChannelPageSize(size);
            setChannelPage(0);
          }}
        >
          <span>共 {channelTotal} 条</span>
          <small>
            当前 {channelRangeStart}-{channelRangeEnd}
          </small>
        </PaginationBar>

        <p className="muted subject-session-note-block">
          CCM005 的 PtcptSgntr 只是结构占位，模拟器不验签；渠道会话不是生产级身份认证。外部渠道的 CCM006 发送状态请到“异步下行”页查看。
        </p>
      </section>

      <section className="panel message-panel">
        <div className="panel-title">
          <div>
            <h3>机构承接关系</h3>
            <p>
              被承接机构与承接机构的对应关系；建立承接关系不调整票据信息和历史行为
            </p>
          </div>
          <span className="failure-total-label">共 {relations.length} 条</span>
        </div>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>关系类型</th>
                <th>状态</th>
                <th>被承接机构</th>
                <th>承接机构</th>
                <th>生效日期</th>
                <th>最近更新</th>
              </tr>
            </thead>
            <tbody>
              {relations.map((relation) => (
                <tr
                  key={`${relation.relation_type}-${relation.original_participant_code}-${relation.current_participant_code}`}
                >
                  <td>
                    {RELATION_TYPE_LABELS[relation.relation_type] ??
                      relation.relation_type ??
                      "-"}
                  </td>
                  <td>
                    <StatusPill
                      value={relation.relation_status}
                      labels={RELATION_STATUS_LABELS}
                    />
                  </td>
                  <td>
                    <strong className="mono">
                      {relation.original_participant_code}
                    </strong>
                    <small>
                      {branchNameByCode.get(
                        relation.original_participant_code,
                      ) ?? "未登记机构名称"}
                    </small>
                  </td>
                  <td>
                    <strong className="mono">
                      {relation.current_participant_code}
                    </strong>
                    <small>
                      {branchNameByCode.get(
                        relation.current_participant_code,
                      ) ?? "未登记机构名称"}
                    </small>
                  </td>
                  <td className="mono">
                    {formatDate(relation.effective_date)}
                  </td>
                  <TimeCell value={relation.updated_at} />
                </tr>
              ))}
              {relations.length === 0 && (
                <tr>
                  <td colSpan="6" className="empty">
                    暂无机构承接关系
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
