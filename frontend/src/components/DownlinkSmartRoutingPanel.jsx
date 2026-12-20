import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { BillPackageLink } from "./BillPackageLink";
import { FilterCombobox } from "./FilterCombobox";
import { TimeCell } from "./TimeCell";
import { routeMatchPillClass } from "../utils/downlinkRouting";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import "../styles/smartRouting.css";

export { routeMatchPillClass };

const BUSINESS_TYPE_OPTIONS = [
  // 一、电票全生命周期业务申请（NES.001 ~ NES.016）
  { value: "ISSUANCE", primary: "出票登记", secondary: "ISSUANCE · NES.001.001" },
  { value: "ACCEPTANCE", primary: "提示承兑", secondary: "ACCEPTANCE · NES.002.001" },
  { value: "COLLECTION", primary: "提示收票", secondary: "COLLECTION · NES.003.001" },
  { value: "GUARANTEE", primary: "票据保证", secondary: "GUARANTEE · NES.004.001" },
  { value: "CREDIT_ENHANCEMENT", primary: "票据增信", secondary: "CREDIT_ENHANCEMENT · NES.005.001" },
  { value: "ENDORSEMENT", primary: "背书转让", secondary: "ENDORSEMENT · NES.006.001" },
  { value: "DISCOUNT", primary: "贴现申请", secondary: "DISCOUNT · NES.007.001" },
  { value: "DISCOUNT_REDEMPTION", primary: "回购式贴现赎回", secondary: "DISCOUNT_REDEMPTION · NES.008.001" },
  { value: "PLEDGE", primary: "质押申请", secondary: "PLEDGE · NES.009.001" },
  { value: "PLEDGE_RELEASE", primary: "质押解除", secondary: "PLEDGE_RELEASE · NES.010.001" },
  { value: "PROMPT_PAYMENT", primary: "提示付款", secondary: "PROMPT_PAYMENT · NES.011.001" },
  { value: "ACTIVE_PAYMENT", primary: "主动付款 / 到期划付", secondary: "ACTIVE_PAYMENT · NES.016.001" },
  { value: "RECOURSE", primary: "追索（通知 + 清偿）", secondary: "RECOURSE · NES.012 / NES.013" },
  { value: "RECOURSE_SETTLEMENT", primary: "追索同意清偿", secondary: "RECOURSE_SETTLEMENT · NES.013.001" },
  { value: "BILL_WITHDRAW", primary: "撤票申请", secondary: "BILL_WITHDRAW · NES.014.001" },
  { value: "TRANSFERABILITY_REVOKE", primary: "不得转让标记撤销", secondary: "TRANSFERABILITY_REVOKE · NES.015.001" },
  { value: "BILL_FREEZE", primary: "票据冻结 / 解除冻结", secondary: "BILL_FREEZE · CIM.023.001" },
  // 二、通用业务 / 查询 / 贸易背景（CIM）
  { value: "GENERAL_CANCEL", primary: "通用业务撤销", secondary: "GENERAL_CANCEL · CIM.002" },
  { value: "BILL_INFO_QUERY", primary: "票据详情查询", secondary: "BILL_INFO_QUERY · CIM.024 → CIM.025" },
  { value: "TRADE_INFO", primary: "贸易背景登记与查验", secondary: "TRADE_INFO · CIM.031 / 032 / 033" },
  // 三、票据交易与再贴现（CES.001 ~ CES.037）
  { value: "TRADE_ALL", primary: "全部转贴现 / 回购交易", secondary: "TRADE_ALL · CES.001–019, 028–037" },
  { value: "TRADE_QUOTE", primary: "转贴现对话报价", secondary: "TRADE_QUOTE / BT01 · CES.001–003" },
  { value: "TRADE_REPO_PLEDGE", primary: "质押式回购对话报价", secondary: "TRADE_REPO_PLEDGE / BT02 · CES.004–006" },
  { value: "TRADE_REPO_BUYOUT", primary: "买断式回购对话报价", secondary: "TRADE_REPO_BUYOUT / BT03 · CES.007–009" },
  { value: "TRADE_INQUIRY", primary: "意向询价", secondary: "TRADE_INQUIRY · CES.013–019" },
  { value: "TRADE_CLICK", primary: "转贴现点击成交", secondary: "TRADE_CLICK / TT03 · CES.028–032" },
  { value: "TRADE_ANONYMOUS", primary: "质押式回购匿名点击", secondary: "TRADE_ANONYMOUS / TT02 · CES.033–037" },
  { value: "REDISCOUNT_ALL", primary: "全部再贴现业务", secondary: "REDISCOUNT_ALL · CES.020–027" },
  { value: "REDISCOUNT_PLEDGE", primary: "再贴现质押式回购", secondary: "REDISCOUNT_PLEDGE / RBT02 · CES.020 / 021" },
  { value: "REDISCOUNT_BUYOUT", primary: "再贴现买断", secondary: "REDISCOUNT_BUYOUT / RBT01 · CES.022 / 023" },
  // 四、主体报备 / 公共控制 / 密钥管理（MEM / CCM / PKM）
  { value: "MEM_SUBJECT", primary: "业务主体 / 账户 / 渠道报备", secondary: "MEM_SUBJECT · MEM.001–013" },
  { value: "CCM_CONTROL", primary: "公共控制 / 登录 / 证书 / 查询查复", secondary: "CCM_CONTROL · CCM.001–014" },
  { value: "PKM_KEY", primary: "密钥管理 / 公钥注册", secondary: "PKM_KEY · PKM.001–003" },
];

const QUICK_PATTERNS = [
  { label: "转贴现/再贴现 CES.*", value: "CES.*" },
  { label: "业务主体 MEM.*", value: "MEM.*" },
  { label: "密钥管理 PKM.*", value: "PKM.*" },
  { label: "公共控制 CCM.*", value: "CCM.*" },
  { label: "出票/承兑/收票 NES.001–003", value: "NES.001*,NES.002*,NES.003*" },
  { label: "保证/增信 NES.004–005", value: "NES.004*,NES.005*" },
  { label: "背书 NES.006*", value: "NES.006*" },
  { label: "贴现/赎回 NES.007–008", value: "NES.007*,NES.008*" },
  { label: "质押/解押 NES.009–010", value: "NES.009*,NES.010*" },
  { label: "付款/追索 NES.011–013", value: "NES.011*,NES.012*,NES.013*" },
  { label: "撤票/撤销/主动付款 NES.014–016", value: "NES.014*,NES.015*,NES.016*" },
  { label: "司法冻结/解冻 CIM.023*", value: "CIM.023*" },
  { label: "资金清算 CAS.*", value: "CAS.*" },
  { label: "贸易背景 CIM.031–033", value: "CIM.031*,CIM.032*,CIM.033*" },
];

const QUICK_PORTS = ["8080", "8081", "8082", "9090"];

const PIPELINE_TIERS = [
  {
    key: "claims",
    num: "①",
    icon: "📌",
    title: "票据包认领",
    subtitle: "单包定向接管",
    primary: false,
  },
  {
    key: "workstations",
    num: "②",
    icon: "🎯",
    title: "工作站与血缘染色",
    subtitle: "谁发起回推给谁",
    primary: true,
  },
  {
    key: "rules",
    num: "③",
    icon: "🧭",
    title: "报文 / 业务分流",
    subtitle: "按通配符分流",
    primary: false,
  },
  {
    key: "channels",
    num: "④",
    icon: "🌐",
    title: "渠道与全局默认",
    subtitle: "未命中兜底地址",
    primary: false,
  },
];

const BUSINESS_TYPE_LABEL_MAP = Object.fromEntries(
  BUSINESS_TYPE_OPTIONS.map((item) => [item.value, item.primary]),
);

function buildPresetCallbackUrl(ip, port = "8081") {
  const host = String(ip || "").trim() || "127.0.0.1";
  return `http://${host}:${port}/cpes/downlink`;
}

function applyPresetPortToUrl(currentUrl, fallbackHost, port) {
  const trimmed = String(currentUrl || "").trim();
  if (trimmed) {
    try {
      const parsed = new URL(trimmed);
      if (parsed.protocol === "http:" || parsed.protocol === "https:") {
        parsed.port = String(port);
        return parsed.toString();
      }
    } catch {
      // 忽略无法解析的半截地址，回退使用默认模板
    }
  }
  return buildPresetCallbackUrl(fallbackHost, port);
}

function hasOpenPopupLayer() {
  return Boolean(
    document.querySelector(
      '[data-popup-layer="true"], .dp-popover, [role="listbox"]',
    ),
  );
}

/**
 * 极简工作站绑定 / 编辑弹窗（供任务页状态条「快速绑定本机 / 改地址」与路由页「帮同事登记 / 编辑」共用）。
 */
