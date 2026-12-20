import { copyTextSafe } from "../../utils/clipboard";
import { STATUS_LABELS } from "../../constants/labels";

export const PKM_MODE_001 = "PKM001";
export const PKM_MODE_003 = "PKM003";
export const PKM_MODE_ONE_STEP = "ONE_STEP";
export const PKM004_SCOPE_BROADCAST = "BROADCAST";
export const PKM004_SCOPE_SINGLE = "SINGLE";

export const XSD_MBRPK_PATTERN = /^[a-zA-Z0-9-]{1,512}$/;
export const HEX_ONLY_PATTERN = /^[0-9a-fA-F]+$/;
export const SM2_SPKI_DER_PREFIX =
  "3059301306072A8648CE3D020106082A811CCF5501822D03420004";
export const SM2_BITSTRING_DER_PREFIX = "03420004";

export function isSameKey(a, b) {
  if (!a || !b) return false;
  return String(a).trim().toUpperCase() === String(b).trim().toUpperCase();
}

export function evaluateCertValidity(cert) {
  if (!cert || cert.certificateStatus !== "ACTIVE") {
    return "MISSING";
  }
  const now = Date.now();
  if (cert.validFrom) {
    const fromMs = Date.parse(cert.validFrom);
    if (!Number.isNaN(fromMs) && now < fromMs) {
      return "NOT_YET_VALID";
    }
  }
  if (cert.validTo) {
    const toMs = Date.parse(cert.validTo);
    if (!Number.isNaN(toMs) && now > toMs) {
      return "EXPIRED";
    }
  }
  return "VALID";
}

export function inspectCustomPublicKey(rawValue, activeChannelKey) {
  const raw = rawValue ?? "";
  const trimmed = raw.trim();
  const hasWhitespace = /\s/.test(raw);
  const compacted = raw.replace(/\s+/g, "");
  const length = trimmed ? trimmed.length : raw.length;
  if (!trimmed) {
    return {
      status: "empty",
      tone: "neutral",
      length,
      hasWhitespace,
      compacted: "",
      xsdValid: false,
      canStripWhitespace: false,
      isSameAsActive: false,
      activeVersion: activeChannelKey?.keyVersion ?? null,
      summary: "",
    };
  }
  const xsdValid = XSD_MBRPK_PATTERN.test(trimmed);
  if (!xsdValid) {
    const canStripWhitespace =
      hasWhitespace && XSD_MBRPK_PATTERN.test(compacted);
    let summary =
      "包含非 XSD 允许字符（仅允许 1—512 位字母、数字或连字符，不含空格/换行/符号），提交前将被表单拦截（须符合 up/PKM.003.001.xsd）。";
    if (canStripWhitespace) {
      summary =
        "检测到空格或换行，不符合 XSD 字符集，提交前将被表单拦截；可先点击“去除空格与换行”。";
    } else if (trimmed.includes("-----") || /BEGIN\s+PUBLIC\s+KEY/i.test(trimmed)) {
      summary =
        "检测到 PEM 文本，不符合 XSD（Max512AlphaNumericSymbolText），请转换为标准 DER 编码十六进制 HEX。";
    }
    return {
      status: "xsd-invalid",
      tone: "error",
      length,
      hasWhitespace,
      compacted,
      xsdValid: false,
      canStripWhitespace,
      isSameAsActive: false,
      activeVersion: activeChannelKey?.keyVersion ?? null,
      summary,
    };
  }
  const upper = trimmed.toUpperCase();
  const isSameAsActive = Boolean(
    activeChannelKey?.keyValue &&
      activeChannelKey.keyValue.toUpperCase() === upper,
  );
  if (!HEX_ONLY_PATTERN.test(upper) || upper.length % 2 !== 0) {
    return {
      status: "non-hex",
      tone: "warn",
      length,
      hasWhitespace,
      compacted,
      xsdValid: true,
      canStripWhitespace: false,
      isSameAsActive,
      activeVersion: activeChannelKey?.keyVersion ?? null,
      summary:
        "满足 XSD 字符集，但不是偶数位十六进制 HEX；提交后将进入统一入站链路并被 SM2 公钥校验拒绝（回 CIM.001 失败确认）。",
    };
  }
  if (upper.length === 130 && upper.startsWith("04")) {
    return {
      status: "raw-point",
      tone: "warn",
      length,
      hasWhitespace,
      compacted,
      xsdValid: true,
      canStripWhitespace: false,
      isSameAsActive,
      activeVersion: activeChannelKey?.keyVersion ?? null,
      summary:
        "疑似 130 位未压缩裸点坐标（04||X||Y），按《安全控制分册》须使用标准 DER 编码（X.509 SPKI 182 位或 ASN.1 BIT STRING 136 位）；提交将被入站拒绝。",
    };
  }
  if (upper.length === 182 && upper.startsWith(SM2_SPKI_DER_PREFIX)) {
    return {
      status: "der-spki",
      tone: "ok",
      length,
      hasWhitespace,
      compacted,
      xsdValid: true,
      canStripWhitespace: false,
      isSameAsActive,
      activeVersion: activeChannelKey?.keyVersion ?? null,
      summary: "格式识别：标准 X.509 SPKI DER HEX（SM2 sm2p256v1 · 182 字符）。",
    };
  }
  if (upper.length === 136 && upper.startsWith(SM2_BITSTRING_DER_PREFIX)) {
    return {
      status: "der-bitstring",
      tone: "ok",
      length,
      hasWhitespace,
      compacted,
      xsdValid: true,
      canStripWhitespace: false,
      isSameAsActive,
      activeVersion: activeChannelKey?.keyVersion ?? null,
      summary: "格式识别：标准 ASN.1 BIT STRING DER HEX（136 字符）。",
    };
  }
  return {
    status: "other-hex",
    tone: "warn",
    length,
    hasWhitespace,
    compacted,
    xsdValid: true,
    canStripWhitespace: false,
    isSameAsActive,
    activeVersion: activeChannelKey?.keyVersion ?? null,
    summary:
      "为偶数位 HEX，但前缀或长度不符合标准 SM2 DER（182 位 3059… 或 136 位 03420004…）；提交后将由入站 SM2 曲线校验判定并可能回 CIM.001 拒绝。",
  };
}

