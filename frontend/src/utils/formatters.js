import { DIRECTION_LABELS } from "../constants/labels.js";

export function formatTime(value) {
  if (!value) return "-";
  return new Date(value).toLocaleString("zh-CN", { hour12: false });
}

/**
 * 把时间拆成日期和 24 小时制时间两段，供列表时间列分两行展示。
 *
 * @param {string|number|Date|null|undefined} value 后端返回的时间或可解析的时间值。
 * @returns {{date: string, time: string}} 第一行日期、第二行时间；无法解析时日期为 `-`。
 */
export function formatDateParts(value) {
  if (!value) return { date: "-", time: "" };
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return { date: "-", time: "" };
  return {
    date: date.toLocaleDateString("zh-CN"),
    time: date.toLocaleTimeString("zh-CN", { hour12: false }),
  };
}

export function formatClock(value) {
  if (!value) return "-";
  return new Date(value).toLocaleTimeString("zh-CN", {
    hour12: false,
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  });
}

export function formatDuration(startedAt, finishedAt) {
  if (!startedAt) return "-";
  const start = new Date(startedAt).getTime();
  const end = finishedAt ? new Date(finishedAt).getTime() : Date.now();
  if (Number.isNaN(start) || Number.isNaN(end) || end < start) return "-";
  const seconds = (end - start) / 1000;
  if (seconds < 60) return `${seconds.toFixed(1)}s`;
  const minutes = Math.floor(seconds / 60);
  const rest = Math.round(seconds % 60);
  return `${minutes}m ${rest}s`;
}

export function todayDateInput() {
  const date = new Date();
  const offset = date.getTimezoneOffset() * 60_000;
  return new Date(date.getTime() - offset).toISOString().slice(0, 10);
}

export function toLocalDateTimeInput(value) {
  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) return "";
  const offset = date.getTimezoneOffset() * 60_000;
  return new Date(date.getTime() - offset).toISOString().slice(0, 16);
}

export function messageTypeCode(messageCode) {
  if (!messageCode) return "-";
  const parts = String(messageCode).split(".");
  return parts.length >= 3 ? parts.slice(0, 2).join(".") : String(messageCode);
}

/**
 * 在右侧详情展开等窄列场景下，将超长消息 ID 压缩为“前 6 位…后 8 位”形式，
 * 保留 6 位发送渠道前缀与末尾流水号，完整值继续通过 `title` 悬停展示。
 *
 * @param {string|null|undefined} messageId 原始消息 ID（通常为 33 位数字）。
 * @returns {string} 压缩后的展示文案；空值返回 `-`。
 */
export function compactMessageId(messageId) {
  const value = String(messageId ?? "").trim();
  if (!value) return "-";
  if (value.length <= 18) return value;
  return `${value.slice(0, 6)}…${value.slice(-8)}`;
}

function isExchange(channelCode, participantCode) {
  return channelCode === "000000" || participantCode === "000000000";
}

function isBroadcast(channelCode, participantCode) {
  return (
    channelCode === "999999" ||
    participantCode === "999999" ||
    participantCode === "999999999"
  );
}

function institutionFullLabel(channelCode, displayName, participantCode) {
  if (isExchange(channelCode, participantCode)) return "票交所";
  if (isBroadcast(channelCode, participantCode)) return "全市场广播（999999）";
  const name = String(displayName ?? "").trim();
  const channel = String(channelCode ?? "").trim();
  if (!name || name === participantCode) {
    return channel || participantCode || "未知机构";
  }
  if (channel && !name.includes(channel)) {
    return `${channel} · ${name}`;
  }
  return name;
}

