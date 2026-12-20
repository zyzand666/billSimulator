const CHANGE_TYPE_OPTIONS = [
  { value: "AT02", label: "AT02 修改" },
  { value: "AT01", label: "AT01 新增" },
];

const CHANNEL_TYPE_OPTIONS = [
  { value: "MT01", label: "MT01 银行" },
  { value: "MT02", label: "MT02 非银行" },
  { value: "MT03", label: "MT03 资管类" },
  { value: "MT04", label: "MT04 存托类" },
  { value: "MT05", label: "MT05 供应链平台" },
  { value: "MT06", label: "MT06 B2B 平台" },
];

const CHANNEL_STATUS_OPTIONS = [
  { value: "ST01", label: "ST01 有效" },
  { value: "ST02", label: "ST02 停用" },
];

const CLEARING_MODE_OPTIONS = [
  { value: "", label: "不下发" },
  { value: "CLE001", label: "CLE001 模式一（人行清算账户）" },
  { value: "CLE002", label: "CLE002 模式二（票交所资金账户-法人渠道）" },
  { value: "CLE003", label: "CLE003 模式三（票交所资金账户-资管类渠道）" },
];

const SETTLE_CONFIRM_OPTIONS = [
  { value: "", label: "不下发" },
  { value: "1", label: "1 有" },
  { value: "2", label: "2 无" },
];

const RELATION_TYPE_OPTIONS = [
  { value: "CC00", label: "CC00 新增承接关系" },
  { value: "CC01", label: "CC01 变更承接关系" },
  { value: "CC02", label: "CC02 撤销承接关系" },
];

export const BRANCH_TYPE_OPTIONS = [
  { value: "1", label: "1 中央银行" },
  { value: "2", label: "2 银行业机构" },
  { value: "3", label: "3 非银行金融机构" },
  { value: "4", label: "4 非法人产品" },
  { value: "5", label: "5 虚拟资管参与者" },
  { value: "6", label: "6 非金融机构" },
  { value: "7", label: "7 存托类非法人产品" },
  { value: "8", label: "8 存托类虚拟系统参与者" },
];

/**
 * 严格对齐《中国票据业务系统直连接口规范 V1.4·概述分册·附录2：基础数据清单（CDS00005）》。
 */
export const BRANCH_CLASS_OPTIONS = [
  { value: "101", label: "101 中国人民银行" },
  { value: "201", label: "201 政策性银行" },
  { value: "202", label: "202 国有商业银行" },
  { value: "203", label: "203 股份制商业银行" },
  { value: "204", label: "204 外资银行" },
  { value: "205", label: "205 城市商业银行" },
  { value: "206", label: "206 农商行和农合行" },
  { value: "207", label: "207 村镇银行" },
  { value: "208", label: "208 农村信用社" },
  { value: "301", label: "301 财务公司" },
  { value: "302", label: "302 信托投资公司" },
  { value: "303", label: "303 保险公司" },
  { value: "304", label: "304 证券公司" },
  { value: "305", label: "305 基金公司" },
  { value: "306", label: "306 金融资产管理公司" },
  { value: "307", label: "307 私募基金公司" },
  { value: "308", label: "308 汽车金融公司" },
  { value: "309", label: "309 保险公司的资产管理公司" },
  { value: "310", label: "310 证券公司的资产管理公司" },
  { value: "311", label: "311 基金公司的资产管理公司" },
  { value: "312", label: "312 特许参与者" },
  { value: "401", label: "401 商业银行理财产品" },
  { value: "402", label: "402 证券公司的资产管理产品" },
  { value: "403", label: "403 信托公司金融产品" },
  { value: "404", label: "404 保险公司的保险产品" },
  { value: "405", label: "405 保险资产管理公司的资管产品" },
  { value: "406", label: "406 基金" },
  { value: "407", label: "407 私募基金" },
  { value: "408", label: "408 基金公司的特定客户资产管理业务" },
  { value: "409", label: "409 社保基金" },
  { value: "410", label: "410 其他基金" },
  { value: "411", label: "411 其他非法人产品" },
  { value: "412", label: "412 证券资管公司的资管产品" },
  { value: "413", label: "413 基金资管公司的资管产品" },
  { value: "501", label: "501 商业银行资管" },
  { value: "502", label: "502 证券公司资管" },
  { value: "503", label: "503 基金公司资管" },
  { value: "504", label: "504 基金子公司资管" },
  { value: "505", label: "505 私募基金公司资管" },
  { value: "506", label: "506 信托资管" },
  { value: "507", label: "507 保险公司资管" },
  { value: "508", label: "508 保险资管公司资管" },
  { value: "509", label: "509 社保基金资管" },
  { value: "510", label: "510 其他资管" },
  { value: "511", label: "511 证券资管公司资管" },
  { value: "601", label: "601 社保基金理事会" },
  { value: "602", label: "602 公积金中心" },
  { value: "603", label: "603 小额贷款公司" },
  { value: "604", label: "604 融资租赁公司" },
  { value: "605", label: "605 其他非金融机构" },
  { value: "701", label: "701 国有商业银行存托产品" },
  { value: "702", label: "702 股份制商业银行存托产品" },
  { value: "703", label: "703 外资银行存托产品" },
  { value: "704", label: "704 城市商业银行存托产品" },
  { value: "705", label: "705 民营银行存托产品" },
  { value: "706", label: "706 农商行和农合行存托产品" },
  { value: "707", label: "707 其他农村金融机构存托产品" },
  { value: "708", label: "708 证券公司存托产品" },
  { value: "709", label: "709 其他存托产品" },
  { value: "801", label: "801 国有商业银行存托" },
  { value: "802", label: "802 股份制商业银行存托" },
  { value: "803", label: "803 外资银行存托" },
  { value: "804", label: "804 城市商业银行存托" },
  { value: "805", label: "805 民营银行存托" },
  { value: "806", label: "806 农商行和农合行存托" },
  { value: "807", label: "807 其他农村金融机构存托" },
  { value: "808", label: "808 证券公司存托" },
  { value: "809", label: "809 其他存托" },
];

const PROVINCE_CODE_OPTIONS = [
  { value: "11", label: "11 北京市" },
  { value: "12", label: "12 天津市" },
  { value: "13", label: "13 河北省" },
  { value: "14", label: "14 山西省" },
  { value: "15", label: "15 内蒙古自治区" },
  { value: "21", label: "21 辽宁省" },
  { value: "22", label: "22 吉林省" },
  { value: "23", label: "23 黑龙江省" },
  { value: "31", label: "31 上海市" },
  { value: "32", label: "32 江苏省" },
  { value: "33", label: "33 浙江省" },
  { value: "34", label: "34 安徽省" },
  { value: "35", label: "35 福建省" },
  { value: "36", label: "36 江西省" },
  { value: "37", label: "37 山东省" },
  { value: "41", label: "41 河南省" },
  { value: "42", label: "42 湖北省" },
  { value: "43", label: "43 湖南省" },
  { value: "44", label: "44 广东省" },
  { value: "45", label: "45 广西壮族自治区" },
  { value: "46", label: "46 海南省" },
  { value: "50", label: "50 重庆市" },
  { value: "51", label: "51 四川省" },
  { value: "52", label: "52 贵州省" },
  { value: "53", label: "53 云南省" },
  { value: "54", label: "54 西藏自治区" },
  { value: "61", label: "61 陕西省" },
  { value: "62", label: "62 甘肃省" },
  { value: "63", label: "63 青海省" },
  { value: "64", label: "64 宁夏回族自治区" },
  { value: "65", label: "65 新疆维吾尔自治区" },
  { value: "71", label: "71 台湾省" },
  { value: "81", label: "81 香港特别行政区" },
  { value: "82", label: "82 澳门特别行政区" },
];

const CORPORATE_CLASS_OPTIONS = [
  { value: "CC00", label: "CC00 法人（含虚拟资管参与者）" },
  { value: "CC01", label: "CC01 分支机构" },
  { value: "CC02", label: "CC02 非法人产品" },
];

const BRANCH_STATUS_OPTIONS = [
  { value: "ST01", label: "ST01 有效" },
  { value: "ST02", label: "ST02 停用" },
  { value: "ST03", label: "ST03 已注销" },
];

const OPERATOR_TYPE_OPTIONS = [
  { value: "OT01", label: "OT01 场务操作" },
  { value: "OT02", label: "OT02 业务办理渠道" },
];

const ALSO_BROADCAST_OPTIONS = [
  { value: "true", label: "是 · 同步全市场广播 MEM.002.002（999999，推荐）" },
  { value: "false", label: "否 · 仅定向发送 MEM.005.002 给所属渠道" },
];

const MEM004_ALSO_CANCEL_OPTIONS = [
  { value: "true", label: "是 · 生效时同步广播 MEM.002.002 注销被承接机构（ST03，推荐）" },
  { value: "false", label: "否 · 仅广播 MEM.004.002 承接关系" },
];

/**
 * 按《业务主体分册》2.3.1：MEM.003.002 仅同步机构参与者操作员用户（UT04）且用户身份为交易员（UR01）。
 */
export const TRADER_USER_TYPE_OPTIONS = [
  { value: "UT04", label: "UT04 机构操作员" },
];

const USER_ROLE_OPTIONS = [
  { value: "UR01", label: "UR01 交易员" },
];

const USER_STATUS_OPTIONS = [
  { value: "US01", label: "US01 正常（有效）" },
  { value: "US02", label: "US02 禁用（停用）" },
  { value: "US03", label: "US03 锁定" },
  { value: "US04", label: "US04 注销" },
];

const OPTIONAL_USER_STATUS_OPTIONS = [
  { value: "", label: "不下发" },
  ...USER_STATUS_OPTIONS,
];

const YON_OPTIONS = [
  { value: "", label: "不下发" },
  { value: "1", label: "1 公开" },
  { value: "0", label: "0 不公开" },
];

const PLATFORM_CHANNEL_TYPES = new Set(["MT05", "MT06", "SUPPLY_CHAIN", "B2B"]);

const MESSAGE_CODE_BY_KIND = {
  channel: "MEM.001.002",
  branch: "MEM.002.002",
  trader: "MEM.003.002",
  relation: "MEM.004.002",
  branchUnicast: "MEM.005.002",
};

const DIGIT_6_RE = /^[0-9]{6}$/;
const DIGIT_9_RE = /^[0-9]{9}$/;
const DIGIT_12_RE = /^[0-9]{12}$/;
const DIGIT_21_RE = /^[0-9]{21}$/;
const DIGIT_1_RE = /^[0-9]$/;
const SOC_CODE_RE = /^[A-Za-z0-9-]{18}$/;
const LEI_CODE_RE = /^[A-Za-z0-9]{20}$/;
const ALNUM_10_RE = /^[A-Za-z0-9]{1,10}$/;
const ALNUM_32_RE = /^[A-Za-z0-9]{1,32}$/;
const DIGIT_HYPHEN_20_RE = /^[-0-9]{1,20}$/;
const REG_CAP_RE = /^(\d{1,13})(\.\d{1,2})?$/;
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const CHINESE_RE = /[\u4e00-\u9fa5]/;

