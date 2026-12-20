export const CHANNEL_TYPE_LABELS = {
  BANK: "银行",
  EXCHANGE: "票交所",
  MT01: "银行",
  MT02: "非银行",
  MT03: "资管类",
  MT04: "存托类",
  MT05: "供应链平台",
  MT06: "B2B 平台",
};

export const CLEARING_MODE_LABELS = {
  CLE001: "模式一（人行清算账户）",
  CLE002: "模式二（票交所法人账户）",
  CLE003: "模式三（票交所资管账户）",
};

export const SETTLE_CONFIRM_LABELS = {
  "1": "有",
  "2": "无",
};

export const SETTLEMENT_ACCOUNT_TYPE_LABELS = {
  AT01: "基本存款账户",
  AT02: "一般存款账户",
  AT03: "专用存款账户",
  AT04: "临时存款账户",
  AT05: "人民币 NRA 账户",
  AT06: "其他账户",
};

export const RELATION_TYPE_LABELS = {
  CC00: "新增承接",
  CC01: "变更承接",
  CC02: "撤销承接",
};

export const RELATION_STATUS_LABELS = {
  ACTIVE: "有效",
  REVOKED: "已撤销",
};

export const ACCOUNT_STATUS_LABELS = {
  ACTIVE: "有效",
  INACTIVE: "停用",
  CANCELED: "已注销",
  DELETED: "已删除",
  ST01: "有效",
  ST02: "停用",
  ST03: "已注销",
  US01: "有效",
  US02: "停用",
  US03: "锁定",
  US04: "已注销",
};

export const ENTERPRISE_STATUS_LABELS = {
  ACTIVE: "有效",
  CANCELED: "已注销",
};

export const CHANNEL_STATUS_LABELS = {
  ACTIVE: "有效",
  INACTIVE: "停用",
  ST01: "有效",
  ST02: "停用",
};

export const SESSION_STATUS_LABELS = {
  LOGGED_IN: "已登录",
  LOGGED_OUT: "已退出",
  FORCED_OUT: "强制退出",
};

export const PLATFORM_CHANNEL_TYPES = new Set([
  "MT05",
  "MT06",
  "SUPPLY_CHAIN",
  "B2B",
]);

export const SUPPLEMENT_STATUS_LABELS = {
  SIGNED: "已签约",
  CONFIRMED: "已确认",
  EXITED: "已退出",
  ACTIVE: "有效",
  REVOKED: "已撤销",
};

export const ACTIVE_MGMT_STATUS_LABELS = {
  ACTIVE: "已开通",
  INACTIVE: "已关闭",
  CLOSED: "已关闭",
  DELETED: "已删除",
  "1": "已开通",
  "0": "已关闭",
};

export const ACTIVE_MGMT_TYPE_LABELS = {
  "1": "主管理账户",
  "2": "一般管理账户",
  PRIMARY: "主管理账户",
  ORDINARY: "一般管理账户",
};

export const CUSTOMER_SCALE_LABELS = {
  SC00: "大型企业",
  SC01: "中型企业",
  SC02: "小型企业",
  SC03: "微小企业",
  SC04: "其他",
};

export const CUSTOMER_TYPE_LABELS = {
  CT01: "国有",
  CT02: "集体",
  CT03: "联营",
  CT04: "三资",
  CT05: "私营",
  CT06: "其他",
};

export const BRANCH_STATUS_LABELS = {
  ACTIVE: "有效",
  INACTIVE: "停用",
  CANCELED: "已注销",
  ST01: "有效",
  ST02: "停用",
  ST03: "已注销",
  PS01: "有效",
  PS02: "停用",
  PS03: "已注销",
};

export const BRANCH_TYPE_LABELS = {
  "1": "中央银行",
  "2": "银行业机构",
  "3": "非银行金融机构",
  "4": "非法人产品",
  "5": "虚拟资管参与者",
  "6": "非金融机构",
  "7": "存托类非法人产品",
  "8": "存托类虚拟系统参与者",
  BT00: "票交所",
  BT01: "银行业机构",
};

export const CORPORATE_CLASS_LABELS = {
  CC00: "法人",
  CC01: "分支机构",
  CC02: "非法人产品",
  BC00: "票交所",
};

export const TRADER_STATUS_LABELS = {
  ACTIVE: "有效",
  INACTIVE: "停用",
  CANCELED: "已注销",
  US01: "有效",
  US02: "停用",
  US03: "锁定",
  US04: "已注销",
  ST01: "有效",
  ST02: "停用",
  ST03: "已注销",
};

export const USER_TYPE_LABELS = {
  UT01: "场务管理员",
  UT02: "场务操作员",
  UT03: "机构管理员",
  UT04: "机构操作员",
};

export const USER_ROLE_LABELS = {
  UR01: "交易员",
  UR02: "非交易员",
};

