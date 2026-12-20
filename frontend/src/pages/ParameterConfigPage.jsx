import { useEffect, useMemo, useState } from "react";
import { FilterCombobox } from "../components/FilterCombobox";
import "../styles/parameterConfig.css";
import { describeCronExpression } from "../utils/formatters";

const TABLE_FONT_SIZE_OPTIONS = [
  { value: "13", label: "13px · 标准" },
  { value: "14", label: "14px · 较大" },
  { value: "15", label: "15px · 大" },
  { value: "16", label: "16px · 特大" },
];

const FONT_OFFSET_OPTIONS = [
  { value: "-1", label: "小一号 · -1px" },
  { value: "0", label: "标准" },
  { value: "1", label: "大一号 · +1px" },
  { value: "2", label: "大两号 · +2px" },
  { value: "3", label: "大三号 · +3px" },
];

const MONITOR_INTERVAL_OPTIONS = [
  { value: "3", label: "3 秒 · 较实时" },
  { value: "5", label: "5 秒 · 标准" },
  { value: "10", label: "10 秒 · 省资源" },
  { value: "30", label: "30 秒 · 低频" },
];

function normalizeHHmmInput(raw) {
  const cleaned = String(raw ?? "").trim().replace(/：/g, ":");
  if (/^\d{4}$/.test(cleaned)) {
    return `${cleaned.slice(0, 2)}:${cleaned.slice(2, 4)}`;
  }
  const singleHour = /^(\d):([0-5]\d)$/.exec(cleaned);
  if (singleHour) {
    return `0${singleHour[1]}:${singleHour[2]}`;
  }
  return cleaned;
}

const MODE_TEXT = {
  OFF: {
    label: "OFF · 最松",
    description:
      "只校验报文结构、票据存在、票据行为和登记类型取值、同一票据行为重复登记；不校验买卖双方、子票区间和跟单信息。",
  },
  BASIC: {
    label: "BASIC · 标准",
    description:
      "在最松基础上校验跟单信息：至少一类跟单信息、编号唯一、其他凭证必须带附件、不超过跟单信息上限。",
  },
  STRICT: {
    label: "STRICT · 严格",
    description:
      "在标准基础上按票交所口径校验买卖双方、子票区间、登记日期、供应链提示收票门禁和查询权限。",
  },
};

const PARAM_DEFAULTS = {
  validateMessageLength: true,
  validateReportedEnterprise: true,
  verifyInboundSignature: true,
  requireCertificateBinding: true,
  requireLogin: true,
  requirePkmRegistration: true,
  daytimeStart: "08:00",
  daytimeEnd: "23:00",
  settlementCutoff: "23:00",
  tradeValidationMode: "OFF",
  tradeDocumentLimit: 200,
  dayEndEnabled: true,
  maturityPromptEnabled: true,
  tableFontSize: 15,
  fontOffsetPx: 0,
  monitorIntervalSeconds: 5,
};

function currentClockHHmm() {
  const now = new Date();
  return `${String(now.getHours()).padStart(2, "0")}:${String(
    now.getMinutes(),
  ).padStart(2, "0")}`;
}

function toMinutes(hhmm) {
  const match = /^([01]\d|2[0-3]):([0-5]\d)$/.exec(String(hhmm ?? "").trim());
  if (!match) return null;
  return Number(match[1]) * 60 + Number(match[2]);
}

function CustomBadge() {
  return <span className="param-custom-badge">非默认</span>;
}

/**
 * 统一的开关控制行（参照数字证书绑定开关样式）：独立位于标题正下方左对齐，
 * 文案统一为“开启 / 关闭”，开启态带清晰深绿语义，确保 2 列与 3 列卡片视觉完全一致。
 */
function SwitchControlRow({
  checked,
  busy,
  ariaLabel,
  guide,
  onClick,
}) {
  return (
    <div className="param-switch-row">
      <span
        className={`param-switch-label${
          busy ? " is-saving" : checked ? " is-on" : " is-off"
        }`}
      >
        {busy ? "保存中…" : checked ? "开启" : "关闭"}
      </span>
      <button
        type="button"
        role="switch"
        aria-checked={checked}
        aria-label={ariaLabel}
        data-guide={guide}
        className={`switch ${checked ? "on" : ""}`}
        disabled={busy}
        onClick={onClick}
      >
        <span />
      </button>
    </div>
  );
}

