/**
 * CPES 191 字节定长传输头解析、20 位段语义元数据与纯前端 UTF-8 SHA-256 验算工具。
 * 与后端 TransportHeaderCodec.java 位段定义（0..190 共 191 字节）严格一致。
 */

export const HEADER_TOTAL_BYTES = 191;

/** 9 组语义霓虹配色（暗夜终端与 16×12 彩色字节矩阵共用） */
export const HEADER_PALETTES = {
  anchor: {
    name: "起止/版本",
    color: "#94a3b8",
    text: "#cbd5e1",
    soft: "rgba(148, 163, 184, 0.14)",
    strong: "rgba(100, 116, 139, 0.54)",
    border: "#cbd5e1",
    borderDim: "rgba(148, 163, 184, 0.28)",
    glow: "rgba(148, 163, 184, 0.36)",
  },
  channel: {
    name: "收发渠道",
    color: "#38bdf8",
    text: "#7dd3fc",
    soft: "rgba(56, 189, 248, 0.13)",
    strong: "rgba(14, 165, 233, 0.48)",
    border: "#38bdf8",
    borderDim: "rgba(56, 189, 248, 0.30)",
    glow: "rgba(56, 189, 248, 0.46)",
  },
  origCh: {
    name: "原收发",
    color: "#2dd4bf",
    text: "#5eead4",
    soft: "rgba(45, 212, 191, 0.12)",
    strong: "rgba(20, 184, 166, 0.48)",
    border: "#2dd4bf",
    borderDim: "rgba(45, 212, 191, 0.28)",
    glow: "rgba(45, 212, 191, 0.42)",
  },
  time: {
    name: "发送时间",
    color: "#818cf8",
    text: "#a5b4fc",
    soft: "rgba(129, 140, 248, 0.13)",
    strong: "rgba(99, 102, 241, 0.50)",
    border: "#818cf8",
    borderDim: "rgba(129, 140, 248, 0.30)",
    glow: "rgba(129, 140, 248, 0.45)",
  },
  msgType: {
    name: "报文类型",
    color: "#34d399",
    text: "#6ee7b7",
    soft: "rgba(52, 211, 153, 0.13)",
    strong: "rgba(16, 185, 129, 0.48)",
    border: "#34d399",
    borderDim: "rgba(52, 211, 153, 0.30)",
    glow: "rgba(52, 211, 153, 0.45)",
  },
  commId: {
    name: "传输标识",
    color: "#fbbf24",
    text: "#fcd34d",
    soft: "rgba(251, 191, 36, 0.12)",
    strong: "rgba(217, 119, 6, 0.50)",
    border: "#fbbf24",
    borderDim: "rgba(251, 191, 36, 0.28)",
    glow: "rgba(251, 191, 36, 0.42)",
  },
  refId: {
    name: "参考标识",
    color: "#fb923c",
    text: "#fdba74",
    soft: "rgba(251, 146, 60, 0.12)",
    strong: "rgba(234, 88, 12, 0.50)",
    border: "#fb923c",
    borderDim: "rgba(251, 146, 60, 0.28)",
    glow: "rgba(251, 146, 60, 0.42)",
  },
  flags: {
    name: "方向/标志",
    color: "#f472b6",
    text: "#f9a8d4",
    soft: "rgba(244, 114, 182, 0.13)",
    strong: "rgba(219, 39, 119, 0.50)",
    border: "#f472b6",
    borderDim: "rgba(244, 114, 182, 0.30)",
    glow: "rgba(244, 114, 182, 0.45)",
  },
  length: {
    name: "正文长度",
    color: "#c084fc",
    text: "#d8b4fe",
    soft: "rgba(192, 132, 252, 0.14)",
    strong: "rgba(147, 51, 234, 0.52)",
    border: "#c084fc",
    borderDim: "rgba(192, 132, 252, 0.32)",
    glow: "rgba(192, 132, 252, 0.48)",
  },
  sha: {
    name: "SHA-256",
    color: "#22d3ee",
    text: "#67e8f9",
    soft: "rgba(34, 211, 238, 0.11)",
    strong: "rgba(8, 145, 178, 0.50)",
    border: "#22d3ee",
    borderDim: "rgba(34, 211, 238, 0.28)",
    glow: "rgba(34, 211, 238, 0.45)",
  },
  tail: {
    name: "类型/保留",
    color: "#94a3b8",
    text: "#94a3b8",
    soft: "rgba(100, 116, 139, 0.11)",
    strong: "rgba(71, 85, 105, 0.55)",
    border: "#94a3b8",
    borderDim: "rgba(100, 116, 139, 0.26)",
    glow: "rgba(148, 163, 184, 0.35)",
  },
};

