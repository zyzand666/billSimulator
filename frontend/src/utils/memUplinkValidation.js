/**
 * MEM.006.001 / MEM.007.001 上行发起弹窗的规范码表、预填映射、载荷组装与全量校验模块。
 *
 * <p>严格对照《中国票据业务系统直连接口规范 V1.4（业务主体分册 / 概述分册）》与
 * `up/MEM.006.001.xsd`、`up/MEM.007.001.xsd`。
 */

export const MEM007_CHG_OPTIONS = [
  { value: "CC00", primary: "CC00 客户信息新增登记" },
  { value: "CC01", primary: "CC01 客户信息维护登记" },
  { value: "CC02", primary: "CC02 客户信息注销登记" },
];

export const MEM007_SUB_CHG_OPTIONS = [
  { value: "SC01", primary: "SC01 客户基本信息（CorpAttr）" },
  { value: "SC02", primary: "SC02 客户属性信息（CorpProp）" },
  { value: "SC03", primary: "SC03 客户信用评级（CorpCdtRatgsInf）" },
  { value: "SC04", primary: "SC04 结算账户信息（CorpAcctInf）" },
  { value: "SC05", primary: "SC05 法定代表人信息（PsnInf）" },
  { value: "SC06", primary: "SC06 附件信息集合（AttInfCol）" },
];

export const MEM007_SUB_OPER_OPTIONS = [
  { value: "OT02", primary: "OT02 修改（覆盖或账户维护）" },
  { value: "OT03", primary: "OT03 删除（清空对应子类）" },
];

export const ACCT_OPER_OPTIONS = [
  { value: "OT01", primary: "OT01 新增结算账户" },
  { value: "OT02", primary: "OT02 修改结算账户" },
  { value: "OT03", primary: "OT03 删除结算账户" },
];

export const ACCT_TYPE_OPTIONS = [
  { value: "AT01", primary: "AT01 基本存款账户" },
  { value: "AT02", primary: "AT02 一般存款账户" },
  { value: "AT03", primary: "AT03 专用存款账户" },
  { value: "AT04", primary: "AT04 临时存款账户" },
  { value: "AT05", primary: "AT05 人民币 NRA 账户" },
  { value: "AT06", primary: "AT06 其他账户" },
];

export const ACCT_TYPE_OPTIONAL_OPTIONS = [
  { value: "", primary: "不下发（删除结算账户时可不填）" },
  ...ACCT_TYPE_OPTIONS,
];

export const CORP_SCALE_OPTIONS = [
  { value: "", primary: "不下发" },
  { value: "SC00", primary: "SC00 大型企业" },
  { value: "SC01", primary: "SC01 中型企业" },
  { value: "SC02", primary: "SC02 小型企业" },
  { value: "SC03", primary: "SC03 微小企业" },
  { value: "SC04", primary: "SC04 其他" },
];

export const CORP_TYPE_OPTIONS = [
  { value: "", primary: "不下发" },
  { value: "CT01", primary: "CT01 国有" },
  { value: "CT02", primary: "CT02 集体" },
  { value: "CT03", primary: "CT03 联营" },
  { value: "CT04", primary: "CT04 三资" },
  { value: "CT05", primary: "CT05 私营" },
  { value: "CT06", primary: "CT06 其他" },
];

export const INDUSTRY_OPTIONS = [
  { value: "", primary: "不下发" },
  { value: "A0000", primary: "A0000 农、林、牧、渔业" },
  { value: "B0000", primary: "B0000 采矿业" },
  { value: "C0000", primary: "C0000 制造业" },
  { value: "D0000", primary: "D0000 电力、热力、燃气及水生产和供应业" },
  { value: "E0000", primary: "E0000 建筑业" },
  { value: "F0000", primary: "F0000 批发和零售业" },
  { value: "G0000", primary: "G0000 交通运输、仓储和邮政业" },
  { value: "H0000", primary: "H0000 住宿和餐饮业" },
  { value: "I0000", primary: "I0000 信息传输、软件和信息技术服务业" },
  { value: "J0000", primary: "J0000 金融业" },
  { value: "K0000", primary: "K0000 房地产业" },
  { value: "L0000", primary: "L0000 租赁和商务服务业" },
  { value: "M0000", primary: "M0000 科学研究和技术服务业" },
  { value: "N0000", primary: "N0000 水利、环境和公共设施管理业" },
  { value: "O0000", primary: "O0000 居民服务、修理和其他服务业" },
  { value: "P0000", primary: "P0000 教育" },
  { value: "Q0000", primary: "Q0000 卫生和社会工作" },
  { value: "R0000", primary: "R0000 文化、体育和娱乐业" },
  { value: "S0000", primary: "S0000 公共管理、社会保障和社会组织" },
  { value: "T0000", primary: "T0000 国际组织" },
  { value: "U0000", primary: "U0000 其他" },
];