export function WorkstationFormModal({
  open,
  mode = "quick-self", // 'quick-self' | 'edit' | 'colleague'
  initialWorkstation = null,
  currentClientIp = "",
  externalChannels = [],
  onSaved,
  onProbeUrl,
  probeBusyKey = "",
  onClose,
}) {
  const [devName, setDevName] = useState("");
  const [wsIp, setWsIp] = useState("");
  const [wsChannel, setWsChannel] = useState("*");
  const [callbackUrl, setCallbackUrl] = useState("");
  const [lineageEnabled, setLineageEnabled] = useState(true);
  const [enabled, setEnabled] = useState(true);
  const [remark, setRemark] = useState("");
  const [advancedOpen, setAdvancedOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [probing, setProbing] = useState(false);
  const [modalProbeResult, setModalProbeResult] = useState(null);

  useEffect(() => {
    if (!open) return;
    setError("");
    setModalProbeResult(null);
    if (initialWorkstation) {
      setDevName(initialWorkstation.devName || "");
      setWsIp(initialWorkstation.workstationIp || "");
      setWsChannel(initialWorkstation.channelCode || "*");
      setCallbackUrl(initialWorkstation.callbackUrl || "");
      setLineageEnabled(initialWorkstation.lineageEnabled === 1);
      setEnabled(initialWorkstation.enabled === 1);
      setRemark(initialWorkstation.remark || "");
      setAdvancedOpen(mode === "edit");
    } else if (mode === "colleague") {
      setDevName("");
      setWsIp("");
      setWsChannel("*");
      setCallbackUrl("");
      setLineageEnabled(true);
      setEnabled(true);
      setRemark("");
      setAdvancedOpen(true);
    } else {
      setDevName("");
      setWsIp(currentClientIp || "");
      setWsChannel("*");
      setCallbackUrl(buildPresetCallbackUrl(currentClientIp, "8081"));
      setLineageEnabled(true);
      setEnabled(true);
      setRemark("");
      setAdvancedOpen(false);
    }
  }, [open, mode, initialWorkstation, currentClientIp]);

  useEffect(() => {
    if (!open) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        if (hasOpenPopupLayer()) return;
        event.preventDefault();
        event.stopPropagation();
        onClose?.();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  const wsChannelOptions = useMemo(
    () => [
      { value: "*", primary: "全部外部渠道 (*)", secondary: "自动按来源渠道防串台" },
      ...externalChannels.map((ch) => ({
        value: ch.channelCode,
        primary: ch.channelName || `外部渠道 ${ch.channelCode}`,
        secondary: `渠道 ${ch.channelCode}`,
      })),
    ],
    [externalChannels],
  );

  if (!open) return null;

  const isEdit = Boolean(initialWorkstation?.id);
  const modalTitle = isEdit
    ? `编辑工作站「${initialWorkstation.devName}」`
    : mode === "colleague"
      ? "帮其他同事登记工作站名片"
      : "⚡ 快速绑定当前本机工作站";

  const handleSubmit = async (event) => {
    event.preventDefault();
    if (!devName.trim()) {
      setError("请填写开发者姓名或代号");
      return;
    }
    if (!callbackUrl.trim()) {
      setError("请填写本机下行回调地址");
      return;
    }
    setSaving(true);
    setError("");
    try {
      const res = await fetch(
        isEdit
          ? `/api/downlinks/smart-routing/workstations/${initialWorkstation.id}`
          : "/api/downlinks/smart-routing/workstations",
        {
          method: isEdit ? "PUT" : "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            devName: devName.trim(),
            workstationIp: wsIp.trim(),
            channelCode: wsChannel || "*",
            callbackUrl: callbackUrl.trim(),
            lineageEnabled,
            enabled,
            remark: remark.trim(),
          }),
        },
      );
      const body = await res.json().catch(() => ({}));
      if (!res.ok) {
        throw new Error(body.message || `保存失败（HTTP ${res.status}）`);
      }
      const okMsg = isEdit
        ? `已更新工作站「${devName.trim()}」`
        : `已绑定工作站「${devName.trim()}」→ ${callbackUrl.trim()}`;
      emitAppEvent(APP_EVENTS.NOTIFY, { message: okMsg, tone: "success" });
      onSaved?.(body, okMsg);
      onClose?.();
    } catch (err) {
      setError(err.message || "保存工作站失败");
    } finally {
      setSaving(false);
    }
  };

  const handleModalProbe = async () => {
    const targetUrl = callbackUrl.trim();
    if (!targetUrl) return;
    setProbing(true);
    setModalProbeResult(null);
    setError("");
    try {
      const res = await fetch("/api/downlinks/endpoints/probe", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ targetChannelCode: "", endpointUrl: targetUrl }),
      });
      const body = await res.json().catch(() => ({}));
      if (!res.ok) {
        throw new Error(body.message || `探测失败（HTTP ${res.status}）`);
      }
      setModalProbeResult(body);
    } catch (err) {
      setModalProbeResult({
        reachable: false,
        summary: "探测请求失败",
        url: targetUrl,
        error: err.message || "无法连接探测目标",
      });
    } finally {
      setProbing(false);
    }
  };

  const presetHost =
    wsIp.trim() ||
    (mode === "colleague" ? "10.1.2.11" : currentClientIp || "127.0.0.1");

  return createPortal(
    <div
      className="sr-modal-backdrop"
      role="presentation"
      onClick={(event) => {
        if (event.target === event.currentTarget) onClose?.();
      }}
    >
      <form
        className="sr-modal"
        role="dialog"
        aria-modal="true"
        aria-label={modalTitle}
        onSubmit={handleSubmit}
      >
        <div className="sr-modal-head">
          <div>
            <h3>{modalTitle}</h3>
            {!isEdit && mode !== "colleague" && currentClientIp && (
              <small>
                已自动识别当前本机 IP <span className="mono">{currentClientIp}</span>，绑定后你发起的业务下行将自动回推本机
              </small>
            )}
          </div>
          <button type="button" className="ghost" onClick={onClose} aria-label="关闭弹窗">
            关闭
          </button>
        </div>

        <div className="sr-modal-body">
          <div className="sr-form-grid">
            <label className="sr-field is-wide">
              <span>开发者姓名 / 代号 *</span>
              <input
                value={devName}
                onChange={(e) => setDevName(e.target.value)}
                placeholder="如 张三 / 贴现组-小李"
                autoFocus
                required
              />
            </label>

            <label className="sr-field is-wide">
              <span>{mode === "colleague" || isEdit ? "下行回调地址 *" : "本机下行回调地址 *"}</span>
              <input
                className="mono"
                value={callbackUrl}
                onChange={(e) => {
                  setCallbackUrl(e.target.value);
                  if (modalProbeResult) setModalProbeResult(null);
                }}
                placeholder={buildPresetCallbackUrl(presetHost, "8081")}
                required
              />
              <div className="sr-port-presets">
                <span>常用端口速填：</span>
                {QUICK_PORTS.map((port) => (
                  <button
                    key={port}
                    type="button"
                    className="sr-chip mono"
                    onClick={() => {
                      setCallbackUrl(applyPresetPortToUrl(callbackUrl, presetHost, port));
                      if (modalProbeResult) setModalProbeResult(null);
                    }}
                  >
                    :{port}
                  </button>
                ))}
              </div>
            </label>
          </div>

          <details
            className="sr-advanced-box"
            open={advancedOpen}
            onToggle={(e) => setAdvancedOpen(e.currentTarget.open)}
          >
            <summary>
              <span>高级选项（工作站 IP、限定渠道、血缘开关、备注）</span>
              <span className="sr-advanced-caret">{advancedOpen ? "收起 ▴" : "展开 ▾"}</span>
            </summary>
            <div className="sr-advanced-content">
              <div className="sr-form-grid">
                <label className="sr-field">
                  <span>工作站 IP（血缘自动染色依据）</span>
                  <div className="sr-inline-input">
                    <input
                      className="mono"
                      value={wsIp}
                      onChange={(e) => setWsIp(e.target.value)}
                      placeholder="如 10.1.2.11"
                    />
                    {currentClientIp && wsIp !== currentClientIp && (
                      <button
                        type="button"
                        className="secondary"
                        onClick={() => setWsIp(currentClientIp)}
                      >
                        填本机
                      </button>
                    )}
                  </div>
                </label>

                <FilterCombobox
                  id="sr-modal-ws-channel"
                  label="适用渠道"
                  value={wsChannel}
                  onChange={setWsChannel}
                  options={wsChannelOptions}
                  includeEmpty={false}
                  searchable={wsChannelOptions.length > 8}
                  searchPlaceholder="搜索渠道名称或 6 位代码…"
                  fieldClassName="sr-field"
                />

                <label className="sr-field is-wide">
                  <span>备注说明</span>
                  <input
                    value={remark}
                    onChange={(e) => setRemark(e.target.value)}
                    placeholder="如 负责贴现/转贴现联调"
                  />
                </label>
              </div>
              <div className="sr-form-actions" style={{ marginTop: 8 }}>
                <label className="sr-check-inline">
                  <input
                    type="checkbox"
                    checked={lineageEnabled}
                    onChange={(e) => setLineageEnabled(e.target.checked)}
                  />
                  <span>开启血缘自动染色（谁发上行回推给谁）</span>
                </label>
                <label className="sr-check-inline">
                  <input
                    type="checkbox"
                    checked={enabled}
                    onChange={(e) => setEnabled(e.target.checked)}
                  />
                  <span>立即启用</span>
                </label>
              </div>
            </div>
          </details>

          {modalProbeResult && (
            <div
              className={`downlink-probe-result sr-modal-probe-result ${
                modalProbeResult.reachable ? "is-ok" : "is-fail"
              }`}
              role="status"
            >
              <strong>
                {modalProbeResult.reachable ? "✓ 探测可达" : "✕ 探测不可达"}
              </strong>
              <span>{modalProbeResult.summary}</span>
              {modalProbeResult.url && (
                <span className="mono">{modalProbeResult.url}</span>
              )}
              <button
                type="button"
                className="ghost inline-copy-btn"
                style={{ marginLeft: "auto" }}
                onClick={() => setModalProbeResult(null)}
              >
                关闭
              </button>
              {modalProbeResult.error && <small>{modalProbeResult.error}</small>}
            </div>
          )}

          {error && (
            <p className="public-control-error downlink-routing-feedback" role="alert">
              {error}
            </p>
          )}
        </div>

        <div className="sr-modal-foot">
          <div>
            {callbackUrl.trim() && (
              <button
                type="button"
                className="secondary"
                disabled={probing || probeBusyKey === "ws-modal"}
                onClick={handleModalProbe}
              >
                {probing || probeBusyKey === "ws-modal" ? "探测中…" : "探测连通性"}
              </button>
            )}
          </div>
          <div className="sr-form-actions">
            <button type="button" className="ghost" onClick={onClose}>
              取消
            </button>
            <button type="submit" className="primary" disabled={saving}>
              {saving ? "保存中…" : isEdit ? "保存修改" : "保存并开启染色"}
            </button>
          </div>
        </div>
      </form>
    </div>,
    document.body,
  );
}

