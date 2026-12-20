/**
 * 纯前端国密 SM2 / SM3 / PKCS#7 / X.509 ASN.1 TLV X 光解析与密码学验算引擎。
 *
 * 零外部依赖，可在浏览器（含非 HTTPS 的 localhost）与 Node.js 单测环境同步运行：
 * 1. GM/T 0004-2012 SM3 杂凑算法与 FIPS 180-4 SHA-256（用于 <MainBody> 摘要与证书指纹验算）；
 * 2. GM/T 0003-2012 sm2p256v1 椭圆曲线方程 y² ≡ x³ + ax + b (mod p) 与 (r, s) 标量范围验算；
 * 3. 字节级精确偏移（Tag / Length / Value）的 ASN.1 DER 递归解析器；
 * 4. 自动识别并语义标注 CPES 全场景密码学载荷：
 *    - PKCS#7 / GM/T 0010 SignedData（CCM.013.002，支持 Attached/Detached、SignedAttrs、多证书叶子匹配）
 *    - SM2 ASN.1 DER 裸签 SEQUENCE{r, s} 与 64 字节裸坐标 r||s（CdesSgntr / PtcptSgntr）
 *    - X.509 SubjectPublicKeyInfo DER HEX / ASN.1 BIT STRING / 未压缩点 04||X||Y（CPEPk / MbrPk / PukCpeEnc）
 *    - 独立 X.509 数字证书 DER / PEM
 */

// ============================================================================
// 1. SM2 椭圆曲线常量（GM/T 0003-2012 sm2p256v1）
// ============================================================================
const SM2_P = BigInt(
  "0xFFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF00000000FFFFFFFFFFFFFFFF",
);
const SM2_A = BigInt(
  "0xFFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF00000000FFFFFFFFFFFFFFFC",
);
const SM2_B = BigInt(
  "0x28E9FA9E9D9F5E344D5A9E4BCF6509A7F39789F515AB8F92DDBCBD414D940E93",
);
const SM2_N = BigInt(
  "0xFFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFF7203DF6B21C6052B53BBF40939D54123",
);

// ============================================================================
// 2. 国密 / PKCS#7 / X.509 OID 词典
// ============================================================================
export const OID_CATALOG = {
  "1.2.156.10197.6.1.4.2.1": {
    name: "gm-data",
    zh: "国密数据类型 (GM/T 0010 Data)",
    family: "gm",
  },
  "1.2.156.10197.6.1.4.2.2": {
    name: "gm-signedData",
    zh: "国密签名数据 (GM/T 0010 SignedData)",
    family: "gm",
  },
  "1.2.156.10197.6.1.4.2.3": {
    name: "gm-envelopedData",
    zh: "国密数字信封 (GM/T 0010 EnvelopedData)",
    family: "gm",
  },
  "1.2.156.10197.1.301": {
    name: "sm2p256v1",
    zh: "国密 SM2 椭圆曲线 (GM/T 0003)",
    family: "gm",
  },
  "1.2.156.10197.1.301.1": {
    name: "sm2sign",
    zh: "国密 SM2 签名算法",
    family: "gm",
  },
  "1.2.156.10197.1.401": {
    name: "sm3",
    zh: "国密 SM3 杂凑算法 (GM/T 0004)",
    family: "gm",
  },
  "1.2.156.10197.1.501": {
    name: "sm3WithSM2",
    zh: "国密 SM3withSM2 签名算法 (GM/T 0009)",
    family: "gm",
  },
  "1.2.840.113549.1.7.1": {
    name: "pkcs7-data",
    zh: "PKCS#7 原始数据 (Data)",
    family: "pkcs",
  },
  "1.2.840.113549.1.7.2": {
    name: "pkcs7-signedData",
    zh: "PKCS#7 签名数据 (SignedData)",
    family: "pkcs",
  },
  "1.2.840.113549.1.9.3": {
    name: "contentType",
    zh: "内容类型属性 (contentType)",
    family: "pkcs",
  },
  "1.2.840.113549.1.9.4": {
    name: "messageDigest",
    zh: "原文摘要属性 (messageDigest)",
    family: "pkcs",
  },
  "1.2.840.113549.1.9.5": {
    name: "signingTime",
    zh: "签名时间属性 (signingTime)",
    family: "pkcs",
  },
  "1.2.840.113549.1.1.1": {
    name: "rsaEncryption",
    zh: "RSA 公钥算法",
    family: "algo",
  },
  "1.2.840.113549.1.1.11": {
    name: "sha256WithRSAEncryption",
    zh: "SHA256withRSA 签名算法",
    family: "algo",
  },
  "1.2.840.10045.2.1": {
    name: "id-ecPublicKey",
    zh: "椭圆曲线公钥 (id-ecPublicKey)",
    family: "algo",
  },
  "1.2.840.10045.3.1.7": {
    name: "prime256v1",
    zh: "NIST P-256 椭圆曲线",
    family: "algo",
  },
  "1.2.840.10045.4.3.2": {
    name: "ecdsa-with-SHA256",
    zh: "ECDSA-with-SHA256 签名算法",
    family: "algo",
  },
  "2.16.840.1.101.3.4.2.1": {
    name: "sha256",
    zh: "SHA-256 摘要算法",
    family: "algo",
  },
  "1.3.14.3.2.26": {
    name: "sha1",
    zh: "SHA-1 摘要算法",
    family: "algo",
  },
  "2.5.4.3": { name: "CN", zh: "通用名 (CN)", family: "dn" },
  "2.5.4.5": { name: "SERIALNUMBER", zh: "主体编号 (SERIALNUMBER)", family: "dn" },
  "2.5.4.6": { name: "C", zh: "国家/地区 (C)", family: "dn" },
  "2.5.4.7": { name: "L", zh: "城市 (L)", family: "dn" },
  "2.5.4.8": { name: "ST", zh: "省/州 (ST)", family: "dn" },
  "2.5.4.10": { name: "O", zh: "组织机构 (O)", family: "dn" },
  "2.5.4.11": { name: "OU", zh: "部门单位 (OU)", family: "dn" },
  "2.5.29.14": { name: "subjectKeyIdentifier", zh: "主体密钥标识", family: "ext" },
  "2.5.29.15": { name: "keyUsage", zh: "密钥用法扩展", family: "ext" },
  "2.5.29.19": { name: "basicConstraints", zh: "基本约束扩展", family: "ext" },
  "2.5.29.35": { name: "authorityKeyIdentifier", zh: "颁发者密钥标识", family: "ext" },
  "2.5.29.37": { name: "extKeyUsage", zh: "增强密钥用法", family: "ext" },
};

const SIGNED_DATA_OIDS = new Set([
  "1.2.840.113549.1.7.2",
  "1.2.156.10197.6.1.4.2.2",
]);
const DATA_OIDS = new Set([
  "1.2.840.113549.1.7.1",
  "1.2.156.10197.6.1.4.2.1",
]);
const SM3_OID = "1.2.156.10197.1.401";
const SHA256_OID = "2.16.840.1.101.3.4.2.1";
const EC_PUBLIC_KEY_OID = "1.2.840.10045.2.1";
const SM2_CURVE_OID = "1.2.156.10197.1.301";
const MESSAGE_DIGEST_OID = "1.2.840.113549.1.9.4";

export const CRYPTO_INSPECTABLE_TAGS = new Set([
  "PtcptSgntr",
  "CdesSgntr",
  "Sgntr",
  "Cert",
  "SgnCert",
  "CPEPk",
  "PukCpeEnc",
  "MbrPk",
]);

export const XRAY_GROUP_PALETTES = {
  envelope: {
    label: "容器 / 信封",
    text: "#7dd3fc",
    soft: "rgba(56, 189, 248, 0.14)",
    strong: "rgba(14, 165, 233, 0.28)",
    border: "rgba(56, 189, 248, 0.72)",
    glow: "rgba(56, 189, 248, 0.35)",
  },
  oid: {
    label: "算法 / OID",
    text: "#c4b5fd",
    soft: "rgba(167, 139, 250, 0.14)",
    strong: "rgba(139, 92, 246, 0.28)",
    border: "rgba(167, 139, 250, 0.72)",
    glow: "rgba(167, 139, 250, 0.35)",
  },
  cert: {
    label: "证书 / 身份",
    text: "#6ee7b7",
    soft: "rgba(16, 185, 129, 0.14)",
    strong: "rgba(16, 185, 129, 0.28)",
    border: "rgba(52, 211, 153, 0.72)",
    glow: "rgba(16, 185, 129, 0.35)",
  },
  crypto: {
    label: "公钥 / 签名值",
    text: "#fcd34d",
    soft: "rgba(245, 158, 11, 0.14)",
    strong: "rgba(245, 158, 11, 0.28)",
    border: "rgba(251, 191, 36, 0.76)",
    glow: "rgba(245, 158, 11, 0.35)",
  },
  content: {
    label: "原文 / 摘要",
    text: "#67e8f9",
    soft: "rgba(6, 182, 212, 0.14)",
    strong: "rgba(6, 182, 212, 0.28)",
    border: "rgba(34, 211, 238, 0.72)",
    glow: "rgba(6, 182, 212, 0.35)",
  },
  time: {
    label: "有效期 / 序号",
    text: "#93c5fd",
    soft: "rgba(59, 130, 246, 0.14)",
    strong: "rgba(59, 130, 246, 0.28)",
    border: "rgba(96, 165, 250, 0.72)",
    glow: "rgba(59, 130, 246, 0.35)",
  },
  fault: {
    label: "异常 / 告警",
    text: "#fda4af",
    soft: "rgba(244, 63, 94, 0.18)",
    strong: "rgba(244, 63, 94, 0.32)",
    border: "rgba(251, 113, 133, 0.85)",
    glow: "rgba(244, 63, 94, 0.42)",
  },
};

// ============================================================================
// 3. 基础编解码工具（UTF-8 / Hex / Base64）
// ============================================================================
export function utf8Bytes(str) {
  const text = String(str ?? "");
  if (typeof TextEncoder !== "undefined") {
    return new TextEncoder().encode(text);
  }
  const encoded = encodeURIComponent(text);
  const bytes = [];
  for (let i = 0; i < encoded.length; i += 1) {
    if (encoded[i] === "%") {
      bytes.push(parseInt(encoded.slice(i + 1, i + 3), 16));
      i += 2;
    } else {
      bytes.push(encoded.charCodeAt(i));
    }
  }
  return Uint8Array.from(bytes);
}

export function decodeUtf8Safe(bytes) {
  if (!bytes || bytes.length === 0) return "";
  try {
    if (typeof TextDecoder !== "undefined") {
      return new TextDecoder("utf-8", { fatal: false }).decode(bytes);
    }
  } catch {
    // fallback below
  }
  let s = "";
  for (let i = 0; i < bytes.length; i += 1) {
    s += String.fromCharCode(bytes[i]);
  }
  return s;
}

export function bytesToHex(bytes, upper = true) {
  if (!bytes || bytes.length === 0) return "";
  let out = "";
  for (let i = 0; i < bytes.length; i += 1) {
    out += bytes[i].toString(16).padStart(2, "0");
  }
  return upper ? out.toUpperCase() : out;
}