export const YON_OPTIONAL_OPTIONS = [
  { value: "", primary: "不下发" },
  { value: "1", primary: "1 是" },
  { value: "0", primary: "0 否" },
];

export const DOC_TYPE_OPTIONS = [
  { value: "", primary: "不下发" },
  { value: "DC01", primary: "DC01 居民身份证" },
  { value: "DC02", primary: "DC02 士官证" },
  { value: "DC03", primary: "DC03 护照" },
  { value: "DC04", primary: "DC04 其他证件" },
];

/**
 * 按《概述分册》AttTypeCode 与 `up/MEM.007.001.xsd`（FT01–FT10）对齐的官方附件类型枚举。
 */
export const ATT_TYPE_OPTIONS = [
  { value: "FT01", primary: "FT01 营业执照" },
  { value: "FT02", primary: "FT02 法定代表人" },
  { value: "FT03", primary: "FT03 财务报表" },
  { value: "FT04", primary: "FT04 授权经办人" },
  { value: "FT05", primary: "FT05 贴现申请人授权委托书" },
  { value: "FT06", primary: "FT06 征信信息" },
  { value: "FT07", primary: "FT07 其他" },
  { value: "FT08", primary: "FT08 企业承诺函" },
  { value: "FT09", primary: "FT09 冻结" },
  { value: "FT10", primary: "FT10 冻结解除" },
];

const ISO_DATE_RE = /^\d{4}-\d{2}-\d{2}$/;
const SOC_CODE_RE = /^[A-Za-z0-9-]{18}$/;
const LEI_CODE_RE = /^[A-Za-z0-9]{20}$/;
const REG_CAP_RE = /^(\d{1,13})(\.\d{1,2})?$/;
const DIGIT_HYPHEN_20_RE = /^[-0-9]{1,20}$/;
const POST_CODE_RE = /^[0-9]{6}$/;
const BANK_CODE_12_RE = /^[0-9]{12}$/;
const ACCT_NO_RE = /^[A-Za-z0-9]{1,32}$/;
const CREDIT_RATING_RE = /^[0-9A-Za-z+-]{1,6}$/;
const ATT_BATCH_NO_RE = /^[A-Za-z0-9]{32}$/;
// up/MEM.006.001.xsd Max20Text1（FxCd）严格固话正则
const MEM006_FAX_RE = /^(0[0-9]{2,3}-)?([2-9][0-9]{6,7})+(-[0-9]{1,4})?$/;
// up/MEM.006.001.xsd Max75Text（Email）严格正则：用户名不含点，域名仅单点
const MEM006_EMAIL_RE = /^[a-zA-Z0-9_-]+@[a-zA-Z0-9_-]+(\.[a-zA-Z0-9_-]+)$/;
// MEM.007.001 联系邮箱：不含中文，基本邮箱格式
const GENERAL_EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const CHINESE_RE = /[\u4e00-\u9fa5]/;

function trimmed(value) {
  return String(value ?? "").trim();
}

export function isChannelActive(ch) {
  const s = ch?.channelStatus;
  return s === "ACTIVE" || s === "ST01";
}

export function isBranchActive(b) {
  const s = b?.branchStatus ?? b?.participantStatus;
  return s === "ST01" || s === "ACTIVE" || s === "PS01";
}

export function isSupplyChainType(channelType) {
  return channelType === "MT05" || channelType === "SUPPLY_CHAIN";
}

export function isValidMem006Fax(fax) {
  const text = trimmed(fax);
  return Boolean(text) && text.length <= 20 && MEM006_FAX_RE.test(text);
}