/**
 * 独立路由模拟测算弹窗（不再占用一级导航标签，任务页与路由页均可随时一键打开）。
 */
export function RouteDryRunModal({
  open,
  externalChannels = [],
  onClose,
}) {
  const [dryChannel, setDryChannel] = useState("");
  const [dryMsgCode, setDryMsgCode] = useState("");
  const [dryOrigMsgCode, setDryOrigMsgCode] = useState("");
  const [dryBusiType, setDryBusiType] = useState("");
  const [dryPackageNo, setDryPackageNo] = useState("");
  const [dryCaseId, setDryCaseId] = useState("");
  const [dryResult, setDryResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const initializedRef = useRef(false);

  useEffect(() => {
    if (!open) {
      initializedRef.current = false;
      return;
    }
    setError("");
    setDryResult(null);
    if (!initializedRef.current && externalChannels.length > 0) {
      initializedRef.current = true;
      setDryChannel((prev) => prev || externalChannels[0].channelCode);
    }
  }, [open, externalChannels]);

  useEffect(() => {
    if (!open) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        if (hasOpenPopupLayer()) return;
        event.preventDefault();
        event.stopPropagation();
        onClose?.();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onClose]);

  const dryChannelOptions = useMemo(
    () =>
      externalChannels.map((ch) => ({
        value: ch.channelCode,
        primary: ch.channelName || `外部渠道 ${ch.channelCode}`,
        secondary: `渠道 ${ch.channelCode}`,
      })),
    [externalChannels],
  );

  if (!open) return null;

  const handleDryRun = async (event) => {
    event.preventDefault();
    const rawCaseId = dryCaseId.trim();
    if (rawCaseId && !/^\d+$/.test(rawCaseId)) {
      setError("Business Case ID 必须为正整数（如 1042）");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const res = await fetch("/api/downlinks/smart-routing/dry-run", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          channelCode: dryChannel.trim(),
          messageCode: dryMsgCode.trim(),
          originalMessageCode: dryOrigMsgCode.trim(),
          businessType: dryBusiType,
          packageNo: dryPackageNo.trim(),
          businessCaseId: rawCaseId ? Number(rawCaseId) : null,
        }),
      });
      const body = await res.json();
      if (!res.ok) throw new Error(body.message || "模拟测算失败");
      setDryResult(body);
    } catch (err) {
      setError(err.message || "模拟测算失败");
    } finally {
      setBusy(false);
    }
  };

  return createPortal(
    <div
      className="sr-modal-backdrop"
      role="presentation"
      onClick={(event) => {
        if (event.target === event.currentTarget) onClose?.();
      }}
    >
      <form
        className="sr-modal sr-modal-wide"
        role="dialog"
        aria-modal="true"
        aria-label="路由模拟测算"
        onSubmit={handleDryRun}
      >
        <div className="sr-modal-head">
          <div>
            <h3>🧪 路由模拟测算（秒查最终发往哪台机器）</h3>
            <small>不产生真实报文，立即按 ① 票据认领 → ② 血缘染色 → ③ 规则分流 → ④ 渠道/默认 演练命中结果</small>
          </div>
          <button type="button" className="ghost" onClick={onClose} aria-label="关闭测算弹窗">
            关闭
          </button>
        </div>

        <div className="sr-modal-body">
          <div className="sr-form-grid">
            <FilterCombobox
              id="sr-dry-channel"
              label="接收渠道"
              value={dryChannel}
              onChange={setDryChannel}
              options={dryChannelOptions}
              emptyLabel="请选择外部接收渠道"
              searchable={dryChannelOptions.length > 8}
              searchPlaceholder="搜索渠道名称或 6 位代码…"
              fieldClassName="sr-field"
            />
            <FilterCombobox
              id="sr-dry-busi-type"
              label="业务类型"
              value={dryBusiType}
              onChange={setDryBusiType}
              options={BUSINESS_TYPE_OPTIONS}
              emptyLabel="不限业务类型"
              searchable
              searchPlaceholder="输入业务名称或代码（如 贴现 / NES.007）…"
              fieldClassName="sr-field"
            />
            <label className="sr-field">
              <span>下行报文号</span>
              <input
                className="mono"
                value={dryMsgCode}
                onChange={(e) => setDryMsgCode(e.target.value)}
                placeholder="如 CIM.003.002 / CES.003.002"
              />
            </label>
            <label className="sr-field">
              <span>原上行报文号</span>
              <input
                className="mono"
                value={dryOrigMsgCode}
                onChange={(e) => setDryOrigMsgCode(e.target.value)}
                placeholder="如 NES.007.001 / CES.001.002"
              />
            </label>
            <label className="sr-field">
              <span>票据包号（可选，测试 ① 认领）</span>
              <input
                className="mono"
                value={dryPackageNo}
                onChange={(e) => setDryPackageNo(e.target.value)}
                placeholder="输入票据包号"
              />
            </label>
            <label className="sr-field">
              <span>Business Case ID（可选，测试 ② 血缘）</span>
              <input
                className="mono"
                value={dryCaseId}
                onChange={(e) => setDryCaseId(e.target.value)}
                placeholder="如 1042"
              />
            </label>
          </div>

          {error && (
            <p className="public-control-error downlink-routing-feedback" role="alert">
              {error}
            </p>
          )}

          {dryResult && (
            <div
              className={`sr-dryrun-result${dryResult.endpointUrl ? "" : " is-empty"}`}
              role="status"
            >
              <div style={{ display: "flex", alignItems: "center", gap: 8, flexWrap: "wrap" }}>
                <span className={`sr-pill ${routeMatchPillClass(dryResult.matchType)}`}>
                  {dryResult.matchLabel || dryResult.matchType}
                </span>
                <span className="mono" style={{ fontSize: 11.5 }}>
                  渠道：{dryResult.resolvedChannel || "-"}
                </span>
              </div>
              <div className="mono" style={{ fontWeight: 700 }}>
                最终投递地址：{dryResult.endpointUrl || "（未配置可用回调地址）"}
              </div>
              {dryResult.smartRoutingEnabled === false && (
                <small style={{ color: "#92400e", fontWeight: 600 }}>
                  提示：当前智能分流总开关处于暂停状态，本次直接回退至 ④ 渠道/全局默认兜底。
                </small>
              )}
            </div>
          )}
        </div>

        <div className="sr-modal-foot">
          <span className="muted" style={{ fontSize: 11.5 }}>
            实时读取当前生效配置
          </span>
          <div className="sr-form-actions">
            <button type="button" className="ghost" onClick={onClose}>
              关闭
            </button>
            <button type="submit" className="primary" disabled={busy}>
              {busy ? "测算中…" : "立即模拟测算"}
            </button>
          </div>
        </div>
      </form>
    </div>,
    document.body,
  );
}

/**
 * 方案 A1：同渠道多开发者下行染色与智能分流中心。
 * 采用「左侧四级决策优先级管道 + 右侧精简聚焦工作区」，默认聚焦高频「② 工作站与血缘染色」，
 * 低频规则表单全部按需弹窗，0 条的 ①/③ 节点自动弱化降噪。
 */