function trimmed(value) {
  return String(value ?? "").trim();
}

function pad(value) {
  return String(value).padStart(2, "0");
}

function nowInput(baseDate) {
  const now = new Date();
  return `${baseDate}T${pad(now.getHours())}:${pad(now.getMinutes())}`;
}

function normalizeChannelTypeCode(channelType) {
  if (channelType && /^MT0[1-6]$/.test(channelType)) return channelType;
  if (channelType === "NON_BANK") return "MT02";
  if (channelType === "SUPPLY_CHAIN") return "MT05";
  if (channelType === "B2B") return "MT06";
  return "MT01";
}

function isChannelActiveRecord(channel) {
  const s = channel?.channelStatus;
  return s === "ACTIVE" || s === "ST01";
}

function isPlatformChannelType(channelType) {
  return PLATFORM_CHANNEL_TYPES.has(channelType);
}

function isBankChannelType(channelType) {
  return (
    channelType === "MT01" ||
    channelType === "MT02" ||
    channelType === "BANK" ||
    channelType === "NON_BANK"
  );
}

function clearingModeOptionsForChannelType(channelType) {
  if (isPlatformChannelType(channelType)) {
    return [{ value: "", label: "不下发（平台类不填）" }];
  }
  if (isBankChannelType(channelType)) {
    return CLEARING_MODE_OPTIONS.filter(
      (opt) => opt.value === "CLE001" || opt.value === "CLE002",
    );
  }
  if (channelType === "MT03") {
    return CLEARING_MODE_OPTIONS.filter(
      (opt) => opt.value === "" || opt.value === "CLE003",
    );
  }
  return CLEARING_MODE_OPTIONS;
}

function defaultBranchClassForType(branchType) {
  const map = {
    "1": "101",
    "2": "202",
    "3": "301",
    "4": "401",
    "5": "501",
    "6": "601",
    "7": "701",
    "8": "801",
  };
  return map[branchType] ?? "202";
}

function isProductBranchType(branchType) {
  return branchType === "4" || branchType === "7";
}

function isVirtualBranchType(branchType) {
  return branchType === "5" || branchType === "8";
}

function corporateClassOptionsForBranchType(branchType) {
  if (isProductBranchType(branchType)) {
    return CORPORATE_CLASS_OPTIONS.filter((opt) => opt.value === "CC02");
  }
  if (isVirtualBranchType(branchType)) {
    return CORPORATE_CLASS_OPTIONS.filter((opt) => opt.value === "CC00");
  }
  return CORPORATE_CLASS_OPTIONS.filter((opt) => opt.value !== "CC02");
}

function normalizeCorporateClassForBranchType(branchType, currentCorpClass) {
  if (isProductBranchType(branchType)) return "CC02";
  if (isVirtualBranchType(branchType)) return "CC00";
  if (currentCorpClass === "CC01") return "CC01";
  return "CC00";
}

function isProductBranchValues(values) {
  return isProductBranchType(values?.branchType) || values?.corporateClass === "CC02";
}

function isActiveBranchRecord(branch) {
  const status = branch?.branchStatus ?? branch?.participantStatus;
  return status === "ST01" || status === "ACTIVE" || status === "PS01";
}

function isActiveTraderRecord(trader) {
  return trader?.userStatus === "US01" || trader?.userStatus === "ACTIVE";
}

function normalizeBranchStatusForForm(status) {
  if (status === "ACTIVE" || status === "PS01") return "ST01";
  if (status === "INACTIVE" || status === "PS02") return "ST02";
  if (status === "CANCELED" || status === "PS03") return "ST03";
  return status || "ST01";
}

function normalizeOptionalBranchStatusForForm(status, branchType) {
  if (!status) {
    return branchType === "5" ? "" : "ST01";
  }
  return normalizeBranchStatusForForm(status);
}

function normalizeUserStatusForForm(status) {
  if (status === "ACTIVE") return "US01";
  if (status === "INACTIVE") return "US02";
  if (status === "CANCELED") return "US04";
  return status || "US01";
}

function normalizeRelationRecord(rel) {
  if (!rel || typeof rel !== "object") return null;
  const pick = (...keys) => {
    for (const k of keys) {
      if (rel[k] !== undefined && rel[k] !== null && rel[k] !== "") return rel[k];
    }
    return "";
  };
  const originalParticipantCode = String(
    pick("original_participant_code", "ORIGINAL_PARTICIPANT_CODE", "originalParticipantCode"),
  ).trim();
  const currentParticipantCode = String(
    pick("current_participant_code", "CURRENT_PARTICIPANT_CODE", "currentParticipantCode"),
  ).trim();
  const relationStatus = String(
    pick("relation_status", "RELATION_STATUS", "relationStatus"),
  ).trim();
  const effectiveDateRaw = String(
    pick("effective_date", "EFFECTIVE_DATE", "effectiveDate"),
  ).trim();
  if (!originalParticipantCode || !currentParticipantCode) return null;
  return {
    originalParticipantCode,
    currentParticipantCode,
    relationStatus: relationStatus || "ACTIVE",
    effectiveDate: effectiveDateRaw ? effectiveDateRaw.slice(0, 10) : "",
  };
}

function createsRelationCycle(activeRelations, original, current) {
  const visited = new Set([current]);
  let frontier = [current];
  for (let depth = 0; depth < 12 && frontier.length > 0; depth += 1) {
    const nextFrontier = [];
    for (const node of frontier) {
      for (const rel of activeRelations) {
        if (rel.originalParticipantCode !== node) continue;
        const next = rel.currentParticipantCode;
        if (next === original) return true;
        if (next && !visited.has(next)) {
          visited.add(next);
          nextFrontier.push(next);
        }
      }
    }
    frontier = nextFrontier;
  }
  return false;
}

function targetLabel(target) {
  const suffix =
    target.internal === true ? "内" : target.internal === false ? "外" : "";
  return `${target.channelCode} · ${target.channelName}（${target.participantCount ?? 0}）${suffix}`;
}

function targetDefaults(target) {
  if (!target) {
    return {
      channelCode: "",
      channelName: "",
      channelType: "MT01",
      channelStatus: "ST01",
      socCode: "",
      clearingBankCode: "",
      clearingMode: "CLE001",
      settlementConfirmation: "",
    };
  }
  const channelType = normalizeChannelTypeCode(target.channelType);
  const platform = isPlatformChannelType(channelType);
  const bank = isBankChannelType(channelType);
  let clearingMode = platform ? "" : target.clearingMode ?? "";
  if (bank && clearingMode === "CLE003") {
    clearingMode = "CLE001";
  } else if (channelType === "MT03" && clearingMode && clearingMode !== "CLE003") {
    clearingMode = "CLE003";
  }
  return {
    channelCode: target.channelCode ?? "",
    channelName: target.channelName ?? "",
    channelType,
    channelStatus:
      target.channelStatus === "ACTIVE" || target.channelStatus === "ST01"
        ? "ST01"
        : "ST02",
    socCode: platform ? target.socCode ?? "" : "",
    clearingBankCode: bank ? target.clearingBankCode ?? "" : "",
    clearingMode,
    settlementConfirmation:
      clearingMode === "CLE002" ? target.settlementConfirmation ?? "" : "",
  };
}

function branchDefaults(branch) {
  if (!branch) {
    return {
      channelCode: "",
      participantCode: "",
      participantBusinessCode: "",
      branchType: "2",
      branchClass: "202",
      fullNameZh: "",
      fullNameEn: "",
      shortNameZh: "",
      shortNameEn: "",
      socCode: "",
      provinceCode: "31",
      corporateClass: "CC00",
      branchLevel: "1",
      branchStatus: "ST01",
      transactionAccountStatus: "ST01",
      custodyAccountStatus: "ST01",
      productBeginDate: "",
      productEndDate: "",
      registeredCapital: "",
      systemBankCode: "",
      ecdsAcctSvcr: "",
      ecdsAcctId: "",
      branchAccountSvcr: "",
      branchAccountName: "",
      branchAccountId: "",
      transactionAccountId: "",
      custodyAccountId: "",
      fundAccountNo: "",
      nonBankAcctSvcr: "",
      nonBankWithdrawalAcctName: "",
      nonBankWithdrawalAcctId: "",
      legalRepresentative: "法定代表人",
      contactName: "场务联系人",
      contactPhone: "021-88880000",
      fax: "021-88880001",
      postCode: "200120",
      address: "上海市浦东新区",
      leiCode: "",
      note: "",
      admin1Id: "",
      admin1Name: "",
      admin1Status: "",
      admin2Id: "",
      admin2Name: "",
      admin2Status: "",
    };
  }
  const branchType =
    branch.branchType && /^[1-8]$/.test(branch.branchType) ? branch.branchType : "2";
  const rawCorporateClass =
    branch.corporateClass && /^CC0[0-2]$/.test(branch.corporateClass)
      ? branch.corporateClass
      : "CC00";
  const corporateClass = normalizeCorporateClassForBranchType(branchType, rawCorporateClass);
  const isProductBranch = isProductBranchType(branchType) || corporateClass === "CC02";
  const isVirtualAsset = branchType === "5";
  return {
    channelCode: branch.businessChannelCode ?? "",
    participantCode: branch.participantCode ?? "",
    participantBusinessCode: branch.participantBusinessCode ?? "",
    branchType,
    branchClass:
      branch.branchClass &&
      /^[0-9]{3}$/.test(branch.branchClass) &&
      branch.branchClass.startsWith(branchType)
        ? branch.branchClass
        : defaultBranchClassForType(branchType),
    fullNameZh: branch.fullNameZh ?? "",
    fullNameEn: branch.fullNameEn ?? "",
    shortNameZh: branch.shortNameZh ?? branch.fullNameZh ?? "",
    shortNameEn: branch.shortNameEn ?? "",
    socCode: branch.socCode ?? "",
    provinceCode:
      branch.provinceCode && /^[0-9]{2}$/.test(branch.provinceCode)
        ? branch.provinceCode
        : "31",
    corporateClass,
    branchLevel:
      branch.branchLevel && /^[0-9]$/.test(branch.branchLevel)
        ? branch.branchLevel
        : "1",
    branchStatus: normalizeBranchStatusForForm(branch.branchStatus),
    transactionAccountStatus: normalizeOptionalBranchStatusForForm(
      branch.transactionAccountStatus,
      branchType,
    ),
    custodyAccountStatus: normalizeOptionalBranchStatusForForm(
      branch.custodyAccountStatus,
      branchType,
    ),
    productBeginDate:
      isProductBranch && branch.productBeginDate
        ? String(branch.productBeginDate).slice(0, 10)
        : "",
    productEndDate:
      isProductBranch && branch.productEndDate
        ? String(branch.productEndDate).slice(0, 10)
        : "",
    registeredCapital:
      branch.registeredCapital === null || branch.registeredCapital === undefined
        ? ""
        : String(branch.registeredCapital),
    systemBankCode: branch.systemBankCode ?? "",
    ecdsAcctSvcr: branch.ecdsAcctSvcr ?? "",
    ecdsAcctId: branch.ecdsAcctId ?? "",
    branchAccountSvcr: branch.branchAccountSvcr ?? branch.systemBankCode ?? "",
    branchAccountName: branch.branchAccountName ?? "",
    branchAccountId: branch.branchAccountId ?? "",
    transactionAccountId: isVirtualAsset ? "" : branch.transactionAccountId ?? "",
    custodyAccountId: isVirtualAsset ? "" : branch.custodyAccountId ?? "",
    fundAccountNo: branch.fundAccountNo ?? "",
    nonBankAcctSvcr: branch.nonBankAcctSvcr ?? "",
    nonBankWithdrawalAcctName: branch.nonBankWithdrawalAcctName ?? "",
    nonBankWithdrawalAcctId: branch.nonBankWithdrawalAcctId ?? "",
    legalRepresentative: branch.legalRepresentative || "法定代表人",
    contactName: branch.contactName || "场务联系人",
    contactPhone: branch.contactPhone || "021-88880000",
    fax: branch.fax || "021-88880001",
    postCode: branch.postCode || "200120",
    address: branch.address || "上海市浦东新区",
    leiCode: branch.leiCode ?? "",
    note: branch.note ?? "",
    admin1Id: branch.admin1Id ?? "",
    admin1Name: branch.admin1Name ?? "",
    admin1Status: branch.admin1Status
      ? normalizeUserStatusForForm(branch.admin1Status)
      : "",
    admin2Id: branch.admin2Id ?? "",
    admin2Name: branch.admin2Name ?? "",
    admin2Status: branch.admin2Status
      ? normalizeUserStatusForForm(branch.admin2Status)
      : "",
  };
}