export function isValidMem006Email(email) {
  const text = trimmed(email);
  return (
    Boolean(text) &&
    text.length <= 75 &&
    !CHINESE_RE.test(text) &&
    MEM006_EMAIL_RE.test(text)
  );
}

export function isMem007Channel(ch) {
  if (!ch || !ch.channelCode || ch.channelCode === "000000" || !isChannelActive(ch)) {
    return false;
  }
  const t = ch.channelType;
  return (
    t === "MT01" ||
    t === "MT02" ||
    t === "MT05" ||
    t === "BANK" ||
    t === "NON_BANK" ||
    t === "SUPPLY_CHAIN"
  );
}

export function emptyMem006Fields() {
  return {
    legalRepresentative: "",
    registeredCapital: "",
    address: "",
    contactName: "",
    contactPhone: "",
    fax: "",
    postCode: "",
    email: "",
    note: "",
    leiCode: "",
  };
}

export function emptyCorpAttr() {
  return {
    socCode: "",
    customerName: "",
    lccCode: "",
    leiCode: "",
    email: "",
    registeredAddress: "",
    mainBusinessAddress: "",
  };
}

export function emptyCorpProp() {
  return {
    corpScale: "",
    industryCode: "",
    agricultureFlag: "",
    greenFlag: "",
    corpType: "",
    techFlag: "",
  };
}

export function emptyCorpRating() {
  return {
    creditRating: "",
    ratingSubject: "",
    ratingDueDate: "",
  };
}

export function emptyLegalRep() {
  return {
    legalRepName: "",
    legalRepDocType: "",
    legalRepDocNo: "",
  };
}

export function emptyAccount(
  defaultBankCode = "",
  isSupplyChain = false,
  defaultBackup = false,
  acctType = "AT01",
) {
  return {
    acctName: "",
    acctNo: "",
    acctSvcr: isSupplyChain ? "" : defaultBankCode,
    acctType,
    acctFctvDt: "",
    acctDueDt: "",
    agentName: "",
    agentPhone: "",
    agentDocType: "",
    agentCertiNum: "",
    autoClsFlag: isSupplyChain ? (defaultBackup ? "1" : "0") : "",
  };
}

/**
 * 将后端返回的 `EnterpriseCustomerRecord` 与其有效结算账户映射为 MEM007 表单预填状态。
 *
 * <p>兼容后端领域字段名 `businessAddress` / `technologyFlag`，避免覆盖维护时静默清空。
 */
export function extractPresetEnterpriseState(
  ent,
  settlementAccounts = [],
  channelCode = "",
  isSupplyChain = false,
  acctOperTp = "OT01",
) {
  if (!ent) return null;
  const corp = {
    socCode: ent.socCode ?? "",
    customerName: ent.customerName ?? "",
    lccCode: ent.lccCode ?? "",
    leiCode: ent.leiCode ?? "",
    email: ent.email ?? "",
    registeredAddress: ent.registeredAddress ?? "",
    mainBusinessAddress: ent.businessAddress ?? ent.mainBusinessAddress ?? "",
  };
  const prop = {
    corpScale: ent.customerScale ?? "",
    industryCode: ent.industryCode ?? "",
    agricultureFlag: ent.agricultureFlag ?? "",
    greenFlag: ent.greenFlag ?? "",
    corpType: ent.customerType ?? "",
    techFlag: ent.technologyFlag ?? ent.techFlag ?? "",
  };
  const rating = {
    creditRating: ent.creditRating ?? "",
    ratingSubject: ent.ratingSubject ?? "",
    ratingDueDate: ent.ratingDueDate ? String(ent.ratingDueDate).slice(0, 10) : "",
  };
  const legalRep = {
    legalRepName: ent.legalRepresentativeName ?? "",
    legalRepDocType: ent.legalRepresentativeDocType ?? "",
    legalRepDocNo: ent.legalRepresentativeDocNo ?? "",
  };
  const accounts = (settlementAccounts ?? [])
    .filter(
      (a) =>
        a.enterpriseId === ent.id &&
        a.businessChannelCode === channelCode &&
        a.accountStatus === "ACTIVE",
    )
    .map((a) => ({
      acctName: a.accountName ?? "",
      acctNo: a.accountNo ?? "",
      acctSvcr: a.openBankId ?? "",
      acctType: acctOperTp === "OT03" ? "" : a.accountType ?? "AT01",
      acctFctvDt: a.effectiveFrom ? String(a.effectiveFrom).slice(0, 10) : "",
      acctDueDt: a.effectiveTo ? String(a.effectiveTo).slice(0, 10) : "",
      agentName: isSupplyChain ? "" : a.agentName ?? "",
      agentPhone: isSupplyChain ? "" : a.agentPhone ?? "",
      agentDocType: isSupplyChain ? "" : a.agentDocType ?? "",
      agentCertiNum: isSupplyChain ? "" : a.agentDocNo ?? "",
      autoClsFlag: isSupplyChain ? a.backupClearingFlag ?? "0" : "",
    }));
  return { corp, prop, rating, legalRep, accounts };
}