/** 官方 20 个定长位段定义（0-based inclusive 起止偏移） */
export const HEADER_SEGMENTS = [
  { key: "BeginFlag",     en: "BeginFlag",     label: "起始标识",       start: 0,   end: 2,   group: "anchor",  rule: "固定 3 字节 {H:" },
  { key: "VersionID",     en: "VersionID",     label: "版本标识",       start: 3,   end: 5,   group: "anchor",  rule: "3 字节右补空格（通常 01 ）" },
  { key: "SenderID",      en: "SenderID",      label: "发送方渠道",     start: 6,   end: 11,  group: "channel", rule: "6 位业务办理渠道代码" },
  { key: "ReceiverID",    en: "ReceiverID",    label: "接收方渠道",     start: 12,  end: 17,  group: "channel", rule: "6 位接收渠道（000000 为票交所）" },
  { key: "OrigSender",    en: "OrigSender",    label: "原发送渠道",     start: 18,  end: 23,  group: "origCh",  rule: "6 位原始发起渠道" },
  { key: "OrigReceiver",  en: "OrigReceiver",  label: "原接收渠道",     start: 24,  end: 29,  group: "origCh",  rule: "6 位原始目标渠道" },
  { key: "OrigSendDate",  en: "OrigSendDate",  label: "原发送日期",     start: 30,  end: 37,  group: "time",    rule: "8 位日期 yyyyMMdd" },
  { key: "OrigSendTime",  en: "OrigSendTime",  label: "原发送时间",     start: 38,  end: 43,  group: "time",    rule: "6 位时间 HHmmss" },
  { key: "MesgType",      en: "MesgType",      label: "报文类型",       start: 44,  end: 63,  group: "msgType", rule: "20 字节右补空格（如 NES.006.001）" },
  { key: "MesgID",        en: "MesgID",        label: "传输报文标识号", start: 64,  end: 83,  group: "commId",  rule: "20 字节传输层唯一标识，右补空格" },
  { key: "MesgRefID",     en: "MesgRefID",     label: "传输参考标识号", start: 84,  end: 103, group: "refId",   rule: "20 字节关联参考号，右补空格" },
  { key: "Direction",     en: "Direction",     label: "传输方向",       start: 104, end: 104, group: "flags",   rule: "U=上行（机构→票交所），D=下行" },
  { key: "MesgPriority",  en: "MesgPriority",  label: "报文优先级",     start: 105, end: 105, group: "flags",   rule: "1 位优先级标识（通常 1）" },
  { key: "EncryptFlag",   en: "EncryptFlag",   label: "加密标志",       start: 106, end: 106, group: "flags",   rule: "0=不加密，1=加密" },
  { key: "BodyLength",    en: "BodyLength",    label: "声明正文长度",   start: 107, end: 114, group: "length",  rule: "8 位左补 0 十进制 UTF-8 字节数" },
  { key: "BodyChksum",    en: "BodyChksum",    label: "正文 SHA-256",   start: 115, end: 178, group: "sha",     rule: "64 位小写十六进制 SHA-256 摘要" },
  { key: "OrigSenderTp",  en: "OrigSenderTp",  label: "原发参与类型",   start: 179, end: 179, group: "tail",    rule: "0=直接参与者 / 1=非直接 / 空格" },
  { key: "OrigReceiveTp", en: "OrigReceiveTp", label: "原收参与类型",   start: 180, end: 180, group: "tail",    rule: "0=直接参与者 / 1=非直接 / 空格" },
  { key: "Reserve",       en: "Reserve",       label: "保留字段",       start: 181, end: 187, group: "tail",    rule: "7 字节保留位，默认补空格" },
  { key: "EndFlag",       en: "EndFlag",       label: "结束标识",       start: 188, end: 190, group: "anchor",  rule: "固定 3 字节 }\\r\\n (7D 0D 0A)" },
];

export const HEADER_SEGMENT_MAP = Object.fromEntries(
  HEADER_SEGMENTS.map((seg) => [seg.key, seg]),
);