export function hexToBytes(hexStr) {
  const clean = String(hexStr ?? "").replace(/[\s:-]+/g, "");
  if (!clean || clean.length % 2 !== 0 || !/^[0-9a-fA-F]+$/.test(clean)) {
    return null;
  }
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i += 1) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

export function base64ToBytes(b64Str) {
  let clean = String(b64Str ?? "").trim();
  if (!clean) return null;
  // Strip PEM armor if present
  if (clean.includes("-----BEGIN")) {
    clean = clean
      .replace(/-----BEGIN [^-]+-----/g, "")
      .replace(/-----END [^-]+-----/g, "");
  }
  clean = clean.replace(/\s+/g, "").replace(/-/g, "+").replace(/_/g, "/");
  if (!clean || !/^[A-Za-z0-9+/]+={0,2}$/.test(clean)) {
    return null;
  }
  const mod = clean.length % 4;
  if (mod === 1) return null;
  if (mod === 2) clean += "==";
  else if (mod === 3) clean += "=";

  const alphabet =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  const lookup = new Int16Array(128).fill(-1);
  for (let i = 0; i < alphabet.length; i += 1) {
    lookup[alphabet.charCodeAt(i)] = i;
  }

  let padding = 0;
  if (clean.endsWith("==")) padding = 2;
  else if (clean.endsWith("=")) padding = 1;

  const byteLen = (clean.length / 4) * 3 - padding;
  const out = new Uint8Array(byteLen);
  let pos = 0;

  for (let i = 0; i < clean.length; i += 4) {
    const c0 = lookup[clean.charCodeAt(i)];
    const c1 = lookup[clean.charCodeAt(i + 1)];
    const c2 = clean[i + 2] === "=" ? 0 : lookup[clean.charCodeAt(i + 2)];
    const c3 = clean[i + 3] === "=" ? 0 : lookup[clean.charCodeAt(i + 3)];
    if (c0 < 0 || c1 < 0 || c2 < 0 || c3 < 0) return null;
    const triple = (c0 << 18) | (c1 << 12) | (c2 << 6) | c3;
    if (pos < byteLen) out[pos++] = (triple >>> 16) & 0xff;
    if (pos < byteLen) out[pos++] = (triple >>> 8) & 0xff;
    if (pos < byteLen) out[pos++] = triple & 0xff;
  }
  return out;
}

export function extractMainBodyXml(rawXml) {
  if (!rawXml || typeof rawXml !== "string") return null;
  const match = rawXml.match(/<MainBody(?:\s[^>]*)?>[\s\S]*?<\/MainBody>/);
  return match ? match[0] : null;
}

// ============================================================================
// 4. 纯 JS GM/T 0004-2012 SM3 杂凑算法
// ============================================================================
function rotl32(val, shift) {
  const s = shift & 31;
  return s === 0 ? val >>> 0 : ((val << s) | (val >>> (32 - s))) >>> 0;
}

export function sm3Bytes(input) {
  const msg = typeof input === "string" ? utf8Bytes(input) : input;
  const bitLen = BigInt(msg.length) * 8n;
  const rem = (msg.length + 1) % 64;
  const padZeroLen = rem <= 56 ? 56 - rem : 64 + 56 - rem;
  const totalLen = msg.length + 1 + padZeroLen + 8;
  const buf = new Uint8Array(totalLen);
  buf.set(msg, 0);
  buf[msg.length] = 0x80;

  const dv = new DataView(buf.buffer);
  dv.setUint32(totalLen - 8, Number((bitLen >> 32n) & 0xffffffffn), false);
  dv.setUint32(totalLen - 4, Number(bitLen & 0xffffffffn), false);

  const V = new Uint32Array([
    0x7380166f, 0x4914b2b9, 0x172442d7, 0xda8a0600,
    0xa96f30bc, 0x163138aa, 0xe38dee4d, 0xb0fb0e4e,
  ]);
  const W = new Uint32Array(68);
  const W1 = new Uint32Array(64);

  for (let offset = 0; offset < totalLen; offset += 64) {
    for (let j = 0; j < 16; j += 1) {
      W[j] = dv.getUint32(offset + j * 4, false);
    }
    for (let j = 16; j < 68; j += 1) {
      const x = W[j - 16] ^ W[j - 9] ^ rotl32(W[j - 3], 15);
      const p1 = x ^ rotl32(x, 15) ^ rotl32(x, 23);
      W[j] = (p1 ^ rotl32(W[j - 13], 7) ^ W[j - 6]) >>> 0;
    }
    for (let j = 0; j < 64; j += 1) {
      W1[j] = (W[j] ^ W[j + 4]) >>> 0;
    }

    let A = V[0];
    let B = V[1];
    let C = V[2];
    let D = V[3];
    let E = V[4];
    let F = V[5];
    let G = V[6];
    let H = V[7];

    for (let j = 0; j < 64; j += 1) {
      const Tj = j < 16 ? 0x79cc4519 : 0x7a879d8a;
      const a12 = rotl32(A, 12);
      const ss1 = rotl32((a12 + E + rotl32(Tj, j)) >>> 0, 7);
      const ss2 = (ss1 ^ a12) >>> 0;
      const ff =
        j < 16
          ? (A ^ B ^ C) >>> 0
          : ((A & B) | (A & C) | (B & C)) >>> 0;
      const gg =
        j < 16
          ? (E ^ F ^ G) >>> 0
          : ((E & F) | ((~E >>> 0) & G)) >>> 0;
      const tt1 = (ff + D + ss2 + W1[j]) >>> 0;
      const tt2 = (gg + H + ss1 + W[j]) >>> 0;

      D = C;
      C = rotl32(B, 9);
      B = A;
      A = tt1;
      H = G;
      G = rotl32(F, 19);
      F = E;
      E = (tt2 ^ rotl32(tt2, 9) ^ rotl32(tt2, 17)) >>> 0;
    }

    V[0] = (V[0] ^ A) >>> 0;
    V[1] = (V[1] ^ B) >>> 0;
    V[2] = (V[2] ^ C) >>> 0;
    V[3] = (V[3] ^ D) >>> 0;
    V[4] = (V[4] ^ E) >>> 0;
    V[5] = (V[5] ^ F) >>> 0;
    V[6] = (V[6] ^ G) >>> 0;
    V[7] = (V[7] ^ H) >>> 0;
  }

  const out = new Uint8Array(32);
  const outDv = new DataView(out.buffer);
  for (let i = 0; i < 8; i += 1) {
    outDv.setUint32(i * 4, V[i], false);
  }
  return out;
}

export function sm3Hex(input, upper = true) {
  return bytesToHex(sm3Bytes(input), upper);
}

// ============================================================================
// 5. 纯 JS 同步 SHA-256（FIPS 180-4，无 HTTPS 限制）
// ============================================================================
const SHA256_K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1,
  0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3,
  0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786,
  0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147,
  0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
  0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85, 0xa2bfe8a1, 0xa81a664b,
  0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a,
  0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208,
  0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
]);

function rotr32(val, shift) {
  return ((val >>> shift) | (val << (32 - shift))) >>> 0;
}

export function sha256Bytes(input) {
  const msg = typeof input === "string" ? utf8Bytes(input) : input;
  const bitLen = BigInt(msg.length) * 8n;
  const rem = (msg.length + 1) % 64;
  const padZeroLen = rem <= 56 ? 56 - rem : 64 + 56 - rem;
  const totalLen = msg.length + 1 + padZeroLen + 8;
  const buf = new Uint8Array(totalLen);
  buf.set(msg, 0);
  buf[msg.length] = 0x80;

  const dv = new DataView(buf.buffer);
  dv.setUint32(totalLen - 8, Number((bitLen >> 32n) & 0xffffffffn), false);
  dv.setUint32(totalLen - 4, Number(bitLen & 0xffffffffn), false);

  const H = new Uint32Array([
    0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
    0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
  ]);
  const W = new Uint32Array(64);

  for (let offset = 0; offset < totalLen; offset += 64) {
    for (let i = 0; i < 16; i += 1) {
      W[i] = dv.getUint32(offset + i * 4, false);
    }
    for (let i = 16; i < 64; i += 1) {
      const s0 = rotr32(W[i - 15], 7) ^ rotr32(W[i - 15], 18) ^ (W[i - 15] >>> 3);
      const s1 = rotr32(W[i - 2], 17) ^ rotr32(W[i - 2], 19) ^ (W[i - 2] >>> 10);
      W[i] = (W[i - 16] + s0 + W[i - 7] + s1) >>> 0;
    }

    let a = H[0];
    let b = H[1];
    let c = H[2];
    let d = H[3];
    let e = H[4];
    let f = H[5];
    let g = H[6];
    let h = H[7];

    for (let i = 0; i < 64; i += 1) {
      const S1 = rotr32(e, 6) ^ rotr32(e, 11) ^ rotr32(e, 25);
      const ch = (e & f) ^ ((~e >>> 0) & g);
      const temp1 = (h + S1 + ch + SHA256_K[i] + W[i]) >>> 0;
      const S0 = rotr32(a, 2) ^ rotr32(a, 13) ^ rotr32(a, 22);
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const temp2 = (S0 + maj) >>> 0;

      h = g;
      g = f;
      f = e;
      e = (d + temp1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (temp1 + temp2) >>> 0;
    }

    H[0] = (H[0] + a) >>> 0;
    H[1] = (H[1] + b) >>> 0;
    H[2] = (H[2] + c) >>> 0;
    H[3] = (H[3] + d) >>> 0;
    H[4] = (H[4] + e) >>> 0;
    H[5] = (H[5] + f) >>> 0;
    H[6] = (H[6] + g) >>> 0;
    H[7] = (H[7] + h) >>> 0;
  }

  const out = new Uint8Array(32);
  const outDv = new DataView(out.buffer);
  for (let i = 0; i < 8; i += 1) {
    outDv.setUint32(i * 4, H[i], false);
  }
  return out;
}

export function sha256Hex(input, upper = true) {
  return bytesToHex(sha256Bytes(input), upper);
}

// ============================================================================
// 6. SM2 椭圆曲线方程与 (r, s) 标量范围验算
// ============================================================================
export function verifySm2CurvePoint(xHex, yHex) {
  if (!xHex || !yHex) return false;
  try {
    const x = BigInt(`0x${xHex}`);
    const y = BigInt(`0x${yHex}`);
    if (x < 0n || x >= SM2_P || y < 0n || y >= SM2_P) return false;
    const lhs = (y * y) % SM2_P;
    const rhs = (x * x * x + SM2_A * x + SM2_B) % SM2_P;
    const normLhs = ((lhs % SM2_P) + SM2_P) % SM2_P;
    const normRhs = ((rhs % SM2_P) + SM2_P) % SM2_P;
    return normLhs === normRhs;
  } catch {
    return false;
  }
}

export function verifySm2SignatureScalars(rHex, sHex) {
  if (!rHex || !sHex) return false;
  try {
    const r = BigInt(`0x${rHex}`);
    const s = BigInt(`0x${sHex}`);
    if (r < 1n || r >= SM2_N) return false;
    if (s < 1n || s >= SM2_N) return false;
    if ((r + s) % SM2_N === 0n) return false;
    return true;
  } catch {
    return false;
  }
}

// ============================================================================
// 7. 字节精确偏移 ASN.1 DER 解析器
// ============================================================================
const UNIVERSAL_TAG_NAMES = {
  0x01: "BOOLEAN",
  0x02: "INTEGER",
  0x03: "BIT STRING",
  0x04: "OCTET STRING",
  0x05: "NULL",
  0x06: "OBJECT IDENTIFIER",
  0x0a: "ENUMERATED",
  0x0c: "UTF8String",
  0x10: "SEQUENCE",
  0x11: "SET",
  0x12: "NumericString",
  0x13: "PrintableString",
  0x14: "TeletexString",
  0x16: "IA5String",
  0x17: "UTCTime",
  0x18: "GeneralizedTime",
  0x1e: "BMPString",
};

function decodeOid(bytes) {
  if (!bytes || bytes.length === 0) return "";
  const first = bytes[0];
  const arcs = [Math.floor(first / 40), first % 40];
  let acc = 0n;
  let inArc = false;
  for (let i = 1; i < bytes.length; i += 1) {
    const b = bytes[i];
    acc = (acc << 7n) | BigInt(b & 0x7f);
    inArc = true;
    if ((b & 0x80) === 0) {
      arcs.push(acc.toString());
      acc = 0n;
      inArc = false;
    }
  }
  if (inArc) arcs.push(acc.toString());
  return arcs.join(".");
}

function parseAsn1Time(str, isGeneralized) {
  const s = String(str ?? "").trim();
  const match = isGeneralized
    ? s.match(/^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})?Z?$/)
    : s.match(/^(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})?Z?$/);
  if (!match) return { display: s, timestamp: null };
  let year = Number(match[1]);
  if (!isGeneralized) {
    year = year >= 50 ? 1900 + year : 2000 + year;
  }
  const month = Number(match[2]);
  const day = Number(match[3]);
  const hour = Number(match[4]);
  const minute = Number(match[5]);
  const second = Number(match[6] ?? "0");
  const ts = Date.UTC(year, month - 1, day, hour, minute, second);
  const pad = (n) => String(n).padStart(2, "0");
  return {
    display: `${year}-${pad(month)}-${pad(day)} ${pad(hour)}:${pad(minute)}:${pad(second)} UTC`,
    isoDate: `${year}-${pad(month)}-${pad(day)}`,
    timestamp: Number.isFinite(ts) ? ts : null,
  };
}

