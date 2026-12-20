import { MESSAGE_LABELS } from "../constants/labels";
import { formatTime } from "./formatters";

export const MASTER_ENTITY_LABELS = {
  CHANNEL: "业务渠道",
  BRANCH: "机构参与者",
  TRADER: "交易员",
  BRANCH_RELATION: "机构承接关系",
  ENTERPRISE: "企业主体",
  ENTERPRISE_SUPPLEMENT: "企业补充登记",
  CREDIT_QUERY: "支付信用查询",
  ACTIVE_MANAGEMENT: "主动管理账户",
  BUSINESS_SUBJECT_MESSAGE: "业务主体报文",
};

export const MASTER_EVENT_LABELS = {
  CREATED: "新增",
  UPDATED: "修改",
  CANCELED: "注销",
  REVOKED: "撤销",
  SS01: "签署承诺函",
  SS02: "确认参与",
  SS03: "退出有限追索",
  QUERIED: "查询",
  REJECTED: "拒绝",
};

const EVENT_TONES = {
  CREATED: "created",
  UPDATED: "updated",
  CANCELED: "canceled",
  REVOKED: "canceled",
  SS01: "created",
  SS02: "updated",
  SS03: "canceled",
  QUERIED: "queried",
  REJECTED: "rejected",
};

const EVENT_MODES = {
  CREATED: "create",
  UPDATED: "update",
  CANCELED: "cancel",
  REVOKED: "cancel",
  SS01: "create",
  SS02: "update",
  SS03: "cancel",
};

const FIELD_LABELS = {
  channelCode: "渠道代码",
  channelType: "渠道类型",
  channelName: "渠道名称",
  channelStatus: "渠道状态",
  socCode: "统一社会信用代码",
  clearingBankCode: "清算银行代码",
  clearingMode: "清算方式",
  settlementConfirmation: "结算确认方式",
  effectiveFrom: "生效日期",
  effectiveTo: "失效日期",
  businessChannelCode: "业务渠道代码",
  participantCode: "参与者代码",
  relationType: "承接关系类型",
  originalParticipantCode: "原机构参与者代码",
  currentParticipantCode: "承接机构参与者代码",
  participantBusinessCode: "参与者业务代码",
  branchType: "机构类型",
  branchClass: "机构类别",
  fullNameZh: "机构中文全称",
  fullNameEn: "机构英文全称",
  shortNameZh: "机构中文简称",
  shortNameEn: "机构英文简称",
  provinceCode: "省份代码",
  corporateClass: "法人类别",
  productBeginDate: "产品生效日期",
  productEndDate: "产品失效日期",
  branchStatus: "机构状态",
  transactionAccountStatus: "交易账户状态",
  custodyAccountStatus: "托管账户状态",
  legalRepresentative: "法定代表人",
  registeredCapital: "注册资本",
  address: "地址",
  contactName: "联系人",
  contactPhone: "联系电话",
  fax: "传真",
  postCode: "邮政编码",
  systemBankCode: "系统银行代码",
  note: "备注",
  userId: "交易员编号",
  userType: "用户类型",
  userRole: "用户角色",
  userName: "交易员姓名",
  userStatus: "用户状态",
  productId: "产品编号",
  telephone: "固定电话",
  mobile: "手机号码",
  mobilePublicFlag: "手机号码是否公开",
  email: "电子邮箱",
  customerName: "企业名称",
  subjectIdentifier: "业务主体识别码",
  lccCode: "LCC 编码",
  leiCode: "LEI 编码",
  registeredAddress: "注册地址",
  businessAddress: "经营地址",
  customerScale: "企业规模",
  industryCode: "行业代码",
  agricultureFlag: "涉农标志",
  greenFlag: "绿色标志",
  customerType: "客户类型",
  technologyFlag: "科技标志",
  creditRating: "信用评级",
  ratingSubject: "评级主体",
  ratingDueDate: "评级有效期",
  legalRepresentativeName: "法定代表人姓名",
  legalRepresentativeDocType: "法定代表人证件类型",
  legalRepresentativeDocNo: "法定代表人证件号码",
  customerStatus: "企业状态",
  reportedDate: "报备日期",
  itemCode: "补充登记项编号",
  itemContent: "补充登记内容",
  itemStatus: "补充登记状态",
  signedChannelCode: "签约渠道代码",
  sponsorChannelCode: "发起渠道代码",
  whitelistFlag: "白名单标志",
  whitelistEffectiveDate: "白名单生效日期",
  accountName: "账户名称",
  accountNo: "账号",
  openBankId: "开户行",
  accountType: "账户类型",
  registrationDate: "登记日期",
  agentName: "代理人姓名",
  agentPhone: "代理人电话",
  agentDocType: "代理人证件类型",
  agentDocNo: "代理人证件号码",
  backupClearingFlag: "备用清算标志",
  accountStatus: "账户状态",
  distributionType: "分配类型",
  managementAccountType: "主动管理账户类型",
  grantPermissions: "授予权限",
  reportingDate: "报备日期",
  reportingUser: "报备用户",
  reportingBranchId: "报备机构",
  effectiveDate: "承接生效日期",
  responseMessageId: "应答消息标识",
  packageNo: "票据包号",
  messageId: "报文标识",
  operation: "操作类型",
  originalMessageCode: "原报文编号",
};