/**
 * 校验 MEM.006.001 上行表单，返回阻断提示字符串（空串表示通过）。
 */
export function validateMem006Form({
  selectedBranch,
  fields,
  systemStatus = "SS00",
}) {
  if (systemStatus === "SS01") {
    return "当前处于日终阶段（SS01），按《附录1》MEM.006.001 仅允许在营业阶段（SS00）发起";
  }
  if (!selectedBranch) {
    return "请先选择待维护的机构参与者";
  }
  const f = fields ?? {};
  const hasAny = Object.values(f).some((v) => trimmed(v) !== "");
  if (!hasAny) {
    return "请至少填写一项需要变更的字段（留空字段不下发）";
  }
  const corpRep = trimmed(f.legalRepresentative);
  if (corpRep && corpRep.length > 60) {
    return "法定代表人（CorpRep）长度不能超过 60 字";
  }
  const regCap = trimmed(f.registeredCapital);
  if (regCap && !REG_CAP_RE.test(regCap)) {
    return "注册资本（RegCap）须为非负数字，最多 13 位整数和 2 位小数（单位：亿元）";
  }
  const addr = trimmed(f.address);
  if (addr && addr.length > 60) {
    return "机构地址（Addr）长度不能超过 60 字";
  }
  const attn = trimmed(f.contactName);
  if (attn && attn.length > 20) {
    return "联系人（Attn）长度不能超过 20 字";
  }
  const tel = trimmed(f.contactPhone);
  if (tel && !DIGIT_HYPHEN_20_RE.test(tel)) {
    return "联系电话（Tel）只支持数字或短横线，最长 20 位";
  }
  const fax = trimmed(f.fax);
  if (fax && (fax.length > 20 || !MEM006_FAX_RE.test(fax))) {
    return "传真（FxCd）须符合 up/MEM.006.001.xsd 固话格式（如 021-88880001，首数字 2–9，最长 20 位）";
  }
  const postCode = trimmed(f.postCode);
  if (postCode && !POST_CODE_RE.test(postCode)) {
    return "邮编（ZpCd）必须为 6 位数字";
  }
  const email = trimmed(f.email);
  if (email && (email.length > 75 || !MEM006_EMAIL_RE.test(email))) {
    return "联系邮箱（Email）须符合 up/MEM.006.001.xsd 格式（最长 75 位、用户名不含点、域名仅单点，如 ops@bank.com）";
  }
  const leiCode = trimmed(f.leiCode);
  if (leiCode && !LEI_CODE_RE.test(leiCode)) {
    return "LEI 编码（ExtInfs/LEIcode）必须为 20 位字母或数字";
  }
  const note = trimmed(f.note);
  if (note && note.length > 150) {
    return "备注（Note）长度不能超过 150 字";
  }
  return "";
}

/**
 * 校验 MEM.007.001 上行表单，返回阻断提示字符串（空串表示通过）。
 */