function stripLeadingZeroByte(hex) {
  if (!hex) return "";
  if (hex.length === 66 && hex.startsWith("00")) {
    return hex.slice(2);
  }
  return hex;
}

function getTagLabel(tagByte, tagClass, tagNumber, constructed) {
  if (tagClass === 0) {
    return UNIVERSAL_TAG_NAMES[tagNumber] || `UNIVERSAL(0x${tagByte.toString(16).toUpperCase()})`;
  }
  if (tagClass === 2) {
    return `[${tagNumber}]${constructed ? " (EXPLICIT)" : " (IMPLICIT)"}`;
  }
  const clsNames = ["UNIVERSAL", "APPLICATION", "CONTEXT", "PRIVATE"];
  return `${clsNames[tagClass]}[${tagNumber}]`;
}

export function parseAsn1Node(bytes, offset, endLimit, ctx, depth = 0) {
  if (offset >= endLimit || depth > 22 || ctx.count > 480) {
    return null;
  }
  const tagStart = offset;
  const firstByte = bytes[offset];
  const tagClass = (firstByte >>> 6) & 0x03;
  const constructed = (firstByte & 0x20) !== 0;
  let tagNumber = firstByte & 0x1f;
  let cursor = offset + 1;

  if (tagNumber === 0x1f) {
    tagNumber = 0;
    while (cursor < endLimit) {
      const b = bytes[cursor++];
      tagNumber = (tagNumber << 7) | (b & 0x7f);
      if ((b & 0x80) === 0) break;
    }
  }
  const tagEnd = cursor;
  if (cursor >= endLimit) return null;

  const lenStart = cursor;
  const firstLen = bytes[cursor++];
  let valueLen = 0;
  let indefinite = false;
  if (firstLen === 0x80) {
    indefinite = true;
  } else if ((firstLen & 0x80) === 0) {
    valueLen = firstLen;
  } else {
    const numOctets = firstLen & 0x7f;
    if (numOctets === 0 || numOctets > 4 || cursor + numOctets > endLimit) {
      return null;
    }
    for (let i = 0; i < numOctets; i += 1) {
      valueLen = (valueLen << 8) | bytes[cursor++];
    }
  }
  const lenEnd = cursor;
  const valStart = cursor;
  let valEnd = indefinite ? endLimit : valStart + valueLen;
  if (!indefinite && valEnd > endLimit) {
    return null;
  }

  const id = `n${ctx.count++}`;
  const tagHex = bytesToHex(bytes.subarray(tagStart, tagEnd), true);
  const tagLabel = getTagLabel(firstByte, tagClass, tagNumber, constructed);

  const node = {
    id,
    depth,
    tagByte: firstByte,
    tagHex,
    tagClass,
    tagNumber,
    constructed,
    tagLabel,
    tagStart,
    tagEnd,
    lenStart,
    lenEnd,
    valStart,
    valEnd,
    start: tagStart,
    end: valEnd,
    valueLength: valEnd - valStart,
    totalLength: valEnd - tagStart,
    children: [],
    semanticLabel: tagLabel,
    semanticDesc: "",
    group: constructed ? "envelope" : "content",
    decodedText: "",
    oid: null,
    oidMeta: null,
    fault: false,
    encapsulated: false,
  };

  if (constructed) {
    let childPos = valStart;
    while (childPos < valEnd) {
      if (indefinite && childPos + 1 < endLimit && bytes[childPos] === 0 && bytes[childPos + 1] === 0) {
        valEnd = childPos;
        node.valEnd = valEnd;
        node.end = childPos + 2;
        node.valueLength = valEnd - valStart;
        node.totalLength = node.end - node.start;
        break;
      }
      const child = parseAsn1Node(bytes, childPos, valEnd, ctx, depth + 1);
      if (!child || child.end <= childPos) break;
      node.children.push(child);
      childPos = child.end;
    }
    node.decodedText = `${node.children.length} 个子节点 · ${node.valueLength} B`;
  } else {
    const slice = bytes.subarray(valStart, valEnd);
    if (tagClass === 0 && tagNumber === 0x06) {
      const oid = decodeOid(slice);
      const meta = OID_CATALOG[oid] || null;
      node.oid = oid;
      node.oidMeta = meta;
      node.group = "oid";
      node.decodedText = meta ? `${oid} → ${meta.zh}` : oid;
      node.semanticLabel = meta ? meta.zh : `OID ${oid}`;
    } else if (tagClass === 0 && tagNumber === 0x02) {
      const hex = bytesToHex(slice, true);
      node.group = slice.length <= 8 ? "time" : "crypto";
      if (slice.length <= 6) {
        try {
          const v = BigInt(`0x${hex}`);
          node.decodedText = `${v.toString()} (0x${hex})`;
        } catch {
          node.decodedText = `0x${hex}`;
        }
      } else {
        const hasSignPad = slice.length > 1 && slice[0] === 0x00;
        node.decodedText = `0x${hex.slice(0, 16)}…${hex.slice(-8)} (${slice.length} B${hasSignPad ? ", 含正数补零 0x00" : ""})`;
      }
    } else if (tagClass === 0 && tagNumber === 0x05) {
      node.group = "envelope";
      node.decodedText = "NULL";
    } else if (tagClass === 0 && tagNumber === 0x01) {
      node.group = "time";
      node.decodedText = slice[0] ? "TRUE (0xFF)" : "FALSE (0x00)";
    } else if (
      tagClass === 0 &&
      (tagNumber === 0x0c || tagNumber === 0x13 || tagNumber === 0x16 || tagNumber === 0x14 || tagNumber === 0x12)
    ) {
      const txt = decodeUtf8Safe(slice);
      node.group = "cert";
      node.decodedText = txt;
    } else if (tagClass === 0 && (tagNumber === 0x17 || tagNumber === 0x18)) {
      const raw = decodeUtf8Safe(slice);
      const parsed = parseAsn1Time(raw, tagNumber === 0x18);
      node.group = "time";
      node.decodedText = parsed.display;
      node.timeMeta = parsed;
    } else if (tagClass === 0 && tagNumber === 0x03) {
      const unusedBits = slice.length > 0 ? slice[0] : 0;
      const payload = slice.subarray(1);
      node.group = "crypto";
      node.decodedText = `${payload.length} B (unusedBits=${unusedBits}) · ${bytesToHex(payload.subarray(0, 8), true)}…`;
    } else if (tagClass === 0 && tagNumber === 0x04) {
      const hex = bytesToHex(slice, true);
      node.group = "content";
      node.decodedText =
        slice.length <= 32
          ? `${slice.length} B · ${hex}`
          : `${slice.length} B · ${hex.slice(0, 24)}…${hex.slice(-8)}`;
    } else {
      const hex = bytesToHex(slice, true);
      node.decodedText =
        slice.length <= 24 ? hex : `${slice.length} B · ${hex.slice(0, 24)}…`;
    }
  }

  return node;
}

function tryParseEncapsulated(bytes, valStart, valEnd, ctx, depth) {
  if (valEnd - valStart < 4) return null;
  const child = parseAsn1Node(bytes, valStart, valEnd, ctx, depth);
  if (child && child.end === valEnd) {
    child.encapsulated = true;
    return child;
  }
  return null;
}

// ============================================================================
// 8. X.509 / PKCS#7 / SM2 语义标注器
// ============================================================================
function extractRdnString(nameNode) {
  if (!nameNode || !nameNode.children) return "";
  const parts = [];
  for (const rdnSet of nameNode.children) {
    if (!rdnSet.children) continue;
    for (const atv of rdnSet.children) {
      if (!atv.children || atv.children.length < 2) continue;
      const oidNode = atv.children[0];
      const valNode = atv.children[1];
      const key = oidNode.oidMeta?.name || oidNode.oid || "?";
      const val = valNode.decodedText || "";
      parts.push(`${key}=${val}`);
      atv.semanticLabel = `${key} = ${val}`;
      atv.group = "cert";
      oidNode.semanticLabel = oidNode.oidMeta?.zh || oidNode.oid || "属性 OID";
      valNode.semanticLabel = `${key} 取值`;
    }
  }
  return parts.join(", ");
}