export const PROVINCE_LABELS = {
  "11": "北京市",
  "12": "天津市",
  "13": "河北省",
  "14": "山西省",
  "15": "内蒙古自治区",
  "21": "辽宁省",
  "22": "吉林省",
  "23": "黑龙江省",
  "31": "上海市",
  "32": "江苏省",
  "33": "浙江省",
  "34": "安徽省",
  "35": "福建省",
  "36": "江西省",
  "37": "山东省",
  "41": "河南省",
  "42": "湖北省",
  "43": "湖南省",
  "44": "广东省",
  "45": "广西壮族自治区",
  "46": "海南省",
  "50": "重庆市",
  "51": "四川省",
  "52": "贵州省",
  "53": "云南省",
  "54": "西藏自治区",
  "61": "陕西省",
  "62": "甘肃省",
  "63": "青海省",
  "64": "宁夏回族自治区",
  "65": "新疆维吾尔自治区",
  "71": "台湾省",
  "81": "香港特别行政区",
  "82": "澳门特别行政区",
};

export const BRANCH_CHANGE_TYPE_LABELS = {
  AT01: "新增",
  AT02: "修改",
  CC00: "新增",
  CC01: "变更",
  CC02: "注销",
};

export function resolveBranchStatus(branch) {
  return branch?.branchStatus ?? branch?.participantStatus ?? null;
}

export function isBranchActive(status) {
  return status === "ST01" || status === "ACTIVE" || status === "PS01";
}

export function isBranchInactive(status) {
  return status === "ST02" || status === "INACTIVE" || status === "PS02";
}

export function isBranchCanceled(status) {
  return status === "ST03" || status === "CANCELED" || status === "PS03";
}

export function isChannelInactive(status) {
  return status === "INACTIVE" || status === "ST02";
}

export function isAccountActive(status) {
  return (
    status === "ACTIVE" || status === "ST01" || status === "US01" || !status
  );
}

export function formatDate(value) {
  if (value === null || value === undefined || value === "") return "-";
  return String(value).slice(0, 10);
}

export function formatFlag(value) {
  if (value === null || value === undefined || value === "") return "-";
  if (value === "1") return "是";
  if (value === "0") return "否";
  return value;
}

/**
 * 评估企业在当前渠道与实时门禁策略下的联调就绪状态。
 *
 * <p>区分「门禁阻断」（当前已开启的门禁或主体/渠道停用故障，会直接拒收报文）和
 * 「联调提醒」（对应门禁当前已关闭或非阻断项提醒，开启严格门禁前可提前补齐）。
 */
export function evaluateEnterpriseReadiness({
  enterprise,
  channel,
  channelReadiness,
  gates = {},
  ticketAccounts = null,
  settlementAccounts = null,
}) {
  const blockers = [];
  const warnings = [];
  if (!enterprise) {
    return { level: "ok", blockers, warnings };
  }

  if (enterprise.customerStatus && enterprise.customerStatus !== "ACTIVE") {
    blockers.push({
      key: "enterprise-canceled",
      text: "企业主数据已注销，不可作为业务主体发起报文",
    });
  }

  const chStatus =
    channelReadiness?.channelStatus ?? channel?.channelStatus ?? null;
  if (!channel && !channelReadiness) {
    warnings.push({
      key: "channel-missing",
      text: `所属渠道 ${enterprise.businessChannelCode} 未在主数据中登记`,
    });
  } else if (isChannelInactive(chStatus)) {
    blockers.push({
      key: "channel-inactive",
      text: `所属渠道 ${enterprise.businessChannelCode} 已停用`,
      action: "channel",
    });
  }

  if (channelReadiness?.operatingFault) {
    blockers.push({
      key: "channel-fault",
      text: `所属渠道 ${enterprise.businessChannelCode} 当前为 CCM014 故障态（FA00），上行报文将被拒绝`,
      action: "channel",
    });
  }

  if (channelReadiness) {
    if (!channelReadiness.certBound) {
      const item = {
        key: "cert-unbound",
        text: gates.requireCertificateBinding
          ? "渠道未绑定 CCM013 数字证书（证书门禁已开启，将拦截上行）"
          : "渠道尚未绑定 CCM013 数字证书（当前证书门禁未开启）",
        action: "cert",
      };
      if (gates.requireCertificateBinding) blockers.push(item);
      else warnings.push(item);
    }

    const chType = String(
      channelReadiness.channelType ?? channel?.channelType ?? "",
    ).toUpperCase();
    const isSupplyChainChannel = chType === "MT05" || chType === "SUPPLY_CHAIN";
    const sessionStatus = channelReadiness.sessionStatus ?? "LOGGED_OUT";
    if (!isSupplyChainChannel && sessionStatus !== "LOGGED_IN") {
      const label = SESSION_STATUS_LABELS[sessionStatus] ?? sessionStatus;
      const item = {
        key: "not-logged-in",
        text: gates.requireLogin
          ? `渠道会话当前为「${label}」（登录门禁已开启，将拦截上行）`
          : `渠道会话当前为「${label}」（当前登录门禁未开启）`,
        action: "login",
      };
      if (gates.requireLogin) blockers.push(item);
      else warnings.push(item);
    }

    if (!channelReadiness.pkmRegistered) {
      const item = {
        key: "pkm-unregistered",
        text: gates.requirePkmRegistration
          ? "渠道尚未完成 PKM.003 公钥登记（PKM 门禁已开启，将拦截上行）"
          : "渠道尚未完成 PKM.003 公钥登记（当前 PKM 门禁未开启）",
        action: "pkm",
      };
      if (gates.requirePkmRegistration) blockers.push(item);
      else warnings.push(item);
    }
  }

  if (Array.isArray(ticketAccounts)) {
    const activeTickets = ticketAccounts.filter((a) =>
      isAccountActive(a.accountStatus),
    );
    if (activeTickets.length === 0) {
      warnings.push({
        key: "no-ticket-account",
        text: "该企业暂无有效票据账户",
      });
    }
  }

  if (Array.isArray(settlementAccounts)) {
    const activeSettlements = settlementAccounts.filter((a) =>
      isAccountActive(a.accountStatus),
    );
    if (activeSettlements.length === 0) {
      warnings.push({
        key: "no-settlement-account",
        text: "该企业暂无有效结算账户（线上清算 DVP 业务可能受限）",
      });
    }
  }

  const level =
    blockers.length > 0 ? "error" : warnings.length > 0 ? "warning" : "ok";
  return { level, blockers, warnings };
}

