import { copyTextSafe } from "../../utils/clipboard";
import { CHANNEL_TYPE_LABELS } from "../subjects/subjectLabels";
import { MESSAGE_LABELS, SEND_LABELS } from "../../constants/labels";
import { formatTime, messageTypeCode } from "../../utils/formatters";

export const CCM001 = "CCM.001.002";
export const CCM002 = "CCM.002.002";
export const CCM005 = "CCM.005.002";
export const CCM006 = "CCM.006.002";
export const CCM007 = "CCM.007.002";
export const CCM008 = "CCM.008.002";
export const CCM009 = "CCM.009.002";
export const CCM010 = "CCM.010.002";
export const ALLOWED_FREE_FORMAT_SUFFIXES = new Set([
  "jpg",
  "jpeg",
  "png",
  "gif",
  "bmp",
  "xls",
  "xlsx",
  "et",
  "doc",
  "docx",
  "wps",
  "ppt",
  "pps",
  "dps",
  "pdf",
  "zip",
  "rar",
]);
export const CCM013 = "CCM.013.002";
export const CCM014 = "CCM.014.002";
export const MAX_ROWS = 100;
export const MAX_NOTICE_CONTENT_LENGTH = 150;
export const MAX_QUERY_CONTENT_LENGTH = 1000;
export const MAX_EXTENSION_NAME_LENGTH = 150;
export const MAX_EXTENSION_VALUE_LENGTH = 2000;
export const DEFAULT_NOTICE_CONTENT =
  "票交所强制退出登录，请重新登录后继续办理业务";

export function defaultEightDigitId() {
  return String(Date.now()).slice(-8);
}

export const CHANGE_TYPE_OPTIONS = [
  { value: "CC00", label: "CC00 新增" },
  { value: "CC01", label: "CC01 变更" },
  { value: "CC02", label: "CC02 撤销" },
];

export const EFFECTIVE_TYPE_OPTIONS = [
  { value: "FT00", label: "FT00 立即生效" },
  { value: "FT01", label: "FT01 指定日生效" },
];

export const MEM_SYS_STATUS_OPTIONS = [
  { value: "FA00", label: "FA00 故障" },
  { value: "FA01", label: "FA01 正常" },
];

export const MEM_SYS_STATUS_LABELS = {
  FA00: "故障",
  FA01: "正常",
};

export const SESSION_ACTION_OPTIONS = [
  {
    value: "TM00",
    label: "TM00 登录",
    hint: "建立或恢复渠道在线会话（首次登录非平台渠道将自动下发 CCM.013 票交所证书）",
  },
  {
    value: "TM01",
    label: "TM01 退出",
    hint: "结束渠道在线会话，退出后在登录门禁开启时将拦截业务上行报文",
  },
];

export const SESSION_STATUS_LABELS = {
  LOGGED_IN: "已登录",
  LOGGED_OUT: "未登录",
  FORCED_OUT: "强制退出",
};

export const CHANNEL_STATUS_LABELS = {
  ST01: "ST01 正常",
  ST02: "ST02 停用",
  ST03: "ST03 注销",
};

export function compareTimeDesc(left, right) {
  const a = left ? String(left) : "";
  const b = right ? String(right) : "";
  if (a === b) return 0;
  return b.localeCompare(a);
}