function annotatePublicKeyBitString(bitStrNode, bytes, ctx) {
  if (!bitStrNode || bitStrNode.tagClass !== 0 || bitStrNode.tagNumber !== 0x03) {
    return null;
  }
  const unusedBits = bytes[bitStrNode.valStart];
  const payloadStart = bitStrNode.valStart + 1;
  const payloadEnd = bitStrNode.valEnd;
  const payload = bytes.subarray(payloadStart, payloadEnd);

  bitStrNode.semanticLabel = "SM2 公钥位串 (subjectPublicKey)";
  bitStrNode.group = "crypto";

  if (unusedBits === 0 && payload.length === 65 && payload[0] === 0x04) {
    const xHex = bytesToHex(payload.subarray(1, 33), true);
    const yHex = bytesToHex(payload.subarray(33, 65), true);
    const curveValid = verifySm2CurvePoint(xHex, yHex);
    const uncompressedHex = bytesToHex(payload, true);

    bitStrNode.decodedText = `04 ‖ X(32B) ‖ Y(32B) · ${curveValid ? "✓ sm2p256v1 曲线验证通过" : "✕ 不在 sm2p256v1 曲线上"}`;
    bitStrNode.semanticDesc =
      "未压缩椭圆曲线点 04‖X‖Y（共 65 字节，X/Y 各 256 bit 坐标）";

    // Attach 3 virtual slice children for byte-exact Hex highlighting!
    bitStrNode.children = [
      {
        id: `n${ctx.count++}`,
        depth: bitStrNode.depth + 1,
        tagByte: 0x04,
        tagHex: "04",
        tagClass: 0,
        tagNumber: 4,
        constructed: false,
        tagLabel: "POINT FORMAT",
        tagStart: payloadStart,
        tagEnd: payloadStart + 1,
        lenStart: payloadStart + 1,
        lenEnd: payloadStart + 1,
        valStart: payloadStart,
        valEnd: payloadStart + 1,
        start: payloadStart,
        end: payloadStart + 1,
        valueLength: 1,
        totalLength: 1,
        children: [],
        semanticLabel: "未压缩点前导标识 (0x04)",
        semanticDesc: "SEC 1 / GM/T 0003 标准未压缩椭圆曲线点前缀 0x04",
        group: "oid",
        decodedText: "0x04 (Uncompressed EC Point)",
        fault: false,
        encapsulated: true,
      },
      {
        id: `n${ctx.count++}`,
        depth: bitStrNode.depth + 1,
        tagByte: 0,
        tagHex: "X",
        tagClass: 0,
        tagNumber: 0,
        constructed: false,
        tagLabel: "SM2 X (256b)",
        tagStart: payloadStart + 1,
        tagEnd: payloadStart + 1,
        lenStart: payloadStart + 1,
        lenEnd: payloadStart + 1,
        valStart: payloadStart + 1,
        valEnd: payloadStart + 33,
        start: payloadStart + 1,
        end: payloadStart + 33,
        valueLength: 32,
        totalLength: 32,
        children: [],
        semanticLabel: "SM2 公钥 X 坐标 (32 B)",
        semanticDesc: "sm2p256v1 椭圆曲线点横坐标 X（256-bit 无符号大端整数）",
        group: "crypto",
        decodedText: xHex,
        fault: !curveValid,
        encapsulated: true,
      },
      {
        id: `n${ctx.count++}`,
        depth: bitStrNode.depth + 1,
        tagByte: 0,
        tagHex: "Y",
        tagClass: 0,
        tagNumber: 0,
        constructed: false,
        tagLabel: "SM2 Y (256b)",
        tagStart: payloadStart + 33,
        tagEnd: payloadStart + 33,
        lenStart: payloadStart + 33,
        lenEnd: payloadStart + 33,
        valStart: payloadStart + 33,
        valEnd: payloadStart + 65,
        start: payloadStart + 33,
        end: payloadStart + 65,
        valueLength: 32,
        totalLength: 32,
        children: [],
        semanticLabel: "SM2 公钥 Y 坐标 (32 B)",
        semanticDesc: "sm2p256v1 椭圆曲线点纵坐标 Y（256-bit 无符号大端整数）",
        group: "crypto",
        decodedText: yHex,
        fault: !curveValid,
        encapsulated: true,
      },
    ];

    return {
      uncompressedHex,
      xHex,
      yHex,
      curveValid,
      nodeId: bitStrNode.id,
    };
  }
  return null;
}

function annotateSm2SignatureSequence(seqNode, bytes) {
  if (
    !seqNode ||
    seqNode.tagClass !== 0 ||
    seqNode.tagNumber !== 0x10 ||
    !seqNode.children ||
    seqNode.children.length !== 2
  ) {
    return null;
  }
  const [rNode, sNode] = seqNode.children;
  if (
    rNode.tagClass !== 0 ||
    rNode.tagNumber !== 0x02 ||
    sNode.tagClass !== 0 ||
    sNode.tagNumber !== 0x02
  ) {
    return null;
  }
  const rRawHex = bytesToHex(bytes.subarray(rNode.valStart, rNode.valEnd), true);
  const sRawHex = bytesToHex(bytes.subarray(sNode.valStart, sNode.valEnd), true);
  const rHex = stripLeadingZeroByte(rRawHex);
  const sHex = stripLeadingZeroByte(sRawHex);
  const rsValid = verifySm2SignatureScalars(rHex, sHex);

  seqNode.semanticLabel = "SM2 签名值 SEQUENCE { r, s }";
  seqNode.semanticDesc = "GM/T 0009 标准 ASN.1 DER 编码的 SM2 签名分量对";
  seqNode.group = "crypto";
  seqNode.decodedText = `r(${rHex.length / 2}B) · s(${sHex.length / 2}B) · ${rsValid ? "✓ 标量合法" : "✕ 标量越界"}`;

  rNode.semanticLabel = "签名分量 r (INTEGER)";
  rNode.semanticDesc =
    rRawHex.length === 66
      ? "256-bit 签名分量 r（ASN.1 首位 ≥ 0x80，已补 0x00 表示非负整数）"
      : "256-bit SM2 签名分量 r（范围 1 ≤ r < n）";
  rNode.group = "crypto";
  rNode.decodedText = rHex;
  rNode.fault = !rsValid;

  sNode.semanticLabel = "签名分量 s (INTEGER)";
  sNode.semanticDesc =
    sRawHex.length === 66
      ? "256-bit 签名分量 s（ASN.1 首位 ≥ 0x80，已补 0x00 表示非负整数）"
      : "256-bit SM2 签名分量 s（范围 1 ≤ s < n）";
  sNode.group = "crypto";
  sNode.decodedText = sHex;
  sNode.fault = !rsValid;

  return {
    rHex,
    sHex,
    rRawBytes: rNode.valueLength,
    sRawBytes: sNode.valueLength,
    rsValid,
    encoding: "ASN.1 DER SEQUENCE { r, s }",
    nodeId: seqNode.id,
  };
}

function annotateAlgorithmIdentifier(node, labelPrefix = "算法标识") {
  if (!node || !node.children || node.children.length === 0) return "";
  const oidNode = node.children[0];
  const paramNode = node.children[1] || null;
  const oidZh = oidNode?.oidMeta?.zh || oidNode?.oid || "";
  const paramZh = paramNode?.oidMeta?.zh || paramNode?.oid || "";
  node.semanticLabel = labelPrefix;
  node.group = "oid";
  node.decodedText = paramZh ? `${oidZh} · 参数 ${paramZh}` : oidZh;
  if (oidNode) oidNode.semanticLabel = "算法 OID";
  if (paramNode) {
    paramNode.semanticLabel = paramNode.oid ? "曲线 / 参数 OID" : "算法参数";
  }
  return oidNode?.oid || "";
}

function annotateX509Certificate(certNode, bytes, ctx) {
  if (!certNode || !certNode.children || certNode.children.length < 3) {
    return null;
  }
  const [tbs, sigAlg, sigVal] = certNode.children;
  if (!tbs || tbs.tagNumber !== 0x10 || !tbs.children || tbs.children.length < 6) {
    return null;
  }

  certNode.semanticLabel = "X.509 数字证书 (Certificate)";
  certNode.group = "cert";
  tbs.semanticLabel = "待签证书主体 (TBSCertificate)";
  tbs.group = "cert";

  let idx = 0;
  let version = 1;
  if (tbs.children[idx]?.tagClass === 2 && tbs.children[idx]?.tagNumber === 0) {
    const verNode = tbs.children[idx];
    verNode.semanticLabel = "证书版本 [0]";
    verNode.group = "time";
    const intChild = verNode.children?.[0];
    if (intChild && intChild.valueLength === 1) {
      version = bytes[intChild.valStart] + 1;
      intChild.semanticLabel = `X.509 v${version}`;
      verNode.decodedText = `X.509 v${version} (raw=${version - 1})`;
    }
    idx += 1;
  }

  const serialNode = tbs.children[idx++];
  const tbsSigAlgNode = tbs.children[idx++];
  const issuerNode = tbs.children[idx++];
  const validityNode = tbs.children[idx++];
  const subjectNode = tbs.children[idx++];
  const spkiNode = tbs.children[idx++];

  let serialHex = "";
  if (serialNode) {
    serialHex = bytesToHex(bytes.subarray(serialNode.valStart, serialNode.valEnd), true);
    serialNode.semanticLabel = "证书序列号 (serialNumber)";
    serialNode.group = "time";
    serialNode.decodedText = serialHex;
  }

  const tbsSigOid = annotateAlgorithmIdentifier(tbsSigAlgNode, "证书签名算法");
  const issuerStr = extractRdnString(issuerNode);
  if (issuerNode) {
    issuerNode.semanticLabel = "颁发者 (Issuer)";
    issuerNode.group = "cert";
    issuerNode.decodedText = issuerStr;
  }

  let notBefore = null;
  let notAfter = null;
  if (validityNode && validityNode.children?.length >= 2) {
    validityNode.semanticLabel = "证书有效期 (Validity)";
    validityNode.group = "time";
    const nb = validityNode.children[0];
    const na = validityNode.children[1];
    nb.semanticLabel = "生效时间 (notBefore)";
    na.semanticLabel = "失效时间 (notAfter)";
    notBefore = nb.timeMeta || { display: nb.decodedText, timestamp: null };
    notAfter = na.timeMeta || { display: na.decodedText, timestamp: null };
    validityNode.decodedText = `${notBefore.isoDate || notBefore.display} 至 ${notAfter.isoDate || notAfter.display}`;
  }

  const subjectStr = extractRdnString(subjectNode);
  if (subjectNode) {
    subjectNode.semanticLabel = "证书主体 (Subject)";
    subjectNode.group = "cert";
    subjectNode.decodedText = subjectStr;
  }

  let pubKeyInfo = null;
  if (spkiNode && spkiNode.children?.length >= 2) {
    spkiNode.semanticLabel = "主体公钥信息 (SubjectPublicKeyInfo)";
    spkiNode.group = "crypto";
    annotateAlgorithmIdentifier(spkiNode.children[0], "公钥算法与曲线");
    pubKeyInfo = annotatePublicKeyBitString(spkiNode.children[1], bytes, ctx);
    if (pubKeyInfo) {
      spkiNode.decodedText = `SM2 未压缩公钥 65 B · ${pubKeyInfo.curveValid ? "✓ 曲线合法" : "✕ 曲线异常"}`;
    }
  }

  for (let i = idx; i < tbs.children.length; i += 1) {
    const ext = tbs.children[i];
    if (ext.tagClass === 2 && ext.tagNumber === 3) {
      ext.semanticLabel = "X.509 v3 扩展项 [3]";
      ext.group = "envelope";
    }
  }

  const outerSigOid = annotateAlgorithmIdentifier(sigAlg, "外层签名算法");
  sigVal.semanticLabel = "证书自签名值 (signatureValue)";
  sigVal.group = "crypto";
  // Parse embedded SM2 SEQUENCE{r,s} inside certificate signatureValue BIT STRING
  if (sigVal.tagNumber === 0x03 && sigVal.valueLength > 6) {
    const innerSig = tryParseEncapsulated(bytes, sigVal.valStart + 1, sigVal.valEnd, ctx, sigVal.depth + 1);
    if (innerSig) {
      annotateSm2SignatureSequence(innerSig, bytes);
      sigVal.children = [innerSig];
    }
  }

  const certDerBytes = bytes.subarray(certNode.start, certNode.end);
  const fingerprintSha256 = sha256Hex(certDerBytes, true);
  certNode.decodedText = `${subjectStr || "X.509 证书"} · SHA-256 ${fingerprintSha256.slice(0, 12)}…`;

  return {
    nodeId: certNode.id,
    version,
    serialHex,
    subject: subjectStr,
    issuer: issuerStr,
    isSelfSigned: Boolean(subjectStr && subjectStr === issuerStr),
    signatureAlgorithmOid: outerSigOid || tbsSigOid,
    signatureAlgorithmLabel:
      OID_CATALOG[outerSigOid || tbsSigOid]?.zh || outerSigOid || tbsSigOid || "未知",
    notBefore,
    notAfter,
    fingerprintSha256,
    publicKey: pubKeyInfo,
    derLength: certDerBytes.length,
    validityNodeId: validityNode?.id || certNode.id,
    serialNodeId: serialNode?.id || certNode.id,
  };
}