function institutionShortLabel(message, side) {
  const channelCode =
    side === "sender" ? message.senderChannelCode : message.receiverChannelCode;
  const participantCode =
    side === "sender"
      ? message.senderParticipantCode
      : message.receiverParticipantCode;
  if (isExchange(channelCode, participantCode)) return "票交所";
  if (isBroadcast(channelCode, participantCode)) return "全市场广播";
  return (
    String(
      side === "sender"
        ? message.senderShortName
        : message.receiverShortName,
    ).trim() ||
    String(
      side === "sender"
        ? message.senderDisplayName
        : message.receiverDisplayName,
    ).trim() ||
    String(channelCode ?? "").trim() ||
    participantCode ||
    "未知机构"
  );
}

function directionSides(message) {
  const logical = message.logicalDirection;
  const senderIsExchange = isExchange(
    message.senderChannelCode,
    message.senderParticipantCode,
  );
  const receiverIsBroadcast =
    logical === "EX_TO_ALL" ||
    isBroadcast(message.receiverChannelCode, message.receiverParticipantCode);
  const toExchange =
    logical === "A_TO_EX" ||
    logical === "B_TO_EX" ||
    (!logical && message.direction === "U");
  const fromExchange =
    logical === "EX_TO_A" ||
    logical === "EX_TO_B" ||
    logical === "EX_TO_EXT" ||
    logical === "EX_TO_ALL" ||
    (!logical && message.direction === "D");
  const senderChannel =
    String(message.senderChannelCode ?? "").trim() ||
    message.senderParticipantCode ||
    "未知机构";
  const receiverChannel =
    String(message.receiverChannelCode ?? "").trim() ||
    message.receiverParticipantCode ||
    "未知机构";
  const senderFull = institutionFullLabel(
    message.senderChannelCode,
    message.senderDisplayName,
    message.senderParticipantCode,
  );
  const receiverFull = institutionFullLabel(
    message.receiverChannelCode,
    message.receiverDisplayName,
    message.receiverParticipantCode,
  );
  const senderShort = institutionShortLabel(message, "sender");
  const receiverShort = institutionShortLabel(message, "receiver");
  if ((fromExchange || senderIsExchange) && receiverIsBroadcast) {
    const broadcastCode =
      String(message.receiverChannelCode ?? "").trim() || "999999";
    return {
      primary: "票交所 → 全市场广播",
      secondary: broadcastCode,
      full: `票交所 → 全市场广播（${broadcastCode}）`,
      title: `发送：票交所（${senderChannel}）\n接收：全市场广播（${broadcastCode}）`,
    };
  }
  if (toExchange) {
    return {
      primary: `${senderChannel} → 票交所`,
      secondary: senderShort,
      full: `${senderFull} → 票交所`,
      title: `发送：${senderFull}（${senderChannel}）\n接收：票交所`,
    };
  }
  if (fromExchange) {
    return {
      primary: `票交所 → ${receiverChannel}`,
      secondary: receiverShort,
      full: `票交所 → ${receiverFull}`,
      title: `发送：票交所\n接收：${receiverFull}（${receiverChannel}）`,
    };
  }
  return {
    primary: `${senderChannel} → ${receiverChannel}`,
    secondary: `${senderShort} → ${receiverShort}`,
    full: `${senderFull} → ${receiverFull}`,
    title: `发送：${senderFull}（${senderChannel}）\n接收：${receiverFull}（${receiverChannel}）`,
  };
}

export function directionParts(message) {
  if (!message || typeof message !== "object") {
    return {
      primary: directionLabel(message),
      secondary: "",
      full: directionLabel(message),
      title: directionLabel(message),
    };
  }
  return directionSides(message);
}

export function directionText(message) {
  if (!message || typeof message !== "object") {
    return directionLabel(message);
  }
  return directionSides(message).full;
}

export function directionLabel(messageOrLogicalDirection, transportDirection) {
  if (
    messageOrLogicalDirection &&
    typeof messageOrLogicalDirection === "object"
  ) {
    return directionSides(messageOrLogicalDirection).primary;
  }
  const logicalLabel = DIRECTION_LABELS[messageOrLogicalDirection];
  if (logicalLabel) return logicalLabel;
  const transportLabel = DIRECTION_LABELS[transportDirection];
  if (transportLabel) return transportLabel;
  return messageOrLogicalDirection || transportDirection || "-";
}