export function evaluateChannelCcmStatus(entry) {
  const hasCert = Boolean(entry.activeCert);
  const isRevoked = !hasCert && entry.latestCert?.status === "REVOKED";
  const isFaulted = entry.memSysStatus === "FA00";
  const isLoggedIn = entry.sessionStatus === "LOGGED_IN";
  const isForcedOut = entry.sessionStatus === "FORCED_OUT";

  let overallTone = "status-completed";
  let overallLabel = "CCM 就绪";
  let overallHint = "证书 / 登录 / 运行正常";
  let nextStep =
    "该渠道已完成 CCM.013 证书绑定、CCM.005 会话在线且运行正常，可正常开展各类票据与公共控制业务联调。";

  if (isFaulted) {
    overallTone = "status-rejected";
    overallLabel = "故障拦截";
    overallHint = "FA00 · 上行报文将被拒绝";
    nextStep =
      "该渠道当前被 CCM.014 标记为故障（FA00），所有上行报文将被故障门禁拒绝；请发送 CCM.014（FA01）广播恢复正常。";
  } else if (!hasCert) {
    overallTone = "status-pending";
    overallLabel = isRevoked ? "证书已撤销" : "待绑定证书";
    overallHint = isRevoked
      ? "原证书已撤销，需重新绑定"
      : "缺 CCM.013 生效证书";
    nextStep = isRevoked
      ? "该渠道原数字证书已通过 CC02 撤销，请上送 CCM.013.002（CC00）重新绑定生效证书。"
      : "该渠道尚未绑定生效中的数字证书，开启证书门禁后将拦截登录与业务报文，请先上送 CCM.013.002（CC00）。";
  } else if (isForcedOut) {
    overallTone = "status-rejected";
    overallLabel = "已强制退出";
    overallHint = "CCM.007 已强退，需重登";
    nextStep =
      "该渠道已被 CCM.007 强制退出登录（FORCED_OUT），可在本页发起 CCM.005.002（TM00 登录）恢复在线会话。";
  } else if (!isLoggedIn) {
    overallTone = "status-pending";
    overallLabel = "待登录";
    overallHint = "未登录，需发 CCM.005";
    nextStep =
      "该渠道已绑定数字证书但当前未登录，可在本页直接发起 CCM.005.002（TM00 登录）建立在线会话。";
  }

  return {
    hasCert,
    isRevoked,
    isFaulted,
    isLoggedIn,
    isForcedOut,
    overallTone,
    overallLabel,
    overallHint,
    nextStep,
  };
}

export const CERTIFICATE_CHANGE_TYPE_OPTIONS = [
  { value: "CC00", label: "CC00 新增 / 更换证书" },
  { value: "CC02", label: "CC02 撤销证书" },
];

export const CERTIFICATE_SCOPE_OPTIONS = [
  { value: "SINGLE", label: "单个渠道" },
  { value: "BROADCAST", label: "全市场广播（999999）" },
];

export const CERTIFICATE_STATUS_LABELS = {
  ACTIVE: "当前生效",
  REPLACED: "已替换",
  REVOKED: "已撤销",
  REJECTED: "未绑定",
};

export const CERTIFICATE_TAB_DOWN = "DOWN";
export const CERTIFICATE_TAB_UP = "UP";
export const FREE_FORMAT_TAB_UP = "UP";
export const FREE_FORMAT_TAB_DOWN = "DOWN";
export const UPLINK_ATTACHMENT_MAX_LENGTH = 2000000;
export const DOWNLINK_ATTACHMENT_MAX_LENGTH = 2097152;

export function isSupplyChainChannelType(channelType) {
  const normalized = String(channelType ?? "").trim().toUpperCase();
  return normalized === "MT05" || normalized === "SUPPLY_CHAIN";
}

export function isPlatformChannelType(channelType) {
  const normalized = String(channelType ?? "").trim().toUpperCase();
  return (
    normalized === "MT05" ||
    normalized === "MT06" ||
    normalized === "SUPPLY_CHAIN" ||
    normalized === "B2B"
  );
}

export function defaultParticipantForChannel(target) {
  if (!target) return "";
  if (isPlatformChannelType(target.channelType)) {
    return "0";
  }
  return target.participantCode ?? "";
}

export function isValidIsoDate(value) {
  const text = String(value ?? "").trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(text)) return false;
  const [y, m, d] = text.split("-").map(Number);
  const date = new Date(y, m - 1, d);
  return (
    date.getFullYear() === y &&
    date.getMonth() === m - 1 &&
    date.getDate() === d
  );
}

export function defaultHolidayMarkForDate(isoDate) {
  if (!isValidIsoDate(isoDate)) return "0";
  const [y, m, d] = isoDate.split("-").map(Number);
  const dow = new Date(y, m - 1, d).getDay();
  return dow === 0 || dow === 6 ? "1" : "0";
}