function annotatePkcs7SignedData(root, bytes, ctx, mainBodyXml) {
  const contentTypeNode = root.children[0];
  const explicitContentNode = root.children[1];
  const signedDataNode = explicitContentNode?.children?.[0];
  if (!signedDataNode || signedDataNode.tagNumber !== 0x10) return null;

  const isGmStandard = contentTypeNode.oid === "1.2.156.10197.6.1.4.2.2";
  root.semanticLabel = isGmStandard
    ? "GM/T 0010 国密签名容器 (ContentInfo)"
    : "PKCS#7 / CMS 签名容器 (ContentInfo)";
  root.group = "envelope";
  contentTypeNode.semanticLabel = "内容类型 OID (contentType)";
  explicitContentNode.semanticLabel = "内容载荷 [0] EXPLICIT";
  explicitContentNode.group = "envelope";
  signedDataNode.semanticLabel = "签名数据主体 (SignedData)";
  signedDataNode.group = "envelope";

  const sdChildren = signedDataNode.children || [];
  let idx = 0;

  // version
  const verNode = sdChildren[idx++];
  let version = 1;
  if (verNode && verNode.tagNumber === 0x02) {
    version = bytes[verNode.valStart];
    verNode.semanticLabel = `SignedData 版本 (v${version})`;
    verNode.group = "time";
  }

  // digestAlgorithms SET
  const digestAlgsNode = sdChildren[idx++];
  const digestAlgOids = [];
  if (digestAlgsNode && digestAlgsNode.tagNumber === 0x11) {
    digestAlgsNode.semanticLabel = "摘要算法集合 (digestAlgorithms)";
    digestAlgsNode.group = "oid";
    for (const alg of digestAlgsNode.children || []) {
      const oid = annotateAlgorithmIdentifier(alg, "摘要算法");
      if (oid) digestAlgOids.push(oid);
    }
    digestAlgsNode.decodedText =
      digestAlgOids.map((o) => OID_CATALOG[o]?.zh || o).join("、") || "空";
  }

  // encapContentInfo SEQUENCE
  const contentInfoNode = sdChildren[idx++];
  let attached = false;
  let embeddedBytes = null;
  let embeddedContentNodeId = contentInfoNode?.id || null;
  if (contentInfoNode && contentInfoNode.tagNumber === 0x10) {
    contentInfoNode.semanticLabel = "被签原文信息 (encapContentInfo)";
    contentInfoNode.group = "content";
    const ciOid = contentInfoNode.children?.[0];
    if (ciOid) {
      ciOid.semanticLabel = "原文类型 OID (eContentType)";
    }
    const ciPayloadWrapper = contentInfoNode.children?.[1];
    if (ciPayloadWrapper && ciPayloadWrapper.tagClass === 2 && ciPayloadWrapper.tagNumber === 0) {
      attached = true;
      ciPayloadWrapper.semanticLabel = "内嵌原文 [0] EXPLICIT (Attached)";
      ciPayloadWrapper.group = "content";
      const oct = ciPayloadWrapper.children?.[0];
      if (oct && oct.tagNumber === 0x04) {
        embeddedBytes = bytes.subarray(oct.valStart, oct.valEnd);
        embeddedContentNodeId = oct.id;
        oct.semanticLabel = "内嵌 <MainBody> 原文 (OCTET STRING)";
        oct.semanticDesc = "Attached 模式下直接封装在 PKCS#7 内部的报文明文 UTF-8 字节";
        oct.group = "content";
        const preview = decodeUtf8Safe(embeddedBytes.subarray(0, 80)).replace(/\s+/g, " ");
        oct.decodedText = `${embeddedBytes.length} B · ${preview}${embeddedBytes.length > 80 ? "…" : ""}`;
      }
    } else {
      contentInfoNode.decodedText = "Detached 分离式签名（不含原文，验签取报文 <MainBody>）";
    }
  }

  // Optional [0] certificates, [1] crls
  const certificates = [];
  let certsContainer = null;
  while (idx < sdChildren.length && sdChildren[idx].tagClass === 2) {
    const tagged = sdChildren[idx++];
    if (tagged.tagNumber === 0) {
      certsContainer = tagged;
      tagged.semanticLabel = `内嵌数字证书链 [0] (${tagged.children?.length ?? 0} 张)`;
      tagged.group = "cert";
      for (const certNode of tagged.children || []) {
        const parsedCert = annotateX509Certificate(certNode, bytes, ctx);
        if (parsedCert) certificates.push(parsedCert);
      }
    } else if (tagged.tagNumber === 1) {
      tagged.semanticLabel = "证书吊销列表 [1] (CRLs)";
      tagged.group = "envelope";
    }
  }

  // signerInfos SET
  const signerInfosNode = sdChildren[idx];
  let signerSummary = null;
  if (signerInfosNode && signerInfosNode.tagNumber === 0x11) {
    signerInfosNode.semanticLabel = `签名者信息集合 (signerInfos · ${signerInfosNode.children?.length ?? 0})`;
    signerInfosNode.group = "crypto";
    const firstSigner = signerInfosNode.children?.[0];
    if (firstSigner && firstSigner.tagNumber === 0x10) {
      firstSigner.semanticLabel = "签名者条目 (SignerInfo)";
      firstSigner.group = "crypto";
      const sKids = firstSigner.children || [];
      let sIdx = 0;

      const sVer = sKids[sIdx++];
      if (sVer) {
        sVer.semanticLabel = "SignerInfo 版本";
        sVer.group = "time";
      }

      const sidNode = sKids[sIdx++];
      let signerIssuer = "";
      let signerSerialHex = "";
      if (sidNode && sidNode.tagNumber === 0x10 && sidNode.children?.length >= 2) {
        sidNode.semanticLabel = "签名者标识 (IssuerAndSerialNumber)";
        sidNode.group = "cert";
        signerIssuer = extractRdnString(sidNode.children[0]);
        sidNode.children[0].semanticLabel = "颁发者 DN";
        signerSerialHex = bytesToHex(
          bytes.subarray(sidNode.children[1].valStart, sidNode.children[1].valEnd),
          true,
        );
        sidNode.children[1].semanticLabel = "目标证书序列号";
        sidNode.children[1].decodedText = signerSerialHex;
        sidNode.decodedText = `Serial ${signerSerialHex}`;
      }

      const sDigestAlg = sKids[sIdx++];
      const signerDigestOid = annotateAlgorithmIdentifier(sDigestAlg, "签名者摘要算法");

      // Optional [0] authenticatedAttributes (SignedAttrs)
      let signedAttrsMessageDigestHex = null;
      let signedAttrsDigestNodeId = null;
      let hasSignedAttrs = false;
      if (sKids[sIdx]?.tagClass === 2 && sKids[sIdx]?.tagNumber === 0) {
        hasSignedAttrs = true;
        const attrsNode = sKids[sIdx++];
        attrsNode.semanticLabel = `已签名属性集 [0] (SignedAttrs · ${attrsNode.children?.length ?? 0})`;
        attrsNode.group = "content";
        for (const attr of attrsNode.children || []) {
          const aOid = attr.children?.[0];
          const aSet = attr.children?.[1];
          if (aOid?.oid === MESSAGE_DIGEST_OID) {
            attr.semanticLabel = "属性: 原文摘要 (messageDigest)";
            attr.group = "content";
            const digestOct = aSet?.children?.[0];
            if (digestOct) {
              signedAttrsMessageDigestHex = bytesToHex(
                bytes.subarray(digestOct.valStart, digestOct.valEnd),
                true,
              );
              signedAttrsDigestNodeId = digestOct.id;
              digestOct.semanticLabel = "SignedAttrs messageDigest 摘要值";
              digestOct.group = "content";
              digestOct.decodedText = signedAttrsMessageDigestHex;
            }
          } else if (aOid?.oid) {
            attr.semanticLabel = `属性: ${OID_CATALOG[aOid.oid]?.zh || aOid.oid}`;
            attr.group = "oid";
          }
        }
      }

      const sEncAlg = sKids[sIdx++];
      const signerEncOid = annotateAlgorithmIdentifier(sEncAlg, "签名加密算法");

      const encDigestNode = sKids[sIdx++];
      let signatureInfo = null;
      if (encDigestNode && encDigestNode.tagNumber === 0x04) {
        encDigestNode.semanticLabel = "签名结果值 (encryptedDigest)";
        encDigestNode.group = "crypto";
        const innerSig = tryParseEncapsulated(
          bytes,
          encDigestNode.valStart,
          encDigestNode.valEnd,
          ctx,
          encDigestNode.depth + 1,
        );
        if (innerSig) {
          signatureInfo = annotateSm2SignatureSequence(innerSig, bytes);
          encDigestNode.children = [innerSig];
        } else if (encDigestNode.valueLength === 64) {
          const raw = bytes.subarray(encDigestNode.valStart, encDigestNode.valEnd);
          const rHex = bytesToHex(raw.subarray(0, 32), true);
          const sHex = bytesToHex(raw.subarray(32, 64), true);
          signatureInfo = {
            rHex,
            sHex,
            rRawBytes: 32,
            sRawBytes: 32,
            rsValid: verifySm2SignatureScalars(rHex, sHex),
            encoding: "Raw 64B r‖s",
            nodeId: encDigestNode.id,
          };
        }
      }

      // Match leaf certificate via IssuerAndSerialNumber
      let matchedCert = null;
      if (signerSerialHex) {
        matchedCert =
          certificates.find(
            (c) => c.serialHex.replace(/^0+/, "") === signerSerialHex.replace(/^0+/, ""),
          ) || null;
      }
      if (!matchedCert && certificates.length > 0) {
        matchedCert = certificates[0];
      }
      if (matchedCert) matchedCert.isSignerLeaf = true;

      signerSummary = {
        issuer: signerIssuer,
        serialHex: signerSerialHex,
        digestOid: signerDigestOid || digestAlgOids[0] || "",
        digestLabel:
          OID_CATALOG[signerDigestOid || digestAlgOids[0]]?.zh ||
          signerDigestOid ||
          "未知",
        encryptionOid: signerEncOid,
        encryptionLabel: OID_CATALOG[signerEncOid]?.zh || signerEncOid || "未知",
        hasSignedAttrs,
        signedAttrsMessageDigestHex,
        signedAttrsDigestNodeId,
        signature: signatureInfo,
        leafCert: matchedCert,
      };
    }
  }

  // Verify embedded content vs <MainBody>
  const mainBodyBytes = mainBodyXml ? utf8Bytes(mainBodyXml) : null;
  let contentMatch = null;
  if (attached && embeddedBytes && mainBodyBytes) {
    let same = embeddedBytes.length === mainBodyBytes.length;
    if (same) {
      for (let i = 0; i < embeddedBytes.length; i += 1) {
        if (embeddedBytes[i] !== mainBodyBytes[i]) {
          same = false;
          break;
        }
      }
    }
    contentMatch = {
      ok: same,
      embeddedLen: embeddedBytes.length,
      mainBodyLen: mainBodyBytes.length,
      nodeId: embeddedContentNodeId,
    };
  }

  // Verify SignedAttrs messageDigest against <MainBody> (or embedded content)
  let digestCheck = null;
  const targetBytes = mainBodyBytes || embeddedBytes;
  if (signerSummary?.signedAttrsMessageDigestHex && targetBytes) {
    const algoOid = signerSummary.digestOid;
    let computed = null;
    let algoName = "";
    if (algoOid === SM3_OID) {
      computed = sm3Hex(targetBytes, true);
      algoName = "SM3";
    } else if (algoOid === SHA256_OID) {
      computed = sha256Hex(targetBytes, true);
      algoName = "SHA-256";
    }
    if (computed) {
      digestCheck = {
        ok: computed === signerSummary.signedAttrsMessageDigestHex,
        algoName,
        expected: signerSummary.signedAttrsMessageDigestHex,
        computed,
        nodeId: signerSummary.signedAttrsDigestNodeId,
      };
    }
  }

  return {
    standard: isGmStandard ? "GM/T 0010 国密 PKCS#7" : "RFC 5652 / PKCS#7",
    version,
    attached,
    embeddedBytesLength: embeddedBytes ? embeddedBytes.length : 0,
    embeddedContentNodeId,
    certificates,
    certsContainerNodeId: certsContainer?.id || null,
    signer: signerSummary,
    contentMatch,
    digestCheck,
    mainBodySm3Hex: mainBodyBytes ? sm3Hex(mainBodyBytes, true) : null,
    mainBodyLength: mainBodyBytes ? mainBodyBytes.length : null,
  };
}