export function validateMem007Form({
  channelCode,
  isSupplyChain = false,
  allowedBankCodes = [],
  changeCategory,
  subChangeCategory,
  subOperType,
  applyDate,
  note,
  corp = {},
  prop = {},
  rating = {},
  acctOperTp = "OT01",
  accounts = [],
  legalRep = {},
  attachments = [],
  channelEnterprises = [],
  channelActiveAccountsByEnterpriseId = new Map(),
}) {
  if (!trimmed(channelCode)) {
    return "请选择有效的业务办理渠道";
  }
  const dt = trimmed(applyDate);
  if (!dt || !ISO_DATE_RE.test(dt)) {
    return "请填写有效的申请日期（Dt，yyyy-MM-dd）";
  }
  if (trimmed(note).length > 150) {
    return "备注（Note）长度不能超过 150 字";
  }

  const isAdd = changeCategory === "CC00";
  const isMaintain = changeCategory === "CC01";
  const isCancel = changeCategory === "CC02";
  const isSubModify = isMaintain && subOperType === "OT02";
  const showFullCorpAttr = isAdd || (isSubModify && subChangeCategory === "SC01");
  const showCorpProp = isAdd || (isSubModify && subChangeCategory === "SC02");
  const showCorpRating = isAdd || (isSubModify && subChangeCategory === "SC03");
  const showAccounts = isAdd || (isSubModify && subChangeCategory === "SC04");
  const showLegalRep = isAdd || (isSubModify && subChangeCategory === "SC05");
  const showAttachments = isAdd || (isSubModify && subChangeCategory === "SC06");

  const socCode = trimmed(corp.socCode);
  if (!socCode) {
    return "请填写 18 位统一社会信用代码（SocCode）";
  }
  if (!SOC_CODE_RE.test(socCode)) {
    return "统一社会信用代码（SocCode）必须为 18 位字母、数字或短横线";
  }

  const matchedEnterprise =
    (channelEnterprises ?? []).find((e) => trimmed(e.socCode) === socCode) ?? null;
  if (isAdd && matchedEnterprise) {
    if (matchedEnterprise.customerStatus === "CANCELED") {
      return `企业 ${socCode} 在当前渠道已注销，CC00 不能重复新增，请先在企业详情抽屉点击「删除报备」清理后再重新新增`;
    }
    return `企业 ${socCode} 已在当前渠道报备，CC00 不可重复新增，请改用 CC01 维护`;
  }
  if ((isMaintain || isCancel) && channelEnterprises && channelEnterprises.length > 0 && !matchedEnterprise) {
    // 仅当渠道已有企业列表且存在对应记录状态检查；如果用户手填未在列表中的企业，在后端进一步校验，但若命中已注销企业直接拦截
  }
  if ((isMaintain || isCancel) && matchedEnterprise && matchedEnterprise.customerStatus === "CANCELED") {
    return `企业 ${socCode} 已注销，不允许发起 ${changeCategory} 操作`;
  }

  if (isCancel && matchedEnterprise) {
    const activeAccts = channelActiveAccountsByEnterpriseId.get(matchedEnterprise.id) ?? [];
    if (activeAccts.length > 0) {
      return `该企业当前仍有 ${activeAccts.length} 个有效结算账户，按规范须先通过 CC01 → SC04 → OT03 删除全部结算账户后再注销`;
    }
  }

  if (showFullCorpAttr) {
    const name = trimmed(corp.customerName);
    if (!name) return "请填写企业名称（Name）";
    if (name.length > 60) return "企业名称（Name）长度不能超过 60 字";
    const lcc = trimmed(corp.lccCode);
    if (lcc && lcc.length > 32) return "中征码（LccCode）长度不能超过 32 字符";
    const lei = trimmed(corp.leiCode);
    if (lei && !LEI_CODE_RE.test(lei)) return "LEI 编码（LeiCode）必须为 20 位字母或数字";
    const email = trimmed(corp.email);
    if (email && (email.length > 75 || CHINESE_RE.test(email) || !GENERAL_EMAIL_RE.test(email))) {
      return "电子邮箱（Email）须为有效邮箱格式、不含中文且最长 75 字符";
    }
    if (trimmed(corp.registeredAddress).length > 150) {
      return "注册地址（ResiAddr）长度不能超过 150 字";
    }
    if (trimmed(corp.mainBusinessAddress).length > 150) {
      return "主要经营地址（MainBusiAddr）长度不能超过 150 字";
    }
  }

  if (showCorpProp) {
    const propHasAny = [
      prop.corpScale,
      prop.industryCode,
      prop.agricultureFlag,
      prop.greenFlag,
      prop.corpType,
      prop.techFlag,
    ].some((v) => trimmed(v) !== "");
    if (isSubModify && subChangeCategory === "SC02" && !propHasAny) {
      return "SC02 客户属性修改（OT02）至少选择一项属性信息";
    }
  }

  if (showCorpRating) {
    const r = trimmed(rating.creditRating);
    const s = trimmed(rating.ratingSubject);
    const d = trimmed(rating.ratingDueDate);
    const anyRating = Boolean(r || s || d);
    const allRating = Boolean(r && s && d);
    if (isSubModify && subChangeCategory === "SC03" && !allRating) {
      return "SC03 客户信用评级修改（OT02）须同时填写信用评级、评级机构与评级到期日";
    }
    if (anyRating && !allRating) {
      return "客户信用评级（CdtRatgs）、评级机构（RatgSub）与评级到期日（RatgDueDt）必须同时填写或同时留空";
    }
    if (r && !CREDIT_RATING_RE.test(r)) {
      return "信用评级（CdtRatgs）须为 1–6 位字母、数字、+ 或 -（如 AAA、AA+）";
    }
    if (s && s.length > 60) {
      return "评级机构（RatgSub）长度不能超过 60 字";
    }
    if (d && !ISO_DATE_RE.test(d)) {
      return "评级到期日（RatgDueDt）必须为 yyyy-MM-dd 格式";
    }
  }

  if (showAccounts) {
    const effectiveOper = isAdd ? "OT01" : acctOperTp;
    const isAcctDelete = isMaintain && effectiveOper === "OT03";
    if (!Array.isArray(accounts) || accounts.length === 0) {
      return "请至少填写一条完整的结算账户信息";
    }
    const allowedBankSet = new Set(allowedBankCodes ?? []);
    const seenKeys = new Set();
    let backupCountInRequest = 0;

    for (let i = 0; i < accounts.length; i += 1) {
      const a = accounts[i] ?? {};
      const label = `结算账户 #${i + 1}`;
      const acctName = trimmed(a.acctName);
      const acctNo = trimmed(a.acctNo);
      const acctSvcr = trimmed(a.acctSvcr);
      const acctType = trimmed(a.acctType);

      if (!acctName) return `${label}：请填写账户名称（AcctNm）`;
      if (acctName.length > 150) return `${label}：账户名称（AcctNm）不能超过 150 字`;
      if (!acctNo) return `${label}：请填写结算账号（Acct）`;
      if (!ACCT_NO_RE.test(acctNo)) return `${label}：结算账号（Acct）须为 1–32 位字母或数字`;
      if (!acctSvcr) return `${label}：请填写开户行行号（AcctSvcr）`;
      if (!BANK_CODE_12_RE.test(acctSvcr)) return `${label}：开户行行号（AcctSvcr）必须为 12 位数字`;

      if (!isSupplyChain && allowedBankSet.size > 0 && !allowedBankSet.has(acctSvcr)) {
        return `${label}：金融机构渠道下开户行行号须与渠道同法人（当前渠道有效行号：${Array.from(allowedBankSet).join("、")}）`;
      }

      const key = `${acctNo}|${acctSvcr}`;
      if (seenKeys.has(key)) {
        return `${label}：同一报文中结算账号与开户行行号重复（${acctNo} / ${acctSvcr}）`;
      }
      seenKeys.add(key);

      if (!isAcctDelete) {
        if (!acctType) {
          return `${label}：非删除操作必须选择账户类型（AcctType）`;
        }
        const fctvDt = trimmed(a.acctFctvDt);
        const dueDt = trimmed(a.acctDueDt);
        if (fctvDt && !ISO_DATE_RE.test(fctvDt)) {
          return `${label}：账户生效日（AcctFctvDt）格式须为 yyyy-MM-dd`;
        }
        if (dueDt && !ISO_DATE_RE.test(dueDt)) {
          return `${label}：账户有效期至（AcctDueDt）格式须为 yyyy-MM-dd`;
        }
        if (fctvDt && dueDt && dueDt < fctvDt) {
          return `${label}：账户有效期至（AcctDueDt）不能早于账户生效日（AcctFctvDt）`;
        }
        if (!isSupplyChain) {
          const agentName = trimmed(a.agentName);
          const agentPhone = trimmed(a.agentPhone);
          const agentDocType = trimmed(a.agentDocType);
          const agentCertiNum = trimmed(a.agentCertiNum);
          if (agentName.length > 200) return `${label}：账户联系人姓名不能超过 200 字`;
          if (agentPhone.length > 20) return `${label}：账户联系人电话不能超过 20 字符`;
          if (Boolean(agentDocType) !== Boolean(agentCertiNum)) {
            return `${label}：账户联系人证件类型与证件号码必须同时填写或同时留空`;
          }
          if (agentCertiNum.length > 20) return `${label}：账户联系人证件号码不能超过 20 字符`;
        } else {
          if (a.autoClsFlag !== "1" && a.autoClsFlag !== "0") {
            return `${label}：供应链平台渠道须选择备用清算路径标识（AutoClsFlag）`;
          }
          if (a.autoClsFlag === "1") {
            backupCountInRequest += 1;
          }
        }
      }
    }

    if (isSupplyChain) {
      if (isAdd && backupCountInRequest !== 1) {
        return `供应链平台新增企业时，必须有且仅有 1 个备用清算路径账户（当前已设为 1 的有 ${backupCountInRequest} 个）`;
      }
      if (isMaintain && matchedEnterprise) {
        const existingActive = channelActiveAccountsByEnterpriseId.get(matchedEnterprise.id) ?? [];
        const existingBackups = existingActive.filter((a) => a.backupClearingFlag === "1");
        if (effectiveOper === "OT01") {
          const totalBackups = existingBackups.length + backupCountInRequest;
          if (totalBackups > 1) {
            return "该企业已有备用清算路径账户，新增账户时备用清算路径标识不能重复设为 1";
          }
          if (existingActive.length === 0 && totalBackups !== 1) {
            return "供应链平台企业必须至少保留 1 个备用清算路径账户";
          }
        } else if (effectiveOper === "OT02") {
          const modifiedFlagByKey = new Map(
            accounts.map((a) => [`${trimmed(a.acctNo)}|${trimmed(a.acctSvcr)}`, a.autoClsFlag]),
          );
          let projectedBackups = 0;
          for (const existing of existingActive) {
            const key = `${existing.accountNo}|${existing.openBankId}`;
            const nextFlag = modifiedFlagByKey.has(key)
              ? modifiedFlagByKey.get(key)
              : existing.backupClearingFlag;
            if (nextFlag === "1") projectedBackups += 1;
          }
          if (projectedBackups > 1) {
            return "供应链平台企业在单个渠道只能保留 1 个备用清算路径账户，修改后将出现多个备用清算账户";
          }
          if (existingActive.length > 0 && projectedBackups === 0) {
            return "供应链平台企业必须保留 1 个备用清算路径账户，不能将唯一备用清算账户取消";
          }
        } else if (effectiveOper === "OT03") {
          const deletingKeys = new Set(
            accounts.map((a) => `${trimmed(a.acctNo)}|${trimmed(a.acctSvcr)}`),
          );
          const remaining = existingActive.filter(
            (a) => !deletingKeys.has(`${a.accountNo}|${a.openBankId}`),
          );
          const deletingBackup = existingBackups.some((a) =>
            deletingKeys.has(`${a.accountNo}|${a.openBankId}`),
          );
          if (deletingBackup && remaining.length > 0) {
            return "供应链平台删除备用清算路径账户前，必须先删除该企业在本渠道下的所有其他结算账户";
          }
        }
      }
    }
  }

  if (showLegalRep) {
    const repName = trimmed(legalRep.legalRepName);
    const docTp = trimmed(legalRep.legalRepDocType);
    const docNb = trimmed(legalRep.legalRepDocNo);
    const anyRep = Boolean(repName || docTp || docNb);
    if (isSubModify && subChangeCategory === "SC05" && !anyRep) {
      return "SC05 法定代表人修改（OT02）至少填写姓名或完整证件信息";
    }
    if (repName.length > 200) {
      return "法定代表人姓名（Name）长度不能超过 200 字";
    }
    if (Boolean(docTp) !== Boolean(docNb)) {
      return "法定代表人证件类型（DocTp）与证件号码（DocNb）必须同时填写或同时留空";
    }
    if (docNb.length > 20) {
      return "法定代表人证件号码（DocNb）长度不能超过 20 字符";
    }
  }

  if (showAttachments) {
    const list = Array.isArray(attachments) ? attachments : [];
    if (isSubModify && subChangeCategory === "SC06" && list.length === 0) {
      return "SC06 附件维护（OT02）请至少填写一条附件（类型与 32 位批次号）";
    }
    for (let i = 0; i < list.length; i += 1) {
      const att = list[i] ?? {};
      const label = `附件 #${i + 1}`;
      const attType = trimmed(att.attType);
      const attBtNo = trimmed(att.attBtNo);
      if (!attType) return `${label}：请选择附件类型（AttType）`;
      if (!ATT_BATCH_NO_RE.test(attBtNo)) {
        return `${label}：附件批次号（AttBtNo）必须为 32 位字母或数字`;
      }
    }
  }

  return "";
}

