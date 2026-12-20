import { useEffect, useMemo, useState } from "react";
import { createPortal } from "react-dom";
import { DatePicker } from "../../components/DatePicker";
import { FilterCombobox } from "../../components/FilterCombobox";
import {
  ACCT_OPER_OPTIONS,
  ACCT_TYPE_OPTIONAL_OPTIONS,
  ACCT_TYPE_OPTIONS,
  ATT_TYPE_OPTIONS,
  CORP_SCALE_OPTIONS,
  CORP_TYPE_OPTIONS,
  DOC_TYPE_OPTIONS,
  INDUSTRY_OPTIONS,
  MEM007_CHG_OPTIONS,
  MEM007_SUB_CHG_OPTIONS,
  MEM007_SUB_OPER_OPTIONS,
  YON_OPTIONAL_OPTIONS,
  buildMem007Payload,
  emptyAccount,
  emptyCorpAttr,
  emptyCorpProp,
  emptyCorpRating,
  emptyLegalRep,
  emptyMem006Fields,
  extractPresetEnterpriseState,
  isBranchActive,
  isChannelActive,
  isMem007Channel,
  isSupplyChainType,
  isValidMem006Email,
  isValidMem006Fax,
  validateMem006Form,
  validateMem007Form,
} from "../../utils/memUplinkValidation";

/**
 * 业务主体上行报文（MEM.006.001 / MEM.007.001）可视化发起弹窗。
 *
 * <p>走统一入站流水线（含 191 字节头、XML 声明、up XSD 校验、三级安全门禁及 CIM.001.002 确认回执）。
 */
