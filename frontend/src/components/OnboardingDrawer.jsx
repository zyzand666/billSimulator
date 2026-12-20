import { useCallback, useEffect, useMemo, useState } from "react";
import { SideDrawer } from "./SideDrawer";
import { copyTextSafe } from "../utils/clipboard";
import "../styles/onboardingDrawer.css";

const DVP_LABELS = {
  SUCCEEDED: "正常成功",
  QUEUED: "模拟排队 (CAS.002)",
  FAILED: "模拟失败 (CAS.001)",
};

function summarizeChannelBlocker(ch) {
  const gs = ch?.gateStatus;
  if (!gs || gs.businessReady) return "";
  const reasons = [];
  if (gs.channelInactive) reasons.push(`停用(${ch.channelStatus || "-"})`);
  if (gs.operatingFault) reasons.push("故障 FA00");
  if (gs.certificateBlocked) {
    if (gs.certificateStatus === "EXPIRED") reasons.push("证书过期");
    else if (gs.certificateStatus === "NOT_YET_VALID") reasons.push("证书未生效");
    else reasons.push("缺 CCM.013");
  }
  if (gs.sessionBlocked) {
    reasons.push(gs.sessionStatus === "FORCED_OUT" ? "已强退" : "未登录");
  }
  if (gs.pkmBlocked) reasons.push("缺 PKM.003");
  return reasons.slice(0, 2).join(" · ") || "受门禁拦截";
}

function buildChannelGateItems(ch) {
  const gs = ch?.gateStatus;
  if (!gs) return [];
  const items = [];
  if (gs.channelInactive) {
    items.push({
      key: "channel",
      label: `✕ 渠道停用(${ch.channelStatus || "-"})`,
      tone: "is-blocked",
      href: "#subjects",
      title: "业务渠道主数据非 ACTIVE 状态，点击前往「业务主体」核对",
    });
  }
  items.push({
    key: "ccm014",
    label: gs.operatingFault ? "✕ 运行 FA00 · 去恢复 →" : "✓ 运行 FA01",
    tone: gs.operatingFault ? "is-blocked" : "is-ok",
    href: "#public-control",
    title: gs.operatingFault
      ? "CCM.014 故障门禁生效中：需下发 FA01 恢复（点击前往公共控制）"
      : "CCM.014 渠道运行状态正常",
  });

  const certLabel =
    gs.certificateStatus === "ACTIVE"
      ? "✓ 证书"
      : gs.certificateStatus === "EXPIRED"
        ? gs.certificateBlocked
          ? "✕ 证书过期 · 去换证 →"
          : "证书过期"
        : gs.certificateStatus === "NOT_YET_VALID"
          ? gs.certificateBlocked
            ? "✕ 证书未生效 · 去核对 →"
            : "证书未生效"
          : gs.certificateBlocked
            ? "✕ 未绑证书 · 去绑证 →"
            : "未绑证书";
  items.push({
    key: "ccm013",
    label: certLabel,
    tone:
      gs.certificateStatus === "ACTIVE"
        ? "is-ok"
        : gs.certificateBlocked
          ? "is-blocked"
          : "is-muted",
    href: "#public-control",
    title: "CCM.013.002 数字证书绑定状态（点击前往公共控制）",
  });

  const sessLabel =
    gs.sessionStatus === "LOGGED_IN"
      ? "✓ 已登录"
      : gs.sessionStatus === "FORCED_OUT"
        ? gs.sessionBlocked
          ? "✕ 已强退 · 去登录 →"
          : "已强退"
        : gs.sessionBlocked
          ? "✕ 未登录 · 去登录 →"
          : "未登录";
  items.push({
    key: "ccm005",
    label: sessLabel,
    tone:
      gs.sessionStatus === "LOGGED_IN"
        ? "is-ok"
        : gs.sessionBlocked
          ? "is-blocked"
          : "is-muted",
    href: "#subjects",
    title: "CCM.005.002 渠道登录会话状态（点击前往业务主体）",
  });

  items.push({
    key: "pkm003",
    label: gs.pkmRegistered
      ? "✓ PKM 公钥"
      : gs.pkmBlocked
        ? "✕ PKM 未登记 · 去登记 →"
        : "PKM 未登记",
    tone: gs.pkmRegistered ? "is-ok" : gs.pkmBlocked ? "is-blocked" : "is-muted",
    href: "#security",
    title: "PKM.003 渠道加密公钥登记状态（点击前往安全控制）",
  });
  return items;
}

