/**
 * CPES 日终批量文件的附录结构定义、文件名自动识别和对账差异字段解析。
 *
 * <p>字段顺序和前缀严格对齐后端 `FileGenerationService`、`ReconciliationService` 与
 * Flyway `V17`/`V18` 中的 `sim_file_definition` 种子数据，供文件内容结构化预览、
 * 上传前自动识别以及对账差异字段级 Diff 共用。
 */

export const FILE_RUN_MODE_LABELS = {
  AUTO: "自动生成",
  BATCH: "日终批量",
  MANUAL: "手动生成",
  MATURITY: "10:00 到期",
  RECONCILIATION: "对账快照",
  IMPORT: "外部导入",
};

export const FILE_TYPE_META = {
  MESSAGE_RECONCILIATION: {
    code: "MESSAGE_RECONCILIATION",
    label: "报文对账文件",
    shortLabel: "报文对账",
    specRef: "附录 10-1",
    prefix: "DRAFTLIST",
    ext: ".dat",
    reconSupported: true,
    optional: false,
    columns: [
      { idx: 1, key: "channelCode", label: "业务办理渠道" },
      { idx: 2, key: "reconciliationDate", label: "对账日期" },
      { idx: 3, key: "direction", label: "方向(1下行/2上行)" },
      { idx: 4, key: "messageType", label: "报文类型" },
      { idx: 5, key: "messageId", label: "报文标识 MsgId", linkType: "message" },
      { idx: 6, key: "messageTime", label: "报文时间" },
    ],
  },
  CLEARING_SETTLEMENT_DETAIL: {
    code: "CLEARING_SETTLEMENT_DETAIL",
    label: "清算结算明细文件",
    shortLabel: "清算结算明细",
    specRef: "附录 10-2",
    prefix: "CDCS_STL_DETAIL_DATA",
    ext: ".dat",
    reconSupported: true,
    optional: false,
    columns: [
      { idx: 1, key: "deliveryOrderNo", label: "交收单号" },
      { idx: 2, key: "settlementType", label: "结算类型" },
      { idx: 3, key: "settlementMode", label: "结算方式" },
      { idx: 4, key: "clearingType", label: "清算类型" },
      { idx: 5, key: "settlementAmount", label: "结算金额(元)" },
      { idx: 6, key: "payReceiveFlag", label: "收付标识" },
      { idx: 7, key: "settlementResult", label: "结算结果" },
    ],
  },
  SETTLED_BILL: {
    code: "SETTLED_BILL",
    label: "结清票据文件",
    shortLabel: "结清票据",
    specRef: "附录 10-8",
    prefix: "SETTLE_CD_DATA",
    ext: ".tar",
    reconSupported: true,
    optional: true,
    columns: [
      { idx: 1, key: "packageNo", label: "票据包号", linkType: "bill", subrangeIndex: 1 },
      { idx: 2, key: "subrange", label: "子票区间" },
      { idx: 3, key: "faceAmount", label: "票面金额(元)" },
      { idx: 4, key: "standardAmount", label: "标准金额" },
    ],
  },
  PROMPT_PAYMENT_UNPAID: {
    code: "PROMPT_PAYMENT_UNPAID",
    label: "提示付款拒付文件",
    shortLabel: "提示付款拒付",
    specRef: "附录 10-13",
    prefix: "DUE_PREST_UNPAID",
    ext: ".tar",
    reconSupported: true,
    optional: false,
    columns: [
      { idx: 1, key: "mediaCode", label: "票据介质" },
      { idx: 2, key: "billType", label: "票据种类" },
      { idx: 3, key: "packageNo", label: "票据包号", linkType: "bill", subrangeIndex: 3 },
      { idx: 4, key: "subrange", label: "子票区间" },
      { idx: 5, key: "faceAmount", label: "票面金额(元)" },
      { idx: 6, key: "standardAmount", label: "标准金额" },
      { idx: 7, key: "billSource", label: "票据来源" },
      { idx: 8, key: "issueDate", label: "出票日期" },
      { idx: 9, key: "dueDate", label: "到期日期" },
      { idx: 10, key: "holderChannel", label: "持票人渠道" },
      { idx: 11, key: "holderDirectId", label: "持票人直连代码" },
      { idx: 12, key: "holderName", label: "持票人名称" },
      { idx: 13, key: "holderIdentifier", label: "持票人识别码" },
      { idx: 14, key: "historyType", label: "历史行为" },
      { idx: 15, key: "unpaidDate", label: "拒付日期" },
      { idx: 16, key: "responseMark", label: "应答标记" },
    ],
  },
  BATCH_CLEARING_PREDICTION: {
    code: "BATCH_CLEARING_PREDICTION",
    label: "批量清算预测文件",
    shortLabel: "批量清算预测",
    specRef: "附录 10-14",
    prefix: "CDCS_BAT_CLR_CAL_CHECK",
    ext: ".dat",
    reconSupported: false,
    optional: false,
    columns: [
      { idx: 1, key: "businessDate", label: "业务日期" },
      { idx: 2, key: "batchNo", label: "批次号" },
      { idx: 3, key: "channelCode", label: "业务办理渠道" },
      { idx: 4, key: "clearingChannel", label: "清算渠道" },
      { idx: 5, key: "directParticipant", label: "直连参与者" },
      { idx: 6, key: "clearingParticipant", label: "清算参与者" },
      { idx: 7, key: "payTotalCount", label: "应付总笔数" },
      { idx: 8, key: "payInnerCount", label: "内部应付笔数" },
      { idx: 9, key: "payOuterCount", label: "外部应付笔数" },
      { idx: 10, key: "payTotalAmount", label: "应付总金额" },
      { idx: 11, key: "payInnerAmount", label: "内部应付金额" },
      { idx: 12, key: "payOuterAmount", label: "外部应付金额" },
      { idx: 13, key: "recvTotalCount", label: "应收总笔数" },
      { idx: 14, key: "recvInnerCount", label: "内部应收笔数" },
      { idx: 15, key: "recvOuterCount", label: "外部应收笔数" },
      { idx: 16, key: "recvTotalAmount", label: "应收总金额" },
      { idx: 17, key: "recvInnerAmount", label: "内部应收金额" },
      { idx: 18, key: "recvOuterAmount", label: "外部应收金额" },
    ],
  },
  ACCEPTED_MATURITY_HISTORY: {
    code: "ACCEPTED_MATURITY_HISTORY",
    label: "承兑到期票据历史行为文件",
    shortLabel: "承兑到期历史",
    specRef: "附录 10-7 · 10:00",
    prefix: "CDTRANSDTL_DATA",
    ext: ".tar",
    reconSupported: false,
    optional: true,
    columns: [
      { idx: 1, key: "mediaCode", label: "票据介质" },
      { idx: 2, key: "billType", label: "票据种类" },
      { idx: 3, key: "packageNo", label: "票据包号", linkType: "bill", subrangeIndex: 3 },
      { idx: 4, key: "subrange", label: "子票区间" },
      { idx: 5, key: "faceAmount", label: "票面金额(元)" },
      { idx: 6, key: "standardAmount", label: "标准金额" },
      { idx: 7, key: "billSource", label: "票据来源" },
      { idx: 8, key: "issueDate", label: "出票日期" },
      { idx: 9, key: "dueDate", label: "到期日期" },
      { idx: 10, key: "appChannel", label: "前手渠道" },
      { idx: 11, key: "appDirectId", label: "前手直连代码" },
      { idx: 12, key: "appName", label: "前手企业名称" },
      { idx: 13, key: "appId", label: "前手识别码" },
      { idx: 14, key: "appDistType", label: "前手区分标识" },
      { idx: 15, key: "appTicketAcct", label: "前手票据账号" },
      { idx: 16, key: "appBankAcct", label: "前手银行账号" },
      { idx: 17, key: "appOpenBank", label: "前手开户行" },
      { idx: 18, key: "respChannel", label: "后手渠道" },
      { idx: 19, key: "respDirectId", label: "后手直连代码" },
      { idx: 20, key: "respName", label: "后手企业名称" },
      { idx: 21, key: "respId", label: "后手识别码" },
      { idx: 22, key: "respDistType", label: "后手区分标识" },
      { idx: 23, key: "respTicketAcct", label: "后手票据账号" },
      { idx: 24, key: "respBankAcct", label: "后手银行账号" },
      { idx: 25, key: "respOpenBank", label: "后手开户行" },
      { idx: 26, key: "endorType", label: "历史行为类型" },
      { idx: 27, key: "eventDate", label: "行为日期" },
      { idx: 28, key: "responseMark", label: "应答标记" },
      { idx: 29, key: "reserved29", label: "预留29" },
      { idx: 30, key: "reserved30", label: "预留30" },
      { idx: 31, key: "reserved31", label: "预留31" },
      { idx: 32, key: "statusNote", label: "状态变更说明" },
      { idx: 33, key: "reserved33", label: "预留33" },
      { idx: 34, key: "transferMark", label: "不得转让标记" },
      { idx: 35, key: "reserved35", label: "预留35" },
      { idx: 36, key: "reserved36", label: "预留36" },
      { idx: 37, key: "eventSeq", label: "事件序号" },
      { idx: 38, key: "reserved38", label: "预留38" },
    ],
  },
  COMPLETION_MARKER: {
    code: "COMPLETION_MARKER",
    label: "日终完成标记",
    shortLabel: "日终完成标记",
    specRef: "_SUC.chk",
    prefix: "",
    ext: ".chk",
    reconSupported: false,
    optional: false,
    columns: [],
  },
};