// ============================================================================
// 9. 证书有效期相对业务日期/当前时间计算
// ============================================================================
export function evaluateCertValidity(notBefore, notAfter, referenceDateStr = null) {
  const startTs = notBefore?.timestamp ?? (notBefore ? Date.parse(notBefore) : NaN);
  const endTs = notAfter?.timestamp ?? (notAfter ? Date.parse(notAfter) : NaN);
  if (!Number.isFinite(startTs) || !Number.isFinite(endTs) || endTs <= startTs) {
    return null;
  }
  let nowTs = Date.now();
  let refLabel = "当前时间";
  if (referenceDateStr && /^\d{4}-\d{2}-\d{2}/.test(referenceDateStr)) {
    const parsedRef = Date.parse(`${referenceDateStr.slice(0, 10)}T12:00:00Z`);
    if (Number.isFinite(parsedRef)) {
      nowTs = parsedRef;
      refLabel = `CPES 业务日 ${referenceDateStr.slice(0, 10)}`;
    }
  }
  const totalMs = endTs - startTs;
  const elapsedMs = nowTs - startTs;
  const remainingDays = Math.ceil((endTs - nowTs) / 86400000);
  const totalDays = Math.max(1, Math.round(totalMs / 86400000));
  const percent = Math.max(0, Math.min(100, (elapsedMs / totalMs) * 100));

  let status = "VALID";
  let statusText = `有效 · 剩余 ${remainingDays.toLocaleString()} 天`;
  if (nowTs < startTs) {
    status = "NOT_YET_VALID";
    statusText = `尚未生效（${Math.ceil((startTs - nowTs) / 86400000)} 天后生效）`;
  } else if (nowTs > endTs) {
    status = "EXPIRED";
    statusText = `已过期 ${Math.abs(remainingDays).toLocaleString()} 天`;
  } else if (remainingDays <= 30) {
    status = "EXPIRING_SOON";
    statusText = `即将过期 · 剩余 ${remainingDays} 天`;
  }

  return {
    status,
    ok: status === "VALID" || status === "EXPIRING_SOON",
    statusText,
    percent: Number(percent.toFixed(1)),
    remainingDays,
    totalDays,
    refLabel,
    fromDisplay: notBefore?.isoDate || String(notBefore || "").slice(0, 10),
    toDisplay: notAfter?.isoDate || String(notAfter || "").slice(0, 10),
  };
}

// ============================================================================
// 10. 顶层统一入口：自动识别并生成完整 X 光解剖报告
// ============================================================================
export function canInspectCryptoTag(tagName, value) {
  const cleanTag = String(tagName ?? "").replace(/^.*:/, "");
  const trimmed = String(value ?? "").trim();
  if (!trimmed || trimmed.length < 32) return false;
  if (CRYPTO_INSPECTABLE_TAGS.has(cleanTag)) return true;
  // Also allow PEM or obvious DER PKCS#7 / X.509 base64 (starts with MII / MIH / MEY / MEU / MFk)
  if (trimmed.includes("-----BEGIN")) return true;
  if (/^(MII|MIH|MFk|MEY|MEU|MEQ|MER|MES|MET)[A-Za-z0-9+/=\s]{30,}$/.test(trimmed)) {
    return true;
  }
  return false;
}

function buildVirtualRawSm2SignatureTree(bytes) {
  const rHex = bytesToHex(bytes.subarray(0, 32), true);
  const sHex = bytesToHex(bytes.subarray(32, 64), true);
  const rsValid = verifySm2SignatureScalars(rHex, sHex);
  return {
    root: {
      id: "n0",
      depth: 0,
      tagByte: 0,
      tagHex: "RAW",
      tagClass: 0,
      tagNumber: 0,
      constructed: true,
      tagLabel: "RAW r‖s (64B)",
      tagStart: 0,
      tagEnd: 0,
      lenStart: 0,
      lenEnd: 0,
      valStart: 0,
      valEnd: 64,
      start: 0,
      end: 64,
      valueLength: 64,
      totalLength: 64,
      semanticLabel: "SM2 裸坐标签名 r ‖ s (64 字节)",
      semanticDesc: "非 ASN.1 DER 编码的 64 字节拼接坐标（r 32B + s 32B）",
      group: "crypto",
      decodedText: `r(32B) ‖ s(32B) · ${rsValid ? "✓ 标量合法" : "✕ 标量越界"}`,
      fault: !rsValid,
      children: [
        {
          id: "n1",
          depth: 1,
          tagByte: 0,
          tagHex: "r",
          tagClass: 0,
          tagNumber: 0,
          constructed: false,
          tagLabel: "SM2 r (256b)",
          tagStart: 0,
          tagEnd: 0,
          lenStart: 0,
          lenEnd: 0,
          valStart: 0,
          valEnd: 32,
          start: 0,
          end: 32,
          valueLength: 32,
          totalLength: 32,
          children: [],
          semanticLabel: "签名分量 r (字节 0..31)",
          semanticDesc: "256-bit SM2 签名分量 r",
          group: "crypto",
          decodedText: rHex,
          fault: !rsValid,
        },
        {
          id: "n2",
          depth: 1,
          tagByte: 0,
          tagHex: "s",
          tagClass: 0,
          tagNumber: 0,
          constructed: false,
          tagLabel: "SM2 s (256b)",
          tagStart: 32,
          tagEnd: 32,
          lenStart: 32,
          lenEnd: 32,
          valStart: 32,
          valEnd: 64,
          start: 32,
          end: 64,
          valueLength: 32,
          totalLength: 32,
          children: [],
          semanticLabel: "签名分量 s (字节 32..63)",
          semanticDesc: "256-bit SM2 签名分量 s",
          group: "crypto",
          decodedText: sHex,
          fault: !rsValid,
        },
      ],
    },
    signature: {
      rHex,
      sHex,
      rRawBytes: 32,
      sRawBytes: 32,
      rsValid,
      encoding: "Raw 64B r‖s",
      nodeId: "n0",
    },
  };
}