function escapeXml(value) {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
}

/**
 * 为开发/测试生成可直接粘入 NES / CIM 报文的非直接参与者 XML 片段。
 */
export function buildEnterpriseParticipantXml(
  enterprise,
  ticketAccounts = [],
  settlementAccounts = [],
) {
  if (!enterprise) return "";
  const activeTicket =
    ticketAccounts.find((a) => isAccountActive(a.accountStatus)) ??
    ticketAccounts[0] ??
    null;
  const activeSettlement =
    settlementAccounts.find((a) => isAccountActive(a.accountStatus)) ??
    settlementAccounts[0] ??
    null;
  const lines = [
    `<AppBrId>${escapeXml(enterprise.businessChannelCode)}</AppBrId>`,
    `<NoDrtPtcptInf>`,
    `  <Name>${escapeXml(enterprise.customerName)}</Name>`,
    `  <SocCode>${escapeXml(enterprise.socCode)}</SocCode>`,
    `  <DistTp>DT01</DistTp>`,
  ];
  if (activeTicket?.accountNo) {
    lines.push(
      `  <CdAcctInf>`,
      `    <Acct>${escapeXml(activeTicket.accountNo)}</Acct>`,
      `  </CdAcctInf>`,
    );
  }
  if (activeSettlement?.accountNo) {
    lines.push(
      `  <BrAcctInf>`,
      `    <AcctName>${escapeXml(
        activeSettlement.accountName || enterprise.customerName,
      )}</AcctName>`,
      `    <Acct>${escapeXml(activeSettlement.accountNo)}</Acct>`,
      `    <OpenBrId>${escapeXml(activeSettlement.openBankId || "")}</OpenBrId>`,
      `  </BrAcctInf>`,
    );
  }
  lines.push(`</NoDrtPtcptInf>`);
  return lines.join("\n");
}

/**
 * 为开发/测试生成可直接粘入 NES / CIM 报文的直接参与者（机构）XML 片段。
 */
export function buildBranchParticipantXml(branch) {
  if (!branch) return "";
  const lines = [
    `<AppBrId>${escapeXml(branch.businessChannelCode)}</AppBrId>`,
    `<DrtPtcptInf>`,
    `  <BrId>${escapeXml(branch.participantCode)}</BrId>`,
  ];
  if (branch.fullNameZh || branch.shortNameZh) {
    lines.push(
      `  <Name>${escapeXml(branch.fullNameZh || branch.shortNameZh)}</Name>`,
    );
  }
  if (branch.socCode) {
    lines.push(`  <SocCode>${escapeXml(branch.socCode)}</SocCode>`);
  }
  if (branch.systemBankCode) {
    lines.push(`  <OpenBrId>${escapeXml(branch.systemBankCode)}</OpenBrId>`);
  }
  lines.push(`</DrtPtcptInf>`);
  return lines.join("\n");
}

export async function copyTextToClipboard(text) {
  const value = String(text ?? "");
  if (!value) return false;
  if (navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(value);
      return true;
    } catch {
      // Fall back to execCommand below.
    }
  }
  try {
    const area = document.createElement("textarea");
    area.value = value;
    area.style.position = "fixed";
    area.style.opacity = "0";
    document.body.appendChild(area);
    area.select();
    document.execCommand("copy");
    document.body.removeChild(area);
    return true;
  } catch {
    return false;
  }
}