/**
 * 后端 `ReconciliationService` 写入 `localSummary` / `externalSummary` 时的精确字段顺序。
 * 注意 `MESSAGE_RECONCILIATION` 的摘要不包含业务键中的 direction 和 messageId，只有 4 个字段。
 */
export const RECON_SUMMARY_SCHEMAS = {
  MESSAGE_RECONCILIATION: [
    { key: "channelCode", label: "业务办理渠道" },
    { key: "reconciliationDate", label: "对账日期" },
    { key: "messageType", label: "报文类型" },
    { key: "messageTime", label: "报文时间" },
  ],
  CLEARING_SETTLEMENT_DETAIL: FILE_TYPE_META.CLEARING_SETTLEMENT_DETAIL.columns,
  SETTLED_BILL: FILE_TYPE_META.SETTLED_BILL.columns,
  PROMPT_PAYMENT_UNPAID: FILE_TYPE_META.PROMPT_PAYMENT_UNPAID.columns,
};

export const RECON_SUPPORTED_FILE_TYPES = Object.values(FILE_TYPE_META)
  .filter((item) => item.reconSupported)
  .map((item) => item.code);

/**
 * 格式化文件字节数，保持与预览区一致的人类可读单位。
 */
export function formatFileBytes(value) {
  const bytes = Number(value);
  if (!Number.isFinite(bytes) || bytes < 0) return "-";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`;
}

/**
 * 从文件名中提取 6 位业务办理渠道代码（与后端 `fileNameChannel` 规则一致）。
 */
export function extractChannelFromFileName(fileName) {
  if (!fileName) return "";
  const match = String(fileName).match(/(?:^|[-_])(\d{6})(?:[-_.]|$)/);
  return match ? match[1] : "";
}

/**
 * 根据文件名自动识别日终文件类型。
 */
export function detectFileTypeFromName(fileName) {
  if (!fileName) return "";
  const upper = String(fileName).trim().toUpperCase();
  if (upper.startsWith("DRAFTLIST")) return "MESSAGE_RECONCILIATION";
  if (upper.startsWith("CDCS_STL_DETAIL_DATA") || upper.includes("STL_DETAIL")) {
    return "CLEARING_SETTLEMENT_DETAIL";
  }
  if (upper.startsWith("SETTLE_CD_DATA") || upper.includes("SETTLED_BILL")) {
    return "SETTLED_BILL";
  }
  if (upper.startsWith("DUE_PREST_UNPAID") || upper.includes("PREST_UNPAID")) {
    return "PROMPT_PAYMENT_UNPAID";
  }
  if (upper.startsWith("CDCS_BAT_CLR_CAL_CHECK") || upper.includes("BAT_CLR")) {
    return "BATCH_CLEARING_PREDICTION";
  }
  if (upper.startsWith("CDTRANSDTL_DATA")) return "ACCEPTED_MATURITY_HISTORY";
  if (upper.endsWith("_SUC.CHK")) return "COMPLETION_MARKER";
  return "";
}

/**
 * 解析对账差异中的差异字段名集合，兼容 `[a, b]` 与 `a,b` 两种格式。
 */
export function parseDifferenceFieldSet(differenceFields) {
  const raw = String(differenceFields ?? "").trim();
  if (!raw) return new Set();
  const cleaned = raw.replace(/^\[|\]$/g, "");
  return new Set(
    cleaned
      .split(",")
      .map((part) => part.trim())
      .filter(Boolean),
  );
}

/**
 * 将单条对账差异的 `localSummary` / `externalSummary` 拆解为字段级对照行。
 */
export function buildDifferenceFieldRows(reconType, difference) {
  const schema = RECON_SUMMARY_SCHEMAS[reconType] ?? [];
  const hasLocal = Boolean(String(difference?.localSummary ?? "").trim());
  const hasExternal = Boolean(String(difference?.externalSummary ?? "").trim());
  const localParts = hasLocal ? String(difference.localSummary).split("|") : [];
  const externalParts = hasExternal ? String(difference.externalSummary).split("|") : [];
  const declaredChanged = parseDifferenceFieldSet(difference?.differenceFields);
  const count = Math.max(schema.length, localParts.length, externalParts.length);

  const rows = [];
  for (let index = 0; index < count; index += 1) {
    const col = schema[index];
    const key = col?.key ?? `field_${index + 1}`;
    const label = col?.label ?? `字段 #${index + 1}`;
    const localVal = index < localParts.length ? localParts[index] : "";
    const externalVal = index < externalParts.length ? externalParts[index] : "";
    const isDiff =
      declaredChanged.has(key) ||
      (hasLocal && hasExternal && localVal !== externalVal) ||
      (difference?.differenceType === "MISSING_EXTERNAL" && Boolean(localVal)) ||
      (difference?.differenceType === "MISSING_LOCAL" && Boolean(externalVal));

    rows.push({
      index: index + 1,
      key,
      label,
      local: hasLocal ? localVal : "",
      external: hasExternal ? externalVal : "",
      isDiff,
    });
  }
  return rows;
}