/**
 * 构造发送给 `/api/business-entities/uplink/mem007` 的干净载荷（按维护类型和渠道规则剥离无关字段）。
 */
export function buildMem007Payload({
  channelCode,
  isSupplyChain = false,
  applyDate,
  changeCategory,
  subChangeCategory,
  subOperType,
  note,
  corp,
  prop,
  rating,
  acctOperTp,
  accounts,
  legalRep,
  attachments,
}) {
  const isAdd = changeCategory === "CC00";
  const isMaintain = changeCategory === "CC01";
  const isSubModify = isMaintain && subOperType === "OT02";
  const showFullCorpAttr = isAdd || (isSubModify && subChangeCategory === "SC01");
  const showCorpProp = isAdd || (isSubModify && subChangeCategory === "SC02");
  const showCorpRating = isAdd || (isSubModify && subChangeCategory === "SC03");
  const showAccounts = isAdd || (isSubModify && subChangeCategory === "SC04");
  const showLegalRep = isAdd || (isSubModify && subChangeCategory === "SC05");
  const showAttachments = isAdd || (isSubModify && subChangeCategory === "SC06");
  const effectiveAcctOper = isAdd ? "OT01" : acctOperTp;
  const isAcctDelete = isMaintain && effectiveAcctOper === "OT03";

  return {
    channelCode: trimmed(channelCode),
    applyDate: trimmed(applyDate) || undefined,
    changeCategory,
    subChangeCategory: isMaintain ? subChangeCategory : undefined,
    subOperType: isMaintain ? subOperType : undefined,
    note: trimmed(note) || undefined,
    socCode: trimmed(corp.socCode),
    ...(showFullCorpAttr
      ? {
          customerName: trimmed(corp.customerName),
          lccCode: trimmed(corp.lccCode) || undefined,
          leiCode: trimmed(corp.leiCode) || undefined,
          email: trimmed(corp.email) || undefined,
          registeredAddress: trimmed(corp.registeredAddress) || undefined,
          mainBusinessAddress: trimmed(corp.mainBusinessAddress) || undefined,
        }
      : {}),
    ...(showCorpProp ? prop : {}),
    ...(showCorpRating ? rating : {}),
    ...(showAccounts
      ? {
          accounts: (accounts ?? []).map((a) => ({
            acctOperTp: effectiveAcctOper,
            acctName: trimmed(a.acctName),
            acctNo: trimmed(a.acctNo),
            acctSvcr: trimmed(a.acctSvcr),
            acctType: trimmed(a.acctType) || undefined,
            ...(isAcctDelete
              ? {}
              : {
                  acctFctvDt: trimmed(a.acctFctvDt) || undefined,
                  acctDueDt: trimmed(a.acctDueDt) || undefined,
                  ...(isSupplyChain
                    ? { autoClsFlag: a.autoClsFlag }
                    : {
                        agentName: trimmed(a.agentName) || undefined,
                        agentPhone: trimmed(a.agentPhone) || undefined,
                        agentDocType: trimmed(a.agentDocType) || undefined,
                        agentCertiNum: trimmed(a.agentCertiNum) || undefined,
                      }),
                }),
          })),
        }
      : {}),
    ...(showLegalRep ? legalRep : {}),
    ...(showAttachments ? { attachments } : {}),
  };
}