function traderDefaults(trader) {
  if (!trader) {
    return {
      branchRef: "",
      channelCode: "",
      participantCode: "",
      userId: "",
      userName: "",
      userType: "UT04",
      userRole: "UR01",
      userStatus: "US01",
      telephone: "",
      mobile: "",
      mobilePublicFlag: "",
      personalized: "",
      email: "",
      address: "",
      note1: "",
      note2: "",
    };
  }
  const mobile = trader.mobile ?? "";
  return {
    branchRef: `${trader.businessChannelCode}:${trader.participantCode}`,
    channelCode: trader.businessChannelCode ?? "",
    participantCode: trader.participantCode ?? "",
    userId: trader.userId ?? "",
    userName: trader.userName ?? "",
    userType: "UT04",
    userRole: "UR01",
    userStatus: normalizeUserStatusForForm(trader.userStatus),
    telephone: trader.telephone ?? "",
    mobile,
    mobilePublicFlag: trimmed(mobile) ? trader.mobilePublicFlag ?? "" : "",
    personalized: trader.personalized ?? "",
    email: trader.email ?? "",
    address: trader.address ?? "",
    note1: trader.note1 ?? "",
    note2: trader.note2 ?? "",
  };
}

/**
 * 构造 MEM001–MEM005 业务主体通知页面发起弹窗的字段定义。
 *
 * @param {"channel"|"branch"|"trader"|"relation"|"branchUnicast"} kind 通知类型。
 * @param {object} context 候选上下文（targets / channels / branches / traders / relations）。
 * @param {string} businessDate 当前票交所业务日期，必填。
 * @returns {object} 可直接交给 `askForm` 的对话框配置。
 */