export function formatAmount(value) {
  if (value === null || value === undefined || value === "") return "-";
  const amount = Number(value);
  if (!Number.isFinite(amount)) return String(value);
  return amount.toLocaleString("zh-CN", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });
}

export function formatXmlForDisplay(xml) {
  const source = String(xml ?? "").trim();
  if (!source) return "";
  const document = new DOMParser().parseFromString(source, "application/xml");
  if (document.querySelector("parsererror") || !document.documentElement) {
    return source;
  }

  const serializer = new XMLSerializer();
  const indentUnit = "  ";
  const escapeText = (value) =>
    String(value ?? "")
      .replaceAll("&", "&amp;")
      .replaceAll("<", "&lt;")
      .replaceAll(">", "&gt;");

  const formatNode = (node, depth) => {
    const indent = indentUnit.repeat(depth);
    if (node.nodeType === Node.TEXT_NODE) {
      const value = node.nodeValue?.trim();
      return value ? `${indent}${escapeText(value)}` : "";
    }
    if (node.nodeType === Node.CDATA_SECTION_NODE) {
      return `${indent}<![CDATA[${node.nodeValue ?? ""}]]>`;
    }
    if (node.nodeType === Node.COMMENT_NODE) {
      return `${indent}<!--${node.nodeValue ?? ""}-->`;
    }
    if (node.nodeType !== Node.ELEMENT_NODE) {
      return "";
    }

    const opening = serializer
      .serializeToString(node.cloneNode(false))
      .replace(/\s*\/>$/, ">");
    const children = Array.from(node.childNodes).filter((child) => {
      if (
        child.nodeType === Node.ELEMENT_NODE ||
        child.nodeType === Node.COMMENT_NODE
      ) {
        return true;
      }
      return (
        (child.nodeType === Node.TEXT_NODE ||
          child.nodeType === Node.CDATA_SECTION_NODE) &&
        Boolean(child.nodeValue?.trim())
      );
    });
    const hasStructuredChild = children.some(
      (child) =>
        child.nodeType === Node.ELEMENT_NODE ||
        child.nodeType === Node.COMMENT_NODE,
    );

    if (!hasStructuredChild) {
      const inlineText = children
        .map((child) =>
          child.nodeType === Node.CDATA_SECTION_NODE
            ? `<![CDATA[${child.nodeValue ?? ""}]]>`
            : escapeText(child.nodeValue?.trim()),
        )
        .join(" ");
      return `${indent}${opening}${inlineText}</${node.nodeName}>`;
    }

    const formattedChildren = children
      .map((child) => formatNode(child, depth + 1))
      .filter(Boolean)
      .join("\n");
    return `${indent}${opening}\n${formattedChildren}\n${indent}</${node.nodeName}>`;
  };

  const declaration = source.match(/^<\?xml[\s\S]*?\?>/i)?.[0] ?? "";
  return [declaration, formatNode(document.documentElement, 0)]
    .filter(Boolean)
    .join("\n");
}

/**
 * 组装「原始 191 字节报文头 + XML 缩进格式化报文体」的完整核对文本。
 * 保留报文头原始字节内容与换行，仅将 XML 报文体按缩进格式化，方便开发和测试核对。
 */