export function validateTypedCommonDataValue(dataType, rawValue) {
  const value = String(rawValue ?? "").trim();
  if (!value) {
    return "公共数据值不能为空";
  }
  if (value.length > 300) {
    return "公共数据值长度不能超过 300 字符";
  }
  if (dataType === "CT00" && !isValidIsoDate(value)) {
    return "CT00 日期类型必须为合法 yyyy-MM-dd 日期";
  }
  if (dataType === "CT02" && !/^[0-9]+(\.[0-9]{1,2})?$/.test(value)) {
    return "CT02 金额类型必须为非负数字且最多保留 2 位小数";
  }
  if (dataType === "CT03" && !/^-?[0-9]+(\.[0-9]+)?$/.test(value)) {
    return "CT03 数字类型必须为合法十进制数值";
  }
  if (
    dataType === "CT04" &&
    !/^([01][0-9]|2[0-3]):[0-5][0-9](:[0-5][0-9])?$/.test(value)
  ) {
    return "CT04 时间类型必须为合法 HH:mm 或 HH:mm:ss 时间";
  }
  return "";
}

export function validateFreeFormatParticipant(
  rawParticipant,
  { roleLabel = "参与者", isExchange = false } = {},
) {
  const trimmed = String(rawParticipant ?? "").trim();
  if (!trimmed) {
    return "";
  }
  if (isExchange) {
    if (trimmed !== "000000000") {
      return `${roleLabel}为票交所（000000）时参与者代码只能为 000000000 或留空`;
    }
    return "";
  }
  if (trimmed === "0") {
    return "";
  }
  if (trimmed === "000000000" || trimmed === "999999999") {
    return `${roleLabel}参与者代码不能使用票交所全 0 或全 9 广播标识`;
  }
  if (!/^\d{9}$/.test(trimmed)) {
    return `${roleLabel}参与者代码必须为 9 位机构参与者代码、平台标识 0 或留空`;
  }
  return "";
}

export function validateFreeFormatAttachment(rawAttachment, rawSuffix, maxLength) {
  const trimmedAttachment = String(rawAttachment ?? "").trim();
  const trimmedSuffix = String(rawSuffix ?? "").trim().replace(/^\./, "");
  if (!trimmedAttachment && !trimmedSuffix) {
    return { attachment: null, suffix: null, error: "" };
  }
  if (trimmedAttachment && !trimmedSuffix) {
    return {
      attachment: null,
      suffix: null,
      error: "填写附件 Base64 时必须同时填写合法附件后缀",
    };
  }
  if (trimmedSuffix && !trimmedAttachment) {
    return {
      attachment: null,
      suffix: null,
      error: "填写附件后缀时必须同时填写附件 Base64 内容",
    };
  }
  const compact = trimmedAttachment.replace(/\s+/g, "");
  if (compact.length > maxLength) {
    return {
      attachment: null,
      suffix: null,
      error: `附件 Base64 长度超出限制（最多 ${maxLength.toLocaleString()} 字符）`,
    };
  }
  if (
    !compact ||
    compact.length % 4 !== 0 ||
    !/^[A-Za-z0-9+/]+={0,2}$/.test(compact)
  ) {
    return {
      attachment: null,
      suffix: null,
      error: "附件内容必须为合法的 Base64 编码字符串",
    };
  }
  if (!/^[A-Za-z0-9]{1,4}$/.test(trimmedSuffix)) {
    return {
      attachment: null,
      suffix: null,
      error: "附件后缀必须为 1—4 位字母或数字",
    };
  }
  if (!ALLOWED_FREE_FORMAT_SUFFIXES.has(trimmedSuffix.toLowerCase())) {
    return {
      attachment: null,
      suffix: null,
      error: `不支持的附件后缀「${trimmedSuffix}」，仅支持 pdf / png / jpg / docx / xlsx / zip 等白名单格式（不支持 txt）`,
    };
  }
  return { attachment: compact, suffix: trimmedSuffix, error: "" };
}