export const HEADER_BYTE_TO_SEGMENT = (() => {
  const table = new Array(HEADER_TOTAL_BYTES);
  HEADER_SEGMENTS.forEach((seg) => {
    for (let idx = seg.start; idx <= seg.end; idx += 1) {
      table[idx] = seg;
    }
  });
  return table;
})();

export const HEADER_LEGEND_GROUPS = (() => {
  const seen = new Set();
  const list = [];
  HEADER_SEGMENTS.forEach((seg) => {
    if (!seen.has(seg.group)) {
      seen.add(seg.group);
      list.push({
        group: seg.group,
        firstSegKey: seg.key,
        firstByteIdx: seg.start,
        palette: HEADER_PALETTES[seg.group],
      });
    }
  });
  return list;
})();

const SHA256_K = [
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
];

/**
 * 纯 JS UTF-8 字节 SHA-256 计算（不依赖 HTTPS/WebCrypto，内网 HTTP 环境 100% 可用）。
 */
export function sha256Utf8Hex(text) {
  const bytes = new TextEncoder().encode(text || "");
  let h0 = 0x6a09e667;
  let h1 = 0xbb67ae85;
  let h2 = 0x3c6ef372;
  let h3 = 0xa54ff53a;
  let h4 = 0x510e527f;
  let h5 = 0x9b05688c;
  let h6 = 0x1f83d9ab;
  let h7 = 0x5be0cd19;

  const bitLen = bytes.length * 8;
  const paddedLen = Math.ceil((bytes.length + 9) / 64) * 64;
  const padded = new Uint8Array(paddedLen);
  padded.set(bytes);
  padded[bytes.length] = 0x80;
  const view = new DataView(padded.buffer);
  view.setUint32(paddedLen - 8, Math.floor(bitLen / 0x100000000), false);
  view.setUint32(paddedLen - 4, bitLen >>> 0, false);

  const w = new Uint32Array(64);
  for (let off = 0; off < paddedLen; off += 64) {
    for (let i = 0; i < 16; i += 1) {
      w[i] = view.getUint32(off + i * 4, false);
    }
    for (let i = 16; i < 64; i += 1) {
      const w15 = w[i - 15];
      const w2 = w[i - 2];
      const s0 = ((w15 >>> 7) | (w15 << 25)) ^ ((w15 >>> 18) | (w15 << 14)) ^ (w15 >>> 3);
      const s1 = ((w2 >>> 17) | (w2 << 15)) ^ ((w2 >>> 19) | (w2 << 13)) ^ (w2 >>> 10);
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
    }
    let a = h0;
    let b = h1;
    let c = h2;
    let d = h3;
    let e = h4;
    let f = h5;
    let g = h6;
    let h = h7;
    for (let i = 0; i < 64; i += 1) {
      const s1 = ((e >>> 6) | (e << 26)) ^ ((e >>> 11) | (e << 21)) ^ ((e >>> 25) | (e << 7));
      const ch = (e & f) ^ (~e & g);
      const t1 = (h + s1 + ch + SHA256_K[i] + w[i]) >>> 0;
      const s0 = ((a >>> 2) | (a << 30)) ^ ((a >>> 13) | (a << 19)) ^ ((a >>> 22) | (a << 10));
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const t2 = (s0 + maj) >>> 0;
      h = g;
      g = f;
      f = e;
      e = (d + t1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (t1 + t2) >>> 0;
    }
    h0 = (h0 + a) >>> 0;
    h1 = (h1 + b) >>> 0;
    h2 = (h2 + c) >>> 0;
    h3 = (h3 + d) >>> 0;
    h4 = (h4 + e) >>> 0;
    h5 = (h5 + f) >>> 0;
    h6 = (h6 + g) >>> 0;
    h7 = (h7 + h) >>> 0;
  }

  return [h0, h1, h2, h3, h4, h5, h6, h7]
    .map((val) => val.toString(16).padStart(8, "0"))
    .join("");
}

/** 格式化单个字节的 ASCII 可视表示与十六进制码点 */
export function formatHeaderByteDisplay(ch) {
  if (ch === undefined) {
    return { ascii: "∅", hex: "--", kind: "missing" };
  }
  const code = ch.charCodeAt(0);
  const hex = code.toString(16).toUpperCase().padStart(2, "0");
  if (code === 0x20) {
    return { ascii: "·", hex, kind: "space" };
  }
  if (code === 0x0d) {
    return { ascii: "CR", hex, kind: "ctrl" };
  }
  if (code === 0x0a) {
    return { ascii: "LF", hex, kind: "ctrl" };
  }
  if (code < 0x20 || code > 0x7e) {
    return { ascii: "?", hex, kind: "ctrl" };
  }
  return { ascii: ch, hex, kind: "char" };
}

/** 解码单个位段的业务可读文本 */
export function decodeHeaderSegment(seg, rawSlice) {
  if (!rawSlice) {
    return "（缺失 / 截断）";
  }
  const trimmed = rawSlice.replace(/\s+$/, "");
  if (seg.key === "OrigSendDate" && /^\d{8}$/.test(rawSlice)) {
    return `${rawSlice.slice(0, 4)}-${rawSlice.slice(4, 6)}-${rawSlice.slice(6, 8)}`;
  }
  if (seg.key === "OrigSendTime" && /^\d{6}$/.test(rawSlice)) {
    return `${rawSlice.slice(0, 2)}:${rawSlice.slice(2, 4)}:${rawSlice.slice(4, 6)}`;
  }
  if (seg.key === "Direction") {
    if (trimmed === "U") return "U（上行 · 机构 → 票交所）";
    if (trimmed === "D") return "D（下行 · 票交所 → 机构）";
    return trimmed || "-";
  }
  if (seg.key === "BodyLength" && /^\d+$/.test(trimmed)) {
    return `${rawSlice} → ${Number(trimmed).toLocaleString()} 字节`;
  }
  if (seg.key === "OrigSenderTp" || seg.key === "OrigReceiveTp") {
    if (trimmed === "0") return "0（直接参与者）";
    if (trimmed === "1") return "1（非直接参与者）";
    return trimmed || "（空格）";
  }
  if (seg.key === "EndFlag") {
    return rawSlice.replace(/\r/g, "\\r").replace(/\n/g, "\\n");
  }
  if (seg.key === "Reserve") {
    return trimmed ? trimmed : "（7 字节空格）";
  }
  return trimmed || "（空格占位）";
}

/**
 * 分析 191 字节传输头的结构完整度、正文长度一致性、SHA-256 摘要及故障位段集合。
 * 兼容异常残缺报文头（不足 191 字节仍可逐位可视化展示）。
 */
export function analyzeTransportHeader(
  rawHeader,
  rawXml,
  { errorCode = null, recordedBodyLength = null, recordedBodySha256 = null } = {},
) {
  const header = typeof rawHeader === "string" ? rawHeader : "";
  const xml = typeof rawXml === "string" ? rawXml : "";
  const hasXml = xml.length > 0;

  const actualXmlBytes = hasXml ? new TextEncoder().encode(xml).length : null;
  const effectiveBodyLen =
    actualXmlBytes !== null
      ? actualXmlBytes
      : Number.isFinite(Number(recordedBodyLength)) && recordedBodyLength != null
        ? Number(recordedBodyLength)
        : null;

  const computedSha = hasXml ? sha256Utf8Hex(xml) : null;
  const effectiveSha =
    computedSha || (recordedBodySha256 ? String(recordedBodySha256).trim().toLowerCase() : null);

  const hasBom = xml.startsWith("\uFEFF");
  const hasLeadingWs = !hasBom && hasXml && /^\s/.test(xml);

  const totalOk = header.length === HEADER_TOTAL_BYTES;
  const beginOk = header.slice(0, 3) === "{H:";
  const endSlice = header.slice(188, 191);
  const endOk =
    header.length >= 191
      ? endSlice === "}\r\n"
      : header.length === 189 && header.slice(188, 189) === "}";

  const declaredLenRaw = header.slice(107, 115).trim();
  const declaredLen = /^\d+$/.test(declaredLenRaw) ? Number(declaredLenRaw) : null;
  const hasLenCheck = declaredLen !== null && effectiveBodyLen !== null;
  const lenOk =
    hasLenCheck &&
    declaredLen === effectiveBodyLen &&
    errorCode !== "BODY_LENGTH_MISMATCH";

  const declaredSha = header.slice(115, 179).trim().toLowerCase();
  const hasShaCheck = declaredSha.length > 0 && effectiveSha !== null;
  const shaOk =
    hasShaCheck &&
    declaredSha.length === 64 &&
    declaredSha === effectiveSha &&
    errorCode !== "BODY_CHECKSUM_MISMATCH";

  const faultSegments = new Set();
  if (!beginOk || errorCode === "HEADER_BEGIN_INVALID") {
    faultSegments.add("BeginFlag");
  }
  if (!endOk || errorCode === "HEADER_END_INVALID") {
    faultSegments.add("EndFlag");
  }
  if (header.length < HEADER_TOTAL_BYTES || errorCode === "HEADER_TOO_SHORT") {
    HEADER_SEGMENTS.forEach((seg) => {
      if (seg.end >= header.length) {
        faultSegments.add(seg.key);
      }
    });
  }
  if ((hasLenCheck && !lenOk) || errorCode === "BODY_LENGTH_MISMATCH") {
    faultSegments.add("BodyLength");
  }
  if ((hasShaCheck && !shaOk) || errorCode === "BODY_CHECKSUM_MISMATCH") {
    faultSegments.add("BodyChksum");
  }
  if (errorCode === "HEADER_FIELD_INVALID") {
    if (!/^\d{8}$/.test(header.slice(30, 38))) faultSegments.add("OrigSendDate");
    if (!/^\d{6}$/.test(header.slice(38, 44))) faultSegments.add("OrigSendTime");
    if (declaredLen === null) faultSegments.add("BodyLength");
  }
  if (errorCode === "MESSAGE_DIRECTION_INVALID") {
    faultSegments.add("Direction");
  }

  return {
    header,
    headerLength: header.length,
    totalOk,
    beginOk,
    endOk,
    declaredLen,
    effectiveBodyLen,
    hasLenCheck,
    lenOk,
    declaredSha,
    effectiveSha,
    hasShaCheck,
    shaOk,
    hasBom,
    hasLeadingWs,
    faultSegments,
  };
}

/**
 * 保留原有位段解析接口（兼容位段结构视图与既有调用方）。
 */
export function parseTransportHeader(rawHeader) {
  if (!rawHeader || typeof rawHeader !== "string" || rawHeader.length < 188) {
    return null;
  }
  const slice = (start, end) => rawHeader.slice(start, end);
  const trim = (value) => value.replace(/\s+$/, "");
  const direction = trim(slice(104, 105));
  const directionText =
    direction === "U"
      ? "U（上行）"
      : direction === "D"
        ? "D（下行）"
        : direction || "-";
  const rawDate = slice(30, 38);
  const rawTime = slice(38, 44);
  const dateText = /^\d{8}$/.test(rawDate)
    ? `${rawDate.slice(0, 4)}-${rawDate.slice(4, 6)}-${rawDate.slice(6, 8)}`
    : rawDate;
  const timeText = /^\d{6}$/.test(rawTime)
    ? `${rawTime.slice(0, 2)}:${rawTime.slice(2, 4)}:${rawTime.slice(4, 6)}`
    : rawTime;
  const bodyLengthRaw = slice(107, 115).trim();
  const bodyLength = /^\d+$/.test(bodyLengthRaw)
    ? `${Number(bodyLengthRaw)} 字节`
    : bodyLengthRaw || "-";

  return {
    totalLength: rawHeader.length,
    fields: [
      { label: "起始/版本", pos: "0-5", value: `${slice(0, 3)} / ${trim(slice(3, 6)) || "-"}` },
      { label: "发送方渠道", pos: "6-11", value: trim(slice(6, 12)) || "-" },
      { label: "接收方渠道", pos: "12-17", value: trim(slice(12, 18)) || "-" },
      { label: "原发送/原接收", pos: "18-29", value: `${trim(slice(18, 24)) || "-"} → ${trim(slice(24, 30)) || "-"}` },
      { label: "发送时间", pos: "30-43", value: `${dateText} ${timeText}` },
      { label: "报文类型", pos: "44-63", value: trim(slice(44, 64)) || "-" },
      { label: "传输标识号", pos: "64-83", value: trim(slice(64, 84)) || "-" },
      { label: "参考传输号", pos: "84-103", value: trim(slice(84, 104)) || "-" },
      { label: "方向/优先/加密", pos: "104-106", value: `${directionText} / ${trim(slice(105, 106)) || "-"} / ${trim(slice(106, 107)) || "-"}` },
      { label: "声明正文长度", pos: "107-114", value: bodyLength },
      { label: "参与者类型", pos: "179-180", value: `发:${trim(slice(179, 180)) || "空"} 收:${trim(slice(180, 181)) || "空"}` },
      { label: "正文 SHA-256", pos: "115-178", value: trim(slice(115, 179)) || "-", wide: true },
    ],
  };
}
