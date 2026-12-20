import { useCallback, useRef, useState } from "react";
import { loadFailure, useLoadFeedback } from "./useLoadFeedback";

/**
 * 运行期参数配置领域 Hook（入站校验、三级安全门禁、日间窗口、贸易背景校验、自动批处理）。
 */
export function useParameterConfigDomain({
  activePage,
  askConfirm,
  showNotice,
  clearNotice,
  reportLoadError,
  clearLoadError,
  onAfterMaturityPrompt,
}) {
  const [validateMessageLength, setValidateMessageLength] = useState(true);
  const [validateReportedEnterprise, setValidateReportedEnterprise] = useState(true);
  const [verifyInboundSignature, setVerifyInboundSignature] = useState(true);
  const [requireCertificateBinding, setRequireCertificateBinding] = useState(true);
  const [requireLogin, setRequireLogin] = useState(true);
  const [requirePkmRegistration, setRequirePkmRegistration] = useState(true);
  const [daytimeStart, setDaytimeStart] = useState("08:00");
  const [daytimeEnd, setDaytimeEnd] = useState("23:00");
  const [settlementCutoff, setSettlementCutoff] = useState("23:00");
  const [tradeValidationMode, setTradeValidationMode] = useState("OFF");
  const [tradeDocumentLimit, setTradeDocumentLimit] = useState(200);
  const [tradeValidationModes, setTradeValidationModes] = useState([
    "OFF",
    "BASIC",
    "STRICT",
  ]);
  const [automationSettings, setAutomationSettings] = useState({
    dayEndEnabled: true,
    maturityPromptEnabled: true,
    dayEndCron: "0 58 23 * * *",
    dayEndZone: "Asia/Shanghai",
    maturityPromptCron: "0 0 10 * * *",
    maturityPromptZone: "Asia/Shanghai",
  });
  const [savingParamKeys, setSavingParamKeys] = useState([]);
  const savingParamKeysRef = useRef(new Set());
  const paramConfigRequestId = useRef(0);

  const beginParamSave = useCallback((key) => {
    if (savingParamKeysRef.current.has(key)) return false;
    savingParamKeysRef.current.add(key);
    paramConfigRequestId.current += 1;
    setSavingParamKeys(Array.from(savingParamKeysRef.current));
    return true;
  }, []);

  const endParamSave = useCallback((key) => {
    savingParamKeysRef.current.delete(key);
    setSavingParamKeys(Array.from(savingParamKeysRef.current));
  }, []);

  const loadParameterConfigRaw = useCallback(async (signal) => {
    const requestId = ++paramConfigRequestId.current;
    const [response, tradeResponse, automationResponse] = await Promise.all([
      fetch("/api/config/inbound-validation", { signal }),
      fetch("/api/config/trade-validation", { signal }),
      fetch("/api/config/automation", { signal }),
    ]);
    if (!response.ok) {
      throw loadFailure("/api/config/inbound-validation", response.status);
    }
    if (!tradeResponse.ok) {
      throw loadFailure("/api/config/trade-validation", tradeResponse.status);
    }
    if (!automationResponse.ok) {
      throw loadFailure("/api/config/automation", automationResponse.status);
    }
    const [body, trade, automation] = await Promise.all([
      response.json(),
      tradeResponse.json(),
      automationResponse.json(),
    ]);
    if (requestId !== paramConfigRequestId.current) return;
    setValidateMessageLength(Boolean(body.validateMessageLength));
    setValidateReportedEnterprise(Boolean(body.validateReportedEnterprise));
    setVerifyInboundSignature(body.verifyInboundSignature !== false);
    setRequireCertificateBinding(Boolean(body.requireCertificateBinding));
    setRequireLogin(Boolean(body.requireLogin));
    setRequirePkmRegistration(Boolean(body.requirePkmRegistration));
    if (body.daytimeStart) setDaytimeStart(String(body.daytimeStart));
    if (body.daytimeEnd) setDaytimeEnd(String(body.daytimeEnd));
    if (body.settlementCutoff) setSettlementCutoff(String(body.settlementCutoff));
    if (trade.tradeValidationMode) {
      setTradeValidationMode(String(trade.tradeValidationMode));
    }
    if (Number.isFinite(Number(trade.tradeDocumentLimit))) {
      setTradeDocumentLimit(Number(trade.tradeDocumentLimit));
    }
    if (Array.isArray(trade.tradeValidationModes)) {
      setTradeValidationModes(trade.tradeValidationModes.map(String));
    }
    setAutomationSettings((current) => ({
      ...current,
      dayEndEnabled: Boolean(automation.dayEndEnabled),
      maturityPromptEnabled: Boolean(automation.maturityPromptEnabled),
      dayEndCron: automation.dayEndCron ?? current.dayEndCron,
      dayEndZone: automation.dayEndZone ?? current.dayEndZone,
      maturityPromptCron:
        automation.maturityPromptCron ?? current.maturityPromptCron,
      maturityPromptZone:
        automation.maturityPromptZone ?? current.maturityPromptZone,
    }));
  }, []);

  const loadParameterConfig = useLoadFeedback(
    loadParameterConfigRaw,
    "/api/config/inbound-validation",
    reportLoadError,
    clearLoadError,
  );

  const toggleBooleanParam = useCallback(
    async ({ key, url, field, setter, formatNotice }) => {
      if (!beginParamSave(key)) return;
      clearNotice();
      try {
        const response = await fetch(url, { method: "POST" });
        const body = await response.json();
        if (!response.ok) {
          throw new Error(body.message ?? "保存参数配置失败");
        }
        const nextVal = Boolean(body[field]);
        setter(nextVal);
        showNotice(formatNotice(nextVal, body));
      } catch (error) {
        showNotice(error.message);
      } finally {
        endParamSave(key);
      }
    },
    [beginParamSave, clearNotice, endParamSave, showNotice],
  );

  const toggleMessageLengthValidation = useCallback(
    () =>
      toggleBooleanParam({
        key: "validateMessageLength",
        url: `/api/config/inbound-validation?validateMessageLength=${!validateMessageLength}`,
        field: "validateMessageLength",
        setter: setValidateMessageLength,
        formatNotice: (val) => `是否校验报文长度已设置为${val ? "是" : "否"}`,
      }),
    [toggleBooleanParam, validateMessageLength],
  );

  const toggleReportedEnterpriseValidation = useCallback(
    () =>
      toggleBooleanParam({
        key: "validateReportedEnterprise",
        url: `/api/config/inbound-validation/reported-enterprise?validateReportedEnterprise=${!validateReportedEnterprise}`,
        field: "validateReportedEnterprise",
        setter: setValidateReportedEnterprise,
        formatNotice: (val) => `是否校验企业信息报备已设置为${val ? "是" : "否"}`,
      }),
    [toggleBooleanParam, validateReportedEnterprise],
  );

  const toggleVerifyInboundSignature = useCallback(
    () =>
      toggleBooleanParam({
        key: "verifyInboundSignature",
        url: `/api/config/inbound-validation/verify-signature?verifyInboundSignature=${!verifyInboundSignature}`,
        field: "verifyInboundSignature",
        setter: setVerifyInboundSignature,
        formatNotice: (val) =>
          `入站报文验签（CCM.013 / PKM.001 / PKM.003）已设置为${val ? "开启" : "关闭"}`,
      }),
    [toggleBooleanParam, verifyInboundSignature],
  );

  const toggleRequireCertificateBinding = useCallback(
    () =>
      toggleBooleanParam({
        key: "requireCertificateBinding",
        url: `/api/config/inbound-validation/require-certificate-binding?requireCertificateBinding=${!requireCertificateBinding}`,
        field: "requireCertificateBinding",
        setter: setRequireCertificateBinding,
        formatNotice: (val) => `数字证书绑定门禁已设置为${val ? "开启" : "关闭"}`,
      }),
    [toggleBooleanParam, requireCertificateBinding],
  );

  const toggleRequireLogin = useCallback(
    () =>
      toggleBooleanParam({
        key: "requireLogin",
        url: `/api/config/inbound-validation/require-login?requireLogin=${!requireLogin}`,
        field: "requireLogin",
        setter: setRequireLogin,
        formatNotice: (val) => `渠道登录门禁已设置为${val ? "开启" : "关闭"}`,
      }),
    [toggleBooleanParam, requireLogin],
  );

  const toggleRequirePkmRegistration = useCallback(
    () =>
      toggleBooleanParam({
        key: "requirePkmRegistration",
        url: `/api/config/inbound-validation/require-pkm-registration?requirePkmRegistration=${!requirePkmRegistration}`,
        field: "requirePkmRegistration",
        setter: setRequirePkmRegistration,
        formatNotice: (val) => `PKM 公钥登记门禁已设置为${val ? "开启" : "关闭"}`,
      }),
    [toggleBooleanParam, requirePkmRegistration],
  );

  const updateBusinessWindow = useCallback(
    async (next) => {
      const start = next?.daytimeStart ?? daytimeStart;
      const end = next?.daytimeEnd ?? daytimeEnd;
      const cutoff = next?.settlementCutoff ?? settlementCutoff;
      if (!start || !end || !cutoff) return false;
      if (!beginParamSave("businessWindow")) return false;
      clearNotice();
      try {
        const params = new URLSearchParams({
          daytimeStart: start,
          daytimeEnd: end,
          settlementCutoff: cutoff,
        });
        const response = await fetch(
          `/api/config/inbound-validation/business-window?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) {
          throw new Error(body.message ?? "保存报文发起时间窗口失败");
        }
        setDaytimeStart(String(body.daytimeStart));
        setDaytimeEnd(String(body.daytimeEnd));
        setSettlementCutoff(String(body.settlementCutoff));
        showNotice(
          `报文发起时间窗口已保存：日间 ${body.daytimeStart}-${body.daytimeEnd}，结算截止 ${body.settlementCutoff}`,
        );
        return true;
      } catch (error) {
        showNotice(error.message);
        return false;
      } finally {
        endParamSave("businessWindow");
      }
    },
    [
      beginParamSave,
      clearNotice,
      daytimeEnd,
      daytimeStart,
      endParamSave,
      settlementCutoff,
      showNotice,
    ],
  );

  const updateTradeValidation = useCallback(
    async (next) => {
      const mode = next?.tradeValidationMode ?? tradeValidationMode;
      const limit = next?.tradeDocumentLimit ?? tradeDocumentLimit;
      if (!beginParamSave("tradeValidation")) return false;
      clearNotice();
      try {
        const params = new URLSearchParams({
          tradeValidationMode: mode,
          tradeDocumentLimit: String(limit),
        });
        const response = await fetch(
          `/api/config/trade-validation?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) {
          throw new Error(body.message ?? "保存贸易背景校验参数失败");
        }
        setTradeValidationMode(String(body.tradeValidationMode));
        setTradeDocumentLimit(Number(body.tradeDocumentLimit));
        showNotice(
          `贸易背景校验已设置为 ${body.tradeValidationMode}，跟单信息上限 ${body.tradeDocumentLimit}`,
        );
        return true;
      } catch (error) {
        showNotice(error.message);
        return false;
      } finally {
        endParamSave("tradeValidation");
      }
    },
    [
      beginParamSave,
      clearNotice,
      endParamSave,
      showNotice,
      tradeDocumentLimit,
      tradeValidationMode,
    ],
  );

  const toggleDayEndAutomation = useCallback(async () => {
    if (!beginParamSave("dayEndEnabled")) return;
    clearNotice();
    try {
      const enabled = !automationSettings.dayEndEnabled;
      const response = await fetch(
        `/api/config/automation/day-end?enabled=${enabled}`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "保存日终自动任务参数失败");
      }
      setAutomationSettings((current) => ({
        ...current,
        dayEndEnabled: Boolean(body.dayEndEnabled),
        dayEndCron: body.dayEndCron ?? current.dayEndCron,
        dayEndZone: body.dayEndZone ?? current.dayEndZone,
      }));
      showNotice(`日终自动批处理已${body.dayEndEnabled ? "开启" : "关闭"}`);
    } catch (error) {
      showNotice(error.message);
    } finally {
      endParamSave("dayEndEnabled");
    }
  }, [
    automationSettings.dayEndEnabled,
    beginParamSave,
    clearNotice,
    endParamSave,
    showNotice,
  ]);

  const toggleMaturityPromptAutomation = useCallback(async () => {
    if (!beginParamSave("maturityPromptEnabled")) return;
    clearNotice();
    try {
      const enabled = !automationSettings.maturityPromptEnabled;
      const response = await fetch(
        `/api/config/automation/maturity-prompt?enabled=${enabled}`,
        { method: "POST" },
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "保存到期提示付款参数失败");
      }
      setAutomationSettings((current) => ({
        ...current,
        maturityPromptEnabled: Boolean(body.maturityPromptEnabled),
        maturityPromptCron:
          body.maturityPromptCron ?? current.maturityPromptCron,
        maturityPromptZone:
          body.maturityPromptZone ?? current.maturityPromptZone,
      }));
      showNotice(
        `到期自动提示付款已${body.maturityPromptEnabled ? "开启" : "关闭"}`,
      );
    } catch (error) {
      showNotice(error.message);
    } finally {
      endParamSave("maturityPromptEnabled");
    }
  }, [
    automationSettings.maturityPromptEnabled,
    beginParamSave,
    clearNotice,
    endParamSave,
    showNotice,
  ]);

  const runMaturityPromptNow = useCallback(async () => {
    if (savingParamKeysRef.current.has("runMaturityPrompt")) return;
    const confirmed = await askConfirm({
      title: "立即执行到期提示付款",
      message:
        "将立即对当前业务日已到期且符合条件的票据发起自动提示付款，并向承兑行下发通知。确认继续？",
      confirmLabel: "确认执行",
    });
    if (!confirmed || !beginParamSave("runMaturityPrompt")) return;
    clearNotice();
    try {
      const response = await fetch("/api/day-end/maturity-prompt/run", {
        method: "POST",
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "执行到期提示付款失败");
      }
      showNotice(
        `到期提示付款已执行：候选 ${body.candidates ?? 0} 张，处理 ${
          body.processed ?? 0
        } 张，失败 ${body.failed ?? 0} 张`,
      );
      if (activePage === "day-end") {
        await onAfterMaturityPrompt?.();
      }
    } catch (error) {
      showNotice(error.message);
    } finally {
      endParamSave("runMaturityPrompt");
    }
  }, [
    activePage,
    askConfirm,
    beginParamSave,
    clearNotice,
    endParamSave,
    onAfterMaturityPrompt,
    showNotice,
  ]);

  return {
    validateMessageLength,
    validateReportedEnterprise,
    verifyInboundSignature,
    requireCertificateBinding,
    requireLogin,
    requirePkmRegistration,
    daytimeStart,
    daytimeEnd,
    settlementCutoff,
    tradeValidationMode,
    tradeDocumentLimit,
    tradeValidationModes,
    automationSettings,
    savingParamKeys,
    loadParameterConfig,
    toggleMessageLengthValidation,
    toggleReportedEnterpriseValidation,
    toggleVerifyInboundSignature,
    toggleRequireCertificateBinding,
    toggleRequireLogin,
    toggleRequirePkmRegistration,
    updateBusinessWindow,
    updateTradeValidation,
    toggleDayEndAutomation,
    toggleMaturityPromptAutomation,
    runMaturityPromptNow,
  };
}