export const PKM004_DELIVERY_LABELS = {
  BROADCAST: "全市场广播（999999）",
  DOWNLINK: "单渠道外部下行",
  INTERNAL: "单渠道内部记录",
};

export const KEY_TYPE_LABELS = {
  SYSTEM_DELIVERY: "系统公钥交付记录",
  CHANNEL: "渠道公钥登记",
};

export const KEY_STATUS_LABELS = {
  ACTIVE: "有效",
  ARCHIVED: "已归档",
  REJECTED: "未写入",
};

export const CERT_STATUS_LABELS = {
  ACTIVE: "当前生效",
  REPLACED: "已替换",
  REVOKED: "已撤销",
};

export const PKM_POLICY_LABELS = {
  ENFORCE: "ENFORCE · 强制绑证验签",
  ALLOW_UNBOUND: "ALLOW_UNBOUND · 兼容模式",
};

export const SESSION_STATUS_LABELS = {
  LOGGED_IN: "已登录",
  LOGGED_OUT: "未登录",
  FORCED_OUT: "已强制退出",
};

export function formatSignatureResult(value) {
  if (!value) return "-";
  if (value === "VERIFIED") return "VERIFIED · 验签通过";
  if (value === "VERIFIED_PKCS7") return "VERIFIED_PKCS7 · PKCS#7 验签通过";
  if (value === "SKIPPED_ALLOW_UNBOUND") {
    return "SKIPPED_ALLOW_UNBOUND · 兼容放行";
  }
  if (value === "SKIPPED_BY_CONFIGURATION") {
    return "SKIPPED_BY_CONFIGURATION · 按配置跳过";
  }
  return value;
}

export function shortValue(value, head = 24, tail = 12) {
  if (!value) return "-";
  if (value.length <= head + tail + 3) return value;
  return `${value.slice(0, head)}...${value.slice(-tail)}`;
}

export function formatTime(value) {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 19);
}

export function formatDate(value) {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 10);
}

export function compareTimeDesc(left, right) {
  const a = left ? String(left) : "";
  const b = right ? String(right) : "";
  if (a === b) return 0;
  return b.localeCompare(a);
}

export async function copyTextFallback(value) {
  if (!value) return;
  const ok = await copyTextSafe(value);
  if (!ok) {
    throw new Error("clipboard copy failed");
  }
}