export function MemUplinkDialog({
  mode,
  businessDate,
  systemStatus = "SS00",
  onClose,
  onSuccess,
  onOpenMessage,
}) {
  const [contextLoading, setContextLoading] = useState(false);
  const [channels, setChannels] = useState([]);
  const [branches, setBranches] = useState([]);
  const [enterprises, setEnterprises] = useState([]);
  const [settlementAccounts, setSettlementAccounts] = useState([]);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");
  const [result, setResult] = useState(null);

  // MEM006 表单状态
  const [m6BranchKey, setM6BranchKey] = useState("");
  const [m6Fields, setM6Fields] = useState(emptyMem006Fields);
  const [m6PrefillHint, setM6PrefillHint] = useState("");

  // MEM007 表单状态
  const [m7ChannelCode, setM7ChannelCode] = useState("");
  const [m7ChangeCategory, setM7ChangeCategory] = useState("CC00");
  const [m7SubChangeCategory, setM7SubChangeCategory] = useState("SC01");
  const [m7SubOperType, setM7SubOperType] = useState("OT02");
  const [m7ApplyDate, setM7ApplyDate] = useState(businessDate || "");
  const [m7Note, setM7Note] = useState("");
  const [m7PresetEnterpriseId, setM7PresetEnterpriseId] = useState("");
  const [m7Corp, setM7Corp] = useState(emptyCorpAttr);
  const [m7Prop, setM7Prop] = useState(emptyCorpProp);
  const [m7Rating, setM7Rating] = useState(emptyCorpRating);
  const [m7AcctOperTp, setM7AcctOperTp] = useState("OT01");
  const [m7Accounts, setM7Accounts] = useState([emptyAccount("", false, true)]);
  const [m7LegalRep, setM7LegalRep] = useState(emptyLegalRep);
  const [m7Attachments, setM7Attachments] = useState([]);

  const refreshEntitiesSnapshot = async () => {
    try {
      const res = await fetch("/api/business-entities");
      if (!res.ok) return;
      const body = await res.json().catch(() => ({}));
      setChannels(Array.isArray(body?.channels) ? body.channels : []);
      setBranches(Array.isArray(body?.branches) ? body.branches : []);
      setEnterprises(Array.isArray(body?.enterprises) ? body.enterprises : []);
      setSettlementAccounts(
        Array.isArray(body?.settlementAccounts) ? body.settlementAccounts : [],
      );
    } catch {
      // 忽略静默快照刷新失败
    }
  };

  useEffect(() => {
    if (!mode) return undefined;
    let cancelled = false;
    setError("");
    setResult(null);
    setM6PrefillHint("");
    setContextLoading(true);
    setM7ApplyDate(businessDate || "");
    fetch("/api/business-entities")
      .then((res) =>
        res.ok ? res.json() : Promise.reject(new Error(`加载主数据失败：HTTP ${res.status}`)),
      )
      .then((body) => {
        if (cancelled) return;
        const nextChannels = Array.isArray(body?.channels) ? body.channels : [];
        const nextBranches = Array.isArray(body?.branches) ? body.branches : [];
        const nextEnterprises = Array.isArray(body?.enterprises) ? body.enterprises : [];
        const nextAccounts = Array.isArray(body?.settlementAccounts) ? body.settlementAccounts : [];
        setChannels(nextChannels);
        setBranches(nextBranches);
        setEnterprises(nextEnterprises);
        setSettlementAccounts(nextAccounts);

        const activeChannelSet = new Set(
          nextChannels.filter(isChannelActive).map((c) => c.channelCode),
        );
        const eligibleBranches = nextBranches.filter(
          (b) =>
            b.businessChannelCode !== "000000" &&
            isBranchActive(b) &&
            activeChannelSet.has(b.businessChannelCode),
        );
        const preferredBranch =
          eligibleBranches.find((b) => b.businessChannelCode === "100596") ??
          eligibleBranches[0] ??
          null;
        if (preferredBranch) {
          setM6BranchKey(
            `${preferredBranch.businessChannelCode}:${preferredBranch.participantCode}`,
          );
        } else {
          setM6BranchKey("");
        }
        setM6Fields(emptyMem006Fields());

        const eligibleM7Channels = nextChannels.filter(isMem007Channel);
        const defaultM7Channel =
          eligibleM7Channels.find((c) => c.channelCode === "100596") ??
          eligibleM7Channels[0] ??
          null;
        const chCode = defaultM7Channel?.channelCode ?? "";
        const isSc = isSupplyChainType(defaultM7Channel?.channelType);
        setM7ChannelCode(chCode);
        setM7ChangeCategory("CC00");
        setM7SubChangeCategory("SC01");
        setM7SubOperType("OT02");
        setM7Note("");
        setM7PresetEnterpriseId("");
        setM7Corp(emptyCorpAttr());
        setM7Prop(emptyCorpProp());
        setM7Rating(emptyCorpRating());
        setM7AcctOperTp("OT01");
        const defaultBankCode = isSc
          ? ""
          : nextBranches.find(
              (b) =>
                b.businessChannelCode === chCode &&
                isBranchActive(b) &&
                b.systemBankCode,
            )?.systemBankCode ||
            defaultM7Channel?.clearingBankCode ||
            "";
        setM7Accounts([emptyAccount(defaultBankCode, isSc, true)]);
        setM7LegalRep(emptyLegalRep());
        setM7Attachments([]);
      })
      .catch((err) => {
        if (!cancelled) setError(err.message);
      })
      .finally(() => {
        if (!cancelled) setContextLoading(false);
      });
    return () => {
      cancelled = true;
    };
    // 仅在切换/打开弹窗 mode 时重置，避免后台轮询切日时静默清空用户正在编辑的表单
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mode]);

  useEffect(() => {
    if (!mode) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        if (
          document.querySelector(
            '[data-popup-layer="true"], .dp-popover, [role="listbox"]',
          )
        ) {
          return;
        }
        event.preventDefault();
        event.stopPropagation();
        if (!submitting) onClose();
      }
    };
    document.addEventListener("keydown", handleKeyDown, true);
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", handleKeyDown, true);
      document.body.style.overflow = previousOverflow;
    };
  }, [mode, submitting, onClose]);

  const activeChannelMap = useMemo(
    () => new Map(channels.map((c) => [c.channelCode, c])),
    [channels],
  );

  const m6EligibleBranches = useMemo(
    () =>
      branches.filter((b) => {
        if (b.businessChannelCode === "000000" || !isBranchActive(b)) return false;
        const ch = activeChannelMap.get(b.businessChannelCode);
        return Boolean(ch && isChannelActive(ch));
      }),
    [branches, activeChannelMap],
  );

  const m6SelectedBranch = useMemo(
    () =>
      m6EligibleBranches.find(
        (b) => `${b.businessChannelCode}:${b.participantCode}` === m6BranchKey,
      ) ?? null,
    [m6EligibleBranches, m6BranchKey],
  );

  const m7EligibleChannels = useMemo(
    () => channels.filter(isMem007Channel),
    [channels],
  );

  const m7SelectedChannel = activeChannelMap.get(m7ChannelCode) ?? null;
  const m7IsSupplyChain = isSupplyChainType(m7SelectedChannel?.channelType);

  const m7ChannelBankOptions = useMemo(() => {
    if (!m7ChannelCode || m7IsSupplyChain) return [];
    const seen = new Map();
    for (const b of branches) {
      if (
        b.businessChannelCode === m7ChannelCode &&
        isBranchActive(b) &&
        b.systemBankCode &&
        /^[0-9]{12}$/.test(b.systemBankCode)
      ) {
        if (!seen.has(b.systemBankCode)) {
          seen.set(b.systemBankCode, {
            value: b.systemBankCode,
            primary: `${b.systemBankCode} · ${b.fullNameZh || b.shortNameZh || b.participantCode}`,
            secondary: `机构号 ${b.participantCode}`,
          });
        }
      }
    }
    return Array.from(seen.values());
  }, [branches, m7ChannelCode, m7IsSupplyChain]);

  const m7AllowedBankCodes = useMemo(
    () => m7ChannelBankOptions.map((o) => o.value),
    [m7ChannelBankOptions],
  );

  const m7DefaultBankCode = useMemo(() => {
    if (!m7ChannelCode || m7IsSupplyChain) return "";
    return m7AllowedBankCodes[0] || m7SelectedChannel?.clearingBankCode || "";
  }, [m7ChannelCode, m7IsSupplyChain, m7AllowedBankCodes, m7SelectedChannel]);

  const m7AllChannelEnterprises = useMemo(
    () => enterprises.filter((e) => e.businessChannelCode === m7ChannelCode),
    [enterprises, m7ChannelCode],
  );

  const m7ChannelEnterprises = useMemo(
    () => m7AllChannelEnterprises.filter((e) => e.customerStatus === "ACTIVE"),
    [m7AllChannelEnterprises],
  );

  const m7ChannelActiveAccountsByEnterpriseId = useMemo(() => {
    const map = new Map();
    for (const a of settlementAccounts) {
      if (a.businessChannelCode !== m7ChannelCode || a.accountStatus !== "ACTIVE") {
        continue;
      }
      const list = map.get(a.enterpriseId) ?? [];
      list.push(a);
      map.set(a.enterpriseId, list);
    }
    return map;
  }, [settlementAccounts, m7ChannelCode]);

  const m7MatchedEnterprise = useMemo(() => {
    const soc = String(m7Corp.socCode ?? "").trim();
    if (!soc) return null;
    return m7AllChannelEnterprises.find((e) => e.socCode === soc) ?? null;
  }, [m7AllChannelEnterprises, m7Corp.socCode]);

  if (!mode) return null;

  const isMem006 = mode === "mem006";
  const isAdd = m7ChangeCategory === "CC00";
  const isMaintain = m7ChangeCategory === "CC01";
  const isCancel = m7ChangeCategory === "CC02";
  const isSubModify = isMaintain && m7SubOperType === "OT02";
  const isAcctDelete = isMaintain && m7SubChangeCategory === "SC04" && m7AcctOperTp === "OT03";
  const isAcctModify = isMaintain && m7SubChangeCategory === "SC04" && m7AcctOperTp === "OT02";
  const subAllowsDelete =
    m7SubChangeCategory !== "SC01" && m7SubChangeCategory !== "SC06";

  const showFullCorpAttr = isAdd || (isSubModify && m7SubChangeCategory === "SC01");
  const showCorpProp = isAdd || (isSubModify && m7SubChangeCategory === "SC02");
  const showCorpRating = isAdd || (isSubModify && m7SubChangeCategory === "SC03");
  const showAccounts = isAdd || (isSubModify && m7SubChangeCategory === "SC04");
  const showLegalRep = isAdd || (isSubModify && m7SubChangeCategory === "SC05");
  const showAttachments = isAdd || (isSubModify && m7SubChangeCategory === "SC06");

  // 与 SystemDialog 保持一致：动态连续编号、首个分区蓝底编号、相邻分区白/浅蓝交替底色。
  let sectionSeq = 0;
  const nextSection = () => {
    const idx = sectionSeq++;
    return {
      num: idx + 1,
      sectionClass: `form-section${idx % 2 === 1 ? " is-white" : ""}`,
      numClass: `form-section-num${idx === 0 ? " is-primary" : ""}`,
    };
  };
  const m6Sec1 = isMem006 ? nextSection() : null;
  const m6Sec2 = isMem006 ? nextSection() : null;
  const m7Sec1 = !isMem006 ? nextSection() : null;
  const m7Sec2 = !isMem006 ? nextSection() : null;
  const m7SecAccounts = !isMem006 && showAccounts ? nextSection() : null;
  const m7SecProp = !isMem006 && showCorpProp ? nextSection() : null;
  const m7SecRating = !isMem006 && showCorpRating ? nextSection() : null;
  const m7SecLegalRep = !isMem006 && showLegalRep ? nextSection() : null;
  const m7SecAttachments = !isMem006 && showAttachments ? nextSection() : null;

  const resetM7EnterpriseData = (bankCode, isSc, defaultBackup = true, acctType = "AT01") => {
    setM7PresetEnterpriseId("");
    setM7Corp(emptyCorpAttr());
    setM7Prop(emptyCorpProp());
    setM7Rating(emptyCorpRating());
    setM7LegalRep(emptyLegalRep());
    setM7Attachments([]);
    setM7Accounts([emptyAccount(bankCode, isSc, defaultBackup, acctType)]);
  };

  const handleM7ChannelChange = (nextCode) => {
    setM7ChannelCode(nextCode);
    const ch = activeChannelMap.get(nextCode);
    const sc = isSupplyChainType(ch?.channelType);
    const bankCode = sc
      ? ""
      : branches.find(
          (b) =>
            b.businessChannelCode === nextCode &&
            isBranchActive(b) &&
            b.systemBankCode,
        )?.systemBankCode ||
        ch?.clearingBankCode ||
        "";
    const defaultBackup = m7ChangeCategory === "CC00";
    const acctType =
      m7ChangeCategory === "CC01" && m7AcctOperTp === "OT03" ? "" : "AT01";
    resetM7EnterpriseData(bankCode, sc, defaultBackup, acctType);
  };

  const handleM7ChangeCategoryChange = (value) => {
    setM7ChangeCategory(value);
    if (value === "CC00") {
      setM7AcctOperTp("OT01");
      resetM7EnterpriseData(m7DefaultBankCode, m7IsSupplyChain, true, "AT01");
    }
  };

  const loadExistingAccountsForEnterprise = (nextOper) => {
    const targetEnt =
      m7MatchedEnterprise ??
      (m7PresetEnterpriseId
        ? m7ChannelEnterprises.find((e) => String(e.id) === m7PresetEnterpriseId)
        : null);
    if (!targetEnt) return null;
    const preset = extractPresetEnterpriseState(
      targetEnt,
      settlementAccounts,
      m7ChannelCode,
      m7IsSupplyChain,
      nextOper,
    );
    return preset && preset.accounts.length > 0 ? preset.accounts : null;
  };

  const handleM7AcctOperChange = (nextOper) => {
    setM7AcctOperTp(nextOper);
    if (nextOper === "OT03") {
      const existing = loadExistingAccountsForEnterprise("OT03");
      if (existing) {
        setM7Accounts(existing);
      } else {
        setM7Accounts((prev) => prev.map((row) => ({ ...row, acctType: "" })));
      }
      return;
    }
    if (nextOper === "OT01") {
      const hasExistingBackup = Boolean(
        m7MatchedEnterprise &&
          (m7ChannelActiveAccountsByEnterpriseId.get(m7MatchedEnterprise.id) ?? []).some(
            (a) => a.backupClearingFlag === "1",
          ),
      );
      setM7Accounts([
        emptyAccount(m7DefaultBankCode, m7IsSupplyChain, !hasExistingBackup, "AT01"),
      ]);
      return;
    }
    // OT02 修改结算账户：若已选中企业且当前列表为空白占位行，自动带出该企业已有有效结算账户
    const existing = loadExistingAccountsForEnterprise("OT02");
    if (existing) {
      setM7Accounts(existing);
      return;
    }
    setM7Accounts((prev) =>
      prev.map((row) => ({ ...row, acctType: row.acctType || "AT01" })),
    );
  };

  const handleM7PresetEnterprise = (enterpriseIdStr) => {
    setM7PresetEnterpriseId(enterpriseIdStr);
    if (!enterpriseIdStr) return;
    const ent = m7ChannelEnterprises.find((e) => String(e.id) === enterpriseIdStr);
    const preset = extractPresetEnterpriseState(
      ent,
      settlementAccounts,
      m7ChannelCode,
      m7IsSupplyChain,
      isMaintain ? m7AcctOperTp : "OT01",
    );
    if (!preset) return;
    setM7Corp(preset.corp);
    setM7Prop(preset.prop);
    setM7Rating(preset.rating);
    setM7LegalRep(preset.legalRep);
    if (preset.accounts.length > 0 && !(isMaintain && m7AcctOperTp === "OT01")) {
      setM7Accounts(preset.accounts);
    } else if (isMaintain && m7AcctOperTp === "OT01") {
      const hasExistingBackup = preset.accounts.some((a) => a.autoClsFlag === "1");
      setM7Accounts([
        emptyAccount(m7DefaultBankCode, m7IsSupplyChain, !hasExistingBackup, "AT01"),
      ]);
    }
  };

  const prefillCurrentBranch = () => {
    if (!m6SelectedBranch) return;
    const rawFax = String(m6SelectedBranch.fax ?? "").trim();
    const rawEmail = String(m6SelectedBranch.email ?? "").trim();
    const skippedNotes = [];
    const safeFax = rawFax && isValidMem006Fax(rawFax) ? rawFax : "";
    if (rawFax && !safeFax) {
      skippedNotes.push(`传真「${rawFax}」不符合 up/MEM.006 固话格式已自动留空`);
    }
    const safeEmail = rawEmail && isValidMem006Email(rawEmail) ? rawEmail : "";
    if (rawEmail && !safeEmail) {
      skippedNotes.push(`邮箱「${rawEmail}」不符合 up/MEM.006 格式已自动留空`);
    }
    setM6PrefillHint(skippedNotes.length > 0 ? `已带入当前主数据（${skippedNotes.join("；")}）` : "");
    setM6Fields({
      legalRepresentative: m6SelectedBranch.legalRepresentative ?? "",
      registeredCapital:
        m6SelectedBranch.registeredCapital === null ||
        m6SelectedBranch.registeredCapital === undefined
          ? ""
          : String(m6SelectedBranch.registeredCapital),
      address: m6SelectedBranch.address ?? "",
      contactName: m6SelectedBranch.contactName ?? "",
      contactPhone: m6SelectedBranch.contactPhone ?? "",
      fax: safeFax,
      postCode: m6SelectedBranch.postCode ?? "",
      email: safeEmail,
      note: m6SelectedBranch.note ?? "",
      leiCode: m6SelectedBranch.leiCode ?? "",
    });
  };

  const submitBlockedMessage = (() => {
    if (contextLoading) return "正在加载渠道与机构主数据…";
    if (isMem006) {
      return validateMem006Form({
        selectedBranch: m6SelectedBranch,
        fields: m6Fields,
        systemStatus,
      });
    }
    return validateMem007Form({
      channelCode: m7ChannelCode,
      isSupplyChain: m7IsSupplyChain,
      allowedBankCodes: m7AllowedBankCodes,
      changeCategory: m7ChangeCategory,
      subChangeCategory: m7SubChangeCategory,
      subOperType: m7SubOperType,
      applyDate: m7ApplyDate,
      note: m7Note,
      corp: m7Corp,
      prop: m7Prop,
      rating: m7Rating,
      acctOperTp: m7AcctOperTp,
      accounts: m7Accounts,
      legalRep: m7LegalRep,
      attachments: m7Attachments,
      channelEnterprises: m7AllChannelEnterprises,
      channelActiveAccountsByEnterpriseId: m7ChannelActiveAccountsByEnterpriseId,
    });
  })();

  const handleSubmit = async (event) => {
    event.preventDefault();
    if (submitting || submitBlockedMessage) return;
    setSubmitting(true);
    setError("");
    setResult(null);
    try {
      const endpoint = isMem006
        ? "/api/business-entities/uplink/mem006"
        : "/api/business-entities/uplink/mem007";
      const payload = isMem006
        ? {
            channelCode: m6SelectedBranch.businessChannelCode,
            participantCode: m6SelectedBranch.participantCode,
            ...m6Fields,
          }
        : buildMem007Payload({
            channelCode: m7ChannelCode,
            isSupplyChain: m7IsSupplyChain,
            applyDate: m7ApplyDate,
            changeCategory: m7ChangeCategory,
            subChangeCategory: m7SubChangeCategory,
            subOperType: m7SubOperType,
            note: m7Note,
            corp: m7Corp,
            prop: m7Prop,
            rating: m7Rating,
            acctOperTp: m7AcctOperTp,
            accounts: m7Accounts,
            legalRep: m7LegalRep,
            attachments: m7Attachments,
          });
      const response = await fetch(endpoint, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      const body = await response.json().catch(() => ({}));
      if (!response.ok) {
        throw new Error(body.message ?? `提交失败：HTTP ${response.status}`);
      }
      setResult(body);
      if (body.status === "COMPLETED") {
        await refreshEntitiesSnapshot();
        if (onSuccess) {
          await onSuccess(body);
        }
      }
    } catch (err) {
      setError(err.message);
    } finally {
      setSubmitting(false);
    }
  };

  return createPortal(
    <div
      className="dialog-layer"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !submitting) onClose();
      }}
    >
      <div
        className="dialog-card form-dialog-card is-wide"
        role="dialog"
        aria-modal="true"
        aria-labelledby="mem-uplink-dialog-title"
      >
        <div className="form-dialog-header">
          <div className="form-dialog-header-main">
            <span className="form-dialog-eyebrow">
              {isMem006
                ? "MEM.006.001 · 渠道上行申请（up XSD → CIM.001 + MEM.005/002）"
                : "MEM.007.001 · 渠道上行申请（up XSD → CIM.001.002）"}
            </span>
            <h2 id="mem-uplink-dialog-title">
              {isMem006
                ? "上送 MEM006 机构参与者信息维护申请"
                : "上送 MEM007 企业参与者信息维护申请"}
            </h2>
            <p>
              {isMem006
                ? "模拟业务办理渠道上送机构参与者局部变更申请（仅填写需要变更的字段，留空字段不下发且保持不变）。"
                : "模拟银行/非银/供应链平台渠道上送企业新增（CC00）、分项维护（CC01：SC01–SC06）或注销（CC02）申请。"}
            </p>
          </div>
          <button
            type="button"
            className="ghost form-dialog-close"
            disabled={submitting}
            onClick={onClose}
          >
            关闭
          </button>
        </div>

        <form className="form-dialog-form" onSubmit={handleSubmit}>
          <div className="form-dialog-body">
            {error && <p className="public-control-error">{error}</p>}
            {result && (
              <div
                className={`${
                  result.status === "COMPLETED"
                    ? "public-control-notice"
                    : "public-control-error"
                } channel-notification-result`}
                role={result.status === "COMPLETED" ? "status" : "alert"}
              >
                <div>
                  <strong>
                    {result.status === "COMPLETED"
                      ? `${result.messageCode} 入站处理成功`
                      : `${result.messageCode} 入站被拒绝（${result.status}）`}
                  </strong>
                  <span>
                    {result.confirmationProcessCode
                      ? `CIM.001.002：${result.confirmationProcessCode} · ${result.confirmationProcessMessage || result.resultMessage}`
                      : result.resultMessage}
                  </span>
                  {result.allocatedBillAccountNo && (
                    <span className="mono">
                      供应链自动分配票据账户（Note1）：{result.allocatedBillAccountNo}
                    </span>
                  )}
                </div>
                <div className="operation-group compact-actions">
                  {result.messageInstanceId && onOpenMessage && (
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => {
                        onClose();
                        onOpenMessage(result.messageInstanceId);
                      }}
                    >
                      查看上行 {isMem006 ? "MEM006" : "MEM007"}
                    </button>
                  )}
                  {result.confirmationMessageInstanceId && onOpenMessage && (
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => {
                        onClose();
                        onOpenMessage(result.confirmationMessageInstanceId);
                      }}
                    >
                      查看 CIM001 确认
                    </button>
                  )}
                </div>
              </div>
            )}

            <div className="form-info-banner">
              <span>
                {isMem006
                  ? "按《业务主体分册》2.6.4：只需填写需要变更字段的内容，无需变更的字段留空；《附录1》规定 MEM.006.001 仅可在营业阶段（SS00）及日间营业窗口内发起。"
                  : "按 CPES V1.4 口径随企业维护类型与子类自动显隐节点；走统一入站流水线校验并生成 CIM.001.002 确认回执（供应链渠道新增将通过 Note1 返回分配的票据账户）。"}
              </span>
            </div>

            {isMem006 && m6PrefillHint && (
              <div className="form-info-banner" role="status">
                <span>{m6PrefillHint}</span>
              </div>
            )}

            {isMem006 ? (
              <>
                <section className={m6Sec1.sectionClass}>
                  <div className="form-section-head">
                    <div className="form-section-heading">
                      <span className={m6Sec1.numClass}>{m6Sec1.num}</span>
                      <span className="form-section-title">维护目标机构（Brinfo）</span>
                    </div>
                    {m6SelectedBranch && (
                      <div className="operation-group compact-actions">
                        <button
                          type="button"
                          className="ghost mem-uplink-inline-btn"
                          onClick={prefillCurrentBranch}
                          title="参考带入当前库中全部字段，建议仅保留需变更项并清空其余字段"
                        >
                          参考带入当前值
                        </button>
                        <button
                          type="button"
                          className="ghost mem-uplink-inline-btn"
                          onClick={() => setM6Fields(emptyMem006Fields())}
                        >
                          清空变更项
                        </button>
                      </div>
                    )}
                  </div>
                  <div className="form-section-grid cols-1">
                    <FilterCombobox
                      id="mem006-branch"
                      label="维护机构参与者（MbrId / MainBrId） *"
                      variant="dialog"
                      fieldClassName="dialog-field filter-combobox-field"
                      includeEmpty={false}
                      value={m6BranchKey}
                      onChange={(value) => {
                        setM6BranchKey(value);
                        setM6Fields(emptyMem006Fields());
                      }}
                      options={m6EligibleBranches.map((b) => ({
                        value: `${b.businessChannelCode}:${b.participantCode}`,
                        primary: `${b.businessChannelCode} / ${b.participantCode} · ${b.fullNameZh || b.shortNameZh || ""}`,
                        secondary: `联系人：${b.contactName || "-"} · 电话：${b.contactPhone || "-"}`,
                      }))}
                      hint="仅列出有效渠道下的有效（ST01）机构参与者；切换机构将自动清空下方已填变更字段。"
                    />
                  </div>
                </section>

                <section className={m6Sec2.sectionClass}>
                  <div className="form-section-head">
                    <div className="form-section-heading">
                      <span className={m6Sec2.numClass}>{m6Sec2.num}</span>
                      <span className="form-section-title">
                        局部变更字段（InfElmt + ExtInfs/LEIcode，至少填 1 项）
                      </span>
                    </div>
                  </div>
                  <div className="form-section-grid cols-2">
                    <label className="dialog-field">
                      <span>法定代表人（CorpRep）</span>
                      <input
                        value={m6Fields.legalRepresentative}
                        placeholder={m6SelectedBranch?.legalRepresentative || "留空不变更，最多 60 字"}
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, legalRepresentative: e.target.value }))
                        }
                      />
                    </label>
                    <label className="dialog-field">
                      <span>注册资本（亿元 · RegCap）</span>
                      <input
                        value={m6Fields.registeredCapital}
                        placeholder="如 100.00（最多 13 位整数 + 2 位小数）"
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, registeredCapital: e.target.value }))
                        }
                      />
                    </label>
                    <label className="dialog-field">
                      <span>联系人（Attn）</span>
                      <input
                        value={m6Fields.contactName}
                        placeholder={m6SelectedBranch?.contactName || "最多 20 字"}
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, contactName: e.target.value }))
                        }
                      />
                    </label>
                    <label className="dialog-field">
                      <span>联系电话（Tel）</span>
                      <input
                        value={m6Fields.contactPhone}
                        placeholder={m6SelectedBranch?.contactPhone || "数字或短横线，如 021-88880000"}
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, contactPhone: e.target.value }))
                        }
                      />
                    </label>
                    <label className="dialog-field">
                      <span>传真（FxCd）</span>
                      <input
                        value={m6Fields.fax}
                        placeholder={m6SelectedBranch?.fax || "如 021-88880001"}
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, fax: e.target.value }))
                        }
                      />
                      <small className="dialog-field-hint">
                        up XSD 要求固话格式，如 021-88880001（主号首数字 2–9，最长 20 位）。
                      </small>
                    </label>
                    <label className="dialog-field">
                      <span>邮编（ZpCd）</span>
                      <input
                        value={m6Fields.postCode}
                        placeholder={m6SelectedBranch?.postCode || "6 位数字，如 200120"}
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, postCode: e.target.value }))
                        }
                      />
                    </label>
                    <label className="dialog-field">
                      <span>联系邮箱（Email）</span>
                      <input
                        value={m6Fields.email}
                        placeholder="如 ops@bank.com（用户名不含点、域名单点）"
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, email: e.target.value }))
                        }
                      />
                      <small className="dialog-field-hint">
                        up XSD 要求 [a-zA-Z0-9_-]+@[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+，最长 75 位。
                      </small>
                    </label>
                    <label className="dialog-field">
                      <span>LEI 编码（ExtInfs/LEIcode）</span>
                      <input
                        value={m6Fields.leiCode}
                        placeholder={m6SelectedBranch?.leiCode || "20 位字母数字"}
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, leiCode: e.target.value }))
                        }
                      />
                    </label>
                    <label className="dialog-field is-span-full">
                      <span>机构地址（Addr）</span>
                      <input
                        value={m6Fields.address}
                        placeholder={m6SelectedBranch?.address || "最多 60 字"}
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, address: e.target.value }))
                        }
                      />
                    </label>
                    <label className="dialog-field is-span-full">
                      <span>备注（Note）</span>
                      <input
                        value={m6Fields.note}
                        placeholder="最多 150 字"
                        onChange={(e) =>
                          setM6Fields((prev) => ({ ...prev, note: e.target.value }))
                        }
                      />
                    </label>
                  </div>
                </section>
              </>
            ) : (
              <>
                <section className={m7Sec1.sectionClass}>
                  <div className="form-section-head">
                    <div className="form-section-heading">
                      <span className={m7Sec1.numClass}>{m7Sec1.num}</span>
                      <span className="form-section-title">申请渠道与维护类型（RgstInf / BusiInf）</span>
                    </div>
                  </div>
                  <div className="form-section-grid cols-2">
                    <FilterCombobox
                      id="mem007-channel"
                      label="报备渠道（AppBrId） *"
                      variant="dialog"
                      fieldClassName="dialog-field filter-combobox-field"
                      includeEmpty={false}
                      value={m7ChannelCode}
                      onChange={handleM7ChannelChange}
                      options={m7EligibleChannels.map((c) => ({
                        value: c.channelCode,
                        primary: `${c.channelCode} · ${c.channelName || c.channelCode}`,
                        secondary: c.channelType,
                      }))}
                      hint="规范仅允许银行（MT01）、非银（MT02）和供应链平台（MT05）有效渠道。"
                    />
                    <FilterCombobox
                      id="mem007-chg"
                      label="企业维护类型（ChgCtgy） *"
                      variant="dialog"
                      fieldClassName="dialog-field filter-combobox-field"
                      includeEmpty={false}
                      value={m7ChangeCategory}
                      onChange={handleM7ChangeCategoryChange}
                      options={MEM007_CHG_OPTIONS}
                    />
                    {isMaintain && (
                      <>
                        <FilterCombobox
                          id="mem007-sub-chg"
                          label="维护子类（SubChgCtgy） *"
                          variant="dialog"
                          fieldClassName="dialog-field filter-combobox-field"
                          includeEmpty={false}
                          value={m7SubChangeCategory}
                          onChange={(value) => {
                            setM7SubChangeCategory(value);
                            if (value === "SC01" || value === "SC06") {
                              setM7SubOperType("OT02");
                            }
                            if (
                              value === "SC04" &&
                              (m7AcctOperTp === "OT02" || m7AcctOperTp === "OT03")
                            ) {
                              const existing = loadExistingAccountsForEnterprise(m7AcctOperTp);
                              if (existing) setM7Accounts(existing);
                            }
                          }}
                          options={MEM007_SUB_CHG_OPTIONS}
                        />
                        <FilterCombobox
                          id="mem007-sub-oper"
                          label="子类操作类型（SCOperTp） *"
                          variant="dialog"
                          fieldClassName="dialog-field filter-combobox-field"
                          includeEmpty={false}
                          value={m7SubOperType}
                          onChange={setM7SubOperType}
                          options={
                            subAllowsDelete
                              ? MEM007_SUB_OPER_OPTIONS
                              : [MEM007_SUB_OPER_OPTIONS[0]]
                          }
                          hint={
                            subAllowsDelete
                              ? "OT03 删除时只发 CorpAttr，不下发任何详情节点。"
                              : "SC01 基本信息与 SC06 附件集合仅支持 OT02 覆盖修改。"
                          }
                        />
                      </>
                    )}
                    <div className="dialog-field">
                      <span>申请日期（Dt） *</span>
                      <DatePicker
                        id="mem007-apply-date"
                        value={m7ApplyDate}
                        required
                        ariaLabel="申请日期"
                        onChange={setM7ApplyDate}
                      />
                    </div>
                    <label className="dialog-field">
                      <span>备注（Note）</span>
                      <input
                        value={m7Note}
                        placeholder="可选，最多 150 字"
                        onChange={(e) => setM7Note(e.target.value)}
                      />
                    </label>
                    {(isMaintain || isCancel) && m7ChannelEnterprises.length > 0 && (
                      <FilterCombobox
                        id="mem007-preset-ent"
                        label="从当前渠道已有企业快捷预填"
                        variant="dialog"
                        fieldClassName="dialog-field filter-combobox-field is-span-full"
                        includeEmpty={false}
                        value={m7PresetEnterpriseId}
                        onChange={handleM7PresetEnterprise}
                        options={[
                          { value: "", primary: "手动填写社会信用代码" },
                          ...m7ChannelEnterprises.map((e) => ({
                            value: String(e.id),
                            primary: `${e.customerName}（${e.socCode}）`,
                            secondary: `${e.subjectIdentifier} · 有效账户 ${(m7ChannelActiveAccountsByEnterpriseId.get(e.id) ?? []).length} 个`,
                          })),
                        ]}
                      />
                    )}
                  </div>
                </section>

                <section className={m7Sec2.sectionClass}>
                  <div className="form-section-head">
                    <div className="form-section-heading">
                      <span className={m7Sec2.numClass}>{m7Sec2.num}</span>
                      <span className="form-section-title">企业基本信息（CorpAttr）</span>
                    </div>
                  </div>
                  <div className="form-section-grid cols-2">
                    <label className="dialog-field">
                      <span>统一社会信用代码（SocCode） *</span>
                      <input
                        className="mono"
                        value={m7Corp.socCode}
                        placeholder="18 位字母、数字或短横线"
                        onChange={(e) => {
                          setM7PresetEnterpriseId("");
                          setM7Corp((prev) => ({ ...prev, socCode: e.target.value }));
                        }}
                      />
                      {(isMaintain || isCancel) && (
                        <small className="dialog-field-hint">
                          规范 2.7.4：统一社会信用代码为企业主键，维护与注销均不支持修改。
                        </small>
                      )}
                    </label>
                    <label className="dialog-field">
                      <span>
                        企业名称（Name）{showFullCorpAttr ? " *" : "（仅识别展示）"}
                      </span>
                      <input
                        value={
                          showFullCorpAttr
                            ? m7Corp.customerName
                            : m7MatchedEnterprise?.customerName ?? m7Corp.customerName
                        }
                        disabled={!showFullCorpAttr}
                        placeholder={
                          showFullCorpAttr ? "最多 60 字" : "当前操作不修改企业名称，无需填写"
                        }
                        onChange={(e) =>
                          setM7Corp((prev) => ({ ...prev, customerName: e.target.value }))
                        }
                      />
                    </label>
                    {showFullCorpAttr && (
                      <>
                        <label className="dialog-field">
                          <span>中征码（LccCode）</span>
                          <input
                            value={m7Corp.lccCode}
                            placeholder="可选，最多 32 字符"
                            onChange={(e) =>
                              setM7Corp((prev) => ({ ...prev, lccCode: e.target.value }))
                            }
                          />
                        </label>
                        <label className="dialog-field">
                          <span>LEI 编码（LeiCode）</span>
                          <input
                            value={m7Corp.leiCode}
                            placeholder="可选，20 位字母数字"
                            onChange={(e) =>
                              setM7Corp((prev) => ({ ...prev, leiCode: e.target.value }))
                            }
                          />
                        </label>
                        <label className="dialog-field">
                          <span>电子邮箱（Email）</span>
                          <input
                            value={m7Corp.email}
                            placeholder="可选，不允许中文，最多 75 字符"
                            onChange={(e) =>
                              setM7Corp((prev) => ({ ...prev, email: e.target.value }))
                            }
                          />
                        </label>
                        <label className="dialog-field">
                          <span>注册地址（ResiAddr）</span>
                          <input
                            value={m7Corp.registeredAddress}
                            placeholder="可选，最多 150 字"
                            onChange={(e) =>
                              setM7Corp((prev) => ({
                                ...prev,
                                registeredAddress: e.target.value,
                              }))
                            }
                          />
                        </label>
                        <label className="dialog-field is-span-full">
                          <span>主要经营地址（MainBusiAddr）</span>
                          <input
                            value={m7Corp.mainBusinessAddress}
                            placeholder="可选，最多 150 字"
                            onChange={(e) =>
                              setM7Corp((prev) => ({
                                ...prev,
                                mainBusinessAddress: e.target.value,
                              }))
                            }
                          />
                        </label>
                      </>
                    )}
                  </div>
                </section>

                {showAccounts && (
                  <section className={m7SecAccounts.sectionClass}>
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className={m7SecAccounts.numClass}>{m7SecAccounts.num}</span>
                        <span className="form-section-title">
                          结算账户信息（CorpAcctInf）
                        </span>
                      </div>
                      <button
                        type="button"
                        className="ghost mem-uplink-inline-btn"
                        onClick={() =>
                          setM7Accounts((prev) => [
                            ...prev,
                            emptyAccount(
                              m7DefaultBankCode,
                              m7IsSupplyChain,
                              false,
                              isAcctDelete ? "" : "AT01",
                            ),
                          ])
                        }
                      >
                        ＋ 添加结算账户
                      </button>
                    </div>
                    {isMaintain && (
                      <div className="form-section-grid cols-2">
                        <FilterCombobox
                          id="mem007-acct-oper"
                          label="账户操作类型（AcctOperTp · 同报文统一） *"
                          variant="dialog"
                          fieldClassName="dialog-field filter-combobox-field"
                          includeEmpty={false}
                          value={m7AcctOperTp}
                          onChange={handleM7AcctOperChange}
                          options={ACCT_OPER_OPTIONS}
                          hint={
                            isAcctModify
                              ? "修改账户时，账号（Acct）与开户行行号（AcctSvcr）为唯一主键不可修改。"
                              : isAcctDelete
                                ? "删除账户时，账户类别可不填；供应链平台删除备用清算账户须最后删除。"
                                : "单个报文内只能有一种结算账户操作类型（不支持 OT04）。"
                          }
                        />
                      </div>
                    )}
                    <div className="mem-uplink-repeat-list">
                      {m7Accounts.map((acct, index) => (
                        <div className="mem-uplink-repeat-card" key={index}>
                          <div className="mem-uplink-repeat-head">
                            <strong>结算账户 #{index + 1}</strong>
                            {m7Accounts.length > 1 && (
                              <button
                                type="button"
                                className="ghost mem-uplink-inline-btn"
                                onClick={() =>
                                  setM7Accounts((prev) =>
                                    prev.filter((_, i) => i !== index),
                                  )
                                }
                              >
                                删除此项
                              </button>
                            )}
                          </div>
                          <div className="form-section-grid cols-2">
                            <label className="dialog-field">
                              <span>账户名称（AcctNm） *</span>
                              <input
                                value={acct.acctName}
                                placeholder="开户户名，最多 150 字"
                                onChange={(e) =>
                                  setM7Accounts((prev) =>
                                    prev.map((row, i) =>
                                      i === index ? { ...row, acctName: e.target.value } : row,
                                    ),
                                  )
                                }
                              />
                            </label>
                            <label className="dialog-field">
                              <span>结算账号（Acct） *</span>
                              <input
                                className="mono"
                                value={acct.acctNo}
                                placeholder="1–32 位字母数字"
                                onChange={(e) =>
                                  setM7Accounts((prev) =>
                                    prev.map((row, i) =>
                                      i === index ? { ...row, acctNo: e.target.value } : row,
                                    ),
                                  )
                                }
                              />
                            </label>
                            {!m7IsSupplyChain && m7ChannelBankOptions.length > 0 ? (
                              <FilterCombobox
                                id={`mem007-acct-svcr-${index}`}
                                label="开户行行号（AcctSvcr · 同法人机构） *"
                                variant="dialog"
                                fieldClassName="dialog-field filter-combobox-field"
                                includeEmpty={false}
                                value={acct.acctSvcr}
                                onChange={(value) =>
                                  setM7Accounts((prev) =>
                                    prev.map((row, i) =>
                                      i === index ? { ...row, acctSvcr: value } : row,
                                    ),
                                  )
                                }
                                options={m7ChannelBankOptions}
                                hint="规范 2.7.4：金融机构渠道下开户行须与渠道同法人。"
                              />
                            ) : (
                              <label className="dialog-field">
                                <span>开户行行号（AcctSvcr） *</span>
                                <input
                                  className="mono"
                                  value={acct.acctSvcr}
                                  placeholder="12 位支付系统行号"
                                  onChange={(e) =>
                                    setM7Accounts((prev) =>
                                      prev.map((row, i) =>
                                        i === index ? { ...row, acctSvcr: e.target.value } : row,
                                      ),
                                    )
                                  }
                                />
                              </label>
                            )}
                            <FilterCombobox
                              id={`mem007-acct-type-${index}`}
                              label={`账户类型（AcctType）${isAcctDelete ? "（删除可不填）" : " *"}`}
                              variant="dialog"
                              fieldClassName="dialog-field filter-combobox-field"
                              includeEmpty={false}
                              value={acct.acctType}
                              onChange={(value) =>
                                setM7Accounts((prev) =>
                                  prev.map((row, i) =>
                                    i === index ? { ...row, acctType: value } : row,
                                  ),
                                )
                              }
                              options={
                                isAcctDelete
                                  ? ACCT_TYPE_OPTIONAL_OPTIONS
                                  : ACCT_TYPE_OPTIONS
                              }
                            />
                            {!isAcctDelete && (
                              <>
                                <div className="dialog-field">
                                  <span>账户生效日（AcctFctvDt）</span>
                                  <DatePicker
                                    id={`mem007-acct-fctv-${index}`}
                                    value={acct.acctFctvDt}
                                    clearable
                                    ariaLabel={`结算账户 #${index + 1} 账户生效日`}
                                    onChange={(v) =>
                                      setM7Accounts((prev) =>
                                        prev.map((row, i) =>
                                          i === index ? { ...row, acctFctvDt: v } : row,
                                        ),
                                      )
                                    }
                                  />
                                </div>
                                <div className="dialog-field">
                                  <span>账户有效期至（AcctDueDt）</span>
                                  <DatePicker
                                    id={`mem007-acct-due-${index}`}
                                    value={acct.acctDueDt}
                                    clearable
                                    ariaLabel={`结算账户 #${index + 1} 账户有效期至`}
                                    onChange={(v) =>
                                      setM7Accounts((prev) =>
                                        prev.map((row, i) =>
                                          i === index ? { ...row, acctDueDt: v } : row,
                                        ),
                                      )
                                    }
                                  />
                                </div>
                                {!m7IsSupplyChain && (
                                  <>
                                    <label className="dialog-field">
                                      <span>账户联系人（AcctAgentInf/Name）</span>
                                      <input
                                        value={acct.agentName}
                                        placeholder="金融机构渠道可选，最多 200 字"
                                        onChange={(e) =>
                                          setM7Accounts((prev) =>
                                            prev.map((row, i) =>
                                              i === index
                                                ? { ...row, agentName: e.target.value }
                                                : row,
                                            ),
                                          )
                                        }
                                      />
                                    </label>
                                    <label className="dialog-field">
                                      <span>联系人电话（AcctAgentInf/Phone）</span>
                                      <input
                                        value={acct.agentPhone}
                                        placeholder="可选，最多 20 字符"
                                        onChange={(e) =>
                                          setM7Accounts((prev) =>
                                            prev.map((row, i) =>
                                              i === index
                                                ? { ...row, agentPhone: e.target.value }
                                                : row,
                                            ),
                                          )
                                        }
                                      />
                                    </label>
                                    <FilterCombobox
                                      id={`mem007-agent-doc-${index}`}
                                      label="联系人证件类型（与证件号成对）"
                                      variant="dialog"
                                      fieldClassName="dialog-field filter-combobox-field"
                                      includeEmpty={false}
                                      value={acct.agentDocType}
                                      onChange={(value) =>
                                        setM7Accounts((prev) =>
                                          prev.map((row, i) =>
                                            i === index
                                              ? {
                                                  ...row,
                                                  agentDocType: value,
                                                  ...(value ? {} : { agentCertiNum: "" }),
                                                }
                                              : row,
                                          ),
                                        )
                                      }
                                      options={DOC_TYPE_OPTIONS}
                                    />
                                    <label className="dialog-field">
                                      <span>联系人证件号（与证件类型成对）</span>
                                      <input
                                        value={acct.agentCertiNum}
                                        placeholder="最多 20 字符"
                                        onChange={(e) =>
                                          setM7Accounts((prev) =>
                                            prev.map((row, i) =>
                                              i === index
                                                ? { ...row, agentCertiNum: e.target.value }
                                                : row,
                                            ),
                                          )
                                        }
                                      />
                                    </label>
                                  </>
                                )}
                                {m7IsSupplyChain && (
                                  <FilterCombobox
                                    id={`mem007-auto-cls-${index}`}
                                    label="备用清算路径（AutoClsFlag · 供应链） *"
                                    variant="dialog"
                                    fieldClassName="dialog-field filter-combobox-field"
                                    includeEmpty={false}
                                    value={acct.autoClsFlag || "0"}
                                    onChange={(value) =>
                                      setM7Accounts((prev) =>
                                        prev.map((row, i) =>
                                          i === index ? { ...row, autoClsFlag: value } : row,
                                        ),
                                      )
                                    }
                                    options={[
                                      { value: "1", primary: "1 是（每企业须恰好 1 个）" },
                                      { value: "0", primary: "0 否" },
                                    ]}
                                  />
                                )}
                              </>
                            )}
                          </div>
                        </div>
                      ))}
                    </div>
                  </section>
                )}

                {showCorpProp && (
                  <section className={m7SecProp.sectionClass}>
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className={m7SecProp.numClass}>{m7SecProp.num}</span>
                        <span className="form-section-title">
                          {isSubModify
                            ? "客户属性信息（CorpProp · 覆盖更新，至少选 1 项）"
                            : "客户属性信息（CorpProp · 可选）"}
                        </span>
                      </div>
                    </div>
                    <div className="form-section-grid cols-3">
                      <FilterCombobox
                        id="mem007-corp-scale"
                        label="企业规模（CorpScale）"
                        variant="dialog"
                        fieldClassName="dialog-field filter-combobox-field"
                        includeEmpty={false}
                        value={m7Prop.corpScale}
                        onChange={(v) => setM7Prop((p) => ({ ...p, corpScale: v }))}
                        options={CORP_SCALE_OPTIONS}
                      />
                      <FilterCombobox
                        id="mem007-corp-type"
                        label="客户性质（CorpTp）"
                        variant="dialog"
                        fieldClassName="dialog-field filter-combobox-field"
                        includeEmpty={false}
                        value={m7Prop.corpType}
                        onChange={(v) => setM7Prop((p) => ({ ...p, corpType: v }))}
                        options={CORP_TYPE_OPTIONS}
                      />
                      <FilterCombobox
                        id="mem007-ind-cls"
                        label="行业分类（IndCls）"
                        variant="dialog"
                        fieldClassName="dialog-field filter-combobox-field"
                        includeEmpty={false}
                        value={m7Prop.industryCode}
                        onChange={(v) => setM7Prop((p) => ({ ...p, industryCode: v }))}
                        options={INDUSTRY_OPTIONS}
                      />
                      <FilterCombobox
                        id="mem007-is-green"
                        label="是否绿色企业（IsGr）"
                        variant="dialog"
                        fieldClassName="dialog-field filter-combobox-field"
                        includeEmpty={false}
                        value={m7Prop.greenFlag}
                        onChange={(v) => setM7Prop((p) => ({ ...p, greenFlag: v }))}
                        options={YON_OPTIONAL_OPTIONS}
                      />
                      <FilterCombobox
                        id="mem007-is-ag"
                        label="是否涉农企业（DrAcg）"
                        variant="dialog"
                        fieldClassName="dialog-field filter-combobox-field"
                        includeEmpty={false}
                        value={m7Prop.agricultureFlag}
                        onChange={(v) => setM7Prop((p) => ({ ...p, agricultureFlag: v }))}
                        options={YON_OPTIONAL_OPTIONS}
                      />
                      <FilterCombobox
                        id="mem007-is-tech"
                        label="是否科技企业（IsTech）"
                        variant="dialog"
                        fieldClassName="dialog-field filter-combobox-field"
                        includeEmpty={false}
                        value={m7Prop.techFlag}
                        onChange={(v) => setM7Prop((p) => ({ ...p, techFlag: v }))}
                        options={YON_OPTIONAL_OPTIONS}
                      />
                    </div>
                  </section>
                )}

                {showCorpRating && (
                  <section className={m7SecRating.sectionClass}>
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className={m7SecRating.numClass}>{m7SecRating.num}</span>
                        <span className="form-section-title">
                          {isSubModify
                            ? "客户信用评级（CorpCdtRatgsInf · 三项必填）"
                            : "客户信用评级（CorpCdtRatgsInf · 可选，三项同填或同空）"}
                        </span>
                      </div>
                    </div>
                    <div className="form-section-grid cols-3">
                      <label className="dialog-field">
                        <span>信用评级（CdtRatgs）{isSubModify ? " *" : ""}</span>
                        <input
                          value={m7Rating.creditRating}
                          placeholder="1–6 位字母/数字/+/-，如 AAA"
                          onChange={(e) =>
                            setM7Rating((p) => ({ ...p, creditRating: e.target.value }))
                          }
                        />
                      </label>
                      <label className="dialog-field">
                        <span>评级主体（RatgSub）{isSubModify ? " *" : ""}</span>
                        <input
                          value={m7Rating.ratingSubject}
                          placeholder="最多 60 字，如 中诚信国际"
                          onChange={(e) =>
                            setM7Rating((p) => ({ ...p, ratingSubject: e.target.value }))
                          }
                        />
                      </label>
                      <div className="dialog-field">
                        <span>评级到期日（RatgDueDt）{isSubModify ? " *" : ""}</span>
                        <DatePicker
                          id="mem007-rating-due"
                          value={m7Rating.ratingDueDate}
                          clearable={!isSubModify}
                          ariaLabel="评级到期日"
                          onChange={(v) =>
                            setM7Rating((p) => ({ ...p, ratingDueDate: v }))
                          }
                        />
                      </div>
                    </div>
                  </section>
                )}

                {showLegalRep && (
                  <section className={m7SecLegalRep.sectionClass}>
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className={m7SecLegalRep.numClass}>{m7SecLegalRep.num}</span>
                        <span className="form-section-title">
                          {isSubModify
                            ? "法定代表人信息（PsnInf · 覆盖更新，证件类型与号码成对）"
                            : "法定代表人信息（PsnInf · 可选，证件类型与号码成对）"}
                        </span>
                      </div>
                    </div>
                    <div className="form-section-grid cols-3">
                      <label className="dialog-field">
                        <span>法定代表人姓名（Name）</span>
                        <input
                          value={m7LegalRep.legalRepName}
                          placeholder="最多 200 字"
                          onChange={(e) =>
                            setM7LegalRep((p) => ({ ...p, legalRepName: e.target.value }))
                          }
                        />
                      </label>
                      <FilterCombobox
                        id="mem007-rep-doc-type"
                        label="证件类型（DocTp）"
                        variant="dialog"
                        fieldClassName="dialog-field filter-combobox-field"
                        includeEmpty={false}
                        value={m7LegalRep.legalRepDocType}
                        onChange={(v) =>
                          setM7LegalRep((p) => ({
                            ...p,
                            legalRepDocType: v,
                            ...(v ? {} : { legalRepDocNo: "" }),
                          }))
                        }
                        options={DOC_TYPE_OPTIONS}
                      />
                      <label className="dialog-field">
                        <span>证件号码（DocNb）</span>
                        <input
                          value={m7LegalRep.legalRepDocNo}
                          placeholder="与证件类型成对，最多 20 字符"
                          onChange={(e) =>
                            setM7LegalRep((p) => ({ ...p, legalRepDocNo: e.target.value }))
                          }
                        />
                      </label>
                    </div>
                  </section>
                )}

                {showAttachments && (
                  <section className={m7SecAttachments.sectionClass}>
                    <div className="form-section-head">
                      <div className="form-section-heading">
                        <span className={m7SecAttachments.numClass}>{m7SecAttachments.num}</span>
                        <span className="form-section-title">
                          {isSubModify
                            ? "附件信息集合（AttInfCol · 覆盖更新，至少 1 条）"
                            : "附件信息集合（AttInfCol · V1.4 CC00 可选）"}
                        </span>
                      </div>
                      <button
                        type="button"
                        className="ghost mem-uplink-inline-btn"
                        onClick={() =>
                          setM7Attachments((prev) => [
                            ...prev,
                            {
                              attType: "FT01",
                              attBtNo: `BATCH${String(Date.now()).padEnd(27, "0").slice(0, 27)}`,
                            },
                          ])
                        }
                      >
                        ＋ 添加附件
                      </button>
                    </div>
                    {m7Attachments.length === 0 ? (
                      <p className="muted" style={{ margin: 0 }}>
                        {isSubModify
                          ? "请至少添加一条附件记录。"
                          : "不添加则不下发 AttInfCol 节点。"}
                      </p>
                    ) : (
                      <div className="mem-uplink-repeat-list">
                        {m7Attachments.map((att, index) => (
                          <div className="mem-uplink-repeat-card" key={index}>
                            <div className="mem-uplink-repeat-head">
                              <strong>附件 #{index + 1}</strong>
                              <button
                                type="button"
                                className="ghost mem-uplink-inline-btn"
                                onClick={() =>
                                  setM7Attachments((prev) =>
                                    prev.filter((_, i) => i !== index),
                                  )
                                }
                              >
                                移除此附件
                              </button>
                            </div>
                            <div className="form-section-grid cols-2">
                              <FilterCombobox
                                id={`mem007-att-type-${index}`}
                                label="附件类型（AttType） *"
                                variant="dialog"
                                fieldClassName="dialog-field filter-combobox-field"
                                includeEmpty={false}
                                value={att.attType}
                                onChange={(v) =>
                                  setM7Attachments((prev) =>
                                    prev.map((row, i) =>
                                      i === index ? { ...row, attType: v } : row,
                                    ),
                                  )
                                }
                                options={ATT_TYPE_OPTIONS}
                              />
                              <label className="dialog-field">
                                <span>32 位附件批次号（AttBtNo） *</span>
                                <input
                                  className="mono"
                                  value={att.attBtNo}
                                  placeholder="32 位字母或数字"
                                  onChange={(e) =>
                                    setM7Attachments((prev) =>
                                      prev.map((row, i) =>
                                        i === index ? { ...row, attBtNo: e.target.value } : row,
                                      ),
                                    )
                                  }
                                />
                              </label>
                            </div>
                          </div>
                        ))}
                      </div>
                    )}
                  </section>
                )}
              </>
            )}
          </div>

          <div className="form-dialog-footer">
            <span
              className={`form-dialog-footer-hint ${submitBlockedMessage ? "is-warn" : ""}`.trim()}
            >
              {submitBlockedMessage ||
                (isMem006
                  ? "按 up/MEM.006.001.xsd 组装并走统一入站流程（返 CIM.001 + 下发 MEM.005/002）"
                  : "按 up/MEM.007.001.xsd 组装并走统一入站流程（返 CIM.001.002）")}
            </span>
            <div className="dialog-actions">
              <button
                type="button"
                className="ghost"
                disabled={submitting}
                onClick={onClose}
              >
                {result?.status === "COMPLETED" ? "完成并关闭" : "取消"}
              </button>
              <button
                type="submit"
                className="dialog-confirm"
                disabled={submitting || Boolean(submitBlockedMessage)}
              >
                {submitting
                  ? "上送中…"
                  : isMem006
                    ? "组装并上送 MEM006"
                    : "组装并上送 MEM007"}
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>,
    document.body,
  );
}