function buildVirtualUncompressedPointTree(bytes) {
  const xHex = bytesToHex(bytes.subarray(1, 33), true);
  const yHex = bytesToHex(bytes.subarray(33, 65), true);
  const curveValid = verifySm2CurvePoint(xHex, yHex);
  return {
    root: {
      id: "n0",
      depth: 0,
      tagByte: 0x04,
      tagHex: "04",
      tagClass: 0,
      tagNumber: 0,
      constructed: true,
      tagLabel: "EC POINT (65B)",
      tagStart: 0,
      tagEnd: 1,
      lenStart: 1,
      lenEnd: 1,
      valStart: 0,
      valEnd: 65,
      start: 0,
      end: 65,
      valueLength: 65,
      totalLength: 65,
      semanticLabel: "SM2 未压缩公钥裸点 04 ‖ X ‖ Y",
      semanticDesc: "65 字节未压缩椭圆曲线坐标点（证书公开元数据口径，注：PKM 入站须封装为 X.509 SPKI 或 ASN.1 BIT STRING）",
      group: "crypto",
      decodedText: `65 B · ${curveValid ? "✓ 满足 sm2p256v1 曲线方程" : "✕ 不在 sm2p256v1 曲线上"}`,
      fault: !curveValid,
      children: [
        {
          id: "n1",
          depth: 1,
          tagByte: 0x04,
          tagHex: "04",
          tagClass: 0,
          tagNumber: 0,
          constructed: false,
          tagLabel: "PREFIX",
          tagStart: 0,
          tagEnd: 1,
          lenStart: 1,
          lenEnd: 1,
          valStart: 0,
          valEnd: 1,
          start: 0,
          end: 1,
          valueLength: 1,
          totalLength: 1,
          children: [],
          semanticLabel: "未压缩点前导标识 (0x04)",
          semanticDesc: "GM/T 0003 未压缩椭圆曲线点前缀",
          group: "oid",
          decodedText: "0x04 (Uncompressed)",
          fault: false,
        },
        {
          id: "n2",
          depth: 1,
          tagByte: 0,
          tagHex: "X",
          tagClass: 0,
          tagNumber: 0,
          constructed: false,
          tagLabel: "SM2 X (256b)",
          tagStart: 1,
          tagEnd: 1,
          lenStart: 1,
          lenEnd: 1,
          valStart: 1,
          valEnd: 33,
          start: 1,
          end: 33,
          valueLength: 32,
          totalLength: 32,
          children: [],
          semanticLabel: "SM2 公钥 X 坐标 (32 B)",
          semanticDesc: "sm2p256v1 横坐标 X",
          group: "crypto",
          decodedText: xHex,
          fault: !curveValid,
        },
        {
          id: "n3",
          depth: 1,
          tagByte: 0,
          tagHex: "Y",
          tagClass: 0,
          tagNumber: 0,
          constructed: false,
          tagLabel: "SM2 Y (256b)",
          tagStart: 33,
          tagEnd: 33,
          lenStart: 33,
          lenEnd: 33,
          valStart: 33,
          valEnd: 65,
          start: 33,
          end: 65,
          valueLength: 32,
          totalLength: 32,
          children: [],
          semanticLabel: "SM2 公钥 Y 坐标 (32 B)",
          semanticDesc: "sm2p256v1 纵坐标 Y",
          group: "crypto",
          decodedText: yHex,
          fault: !curveValid,
        },
      ],
    },
    publicKey: {
      uncompressedHex: bytesToHex(bytes, true),
      xHex,
      yHex,
      curveValid,
      encoding: "RAW_UNCOMPRESSED_POINT",
      encodingLabel: "未压缩裸点 04‖X‖Y (65 B)",
      pkmCompliant: false,
      nodeId: "n0",
    },
  };
}

/**
 * 扁平化 ASN.1 节点树，便于查找与按字节反查最深包含节点。
 */
export function flattenAsn1Tree(root, acc = []) {
  if (!root) return acc;
  acc.push(root);
  if (root.children) {
    for (const child of root.children) {
      flattenAsn1Tree(child, acc);
    }
  }
  return acc;
}

export function findDeepestNodeForByte(flatNodes, byteIdx) {
  let best = null;
  for (let i = 0; i < flatNodes.length; i += 1) {
    const n = flatNodes[i];
    if (byteIdx >= n.start && byteIdx < n.end) {
      if (
        !best ||
        n.depth > best.depth ||
        (n.depth === best.depth && n.totalLength <= best.totalLength)
      ) {
        best = n;
      }
    }
  }
  return best;
}

/**
 * 主分析入口：自动识别输入载荷（Base64 / PEM / HEX），返回完整 X 光结构与验算胶囊。
 */