const HIDDEN_FIELDS = new Set([
  "id",
  "enterpriseId",
  "tenantId",
  "responseMessageId",
  "createdAt",
  "updatedAt",
  "versionNo",
]);

const STATUS_VALUES = {
  ACTIVE: "有效",
  INACTIVE: "停用",
  ST01: "有效",
  ST02: "停用",
  ST03: "已注销",
  CANCELED: "已注销",
  CANCELLED: "已注销",
  REVOKED: "已撤销",
  SIGNED: "已签署",
  CONFIRMED: "已确认",
  EXITED: "已退出",
  SUSPENDED: "暂停",
  CLOSED: "已关闭",
  DELETED: "已删除",
  FROZEN: "冻结",
  PENDING: "待处理",
};

const FLAG_VALUES = {
  "1": "是",
  "0": "否",
  Y: "是",
  N: "否",
  TRUE: "是",
  FALSE: "否",
};

function parseSnapshot(snapshot) {
  if (!snapshot) return null;
  try {
    const parsed = JSON.parse(snapshot);
    return parsed && typeof parsed === "object" ? parsed : null;
  } catch {
    return null;
  }
}

function isStatusField(field) {
  return field === "customerStatus" || field.endsWith("Status");
}

function isFlagField(field) {
  return field.endsWith("Flag");
}

function formatPlainValue(field, value) {
  if (value === null || value === undefined || value === "") return "-";
  if (typeof value === "boolean") return value ? "是" : "否";
  if (typeof value === "object") {
    return Array.isArray(value) ? value.join("、") : JSON.stringify(value);
  }
  const text = String(value);
  if (isFlagField(field)) {
    const flag = FLAG_VALUES[text.toUpperCase()];
    return flag ?? text;
  }
  if (isStatusField(field)) {
    return STATUS_VALUES[text.toUpperCase()] ?? text;
  }
  if (field === "registeredCapital") {
    const numeric = Number(value);
    if (Number.isFinite(numeric)) {
      return numeric.toLocaleString("zh-CN", { maximumFractionDigits: 2 });
    }
  }
  return text;
}

function valueKey(value) {
  if (value === null || value === undefined || value === "") return "";
  if (typeof value === "object") return JSON.stringify(value);
  return String(value);
}

const IDENTITY_FIELDS = [
  "channelCode",
  "channelName",
  "customerName",
  "socCode",
  "participantCode",
  "originalParticipantCode",
  "currentParticipantCode",
  "relationType",
];