export function formatTransportMessageForDisplay(
  rawHeader,
  rawXml,
  rawTransportMessage,
) {
  const header = typeof rawHeader === "string" ? rawHeader : "";
  const xml = typeof rawXml === "string" ? rawXml : "";
  if (header || xml) {
    const formattedXml = xml ? formatXmlForDisplay(xml) : "";
    if (!header) return formattedXml;
    if (!formattedXml) return header;
    const separator = header.endsWith("\n") ? "" : "\n";
    return `${header}${separator}${formattedXml}`;
  }
  const fallback =
    typeof rawTransportMessage === "string" ? rawTransportMessage : "";
  if (!fallback) return "";
  const xmlStart = fallback.search(/<\?xml\b|<[A-Za-z_]/);
  if (xmlStart < 0) return fallback;
  const fallbackHeader = fallback.slice(0, xmlStart);
  const fallbackXml = formatXmlForDisplay(fallback.slice(xmlStart));
  if (!fallbackHeader) return fallbackXml;
  const separator = fallbackHeader.endsWith("\n") ? "" : "\n";
  return `${fallbackHeader}${separator}${fallbackXml}`;
}

export function rowValue(row, name) {
  return row?.[name] ?? row?.[name.toUpperCase()] ?? null;
}

export function dayEndRunTone(run) {
  if (!run) return "pending";
  if (run.runStatus === "SUCCEEDED") return "success";
  if (run.runStatus === "PARTIAL_FAILED") return "warning";
  if (run.runStatus === "FAILED") return "failed";
  if (run.runStatus === "RUNNING") return "running";
  if (run.runStatus === "CANCELED") return "canceled";
  return "queued";
}

const CRON_WEEKDAY_LABELS = {
  "0": "周日",
  "7": "周日",
  SUN: "周日",
  "1": "周一",
  MON: "周一",
  "2": "周二",
  TUE: "周二",
  "3": "周三",
  WED: "周三",
  "4": "周四",
  THU: "周四",
  "5": "周五",
  FRI: "周五",
  "6": "周六",
  SAT: "周六",
};

const CRON_ZONE_LABELS = {
  "Asia/Shanghai": "北京时间",
  "Asia/Chongqing": "北京时间",
  "PRC": "北京时间",
  UTC: "UTC 时间",
};

function padTwo(value) {
  return String(value).padStart(2, "0");
}

function isWildcard(part) {
  return part === "*" || part === "?";
}

function parseIntPart(part) {
  return /^\d+$/.test(part) ? Number(part) : null;
}

function formatWeekdayToken(token) {
  const upper = String(token ?? "").trim().toUpperCase();
  if (CRON_WEEKDAY_LABELS[upper]) return CRON_WEEKDAY_LABELS[upper];
  const rangeMatch = /^([0-7]|[A-Z]{3})-([0-7]|[A-Z]{3})$/.exec(upper);
  if (rangeMatch) {
    const start = CRON_WEEKDAY_LABELS[rangeMatch[1]];
    const end = CRON_WEEKDAY_LABELS[rangeMatch[2]];
    if (start && end) return `${start}至${end}`;
  }
  return null;
}

function describeCronDatePrefix(dayOfMonth, month, dayOfWeek) {
  const hasMonth = !isWildcard(month);
  const hasDom = !isWildcard(dayOfMonth);
  const hasDow = !isWildcard(dayOfWeek);

  if (!hasMonth && !hasDom && !hasDow) {
    return "每天";
  }
  if (!hasMonth && !hasDom && hasDow) {
    const parts = dayOfWeek
      .split(",")
      .map(formatWeekdayToken)
      .filter(Boolean);
    if (parts.length > 0 && parts.length === dayOfWeek.split(",").length) {
      return `每${parts.join("、")}`;
    }
    return null;
  }
  if (!hasMonth && hasDom && !hasDow) {
    if (dayOfMonth.toUpperCase() === "L") return "每月最后一日";
    const days = dayOfMonth.split(",").map(parseIntPart);
    if (days.every((item) => item !== null)) {
      return `每月 ${days.join("、")} 日`;
    }
    return null;
  }
  if (hasMonth && hasDom && !hasDow) {
    const months = month.split(",").map(parseIntPart);
    const days = dayOfMonth.split(",").map(parseIntPart);
    if (
      months.every((item) => item !== null) &&
      days.every((item) => item !== null)
    ) {
      return `每年 ${months.join("、")} 月 ${days.join("、")} 日`;
    }
  }
  return null;
}