export function DownlinkSmartRoutingPanel({
  externalChannels = [],
  channelOverrideCount = 0,
  smartData,
  onSmartDataChange,
  onProbeUrl,
  probeBusyKey,
  probeResult = null,
  onClearProbeResult,
  onClearPageFeedback,
  askConfirm,
  onOpenBill,
  onOpenDryRun,
  onBackToTasks,
  requestedTab = "",
  requestedTabNonce = 0,
  children,
}) {
  const [activeTier, setActiveTier] = useState(
    requestedTab &&
      ["claims", "workstations", "rules", "channels"].includes(requestedTab)
      ? requestedTab
      : "workstations",
  );

  const clearPageFeedbackRef = useRef(onClearPageFeedback);
  clearPageFeedbackRef.current = onClearPageFeedback;

  const selectTier = useCallback((nextTier) => {
    setActiveTier(nextTier);
    setNotice("");
    setError("");
    clearPageFeedbackRef.current?.();
  }, []);

  useEffect(() => {
    if (
      requestedTab &&
      ["claims", "workstations", "rules", "channels"].includes(requestedTab)
    ) {
      selectTier(requestedTab);
    }
  }, [requestedTab, requestedTabNonce, selectTier]);

  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [lineageDrawerOpen, setLineageDrawerOpen] = useState(false);

  // 本机极速绑定行内状态（A1 空态直绑）
  const [quickName, setQuickName] = useState("");
  const [quickUrl, setQuickUrl] = useState("");
  // 本机已绑定时：就地改地址行内状态
  const [editingMyUrl, setEditingMyUrl] = useState(false);
  const [inlineMyUrl, setInlineMyUrl] = useState("");

  // 工作站弹窗状态（帮同事登记 / 编辑）
  const [wsModalState, setWsModalState] = useState({
    open: false,
    mode: "colleague",
    workstation: null,
  });

  // 报文/业务分流规则弹窗状态
  const [ruleModalOpen, setRuleModalOpen] = useState(false);
  const [ruleEditId, setRuleEditId] = useState(null);
  const [ruleName, setRuleName] = useState("");
  const [ruleChannel, setRuleChannel] = useState("*");
  const [ruleBusinessType, setRuleBusinessType] = useState("");
  const [ruleMessagePattern, setRuleMessagePattern] = useState("");
  const [ruleWorkstationId, setRuleWorkstationId] = useState("");
  const [ruleOverrideUrl, setRuleOverrideUrl] = useState("");
  const [rulePriority, setRulePriority] = useState("100");
  const [ruleEnabled, setRuleEnabled] = useState(true);
  const [ruleRemark, setRuleRemark] = useState("");
  const [ruleModalSaving, setRuleModalSaving] = useState(false);
  const [ruleModalError, setRuleModalError] = useState("");

  const workstations = smartData?.workstations ?? [];
  const patternRules = smartData?.patternRules ?? [];
  const billClaims = smartData?.billClaims ?? [];
  const recentLineages = smartData?.recentLineages ?? [];
  const currentClientIp = smartData?.currentClientIp ?? "";
  const smartEnabled = smartData?.smartRoutingEnabled ?? true;

  useEffect(() => {
    if (!quickUrl && currentClientIp) {
      setQuickUrl(buildPresetCallbackUrl(currentClientIp, "8081"));
    }
  }, [currentClientIp, quickUrl]);

  useEffect(() => {
    if (!ruleModalOpen) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        if (hasOpenPopupLayer()) return;
        event.preventDefault();
        event.stopPropagation();
        setRuleModalOpen(false);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [ruleModalOpen]);

  const myWorkstation = useMemo(() => {
    if (!currentClientIp) return null;
    return (
      workstations.find((w) => w.workstationIp === currentClientIp && w.enabled === 1) ||
      workstations.find((w) => w.workstationIp === currentClientIp) ||
      null
    );
  }, [workstations, currentClientIp]);

  const otherWorkstations = useMemo(
    () =>
      myWorkstation
        ? workstations.filter((w) => w.id !== myWorkstation.id)
        : workstations,
    [workstations, myWorkstation],
  );

  const ruleChannelOptions = useMemo(
    () => [
      { value: "*", primary: "全部外部渠道 (*)", secondary: "不限定渠道号" },
      ...externalChannels.map((ch) => ({
        value: ch.channelCode,
        primary: ch.channelName || `外部渠道 ${ch.channelCode}`,
        secondary: `渠道 ${ch.channelCode}`,
      })),
    ],
    [externalChannels],
  );

  const workstationOptions = useMemo(
    () =>
      workstations.map((ws) => ({
        value: String(ws.id),
        primary: `${ws.devName}${ws.enabled !== 1 ? "（已停用）" : ""}`,
        secondary: ws.callbackUrl,
      })),
    [workstations],
  );

  const callApi = useCallback(
    async (url, options, okMessage) => {
      setBusy(true);
      setNotice("");
      setError("");
      try {
        const res = await fetch(url, options);
        const body = await res.json().catch(() => ({}));
        if (!res.ok) {
          throw new Error(body.message || `操作失败（HTTP ${res.status}）`);
        }
        if (body && Array.isArray(body.workstations)) {
          onSmartDataChange?.(body);
        }
        if (okMessage) {
          setNotice(okMessage);
          emitAppEvent(APP_EVENTS.NOTIFY, { message: okMessage, tone: "success" });
        }
        return body;
      } catch (err) {
        const errMsg = err.message || "请求失败";
        setError(errMsg);
        emitAppEvent(APP_EVENTS.NOTIFY, { message: errMsg, tone: "error" });
        return null;
      } finally {
        setBusy(false);
      }
    },
    [onSmartDataChange],
  );

  const handleToggleMaster = async (checked) => {
    await callApi(
      "/api/downlinks/smart-routing/enabled",
      {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ enabled: checked }),
      },
      checked
        ? "已开启同渠道智能分流（票据认领 > 血缘染色 > 规则分流 > 渠道/默认）"
        : "已暂停智能分流，全部下行回退至渠道专属/全局默认地址",
    );
  };

  const handleQuickSelfBind = async (event) => {
    event.preventDefault();
    const name = quickName.trim();
    const url = quickUrl.trim();
    if (!name || !url) {
      setError("请填写姓名/代号与本机下行回调地址");
      return;
    }
    const body = await callApi(
      "/api/downlinks/smart-routing/workstations",
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          devName: name,
          workstationIp: currentClientIp || "",
          channelCode: "*",
          callbackUrl: url,
          lineageEnabled: true,
          enabled: true,
          remark: "",
        }),
      },
      `已绑定本机工作站「${name}」，血缘染色已生效`,
    );
    if (body) {
      setQuickName("");
    }
  };

  const handleSaveInlineMyUrl = async (event) => {
    event.preventDefault();
    if (!myWorkstation) return;
    const nextUrl = inlineMyUrl.trim();
    if (!nextUrl) {
      setError("回调地址不能为空");
      return;
    }
    const body = await callApi(
      `/api/downlinks/smart-routing/workstations/${myWorkstation.id}`,
      {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          devName: myWorkstation.devName,
          workstationIp: myWorkstation.workstationIp || "",
          channelCode: myWorkstation.channelCode || "*",
          callbackUrl: nextUrl,
          lineageEnabled: myWorkstation.lineageEnabled === 1,
          enabled: myWorkstation.enabled === 1,
          remark: myWorkstation.remark || "",
        }),
      },
      `本机回调地址已更新为 ${nextUrl}`,
    );
    if (body) {
      setEditingMyUrl(false);
    }
  };

  const handleQuickToggleWorkstation = async (ws, field) => {
    await callApi(
      `/api/downlinks/smart-routing/workstations/${ws.id}`,
      {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          devName: ws.devName,
          workstationIp: ws.workstationIp || "",
          channelCode: ws.channelCode || "*",
          callbackUrl: ws.callbackUrl,
          lineageEnabled:
            field === "lineage" ? ws.lineageEnabled !== 1 : ws.lineageEnabled === 1,
          enabled: field === "enabled" ? ws.enabled !== 1 : ws.enabled === 1,
          remark: ws.remark || "",
        }),
      },
      field === "lineage"
        ? ws.lineageEnabled === 1
          ? `已暂停「${ws.devName}」血缘染色`
          : `已开启「${ws.devName}」血缘染色`
        : ws.enabled === 1
          ? `已停用工作站「${ws.devName}」`
          : `已启用工作站「${ws.devName}」`,
    );
  };

  const handleDeleteWorkstation = async (ws) => {
    if (askConfirm) {
      const confirmed = await askConfirm({
        title: myWorkstation?.id === ws.id ? "解绑本机工作站" : "删除工作站名片",
        message: `确认移除工作站「${ws.devName}」？该工作站关联的血缘染色记录、分流规则和票据认领也将一并清理。`,
        confirmLabel: myWorkstation?.id === ws.id ? "确认解绑" : "确认删除",
        danger: true,
      });
      if (!confirmed) return;
    }
    await callApi(
      `/api/downlinks/smart-routing/workstations/${ws.id}`,
      { method: "DELETE" },
      `已解绑工作站「${ws.devName}」及其关联规则`,
    );
    if (myWorkstation?.id === ws.id) {
      setEditingMyUrl(false);
    }
  };

  const handleClearAllLineages = async () => {
    if (askConfirm) {
      const confirmed = await askConfirm({
        title: "清空全部血缘染色记录",
        message: `确认清空当前 ${recentLineages.length} 条业务血缘染色记录？清空后已存在业务案例的后续下行将不再按历史血缘回推。`,
        confirmLabel: "确认清空",
        danger: true,
      });
      if (!confirmed) return;
    }
    await callApi(
      "/api/downlinks/smart-routing/lineages",
      { method: "DELETE" },
      "已清空血缘染色记录",
    );
  };

  const openCreateRuleModal = () => {
    setRuleEditId(null);
    setRuleName("");
    setRuleChannel("*");
    setRuleBusinessType("");
    setRuleMessagePattern("");
    setRuleWorkstationId(myWorkstation ? String(myWorkstation.id) : "");
    setRuleOverrideUrl("");
    setRulePriority("100");
    setRuleEnabled(true);
    setRuleRemark("");
    setRuleModalError("");
    setRuleModalOpen(true);
  };

  const openEditRuleModal = (rule) => {
    setRuleEditId(rule.id);
    setRuleName(rule.ruleName || "");
    setRuleChannel(rule.channelCode || "*");
    setRuleBusinessType(rule.businessType || "");
    setRuleMessagePattern(rule.messageCodePattern || "");
    setRuleWorkstationId(rule.workstationId ? String(rule.workstationId) : "");
    setRuleOverrideUrl(rule.overrideEndpointUrl || "");
    setRulePriority(String(rule.priority ?? 100));
    setRuleEnabled(rule.enabled === 1);
    setRuleRemark(rule.remark || "");
    setRuleModalError("");
    setRuleModalOpen(true);
  };

  const handleSubmitPatternRule = async (event) => {
    event.preventDefault();
    const pattern = ruleMessagePattern.trim();
    const busi = ruleBusinessType.trim();
    if (!pattern && !busi) {
      setRuleModalError("报文号模式与业务类型不能同时为空，请至少指定一项分流条件");
      return;
    }
    const targetUrl = ruleWorkstationId ? "" : ruleOverrideUrl.trim();
    if (!ruleWorkstationId && !targetUrl) {
      setRuleModalError("请选择目标工作站名片，或填写自定义回调地址");
      return;
    }
    const isEdit = ruleEditId != null;
    setRuleModalSaving(true);
    setRuleModalError("");
    try {
      const res = await fetch(
        isEdit
          ? `/api/downlinks/smart-routing/rules/${ruleEditId}`
          : "/api/downlinks/smart-routing/rules",
        {
          method: isEdit ? "PUT" : "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            ruleName: ruleName.trim(),
            channelCode: ruleChannel,
            businessType: busi,
            messageCodePattern: pattern,
            workstationId: ruleWorkstationId ? Number(ruleWorkstationId) : null,
            overrideEndpointUrl: targetUrl,
            priority: Number(rulePriority || 100),
            enabled: ruleEnabled,
            remark: ruleRemark.trim(),
          }),
        },
      );
      const body = await res.json().catch(() => ({}));
      if (!res.ok) {
        throw new Error(body.message || `保存失败（HTTP ${res.status}）`);
      }
      if (body && Array.isArray(body.workstations)) {
        onSmartDataChange?.(body);
      }
      const okMsg = isEdit ? "已更新报文/业务分流规则" : "已新增报文/业务分流规则";
      setNotice(okMsg);
      setError("");
      emitAppEvent(APP_EVENTS.NOTIFY, { message: okMsg, tone: "success" });
      setRuleModalOpen(false);
    } catch (err) {
      setRuleModalError(err.message || "保存分流规则失败");
    } finally {
      setRuleModalSaving(false);
    }
  };

  const enabledCounts = useMemo(
    () => ({
      claims: billClaims.filter((c) => c.enabled === 1).length,
      workstations: workstations.filter((w) => w.enabled === 1).length,
      rules: patternRules.filter((r) => r.enabled === 1).length,
      channels: channelOverrideCount,
    }),
    [billClaims, workstations, patternRules, channelOverrideCount],
  );

  const totalCounts = useMemo(
    () => ({
      claims: billClaims.length,
      workstations: workstations.length,
      rules: patternRules.length,
      channels: channelOverrideCount,
    }),
    [billClaims, workstations, patternRules, channelOverrideCount],
  );

  const hasSameIpInOthers = useMemo(
    () =>
      Boolean(currentClientIp) &&
      otherWorkstations.some((ws) => ws.workstationIp === currentClientIp),
    [otherWorkstations, currentClientIp],
  );

  return (
    <div className="sr-shell sr-a1-shell">
      {/* 顶部极简控制条：总开关 + 本机 IP + 测算/返回按钮 */}
      <div className="sr-a1-topbar">
        <div className="sr-a1-topbar-left">
          <label className={`sr-master-toggle${smartEnabled ? "" : " is-off"}`}>
            <input
              type="checkbox"
              checked={smartEnabled}
              disabled={busy}
              onChange={(e) => handleToggleMaster(e.target.checked)}
            />
            <span>{smartEnabled ? "同渠道智能分流已开启" : "智能分流已暂停（全部走兜底）"}</span>
          </label>
          {currentClientIp && (
            <span className="sr-ip-badge mono">
              本机 IP：{currentClientIp}
              {myWorkstation ? ` · ${myWorkstation.devName}` : " · 未绑定"}
            </span>
          )}
        </div>
        <div className="sr-a1-topbar-right">
          {onOpenDryRun && (
            <button type="button" className="secondary" onClick={onOpenDryRun}>
              🧪 模拟测算
            </button>
          )}
          {onBackToTasks && (
            <button type="button" className="ghost" onClick={onBackToTasks}>
              ← 返回任务队列
            </button>
          )}
        </div>
      </div>

      {/* 方案 A1 主区：左侧四级决策优先级管道 + 右侧聚焦工作区 */}
      <div className="sr-a1-layout">
        <aside className="sr-pipeline" role="tablist" aria-label="下行路由决策优先级管道">
          <div className="sr-pipeline-head">
            <span>决策优先级管道</span>
            <small>自上而下匹配</small>
          </div>
          {PIPELINE_TIERS.map((tier, index) => {
            const active = activeTier === tier.key;
            const count = enabledCounts[tier.key] ?? 0;
            const total = totalCounts[tier.key] ?? 0;
            const isPausedOnly = tier.key !== "channels" && count === 0 && total > 0;
            const isIdle = !tier.primary && tier.key !== "channels" && total === 0;
            const badgeText =
              tier.key === "channels"
                ? count > 0
                  ? `${count}+默认`
                  : "默认"
                : count > 0
                  ? String(count)
                  : isPausedOnly
                    ? "已暂停"
                    : "未配";

            return (
              <div key={tier.key} className="sr-pipeline-node-wrap">
                <button
                  type="button"
                  role="tab"
                  aria-selected={active}
                  className={`sr-pipeline-node${active ? " is-active" : ""}${
                    isIdle ? " is-idle" : ""
                  }${tier.primary ? " is-primary-tier" : ""}`}
                  onClick={() => selectTier(tier.key)}
                >
                  <div className="sr-pipeline-node-top">
                    <span className="sr-pipeline-title">
                      <span>
                        {tier.num} {tier.icon} {tier.title}
                      </span>
                      {tier.primary && <span className="sr-common-tag">常用</span>}
                    </span>
                    <span
                      className={`sr-pipeline-count mono${
                        isPausedOnly
                          ? " is-paused"
                          : count === 0 && tier.key !== "channels"
                            ? " is-zero"
                            : ""
                      }`}
                    >
                      {badgeText}
                    </span>
                  </div>
                  <div className="sr-pipeline-sub">{tier.subtitle}</div>
                </button>
                {index < PIPELINE_TIERS.length - 1 && (
                  <div className="sr-pipeline-arrow" aria-hidden="true">
                    ↓
                  </div>
                )}
              </div>
            );
          })}
        </aside>

        <div className="sr-a1-workspace">
          {/* ② 工作站与血缘染色（高频核心视图） */}
          {activeTier === "workstations" && (
            <div className="sr-tier-pane">
              <div className="sr-tier-head">
                <div>
                  <h3>② 工作站与血缘染色</h3>
                  <p>
                    日常联调只需绑定本机工作站：你发起的上行业务，后续所有异步下行均自动染色回推本机
                  </p>
                </div>
                <button
                  type="button"
                  className="secondary"
                  onClick={() =>
                    setWsModalState({ open: true, mode: "colleague", workstation: null })
                  }
                >
                  + 帮其他同事登记
                </button>
              </div>

              {/* A1 焦点卡：当前本机工作站（未绑时直出极速 2 字段绑定卡，已绑时支持就地改端口/探测/开关血缘） */}
              {!myWorkstation ? (
                <form className="sr-my-hero is-unbound" onSubmit={handleQuickSelfBind}>
                  <div className="sr-my-hero-head">
                    <div>
                      <strong>💻 一键绑定当前本机为联调工作站</strong>
                      <small>
                        {currentClientIp ? (
                          <>
                            已自动识别你的访问 IP{" "}
                            <span className="mono">{currentClientIp}</span>，填好姓名与回调端口即可开始染色
                          </>
                        ) : (
                          "填好姓名与本机回调地址即可开启血缘染色"
                        )}
                      </small>
                    </div>
                  </div>
                  <div className="sr-quick-bind-row">
                    <label className="sr-field sr-quick-name">
                      <span>姓名 / 代号 *</span>
                      <input
                        value={quickName}
                        onChange={(e) => setQuickName(e.target.value)}
                        placeholder="如 张三"
                        required
                      />
                    </label>
                    <label className="sr-field sr-quick-url">
                      <span>本机下行回调地址 *</span>
                      <input
                        className="mono"
                        value={quickUrl}
                        onChange={(e) => setQuickUrl(e.target.value)}
                        placeholder={buildPresetCallbackUrl(currentClientIp, "8081")}
                        required
                      />
                    </label>
                    <button type="submit" className="primary sr-quick-submit" disabled={busy}>
                      {busy ? "绑定中…" : "立即绑定并染色"}
                    </button>
                  </div>
                  <div className="sr-my-hero-foot">
                    <div className="sr-port-presets">
                      <span>常用端口速填：</span>
                      {QUICK_PORTS.map((port) => (
                        <button
                          key={port}
                          type="button"
                          className="sr-chip mono"
                          onClick={() =>
                            setQuickUrl(applyPresetPortToUrl(quickUrl, currentClientIp, port))
                          }
                        >
                          :{port}
                        </button>
                      ))}
                    </div>
                    <small className="muted">默认适用全渠道 (*) · 自动开启血缘染色</small>
                  </div>
                </form>
              ) : (
                <div
                  className={`sr-my-hero is-bound${
                    myWorkstation.enabled !== 1 ? " is-disabled" : ""
                  }`}
                >
                  <div className="sr-my-hero-top">
                    <div className="sr-my-hero-id">
                      <span className="sr-pill is-teal">当前本机</span>
                      <strong className="sr-my-hero-name">{myWorkstation.devName}</strong>
                      {myWorkstation.workstationIp && (
                        <span className="sr-pill is-slate mono">
                          IP {myWorkstation.workstationIp}
                        </span>
                      )}
                      <span className="sr-pill is-blue mono">
                        {myWorkstation.channelCode === "*"
                          ? "全渠道 *"
                          : `渠道 ${myWorkstation.channelCode}`}
                      </span>
                      {myWorkstation.enabled !== 1 && (
                        <span className="sr-pill is-slate">已停用</span>
                      )}
                    </div>

                    <label
                      className={`sr-lineage-switch${
                        smartEnabled &&
                        myWorkstation.enabled === 1 &&
                        myWorkstation.lineageEnabled === 1
                          ? ""
                          : " is-inactive"
                      }`}
                    >
                      <input
                        type="checkbox"
                        checked={myWorkstation.lineageEnabled === 1}
                        disabled={busy}
                        onChange={() =>
                          handleQuickToggleWorkstation(myWorkstation, "lineage")
                        }
                      />
                      <span>
                        {myWorkstation.lineageEnabled !== 1
                          ? "血缘染色已暂停"
                          : !smartEnabled
                            ? "血缘已勾（总开关暂停）"
                            : myWorkstation.enabled !== 1
                              ? "血缘已勾（工作站已停用）"
                              : "🎯 血缘染色生效中"}
                      </span>
                    </label>
                  </div>

                  <div className="sr-my-hero-urlbar">
                    {editingMyUrl ? (
                      <form className="sr-inline-edit-form" onSubmit={handleSaveInlineMyUrl}>
                        <input
                          className="mono"
                          value={inlineMyUrl}
                          onChange={(e) => setInlineMyUrl(e.target.value)}
                          placeholder="如 http://10.1.2.11:8081/cpes/downlink"
                          autoFocus
                          required
                        />
                        <button type="submit" className="primary" disabled={busy}>
                          保存地址
                        </button>
                        <button
                          type="button"
                          className="ghost"
                          onClick={() => setEditingMyUrl(false)}
                        >
                          取消
                        </button>
                      </form>
                    ) : (
                      <>
                        <div className="sr-my-url-display">
                          <span className="muted">回调地址：</span>
                          <span className="mono">{myWorkstation.callbackUrl}</span>
                          {myWorkstation.remark && (
                            <small className="muted">· {myWorkstation.remark}</small>
                          )}
                        </div>
                        <div className="downlink-override-actions">
                          <button
                            type="button"
                            className="secondary"
                            onClick={() => {
                              setInlineMyUrl(myWorkstation.callbackUrl || "");
                              setEditingMyUrl(true);
                            }}
                          >
                            改地址 / 端口
                          </button>
                          {onProbeUrl && (
                            <button
                              type="button"
                              className="ghost"
                              disabled={probeBusyKey === `ws-${myWorkstation.id}`}
                              onClick={() =>
                                onProbeUrl(
                                  `ws-${myWorkstation.id}`,
                                  "",
                                  myWorkstation.callbackUrl,
                                )
                              }
                            >
                              {probeBusyKey === `ws-${myWorkstation.id}`
                                ? "探测中…"
                                : "探测连通"}
                            </button>
                          )}
                          <button
                            type="button"
                            className="ghost"
                            onClick={() =>
                              setWsModalState({
                                open: true,
                                mode: "edit",
                                workstation: myWorkstation,
                              })
                            }
                          >
                            编辑
                          </button>
                          <button
                            type="button"
                            className="ghost"
                            disabled={busy}
                            onClick={() =>
                              handleQuickToggleWorkstation(myWorkstation, "enabled")
                            }
                          >
                            {myWorkstation.enabled === 1 ? "停用" : "启用"}
                          </button>
                          <button
                            type="button"
                            className="ghost danger-action"
                            disabled={busy}
                            onClick={() => handleDeleteWorkstation(myWorkstation)}
                          >
                            解绑
                          </button>
                        </div>
                      </>
                    )}
                  </div>
                </div>
              )}

              {/* 其他工作站名片：仅存在时展示，单人使用时零版面占用 */}
              {otherWorkstations.length > 0 && (
                <div className="sr-sub-block">
                  <div className="sr-sub-block-head">
                    <strong>
                      {hasSameIpInOthers
                        ? `其他工作站名片（${otherWorkstations.length}）`
                        : `其他同事工作站（${otherWorkstations.length}）`}
                    </strong>
                    <small>修改回调地址后，所有关联规则与认领自动实时生效</small>
                  </div>
                  <div className="sr-item-list">
                    {otherWorkstations.map((ws) => (
                      <div
                        key={ws.id}
                        className={`sr-ws-card${ws.enabled !== 1 ? " is-disabled" : ""}`}
                      >
                        <div className="sr-ws-top">
                          <div style={{ display: "flex", alignItems: "center", gap: 6, flexWrap: "wrap" }}>
                            <strong>{ws.devName}</strong>
                            {currentClientIp && ws.workstationIp === currentClientIp && (
                              <span className="sr-pill is-teal">本机 IP</span>
                            )}
                            <span className="sr-pill is-blue mono">
                              {ws.channelCode === "*" ? "全渠道 *" : `渠道 ${ws.channelCode}`}
                            </span>
                            {ws.workstationIp && (
                              <span className="sr-pill is-slate mono">
                                IP {ws.workstationIp}
                              </span>
                            )}
                            <span
                              className={`sr-pill ${
                                ws.lineageEnabled === 1 ? "is-green" : "is-slate"
                              }`}
                            >
                              {ws.lineageEnabled === 1 ? "🎯 血缘染色中" : "仅作规则目标"}
                            </span>
                          </div>
                          <div className="downlink-override-actions">
                            {onProbeUrl && (
                              <button
                                type="button"
                                className="ghost"
                                disabled={probeBusyKey === `ws-${ws.id}`}
                                onClick={() =>
                                  onProbeUrl(`ws-${ws.id}`, "", ws.callbackUrl)
                                }
                              >
                                {probeBusyKey === `ws-${ws.id}` ? "探测中…" : "探测"}
                              </button>
                            )}
                            <button
                              type="button"
                              className="ghost"
                              disabled={busy}
                              onClick={() =>
                                handleQuickToggleWorkstation(ws, "enabled")
                              }
                            >
                              {ws.enabled === 1 ? "停用" : "启用"}
                            </button>
                            <button
                              type="button"
                              className="ghost"
                              onClick={() =>
                                setWsModalState({
                                  open: true,
                                  mode: "edit",
                                  workstation: ws,
                                })
                              }
                            >
                              编辑
                            </button>
                            <button
                              type="button"
                              className="ghost danger-action"
                              disabled={busy}
                              onClick={() => handleDeleteWorkstation(ws)}
                            >
                              删除
                            </button>
                          </div>
                        </div>
                        <div className="sr-ws-meta">
                          <span className="mono">{ws.callbackUrl}</span>
                          {ws.remark && <span>· {ws.remark}</span>}
                        </div>
                      </div>
                    ))}
                  </div>
                </div>
              )}

              {/* 最近血缘染色记录：默认折叠为 1 行 */}
              <details
                className="sr-lineage-drawer"
                open={lineageDrawerOpen}
                onToggle={(e) => setLineageDrawerOpen(e.currentTarget.open)}
              >
                <summary>
                  <span>
                    <strong>最近业务血缘染色记录（{recentLineages.length}）</strong>
                    <small>· 自动跟踪谁发起的上行及其派生下行归属</small>
                  </span>
                  <span className="sr-lineage-toggle-hint">
                    {lineageDrawerOpen ? "收起 ▴" : "展开查看 ▾"}
                  </span>
                </summary>
                <div className="sr-lineage-drawer-body">
                  {recentLineages.length === 0 ? (
                    <small className="muted">
                      当已登记 IP 的电脑发送上行报文或在模拟器界面发起业务时，此处自动记录血缘归属。
                    </small>
                  ) : (
                    <>
                      <div className="sr-lineage-drawer-actions">
                        <small className="muted">点击单行「清除」可移除对应血缘归属</small>
                        <button
                          type="button"
                          className="ghost danger-action"
                          disabled={busy}
                          onClick={handleClearAllLineages}
                        >
                          清空全部记录
                        </button>
                      </div>
                      <div className="sr-table-wrap">
                        <table className="sr-table">
                          <thead>
                            <tr>
                              <th>案例 / 根报文</th>
                              <th>来源报文 / 渠道</th>
                              <th>染色归属</th>
                              <th>票据包号</th>
                              <th>时间</th>
                              <th>操作</th>
                            </tr>
                          </thead>
                          <tbody>
                            {recentLineages.map((item) => (
                              <tr key={item.id}>
                                <td className="mono">
                                  {item.businessCaseId ? `Case #${item.businessCaseId}` : "-"}
                                  {item.rootMessageInstanceId
                                    ? ` / M#${item.rootMessageInstanceId}`
                                    : ""}
                                </td>
                                <td className="mono">
                                  {item.sourceMessageCode || "-"}
                                  {item.sourceChannelCode ? ` (${item.sourceChannelCode})` : ""}
                                </td>
                                <td>
                                  <span className="sr-pill is-teal">
                                    {item.workstationName || item.sourceIp}
                                  </span>{" "}
                                  <small className="mono muted">{item.sourceIp}</small>
                                </td>
                                <td className="mono">
                                  {item.businessPackageNo ? (
                                    <BillPackageLink
                                      packageNo={item.businessPackageNo}
                                      onOpenBill={onOpenBill}
                                    />
                                  ) : (
                                    "-"
                                  )}
                                </td>
                                <TimeCell value={item.createdAt} />
                                <td>
                                  <button
                                    type="button"
                                    className="ghost"
                                    disabled={busy}
                                    onClick={() =>
                                      callApi(
                                        `/api/downlinks/smart-routing/lineages/${item.id}`,
                                        { method: "DELETE" },
                                        "已移除该条血缘染色",
                                      )
                                    }
                                  >
                                    清除
                                  </button>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </>
                  )}
                </div>
              </details>
            </div>
          )}

          {/* ① 票据包认领 */}
          {activeTier === "claims" && (
            <div className="sr-tier-pane">
              <div className="sr-tier-head">
                <div>
                  <h3>① 票据包认领（最高优先级 · 按需使用）</h3>
                  <p>
                    仅当需要强行接管某个票据包及其全部拆分后子票的后续下行时使用；请前往「票据查询」详情栏点击「📌 认领下行」
                  </p>
                </div>
                <a
                  href="#bills"
                  className="button-link secondary"
                >
                  前往票据查询认领 →
                </a>
              </div>
              {billClaims.length === 0 ? (
                <div className="sr-empty-box">
                  <strong>当前未认领任何票据包（不影响日常使用）</strong>
                  <small>未命中认领时，下行路由会自动流向「② 工作站与血缘染色」</small>
                </div>
              ) : (
                <div className="sr-table-wrap" style={{ maxHeight: 420 }}>
                  <table className="sr-table">
                    <thead>
                      <tr>
                        <th>票据包号</th>
                        <th>渠道</th>
                        <th>认领归属</th>
                        <th>状态</th>
                        <th>操作</th>
                      </tr>
                    </thead>
                    <tbody>
                      {billClaims.map((claim) => (
                        <tr key={claim.id}>
                          <td className="mono">
                            <BillPackageLink
                              packageNo={claim.packageNo}
                              onOpenBill={onOpenBill}
                            />
                            {claim.remark && (
                              <div>
                                <small className="muted">{claim.remark}</small>
                              </div>
                            )}
                          </td>
                          <td className="mono">
                            {claim.channelCode === "*" ? "全渠道 *" : claim.channelCode}
                          </td>
                          <td>
                            <strong>{claim.workstationName || "自定义地址"}</strong>
                            <div>
                              <small className="mono muted">
                                {claim.workstationCallbackUrl || claim.overrideEndpointUrl || "-"}
                              </small>
                            </div>
                          </td>
                          <td>
                            <span
                              className={`sr-pill ${
                                claim.enabled === 1 ? "is-amber" : "is-slate"
                              }`}
                            >
                              {claim.enabled === 1 ? "认领中" : "已暂停"}
                            </span>
                          </td>
                          <td>
                            <div className="downlink-override-actions">
                              <button
                                type="button"
                                className="ghost"
                                disabled={busy}
                                onClick={() =>
                                  callApi(
                                    `/api/downlinks/smart-routing/rules/${claim.id}/enabled`,
                                    {
                                      method: "PUT",
                                      headers: { "Content-Type": "application/json" },
                                      body: JSON.stringify({ enabled: claim.enabled !== 1 }),
                                    },
                                    claim.enabled === 1 ? "已暂停该认领" : "已恢复该认领",
                                  )
                                }
                              >
                                {claim.enabled === 1 ? "暂停" : "恢复"}
                              </button>
                              <button
                                type="button"
                                className="ghost danger-action"
                                disabled={busy}
                                onClick={() =>
                                  callApi(
                                    `/api/downlinks/smart-routing/rules/${claim.id}`,
                                    { method: "DELETE" },
                                    "已释放该票据包认领",
                                  )
                                }
                              >
                                释放
                              </button>
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          )}

          {/* ③ 报文 / 业务分流 */}
          {activeTier === "rules" && (
            <div className="sr-tier-pane">
              <div className="sr-tier-head">
                <div>
                  <h3>③ 报文 / 业务分流规则（进阶按需）</h3>
                  <p>
                    当同一渠道下没有血缘上下文（如对方主动发起或日终报文）需要按业务类型或报文通配符分给不同人时再配置；按优先级升序命中首条
                  </p>
                </div>
                <button type="button" className="primary" onClick={openCreateRuleModal}>
                  + 新增分流规则
                </button>
              </div>

              {patternRules.length === 0 ? (
                <div className="sr-empty-box">
                  <strong>暂无报文 / 业务分流规则</strong>
                  <small>
                    如果日常只用单工作站 + 血缘染色，此处保持为空即可；需要时点击右上角「+ 新增分流规则」弹窗配置
                  </small>
                </div>
              ) : (
                <div className="sr-table-wrap" style={{ maxHeight: 440 }}>
                  <table className="sr-table">
                    <thead>
                      <tr>
                        <th>优先级</th>
                        <th>渠道 / 条件</th>
                        <th>目标地址</th>
                        <th>状态</th>
                        <th>操作</th>
                      </tr>
                    </thead>
                    <tbody>
                      {patternRules.map((rule) => {
                        const targetUrl =
                          rule.workstationCallbackUrl || rule.overrideEndpointUrl || "-";
                        return (
                          <tr key={rule.id}>
                            <td className="mono">{rule.priority}</td>
                            <td>
                              <div style={{ display: "flex", gap: 4, flexWrap: "wrap" }}>
                                <span className="sr-pill is-blue mono">
                                  {rule.channelCode === "*" ? "全渠道" : rule.channelCode}
                                </span>
                                {rule.businessType && (
                                  <span
                                    className="sr-pill is-indigo"
                                    title={rule.businessType}
                                  >
                                    {BUSINESS_TYPE_LABEL_MAP[rule.businessType] ||
                                      rule.businessType}
                                  </span>
                                )}
                                {rule.messageCodePattern && (
                                  <span className="sr-pill is-amber mono">
                                    {rule.messageCodePattern}
                                  </span>
                                )}
                              </div>
                              <small className="muted">{rule.ruleName}</small>
                            </td>
                            <td>
                              {rule.workstationName && (
                                <div>
                                  <strong>{rule.workstationName}</strong>
                                </div>
                              )}
                              <small className="mono muted">{targetUrl}</small>
                            </td>
                            <td>
                              <span
                                className={`sr-pill ${
                                  rule.enabled === 1 ? "is-green" : "is-slate"
                                }`}
                              >
                                {rule.enabled === 1 ? "启用" : "停用"}
                              </span>
                            </td>
                            <td>
                              <div className="downlink-override-actions">
                                <button
                                  type="button"
                                  className="ghost"
                                  disabled={busy}
                                  onClick={() =>
                                    callApi(
                                      `/api/downlinks/smart-routing/rules/${rule.id}/enabled`,
                                      {
                                        method: "PUT",
                                        headers: { "Content-Type": "application/json" },
                                        body: JSON.stringify({ enabled: rule.enabled !== 1 }),
                                      },
                                      rule.enabled === 1 ? "已停用规则" : "已启用规则",
                                    )
                                  }
                                >
                                  {rule.enabled === 1 ? "停用" : "启用"}
                                </button>
                                <button
                                  type="button"
                                  className="ghost"
                                  onClick={() => openEditRuleModal(rule)}
                                >
                                  编辑
                                </button>
                                <button
                                  type="button"
                                  className="ghost danger-action"
                                  disabled={busy}
                                  onClick={() =>
                                    callApi(
                                      `/api/downlinks/smart-routing/rules/${rule.id}`,
                                      { method: "DELETE" },
                                      "已删除分流规则",
                                    )
                                  }
                                >
                                  删除
                                </button>
                              </div>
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

          {/* ④ 渠道与全局默认 */}
          {activeTier === "channels" && (
            <div className="sr-tier-pane">
              <div className="sr-tier-head">
                <div>
                  <h3>④ 渠道与全局默认回调（兜底层）</h3>
                  <p>
                    当以上三级智能路由均未命中，或智能分流关闭时，优先按 6 位渠道号匹配，最后回退至全局默认回调地址
                  </p>
                </div>
              </div>
              {children}
            </div>
          )}

          {probeResult && (
            <div
              className={`downlink-probe-result ${
                probeResult.reachable ? "is-ok" : "is-fail"
              }`}
              role="status"
            >
              <strong>
                {probeResult.reachable ? "✓ 探测可达" : "✕ 探测不可达"}
              </strong>
              <span>{probeResult.summary}</span>
              {probeResult.url && <span className="mono">{probeResult.url}</span>}
              <button
                type="button"
                className="ghost inline-copy-btn"
                style={{ marginLeft: "auto" }}
                onClick={() => onClearProbeResult?.()}
              >
                关闭
              </button>
              {probeResult.error && <small>{probeResult.error}</small>}
            </div>
          )}
          {notice && (
            <p className="public-control-notice downlink-routing-feedback" role="status">
              {notice}
            </p>
          )}
          {error && (
            <p className="public-control-error downlink-routing-feedback" role="alert">
              {error}
            </p>
          )}
        </div>
      </div>

      {/* 按需弹窗：登记同事 / 编辑工作站 */}
      <WorkstationFormModal
        open={wsModalState.open}
        mode={wsModalState.mode}
        initialWorkstation={wsModalState.workstation}
        currentClientIp={currentClientIp}
        externalChannels={externalChannels}
        onProbeUrl={onProbeUrl}
        probeBusyKey={probeBusyKey}
        onSaved={(body, okMsg) => {
          if (body && Array.isArray(body.workstations)) {
            onSmartDataChange?.(body);
          }
          if (okMsg) setNotice(okMsg);
        }}
        onClose={() =>
          setWsModalState({ open: false, mode: "colleague", workstation: null })
        }
      />

      {/* 按需弹窗：新增 / 编辑报文与业务分流规则 */}
      {ruleModalOpen &&
        createPortal(
          <div
            className="sr-modal-backdrop"
            role="presentation"
            onClick={(event) => {
              if (event.target === event.currentTarget) setRuleModalOpen(false);
            }}
          >
            <form
              className="sr-modal sr-modal-wide"
              role="dialog"
              aria-modal="true"
              aria-label={ruleEditId ? "编辑分流规则" : "新增分流规则"}
              onSubmit={handleSubmitPatternRule}
            >
              <div className="sr-modal-head">
                <div>
                  <h3>
                    {ruleEditId
                      ? `编辑分流规则 #${ruleEditId}`
                      : "新增同渠道报文 / 业务类型分流规则"}
                  </h3>
                  <small>
                    同一渠道下可按业务类型或报文号通配符（同时匹配下行报文号与原报文号）分给不同开发机
                  </small>
                </div>
                <button
                  type="button"
                  className="ghost"
                  onClick={() => setRuleModalOpen(false)}
                >
                  关闭
                </button>
              </div>

              <div className="sr-modal-body">
                <div className="sr-form-grid">
                  <FilterCombobox
                    id="sr-rule-channel"
                    label="目标渠道"
                    value={ruleChannel}
                    onChange={setRuleChannel}
                    options={ruleChannelOptions}
                    includeEmpty={false}
                    searchable={ruleChannelOptions.length > 8}
                    searchPlaceholder="搜索渠道名称或 6 位代码…"
                    fieldClassName="sr-field"
                  />

                  <label className="sr-field">
                    <span>优先级（越小越先匹配）</span>
                    <input
                      className="mono"
                      type="number"
                      min={1}
                      max={9999}
                      value={rulePriority}
                      onChange={(e) => setRulePriority(e.target.value)}
                    />
                  </label>

                  <FilterCombobox
                    id="sr-rule-busi-type"
                    label="业务类型（可选，自动涵盖该业务派生的 CIM.003/019/025/CAS.001）"
                    value={ruleBusinessType}
                    onChange={(nextVal) => {
                      setRuleBusinessType(nextVal);
                      if (ruleModalError) setRuleModalError("");
                    }}
                    options={BUSINESS_TYPE_OPTIONS}
                    emptyLabel="不限业务类型（仅按报文号匹配）"
                    searchable
                    searchPlaceholder="输入业务名称或报文代码（如 贴现 / NES.007 / CES）…"
                    fieldClassName="sr-field is-wide"
                  />

                  <label className="sr-field is-wide">
                    <span>报文号匹配模式（可选，支持 * 通配与逗号多选，如 CES.*,CAS.001.002）</span>
                    <input
                      className="mono"
                      value={ruleMessagePattern}
                      onChange={(e) => {
                        setRuleMessagePattern(e.target.value);
                        if (ruleModalError) setRuleModalError("");
                      }}
                      placeholder="如 CES.* 或 NES.007*,NES.008*"
                    />
                    <div className="sr-chips">
                      {QUICK_PATTERNS.map((chip) => (
                        <button
                          key={chip.value}
                          type="button"
                          className={`sr-chip mono${
                            ruleMessagePattern.trim() === chip.value ? " is-active" : ""
                          }`}
                          onClick={() => {
                            setRuleMessagePattern(chip.value);
                            if (ruleModalError) setRuleModalError("");
                          }}
                        >
                          {chip.label}
                        </button>
                      ))}
                    </div>
                  </label>

                  <FilterCombobox
                    id="sr-rule-workstation"
                    label="路由到工作站名片"
                    value={ruleWorkstationId}
                    onChange={(nextId) => {
                      setRuleWorkstationId(nextId);
                      if (ruleModalError) setRuleModalError("");
                      const ws = workstations.find((w) => String(w.id) === String(nextId));
                      if (ws && ws.channelCode && ws.channelCode !== "*") {
                        setRuleChannel(ws.channelCode);
                      }
                    }}
                    options={workstationOptions}
                    emptyLabel="使用下方自定义回调地址"
                    searchable={workstationOptions.length > 8}
                    searchPlaceholder="搜索工作站名称或回调地址…"
                    fieldClassName="sr-field is-wide"
                  />

                  {!ruleWorkstationId && (
                    <label className="sr-field is-wide">
                      <span>自定义回调地址（未选工作站时必填）</span>
                      <input
                        className="mono"
                        value={ruleOverrideUrl}
                        onChange={(e) => {
                          setRuleOverrideUrl(e.target.value);
                          if (ruleModalError) setRuleModalError("");
                        }}
                        placeholder="如 http://10.1.2.22:8081/cpes/downlink"
                      />
                    </label>
                  )}

                  <label className="sr-field">
                    <span>规则名称（留空自动生成）</span>
                    <input
                      value={ruleName}
                      onChange={(e) => setRuleName(e.target.value)}
                      placeholder="如 机构A贴现分流给李四"
                    />
                  </label>

                  <label className="sr-field">
                    <span>备注</span>
                    <input
                      value={ruleRemark}
                      onChange={(e) => setRuleRemark(e.target.value)}
                      placeholder="可选说明"
                    />
                  </label>
                </div>

                <div className="sr-form-actions">
                  <label className="sr-check-inline">
                    <input
                      type="checkbox"
                      checked={ruleEnabled}
                      onChange={(e) => setRuleEnabled(e.target.checked)}
                    />
                    <span>立即启用该分流规则</span>
                  </label>
                </div>

                {ruleModalError && (
                  <p className="public-control-error downlink-routing-feedback" role="alert">
                    {ruleModalError}
                  </p>
                )}
              </div>

              <div className="sr-modal-foot">
                <span className="muted" style={{ fontSize: 11.5 }}>
                  保存后立即热生效，无需重启
                </span>
                <div className="sr-form-actions">
                  <button
                    type="button"
                    className="ghost"
                    onClick={() => setRuleModalOpen(false)}
                  >
                    取消
                  </button>
                  <button type="submit" className="primary" disabled={ruleModalSaving}>
                    {ruleModalSaving
                      ? "保存中…"
                      : ruleEditId
                        ? "保存规则"
                        : "新增分流规则"}
                  </button>
                </div>
              </div>
            </form>
          </div>,
          document.body,
        )}
    </div>
  );
}