export function formatDownlinkSendNotice(body) {
  if (body.deliveryMode === "INTERNAL") {
    return `已在本机记录 ${body.messageCode}；报文实例 #${body.messageInstanceId}`;
  }
  if (body.deliveryMode === "BROADCAST") {
    if (!body.outboxId) {
      return `已按全市场广播生成 ${body.messageCode}（接收方 999999，全部为内部渠道，无 HTTP 下行任务）；报文实例 #${body.messageInstanceId}`;
    }
    if (Array.isArray(body.outboxIds) && body.outboxIds.length > 1) {
      return `已按全市场广播生成 ${body.messageCode}（接收方 999999），并按去重后的外部回调地址扇出 ${body.outboxIds.length} 条下行任务（首任务 #${body.outboxId}），发送状态：${sendLabel(body.sendStatus)}`;
    }
    return `已按全市场广播生成 ${body.messageCode}（接收方 999999）并登记下行；任务 #${body.outboxId}，发送状态：${sendLabel(body.sendStatus)}`;
  }
  if (Array.isArray(body.outboxIds) && body.outboxIds.length > 1) {
    return `已生成 ${body.messageCode} 并按去重后的外部回调地址扇出 ${body.outboxIds.length} 条下行任务（首任务 #${body.outboxId}），发送状态：${sendLabel(body.sendStatus)}`;
  }
  return `已生成 ${body.messageCode} 并登记下行；任务 #${body.outboxId}，发送状态：${sendLabel(body.sendStatus)}`;
}

export const DATA_TYPE_LABELS = {
  CT00: "CT00 日期",
  CT01: "CT01 字符串",
  CT02: "CT02 金额",
  CT03: "CT03 数字",
  CT04: "CT04 时间",
};

export const DATA_TYPE_OPTIONS = [
  { value: "CT00", label: "CT00 日期" },
  { value: "CT01", label: "CT01 字符串" },
  { value: "CT02", label: "CT02 金额" },
  { value: "CT03", label: "CT03 数字" },
  { value: "CT04", label: "CT04 时间" },
];

export const HOLIDAY_OPTIONS = [
  { value: "0", label: "0 否（营业日）" },
  { value: "1", label: "1 是（节假日）" },
];

export function emptyBusinessDay(defaultDate) {
  return {
    date: defaultDate || "",
    holidayMark: defaultHolidayMarkForDate(defaultDate),
  };
}

export function addDays(dateText, days, fallbackDate) {
  if (!dateText) return fallbackDate || "";
  const base = new Date(`${dateText}T12:00:00`);
  if (Number.isNaN(base.getTime())) return fallbackDate || "";
  base.setDate(base.getDate() + days);
  const pad = (value) => String(value).padStart(2, "0");
  return `${base.getFullYear()}-${pad(base.getMonth() + 1)}-${pad(
    base.getDate(),
  )}`;
}

export function emptyCommonData(catalog = [], defaultDate, usedKeys = new Set()) {
  let pickedClass = catalog[0];
  let pickedItem = pickedClass?.items?.[0];
  if (usedKeys && usedKeys.size > 0) {
    outer: for (const cls of catalog) {
      for (const item of cls.items ?? []) {
        const key = `${cls.dataClass}|${item.dataCode}|${item.dataType ?? "CT01"}`;
        if (!usedKeys.has(key)) {
          pickedClass = cls;
          pickedItem = item;
          break outer;
        }
      }
    }
  }
  return {
    changeType: "CC01",
    effectiveType: "FT00",
    effectiveDate: defaultDate || "",
    dataClass: pickedClass?.dataClass ?? "",
    dataCode: pickedItem?.dataCode ?? "",
    dataType: pickedItem?.dataType ?? "CT01",
    dataValue: pickedItem?.sampleValue ?? "",
    customMode: false,
  };
}

export function dataClassLabel(entry) {
  return `${entry.dataClass} · ${entry.dataClassName}`;
}