export function ParameterConfigPage({
  validateMessageLength,
  validateReportedEnterprise,
  verifyInboundSignature = true,
  requireCertificateBinding,
  requireLogin,
  requirePkmRegistration,
  daytimeStart,
  daytimeEnd,
  settlementCutoff,
  tableFontSize,
  fontOffsetPx,
  monitorIntervalSeconds,
  tradeValidationMode,
  tradeDocumentLimit,
  tradeValidationModes,
  automationSettings,
  loading,
  savingKey = null,
  savingKeys = null,
  onToggle,
  onToggleReportedEnterprise,
  onToggleVerifyInboundSignature,
  onToggleRequireCertificateBinding,
  onToggleRequireLogin,
  onToggleRequirePkmRegistration,
  onBusinessWindowChange,
  onTableFontSizeChange,
  onFontOffsetChange,
  onMonitorIntervalChange,
  onTradeValidationChange,
  onToggleDayEnd,
  onToggleMaturityPrompt,
  onRunMaturityPrompt,
}) {
  const dayEndEnabled = Boolean(automationSettings?.dayEndEnabled);
  const maturityPromptEnabled = Boolean(
    automationSettings?.maturityPromptEnabled,
  );
  const [onlyCustomized, setOnlyCustomized] = useState(false);

  // 时间窗口本地草稿态，避免在 <input type="time"> 输入过程中每次按键都立刻 POST 触发 422。
  const [windowDraft, setWindowDraft] = useState({
    daytimeStart,
    daytimeEnd,
    settlementCutoff,
  });
  const [windowDirty, setWindowDirty] = useState(false);

  useEffect(() => {
    if (!windowDirty) {
      setWindowDraft({ daytimeStart, daytimeEnd, settlementCutoff });
    }
  }, [daytimeStart, daytimeEnd, settlementCutoff, windowDirty]);

  // 跟单上限本地草稿态：处于编辑态时不受 2 秒轮询覆盖。
  const [limitDraft, setLimitDraft] = useState(
    String(tradeDocumentLimit ?? 200),
  );
  const [limitEditing, setLimitEditing] = useState(false);

  useEffect(() => {
    if (!limitEditing) {
      setLimitDraft(String(tradeDocumentLimit ?? 200));
    }
  }, [tradeDocumentLimit, limitEditing]);

  // 实时时钟（15 秒刷新一次），用于直观反馈当前是否在日间窗口与结算截止内。
  const [clockText, setClockText] = useState(currentClockHHmm);
  useEffect(() => {
    const timer = window.setInterval(
      () => setClockText(currentClockHHmm()),
      15_000,
    );
    return () => window.clearInterval(timer);
  }, []);

  const isBusy = (key) => {
    if (Array.isArray(savingKeys) && savingKeys.length > 0) {
      return savingKeys.includes(key);
    }
    return savingKey ? savingKey === key : Boolean(loading);
  };

  const customized = useMemo(() => {
    const windowCustom =
      daytimeStart !== PARAM_DEFAULTS.daytimeStart ||
      daytimeEnd !== PARAM_DEFAULTS.daytimeEnd ||
      settlementCutoff !== PARAM_DEFAULTS.settlementCutoff;
    const tradeCustom =
      tradeValidationMode !== PARAM_DEFAULTS.tradeValidationMode ||
      Number(tradeDocumentLimit ?? 200) !== PARAM_DEFAULTS.tradeDocumentLimit;
    return {
      validateMessageLength:
        validateMessageLength !== PARAM_DEFAULTS.validateMessageLength,
      validateReportedEnterprise:
        validateReportedEnterprise !==
        PARAM_DEFAULTS.validateReportedEnterprise,
      verifyInboundSignature:
        verifyInboundSignature !== PARAM_DEFAULTS.verifyInboundSignature,
      requireCertificateBinding:
        requireCertificateBinding !== PARAM_DEFAULTS.requireCertificateBinding,
      requireLogin: requireLogin !== PARAM_DEFAULTS.requireLogin,
      requirePkmRegistration:
        requirePkmRegistration !== PARAM_DEFAULTS.requirePkmRegistration,
      businessWindow: windowCustom,
      tradeValidation: tradeCustom,
      dayEndEnabled: dayEndEnabled !== PARAM_DEFAULTS.dayEndEnabled,
      maturityPromptEnabled:
        maturityPromptEnabled !== PARAM_DEFAULTS.maturityPromptEnabled,
      tableFontSize: Number(tableFontSize) !== PARAM_DEFAULTS.tableFontSize,
      fontOffsetPx: Number(fontOffsetPx) !== PARAM_DEFAULTS.fontOffsetPx,
      monitorIntervalSeconds:
        Number(monitorIntervalSeconds) !==
        PARAM_DEFAULTS.monitorIntervalSeconds,
    };
  }, [
    dayEndEnabled,
    daytimeEnd,
    daytimeStart,
    fontOffsetPx,
    maturityPromptEnabled,
    monitorIntervalSeconds,
    requireCertificateBinding,
    requireLogin,
    requirePkmRegistration,
    settlementCutoff,
    tableFontSize,
    tradeDocumentLimit,
    tradeValidationMode,
    validateMessageLength,
    validateReportedEnterprise,
    verifyInboundSignature,
  ]);

  const customizedCount = Object.values(customized).filter(Boolean).length;

  useEffect(() => {
    if (customizedCount === 0 && onlyCustomized) {
      setOnlyCustomized(false);
    }
  }, [customizedCount, onlyCustomized]);

  const showItem = (key) => !onlyCustomized || customized[key];

  // 时间窗口草稿校验与实时状态评估
  const startMin = toMinutes(windowDraft.daytimeStart);
  const endMin = toMinutes(windowDraft.daytimeEnd);
  const cutoffMin = toMinutes(windowDraft.settlementCutoff);
  const windowValidationError =
    startMin === null || endMin === null || cutoffMin === null
      ? "请输入有效的 HH:mm 时间"
      : startMin >= endMin
        ? "日间处理开始时间必须早于结束时间"
        : "";

  const windowChanged =
    windowDraft.daytimeStart !== daytimeStart ||
    windowDraft.daytimeEnd !== daytimeEnd ||
    windowDraft.settlementCutoff !== settlementCutoff;

  const liveWindowStatus = useMemo(() => {
    const nowMin = toMinutes(clockText);
    const curStart = toMinutes(daytimeStart);
    const curEnd = toMinutes(daytimeEnd);
    const curCutoff = toMinutes(settlementCutoff);
    if (
      nowMin === null ||
      curStart === null ||
      curEnd === null ||
      curCutoff === null
    ) {
      return null;
    }
    const inDaytime = nowMin >= curStart && nowMin <= curEnd;
    const beforeCutoff = nowMin <= curCutoff;
    if (inDaytime && beforeCutoff) {
      return {
        tone: "ok",
        text: `当前 ${clockText} · 日间与结算均在窗口内`,
      };
    }
    if (!inDaytime && !beforeCutoff) {
      return {
        tone: "warn",
        text: `当前 ${clockText} · 超出日间窗口且已过结算截止`,
      };
    }
    if (!inDaytime) {
      return {
        tone: "warn",
        text: `当前 ${clockText} · 超出日间处理窗口（${daytimeStart}–${daytimeEnd}）`,
      };
    }
    return {
      tone: "warn",
      text: `当前 ${clockText} · 已过结算截止时点（${settlementCutoff}）`,
    };
  }, [clockText, daytimeEnd, daytimeStart, settlementCutoff]);

  const saveWindowDraft = async () => {
    if (windowValidationError || !windowChanged) return;
    const ok = await onBusinessWindowChange(windowDraft);
    if (ok !== false) {
      setWindowDirty(false);
    }
  };

  const applyWindowShortcut = async (preset) => {
    setWindowDraft(preset);
    setWindowDirty(false);
    await onBusinessWindowChange(preset);
  };

  const isFullDayWindow =
    daytimeStart === "00:00" &&
    daytimeEnd === "23:59" &&
    settlementCutoff === "23:59";

  const commitLimit = async () => {
    setLimitEditing(false);
    const trimmed = String(limitDraft ?? "").trim();
    const parsed = Number(trimmed);
    if (
      !trimmed ||
      !Number.isInteger(parsed) ||
      parsed < 1 ||
      parsed > 200
    ) {
      setLimitDraft(String(tradeDocumentLimit ?? 200));
      return;
    }
    setLimitDraft(String(parsed));
    if (parsed !== tradeDocumentLimit) {
      await onTradeValidationChange({ tradeDocumentLimit: parsed });
    }
  };

  const activeGateCount = [
    requireCertificateBinding,
    requireLogin,
    requirePkmRegistration,
  ].filter(Boolean).length;

  const showGroup1Base =
    showItem("validateMessageLength") ||
    showItem("validateReportedEnterprise") ||
    showItem("verifyInboundSignature");
  const showGroup1Gates =
    showItem("requireCertificateBinding") ||
    showItem("requireLogin") ||
    showItem("requirePkmRegistration");
  const showGroup1 = showGroup1Base || showGroup1Gates;
  const showGroup2 = showItem("businessWindow") || showItem("tradeValidation");
  const showGroup3 =
    showItem("dayEndEnabled") || showItem("maturityPromptEnabled");
  const showGroup4 =
    showItem("tableFontSize") ||
    showItem("fontOffsetPx") ||
    showItem("monitorIntervalSeconds");

  const [resettingAll, setResettingAll] = useState(false);

  const handleResetAllDefaults = async () => {
    if (resettingAll || customizedCount === 0) return;
    setResettingAll(true);
    try {
      if (customized.validateMessageLength) await onToggle?.();
      if (customized.validateReportedEnterprise) await onToggleReportedEnterprise?.();
      if (customized.verifyInboundSignature) await onToggleVerifyInboundSignature?.();
      if (customized.requireCertificateBinding) await onToggleRequireCertificateBinding?.();
      if (customized.requireLogin) await onToggleRequireLogin?.();
      if (customized.requirePkmRegistration) await onToggleRequirePkmRegistration?.();
      if (customized.businessWindow) {
        const defaultWin = {
          daytimeStart: PARAM_DEFAULTS.daytimeStart,
          daytimeEnd: PARAM_DEFAULTS.daytimeEnd,
          settlementCutoff: PARAM_DEFAULTS.settlementCutoff,
        };
        setWindowDraft(defaultWin);
        setWindowDirty(false);
        await onBusinessWindowChange?.(defaultWin);
      }
      if (customized.tradeValidation) {
        setLimitDraft(String(PARAM_DEFAULTS.tradeDocumentLimit));
        setLimitEditing(false);
        await onTradeValidationChange?.(
          PARAM_DEFAULTS.tradeValidationMode,
          PARAM_DEFAULTS.tradeDocumentLimit,
        );
      }
      if (customized.dayEndEnabled) await onToggleDayEnd?.();
      if (customized.maturityPromptEnabled) await onToggleMaturityPrompt?.();
      if (customized.tableFontSize) await onTableFontSizeChange?.(PARAM_DEFAULTS.tableFontSize);
      if (customized.fontOffsetPx) await onFontOffsetChange?.(PARAM_DEFAULTS.fontOffsetPx);
      if (customized.monitorIntervalSeconds) {
        await onMonitorIntervalChange?.(PARAM_DEFAULTS.monitorIntervalSeconds);
      }
    } finally {
      setResettingAll(false);
    }
  };

  return (
    <section className="panel response-policy-page param-config-page">
      <div className="panel-title param-page-head">
        <div>
          <h2>测试运行参数</h2>
          <p>
            按职责分组管理入站准入门禁、交易窗口与校验强度、自动任务及界面显示；一至三组持久化到数据库（全局生效），第四组仅保存在当前浏览器。
          </p>
        </div>
        <div className="param-head-meta">
          <span
            className={`param-summary-pill${
              customizedCount > 0 ? " has-custom" : ""
            }`}
          >
            {customizedCount > 0
              ? `${customizedCount} 项非默认`
              : "全部为推荐默认"}
          </span>
          <button
            type="button"
            className={`ghost param-filter-toggle${
              onlyCustomized ? " active" : ""
            }`}
            disabled={customizedCount === 0}
            aria-pressed={onlyCustomized}
            onClick={() => setOnlyCustomized((current) => !current)}
          >
            {onlyCustomized ? "显示全部参数" : "只看非默认项"}
          </button>
          {customizedCount > 0 && (
            <button
              type="button"
              className="ghost"
              disabled={resettingAll || loading}
              onClick={handleResetAllDefaults}
            >
              {resettingAll ? "恢复中…" : "恢复全部默认"}
            </button>
          )}
        </div>
      </div>

      <div className="param-sections">
        {showGroup1 && (
          <section className="param-group">
            <header className="param-group-head">
              <div>
                <h3>一、入站准入与安全门禁</h3>
                <p>影响外围渠道上行报文的协议完整性、主体报备及三道前置安全门禁</p>
              </div>
              <span className="param-group-badge">
                门禁开启 {activeGateCount} / 3
              </span>
            </header>

            {showGroup1Base && (
              <div className="param-grid">
                {showItem("validateMessageLength") && (
                  <article
                    className={`param-card param-switch-card${
                      customized.validateMessageLength ? " is-customized" : ""
                    }`}
                  >
                    <div className="param-card-title">
                      <strong>是否校验报文长度</strong>
                      {customized.validateMessageLength && <CustomBadge />}
                    </div>
                    <SwitchControlRow
                      checked={validateMessageLength}
                      busy={isBusy("validateMessageLength")}
                      ariaLabel="是否校验报文长度"
                      onClick={onToggle}
                    />
                    <p className="param-desc">
                      默认开启。校验 191 字节报文头的 BodyLength 与 BodyChksum；关闭后跳过两者比对，仍执行报文头解析、XML 安全、XSD 与业务校验。
                    </p>
                    <small className="param-foot">
                      {validateMessageLength
                        ? "手工修改 XML 正文后须同步更新报文头长度和 SHA-256。"
                        : "手工调试报文正文时无需同步维护长度和 SHA-256。"}
                    </small>
                  </article>
                )}

                {showItem("validateReportedEnterprise") && (
                  <article
                    className={`param-card param-switch-card${
                      customized.validateReportedEnterprise
                        ? " is-customized"
                        : ""
                    }`}
                  >
                    <div className="param-card-title">
                      <strong>是否校验企业信息报备</strong>
                      {customized.validateReportedEnterprise && (
                        <CustomBadge />
                      )}
                    </div>
                    <SwitchControlRow
                      checked={validateReportedEnterprise}
                      busy={isBusy("validateReportedEnterprise")}
                      ariaLabel="是否校验企业信息报备"
                      onClick={onToggleReportedEnterprise}
                    />
                    <p className="param-desc">
                      默认开启。业务办理前校验机构、企业、票据账户、结算账户和交易员是否已完成报备且处于有效状态。
                    </p>
                    <small className="param-foot">
                      {validateReportedEnterprise
                        ? "未报备或失效的企业、账户和交易员不能进入具体票据业务。"
                        : "跳过报备准入校验，票据状态、金额、权属和业务规则仍正常校验。"}
                    </small>
                  </article>
                )}

                {showItem("verifyInboundSignature") && (
                  <article
                    className={`param-card param-switch-card${
                      customized.verifyInboundSignature ? " is-customized" : ""
                    }`}
                  >
                    <div className="param-card-title">
                      <strong>是否校验入站报文签名</strong>
                      {customized.verifyInboundSignature && <CustomBadge />}
                    </div>
                    <SwitchControlRow
                      checked={verifyInboundSignature}
                      busy={isBusy("verifyInboundSignature")}
                      ariaLabel="是否校验入站报文签名"
                      guide="verify-inbound-signature"
                      onClick={onToggleVerifyInboundSignature}
                    />
                    <p className="param-desc">
                      默认开启。对 CCM.013.002（PKCS#7）及 PKM.001 / PKM.003（SM2 裸签）执行密码学验签；关闭后跳过三类报文的真实验签，便于无加密机的内网环境联调。
                    </p>
                    <small className="param-foot">
                      {verifyInboundSignature
                        ? "CCM.013 须携带合法 PKCS#7 签名，PKM.001/003 须用已绑证书私钥生成 SM2 裸签。"
                        : "已关闭密码学验签（保留 XSD 结构校验）；CCM.013 传占位签名将按本机模拟证书绑定或撤销生效证书。"}
                    </small>
                  </article>
                )}
              </div>
            )}

            {showGroup1Gates && (
              <div className="param-gate-pipeline">
                <div className="param-gate-pipeline-head">
                  <strong>三级安全准入门禁顺序</strong>
                  <span>
                    ① 证书绑定（CCM.013） → ② 渠道登录（CCM.005） → ③ PKM 公钥登记（PKM.003） → 票据业务
                  </span>
                </div>
                <div className="param-gate-steps">
                  {showItem("requireCertificateBinding") && (
                    <article
                      className={`param-card param-switch-card param-gate-card${
                        customized.requireCertificateBinding
                          ? " is-customized"
                          : ""
                      }${requireCertificateBinding ? " is-gate-on" : ""}`}
                    >
                      <div className="param-card-title">
                        <span className="param-step-dot">1</span>
                        <strong>数字证书绑定（CCM.013）</strong>
                        {customized.requireCertificateBinding && (
                          <CustomBadge />
                        )}
                      </div>
                      <SwitchControlRow
                        checked={requireCertificateBinding}
                        busy={isBusy("requireCertificateBinding")}
                        ariaLabel="是否要求数字证书绑定"
                        guide="require-certificate-binding"
                        onClick={onToggleRequireCertificateBinding}
                      />
                      <p className="param-desc">
                        默认开启，最前置门禁。开启后除 CCM.013 自身外，渠道必须先绑定有效未过期证书，缺失或过期返回 CERTIFICATE_NOT_BOUND / CERTIFICATE_EXPIRED。
                      </p>
                      <small className="param-foot">
                        {requireCertificateBinding ? (
                          <>
                            请前往{" "}
                            <a className="link-button" href="#public-control">
                              公共控制 → CCM013 证书绑定
                            </a>{" "}
                            完成绑定。
                          </>
                        ) : !verifyInboundSignature ? (
                          "未开启证书准入门禁且已关闭入站验签，CCM.013 与 PKM.001/003 均跳过真实验签。"
                        ) : (
                          "未开启证书准入门禁，仅 PKM.001/003 在 ENFORCE 下校验证书验签。"
                        )}
                      </small>
                    </article>
                  )}

                  {showItem("requireLogin") && (
                    <article
                      className={`param-card param-switch-card param-gate-card${
                        customized.requireLogin ? " is-customized" : ""
                      }${requireLogin ? " is-gate-on" : ""}`}
                    >
                      <div className="param-card-title">
                        <span className="param-step-dot">2</span>
                        <strong>渠道登录（CCM.005）</strong>
                        {customized.requireLogin && <CustomBadge />}
                      </div>
                      <SwitchControlRow
                        checked={requireLogin}
                        busy={isBusy("requireLogin")}
                        ariaLabel="是否要求渠道登录"
                        guide="require-login"
                        onClick={onToggleRequireLogin}
                      />
                      <p className="param-desc">
                        默认开启，位于证书门禁之后。开启后 PKM.001/003 及全部业务报文须由已登录渠道发送，未登录返回 NOT_LOGGED_IN。
                      </p>
                      <small className="param-foot">
                        {requireLogin ? (
                          <>
                            请前往{" "}
                            <a className="link-button" href="#subjects?tab=channel">
                              业务主体 → 渠道与承接关系
                            </a>{" "}
                            执行渠道登录。
                          </>
                        ) : (
                          "允许直接发送业务报文，登录/退出仅记录会话状态。"
                        )}
                      </small>
                    </article>
                  )}

                  {showItem("requirePkmRegistration") && (
                    <article
                      className={`param-card param-switch-card param-gate-card${
                        customized.requirePkmRegistration
                          ? " is-customized"
                          : ""
                      }${requirePkmRegistration ? " is-gate-on" : ""}`}
                    >
                      <div className="param-card-title">
                        <span className="param-step-dot">3</span>
                        <strong>PKM 公钥登记（PKM.003）</strong>
                        {customized.requirePkmRegistration && <CustomBadge />}
                      </div>
                      <SwitchControlRow
                        checked={requirePkmRegistration}
                        busy={isBusy("requirePkmRegistration")}
                        ariaLabel="是否要求 PKM 公钥登记"
                        guide="require-pkm-registration"
                        onClick={onToggleRequirePkmRegistration}
                      />
                      <p className="param-desc">
                        默认开启，位于登录门禁之后。开启后业务报文须由已完成 PKM.003 公钥登记的渠道发送，未登记返回 PKM_NOT_REGISTERED。
                      </p>
                      <small className="param-foot">
                        {requirePkmRegistration ? (
                          <>
                            新增渠道须先完成绑证，并前往{" "}
                            <a className="link-button" href="#security">
                              安全控制 / PKM
                            </a>{" "}
                            完成 PKM.001/003 密钥登记。
                          </>
                        ) : (
                          "允许直接发送业务报文，PKM 登记仅作为安全控制记录。"
                        )}
                      </small>
                    </article>
                  )}
                </div>
              </div>
            )}
          </section>
        )}

        {showGroup2 && (
          <section className="param-group">
            <header className="param-group-head">
              <div>
                <h3>二、业务时间窗口与规则校验</h3>
                <p>控制按真实时钟判定的交易窗口、结算截止时点以及贸易背景校验强度</p>
              </div>
            </header>

            <div className="param-grid">
              {showItem("businessWindow") && (
                <article
                  className={`param-card param-window-card${
                    customized.businessWindow ? " is-customized" : ""
                  }`}
                >
                  <div className="param-card-title">
                    <strong>报文发起时间窗口与结算截止</strong>
                    {customized.businessWindow && <CustomBadge />}
                  </div>
                  {liveWindowStatus && (
                    <span
                      className={`param-clock-pill is-${liveWindowStatus.tone}`}
                    >
                      {liveWindowStatus.text}
                    </span>
                  )}
                  <div className="param-window-inputs">
                    <label>
                      <span>日间开始</span>
                      <input
                        type="text"
                        inputMode="numeric"
                        maxLength={5}
                        placeholder="08:00"
                        className="policy-time-input mono"
                        aria-label="日间处理开始时间"
                        value={windowDraft.daytimeStart}
                        disabled={isBusy("businessWindow")}
                        onChange={(event) => {
                          setWindowDirty(true);
                          setWindowDraft((current) => ({
                            ...current,
                            daytimeStart: event.target.value.replace(/：/g, ":"),
                          }));
                        }}
                        onBlur={(event) => {
                          const normalized = normalizeHHmmInput(event.target.value);
                          if (normalized !== windowDraft.daytimeStart) {
                            setWindowDirty(true);
                            setWindowDraft((current) => ({
                              ...current,
                              daytimeStart: normalized,
                            }));
                          }
                        }}
                      />
                    </label>
                    <label>
                      <span>日间结束</span>
                      <input
                        type="text"
                        inputMode="numeric"
                        maxLength={5}
                        placeholder="23:00"
                        className="policy-time-input mono"
                        aria-label="日间处理结束时间"
                        value={windowDraft.daytimeEnd}
                        disabled={isBusy("businessWindow")}
                        onChange={(event) => {
                          setWindowDirty(true);
                          setWindowDraft((current) => ({
                            ...current,
                            daytimeEnd: event.target.value.replace(/：/g, ":"),
                          }));
                        }}
                        onBlur={(event) => {
                          const normalized = normalizeHHmmInput(event.target.value);
                          if (normalized !== windowDraft.daytimeEnd) {
                            setWindowDirty(true);
                            setWindowDraft((current) => ({
                              ...current,
                              daytimeEnd: normalized,
                            }));
                          }
                        }}
                      />
                    </label>
                    <label>
                      <span>结算截止</span>
                      <input
                        type="text"
                        inputMode="numeric"
                        maxLength={5}
                        placeholder="23:00"
                        className="policy-time-input mono"
                        aria-label="结算指令截止时点"
                        value={windowDraft.settlementCutoff}
                        disabled={isBusy("businessWindow")}
                        onChange={(event) => {
                          setWindowDirty(true);
                          setWindowDraft((current) => ({
                            ...current,
                            settlementCutoff: event.target.value.replace(/：/g, ":"),
                          }));
                        }}
                        onBlur={(event) => {
                          const normalized = normalizeHHmmInput(event.target.value);
                          if (normalized !== windowDraft.settlementCutoff) {
                            setWindowDirty(true);
                            setWindowDraft((current) => ({
                              ...current,
                              settlementCutoff: normalized,
                            }));
                          }
                        }}
                      />
                    </label>
                  </div>
                  {windowValidationError && (
                    <p className="param-inline-error" role="alert">
                      {windowValidationError}
                    </p>
                  )}
                  <p className="param-desc">
                    默认日间 08:00–23:00（控制 NES.001–006/009/010/014/015），结算截止 23:00（控制 NES.007/008/011/013/016 及 BC14，不含 FOP）。修改后点击保存生效，避免输入中途触发校验报错。
                  </p>
                  <div className="param-card-actions">
                    <div className="param-shortcut-group">
                      <button
                        type="button"
                        className="ghost"
                        disabled={isBusy("businessWindow") || isFullDayWindow}
                        onClick={() =>
                          applyWindowShortcut({
                            daytimeStart: "00:00",
                            daytimeEnd: "23:59",
                            settlementCutoff: "23:59",
                          })
                        }
                      >
                        全天放行 (00:00–23:59)
                      </button>
                      <button
                        type="button"
                        className="ghost"
                        disabled={
                          isBusy("businessWindow") ||
                          (!customized.businessWindow && !windowChanged)
                        }
                        onClick={() =>
                          applyWindowShortcut({
                            daytimeStart: PARAM_DEFAULTS.daytimeStart,
                            daytimeEnd: PARAM_DEFAULTS.daytimeEnd,
                            settlementCutoff: PARAM_DEFAULTS.settlementCutoff,
                          })
                        }
                      >
                        恢复默认
                      </button>
                    </div>
                    {windowChanged && (
                      <div className="param-save-group">
                        <button
                          type="button"
                          className="ghost"
                          disabled={isBusy("businessWindow")}
                          onClick={() => {
                            setWindowDirty(false);
                            setWindowDraft({
                              daytimeStart,
                              daytimeEnd,
                              settlementCutoff,
                            });
                          }}
                        >
                          取消
                        </button>
                        <button
                          type="button"
                          className="secondary"
                          disabled={
                            isBusy("businessWindow") ||
                            Boolean(windowValidationError)
                          }
                          onClick={saveWindowDraft}
                        >
                          {isBusy("businessWindow") ? "保存中…" : "保存窗口"}
                        </button>
                      </div>
                    )}
                  </div>
                </article>
              )}

              {showItem("tradeValidation") && (
                <article
                  className={`param-card${
                    customized.tradeValidation ? " is-customized" : ""
                  }`}
                >
                  <div className="param-card-top">
                    <div className="param-card-title">
                      <strong>贸易背景校验（CIM.031 / CIM.032）</strong>
                      {customized.tradeValidation && <CustomBadge />}
                    </div>
                    {isBusy("tradeValidation") && (
                      <span className="param-saving-tag">保存中…</span>
                    )}
                  </div>
                  <div className="param-window-inputs">
                    <div
                      className="param-field-box"
                      data-guide="trade-validation-mode"
                    >
                      <span className="param-field-label">校验模式</span>
                      <FilterCombobox
                        fieldClassName="param-compact-combobox"
                        ariaLabel="贸易背景校验模式"
                        includeEmpty={false}
                        value={tradeValidationMode}
                        disabled={isBusy("tradeValidation")}
                        options={(
                          tradeValidationModes ?? ["OFF", "BASIC", "STRICT"]
                        ).map((mode) => ({
                          value: mode,
                          label: MODE_TEXT[mode]?.label ?? mode,
                        }))}
                        onChange={(nextMode) => {
                          if (!nextMode || nextMode === tradeValidationMode) return;
                          onTradeValidationChange({
                            tradeValidationMode: nextMode,
                          });
                        }}
                      />
                    </div>
                    <label>
                      <span>跟单上限（1–200）</span>
                      <input
                        type="number"
                        step="1"
                        className="policy-time-input"
                        aria-label="跟单信息上限"
                        min="1"
                        max="200"
                        value={limitDraft}
                        disabled={
                          isBusy("tradeValidation") ||
                          tradeValidationMode === "OFF"
                        }
                        onFocus={() => setLimitEditing(true)}
                        onChange={(event) => setLimitDraft(event.target.value)}
                        onBlur={commitLimit}
                        onKeyDown={(event) => {
                          if (event.key === "Enter") {
                            event.preventDefault();
                            event.currentTarget.blur();
                          }
                        }}
                      />
                    </label>
                  </div>
                  <p className="param-desc">
                    默认最松（OFF）。控制贸易信息登记和查询的校验强度；跟单信息上限允许在 1–200 之间收紧。
                  </p>
                  <small className="param-foot">
                    {MODE_TEXT[tradeValidationMode]?.description ??
                      "当前模式来自运行参数表。"}
                  </small>
                </article>
              )}
            </div>
          </section>
        )}

        {showGroup3 && (
          <section className="param-group">
            <header className="param-group-head">
              <div>
                <h3>三、日终与自动调度任务</h3>
                <p>控制定时批处理与到期自动提示付款的自动触发开关，人工触发始终可用</p>
              </div>
              <a className="ghost button-link" href="#day-end">
                前往日终任务 →
              </a>
            </header>

            <div className="param-grid">
              {showItem("dayEndEnabled") && (
                <article
                  className={`param-card param-switch-card${
                    customized.dayEndEnabled ? " is-customized" : ""
                  }`}
                >
                  <div className="param-card-title">
                    <strong>日终自动批处理</strong>
                    {customized.dayEndEnabled && <CustomBadge />}
                  </div>
                  <SwitchControlRow
                    checked={dayEndEnabled}
                    busy={isBusy("dayEndEnabled")}
                    ariaLabel="日终自动批处理"
                    guide="automation-day-end"
                    onClick={onToggleDayEnd}
                  />
                  <p className="param-desc">
                    默认开启。开启后按配置计划自动执行日终批处理；日终任务页面仍可随时人工触发。
                  </p>
                  <div className="param-cron-meta">
                    <span className="param-cron-readable">
                      执行计划：
                      <strong>
                        {describeCronExpression(
                          automationSettings?.dayEndCron,
                          automationSettings?.dayEndZone,
                        )}
                      </strong>
                    </span>
                    <small className="param-cron-raw mono">
                      cron：{automationSettings?.dayEndCron ?? "-"}
                      {automationSettings?.dayEndZone
                        ? ` · ${automationSettings.dayEndZone}`
                        : ""}
                    </small>
                  </div>
                </article>
              )}

              {showItem("maturityPromptEnabled") && (
                <article
                  className={`param-card param-switch-card${
                    customized.maturityPromptEnabled ? " is-customized" : ""
                  }`}
                >
                  <div className="param-card-title">
                    <strong>到期自动提示付款</strong>
                    {customized.maturityPromptEnabled && <CustomBadge />}
                  </div>
                  <SwitchControlRow
                    checked={maturityPromptEnabled}
                    busy={isBusy("maturityPromptEnabled")}
                    ariaLabel="到期自动提示付款"
                    onClick={onToggleMaturityPrompt}
                  />
                  <p className="param-desc">
                    默认开启。关闭后不再按计划自动扫描到期票据；任何时候都可点击下方按钮手工执行一次。
                  </p>
                  <div className="param-card-actions">
                    <div className="param-cron-meta">
                      <span className="param-cron-readable">
                        执行计划：
                        <strong>
                          {describeCronExpression(
                            automationSettings?.maturityPromptCron,
                            automationSettings?.maturityPromptZone,
                          )}
                        </strong>
                      </span>
                      <small className="param-cron-raw mono">
                        cron：{automationSettings?.maturityPromptCron ?? "-"}
                        {automationSettings?.maturityPromptZone
                          ? ` · ${automationSettings.maturityPromptZone}`
                          : ""}
                      </small>
                    </div>
                    <button
                      type="button"
                      className="ghost"
                      disabled={isBusy("runMaturityPrompt")}
                      onClick={onRunMaturityPrompt}
                    >
                      {isBusy("runMaturityPrompt")
                        ? "执行中…"
                        : "立即执行一次"}
                    </button>
                  </div>
                </article>
              )}
            </div>
          </section>
        )}

        {showGroup4 && (
          <section className="param-group is-display-group">
            <header className="param-group-head">
              <div>
                <h3>四、界面显示与资源监控</h3>
                <p>
                  纯展示与监控频率偏好，不影响票据业务；保存在<strong>当前浏览器本地</strong>（仅本机生效，不影响共享环境中的其他终端）。
                </p>
              </div>
            </header>

            <div className="param-grid">
              {showItem("tableFontSize") && (
                <article
                  className={`param-card is-compact${
                    customized.tableFontSize ? " is-customized" : ""
                  }`}
                >
                  <div className="param-card-title">
                    <strong>表格数字字号</strong>
                    {customized.tableFontSize && <CustomBadge />}
                  </div>
                  <div className="param-select-row">
                    <FilterCombobox
                      fieldClassName="param-compact-combobox"
                      ariaLabel="表格数字字号"
                      includeEmpty={false}
                      value={String(tableFontSize)}
                      disabled={isBusy("tableFontSize")}
                      options={TABLE_FONT_SIZE_OPTIONS}
                      onChange={(nextVal) => {
                        const parsed = Number(nextVal);
                        if (Number.isFinite(parsed) && parsed !== tableFontSize) {
                          onTableFontSizeChange(parsed);
                        }
                      }}
                    />
                    {isBusy("tableFontSize") && (
                      <span className="param-saving-tag">保存中…</span>
                    )}
                  </div>
                  <small className="param-foot">
                    仅调整当前浏览器的票据号、子票区间、消息 ID 和金额等数字字段（当前{" "}
                    {tableFontSize}px，不影响其他用户）。
                  </small>
                </article>
              )}

              {showItem("fontOffsetPx") && (
                <article
                  className={`param-card is-compact${
                    customized.fontOffsetPx ? " is-customized" : ""
                  }`}
                >
                  <div className="param-card-title">
                    <strong>全站汉字字号</strong>
                    {customized.fontOffsetPx && <CustomBadge />}
                  </div>
                  <div className="param-select-row">
                    <FilterCombobox
                      fieldClassName="param-compact-combobox"
                      ariaLabel="全站汉字字号"
                      includeEmpty={false}
                      value={String(fontOffsetPx)}
                      disabled={isBusy("fontOffsetPx")}
                      options={FONT_OFFSET_OPTIONS}
                      onChange={(nextVal) => {
                        const parsed = Number(nextVal);
                        if (Number.isFinite(parsed) && parsed !== fontOffsetPx) {
                          onFontOffsetChange(parsed);
                        }
                      }}
                    />
                    {isBusy("fontOffsetPx") && (
                      <span className="param-saving-tag">保存中…</span>
                    )}
                  </div>
                  <small className="param-foot">
                    {fontOffsetPx === 0
                      ? "当前保持系统默认字号层级（仅当前浏览器生效）。"
                      : `当前在默认字号基础上${
                          fontOffsetPx > 0 ? "增大" : "减小"
                        } ${Math.abs(fontOffsetPx)}px（仅当前浏览器生效）。`}
                  </small>
                </article>
              )}

              {showItem("monitorIntervalSeconds") && (
                <article
                  className={`param-card is-compact${
                    customized.monitorIntervalSeconds ? " is-customized" : ""
                  }`}
                >
                  <div className="param-card-title">
                    <strong>资源监控刷新间隔</strong>
                    {customized.monitorIntervalSeconds && <CustomBadge />}
                  </div>
                  <div className="param-select-row">
                    <FilterCombobox
                      fieldClassName="param-compact-combobox"
                      ariaLabel="资源监控刷新间隔"
                      includeEmpty={false}
                      value={String(monitorIntervalSeconds)}
                      disabled={isBusy("monitorIntervalSeconds")}
                      options={MONITOR_INTERVAL_OPTIONS}
                      onChange={(nextVal) => {
                        const parsed = Number(nextVal);
                        if (
                          Number.isFinite(parsed) &&
                          parsed !== monitorIntervalSeconds
                        ) {
                          onMonitorIntervalChange(parsed);
                        }
                      }}
                    />
                    {isBusy("monitorIntervalSeconds") && (
                      <span className="param-saving-tag">保存中…</span>
                    )}
                  </div>
                  <small className="param-foot">
                    右下角系统监控轮询间隔（当前每 {monitorIntervalSeconds}{" "}
                    秒刷新一次，仅当前浏览器生效）。
                  </small>
                </article>
              )}
            </div>
          </section>
        )}
      </div>
    </section>
  );
}