function buildChanges(before, after) {
  const keys = new Set([
    ...Object.keys(before ?? {}),
    ...Object.keys(after ?? {}),
  ]);
  const changes = [];
  for (const key of keys) {
    if (HIDDEN_FIELDS.has(key)) continue;
    const beforeValue = before?.[key];
    const afterValue = after?.[key];
    changes.push({
      key,
      label: FIELD_LABELS[key] ?? key,
      before: formatPlainValue(key, beforeValue),
      after: formatPlainValue(key, afterValue),
      changed: valueKey(beforeValue) !== valueKey(afterValue),
    });
  }
  const order = (change) => {
    const identityIndex = IDENTITY_FIELDS.indexOf(change.key);
    if (identityIndex >= 0) return identityIndex;
    return change.changed ? IDENTITY_FIELDS.length : IDENTITY_FIELDS.length + 1;
  };
  return changes.sort((left, right) => order(left) - order(right));
}

export function formatEntityKey(entityType, entityKey) {
  if (!entityKey) return "-";
  const parts = String(entityKey).split(":");
  switch (entityType) {
    case "CHANNEL":
      return `渠道 ${entityKey}`;
    case "BRANCH":
      return `渠道 ${parts[0] ?? "-"} · 参与者 ${parts[1] ?? "-"}`;
    case "TRADER":
      return `渠道 ${parts[0] ?? "-"} · 参与者 ${parts[1] ?? "-"} · 交易员 ${
        parts.slice(2).join(":") || "-"
      }`;
    case "ENTERPRISE":
      return `渠道 ${parts[0] ?? "-"} · 统一社会信用代码 ${parts[1] ?? "-"}`;
    case "ENTERPRISE_SUPPLEMENT":
      return `渠道 ${parts[0] ?? "-"} · 信用代码 ${parts[1] ?? "-"} · 补充项 ${
        parts.slice(2).join(":") || "-"
      }`;
    case "BRANCH_RELATION": {
      const relationParts = String(entityKey).split("->");
      return `原参与者 ${relationParts[0] ?? "-"} → 现参与者 ${
        relationParts[1] ?? "-"
      }`;
    }    case "CREDIT_QUERY":
      return `票据包号 ${entityKey}`;
    case "ACTIVE_MANAGEMENT":
      return `渠道 ${parts[0] ?? "-"} · 信用代码 ${parts[1] ?? "-"}`;
    case "BUSINESS_SUBJECT_MESSAGE":
      return `报文编号 ${entityKey}`;
    default:
      return entityKey;
  }
}

/**
 * 把一条主数据变更事件转换成可直接展示的中文描述。
 *
 * <p>返回动作、对象、标识、字段级差异和补充说明。新增事件只展示新增后的字段，
 * 修改和注销事件展示“变更前 → 变更后”，查询类事件展示返回内容。
 */
export function describeMasterDataEvent(event) {
  const actionLabel =
    MASTER_EVENT_LABELS[event.eventType] ?? event.eventType ?? "其他";
  const tone = EVENT_TONES[event.eventType] ?? "queried";
  const mode = EVENT_MODES[event.eventType] ?? "query";
  const entityLabel =
    MASTER_ENTITY_LABELS[event.entityType] ?? event.entityType ?? "其他对象";
  const before = parseSnapshot(event.beforeSnapshot);
  const after = parseSnapshot(event.afterSnapshot);
  const changes = buildChanges(before, after);
  const changedCount = changes.filter((change) => change.changed).length;

  let note = event.resultMessage ?? "";
  if (changes.length === 0) {
    if (event.eventType === "REJECTED") {
      note = event.resultMessage || "该报文未通过校验，主数据未发生变更";
    } else if (mode === "update") {
      note = "本次修改未产生字段级差异";
    } else if (mode === "cancel") {
      note = event.resultMessage || "记录已注销，未记录注销前快照";
    } else if (mode === "query") {
      note = "查询类事件不修改主数据，仅记录查询结果";
    } else if (!note) {
      note = "该事件没有可展示的主数据快照";
    }
  } else if (mode === "update" && changedCount === 0) {
    note = "本次修改未产生字段级差异，以下为当前完整字段";
  }

  return {
    actionLabel,
    tone,
    mode,
    entityLabel,
    keyText: formatEntityKey(event.entityType, event.entityKey),
    summary: `${actionLabel}${entityLabel} · ${formatTime(event.createdAt)}`,
    messageLabel: MESSAGE_LABELS[event.messageCode] ?? "",
    changes,
    changedCount,
    note,
  };
}