export function dataItemLabel(item) {
  return `${item.dataCode} · ${item.dataName}`;
}

export function dataTypeLabel(value) {
  return DATA_TYPE_LABELS[value] ?? value ?? "-";
}

export function targetLabel(target) {
  return `${target.channelCode} · ${target.channelName ?? target.channelCode}${
    target.internal ? "（内部）" : "（外部）"
  }`;
}

export function channelOptionLabel(target) {
  const status = target.memSysStatus
    ? `当前${MEM_SYS_STATUS_LABELS[target.memSysStatus] ?? target.memSysStatus}`
    : "状态未登记";
  return `${targetLabel(target)} · ${status}`;
}

export function targetOptions(
  targets,
  { withSession = false, withFault = false } = {},
) {
  return targets.map((target) => ({
    value: target.channelCode,
    primary: target.channelName ?? target.channelCode,
    secondary: `${target.channelCode} · ${target.internal ? "内部" : "外部"}${
      withSession
        ? ` · ${
            target.sessionStatus === "LOGGED_IN"
              ? "已登录"
              : target.sessionStatus === "FORCED_OUT"
                ? "强制退出"
                : "未登录"
          }`
        : ""
    }${withFault && target.memSysStatus === "FA00" ? " · FA00故障" : ""}`,
  }));
}

export function freeFormatReceiverOptions(targets) {
  return [
    {
      value: "000000",
      primary: "上海票据交易所（票交所）",
      secondary: "000000 · 票交所（仅返回 CIM001，不转发）",
    },
    ...targetOptions(targets, { withFault: true }),
  ];
}

export function codeOptions(options) {
  return options.map((option) => ({
    value: option.value,
    primary: option.label ?? option.value,
    secondary: option.value,
  }));
}

export function messageDirectionKind(message) {
  if (message.direction === "U") return "U";
  if (
    message.receiverChannelCode === "999999" ||
    (message.messageCode === CCM014 && !message.receiverChannelCode)
  ) {
    return "B";
  }
  return "D";
}

export function messageReceiverLabel(message) {
  if (message.direction === "U") {
    const sender = message.senderChannelCode ?? "-";
    const receiver =
      message.receiverChannelCode && message.receiverChannelCode !== "000000"
        ? ` → ${message.receiverChannelCode}`
        : " → 000000（票交所）";
    return `${sender}${receiver}`;
  }
  if (
    message.receiverChannelCode === "999999" ||
    (message.messageCode === CCM014 && !message.receiverChannelCode)
  ) {
    return "全市场广播（999999）";
  }
  const channelCode = message.receiverChannelCode ?? "-";
  return message.receiverDisplayName
    ? `000000 → ${channelCode} · ${message.receiverDisplayName}`
    : `000000 → ${channelCode}`;
}

export function emptyNotifiedChannel(channelCode) {
  return { channelCode: channelCode || "" };
}

export function emptyExtension() {
  return { name: "", value: "" };
}

export function sendLabel(value) {
  return SEND_LABELS[value] ?? value ?? "-";
}

export function certificateStatusLabel(status) {
  return CERTIFICATE_STATUS_LABELS[status] ?? status ?? "-";
}

export function shortFingerprint(value, head = 16, tail = 8) {
  if (!value) return "-";
  if (value.length <= head + tail + 1) return value;
  return `${value.slice(0, head)}…${value.slice(-tail)}`;
}

export function formatCertificateTime(value) {
  return value ? String(value).replace("T", " ").slice(0, 19) : "-";
}

export function bindingChannelLabel(binding) {
  return `${binding.channelCode} · ${binding.channelName ?? binding.channelCode}`;
}

export async function copyText(value) {
  if (!value) return;
  const ok = await copyTextSafe(value);
  if (!ok) {
    throw new Error("clipboard copy failed");
  }
}

export function downloadXml(xml, fileName) {
  if (!xml) return;
  const blob = new Blob([xml], { type: "application/xml;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = fileName || "ccm-message.xml";
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  URL.revokeObjectURL(url);
}