/**
 * 将 Spring 6 位（秒 分 时 日 月 周）或标准 5 位 cron 表达式翻译为可读的中文执行计划说明。
 *
 * @param {string|null|undefined} cron cron 表达式。
 * @param {string|null|undefined} zone 可选时区标识（如 `Asia/Shanghai`）。
 * @returns {string} 可读中文调度说明；无法识别时返回兜底文案。
 */
export function describeCronExpression(cron, zone) {
  const raw = String(cron ?? "").trim();
  if (!raw) return "未配置执行计划";

  const fields = raw.split(/\s+/);
  let normalized = null;
  if (fields.length === 6) {
    normalized = fields;
  } else if (fields.length === 5) {
    normalized = ["0", ...fields];
  }
  if (!normalized) {
    return "按配置的 cron 规则执行";
  }

  const [sec, min, hour, dom, month, dow] = normalized;
  const zoneLabel = zone ? CRON_ZONE_LABELS[zone] ?? zone : "";
  const zoneSuffix = zoneLabel ? `（${zoneLabel}）` : "";

  const secStep = /^(?:\*|0)\/(\d+)$/.exec(sec);
  if (
    secStep &&
    isWildcard(min) &&
    isWildcard(hour) &&
    isWildcard(dom) &&
    isWildcard(month) &&
    isWildcard(dow)
  ) {
    return `每 ${Number(secStep[1])} 秒执行一次${zoneSuffix}`;
  }

  const datePrefix = describeCronDatePrefix(dom, month, dow);
  if (!datePrefix) {
    return `按 cron 规则执行${zoneSuffix}`;
  }

  const secNum = parseIntPart(sec);
  const minNum = parseIntPart(min);
  const hourNum = parseIntPart(hour);

  // 每 N 分钟执行（全天或指定小时段内）
  const minStep = /^(?:\*|0)\/(\d+)$/.exec(min);
  if (minStep && (secNum === 0 || isWildcard(sec))) {
    const step = Number(minStep[1]);
    if (isWildcard(hour)) {
      return datePrefix === "每天"
        ? `每 ${step} 分钟执行一次${zoneSuffix}`
        : `${datePrefix}每 ${step} 分钟执行${zoneSuffix}`;
    }
    const hourRange = /^(\d+)-(\d+)$/.exec(hour);
    if (hourRange) {
      return `${datePrefix} ${padTwo(hourRange[1])}:00–${padTwo(
        hourRange[2],
      )}:59 每 ${step} 分钟执行${zoneSuffix}`;
    }
  }

  // 每 N 小时执行
  const hourStep = /^(?:\*|0)\/(\d+)$/.exec(hour);
  if (hourStep && minNum !== null && (secNum === 0 || secNum === null)) {
    const step = Number(hourStep[1]);
    const minText = minNum === 0 ? "整点" : `第 ${padTwo(minNum)} 分`;
    return datePrefix === "每天"
      ? `每 ${step} 小时${minText}执行${zoneSuffix}`
      : `${datePrefix}每 ${step} 小时${minText}执行${zoneSuffix}`;
  }

  // 固定时间点（单点或多个小时/分钟组合）
  const hourList = hour.split(",").map(parseIntPart);
  const minList = min.split(",").map(parseIntPart);
  if (
    secNum !== null &&
    hourList.every((item) => item !== null) &&
    minList.every((item) => item !== null)
  ) {
    const secPart = secNum === 0 ? "" : `:${padTwo(secNum)}`;
    const times = [];
    for (const h of hourList) {
      for (const m of minList) {
        times.push(`${padTwo(h)}:${padTwo(m)}${secPart}`);
      }
    }
    return `${datePrefix} ${times.join("、")} 执行${zoneSuffix}`;
  }

  return `按 cron 规则执行${zoneSuffix}`;
}