function buildCompactRouteNote(ch) {
  const sum = ch?.activeRoutingSummary;
  const fallback = ch?.effectiveDownlinkUrl || "未配置";
  const shortUrl = fallback.replace(/^https?:\/\//, "");
  if (sum?.hasSmartOverride) {
    const parts = [];
    if (sum.billClaimCount > 0) parts.push(`${sum.billClaimCount} 认领`);
    if (sum.lineageWorkstationCount > 0) parts.push("血缘优先");
    if (sum.patternRuleCount > 0) parts.push(`${sum.patternRuleCount} 规则`);
    return `${parts.join("/")} → ${shortUrl}`;
  }
  return `兜底 → ${shortUrl}`;
}

export function OnboardingDrawer({ open, onClose }) {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [copiedKey, setCopiedKey] = useState("");
  const [showRoutingDetail, setShowRoutingDetail] = useState(false);
  const [showGatesDetail, setShowGatesDetail] = useState(false);
  const [channelFilter, setChannelFilter] = useState("all");
  const [channelQuery, setChannelQuery] = useState("");
  const [expandedChannelCode, setExpandedChannelCode] = useState(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const response = await fetch("/api/system/onboarding");
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "加载接入速查信息失败");
      }
      setData(body);
      setExpandedChannelCode((prev) => {
        const list = body?.externalChannels ?? [];
        if (prev && list.some((c) => c.channelCode === prev)) return prev;
        const firstReady = list.find((c) => c.gateStatus?.businessReady);
        return firstReady?.channelCode ?? list[0]?.channelCode ?? null;
      });
    } catch (err) {
      setError(err.message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (open) {
      load();
    }
  }, [open, load]);

  const handleCopy = async (key, text) => {
    if (!text || text === "-") return;
    const ok = await copyTextSafe(text);
    if (ok) {
      setCopiedKey(key);
      window.setTimeout(() => {
        setCopiedKey((current) => (current === key ? "" : current));
      }, 1500);
    }
  };

  const navigateRoutingTab = (tab) => {
    if (typeof window !== "undefined") {
      window.dispatchEvent(
        new CustomEvent("downlinks:open-routing-tab", { detail: { tab } }),
      );
    }
    onClose?.();
  };

  const origin =
    typeof window !== "undefined" ? window.location.origin : "http://localhost:8080";
  const fullInboundUrl = `${origin}${data?.inboundPath ?? "/exchange/inbound"}`;
  const gates = data?.gates ?? {};
  const downlink = data?.downlink ?? {};
  const smart = data?.smartRouting ?? {};
  const smartEnabled = smart.enabled !== false;
  const myWorkstation = smart.myWorkstation ?? null;
  const myWorkstations = Array.isArray(smart.myWorkstations)
    ? smart.myWorkstations
    : [];
  const externalChannels = useMemo(
    () => data?.externalChannels ?? [],
    [data?.externalChannels],
  );
  const channelOverrideCount = downlink.channelOverrideCount ?? 0;

  const readyCount = useMemo(
    () => externalChannels.filter((c) => c.gateStatus?.businessReady).length,
    [externalChannels],
  );
  const blockedCount = externalChannels.length - readyCount;

  const filteredChannels = useMemo(() => {
    const q = channelQuery.trim().toLowerCase();
    return externalChannels.filter((ch) => {
      if (channelFilter === "ready" && !ch.gateStatus?.businessReady) return false;
      if (channelFilter === "blocked" && ch.gateStatus?.businessReady) return false;
      if (!q) return true;
      if (
        (ch.channelCode || "").toLowerCase().includes(q) ||
        (ch.channelName || "").toLowerCase().includes(q)
      ) {
        return true;
      }
      if (
        (ch.branches ?? []).some(
          (b) =>
            (b.participantCode || "").toLowerCase().includes(q) ||
            (b.name || "").toLowerCase().includes(q),
        )
      ) {
        return true;
      }
      if (
        (ch.enterprises ?? []).some(
          (e) =>
            (e.customerName || "").toLowerCase().includes(q) ||
            (e.socCode || "").toLowerCase().includes(q) ||
            (e.ticketAccounts ?? []).some((a) => a.toLowerCase().includes(q)) ||
            (e.settlementAccounts ?? []).some((a) => a.toLowerCase().includes(q)),
        )
      ) {
        return true;
      }
      return false;
    });
  }, [externalChannels, channelFilter, channelQuery]);

  // 搜索时若当前展开项不在结果中，自动展开首个命中项方便复制
  useEffect(() => {
    if (!channelQuery.trim() || filteredChannels.length === 0) return;
    if (!filteredChannels.some((c) => c.channelCode === expandedChannelCode)) {
      setExpandedChannelCode(filteredChannels[0].channelCode);
    }
  }, [channelQuery, filteredChannels, expandedChannelCode]);

  const activeGateNames = useMemo(() => {
    const names = [];
    if (gates.requireCertificateBinding) names.push("证书");
    if (gates.requireLogin) names.push("登录");
    if (gates.requirePkmRegistration) names.push("PKM");
    if (gates.validateMessageLength) names.push("长度校验");
    return names;
  }, [gates]);

  const myWorkstationActive = Boolean(
    myWorkstation && myWorkstation.enabled && myWorkstation.lineageEnabled && smartEnabled,
  );

  return (
    <SideDrawer
      open={open}
      onClose={onClose}
      title="联调接入速查"
      subtitle="入站地址、本机回调、门禁状态与外部联调账号一屏速查"
      actions={
        <button
          type="button"
          className="ghost"
          disabled={loading}
          onClick={load}
        >
          {loading ? "刷新中…" : "刷新"}
        </button>
      }
    >
      {error && <p className="public-control-error">{error}</p>}
      {loading && !data && <p className="muted">正在加载接入速查数据…</p>}

      {data && (
        <div className="ob-root">
          {/* 顶部极简环境条 */}
          <div className="ob-env-strip">
            <div className="ob-env-left">
              {data.environmentName && (
                <span className="ob-env-badge">{data.environmentName}</span>
              )}
              <span className="ob-env-date">
                营业日 <span className="mono">{data.businessDate}</span>
              </span>
              <span
                className={`ob-env-stage ${
                  data.systemStatus === "SS01" ? "is-closed" : "is-open"
                }`}
              >
                {data.systemStatus === "SS01" ? "日终阶段 SS01" : "营业阶段 SS00"}
              </span>
            </div>
            <span className="ob-conn-sub mono">
              窗口 {gates.daytimeStart}-{gates.daytimeEnd}
            </span>
          </div>

          {/* 区块 1：发包 & 回调 双行紧凑卡 */}
          <section className="ob-conn-card">
            {/* 上行入站 */}
            <div className="ob-conn-row">
              <div className="ob-conn-head">
                <span className="ob-conn-title">
                  <span className="ob-method-tag">POST</span>
                  <span>上行入站接口</span>
                </span>
                <span className="ob-conn-sub mono">
                  191B 定长头 + UTF-8 XML · {data.inboundContentType}
                </span>
              </div>
              <div className="ob-url-line">
                <code className="ob-url-code">{fullInboundUrl}</code>
                <button
                  type="button"
                  className={`ob-copy-btn${copiedKey === "inbound" ? " is-copied" : ""}`}
                  onClick={() => handleCopy("inbound", fullInboundUrl)}
                >
                  {copiedKey === "inbound" ? "已复制 ✓" : "复制"}
                </button>
              </div>
            </div>

            {/* 本机下行回调 + 折叠 4 级优先级 */}
            <div className="ob-conn-row">
              <div className="ob-conn-head">
                <span className="ob-conn-title">
                  <span
                    className={`ob-dot ${
                      myWorkstationActive
                        ? "is-ok"
                        : myWorkstation
                          ? "is-warn"
                          : "is-muted"
                    }`}
                    aria-hidden="true"
                  />
                  <span>
                    {myWorkstationActive
                      ? "本机回调已生效"
                      : myWorkstation
                        ? !smartEnabled
                          ? "智能分流已暂停"
                          : !myWorkstation.enabled
                            ? "本机名片已停用"
                            : "血缘染色未开启"
                        : "未登记本机回调名片"}
                  </span>
                  <span className="ob-conn-sub mono">
                    {myWorkstation ? `${myWorkstation.devName} · ` : ""}
                    {smart.currentClientIp || "未知 IP"}
                    {myWorkstations.length > 1 ? ` (+${myWorkstations.length - 1})` : ""}
                  </span>
                </span>
                <button
                  type="button"
                  className="ob-text-link"
                  onClick={() => setShowRoutingDetail((v) => !v)}
                >
                  {showRoutingDetail ? "收起分流 ▴" : "分流优先级 (4 级) ▾"}
                </button>
              </div>

              {myWorkstation ? (
                <div className="ob-url-line">
                  <code className="ob-url-code">{myWorkstation.callbackUrl}</code>
                  <button
                    type="button"
                    className={`ob-copy-btn${copiedKey === "my-cb" ? " is-copied" : ""}`}
                    onClick={() => handleCopy("my-cb", myWorkstation.callbackUrl)}
                  >
                    {copiedKey === "my-cb" ? "已复制 ✓" : "复制"}
                  </button>
                </div>
              ) : (
                <div className="ob-url-line">
                  <span className="ob-conn-sub">
                    未登记时发起的业务下行将按规则分流或全局默认兜底投递
                  </span>
                  <a
                    href="#downlinks?routingTab=workstations"
                    className="ob-copy-btn"
                    style={{ textDecoration: "none" }}
                    onClick={() => navigateRoutingTab("workstations")}
                  >
                    登记名片
                  </a>
                </div>
              )}

              <div className="ob-fallback-line">
                <span className="ob-fallback-url">
                  全局兜底：{downlink.effectiveDefaultUrl || "未配置"}
                </span>
                <span className="ob-inline-links">
                  <a
                    href="#downlinks?routingTab=workstations"
                    className="ob-text-link"
                    onClick={() => navigateRoutingTab("workstations")}
                  >
                    管理名片
                  </a>
                  <a
                    href="#downlinks?routingTab=channels"
                    className="ob-text-link"
                    onClick={() => navigateRoutingTab("channels")}
                  >
                    配置兜底
                  </a>
                  <a
                    href="#downlinks?routingTab=dryrun"
                    className="ob-text-link"
                    onClick={() => navigateRoutingTab("dryrun")}
                  >
                    路由测算
                  </a>
                </span>
              </div>

              {showRoutingDetail && (
                <div className="ob-collapse-box">
                  <div className="ob-route-chain" aria-label="四级下行路由优先级">
                    <span className="ob-chain-node">✋ 人工改派</span>
                    <span className="ob-chain-sep">&gt;</span>
                    <a
                      href="#downlinks?routingTab=claims"
                      className={`ob-chain-node${smartEnabled ? "" : " is-muted"}`}
                      onClick={() => navigateRoutingTab("claims")}
                    >
                      ① 认领 <strong>{smart.activeBillClaimCount ?? 0}</strong>
                    </a>
                    <span className="ob-chain-sep">→</span>
                    <a
                      href="#downlinks?routingTab=workstations"
                      className={`ob-chain-node${
                        myWorkstationActive ? " is-active" : smartEnabled ? "" : " is-muted"
                      }`}
                      onClick={() => navigateRoutingTab("workstations")}
                    >
                      ② 血缘 <strong>{smart.lineageWorkstationCount ?? 0} 名片</strong>
                    </a>
                    <span className="ob-chain-sep">→</span>
                    <a
                      href="#downlinks?routingTab=rules"
                      className={`ob-chain-node${smartEnabled ? "" : " is-muted"}`}
                      onClick={() => navigateRoutingTab("rules")}
                    >
                      ③ 规则 <strong>{smart.activePatternRuleCount ?? 0}</strong>
                    </a>
                    <span className="ob-chain-sep">→</span>
                    <a
                      href="#downlinks?routingTab=channels"
                      className="ob-chain-node"
                      onClick={() => navigateRoutingTab("channels")}
                    >
                      ④ 渠道({channelOverrideCount})/默认兜底
                    </a>
                  </div>
                  <p className="ob-collapse-note">
                    自动按请求来源 IP 识别本机工作站；未命中上层认领/血缘/规则时，按第 ④ 级渠道专属或全局默认地址投递。
                  </p>
                </div>
              )}
            </div>
          </section>

          {/* 区块 2：单行门禁摘要条 + 按需展开 */}
          <section className="ob-gate-bar">
            <div className="ob-gate-summary-row">
              <div className="ob-gate-summary-left">
                <span className="ob-gate-summary-title">当前门禁</span>
                {activeGateNames.length > 0 ? (
                  <span className="ob-pill is-warn">
                    已开启：{activeGateNames.join(" · ")}
                  </span>
                ) : (
                  <span className="ob-pill is-ok">安全门禁均已关闭</span>
                )}
                {gates.dvpClearingOutcome && gates.dvpClearingOutcome !== "SUCCEEDED" && (
                  <span className="ob-pill is-err">
                    DVP：{DVP_LABELS[gates.dvpClearingOutcome] ?? gates.dvpClearingOutcome}
                  </span>
                )}
                {gates.tradeValidationMode && gates.tradeValidationMode !== "OFF" && (
                  <span className="ob-pill is-neutral">
                    贸易校验：{gates.tradeValidationMode}
                  </span>
                )}
              </div>
              <button
                type="button"
                className="ob-text-link"
                onClick={() => setShowGatesDetail((v) => !v)}
              >
                {showGatesDetail ? "收起 ▴" : "详情 ▾"}
              </button>
            </div>

            {showGatesDetail && (
              <div className="ob-gate-detail-grid">
                <div className="ob-gate-detail-item">
                  <span className="ob-gate-detail-label">CCM.013 证书门禁</span>
                  <span
                    className={`ob-gate-detail-val${
                      gates.requireCertificateBinding ? " is-on" : ""
                    }`}
                  >
                    {gates.requireCertificateBinding ? "开启" : "关闭"}
                  </span>
                </div>
                <div className="ob-gate-detail-item">
                  <span className="ob-gate-detail-label">CCM.005 登录门禁</span>
                  <span
                    className={`ob-gate-detail-val${gates.requireLogin ? " is-on" : ""}`}
                  >
                    {gates.requireLogin ? "开启" : "关闭"}
                  </span>
                </div>
                <div className="ob-gate-detail-item">
                  <span className="ob-gate-detail-label">PKM 公钥门禁</span>
                  <span
                    className={`ob-gate-detail-val${
                      gates.requirePkmRegistration ? " is-on" : ""
                    }`}
                  >
                    {gates.requirePkmRegistration ? "开启" : "关闭"}
                  </span>
                </div>
                <div className="ob-gate-detail-item">
                  <span className="ob-gate-detail-label">长度与摘要校验</span>
                  <span
                    className={`ob-gate-detail-val${
                      gates.validateMessageLength ? " is-on" : ""
                    }`}
                  >
                    {gates.validateMessageLength ? "开启" : "关闭"}
                  </span>
                </div>
                <div className="ob-gate-detail-item">
                  <span className="ob-gate-detail-label">入站报文验签</span>
                  <span
                    className={`ob-gate-detail-val${
                      gates.verifyInboundSignature !== false ? " is-on" : ""
                    }`}
                  >
                    {gates.verifyInboundSignature !== false ? "开启" : "关闭"}
                  </span>
                </div>
                <div className="ob-gate-detail-item">
                  <span className="ob-gate-detail-label">结算截止时点</span>
                  <span className="ob-gate-detail-val mono">
                    {gates.settlementCutoff || "-"}
                  </span>
                </div>
                <div className="ob-gate-detail-item">
                  <span className="ob-gate-detail-label">DVP 清算模拟</span>
                  <span
                    className={`ob-gate-detail-val${
                      gates.dvpClearingOutcome === "SUCCEEDED" ? " is-ok" : " is-on"
                    }`}
                  >
                    {DVP_LABELS[gates.dvpClearingOutcome] ?? gates.dvpClearingOutcome ?? "-"}
                  </span>
                </div>
                <div className="ob-gate-detail-item">
                  <span className="ob-gate-detail-label">贸易背景校验</span>
                  <span className="ob-gate-detail-val mono">
                    {gates.tradeValidationMode || "OFF"}
                  </span>
                </div>
              </div>
            )}
          </section>

          {/* 区块 3：外部联调渠道 & 账号速查（秒搜 + 状态过滤 + 手风琴） */}
          <section className="ob-channels-section">
            <div className="ob-channels-head">
              <h4 className="ob-channels-title">
                外部联调渠道与账号
                <span className="ob-channels-count">
                  ({filteredChannels.length} / {externalChannels.length})
                </span>
              </h4>
              {externalChannels.length > 0 && (
                <div className="ob-seg-tabs" role="tablist" aria-label="渠道就绪筛选">
                  <button
                    type="button"
                    role="tab"
                    aria-selected={channelFilter === "all"}
                    className={`ob-seg-btn${channelFilter === "all" ? " is-active" : ""}`}
                    onClick={() => setChannelFilter("all")}
                  >
                    全部 {externalChannels.length}
                  </button>
                  <button
                    type="button"
                    role="tab"
                    aria-selected={channelFilter === "ready"}
                    className={`ob-seg-btn${channelFilter === "ready" ? " is-active" : ""}`}
                    onClick={() => setChannelFilter("ready")}
                  >
                    可办 {readyCount}
                  </button>
                  <button
                    type="button"
                    role="tab"
                    aria-selected={channelFilter === "blocked"}
                    className={`ob-seg-btn${channelFilter === "blocked" ? " is-active" : ""}`}
                    onClick={() => setChannelFilter("blocked")}
                  >
                    受限 {blockedCount}
                  </button>
                </div>
              )}
            </div>

            {externalChannels.length > 0 && (
              <input
                type="search"
                className="ob-search-input"
                value={channelQuery}
                onChange={(e) => setChannelQuery(e.target.value)}
                placeholder="搜渠道号 / 银行名 / 企业名 / 信用代码 / 账号（支持点击即复制）"
                aria-label="筛选外部联调渠道与企业账号"
              />
            )}

            {externalChannels.length === 0 ? (
              <p className="ob-empty-note">
                当前尚未登记外部业务办理渠道，可先在「业务主体」核对。
              </p>
            ) : filteredChannels.length === 0 ? (
              <p className="ob-empty-note">未匹配到符合条件的渠道或企业账号</p>
            ) : (
              <div className="ob-channel-list">
                {filteredChannels.map((ch) => {
                  const isOpen = expandedChannelCode === ch.channelCode;
                  const ready = Boolean(ch.gateStatus?.businessReady);
                  const blockerText = summarizeChannelBlocker(ch);
                  const gateItems = isOpen ? buildChannelGateItems(ch) : [];
                  const branches = ch.branches ?? [];
                  const enterprises = ch.enterprises ?? [];

                  return (
                    <div
                      key={ch.channelCode}
                      className={`ob-channel-item${isOpen ? " is-open" : ""}`}
                    >
                      <button
                        type="button"
                        className="ob-channel-trigger"
                        aria-expanded={isOpen}
                        onClick={() =>
                          setExpandedChannelCode((cur) =>
                            cur === ch.channelCode ? null : ch.channelCode,
                          )
                        }
                      >
                        <div className="ob-channel-trigger-left">
                          <span className="ob-ch-code">{ch.channelCode}</span>
                          <span className="ob-ch-name" title={ch.channelName}>
                            {ch.channelName}
                          </span>
                          {typeof ch.gateStatus?.businessReady === "boolean" && (
                            <span className={`ob-pill ${ready ? "is-ok" : "is-err"}`}>
                              {ready ? "✓ 可办" : `✕ ${blockerText}`}
                            </span>
                          )}
                        </div>
                        <div className="ob-channel-trigger-right">
                          <span className="mono">
                            {branches.length} 机构 · {enterprises.length} 企业
                          </span>
                          <span className="ob-ch-caret" aria-hidden="true">
                            {isOpen ? "▾" : "▸"}
                          </span>
                        </div>
                      </button>

                      {isOpen && (
                        <div className="ob-channel-body">
                          {gateItems.length > 0 && (
                            <div className="ob-ch-gate-strip">
                              <div className="ob-ch-gate-pills">
                                {gateItems.map((item) => (
                                  <a
                                    key={item.key}
                                    href={item.href}
                                    className={`ob-ch-gate-link ${item.tone}`}
                                    title={item.title}
                                    onClick={onClose}
                                  >
                                    {item.label}
                                  </a>
                                ))}
                              </div>
                              <span
                                className="ob-ch-route-note"
                                title={ch.effectiveDownlinkUrl || "未配置"}
                              >
                                {buildCompactRouteNote(ch)}
                              </span>
                            </div>
                          )}

                          {branches.length > 0 ? (
                            <div className="ob-branches-row">
                              <span className="ob-branches-label">直连机构：</span>
                              {branches.map((b) => {
                                const cKey = `br-${b.participantCode}`;
                                return (
                                  <button
                                    key={b.participantCode}
                                    type="button"
                                    className={`ob-branch-chip mono${
                                      copiedKey === cKey ? " is-copied" : ""
                                    }`}
                                    title={`点击复制 ${b.participantCode}（${b.name}）`}
                                    onClick={() => handleCopy(cKey, b.participantCode)}
                                  >
                                    <span>{b.participantCode}</span>
                                    {b.name && (
                                      <span className="ob-branch-chip-name">
                                        · {b.name}
                                      </span>
                                    )}
                                    {copiedKey === cKey && <span>✓</span>}
                                  </button>
                                );
                              })}
                            </div>
                          ) : (
                            <div className="ob-conn-sub">
                              尚未登记直连机构与企业主体，可在「业务主体」维护。
                            </div>
                          )}

                          {enterprises.length > 0 && (
                            <div className="ob-ent-table-wrap">
                              <table className="ob-ent-table">
                                <thead>
                                  <tr>
                                    <th>企业名称</th>
                                    <th>信用代码</th>
                                    <th>票据账户</th>
                                    <th>结算账户</th>
                                  </tr>
                                </thead>
                                <tbody>
                                  {enterprises.map((ent) => {
                                    const socKey = `soc-${ch.channelCode}-${ent.socCode}`;
                                    const ticketVal =
                                      (ent.ticketAccounts ?? []).slice(0, 2).join(", ") || "-";
                                    const settleVal =
                                      (ent.settlementAccounts ?? []).slice(0, 2).join(", ") || "-";
                                    const firstTicket = ent.ticketAccounts?.[0] ?? "";
                                    const firstSettle = ent.settlementAccounts?.[0] ?? "";
                                    const tkKey = `tk-${ch.channelCode}-${ent.socCode}`;
                                    const stKey = `st-${ch.channelCode}-${ent.socCode}`;

                                    return (
                                      <tr key={`${ch.channelCode}-${ent.socCode}`}>
                                        <td>{ent.customerName}</td>
                                        <td>
                                          <button
                                            type="button"
                                            className={`ob-cell-copy${
                                              copiedKey === socKey ? " is-copied" : ""
                                            }`}
                                            title="点击复制统一社会信用代码"
                                            onClick={() => handleCopy(socKey, ent.socCode)}
                                          >
                                            {ent.socCode}
                                            {copiedKey === socKey ? " ✓" : ""}
                                          </button>
                                        </td>
                                        <td>
                                          {firstTicket ? (
                                            <button
                                              type="button"
                                              className={`ob-cell-copy${
                                                copiedKey === tkKey ? " is-copied" : ""
                                              }`}
                                              title={`点击复制 ${firstTicket}`}
                                              onClick={() => handleCopy(tkKey, firstTicket)}
                                            >
                                              {ticketVal}
                                              {copiedKey === tkKey ? " ✓" : ""}
                                            </button>
                                          ) : (
                                            <span className="muted">-</span>
                                          )}
                                        </td>
                                        <td>
                                          {firstSettle ? (
                                            <button
                                              type="button"
                                              className={`ob-cell-copy${
                                                copiedKey === stKey ? " is-copied" : ""
                                              }`}
                                              title={`点击复制 ${firstSettle}`}
                                              onClick={() => handleCopy(stKey, firstSettle)}
                                            >
                                              {settleVal}
                                              {copiedKey === stKey ? " ✓" : ""}
                                            </button>
                                          ) : (
                                            <span className="muted">-</span>
                                          )}
                                        </td>
                                      </tr>
                                    );
                                  })}
                                </tbody>
                              </table>
                            </div>
                          )}
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </section>
        </div>
      )}
    </SideDrawer>
  );
}