export function subjectNotificationDialog(
  kind,
  context = {},
  businessDate,
) {
  if (!businessDate) {
    throw new Error("票交所业务日期尚未加载，请稍后重试");
  }
  const targets = Array.isArray(context)
    ? context
    : Array.isArray(context?.targets)
      ? context.targets
      : [];
  const allChannels = Array.isArray(context?.channels)
    ? context.channels.filter(
        (c) => c.channelCode && c.channelCode !== "000000" && c.channelType !== "EXCHANGE",
      )
    : [];
  const allBranches = Array.isArray(context?.branches)
    ? context.branches.filter((b) => b.businessChannelCode !== "000000")
    : [];
  const allTraders = Array.isArray(context?.traders) ? context.traders : [];
  const allRelations = (Array.isArray(context?.relations) ? context.relations : [])
    .map(normalizeRelationRecord)
    .filter(Boolean);
  const activeRelations = allRelations.filter((r) => r.relationStatus === "ACTIVE");

  const activeChannelCodeSet = new Set([
    ...targets.map((t) => t.channelCode),
    ...allChannels.filter(isChannelActiveRecord).map((c) => c.channelCode),
  ]);
  const nonPlatformTargets = targets.filter(
    (t) => !isPlatformChannelType(t.channelType),
  );
  const nonPlatformChannelCodes = new Set(
    nonPlatformTargets.map((t) => t.channelCode),
  );
  const baseDate = businessDate;
  const preferredChannel =
    targets.find((target) => !target.internal) ?? targets[0];
  const preferredNonPlatformChannel =
    nonPlatformTargets.find((target) => !target.internal) ??
    nonPlatformTargets[0] ??
    preferredChannel;
  const activeBranches = allBranches.filter(isActiveBranchRecord);
  const preferredBranch =
    activeBranches.find((b) => nonPlatformChannelCodes.has(b.businessChannelCode)) ??
    activeBranches[0] ??
    allBranches.find((b) => nonPlatformChannelCodes.has(b.businessChannelCode)) ??
    allBranches[0] ??
    null;

  if (kind === "channel") {
    const channelTargetList = [...targets];
    const seenCodes = new Set(targets.map((t) => t.channelCode));
    for (const ch of allChannels) {
      if (!seenCodes.has(ch.channelCode)) {
        seenCodes.add(ch.channelCode);
        channelTargetList.push({
          channelCode: ch.channelCode,
          channelName: ch.channelName,
          channelType: normalizeChannelTypeCode(ch.channelType),
          channelStatus: isChannelActiveRecord(ch) ? "ST01" : "ST02",
          socCode: ch.socCode,
          clearingBankCode: ch.clearingBankCode,
          clearingMode: ch.clearingMode,
          settlementConfirmation: ch.settlementConfirmation,
          internal:
            typeof ch.internalFlag === "boolean" ? ch.internalFlag : undefined,
          participantCount: allBranches.filter(
            (b) => b.businessChannelCode === ch.channelCode && isActiveBranchRecord(b),
          ).length,
        });
      }
    }
    const existingChannelCodeSet = new Set(channelTargetList.map((t) => t.channelCode));
    const defaults = targetDefaults(preferredChannel);
    return {
      eyebrow: "MEM.001.002 · 全市场广播（999999）",
      title: "广播 MEM001 业务办理渠道信息通知",
      message:
        "场务新增或修改业务办理渠道后，按《业务主体分册》向全市场所有直连渠道广播（接收方固定 999999）。",
      note:
        "报文传输头 ReceiverID / OrigReceiver 固定为 999999，不再选择单一接收方。提交后将同事务更新本机渠道主数据，并按去重后的外部回调地址扇出下行任务。",
      footerHint: "全市场广播 999999 · 同事务同步本机主数据并扇出外部回调",
      wide: true,
      confirmLabel: "广播发送 MEM001",
      validate: (values) => {
        const code = trimmed(values.channelCode);
        if (!DIGIT_6_RE.test(code)) {
          return "被变更渠道代码（MbrId）必须为 6 位数字";
        }
        if (code === "000000" || code === "999999") {
          return "票交所代码 000000 和广播代码 999999 不允许作为业务办理渠道维护";
        }
        if (values.changeType === "AT01" && existingChannelCodeSet.has(code)) {
          return `渠道 ${code} 已存在，AT01 新增不可重复创建，请改用 AT02 修改`;
        }
        if (values.changeType === "AT02" && !existingChannelCodeSet.has(code)) {
          return `渠道 ${code} 尚未登记，AT02 修改不可操作不存在的渠道，请改用 AT01 新增`;
        }
        const name = trimmed(values.channelName);
        if (name.length > 150) {
          return "渠道名称（MbrNm）长度不能超过 150 字";
        }
        const soc = trimmed(values.socCode);
        if (isPlatformChannelType(values.channelType) && !SOC_CODE_RE.test(soc)) {
          return "统一社会信用代码（SocCode）必须为 18 位字母、数字或短横线";
        }
        const bankCode = trimmed(values.clearingBankCode);
        if (isBankChannelType(values.channelType) && !DIGIT_12_RE.test(bankCode)) {
          return "清算行号（MbrAcctSvcr）必须为 12 位数字";
        }
        return null;
      },
      fields: [
        {
          name: "presetChannel",
          label: "从已有渠道快捷预填",
          defaultValue: preferredChannel?.channelCode ?? "",
          required: false,
          options: [
            { value: "", label: "手动填写（AT01 新增渠道时使用）" },
            ...channelTargetList.map((target) => ({
              value: target.channelCode,
              label: targetLabel(target),
            })),
          ],
          onChange: (value) => {
            if (!value) {
              return { changeType: "AT01", ...targetDefaults(null) };
            }
            const selected = channelTargetList.find((t) => t.channelCode === value);
            return { changeType: "AT02", ...targetDefaults(selected) };
          },
          hint: "仅用于预填下方被变更渠道内容（MbrId），不影响广播接收方（固定 999999）。",
          section: "变更渠道与类型",
          fullWidth: true,
        },
        {
          name: "channelCode",
          label: "被变更渠道代码（MbrId）",
          defaultValue: defaults.channelCode,
          placeholder: "6 位数字渠道代码",
          hint: "AT01 新增时可直接填写新的 6 位渠道代码。",
          section: "变更渠道与类型",
        },
        {
          name: "changeType",
          label: "变更类型",
          defaultValue: preferredChannel ? "AT02" : "AT01",
          options: CHANGE_TYPE_OPTIONS,
          section: "变更渠道与类型",
        },
        {
          name: "effectiveTime",
          label: "变更时间",
          defaultValue: nowInput(baseDate),
          type: "datetime-local",
          hint: "默认当天当前时间，可按需调整",
          section: "变更渠道与类型",
        },
        {
          name: "channelName",
          label: "渠道名称（MbrNm）",
          defaultValue: defaults.channelName,
          placeholder: "报文中 MbrNm 字段，最多 150 字",
          section: "渠道主数据",
        },
        {
          name: "channelType",
          label: "渠道类别（MbrTp）",
          defaultValue: defaults.channelType,
          options: CHANNEL_TYPE_OPTIONS,
          onChange: (value, current) => {
            if (isPlatformChannelType(value)) {
              return {
                clearingBankCode: "",
                clearingMode: "",
                settlementConfirmation: "",
              };
            }
            if (value === "MT03") {
              return {
                socCode: "",
                clearingBankCode: "",
                clearingMode: "CLE003",
                settlementConfirmation: "",
              };
            }
            if (value === "MT04") {
              const keepMode = current?.clearingMode || "";
              return {
                socCode: "",
                clearingBankCode: "",
                clearingMode: keepMode,
                settlementConfirmation:
                  keepMode === "CLE002" ? current?.settlementConfirmation || "2" : "",
              };
            }
            // MT01 / MT02 银行或非银
            const nextMode =
              current?.clearingMode === "CLE001" || current?.clearingMode === "CLE002"
                ? current.clearingMode
                : "CLE001";
            return {
              socCode: "",
              clearingMode: nextMode,
              settlementConfirmation:
                nextMode === "CLE002" ? current?.settlementConfirmation || "2" : "",
            };
          },
          section: "渠道主数据",
        },
        {
          name: "channelStatus",
          label: "渠道状态（MbrSts）",
          defaultValue: defaults.channelStatus,
          options: CHANNEL_STATUS_OPTIONS,
          section: "渠道主数据",
        },
        {
          name: "socCode",
          label: "统一社会信用代码",
          defaultValue: defaults.socCode,
          required: (values) => isPlatformChannelType(values.channelType),
          disabled: (values) => !isPlatformChannelType(values.channelType),
          placeholder: "18 位，仅 MT05 供应链 / MT06 B2B 平台填写",
          hint: "仅供应链平台/B2B 平台必填，其余类别自动禁用。",
          section: "清算信息",
        },
        {
          name: "clearingBankCode",
          label: "清算行号（MbrAcctSvcr）",
          defaultValue: defaults.clearingBankCode,
          required: (values) => isBankChannelType(values.channelType),
          disabled: (values) => !isBankChannelType(values.channelType),
          placeholder: "12 位支付系统行号（仅 MT01 银行 / MT02 非银必填）",
          hint: "仅银行/非银渠道必填，资管/存托/平台自动禁用。",
          section: "清算信息",
        },
        {
          name: "clearingMode",
          label: "清算模式",
          defaultValue: defaults.clearingMode,
          required: (values) => isBankChannelType(values.channelType),
          disabled: (values) => isPlatformChannelType(values.channelType),
          options: (values) => clearingModeOptionsForChannelType(values.channelType),
          onChange: (value, current) =>
            value === "CLE002"
              ? { settlementConfirmation: current?.settlementConfirmation || "2" }
              : { settlementConfirmation: "" },
          hint: "银行/非银选 CLE001 或 CLE002；资管类选 CLE003；平台类（MT05/MT06）不下发。",
          section: "清算信息",
        },
        {
          name: "settlementConfirmation",
          label: "财务公司ECDS线上清算权限",
          defaultValue: defaults.settlementConfirmation,
          required: (values) => values.clearingMode === "CLE002",
          disabled: (values) => values.clearingMode !== "CLE002",
          options: (values) =>
            values.clearingMode === "CLE002"
              ? SETTLE_CONFIRM_OPTIONS.filter((opt) => opt.value !== "")
              : SETTLE_CONFIRM_OPTIONS,
          hint: "对应 SettleConfirm；仅清算模式二（CLE002）必填，其余模式自动禁用。",
          section: "清算信息",
        },
      ],
    };
  }

  if (kind === "relation") {
    const branchByCode = new Map(allBranches.map((b) => [b.participantCode, b]));
    const formatBranchOption = (b) => ({
      value: b.participantCode,
      label: `${b.participantCode} · ${b.fullNameZh || b.shortNameZh || b.participantCode}（渠道 ${b.businessChannelCode}${isActiveBranchRecord(b) ? "" : " · 已停用/注销"}）`,
    });
    const allRelationBranchOptions = allBranches.map(formatBranchOption);
    const nonCanceledBranchOptions = allBranches
      .filter((b) => normalizeBranchStatusForForm(b.branchStatus ?? b.participantStatus) !== "ST03")
      .map(formatBranchOption);
    const activeBranchOptions = activeBranches.map(formatBranchOption);

    const presetRelationOptions = [
      {
        value: "",
        label:
          activeRelations.length > 0
            ? "手动选择承接双方（CC00 新增时使用）"
            : "当前无有效承接关系",
      },
      ...activeRelations.map((r) => {
        const origName =
          branchByCode.get(r.originalParticipantCode)?.shortNameZh ||
          branchByCode.get(r.originalParticipantCode)?.fullNameZh ||
          "";
        const curName =
          branchByCode.get(r.currentParticipantCode)?.shortNameZh ||
          branchByCode.get(r.currentParticipantCode)?.fullNameZh ||
          "";
        return {
          value: `${r.originalParticipantCode}->${r.currentParticipantCode}`,
          label: `${r.originalParticipantCode}${origName ? `（${origName}）` : ""} → ${r.currentParticipantCode}${curName ? `（${curName}）` : ""}（生效日 ${r.effectiveDate || "-"}）`,
        };
      }),
    ];

    const defaultOriginal =
      activeBranches[0]?.participantCode ??
      allBranches.find(
        (b) => normalizeBranchStatusForForm(b.branchStatus ?? b.participantStatus) !== "ST03",
      )?.participantCode ??
      allBranches[0]?.participantCode ??
      "000023129";
    const defaultCurrent =
      activeBranches.find((b) => b.participantCode !== defaultOriginal)?.participantCode ??
      allBranches.find((b) => b.participantCode !== defaultOriginal)?.participantCode ??
      "000023130";

    return {
      eyebrow: "MEM.004.002 · 全市场广播（999999）",
      title: "广播 MEM004 机构参与者新原关系通知",
      message:
        "场务维护机构参与者承接关系后，按《业务主体分册》向全市场所有直连渠道广播（接收方固定 999999）。",
      note:
        "MEM.004.002 属于全市场广播报文，无需选择接收方。CC00 生效日到达当前业务日时会同步把被承接机构置为 ST03 注销并注销其交易员（US04）；CC01 仅用于修改已存在承接关系的生效日；CC02 仅撤销有效承接关系。",
      footerHint: "全市场广播 999999 · 同事务维护承接关系并扇出外部回调",
      wide: true,
      confirmLabel: "广播发送 MEM004",
      validate: (values) => {
        const orig = trimmed(values.originalParticipantCode);
        const cur = trimmed(values.currentParticipantCode);
        if (!DIGIT_9_RE.test(orig)) {
          return "被承接机构参与者代码（OrgnlBrId）必须为 9 位数字";
        }
        if (!DIGIT_9_RE.test(cur)) {
          return "承接机构参与者代码（CurBrId）必须为 9 位数字";
        }
        if (orig === cur) {
          return "被承接机构与承接机构不能相同";
        }
        const changeType = values.changeType;
        const matchingActive = activeRelations.find(
          (r) => r.originalParticipantCode === orig && r.currentParticipantCode === cur,
        );
        if (changeType === "CC01" || changeType === "CC02") {
          if (!matchingActive) {
            return `待${changeType === "CC01" ? "变更" : "撤销"}的承接关系不存在或已撤销（${orig} → ${cur}）`;
          }
          if (changeType === "CC01") {
            const curBranchForModify = branchByCode.get(cur);
            if (curBranchForModify && !isActiveBranchRecord(curBranchForModify)) {
              return `承接机构 ${cur} 状态无效（非 ST01），无法变更生效日`;
            }
          }
          return null;
        }
        // CC00 新增
        if (matchingActive) {
          return `已存在相同的有效承接关系（${orig} → ${cur}），如需调整生效日请改用 CC01`;
        }
        const origBranch = branchByCode.get(orig);
        const curBranch = branchByCode.get(cur);
        if (
          origBranch &&
          normalizeBranchStatusForForm(origBranch.branchStatus ?? origBranch.participantStatus) ===
            "ST03"
        ) {
          return `被承接机构 ${orig} 已注销（ST03），不允许新建承接关系`;
        }
        if (curBranch && !isActiveBranchRecord(curBranch)) {
          return `承接机构 ${cur} 状态无效（非 ST01），无法作为承接方`;
        }
        const otherActive = activeRelations.find(
          (r) => r.originalParticipantCode === orig && r.currentParticipantCode !== cur,
        );
        if (otherActive) {
          return `被承接机构 ${orig} 已存在指向 ${otherActive.currentParticipantCode} 的有效承接关系`;
        }
        if (createsRelationCycle(activeRelations, orig, cur)) {
          return `承接关系不能形成循环引用（${orig} → ${cur}）`;
        }
        return null;
      },
      fields: [
        {
          name: "changeType",
          label: "变更类型",
          defaultValue: "CC00",
          options: RELATION_TYPE_OPTIONS,
          onChange: (value, current) => {
            if (value === "CC01" || value === "CC02") {
              const first = activeRelations[0];
              if (first) {
                const effDate = first.effectiveDate || baseDate;
                return {
                  presetRelation: `${first.originalParticipantCode}->${first.currentParticipantCode}`,
                  originalParticipantCode: first.originalParticipantCode,
                  currentParticipantCode: first.currentParticipantCode,
                  effectiveDate: effDate,
                  alsoBroadcastMem002:
                    value === "CC02" || effDate > baseDate ? "false" : "true",
                };
              }
              return {
                presetRelation: "",
                alsoBroadcastMem002: value === "CC02" ? "false" : current?.alsoBroadcastMem002 ?? "true",
              };
            }
            const effDate = current?.effectiveDate || baseDate;
            return {
              presetRelation: "",
              originalParticipantCode: defaultOriginal,
              currentParticipantCode: defaultCurrent,
              alsoBroadcastMem002: effDate > baseDate ? "false" : "true",
            };
          },
          hint: "CC00 新增 / CC01 变更生效日 / CC02 撤销承接关系。",
          section: "承接关系",
        },
        {
          name: "effectiveDate",
          label: "承接生效日期",
          defaultValue: baseDate,
          type: "date",
          onChange: (value, current) => {
            if (current?.changeType === "CC02" || (value && value > baseDate)) {
              return { alsoBroadcastMem002: "false" };
            }
            if (current?.changeType !== "CC02" && value && value <= baseDate) {
              return { alsoBroadcastMem002: "true" };
            }
            return {};
          },
          hint: "生效日 ≤ 当前业务日将立即生效；未来日期在切日到达生效日时自动生效。",
          section: "承接关系",
        },
        {
          name: "presetRelation",
          label: "选择已有有效承接关系（CC01/CC02）",
          defaultValue: "",
          required: false,
          disabled: (values) =>
            values.changeType === "CC00" || activeRelations.length === 0,
          options: presetRelationOptions,
          onChange: (value, current) => {
            if (!value) return {};
            const [orig = "", cur = ""] = String(value).split("->");
            const found = activeRelations.find(
              (r) => r.originalParticipantCode === orig && r.currentParticipantCode === cur,
            );
            const effDate = found?.effectiveDate || current?.effectiveDate || baseDate;
            return {
              originalParticipantCode: orig,
              currentParticipantCode: cur,
              effectiveDate: effDate,
              alsoBroadcastMem002:
                current?.changeType === "CC02" || effDate > baseDate ? "false" : "true",
            };
          },
          hint: "变更（CC01）或撤销（CC02）时可直接选已有有效承接关系，自动带出双方机构与生效日。",
          section: "承接关系",
          fullWidth: true,
        },
        {
          name: "originalParticipantCode",
          label: "被承接机构参与者代码（OrgnlBrId）",
          defaultValue: defaultOriginal,
          placeholder: "9 位机构参与者代码",
          ...(allRelationBranchOptions.length > 0
            ? {
                options: (values) =>
                  values.changeType === "CC00" && nonCanceledBranchOptions.length > 0
                    ? nonCanceledBranchOptions
                    : allRelationBranchOptions,
              }
            : {}),
          onChange: (value, current) => {
            const patch = { presetRelation: "" };
            if (value && value === current?.currentParticipantCode) {
              const pool =
                current?.changeType === "CC00" && activeBranchOptions.length > 0
                  ? activeBranchOptions
                  : allRelationBranchOptions;
              const alternate = pool.find((opt) => opt.value !== value);
              patch.currentParticipantCode = alternate?.value ?? "";
            }
            return patch;
          },
          section: "承接关系",
          fullWidth: true,
        },
        {
          name: "currentParticipantCode",
          label: "承接机构参与者代码（CurBrId）",
          defaultValue: defaultCurrent,
          placeholder: "9 位机构参与者代码",
          ...(allRelationBranchOptions.length > 0
            ? {
                options: (values) => {
                  const pool =
                    values.changeType !== "CC02" && activeBranchOptions.length > 0
                      ? activeBranchOptions
                      : allRelationBranchOptions;
                  return pool.filter(
                    (opt) => opt.value !== values.originalParticipantCode,
                  );
                },
              }
            : {}),
          onChange: () => ({ presetRelation: "" }),
          section: "承接关系",
          fullWidth: true,
        },
        {
          name: "alsoBroadcastMem002",
          label: "联动广播 MEM.002.002 注销原机构",
          defaultValue: "true",
          disabled: (values) =>
            values.changeType === "CC02" ||
            (Boolean(values.effectiveDate) && values.effectiveDate > baseDate),
          options: MEM004_ALSO_CANCEL_OPTIONS,
          hint: "仅在 CC00/CC01 且承接生效日期 ≤ 当前业务日时可用；CC02 撤销或未来生效日自动禁用。",
          section: "联动注销通知",
          fullWidth: true,
        },
      ],
    };
  }

  if (kind === "trader") {
    const eligibleTraderBranches = allBranches.filter((b) => {
      if (normalizeBranchStatusForForm(b.branchStatus ?? b.participantStatus) === "ST03") {
        return false;
      }
      if (activeChannelCodeSet.size > 0 && !activeChannelCodeSet.has(b.businessChannelCode)) {
        return false;
      }
      return true;
    });
    const eligibleBranchKeySet = new Set(
      eligibleTraderBranches.map(
        (b) => `${b.businessChannelCode}:${b.participantCode}`,
      ),
    );
    const defaultTraderBranch = eligibleTraderBranches[0] ?? preferredBranch;
    const defaultBranchRef = defaultTraderBranch
      ? `${defaultTraderBranch.businessChannelCode}:${defaultTraderBranch.participantCode}`
      : "";
    const eligibleTraders = allTraders.filter((t) =>
      eligibleBranchKeySet.has(`${t.businessChannelCode}:${t.participantCode}`),
    );
    const eligibleTrader =
      eligibleTraders.find(isActiveTraderRecord) ?? eligibleTraders[0] ?? null;
    const defaults = eligibleTrader
      ? traderDefaults(eligibleTrader)
      : {
          ...traderDefaults(null),
          branchRef: defaultBranchRef,
          channelCode: defaultTraderBranch?.businessChannelCode ?? "",
          participantCode: defaultTraderBranch?.participantCode ?? "",
        };
    const existingTraderKeySet = new Set(
      allTraders.map(
        (t) => `${t.businessChannelCode}:${t.participantCode}:${t.userId}`,
      ),
    );
    const branchOptions = eligibleTraderBranches.map((b) => {
      const normalizedStatus = normalizeBranchStatusForForm(
        b.branchStatus ?? b.participantStatus,
      );
      return {
        value: `${b.businessChannelCode}:${b.participantCode}`,
        label: `${b.businessChannelCode} / ${b.participantCode} · ${b.fullNameZh || b.shortNameZh || ""}${
          normalizedStatus === "ST02" ? "（已停用）" : ""
        }`,
      };
    });
    return {
      eyebrow: "MEM.003.002 · 非平台直连渠道广播（999999）",
      title: "广播 MEM003 机构参与者交易员信息通知",
      message:
        "场务创建或修改机构参与者操作员用户（交易员）后，向所有非平台直连业务办理渠道广播（接收方固定 999999，不含供应链/B2B 平台）。",
      note:
        "按《业务主体分册》2.3.1，交易员须归属已报备的 9 位机构参与者，用户类别为 UT04（机构操作员）、用户身份固定为 UR01（交易员）。提交后按 down/MEM.003.002.xsd 校验，同事务写入本机主数据并向非平台外部直连渠道去重扇出下行。",
      footerHint: "非平台渠道广播 999999 · 同事务同步交易员主数据",
      wide: true,
      confirmLabel: "广播发送 MEM003",
      validate: (values) => {
        const [ch = "", br = ""] = String(values.branchRef ?? "").split(":");
        const userId = trimmed(values.userId);
        if (!ALNUM_10_RE.test(userId)) {
          return "交易员用户 ID（UsrId）必须为 1–10 位字母或数字";
        }
        const key = `${ch}:${br}:${userId}`;
        if (values.changeType === "AT01" && existingTraderKeySet.has(key)) {
          return `交易员 ${userId} 在机构 ${br} 下已存在，AT01 不可重复创建，请改用 AT02 修改`;
        }
        if (values.changeType === "AT02" && !existingTraderKeySet.has(key)) {
          return `交易员 ${userId} 在机构 ${br} 下不存在，请改用 AT01 新增`;
        }
        if (trimmed(values.userName).length > 50) {
          return "交易员姓名（UsrNm）长度不能超过 50 字";
        }
        const tel = trimmed(values.telephone);
        if (tel && !DIGIT_HYPHEN_20_RE.test(tel)) {
          return "联系电话（Tel）只支持数字或短横线，最长 20 位";
        }
        const mobile = trimmed(values.mobile);
        if (mobile && !DIGIT_HYPHEN_20_RE.test(mobile)) {
          return "手机号码（Cel）只支持数字或短横线，最长 20 位";
        }
        const email = trimmed(values.email);
        if (email && (email.length > 75 || CHINESE_RE.test(email) || !EMAIL_RE.test(email))) {
          return "联系邮箱（Email）须为有效邮箱格式、不含中文且最长 75 位";
        }
        if (trimmed(values.address).length > 60) {
          return "地址（Addr）长度不能超过 60 字";
        }
        if (trimmed(values.personalized).length > 300) {
          return "个性签名（Personalized）长度不能超过 300 字";
        }
        if (trimmed(values.note1).length > 150) {
          return "备注 1（Note1）长度不能超过 150 字";
        }
        if (trimmed(values.note2).length > 150) {
          return "备注 2（Note2）长度不能超过 150 字";
        }
        return null;
      },
      fields: [
        {
          name: "presetTrader",
          label: "从已有交易员快捷预填",
          defaultValue: eligibleTrader
            ? `${eligibleTrader.businessChannelCode}:${eligibleTrader.participantCode}:${eligibleTrader.userId}`
            : "",
          required: false,
          options: [
            { value: "", label: "手动新建交易员（AT01）" },
            ...eligibleTraders.map((t) => ({
              value: `${t.businessChannelCode}:${t.participantCode}:${t.userId}`,
              label: `${t.participantCode} / ${t.userId} · ${t.userName || ""}`,
            })),
          ],
          onChange: (value) => {
            if (!value) {
              return {
                changeType: "AT01",
                ...traderDefaults(null),
                branchRef: defaultBranchRef,
                channelCode: defaultTraderBranch?.businessChannelCode ?? "",
                participantCode: defaultTraderBranch?.participantCode ?? "",
              };
            }
            const found = eligibleTraders.find(
              (t) => `${t.businessChannelCode}:${t.participantCode}:${t.userId}` === value,
            );
            return found ? { changeType: "AT02", ...traderDefaults(found) } : {};
          },
          section: "所属机构与变更",
          fullWidth: true,
        },
        {
          name: "branchRef",
          label: "所属机构参与者（MbrId / BrId）",
          defaultValue: defaults.branchRef,
          options: branchOptions,
          onChange: (value, current) => {
            const [ch = "", br = ""] = String(value ?? "").split(":");
            if (current?.presetTrader) {
              return {
                presetTrader: "",
                changeType: "AT01",
                channelCode: ch,
                participantCode: br,
                userId: "",
                userName: "",
              };
            }
            return { channelCode: ch, participantCode: br };
          },
          section: "所属机构与变更",
          fullWidth: true,
        },
        {
          name: "changeType",
          label: "变更类型",
          defaultValue: eligibleTrader ? "AT02" : "AT01",
          options: CHANGE_TYPE_OPTIONS,
          section: "所属机构与变更",
        },
        {
          name: "effectiveTime",
          label: "变更时间",
          defaultValue: nowInput(baseDate),
          type: "datetime-local",
          section: "所属机构与变更",
        },
        {
          name: "userId",
          label: "交易员用户 ID（UsrId）",
          defaultValue: defaults.userId,
          placeholder: "1–10 位字母或数字，如 TRADER9",
          section: "交易员信息",
        },
        {
          name: "userName",
          label: "交易员姓名（UsrNm）",
          defaultValue: defaults.userName,
          placeholder: "最多 50 字",
          section: "交易员信息",
        },
        {
          name: "userType",
          label: "用户类别（UsrTp）",
          defaultValue: "UT04",
          options: TRADER_USER_TYPE_OPTIONS,
          hint: "按《业务主体分册》2.3.1，MEM.003.002 同步的是机构参与者操作员用户（UT04）。",
          section: "交易员信息",
        },
        {
          name: "userRole",
          label: "用户身份（UsrRole）",
          defaultValue: "UR01",
          options: USER_ROLE_OPTIONS,
          hint: "按《业务主体分册》2.3.1，MEM.003.002 仅同步交易员（UR01）。",
          section: "交易员信息",
        },
        {
          name: "userStatus",
          label: "用户状态（UsrSts）",
          defaultValue: defaults.userStatus,
          options: USER_STATUS_OPTIONS,
          section: "交易员信息",
        },
        {
          name: "telephone",
          label: "联系电话（Tel）",
          defaultValue: defaults.telephone,
          required: false,
          placeholder: "数字或短横线，如 021-88881234",
          section: "联系方式（可选）",
        },
        {
          name: "mobile",
          label: "手机号码（Cel）",
          defaultValue: defaults.mobile,
          required: false,
          placeholder: "数字或短横线，如 13800000009",
          onChange: (value) => (trimmed(value) ? {} : { mobilePublicFlag: "" }),
          section: "联系方式（可选）",
        },
        {
          name: "mobilePublicFlag",
          label: "手机是否公开（CelPubMk）",
          defaultValue: defaults.mobilePublicFlag,
          required: false,
          disabled: (values) => !trimmed(values.mobile),
          options: YON_OPTIONS,
          hint: "填写手机号码后可选公开或不公开；手机号为空时自动禁用。",
          section: "联系方式（可选）",
        },
        {
          name: "email",
          label: "联系邮箱（Email）",
          defaultValue: defaults.email,
          required: false,
          placeholder: "不含中文，最多 75 位，如 trader@example.test",
          section: "联系方式（可选）",
        },
        {
          name: "address",
          label: "地址（Addr）",
          defaultValue: defaults.address,
          required: false,
          placeholder: "最多 60 字",
          section: "联系方式（可选）",
        },
        {
          name: "personalized",
          label: "个性签名（Personalized）",
          defaultValue: defaults.personalized,
          required: false,
          placeholder: "最多 300 字",
          section: "联系方式（可选）",
        },
        {
          name: "note1",
          label: "备注 1（Note1）",
          defaultValue: defaults.note1,
          required: false,
          placeholder: "最多 150 字",
          section: "联系方式（可选）",
        },
        {
          name: "note2",
          label: "备注 2（Note2）",
          defaultValue: defaults.note2,
          required: false,
          placeholder: "最多 150 字",
          section: "联系方式（可选）",
        },
      ],
    };
  }

  // kind === "branch" (MEM002 全市场广播) 或 kind === "branchUnicast" (MEM005 所属渠道定向 + 可选联动 MEM002)
  const isMem005 = kind === "branchUnicast";
  const defaults = branchDefaults(preferredBranch);
  const existingBranchKeySet = new Set(
    allBranches.map((b) => `${b.businessChannelCode}:${b.participantCode}`),
  );
  const channelOptionsMap = new Map();
  for (const t of nonPlatformTargets) {
    channelOptionsMap.set(t.channelCode, {
      value: t.channelCode,
      label: targetLabel(t),
    });
  }
  for (const ch of allChannels) {
    if (
      isChannelActiveRecord(ch) &&
      !isPlatformChannelType(normalizeChannelTypeCode(ch.channelType)) &&
      !channelOptionsMap.has(ch.channelCode)
    ) {
      const count = allBranches.filter(
        (b) => b.businessChannelCode === ch.channelCode && isActiveBranchRecord(b),
      ).length;
      channelOptionsMap.set(ch.channelCode, {
        value: ch.channelCode,
        label: `${ch.channelCode} · ${ch.channelName || ch.channelCode}（${count}）`,
      });
    }
  }
  for (const b of allBranches) {
    if (
      b.businessChannelCode &&
      !channelOptionsMap.has(b.businessChannelCode) &&
      (activeChannelCodeSet.size === 0 || activeChannelCodeSet.has(b.businessChannelCode))
    ) {
      channelOptionsMap.set(b.businessChannelCode, {
        value: b.businessChannelCode,
        label: `${b.businessChannelCode} · 已登记渠道`,
      });
    }
  }
  const channelOptions = Array.from(channelOptionsMap.values()).sort((a, b) =>
    a.value.localeCompare(b.value),
  );
  const defaultChannelCode =
    defaults.channelCode ||
    preferredNonPlatformChannel?.channelCode ||
    channelOptions[0]?.value ||
    "";
  const presetBranchOptions = [
    { value: "", label: "手动新建机构参与者（AT01）" },
    ...allBranches
      .filter(
        (b) =>
          activeChannelCodeSet.size === 0 ||
          activeChannelCodeSet.has(b.businessChannelCode),
      )
      .map((b) => ({
        value: `${b.businessChannelCode}:${b.participantCode}`,
        label: `${b.businessChannelCode} / ${b.participantCode} · ${b.fullNameZh || b.shortNameZh || ""}${
          isActiveBranchRecord(b) ? "" : "（已停用/注销）"
        }`,
      })),
  ];

  const baseBranchFields = [
    {
      name: "presetBranch",
      label: "从已有机构参与者快捷预填",
      defaultValue: preferredBranch
        ? `${preferredBranch.businessChannelCode}:${preferredBranch.participantCode}`
        : "",
      required: false,
      options: presetBranchOptions,
      onChange: (value) => {
        if (!value) {
          return {
            changeType: "AT01",
            ...branchDefaults(null),
            channelCode: defaultChannelCode,
          };
        }
        const found = allBranches.find(
          (b) => `${b.businessChannelCode}:${b.participantCode}` === value,
        );
        return found ? { changeType: "AT02", ...branchDefaults(found) } : {};
      },
      hint: "选择已有机构自动回填全部字段；切回“手动新建机构参与者（AT01）”将清空旧值并重置默认状态。",
      section: "快捷预填与变更",
      fullWidth: true,
    },
    ...(isMem005
      ? [
          {
            name: "alsoBroadcastMem002",
            label: "联动广播 MEM.002.002",
            defaultValue: "true",
            options: ALSO_BROADCAST_OPTIONS,
            hint: "真实票交所场务新增/修改机构时，通常同时定向下发 MEM005 给所属渠道并向全市场广播 MEM002。",
            section: "快捷预填与变更",
            fullWidth: true,
          },
          {
            name: "operatorType",
            label: "操作人类型（OprTp）",
            defaultValue: "OT01",
            options: OPERATOR_TYPE_OPTIONS,
            hint: "场务维护一般选 OT01；仅模拟渠道通过 MEM006 维护后的下发时选 OT02。",
            section: "快捷预填与变更",
          },
        ]
      : []),
    {
      name: "changeType",
      label: "变更类型（AltrnTp）",
      defaultValue: preferredBranch ? "AT02" : "AT01",
      options: CHANGE_TYPE_OPTIONS,
      onChange: (value, current) => {
        if (value === "AT01" && current?.presetBranch) {
          return {
            presetBranch: "",
            participantBusinessCode: "",
            ...(isMem005
              ? {
                  transactionAccountId: "",
                  custodyAccountId: "",
                  fundAccountNo: "",
                  branchAccountSvcr: "",
                }
              : {}),
          };
        }
        return {};
      },
      section: "快捷预填与变更",
    },
    {
      name: "effectiveTime",
      label: "变更时间（AltrnTm）",
      defaultValue: nowInput(baseDate),
      type: "datetime-local",
      section: "快捷预填与变更",
    },
    {
      name: "channelCode",
      label: isMem005 ? "所属渠道（MbrId · 定向接收方）" : "所属渠道（MbrId）",
      defaultValue: defaultChannelCode,
      options: channelOptions,
      hint: isMem005
        ? "MEM.005.002 将定向发送给该机构所属非平台直连业务办理渠道。"
        : "归属的 6 位非平台有效业务办理渠道代码（支持新建 0 机构渠道；通知仍向全市场 999999 广播）。",
      section: "身份与分类",
    },
    {
      name: "participantCode",
      label: "9 位机构参与者代码（BrId）",
      defaultValue: defaults.participantCode,
      placeholder: "9 位数字，如 108801003",
      section: "身份与分类",
    },
    {
      name: "fullNameZh",
      label: "机构中文全称（FullNmZh）",
      defaultValue: defaults.fullNameZh,
      placeholder: "最多 60 字",
      section: "身份与分类",
    },
    {
      name: "shortNameZh",
      label: "机构中文简称（ShrtNmZh）",
      defaultValue: defaults.shortNameZh,
      placeholder: "最多 60 字",
      section: "身份与分类",
    },
    {
      name: "fullNameEn",
      label: "机构英文全称（FullNmEn）",
      defaultValue: defaults.fullNameEn,
      required: false,
      placeholder: "可选，最多 200 字符",
      section: "身份与分类",
    },
    {
      name: "shortNameEn",
      label: "机构英文简称（ShrtNmEn）",
      defaultValue: defaults.shortNameEn,
      required: false,
      placeholder: "可选，最多 90 字符",
      section: "身份与分类",
    },
    {
      name: "branchType",
      label: "机构类别（BrTp）",
      defaultValue: defaults.branchType,
      options: BRANCH_TYPE_OPTIONS,
      onChange: (value, current) => {
        const nextClass = defaultBranchClassForType(value);
        const nextCorpClass = normalizeCorporateClassForBranchType(
          value,
          current?.corporateClass,
        );
        const isProduct = isProductBranchType(value) || nextCorpClass === "CC02";
        const productReset = isProduct
          ? {}
          : { productBeginDate: "", productEndDate: "" };
        if (value === "5") {
          return {
            branchClass: nextClass,
            corporateClass: nextCorpClass,
            transactionAccountStatus: "",
            custodyAccountStatus: "",
            ...(isMem005 ? { transactionAccountId: "", custodyAccountId: "" } : {}),
            ...productReset,
          };
        }
        const defaultAcctStatus = current?.branchStatus === "ST03" ? "ST03" : "ST01";
        return {
          branchClass: nextClass,
          corporateClass: nextCorpClass,
          transactionAccountStatus:
            current?.transactionAccountStatus || defaultAcctStatus,
          custodyAccountStatus:
            current?.custodyAccountStatus || defaultAcctStatus,
          ...productReset,
        };
      },
      section: "身份与分类",
    },
    {
      name: "branchClass",
      label: "机构类型（BrClss）",
      defaultValue: defaults.branchClass,
      options: (values) =>
        BRANCH_CLASS_OPTIONS.filter(
          (opt) => !values.branchType || opt.value.startsWith(values.branchType),
        ),
      hint: "下拉选项严格对齐《附录2 CDS00005》并按当前机构类别（BrTp）自动过滤。",
      section: "身份与分类",
    },
    {
      name: "corporateClass",
      label: "法人级别代码（BrCorpClss）",
      defaultValue: defaults.corporateClass,
      options: (values) => corporateClassOptionsForBranchType(values.branchType),
      onChange: (value, current) => {
        if (value !== "CC02" && !isProductBranchType(current?.branchType)) {
          return { productBeginDate: "", productEndDate: "" };
        }
        return {};
      },
      hint: "非法人产品（BrTp=4/7）固定 CC02；虚拟参与者（BrTp=5/8）固定 CC00。",
      section: "身份与分类",
    },
    {
      name: "provinceCode",
      label: "省份代码（PrCd）",
      defaultValue: defaults.provinceCode,
      options: PROVINCE_CODE_OPTIONS,
      section: "身份与分类",
    },
    ...(isMem005
      ? [
          {
            name: "branchLevel",
            label: "机构层级（BrLv）",
            defaultValue: defaults.branchLevel,
            placeholder: "1 位数字（0–9），默认 1",
            section: "身份与分类",
          },
        ]
      : []),
    {
      name: "participantBusinessCode",
      label: "21 位机构编码（BrCd）",
      defaultValue: defaults.participantBusinessCode,
      required: false,
      placeholder: "留空自动按规范生成 21 位编码",
      hint: "《附录3》规则：1位法人级别 + 1位机构类别 + 6位渠道号 + 2位省份 + 9位机构号 + 2位备用码。",
      section: "身份与分类",
    },
    {
      name: "socCode",
      label: "统一社会信用代码",
      defaultValue: defaults.socCode,
      required: false,
      placeholder: "18 位字母/数字/短横线，可选",
      section: "身份与分类",
    },
    {
      name: "leiCode",
      label: "LEI 编码（扩展属性）",
      defaultValue: defaults.leiCode,
      required: false,
      placeholder: "20 位字母数字，可选，写入 ExtInfs/LEIcode",
      section: "身份与分类",
    },
    {
      name: "registeredCapital",
      label: "注册资本（亿元 · RegCap）",
      defaultValue: defaults.registeredCapital,
      required: false,
      placeholder: "可选，如 50.00（最多 13 位整数 + 2 位小数）",
      section: "身份与分类",
    },
    {
      name: "branchStatus",
      label: "机构状态（BrSts）",
      defaultValue: defaults.branchStatus,
      options: BRANCH_STATUS_OPTIONS,
      onChange: (value, current) => {
        if (value === "ST03" && current?.branchType !== "5") {
          return {
            transactionAccountStatus: "ST03",
            custodyAccountStatus: "ST03",
          };
        }
        return {};
      },
      hint: "置为 ST03（已注销）时，非虚拟资管机构的交易/托管账户状态将自动联动为 ST03。",
      section: "状态与账户",
    },
    {
      name: "transactionAccountStatus",
      label: "交易账户状态（TxAcctSts）",
      defaultValue: defaults.transactionAccountStatus,
      required: (values) => values.branchType !== "5",
      disabled: (values) => values.branchType === "5",
      options: (values) =>
        values.branchType === "5"
          ? [{ value: "", label: "不下发（虚拟资管 BrTp=5 留空）" }]
          : BRANCH_STATUS_OPTIONS,
      section: "状态与账户",
    },
    {
      name: "custodyAccountStatus",
      label: "托管账户状态（RegAcctSts）",
      defaultValue: defaults.custodyAccountStatus,
      required: (values) => values.branchType !== "5",
      disabled: (values) => values.branchType === "5",
      options: (values) =>
        values.branchType === "5"
          ? [{ value: "", label: "不下发（虚拟资管 BrTp=5 留空）" }]
          : BRANCH_STATUS_OPTIONS,
      section: "状态与账户",
    },
    {
      name: isMem005 ? "branchAccountSvcr" : "systemBankCode",
      label: isMem005 ? "机构大额行号（BrAcctSvcr）" : "大额支付行号（SysPartyAcctSvcr）",
      defaultValue: isMem005 ? defaults.branchAccountSvcr : defaults.systemBankCode,
      required: false,
      placeholder: "12 位数字，可选",
      section: "状态与账户",
    },
    {
      name: "ecdsAcctSvcr",
      label: "电票代理行行号（EcdsAcctSvcr）",
      defaultValue: defaults.ecdsAcctSvcr,
      required: false,
      placeholder: "12 位数字，可选",
      section: "状态与账户",
    },
    {
      name: "ecdsAcctId",
      label: "电票代理账号（EcdsAcctId）",
      defaultValue: defaults.ecdsAcctId,
      required: false,
      placeholder: "1–32 位字母数字，可选",
      section: "状态与账户",
    },
    {
      name: "productBeginDate",
      label: "产品有效期起（ProdBegDt）",
      defaultValue: defaults.productBeginDate,
      required: false,
      disabled: (values) => !isProductBranchValues(values),
      type: "date",
      hint: "仅非法人产品（BrTp=4/7 或 CC02）启用，非产品机构自动禁用。",
      section: "状态与账户",
    },
    {
      name: "productEndDate",
      label: "产品有效期止（ProdEndDt）",
      defaultValue: defaults.productEndDate,
      required: false,
      disabled: (values) => !isProductBranchValues(values),
      type: "date",
      hint: "不得早于产品有效期起。",
      section: "状态与账户",
    },
    ...(isMem005
      ? [
          {
            name: "branchAccountName",
            label: "内部账户户名（BrAcctNm）",
            defaultValue: defaults.branchAccountName,
            required: false,
            placeholder: "可选，最多 30 字（XSD Max30Text）",
            section: "状态与账户",
          },
          {
            name: "branchAccountId",
            label: "内部账户账号（BrAcctId）",
            defaultValue: defaults.branchAccountId,
            required: false,
            placeholder: "1–32 位字母数字",
            section: "状态与账户",
          },
          {
            name: "transactionAccountId",
            label: "交易账号（TxAcctId）",
            defaultValue: defaults.transactionAccountId,
            required: false,
            disabled: (values) => values.branchType === "5",
            placeholder: "《附录3》：T + 21 位机构编码（虚拟资管留空）",
            section: "状态与账户",
          },
          {
            name: "custodyAccountId",
            label: "托管账号（RegAcctId）",
            defaultValue: defaults.custodyAccountId,
            required: false,
            disabled: (values) => values.branchType === "5",
            placeholder: "《附录3》：C + 21 位机构编码（虚拟资管留空）",
            section: "状态与账户",
          },
          {
            name: "fundAccountNo",
            label: "票交所资金账号（FAcctNo）",
            defaultValue: defaults.fundAccountNo,
            required: false,
            placeholder: "《附录3》：F + 21 位机构编码（模式二/三开立）",
            section: "状态与账户",
          },
          {
            name: "nonBankAcctSvcr",
            label: "非银出金行号（NonBkAcctSvcr）",
            defaultValue: defaults.nonBankAcctSvcr,
            required: false,
            placeholder: "12 位数字，与出金户名/账号成组填写",
            section: "状态与账户",
          },
          {
            name: "nonBankWithdrawalAcctName",
            label: "非银出金户名（NonBkWdAcctNm）",
            defaultValue: defaults.nonBankWithdrawalAcctName,
            required: false,
            placeholder: "最多 150 字，与行号/账号成组填写",
            section: "状态与账户",
          },
          {
            name: "nonBankWithdrawalAcctId",
            label: "非银出金账号（NonBkWdAcctId）",
            defaultValue: defaults.nonBankWithdrawalAcctId,
            required: false,
            placeholder: "1–32 位字母数字，与行号/户名成组填写",
            section: "状态与账户",
          },
        ]
      : []),
    {
      name: "legalRepresentative",
      label: "法定代表人（CorpRep）",
      defaultValue: defaults.legalRepresentative,
      placeholder: "最多 60 字",
      section: "联系与备注",
    },
    {
      name: "contactName",
      label: "联系人（Attn）",
      defaultValue: defaults.contactName,
      placeholder: "最多 20 字",
      section: "联系与备注",
    },
    {
      name: "contactPhone",
      label: "联系电话（Tel）",
      defaultValue: defaults.contactPhone,
      placeholder: "数字或短横线，最长 20 位",
      section: "联系与备注",
    },
    {
      name: "fax",
      label: "传真（FxCd）",
      defaultValue: defaults.fax,
      placeholder: "数字或短横线，最长 20 位",
      section: "联系与备注",
    },
    {
      name: "postCode",
      label: "邮编（ZpCd）",
      defaultValue: defaults.postCode,
      placeholder: "6 位数字",
      section: "联系与备注",
    },
    {
      name: "address",
      label: "地址（Addr）",
      defaultValue: defaults.address,
      placeholder: "最多 60 字",
      section: "联系与备注",
    },
    ...(isMem005
      ? [
          {
            name: "admin1Id",
            label: "管理员 1 ID（BrAdmId1）",
            defaultValue: defaults.admin1Id,
            required: false,
            placeholder: "1–10 位字母数字",
            section: "联系与备注",
          },
          {
            name: "admin1Name",
            label: "管理员 1 姓名（BrAdmNm1）",
            defaultValue: defaults.admin1Name,
            required: false,
            placeholder: "最多 50 字",
            section: "联系与备注",
          },
          {
            name: "admin1Status",
            label: "管理员 1 状态",
            defaultValue: defaults.admin1Status,
            required: false,
            options: OPTIONAL_USER_STATUS_OPTIONS,
            section: "联系与备注",
          },
          {
            name: "admin2Id",
            label: "管理员 2 ID（BrAdmId2）",
            defaultValue: defaults.admin2Id,
            required: false,
            placeholder: "1–10 位字母数字（不可与管理员 1 重复）",
            section: "联系与备注",
          },
          {
            name: "admin2Name",
            label: "管理员 2 姓名（BrAdmNm2）",
            defaultValue: defaults.admin2Name,
            required: false,
            placeholder: "最多 50 字",
            section: "联系与备注",
          },
          {
            name: "admin2Status",
            label: "管理员 2 状态",
            defaultValue: defaults.admin2Status,
            required: false,
            options: OPTIONAL_USER_STATUS_OPTIONS,
            section: "联系与备注",
          },
        ]
      : []),
    {
      name: "note",
      label: "备注（Note）",
      defaultValue: defaults.note,
      required: false,
      placeholder: "最多 150 字",
      section: "联系与备注",
    },
  ];

  return {
    eyebrow: isMem005
      ? "MEM.005.002 · 所属渠道定向（可联动 MEM.002 广播）"
      : "MEM.002.002 · 全市场广播（999999）",
    title: isMem005
      ? "下发 MEM005 创建修改机构参与者通知"
      : "广播 MEM002 机构参与者信息通知",
    message: isMem005
      ? "定向发送给机构所属直连业务办理渠道（携带内部账号、交易/托管账号、资金账号与管理员信息），可一键联动全市场广播 MEM.002.002。"
      : "场务创建或修改机构参与者公开主数据后，按《业务主体分册》向全市场所有直连渠道广播（接收方固定 999999）。",
    note: isMem005
      ? "MEM.005.002 的接收方自动取机构所属渠道（内部渠道仅本机落库，外部渠道登记定向 Outbox）；勾选联动后同事务再发一条接收方 999999 的 MEM.002.002 全市场广播。"
      : "MEM.002.002 传输头接收方固定 999999，无需选择接收方；同事务更新本机机构参与者主数据并按外部回调地址去重扇出下行。",
    footerHint: isMem005
      ? "所属渠道定向下发 · 可同事务联动全市场广播 MEM.002.002"
      : "全市场广播 999999 · 同事务同步本机机构主数据并扇出外部回调",
    wide: true,
    confirmLabel: isMem005 ? "发送 MEM005" : "广播发送 MEM002",
    validate: (values) => {
      const ch = trimmed(values.channelCode);
      const br = trimmed(values.participantCode);
      if (!DIGIT_6_RE.test(ch)) {
        return "所属渠道代码（MbrId）必须为 6 位数字";
      }
      if (!DIGIT_9_RE.test(br)) {
        return "机构参与者代码（BrId）必须为 9 位数字";
      }
      const key = `${ch}:${br}`;
      if (values.changeType === "AT01" && existingBranchKeySet.has(key)) {
        return `机构参与者 ${br} 在渠道 ${ch} 下已存在，AT01 不可重复创建，请改用 AT02 修改`;
      }
      if (values.changeType === "AT02" && !existingBranchKeySet.has(key)) {
        return `机构参与者 ${br} 在渠道 ${ch} 下不存在，请改用 AT01 新增`;
      }
      const brCd = trimmed(values.participantBusinessCode);
      if (brCd && !DIGIT_21_RE.test(brCd)) {
        return "21 位机构编码（BrCd）必须为 21 位纯数字（或留空自动生成）";
      }
      if (values.branchClass && values.branchType && !values.branchClass.startsWith(values.branchType)) {
        return `机构类型（${values.branchClass}）与机构类别（${values.branchType}）不匹配`;
      }
      if (trimmed(values.fullNameZh).length > 60) {
        return "机构中文全称（FullNmZh）长度不能超过 60 字";
      }
      if (trimmed(values.shortNameZh).length > 60) {
        return "机构中文简称（ShrtNmZh）长度不能超过 60 字";
      }
      if (trimmed(values.fullNameEn).length > 200) {
        return "机构英文全称（FullNmEn）长度不能超过 200 字符";
      }
      if (trimmed(values.shortNameEn).length > 90) {
        return "机构英文简称（ShrtNmEn）长度不能超过 90 字符";
      }
      const soc = trimmed(values.socCode);
      if (soc && !SOC_CODE_RE.test(soc)) {
        return "统一社会信用代码（SocCode）必须为 18 位字母、数字或短横线";
      }
      const lei = trimmed(values.leiCode);
      if (lei && !LEI_CODE_RE.test(lei)) {
        return "LEI 编码（ExtInfs/LEIcode）必须为 20 位字母或数字";
      }
      const regCap = trimmed(values.registeredCapital);
      if (regCap && !REG_CAP_RE.test(regCap)) {
        return "注册资本（RegCap）须为非负数字，最多 13 位整数和 2 位小数";
      }
      if (
        values.branchStatus === "ST03" &&
        values.branchType !== "5" &&
        (values.transactionAccountStatus === "ST01" ||
          values.custodyAccountStatus === "ST01")
      ) {
        return "机构已注销（ST03）时，交易账户状态与托管账户状态不能仍为有效（ST01）";
      }
      if (isProductBranchValues(values)) {
        const beg = trimmed(values.productBeginDate);
        const end = trimmed(values.productEndDate);
        if (beg && end && end < beg) {
          return "产品有效期止（ProdEndDt）不能早于产品有效期起（ProdBegDt）";
        }
      }
      const bankCode = trimmed(
        isMem005 ? values.branchAccountSvcr : values.systemBankCode,
      );
      if (bankCode && !DIGIT_12_RE.test(bankCode)) {
        return `${isMem005 ? "机构大额行号（BrAcctSvcr）" : "大额支付行号（SysPartyAcctSvcr）"}必须为 12 位数字`;
      }
      const ecdsSvcr = trimmed(values.ecdsAcctSvcr);
      if (ecdsSvcr && !DIGIT_12_RE.test(ecdsSvcr)) {
        return "电票代理行行号（EcdsAcctSvcr）必须为 12 位数字";
      }
      const ecdsId = trimmed(values.ecdsAcctId);
      if (ecdsId && !ALNUM_32_RE.test(ecdsId)) {
        return "电票代理账号（EcdsAcctId）必须为 1–32 位字母或数字";
      }
      if (trimmed(values.legalRepresentative).length > 60) {
        return "法定代表人（CorpRep）长度不能超过 60 字";
      }
      if (trimmed(values.contactName).length > 20) {
        return "联系人（Attn）长度不能超过 20 字";
      }
      if (!DIGIT_HYPHEN_20_RE.test(trimmed(values.contactPhone))) {
        return "联系电话（Tel）只支持数字或短横线，最长 20 位";
      }
      if (!DIGIT_HYPHEN_20_RE.test(trimmed(values.fax))) {
        return "传真（FxCd）只支持数字或短横线，最长 20 位";
      }
      if (!DIGIT_6_RE.test(trimmed(values.postCode))) {
        return "邮编（ZpCd）必须为 6 位数字";
      }
      if (trimmed(values.address).length > 60) {
        return "地址（Addr）长度不能超过 60 字";
      }
      if (trimmed(values.note).length > 150) {
        return "备注（Note）长度不能超过 150 字";
      }

      if (isMem005) {
        if (!DIGIT_1_RE.test(trimmed(values.branchLevel))) {
          return "机构层级（BrLv）必须为 1 位数字（0–9）";
        }
        if (trimmed(values.branchAccountName).length > 30) {
          return "内部账户户名（BrAcctNm）长度不能超过 30 字（XSD Max30Text）";
        }
        const brAcctId = trimmed(values.branchAccountId);
        if (brAcctId && !ALNUM_32_RE.test(brAcctId)) {
          return "内部账户账号（BrAcctId）必须为 1–32 位字母或数字";
        }
        if (values.branchType !== "5") {
          const txId = trimmed(values.transactionAccountId);
          if (txId && !ALNUM_32_RE.test(txId)) {
            return "交易账号（TxAcctId）必须为 1–32 位字母或数字";
          }
          const regId = trimmed(values.custodyAccountId);
          if (regId && !ALNUM_32_RE.test(regId)) {
            return "托管账号（RegAcctId）必须为 1–32 位字母或数字";
          }
        }
        const fAcct = trimmed(values.fundAccountNo);
        if (fAcct && !ALNUM_32_RE.test(fAcct)) {
          return "票交所资金账号（FAcctNo）必须为 1–32 位字母或数字";
        }
        const nbSvcr = trimmed(values.nonBankAcctSvcr);
        const nbName = trimmed(values.nonBankWithdrawalAcctName);
        const nbId = trimmed(values.nonBankWithdrawalAcctId);
        if ((nbSvcr || nbName || nbId) && !(nbSvcr && nbName && nbId)) {
          return "非银出金账户的行号（NonBkAcctSvcr）、户名（NonBkWdAcctNm）和账号（NonBkWdAcctId）必须同时填写或同时留空";
        }
        if (nbSvcr && !DIGIT_12_RE.test(nbSvcr)) {
          return "非银出金行号（NonBkAcctSvcr）必须为 12 位数字";
        }
        if (nbName.length > 150) {
          return "非银出金户名（NonBkWdAcctNm）长度不能超过 150 字";
        }
        if (nbId && !ALNUM_32_RE.test(nbId)) {
          return "非银出金账号（NonBkWdAcctId）必须为 1–32 位字母或数字";
        }
        for (const idx of ["1", "2"]) {
          const idVal = trimmed(values[`admin${idx}Id`]);
          const nameVal = trimmed(values[`admin${idx}Name`]);
          const stsVal = trimmed(values[`admin${idx}Status`]);
          if ((idVal || nameVal || stsVal) && !(idVal && nameVal && stsVal)) {
            return `管理员 ${idx} 的用户 ID、姓名和状态必须同时填写或同时留空`;
          }
          if (idVal && !ALNUM_10_RE.test(idVal)) {
            return `管理员 ${idx} 用户 ID（BrAdmId${idx}）必须为 1–10 位字母或数字`;
          }
          if (nameVal.length > 50) {
            return `管理员 ${idx} 姓名（BrAdmNm${idx}）长度不能超过 50 字`;
          }
        }
        const a1 = trimmed(values.admin1Id);
        const a2 = trimmed(values.admin2Id);
        if (a1 && a2 && a1 === a2) {
          return "管理员 1 与管理员 2 的用户 ID 不能相同";
        }
      }
      return null;
    },
    fields: baseBranchFields,
  };
}

/**
 * 把弹窗字段转换为后端 `BusinessSubjectNotificationRequest` 请求体。
 *
 * @param {"channel"|"branch"|"trader"|"relation"|"branchUnicast"} kind 通知类型。
 * @param {object} values 弹窗提交值。
 * @returns {object} 后端请求体。
 */
export function subjectNotificationPayload(kind, values) {
  const cleaned = { ...values };
  if (kind === "trader" && cleaned.branchRef) {
    const [ch = "", br = ""] = String(cleaned.branchRef).split(":");
    cleaned.channelCode = ch;
    cleaned.participantCode = br;
  }
  delete cleaned.presetChannel;
  delete cleaned.presetBranch;
  delete cleaned.presetTrader;
  delete cleaned.presetRelation;
  delete cleaned.branchRef;
  if (kind === "branchUnicast" || kind === "relation") {
    cleaned.alsoBroadcastMem002 =
      cleaned.alsoBroadcastMem002 === true ||
      cleaned.alsoBroadcastMem002 === "true";
  } else {
    delete cleaned.alsoBroadcastMem002;
  }
  return {
    ...cleaned,
    messageCode: MESSAGE_CODE_BY_KIND[kind] ?? "MEM.001.002",
  };
}