export function analyzeCryptoArtifact(
  rawValue,
  {
    tagName = "",
    rawXml = null,
    mainBodyXml = null,
    businessDate = null,
    certificateMeta = null,
  } = {},
) {
  const trimmed = String(rawValue ?? "").trim();
  const effectiveMainBody = mainBodyXml || extractMainBodyXml(rawXml);
  const cleanTag = String(tagName ?? "").replace(/^.*:/, "");

  if (!trimmed) {
    return {
      ok: false,
      error: "输入内容为空，无法进行 ASN.1 X 光解析",
      kind: "EMPTY",
      kindLabel: "空载荷",
      inputEncoding: "UNKNOWN",
      bytes: new Uint8Array(0),
      root: null,
      flatNodes: [],
      nodeMap: new Map(),
      healthPills: [],
    };
  }

  // Detect HEX vs Base64
  const compactNoWs = trimmed.replace(/\s+/g, "");
  const isPureHex =
    compactNoWs.length >= 4 &&
    compactNoWs.length % 2 === 0 &&
    /^[0-9a-fA-F]+$/.test(compactNoWs);

  let bytes = null;
  let inputEncoding = "BASE64";
  const preferHex =
    isPureHex &&
    (cleanTag === "CPEPk" ||
      cleanTag === "PukCpeEnc" ||
      cleanTag === "MbrPk" ||
      compactNoWs.startsWith("3059") ||
      compactNoWs.startsWith("0342") ||
      (compactNoWs.length === 130 && compactNoWs.startsWith("04")) ||
      !base64ToBytes(trimmed));

  if (preferHex) {
    bytes = hexToBytes(compactNoWs);
    inputEncoding = "HEX";
  } else {
    bytes = base64ToBytes(trimmed);
    inputEncoding = trimmed.includes("-----BEGIN") ? "PEM" : "BASE64";
    if (!bytes && isPureHex) {
      bytes = hexToBytes(compactNoWs);
      inputEncoding = "HEX";
    }
  }

  if (!bytes || bytes.length === 0) {
    return {
      ok: false,
      error: "既非合法 Base64 / PEM，也非偶数位十六进制编码",
      kind: "INVALID",
      kindLabel: "编码格式异常",
      inputEncoding: "INVALID",
      bytes: new Uint8Array(0),
      root: null,
      flatNodes: [],
      nodeMap: new Map(),
      healthPills: [
        { key: "decode", ok: false, text: "✕ Base64 / HEX 解码失败", nodeId: null },
      ],
    };
  }

  // Case A: Raw 65-byte uncompressed SM2 point (04 || X || Y)
  if (bytes.length === 65 && bytes[0] === 0x04) {
    const built = buildVirtualUncompressedPointTree(bytes);
    const flatNodes = flattenAsn1Tree(built.root);
    const nodeMap = new Map(flatNodes.map((n) => [n.id, n]));
    const validity = certificateMeta
      ? evaluateCertValidity(certificateMeta.validFrom, certificateMeta.validTo, businessDate)
      : null;

    const healthPills = [
      {
        key: "fmt",
        ok: true,
        text: "✓ SM2 未压缩公钥点 04‖X‖Y (65 B)",
        nodeId: "n0",
      },
      {
        key: "curve",
        ok: built.publicKey.curveValid,
        text: built.publicKey.curveValid
          ? "✓ (X, Y) 满足 sm2p256v1 曲线方程"
          : "✕ (X, Y) 不在 sm2p256v1 曲线上",
        nodeId: "n2",
      },
    ];
    if (cleanTag === "MbrPk" || cleanTag === "CPEPk") {
      healthPills.push({
        key: "pkm-rule",
        ok: false,
        text: "✕ 安全分册 V1.4 拒绝未压缩裸点入站（须 X.509 SPKI 或 BIT STRING）",
        nodeId: "n0",
      });
    }
    if (validity) {
      healthPills.push({
        key: "validity",
        ok: validity.ok,
        text: `${validity.ok ? "✓" : "✕"} 证书${validity.statusText}`,
        nodeId: "n0",
      });
    }

    return {
      ok: true,
      kind: "SM2_PUBLIC_KEY",
      kindLabel: "SM2 公钥未压缩点 (04‖X‖Y)",
      inputEncoding,
      bytes,
      root: built.root,
      flatNodes,
      nodeMap,
      publicKey: built.publicKey,
      certificateMeta,
      validity,
      healthPills,
    };
  }

  // Try ASN.1 DER parse
  const ctx = { count: 0 };
  const root = parseAsn1Node(bytes, 0, bytes.length, ctx, 0);
  const fullDerMatch = Boolean(root && root.end === bytes.length);

  // Case B: Raw 64-byte SM2 r||s signature (not valid DER)
  if (!fullDerMatch && bytes.length === 64) {
    const built = buildVirtualRawSm2SignatureTree(bytes);
    const flatNodes = flattenAsn1Tree(built.root);
    const nodeMap = new Map(flatNodes.map((n) => [n.id, n]));
    const mainBodySm3Hex = effectiveMainBody ? sm3Hex(effectiveMainBody, true) : null;
    const healthPills = [
      {
        key: "fmt",
        ok: true,
        text: "✓ SM2 裸坐标签名 r‖s (64 B)",
        nodeId: "n0",
      },
      {
        key: "rs",
        ok: built.signature.rsValid,
        text: built.signature.rsValid
          ? "✓ (r, s) 满足 1 ≤ r,s < n"
          : "✕ (r, s) 超出 sm2p256v1 阶范围",
        nodeId: "n1",
      },
    ];
    if (mainBodySm3Hex) {
      healthPills.push({
        key: "sm3",
        ok: true,
        text: `✓ <MainBody> SM3 ${mainBodySm3Hex.slice(0, 12)}…`,
        nodeId: "n0",
      });
    }
    return {
      ok: true,
      kind: "SM2_RAW_RS_SIGNATURE",
      kindLabel: "SM2 裸坐标签名 (64B r‖s)",
      inputEncoding,
      bytes,
      root: built.root,
      flatNodes,
      nodeMap,
      signature: built.signature,
      mainBodySm3Hex,
      mainBodyLength: effectiveMainBody ? utf8Bytes(effectiveMainBody).length : null,
      healthPills,
    };
  }

  if (!root) {
    return {
      ok: false,
      error: "未能按 ASN.1 DER 规范解析该二进制载荷（可能是损坏或非 ASN.1 字节流）",
      kind: "RAW_BINARY",
      kindLabel: "未知二进制载荷",
      inputEncoding,
      bytes,
      root: null,
      flatNodes: [],
      nodeMap: new Map(),
      healthPills: [
        {
          key: "asn1",
          ok: false,
          text: `✕ 非标准 ASN.1 DER 结构（共 ${bytes.length} B）`,
          nodeId: null,
        },
      ],
    };
  }

  // Case 1: PKCS#7 / GM/T 0010 SignedData
  if (
    root.tagClass === 0 &&
    root.tagNumber === 0x10 &&
    root.children?.length >= 2 &&
    SIGNED_DATA_OIDS.has(root.children[0]?.oid)
  ) {
    const pkcs7 = annotatePkcs7SignedData(root, bytes, ctx, effectiveMainBody);
    const flatNodes = flattenAsn1Tree(root);
    const nodeMap = new Map(flatNodes.map((n) => [n.id, n]));
    const leafCert = pkcs7?.signer?.leafCert || pkcs7?.certificates?.[0] || null;
    const validity = leafCert
      ? evaluateCertValidity(leafCert.notBefore, leafCert.notAfter, businessDate)
      : null;

    const healthPills = [
      {
        key: "fmt",
        ok: true,
        text: `✓ ${pkcs7.standard} · ${pkcs7.attached ? "Attached 内嵌原文" : "Detached 分离签名"}`,
        nodeId: root.id,
      },
    ];
    if (pkcs7.contentMatch) {
      healthPills.push({
        key: "content",
        ok: pkcs7.contentMatch.ok,
        text: pkcs7.contentMatch.ok
          ? `✓ 内嵌原文与 <MainBody> 逐字节一致 (${pkcs7.contentMatch.embeddedLen} B)`
          : `✕ 内嵌原文 (${pkcs7.contentMatch.embeddedLen} B) ≠ <MainBody> (${pkcs7.contentMatch.mainBodyLen} B)`,
        nodeId: pkcs7.contentMatch.nodeId,
      });
    }
    if (pkcs7.digestCheck) {
      healthPills.push({
        key: "digest",
        ok: pkcs7.digestCheck.ok,
        text: pkcs7.digestCheck.ok
          ? `✓ SignedAttrs ${pkcs7.digestCheck.algoName} 摘要验算通过`
          : `✕ SignedAttrs ${pkcs7.digestCheck.algoName} 摘要不匹配`,
        nodeId: pkcs7.digestCheck.nodeId,
      });
    }
    if (leafCert?.publicKey) {
      healthPills.push({
        key: "curve",
        ok: leafCert.publicKey.curveValid,
        text: leafCert.publicKey.curveValid
          ? "✓ 证书公钥满足 sm2p256v1 曲线方程"
          : "✕ 证书公钥不在 sm2p256v1 曲线上",
        nodeId: leafCert.publicKey.nodeId,
      });
    }
    if (validity) {
      healthPills.push({
        key: "validity",
        ok: validity.ok,
        text: `${validity.ok ? "✓" : "✕"} 证书${validity.statusText}`,
        nodeId: leafCert.validityNodeId,
      });
    }
    if (pkcs7.signer?.signature) {
      healthPills.push({
        key: "rs",
        ok: pkcs7.signer.signature.rsValid,
        text: pkcs7.signer.signature.rsValid
          ? "✓ 签名 (r, s) 标量范围合法"
          : "✕ 签名 (r, s) 标量越界",
        nodeId: pkcs7.signer.signature.nodeId,
      });
    }

    return {
      ok: true,
      kind: "PKCS7_SIGNED_DATA",
      kindLabel: `${pkcs7.standard} SignedData`,
      inputEncoding,
      bytes,
      root,
      flatNodes,
      nodeMap,
      pkcs7,
      leafCert,
      validity,
      signature: pkcs7.signer?.signature || null,
      publicKey: leafCert?.publicKey || null,
      mainBodySm3Hex: pkcs7.mainBodySm3Hex,
      mainBodyLength: pkcs7.mainBodyLength,
      trailingBytes: bytes.length - root.end,
      healthPills,
    };
  }

  // Case 2: SM2 ASN.1 DER Signature SEQUENCE { INTEGER r, INTEGER s }
  if (
    root.tagClass === 0 &&
    root.tagNumber === 0x10 &&
    root.children?.length === 2 &&
    root.children[0]?.tagNumber === 0x02 &&
    root.children[1]?.tagNumber === 0x02
  ) {
    const signature = annotateSm2SignatureSequence(root, bytes);
    const flatNodes = flattenAsn1Tree(root);
    const nodeMap = new Map(flatNodes.map((n) => [n.id, n]));
    const mainBodySm3Hex = effectiveMainBody ? sm3Hex(effectiveMainBody, true) : null;
    const mainBodyLength = effectiveMainBody ? utf8Bytes(effectiveMainBody).length : null;

    const healthPills = [
      {
        key: "fmt",
        ok: true,
        text: `✓ SM2 ASN.1 DER 裸签 (${bytes.length} B)`,
        nodeId: root.id,
      },
      {
        key: "rs",
        ok: Boolean(signature?.rsValid),
        text: signature?.rsValid
          ? "✓ (r, s) 满足 sm2p256v1 阶范围 (1 ≤ r,s < n)"
          : "✕ (r, s) 标量越界",
        nodeId: root.children[0].id,
      },
    ];
    if (mainBodySm3Hex) {
      healthPills.push({
        key: "sm3",
        ok: true,
        text: `✓ <MainBody> SM3 ${mainBodySm3Hex.slice(0, 12)}… (${mainBodyLength} B)`,
        nodeId: root.id,
      });
    }
    if (bytes.length > root.end) {
      healthPills.push({
        key: "trail",
        ok: false,
        text: `✕ DER 末尾存在 ${bytes.length - root.end} B 多余字节`,
        nodeId: root.id,
      });
    }

    return {
      ok: true,
      kind: "SM2_DER_SIGNATURE",
      kindLabel: "SM2 ASN.1 DER 裸签 (SEQUENCE{r, s})",
      inputEncoding,
      bytes,
      root,
      flatNodes,
      nodeMap,
      signature,
      mainBodySm3Hex,
      mainBodyLength,
      trailingBytes: bytes.length - root.end,
      healthPills,
    };
  }

  // Case 3: X.509 SubjectPublicKeyInfo (SEQUENCE { AlgorithmIdentifier, BIT STRING })
  if (
    root.tagClass === 0 &&
    root.tagNumber === 0x10 &&
    root.children?.length === 2 &&
    root.children[0]?.tagNumber === 0x10 &&
    root.children[1]?.tagNumber === 0x03 &&
    root.children[0]?.children?.[0]?.oid === EC_PUBLIC_KEY_OID
  ) {
    root.semanticLabel = "X.509 标准公钥结构 (SubjectPublicKeyInfo)";
    root.group = "crypto";
    annotateAlgorithmIdentifier(root.children[0], "公钥算法与椭圆曲线");
    const curveOid = root.children[0]?.children?.[1]?.oid || "";
    const isSm2Curve = curveOid === SM2_CURVE_OID;
    const pubKey = annotatePublicKeyBitString(root.children[1], bytes, ctx);
    const flatNodes = flattenAsn1Tree(root);
    const nodeMap = new Map(flatNodes.map((n) => [n.id, n]));

    const healthPills = [
      {
        key: "fmt",
        ok: true,
        text: `✓ 标准 X.509 SPKI DER (${bytes.length} B · 安全分册 V1.4 合规)`,
        nodeId: root.id,
      },
      {
        key: "oid",
        ok: isSm2Curve,
        text: isSm2Curve
          ? "✓ 曲线 OID 1.2.156.10197.1.301 (sm2p256v1)"
          : `✕ 非国密曲线 OID (${curveOid || "缺失"})`,
        nodeId: root.children[0].id,
      },
    ];
    if (pubKey) {
      healthPills.push({
        key: "curve",
        ok: pubKey.curveValid,
        text: pubKey.curveValid
          ? "✓ 公钥点 (X, Y) 满足 sm2p256v1 曲线方程"
          : "✕ 公钥点 (X, Y) 不在 sm2p256v1 曲线上",
        nodeId: pubKey.nodeId,
      });
    }

    return {
      ok: true,
      kind: "SM2_PUBLIC_KEY",
      kindLabel: "SM2 X.509 公钥 (SubjectPublicKeyInfo)",
      inputEncoding,
      bytes,
      root,
      flatNodes,
      nodeMap,
      publicKey: pubKey
        ? {
            ...pubKey,
            encoding: "X509_SPKI_DER",
            encodingLabel: "标准 X.509 SPKI DER",
            pkmCompliant: isSm2Curve && pubKey.curveValid,
            curveOid,
          }
        : null,
      healthPills,
    };
  }

  // Case 4: ASN.1 BIT STRING SM2 Public Key (03 42 00 04 ...)
  if (root.tagClass === 0 && root.tagNumber === 0x03 && root.valueLength === 66) {
    const pubKey = annotatePublicKeyBitString(root, bytes, ctx);
    const flatNodes = flattenAsn1Tree(root);
    const nodeMap = new Map(flatNodes.map((n) => [n.id, n]));
    const healthPills = [
      {
        key: "fmt",
        ok: true,
        text: `✓ ASN.1 BIT STRING 公钥 (${bytes.length} B · 安全分册 V1.4 合规)`,
        nodeId: root.id,
      },
    ];
    if (pubKey) {
      healthPills.push({
        key: "curve",
        ok: pubKey.curveValid,
        text: pubKey.curveValid
          ? "✓ 公钥点 (X, Y) 满足 sm2p256v1 曲线方程"
          : "✕ 公钥点 (X, Y) 不在 sm2p256v1 曲线上",
        nodeId: pubKey.nodeId,
      });
    }
    return {
      ok: true,
      kind: "SM2_PUBLIC_KEY",
      kindLabel: "SM2 公钥 (ASN.1 BIT STRING)",
      inputEncoding,
      bytes,
      root,
      flatNodes,
      nodeMap,
      publicKey: pubKey
        ? {
            ...pubKey,
            encoding: "ASN1_BIT_STRING",
            encodingLabel: "ASN.1 BIT STRING DER",
            pkmCompliant: pubKey.curveValid,
          }
        : null,
      healthPills,
    };
  }

  // Case 5: Standalone X.509 Certificate
  if (
    root.tagClass === 0 &&
    root.tagNumber === 0x10 &&
    root.children?.length === 3 &&
    root.children[0]?.tagNumber === 0x10 &&
    root.children[1]?.tagNumber === 0x10 &&
    root.children[2]?.tagNumber === 0x03
  ) {
    const cert = annotateX509Certificate(root, bytes, ctx);
    const flatNodes = flattenAsn1Tree(root);
    const nodeMap = new Map(flatNodes.map((n) => [n.id, n]));
    const validity = cert
      ? evaluateCertValidity(cert.notBefore, cert.notAfter, businessDate)
      : null;
    const healthPills = [
      {
        key: "fmt",
        ok: true,
        text: `✓ X.509 v${cert.version} 数字证书 (${bytes.length} B)`,
        nodeId: root.id,
      },
    ];
    if (cert.publicKey) {
      healthPills.push({
        key: "curve",
        ok: cert.publicKey.curveValid,
        text: cert.publicKey.curveValid
          ? "✓ 证书公钥满足 sm2p256v1 曲线方程"
          : "✕ 证书公钥不在 sm2p256v1 曲线上",
        nodeId: cert.publicKey.nodeId,
      });
    }
    if (validity) {
      healthPills.push({
        key: "validity",
        ok: validity.ok,
        text: `${validity.ok ? "✓" : "✕"} 证书${validity.statusText}`,
        nodeId: cert.validityNodeId,
      });
    }
    return {
      ok: true,
      kind: "X509_CERTIFICATE",
      kindLabel: `X.509 v${cert.version} 数字证书`,
      inputEncoding,
      bytes,
      root,
      flatNodes,
      nodeMap,
      leafCert: cert,
      publicKey: cert.publicKey,
      validity,
      healthPills,
    };
  }

  // Case 6: Generic ASN.1 DER
  const flatNodes = flattenAsn1Tree(root);
  const nodeMap = new Map(flatNodes.map((n) => [n.id, n]));
  return {
    ok: true,
    kind: "GENERIC_ASN1",
    kindLabel: `ASN.1 DER 结构 (${root.tagLabel})`,
    inputEncoding,
    bytes,
    root,
    flatNodes,
    nodeMap,
    healthPills: [
      {
        key: "asn1",
        ok: fullDerMatch,
        text: fullDerMatch
          ? `✓ 合法 ASN.1 DER 结构（${flatNodes.length} 个节点 · ${bytes.length} B）`
          : `⚠ ASN.1 部分解析（${root.end} / ${bytes.length} B）`,
        nodeId: root.id,
      },
    ],
  };
}