export function evaluateChannelReadiness(
  channel,
  {
    verifyInboundSignature = true,
    requireCertificateBinding,
    requireLogin,
    requirePkmRegistration,
    pkmSignaturePolicy,
  },
) {
  const effectivePkmEnforce =
    verifyInboundSignature && pkmSignaturePolicy === "ENFORCE";
  const isFaulted = channel.memSysStatus === "FA00";
  const certValidity = evaluateCertValidity(channel.activeCert);
  const hasCert = certValidity === "VALID";
  const isCertExpired = certValidity === "EXPIRED";
  const isCertNotYetValid = certValidity === "NOT_YET_VALID";
  const isSupplyChain =
    channel.channelType === "MT05" || channel.channelType === "SUPPLY_CHAIN";
  const isLoggedIn = isSupplyChain || channel.sessionStatus === "LOGGED_IN";
  const hasDelivery = Boolean(
    channel.activeDelivery && channel.activeDelivery.keyStatus === "ACTIVE",
  );
  const hasChannelKey = Boolean(
    channel.activeChannelKey && channel.activeChannelKey.keyStatus === "ACTIVE",
  );
  const allReady =
    !isFaulted &&
    hasCert &&
    (!requireLogin || isLoggedIn) &&
    hasDelivery &&
    hasChannelKey;

  let gateTone = "status-neutral";
  let gateLabel = "门禁未开，暂放行";
  let gateHint = "握手未完成";

  if (isFaulted) {
    gateTone = "status-rejected";
    gateLabel = "将被故障门禁拦截";
    gateHint = "CHANNEL_FAULT (FA00)";
  } else if (
    (requireCertificateBinding || effectivePkmEnforce) &&
    !hasCert
  ) {
    gateTone = "status-rejected";
    gateLabel = isCertExpired
      ? "证书已过期，将被拦截"
      : isCertNotYetValid
        ? "证书未生效，将被拦截"
        : "将被证书门禁拦截";
    gateHint = isCertExpired
      ? "CERTIFICATE_EXPIRED"
      : isCertNotYetValid
        ? "CERTIFICATE_NOT_YET_VALID"
        : "CERTIFICATE_NOT_BOUND";
  } else if (requireLogin && !isLoggedIn) {
    gateTone = "status-rejected";
    gateLabel = "将被登录门禁拦截";
    gateHint =
      channel.sessionStatus === "FORCED_OUT"
        ? "FORCED_OUT · NOT_LOGGED_IN"
        : "NOT_LOGGED_IN";
  } else if (requirePkmRegistration && !hasChannelKey) {
    gateTone = "status-rejected";
    gateLabel = "将被 PKM 门禁拦截";
    gateHint = "PKM_NOT_REGISTERED";
  } else if (allReady) {
    gateTone = "status-completed";
    gateLabel = "全链路就绪";
    gateHint = "证书、登录与 PKM 均已通过";
  } else if (!hasCert) {
    gateTone = "status-pending";
    gateLabel = isCertExpired
      ? "证书已过期（门禁未开）"
      : isCertNotYetValid
        ? "证书未生效（门禁未开）"
        : "证书门禁未开，暂放行";
    gateHint = isCertExpired
      ? "CCM.013 证书已过期，开启门禁/ENFORCE 后拦截"
      : isCertNotYetValid
        ? "CCM.013 证书尚未生效，开启门禁/ENFORCE 后拦截"
        : "缺 CCM.013，开启证书门禁后拦截";
  } else if (!isLoggedIn) {
    gateTone = "status-pending";
    gateLabel = "登录门禁未开，暂放行";
    gateHint = "未登录，开启登录门禁后拦截";
  } else if (!hasChannelKey) {
    gateTone = "status-pending";
    gateLabel = "PKM 门禁未开，暂放行";
    gateHint = "缺 PKM.003，开启 PKM 门禁后拦截";
  }

  let nextStep =
    "已完成 CCM.013 证书绑定、CCM.005 渠道登录、PKM.001 系统公钥交付与 PKM.003 渠道公钥登记，全链路就绪。";
  if (isFaulted) {
    nextStep =
      "该渠道当前被 CCM.014 标记为故障（FA00），所有上行报文将被故障门禁拒绝，请先在公共控制页下发 CCM.014（FA01）恢复正常。";
  } else if (
    !hasCert &&
    (requireCertificateBinding || effectivePkmEnforce)
  ) {
    nextStep = isCertExpired
      ? "当前 CCM.013 数字证书已过有效期，请前往公共控制页通过 CCM.013（CC00）更换新证书。"
      : isCertNotYetValid
        ? "当前 CCM.013 数字证书尚未到生效时间，请前往公共控制页通过 CCM.013（CC00）更换证书。"
        : "按票交所口径，数字证书是登录与 PKM 验签的前置条件，请先通过 CCM.013.002 绑定渠道数字证书。";
  } else if (requireLogin && !isLoggedIn) {
    nextStep =
      "该渠道尚未通过 CCM.005.002 登录（或已被强制退出），请先前往业务主体页发起渠道登录。";
  } else if (!hasDelivery) {
    nextStep =
      "尚未申请系统加密公钥，请先由渠道发送 PKM.001.001 获取系统公钥（PKM.002.001）。";
  } else if (!hasChannelKey) {
    nextStep =
      "已获取系统加密公钥，请发送 PKM.003.001 登记渠道自身加密公钥。";
  } else if (!hasCert) {
    nextStep =
      "已完成 PKM 密钥登记，但 CCM.013 数字证书未绑定或不在有效期内；开启证书门禁或 ENFORCE 验签前请先完成绑证。";
  }

  return {
    isFaulted,
    certValidity,
    hasCert,
    isLoggedIn,
    hasDelivery,
    hasChannelKey,
    allReady,
    gateTone,
    gateLabel,
    gateHint,
    nextStep,
  };
}

